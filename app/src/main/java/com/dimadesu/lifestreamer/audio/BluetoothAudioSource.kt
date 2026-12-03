package com.dimadesu.lifestreamer.audio

import android.Manifest
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioRouting
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.RequiresPermission
import com.dimadesu.lifestreamer.data.storage.DataStoreRepository
import com.dimadesu.lifestreamer.utils.dataStore
import kotlinx.coroutines.flow.first
import io.github.thibaultbee.streampack.core.elements.sources.audio.AudioSourceConfig
import io.github.thibaultbee.streampack.core.elements.sources.audio.IAudioSource
import io.github.thibaultbee.streampack.core.elements.sources.audio.IAudioSourceInternal
import io.github.thibaultbee.streampack.core.elements.sources.audio.IAudioFrameSourceInternal
import io.github.thibaultbee.streampack.core.elements.interfaces.SuspendConfigurable
import io.github.thibaultbee.streampack.core.elements.interfaces.SuspendStreamable
import io.github.thibaultbee.streampack.core.elements.interfaces.Releasable
import io.github.thibaultbee.streampack.core.utils.InternalStreamPackApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer

/**
 * App-level Bluetooth-backed audio source that implements the StreamPack public/internal
 * interfaces without depending on StreamPack internal sealed classes.
 *
 * This implementation intentionally mirrors the minimal behavior of `AudioRecordSource` so it
 * can be used by the app as a drop-in replacement. It prefers the provided `AudioDeviceInfo`
 * when building `AudioRecord` by using reflection to call `setPreferredDevice` on the builder
 * when supported.
 */
