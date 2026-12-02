package com.dimadesu.lifestreamer.audio

import android.Manifest
import android.content.Context
import android.media.AudioManager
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
    private var scoStarted = false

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

        audioRecord = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val audioFormat = AudioFormat.Builder()
                .setEncoding(config.byteFormat)
                .setSampleRate(config.sampleRate)
                .setChannelMask(config.channelConfig)
                .build()

            Log.i(TAG, "Creating AudioRecord with audioSourceType=$audioSourceType")
            
            val record = AudioRecord.Builder()
                .setAudioFormat(audioFormat)
                .setBufferSizeInBytes(_bufferSize)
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
        // If a Bluetooth SCO device is preferred, attempt to start SCO and route audio.
        try {
            currentPreferredDevice?.let { device ->
                val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                // Do not change AudioManager.mode here; keep MODE_NORMAL to avoid residual routing issues

                // Start SCO - use modern API on Android S+, legacy on older versions
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        // On Android S+, setCommunicationDevice() requires a sink communication device
                        val commDevice = ScoOrchestrator.findMatchingBtCommunicationDevice(audioManager, device)
                        if (commDevice != null) {
                            val currentComm = audioManager.communicationDevice
                            if (currentComm?.id == commDevice.id) {
                                Log.d(TAG, "Communication device already active for ${commDevice.productName}")
                                scoStarted = true
                            } else {
                                val result = audioManager.setCommunicationDevice(commDevice)
                                Log.i(TAG, "setCommunicationDevice result=$result for device=${commDevice.productName}")
                                scoStarted = result
                            }
                        } else {
                            Log.w(TAG, "No BT communication sink device found in availableCommunicationDevices")
                        }
                    } else {
                        // On older versions, avoid duplicate startBluetoothSco() calls when SCO is already on
                        // (some older Android builds reference-count SCO starts per client).
                        @Suppress("DEPRECATION")
                        val alreadyOn = try { audioManager.isBluetoothScoOn } catch (_: Throwable) { false }
                        if (alreadyOn) {
                            Log.d(TAG, "Bluetooth SCO already active (pre-S), skipping duplicate startBluetoothSco()")
                            scoStarted = true
                        } else {
                            Log.i(TAG, "Calling startBluetoothSco() (pre-S)")
                            @Suppress("DEPRECATION")
                            audioManager.startBluetoothSco()
                            scoStarted = true
                        }
                    }
                } catch (e: Throwable) {
                    android.util.Log.w("BluetoothAudioSource", "Failed to start SCO: ${e.message}")
                }
            }
        } catch (_: Throwable) {}
        
        // If we started SCO on pre-S, wait for it to become connected before starting recording.
        if (scoStarted && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            val connected = waitForScoConnected(context, 3000)
            if (!connected) {
                // SCO didn't connect in time; still try to record but log.
                try { android.util.Log.w("BluetoothAudioSource", "SCO did not connect before timeout") } catch (_: Throwable) {}
            }
        }

        ar.startRecording()
        _isStreamingFlow.tryEmit(true)
        getRoutedDevice()?.let { routed ->
            Log.i(TAG, "startStream: initial routedDevice=${routed.productName} (type=${routed.type})")
        }
    }

    /**
     * Wait for SCO to become connected (legacy API only, pre-Android S).
     * Uses deprecated isBluetoothScoOn property which is only used on older Android versions.
     */
    @Suppress("DEPRECATION")
    private suspend fun waitForScoConnected(context: Context, timeoutMs: Long): Boolean {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            try {
                if (audioManager.isBluetoothScoOn) return true
            } catch (_: Throwable) {}
            kotlinx.coroutines.delay(200)
        }
        return false
    }

    override suspend fun stopStream() {
        val ar = audioRecord ?: return
        if (ar.recordingState != AudioRecord.RECORDSTATE_RECORDING) return
        ar.stop()
        _isStreamingFlow.tryEmit(false)

        // Stop SCO if we started it
        stopScoIfNeeded()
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
        // Ensure SCO stopped on release (when BT policy is disabled)
        stopScoIfNeeded()
        scoStarted = false
    }

    /**
     * Stop SCO/communication device if we started it.
     * Uses modern API on Android S+, legacy on older versions.
     */
    private fun stopScoIfNeeded() {
        if (!scoStarted) return

        // If Bluetooth mic policy is still enabled (e.g., AudioPassthroughManager is still
        // monitoring BT mic, or BluetoothAudioSource is being recreated with new audio settings),
        // do NOT tear down the process-wide communication device / SCO link here.
        // Keep scoStarted = true until release() or policy disable so a later release() after
        // policy disable can still clean up if needed.
        if (BluetoothAudioConfig.isEnabled()) {
            Log.i(TAG, "stopScoIfNeeded: keeping communication device/SCO active because BT policy is still enabled")
            return
        }
        scoStarted = false

        try {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // On Android S+, use clearCommunicationDevice()
                audioManager.clearCommunicationDevice()
                Log.i(TAG, "clearCommunicationDevice called")
            } else {
                // On older versions, use deprecated stopBluetoothSco()
                @Suppress("DEPRECATION")
                audioManager.stopBluetoothSco()
                Log.i(TAG, "stopBluetoothSco called (pre-S)")
            }
            try { audioManager.mode = AudioManager.MODE_NORMAL } catch (_: Throwable) {}
        } catch (e: Throwable) {
            Log.w(TAG, "Failed to stop SCO: ${e.message}")
        }
    }

    override fun fillAudioFrame(buffer: ByteBuffer): Long {
        val ar = requireNotNull(audioRecord) { "Audio source is not initialized" }
        if (ar.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            throw IllegalStateException("Audio source is not recording")
        }

        val length = ar.read(buffer, buffer.remaining())
        if (length > 0) {
            return System.nanoTime() / 1000L
        } else {
            throw IllegalArgumentException("AudioRecord read error: $length")
        }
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
