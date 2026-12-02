package com.dimadesu.lifestreamer.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import com.dimadesu.lifestreamer.rtmp.audio.ExoPlayerAudioSource
import io.github.thibaultbee.streampack.core.elements.sources.IMediaProjectionSource
import io.github.thibaultbee.streampack.core.interfaces.IWithAudioSource
import io.github.thibaultbee.streampack.core.streamers.single.ISingleStreamer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Manages Bluetooth audio routing and SCO / LE Audio link negotiation
 * for streaming and audio passthrough without requiring Bluetooth runtime permissions.
 *
 * This class encapsulates all Bluetooth HFP/SCO/BLE orchestration logic including:
 * - Device detection and monitoring via AudioManager
 * - Communication device / SCO negotiation and state management
 * - Device connect/disconnect handling via AudioDeviceCallback & communication device listeners
 * - Audio source switching between built-in mic and Bluetooth
 *
 * @param context Application context
 * @param scope CoroutineScope for background operations
 */
class BluetoothAudioManager(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val scoOrchestrator = ScoOrchestrator(context)

    private val scoMutex = Mutex()
    private var scoSwitchJob: Job? = null
    private var reclaimRouteJob: Job? = null
    private var scoDisconnectReceiver: BroadcastReceiver? = null
    private var commDeviceListener: Any? = null // AudioManager.OnCommunicationDeviceChangedListener on API 31+
    private var audioDeviceCallback: AudioDeviceCallback? = null
    private var btDeviceMonitorJob: Job? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var isHandlingDisconnect = false

    /**
     * SCO negotiation state exposed to UI
     */
    enum class ScoState { IDLE, TRYING, USING_BT, FAILED, DISCONNECTED }

    private val _scoStateFlow = MutableStateFlow(ScoState.IDLE)
    val scoStateFlow: StateFlow<ScoState> = _scoStateFlow.asStateFlow()

    /**
     * Tracks if SCO was started specifically for passthrough monitoring
     */
    var scoStartedForPassthrough: Boolean = false
        private set

    /**
     * Apply Bluetooth mic policy at runtime.
     * When enabled: Saves preference and starts SCO orchestration if streaming/monitoring.
     * When disabled: Stops SCO orchestration and reverts to built-in mic.
     *
     * @param enabled Whether to enable Bluetooth mic preference
     * @param streamer Optional streamer instance for audio source switching
     * @param isStreaming Whether mic-based audio is currently active
     */
    fun applyPolicy(enabled: Boolean, streamer: ISingleStreamer?, isStreaming: Boolean, sysAudioTransition: Boolean = false) {
        BluetoothAudioConfig.setEnabled(enabled)

        if (!enabled) {
            // Cancel SCO orchestration and cleanup
            scoSwitchJob?.cancel()
            scoStartedForPassthrough = false

            // Unregister SCO disconnect listeners BEFORE stopping SCO to prevent
            // duplicate recreateMicSource calls from disconnect callbacks/broadcasts
            unregisterScoDisconnectReceiver()
            unregisterBtDeviceCallback()

            // Switch to built-in mic BEFORE stopping SCO to prevent audio routing issues
            if (streamer != null) {
                scope.launch(Dispatchers.Default) {
                    try {
                        val audioStreamer = streamer as? IWithAudioSource
                        val currentSource = audioStreamer?.audioInput?.sourceFlow?.value
                        val isMediaProjectionActive = currentSource is IMediaProjectionSource || currentSource is ExoPlayerAudioSource

                        if (isMediaProjectionActive) {
                            // Non-mic audio is active — just stop SCO/cleanup, don't touch the audio source
                            Log.i(TAG, "applyPolicy disable: Non-mic audio active, only stopping SCO")
                            stopScoAndResetAudio()
                            BluetoothAudioConfig.setPreferredDevice(null)
                            _scoStateFlow.tryEmit(ScoState.IDLE)
                            return@launch
                        }

                        // Step 1: Switch audio source while still on SCO.
                        // Skip when SYS AUDIO is about to take over — setAudioSourceBasedOnVideoSource()
                        // will set MP concurrently, and Step 1's factory create() can race and override it.
                        if (sysAudioTransition) {
                            Log.i(TAG, "applyPolicy disable: Step 1 skipped - SYS AUDIO transition")
                        } else {
                            Log.i(TAG, "applyPolicy disable: Step 1 - switch to built-in mic before SCO stop")
                            audioStreamer?.setAudioSource(ConditionalAudioSourceFactory())
                            delay(200)
                        }

                        // Step 2: Now stop SCO and reset audio mode
                        Log.i(TAG, "applyPolicy disable: Step 2 - stop SCO and reset audio")
                        stopScoAndResetAudio()
                        BluetoothAudioConfig.setPreferredDevice(null)
                        delay(300)

                        // Step 3: Recreate audio source with fresh AudioRecord.
                        // Skip when SYS AUDIO is taking over — ViewModel sets MP via
                        // setAudioSourceBasedOnVideoSource() and any source switch here
                        // would race and override it.
                        // Also re-check at runtime in case SYS AUDIO / ExoPlayer activated during delays.
                        val nowSource = audioStreamer?.audioInput?.sourceFlow?.value
                        val isMediaProjectionNow = nowSource is IMediaProjectionSource || nowSource is ExoPlayerAudioSource
                        if (sysAudioTransition || isMediaProjectionNow) {
                            Log.i(TAG, "applyPolicy disable: Step 3 skipped - SYS AUDIO transition or non-mic source now active")
                        } else {
                            Log.i(TAG, "applyPolicy disable: Step 3 - recreate audio source")
                            audioStreamer?.setAudioSource(ConditionalAudioSourceFactory())
                        }

                        delay(150)
                        _scoStateFlow.tryEmit(ScoState.IDLE)
                    } catch (t: Throwable) {
                        Log.w(TAG, "applyPolicy disable failed: ${t.message}")
                        _scoStateFlow.tryEmit(ScoState.IDLE)
                    }
                }
            } else {
                Log.w(TAG, "applyPolicy disable: No streamer available, just stopping SCO")
                scope.launch(Dispatchers.Default) {
                    try {
                        stopScoAndResetAudio()
                        BluetoothAudioConfig.setPreferredDevice(null)
                        _scoStateFlow.tryEmit(ScoState.IDLE)
                    } catch (t: Throwable) {
                        Log.w(TAG, "applyPolicy disable SCO stop failed: ${t.message}")
                        _scoStateFlow.tryEmit(ScoState.IDLE)
                    }
                }
            }
        } else {
            // If streaming/mic active, attempt SCO orchestration immediately
            if (streamer != null && isStreaming) {
                scoSwitchJob?.cancel()
                scoSwitchJob = scope.launch(Dispatchers.Default) {
                    delay(200)
                    attemptScoNegotiationAndSwitch(streamer)
                }
            } else {
                // Not streaming/monitoring yet - just keep toggle ON
                // BT connection will be attempted when streaming/monitoring starts
                Log.i(TAG, "applyPolicy: BT toggle ON, deferring connection until streaming/monitoring starts")
                _scoStateFlow.tryEmit(ScoState.IDLE)
            }

            // Register device monitoring via AudioManager
            registerBtDeviceCallback()
        }
    }

    /**
     * Called when streaming starts. If BT toggle is ON, attempts to connect BT mic.
     *
     * @param streamer The streamer instance
     */
    fun onStreamingStarted(streamer: ISingleStreamer?) {
        if (!BluetoothAudioConfig.isEnabled()) {
            Log.i(TAG, "onStreamingStarted: BT toggle is OFF, skipping")
            return
        }

        if (streamer == null) {
            Log.w(TAG, "onStreamingStarted: streamer is null")
            return
        }

        Log.i(TAG, "onStreamingStarted: BT toggle is ON, attempting SCO negotiation")
        scoSwitchJob?.cancel()
        scoSwitchJob = scope.launch(Dispatchers.Default) {
            delay(200)
            attemptScoNegotiationAndSwitch(streamer)
        }
    }

    /**
     * Attempt SCO negotiation and switch streamer's audio source to Bluetooth.
     * This is the main orchestration flow for streaming scenarios.
     */
    suspend fun attemptScoNegotiationAndSwitch(streamerInstance: ISingleStreamer?) {
        if (streamerInstance == null || !BluetoothAudioConfig.isEnabled()) {
            Log.i(TAG, "SCO orchestration skipped: streamer=$streamerInstance enabled=${BluetoothAudioConfig.isEnabled()}")
            return
        }

        // Detect or use cached preferred input device
        var preferred = BluetoothAudioConfig.getPreferredDevice()
        if (preferred == null) {
            val btDevice = scoOrchestrator.detectBtInputDevice()
            if (btDevice != null) {
                BluetoothAudioConfig.setPreferredDevice(btDevice)
                preferred = btDevice
                Log.i(TAG, "SCO orchestration: detected BT input device id=${btDevice.id}")
            } else {
                Log.i(TAG, "SCO orchestration: no BT input device detected yet")
            }
        }

        scoMutex.withLock {
            _scoStateFlow.tryEmit(ScoState.TRYING)

            // Check if already using Bluetooth source
            val audioInput = (streamerInstance as? IWithAudioSource)?.audioInput
            val currentSource = audioInput?.sourceFlow?.value
            if (currentSource is BluetoothAudioSource) {
                if (scoOrchestrator.isScoActive()) {
                    Log.i(TAG, "SCO orchestration: audio source already Bluetooth and SCO active - verifying")
                    registerScoDisconnectReceiver(streamerInstance)
                    verifyAndEmitUsingBtOrFail(1200)
                    return
                }
                Log.i(TAG, "SCO orchestration: audio source is Bluetooth but SCO is inactive - restarting SCO")
            }

            Log.i(TAG, "SCO orchestration: starting negotiation for device id=${preferred?.id ?: -1}")

            val connected = scoOrchestrator.startScoAndWait(4000)
            if (!connected) {
                Log.i(TAG, "SCO orchestration: SCO did not connect")
                scoOrchestrator.stopScoQuietly()
                recreateMicSource(streamerInstance)
                _scoStateFlow.tryEmit(ScoState.FAILED)
                return
            }

            // Refresh preferred input device after SCO/communication link is active
            if (preferred == null) {
                preferred = scoOrchestrator.detectBtInputDevice()
                if (preferred != null) {
                    BluetoothAudioConfig.setPreferredDevice(preferred)
                }
            }

            if (currentSource !is BluetoothAudioSource) {
                Log.i(TAG, "SCO orchestration: SCO connected - switching audio source to Bluetooth")

                // Switch to Bluetooth source
                try {
                    (streamerInstance as? IWithAudioSource)?.setAudioSource(
                        BluetoothAudioSourceFactory(preferred)
                    )
                    Log.i(TAG, "SCO orchestration: setAudioSource called for Bluetooth factory")
                } catch (t: Throwable) {
                    Log.w(TAG, "SCO orchestration: setAudioSource failed: ${t.message}")
                    _scoStateFlow.tryEmit(ScoState.FAILED)
                    return
                }
            } else {
                Log.i(TAG, "SCO orchestration: SCO reconnected for existing Bluetooth audio source")
            }

        // Register disconnect monitoring and verify routing
            registerScoDisconnectReceiver(streamerInstance)
            if (!verifyAndEmitUsingBtOrFail(2000)) {
                unregisterScoDisconnectReceiver()
                stopScoAndResetAudio()
                recreateMicSource(streamerInstance)
            }
        }
    }

    /**
     * Start SCO for passthrough/monitoring use case.
     * @return true if SCO was started successfully
     */
    suspend fun startScoForPassthrough(): Boolean {
        if (!BluetoothAudioConfig.isEnabled()) return false

        _scoStateFlow.tryEmit(ScoState.TRYING)

        var btDevice = scoOrchestrator.detectBtInputDevice()
        if (btDevice == null && !scoOrchestrator.isHeadsetConnected()) {
            Log.i(TAG, "Passthrough SCO: no BT input/communication device detected")
            BluetoothAudioConfig.setPreferredDevice(null)
            _scoStateFlow.tryEmit(ScoState.FAILED)
            return false
        }

        val connected = scoOrchestrator.startScoAndWait(4000)
        if (!connected) {
            Log.i(TAG, "Passthrough SCO: SCO did not connect")
            scoOrchestrator.stopScoQuietly()
            BluetoothAudioConfig.setPreferredDevice(null)
            _scoStateFlow.tryEmit(ScoState.FAILED)
            return false
        }

        if (btDevice == null) {
            btDevice = scoOrchestrator.detectBtInputDevice()
        }
        BluetoothAudioConfig.setPreferredDevice(btDevice)

        // Set audio mode for better routing
        setAudioMode(AudioManager.MODE_IN_COMMUNICATION)

        // Verify routing before marking passthrough SCO active
        if (!verifyAndEmitUsingBtOrFail(2000)) {
            stopScoAndResetAudio()
            BluetoothAudioConfig.setPreferredDevice(null)
            return false
        }

        scoStartedForPassthrough = true
        Log.i(TAG, "Passthrough SCO: connected and verified successfully")
        return true
    }

    /**
     * Stop SCO that was started for passthrough.
     */
    fun stopScoForPassthrough() {
        if (scoStartedForPassthrough) {
            unregisterScoDisconnectReceiver()
            stopScoAndResetAudio()
            scoStartedForPassthrough = false
            _scoStateFlow.tryEmit(ScoState.IDLE)
            Log.i(TAG, "Stopped SCO that was started for passthrough")
        }
    }

    /**
     * Check whether Bluetooth SCO / communication routing is currently active.
     */
    fun isScoActive(): Boolean = scoOrchestrator.isScoActive()

    /**
     * Tear down the Bluetooth communication device / SCO link if neither streaming,
     * VU-meter preview capture, nor audio passthrough monitoring is actively using the BT mic,
     * while keeping the user's BT mic preference enabled for the next stream or resume.
     */
    fun releaseScoIfIdle(streamer: ISingleStreamer?, isPassthroughRunning: Boolean, isReconnecting: Boolean = false) {
        if (!BluetoothAudioConfig.isEnabled()) return
        if (isReconnecting) {
            Log.d(TAG, "releaseScoIfIdle: keeping SCO active during reconnection")
            return
        }

        val audioInput = (streamer as? IWithAudioSource)?.audioInput
        val currentSource = audioInput?.sourceFlow?.value
        val isStreamOrCaptureUsingBt = audioInput != null &&
            currentSource is BluetoothAudioSource &&
            (audioInput.isStreamingFlow.value || audioInput.isCapturingFlow.value)

        if (isStreamOrCaptureUsingBt || isPassthroughRunning) {
            Log.d(
                TAG,
                "releaseScoIfIdle: keeping SCO active (streamOrCaptureUsingBt=$isStreamOrCaptureUsingBt, passthrough=$isPassthroughRunning)"
            )
            return
        }

        scoSwitchJob?.cancel()
        // Unregister disconnect listeners BEFORE stopping SCO so our own idle teardown
        // is not treated as an unexpected headset disconnect (which would flip the user toggle off).
        unregisterScoDisconnectReceiver()
        scoStartedForPassthrough = false

        val hadScoActive = scoOrchestrator.isScoActive()
        stopScoAndResetAudio()
        if (hadScoActive) {
            Log.i(TAG, "releaseScoIfIdle: no active stream/capture/passthrough using BT - stopped SCO/communication route")
        }
        _scoStateFlow.tryEmit(ScoState.IDLE)
    }

    /**
     * Verify actual platform routing before emitting USING_BT state.
     * Uses ScoOrchestrator.isScoActive() which handles API-level differences.
     *
     * @param timeoutMs Maximum time to wait for verification
     * @param pollMs Polling interval
     * @return true if verification succeeded and USING_BT emitted, false if FAILED emitted
     */
    private suspend fun verifyAndEmitUsingBtOrFail(timeoutMs: Long = 2000, pollMs: Long = 250): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        var attempt = 0

        while (System.currentTimeMillis() < deadline) {
            attempt++
            val isScoActive = try { scoOrchestrator.isScoActive() } catch (_: Throwable) { false }

            Log.d(TAG, "verifyAndEmitUsingBtOrFail: attempt=$attempt isScoActive=$isScoActive")

            if (isScoActive) {
                _scoStateFlow.tryEmit(ScoState.USING_BT)
                Log.i(TAG, "verifyAndEmitUsingBtOrFail: confirmed active SCO/communication routing - emitted USING_BT")
                return true
            }
            delay(pollMs)
        }

        Log.i(TAG, "verifyAndEmitUsingBtOrFail: failed to confirm SCO routing after ${timeoutMs}ms - emitting FAILED")
        _scoStateFlow.tryEmit(ScoState.FAILED)
        return false
    }

    /**
     * Register receiver and communication device listener to monitor SCO / communication route
     * disconnection during streaming.
     */
    @Suppress("DEPRECATION")
    private fun registerScoDisconnectReceiver(streamerInstance: ISingleStreamer?) {
        if (scoDisconnectReceiver == null) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    intent?.let { i ->
                        if (i.action == AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED) {
                            val state = i.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_STATE, -1)
                            val prevState = i.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_PREVIOUS_STATE, -1)
                            // Ignore initial sticky DISCONNECTED broadcast if SCO wasn't previously connected
                            if (state == AudioManager.SCO_AUDIO_STATE_DISCONNECTED &&
                                prevState == AudioManager.SCO_AUDIO_STATE_CONNECTED
                            ) {
                                Log.i(TAG, "SCO disconnect broadcast detected - reverting to microphone source")
                                handleScoDisconnect(streamerInstance)
                            }
                        }
                    }
                }
            }

            val filter = IntentFilter(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED)
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            scoDisconnectReceiver = receiver
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && commDeviceListener == null) {
            try {
                val audioManager = getAudioManager()
                if (audioManager != null) {
                    val listener = AudioManager.OnCommunicationDeviceChangedListener { device ->
                        if (!BluetoothAudioConfig.isEnabled()) return@OnCommunicationDeviceChangedListener
                        val isBt = device != null && ScoOrchestrator.isBluetoothVoiceDeviceType(device.type)
                        if (!isBt && _scoStateFlow.value == ScoState.USING_BT) {
                            if (device != null) {
                                // Communication route moved to a non-BT device (e.g. USB audio / wired headset
                                // hotplug when connecting or disconnecting a UVC camera, or earpiece during
                                // USB device removal). If the BT headset is still available, reclaim the BT
                                // communication route instead of treating it as a BT mic disconnect.
                                Log.i(
                                    TAG,
                                    "Communication device preempted by non-BT device (type=${device.type}, name=${device.productName}) - checking if BT headset is still available"
                                )
                                reclaimBtRouteOrDisconnect(streamerInstance)
                            } else {
                                Log.i(TAG, "Communication device cleared (null) while USING_BT - reverting to microphone source")
                                handleScoDisconnect(streamerInstance)
                            }
                        }
                    }
                    audioManager.addOnCommunicationDeviceChangedListener(context.mainExecutor, listener)
                    commDeviceListener = listener
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to register OnCommunicationDeviceChangedListener: ${t.message}")
            }
        }
    }

    /**
     * Re-assert the Bluetooth communication device when Android switches the communication route
     * to another newly attached/detached audio peripheral (such as a USB camera's audio interface).
     * Falls back to [handleScoDisconnect] only if the BT headset is gone or refuses routing.
     */
    @androidx.annotation.RequiresApi(Build.VERSION_CODES.S)
    private fun reclaimBtRouteOrDisconnect(streamerInstance: ISingleStreamer?) {
        if (isHandlingDisconnect) return
        reclaimRouteJob?.cancel()
        reclaimRouteJob = scope.launch(Dispatchers.Default) {
            // Brief settle delay for USB/wired audio topology updates to finish
            delay(150)
            if (!BluetoothAudioConfig.isEnabled() || isHandlingDisconnect) return@launch

            val audioManager = getAudioManager() ?: return@launch
            val currentComm = try { audioManager.communicationDevice } catch (_: Throwable) { null }
            if (currentComm != null && ScoOrchestrator.isBluetoothVoiceDeviceType(currentComm.type)) {
                Log.d(TAG, "reclaimBtRouteOrDisconnect: BT communication device already restored")
                return@launch
            }

            val btCommDevice = scoOrchestrator.detectBtCommunicationDevice(audioManager)
            if (btCommDevice == null) {
                Log.i(TAG, "reclaimBtRouteOrDisconnect: BT headset no longer available - handling disconnect")
                handleScoDisconnect(streamerInstance)
                return@launch
            }

            val restored = try {
                audioManager.setCommunicationDevice(btCommDevice)
            } catch (t: Throwable) {
                Log.w(TAG, "reclaimBtRouteOrDisconnect: setCommunicationDevice threw: ${t.message}")
                false
            }

            if (restored) {
                // Confirm the route stays on BT (guards against earbuds deliberately dropping HFP)
                delay(400)
                if (!BluetoothAudioConfig.isEnabled()) return@launch
                if (scoOrchestrator.isScoActive()) {
                    Log.i(TAG, "reclaimBtRouteOrDisconnect: successfully reclaimed BT route (${btCommDevice.productName})")
                    _scoStateFlow.tryEmit(ScoState.USING_BT)
                    return@launch
                }
            }

            Log.i(TAG, "reclaimBtRouteOrDisconnect: could not keep BT communication route - reverting to microphone")
            handleScoDisconnect(streamerInstance)
        }
    }

    /**
     * Handle SCO disconnection by reverting to built-in mic.
     * Guarded against multiple concurrent invocations (Android sends several broadcasts/callbacks).
     */
    private fun handleScoDisconnect(streamerInstance: ISingleStreamer?) {
        if (isHandlingDisconnect) return
        isHandlingDisconnect = true
        _scoStateFlow.tryEmit(ScoState.DISCONNECTED)
        scope.launch(Dispatchers.Default) {
            try {
                stopScoAndResetAudio()
                delay(250)
                recreateMicSource(streamerInstance)
                delay(150)
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to revert to mic on SCO disconnect: ${t.message}")
            } finally {
                isHandlingDisconnect = false
                _scoStateFlow.tryEmit(ScoState.IDLE)
            }
        }
    }

    /**
     * Register AudioDeviceCallback to monitor Bluetooth audio device connect/disconnect events
     * without requiring BLUETOOTH_CONNECT permission.
     */
    private fun registerBtDeviceCallback() {
        if (audioDeviceCallback != null) return

        val audioManager = getAudioManager()
        if (audioManager != null) {
            val callback = object : AudioDeviceCallback() {
                override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                    val hadBtRemoved = removedDevices?.any { d ->
                        try {
                            ScoOrchestrator.isBluetoothVoiceDeviceType(d.type)
                        } catch (_: Throwable) {
                            false
                        }
                    } ?: false
                    if (hadBtRemoved) {
                        Log.d(TAG, "AudioDeviceCallback: BT voice device removed")
                        handleDeviceDisconnect()
                    }
                }
            }
            try {
                audioManager.registerAudioDeviceCallback(callback, mainHandler)
                audioDeviceCallback = callback
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to register AudioDeviceCallback: ${t.message}")
            }
        }

        // Start polling monitor as fallback
        startDeviceMonitor()
    }

    /**
     * Handle Bluetooth device disconnection.
     */
    private fun handleDeviceDisconnect() {
        scope.launch(Dispatchers.Default) {
            try {
                val btDevice = scoOrchestrator.detectBtInputDevice()
                val headsetConnected = btDevice != null || scoOrchestrator.isHeadsetConnected()

                Log.d(TAG, "BT device disconnect check: btDevice=${btDevice?.id ?: -1}, headsetConnected=$headsetConnected")

                if (!headsetConnected) {
                    Log.i(TAG, "BT device disconnected and no BT input remains - reverting policy")
                    revertPolicy()

                    if (scoStartedForPassthrough) {
                        stopScoForPassthrough()
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "BT device disconnect handling failed: ${t.message}")
            }
        }
    }

    /**
     * Start background job to poll for device presence (fallback for missed callbacks).
     */
    private fun startDeviceMonitor() {
        btDeviceMonitorJob?.cancel()
        btDeviceMonitorJob = scope.launch(Dispatchers.Default) {
            var consecutiveMisses = 0
            while (true) {
                try {
                    val headsetConnected = scoOrchestrator.isHeadsetConnected()

                    if (headsetConnected) {
                        consecutiveMisses = 0
                    } else {
                        consecutiveMisses++
                        Log.d(TAG, "BT monitor: no device found (misses=$consecutiveMisses)")
                    }

                    if (consecutiveMisses >= 2) {
                        Log.i(TAG, "BT monitor: device missing for multiple checks - reverting policy")
                        revertPolicy()
                        if (scoStartedForPassthrough) {
                            stopScoForPassthrough()
                        }
                        break
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "BT monitor error: ${t.message}")
                }
                delay(2000)
            }
        }
    }

    /**
     * Unregister AudioDeviceCallback and stop device monitor job.
     */
    private fun unregisterBtDeviceCallback() {
        try {
            val audioManager = getAudioManager()
            audioDeviceCallback?.let { audioManager?.unregisterAudioDeviceCallback(it) }
        } catch (_: Throwable) {}
        audioDeviceCallback = null

        btDeviceMonitorJob?.cancel()
        btDeviceMonitorJob = null
    }

    /**
     * Unregister SCO disconnect receiver and communication device listener.
     */
    private fun unregisterScoDisconnectReceiver() {
        reclaimRouteJob?.cancel()
        reclaimRouteJob = null

        try {
            scoDisconnectReceiver?.let { context.unregisterReceiver(it) }
        } catch (_: Throwable) {}
        scoDisconnectReceiver = null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                val listener = commDeviceListener as? AudioManager.OnCommunicationDeviceChangedListener
                if (listener != null) {
                    getAudioManager()?.removeOnCommunicationDeviceChangedListener(listener)
                }
            } catch (_: Throwable) {}
            commDeviceListener = null
        }
    }

    /**
     * Cleanup all Bluetooth resources and callbacks.
     */
    fun cleanup() {
        scoSwitchJob?.cancel()
        unregisterScoDisconnectReceiver()
        unregisterBtDeviceCallback()
        stopScoAndResetAudio()
    }

    /**
     * Revert Bluetooth policy (disable and emit FAILED).
     */
    private fun revertPolicy() {
        BluetoothAudioConfig.setEnabled(false)
        BluetoothAudioConfig.setPreferredDevice(null)
        _scoStateFlow.tryEmit(ScoState.FAILED)
    }

    /**
     * Stop SCO and restore normal audio routing.
     * Uses ScoOrchestrator to handle API-level differences.
     */
    private fun stopScoAndResetAudio() {
        scoOrchestrator.stopScoQuietly()
        Log.d(TAG, "stopScoQuietly called via ScoOrchestrator")

        // Reset audio mode to normal
        setAudioMode(AudioManager.MODE_NORMAL)
        Log.d(TAG, "Audio mode set to NORMAL")
    }

    /**
     * Set AudioManager mode.
     */
    private fun setAudioMode(mode: Int) {
        try {
            getAudioManager()?.mode = mode
        } catch (_: Throwable) {}
    }

    /**
     * Get AudioManager instance.
     */
    private fun getAudioManager(): AudioManager? {
        return try {
            context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Recreate microphone audio source to ensure clean session.
     */
    private fun recreateMicSource(streamerInstance: ISingleStreamer?) {
        try {
            Log.i(TAG, "Recreating mic source to ensure clean audio session")
            scope.launch(Dispatchers.Default) {
                try {
                    val audioInput = (streamerInstance as? IWithAudioSource)?.audioInput
                    // Don't overwrite MediaProjection or ExoPlayer audio source
                    val currentSource = audioInput?.sourceFlow?.value
                    if (currentSource is IMediaProjectionSource || currentSource is ExoPlayerAudioSource) {
                        Log.i(TAG, "Recreate mic source: skipped - non-mic audio source is active")
                        return@launch
                    }
                    (streamerInstance as? IWithAudioSource)?.setAudioSource(
                        ConditionalAudioSourceFactory()
                    )
                    Log.i(TAG, "Recreate mic source: USB-aware auto-detect")
                } catch (t: Throwable) {
                    Log.w(TAG, "Recreate mic source failed: ${t.message}")
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Recreate mic source outer failed: ${t.message}")
        }
    }

    companion object {
        private const val TAG = "BluetoothAudioManager"
    }
}