@OptIn(InternalStreamPackApi::class)
class BluetoothAudioSource(
    private val context: Context,
    private val preferredDevice: AudioDeviceInfo?,
    private val audioSourceType: Int = MediaRecorder.AudioSource.CAMCORDER
) :
    IAudioSourceInternal, IAudioFrameSourceInternal, SuspendStreamable, SuspendConfigurable<AudioSourceConfig>, Releasable {

    companion object {
        private const val TAG = "BluetoothAudioSource"
        // Tolerate brief transient AudioRecord read glitches (e.g. during SCO/USB-hotplug
        // route recovery) by emitting paced silence frames before failing the audio loop.
        private const val MAX_TRANSIENT_READ_ERRORS = 25
        private const val SILENCE_FRAME_SLEEP_MS = 20L
    }

    private var audioRecord: AudioRecord? = null
    private var currentPreferredDevice: AudioDeviceInfo? = preferredDevice
    private var routingListener: Any? = null // AudioRouting.OnRoutingChangedListener on API 24+
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile var onNonBtRoutingDetected: ((AudioDeviceInfo?) -> Unit)? = null
    private var _bufferSize: Int = 0
    override val minBufferSize: Int
        get() = _bufferSize

    private val _isStreamingFlow = MutableStateFlow(false)
    override val isStreamingFlow = _isStreamingFlow.asStateFlow()

    private var currentConfig: AudioSourceConfig? = null
    private var consecutiveReadErrors: Int = 0

    /**
     * Returns the actual hardware input device Android has routed this AudioRecord to (API 23+).
     */
    fun getRoutedDevice(): AudioDeviceInfo? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return null
        return try {
            audioRecord?.routedDevice
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Returns true when this AudioRecord is actively routed to a Bluetooth voice input device.
     */
    fun isRoutedToBluetooth(): Boolean {
        val routed = getRoutedDevice() ?: return false
        return try {
            ScoOrchestrator.isBluetoothVoiceDeviceType(routed.type)
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Re-pin the AudioRecord preferred device after a Bluetooth SCO/communication link recovery
     * without tearing down the AudioRecord unless necessary.
     */
    fun repinPreferredDevice(device: AudioDeviceInfo?): Boolean {
        currentPreferredDevice = device
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false
        val ar = audioRecord ?: return false
        return try {
            val success = ar.setPreferredDevice(device)
            Log.i(TAG, "repinPreferredDevice: device=${device?.productName} (id=${device?.id}), success=$success")
            success
        } catch (e: Throwable) {
            Log.w(TAG, "repinPreferredDevice failed: ${e.message}")
            false
        }
    }

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    override suspend fun configure(config: AudioSourceConfig) {
        // Release existing if configured
        audioRecord?.let {
            if (it.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                throw IllegalStateException("Audio source is already running")
            } else {
                release()
            }
        }

        _bufferSize = AudioRecord.getMinBufferSize(
            config.sampleRate,
            config.channelConfig,
            config.byteFormat
        ).also { if (it <= 0) throw IllegalArgumentException("Invalid buffer size: $it") }

        currentConfig = config

        // Allocate a 2x ring buffer in AudioRecord to absorb Bluetooth SCO jitter while
        // keeping minBufferSize unchanged for StreamPack frame buffer sizing.
        val recordBufferSize = _bufferSize * 2

        audioRecord = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val audioFormat = AudioFormat.Builder()
                .setEncoding(config.byteFormat)
                .setSampleRate(config.sampleRate)
                .setChannelMask(config.channelConfig)
                .build()

            Log.i(TAG, "Creating AudioRecord with audioSourceType=$audioSourceType, bufferSize=$recordBufferSize")
            
            val record = AudioRecord.Builder()
                .setAudioFormat(audioFormat)
                .setBufferSizeInBytes(recordBufferSize)
                .setAudioSource(audioSourceType)
                .build()

            // Set preferred device for Bluetooth routing
            val targetDevice = currentPreferredDevice
            if (targetDevice != null) {
                val success = record.setPreferredDevice(targetDevice)
                Log.i(TAG, "Set preferred device: ${targetDevice.productName}, success=$success")
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                val listener = AudioRouting.OnRoutingChangedListener { router ->
                    val routed = try { router?.routedDevice } catch (_: Throwable) { null }
                    val isBt = routed != null && try {
                        ScoOrchestrator.isBluetoothVoiceDeviceType(routed.type)
                    } catch (_: Throwable) {
                        false
                    }
                    Log.i(
                        TAG,
                        "AudioRecord routing changed: device=${routed?.productName} (type=${routed?.type}, isBt=$isBt)"
                    )
                    if (!isBt && _isStreamingFlow.value && BluetoothAudioConfig.isEnabled()) {
                        onNonBtRoutingDetected?.invoke(routed)
                    }
                }
                try {
                    record.addOnRoutingChangedListener(listener, mainHandler)
                    routingListener = listener
                } catch (e: Throwable) {
                    Log.w(TAG, "Failed to add OnRoutingChangedListener: ${e.message}")
                }
            }

            record
        } else {
            AudioRecord(
                audioSourceType,
                config.sampleRate,
                config.channelConfig,
                config.byteFormat,
                _bufferSize
            )
        }

        if (audioRecord?.state != AudioRecord.STATE_INITIALIZED) {
            release()
            throw IllegalArgumentException("Failed to initialize AudioRecord with config: $config")
        }
    }

    override suspend fun startStream() {
        val ar = requireNotNull(audioRecord) { "Audio source is not configured" }
        if (ar.recordingState == AudioRecord.RECORDSTATE_RECORDING) return

        // SCO / communication-device routing and AudioManager.mode are owned centrally by
        // BluetoothAudioManager / ScoOrchestrator; this source only manages AudioRecord
        // and its preferred device routing.
        consecutiveReadErrors = 0
        ar.startRecording()
        _isStreamingFlow.tryEmit(true)
        getRoutedDevice()?.let { routed ->
            Log.i(TAG, "startStream: initial routedDevice=${routed.productName} (type=${routed.type})")
        }
    }

    override suspend fun stopStream() {
        val ar = audioRecord ?: return
        if (ar.recordingState != AudioRecord.RECORDSTATE_RECORDING) return
        ar.stop()
        _isStreamingFlow.tryEmit(false)
    }

    override fun release() {
        _isStreamingFlow.tryEmit(false)
        onNonBtRoutingDetected = null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                val listener = routingListener as? AudioRouting.OnRoutingChangedListener
                if (listener != null) {
                    audioRecord?.removeOnRoutingChangedListener(listener)
                }
            } catch (_: Throwable) {}
        }
        routingListener = null

        audioRecord?.release()
        audioRecord = null
        currentConfig = null
        consecutiveReadErrors = 0
    }

    override fun fillAudioFrame(buffer: ByteBuffer): Long {
        val ar = requireNotNull(audioRecord) { "Audio source is not initialized" }
        if (ar.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            throw IllegalStateException("Audio source is not recording")
        }

        val length = ar.read(buffer, buffer.remaining())
        if (length > 0) {
            consecutiveReadErrors = 0
            return System.nanoTime() / 1000L
        }

        consecutiveReadErrors++
        if (consecutiveReadErrors <= MAX_TRANSIENT_READ_ERRORS) {
            if (consecutiveReadErrors == 1) {
                Log.w(TAG, "Transient AudioRecord read returned $length - emitting silence during recovery window")
            }
            val startPos = buffer.position()
            val limit = buffer.limit()
            for (i in startPos until limit) {
                buffer.put(i, 0)
            }
            try {
                Thread.sleep(SILENCE_FRAME_SLEEP_MS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
            return System.nanoTime() / 1000L
        }

        throw IllegalArgumentException("AudioRecord read error: $length (after $consecutiveReadErrors consecutive failures)")
    }
}

/**
 * Factory for `BluetoothAudioSource` that matches `IAudioSourceInternal.Factory`.
 * Reads audio source type from DataStore settings.
 */
@OptIn(InternalStreamPackApi::class)
class BluetoothAudioSourceFactory(
    private val device: AudioDeviceInfo?,
    private val forceRecreate: Boolean = false
) : IAudioSource.Factory {
    
    companion object {
        private const val TAG = "BluetoothAudioSourceFactory"
    }
    
    override suspend fun create(context: Context): IAudioSourceInternal {
        // Read settings from DataStore
        val dataStoreRepository = DataStoreRepository(context, context.dataStore)
        
        val audioSourceType = dataStoreRepository.audioSourceTypeFlow.first()
        
        Log.i(TAG, "Creating BluetoothAudioSource with audioSourceType=$audioSourceType")
        
        return BluetoothAudioSource(context.applicationContext, device, audioSourceType)
    }

    override fun isSourceEquals(source: IAudioSourceInternal?): Boolean {
        if (forceRecreate) return false
        return source is BluetoothAudioSource
    }
}
