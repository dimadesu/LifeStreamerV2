package com.dimadesu.lifestreamer.ui.main.audio

import android.app.Application
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import android.os.Build
import android.util.Log
import com.dimadesu.lifestreamer.audio.BluetoothAudioSource
import com.dimadesu.lifestreamer.audio.MicrophoneAudioSource
import com.dimadesu.lifestreamer.models.AudioDebugInfo
import com.dimadesu.lifestreamer.rtmp.audio.ExoPlayerAudioSource
import com.dimadesu.lifestreamer.rtmp.audio.RtmpAudioBridge
import io.github.thibaultbee.streampack.core.elements.sources.IMediaProjectionSource
import io.github.thibaultbee.streampack.core.streamers.single.SingleStreamer

/**
 * Reads the live audio configuration from the streamer and from the system's active recording
 * configurations (what the HAL is really using).
 */
class AudioDebugInfoReader(private val application: Application) {

    /**
     * @return the current debug info, or null when the streamer or its audio config is unavailable.
     */
    fun read(streamer: SingleStreamer?): AudioDebugInfo? {
        if (streamer == null) {
            Log.d(TAG, "Cannot refresh audio debug info - streamer not available")
            return null
        }

        if (streamer.audioConfigFlow.value == null) {
            Log.d(TAG, "Cannot refresh audio debug info - audio config not available")
            return null
        }

        // Determine audio source type using type checking instead of class names
        val audioSource = streamer.audioInput.sourceFlow.value
        if (audioSource is ExoPlayerAudioSource) {
            val cfg = audioSource.configuredConfig
            val inRate = RtmpAudioBridge.inputSampleRate
            val inCh = RtmpAudioBridge.inputChannelCount
            val systemDesc = if (RtmpAudioBridge.hasActiveInput && inRate > 0 && inCh > 0) {
                val chLabel = when (inCh) {
                    1 -> "Mono"
                    2 -> "Stereo"
                    else -> "${inCh}ch"
                }
                "ExoPlayer (${inRate}Hz $chLabel)"
            } else {
                "ExoPlayer (Waiting for stream)"
            }
            return AudioDebugInfo(
                audioSource = "EXOPLAYER",
                actualSystemSource = systemDesc,
                sampleRate = cfg?.sampleRate,
                bitFormat = cfg?.byteFormat,
                channelConfig = cfg?.channelConfig,
                noiseSuppression = false,
                acousticEchoCanceler = false,
                automaticGainControl = false,
                hasActiveRecording = true
            )
        }
        val audioSourceType = when {
            audioSource is BluetoothAudioSource -> "BLUETOOTH"
            audioSource is IMediaProjectionSource -> "MEDIA PROJECTION"
            audioSource != null -> "MICROPHONE" // Any other audio source is microphone-based
            else -> "UNKNOWN"
        }

        val configs = try {
            val audioManager = application.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            audioManager.activeRecordingConfigurations
        } catch (e: Exception) {
            Log.w(TAG, "Failed to get active recording configurations: ${e.message}")
            emptyList()
        }
        val activeSessionId = when (audioSource) {
            is BluetoothAudioSource -> audioSource.getAudioSessionId()
            is MicrophoneAudioSource -> audioSource.getAudioSessionId()
            else -> null
        }
        val ourConfig = if (activeSessionId != null) {
            configs.firstOrNull { it.clientAudioSessionId == activeSessionId } ?: configs.firstOrNull()
        } else {
            configs.firstOrNull()
        }

        val actualSystemSource = ourConfig?.let { config ->
            val clientName = audioSourceName(config.clientAudioSource)
            val actualAudioSource = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                config.audioSource
            } else {
                config.clientAudioSource
            }
            val actualName = audioSourceName(actualAudioSource)
            if (config.clientAudioSource != actualAudioSource) {
                "Requested: $clientName → Actual: $actualName"
            } else {
                actualName
            }
        }

        var hasNS: Boolean? = null
        var hasAEC: Boolean? = null
        var hasAGC: Boolean? = null
        var actualSampleRate: Int? = null
        var actualChannelMask: Int? = null
        var actualFormat: Int? = null
        var hasActiveRecording = false

        val routedDeviceInfo: AudioDeviceInfo? = when (audioSource) {
            is BluetoothAudioSource -> audioSource.getRoutedDevice()
            is MicrophoneAudioSource -> audioSource.getRoutedDevice()
            else -> null
        } ?: try { ourConfig?.audioDevice } catch (_: Throwable) { null }
        val routedDeviceDisplay = routedDeviceInfo?.let { formatAudioDevice(it) }

        if (ourConfig != null) {
            try {
                val systemFormat = ourConfig.format
                actualSampleRate = systemFormat.sampleRate
                actualChannelMask = systemFormat.channelMask
                actualFormat = systemFormat.encoding

                val effectsToCheck = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    // Prefer effects (what's actually running), fall back to requested effects.
                    try {
                        ourConfig.effects
                    } catch (e: Exception) {
                        ourConfig.clientEffects
                    }
                } else {
                    null
                }
                if (effectsToCheck != null) {
                    hasNS = effectsToCheck.any { it.type == AudioEffect.EFFECT_TYPE_NS }
                    hasAEC = effectsToCheck.any { it.type == AudioEffect.EFFECT_TYPE_AEC }
                    hasAGC = effectsToCheck.any { it.type == AudioEffect.EFFECT_TYPE_AGC }
                }
                hasActiveRecording = true

                Log.d(
                    TAG,
                    "Audio config from system: SR=$actualSampleRate, CH=$actualChannelMask, " +
                        "FMT=$actualFormat, Routed=$routedDeviceDisplay, Effects: NS=$hasNS, AEC=$hasAEC, AGC=$hasAGC " +
                        if (effectsToCheck != null) "(from ${effectsToCheck.size} effects)" else ""
                )
            } catch (e: Exception) {
                Log.w(TAG, "Failed to get audio effects and format: ${e.message}")
                hasNS = null
                hasAEC = null
                hasAGC = null
                actualSampleRate = null
                actualChannelMask = null
                actualFormat = null
                hasActiveRecording = false
            }
        } else {
            Log.d(TAG, "No active recording configurations found")
        }

        return AudioDebugInfo(
            audioSource = audioSourceType,
            actualSystemSource = actualSystemSource,
            sampleRate = actualSampleRate,
            bitFormat = actualFormat,
            channelConfig = actualChannelMask,
            noiseSuppression = hasNS,
            acousticEchoCanceler = hasAEC,
            automaticGainControl = hasAGC,
            hasActiveRecording = hasActiveRecording,
            routedDevice = routedDeviceDisplay
        )
    }

    companion object {
        private const val TAG = "AudioDebugInfoReader"

        private fun formatAudioDevice(device: AudioDeviceInfo): String {
            val typeLabel = when (device.type) {
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "BT SCO"
                AudioDeviceInfo.TYPE_BLE_HEADSET -> "BT LE"
                AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_ACCESSORY -> "USB"
                AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Wired"
                AudioDeviceInfo.TYPE_BUILTIN_MIC -> "Built-in"
                else -> "Type ${device.type}"
            }
            val name = try { device.productName?.toString()?.trim() } catch (_: Throwable) { null }
            return if (!name.isNullOrEmpty() && !name.equals(typeLabel, ignoreCase = true)) {
                "$name ($typeLabel)"
            } else {
                typeLabel
            }
        }

        /**
         * Converts a MediaRecorder.AudioSource constant to a readable name.
         */
        fun audioSourceName(source: Int): String = when (source) {
            0 -> "DEFAULT"
            1 -> "MIC"
            5 -> "CAMCORDER"
            6 -> "VOICE_RECOGNITION"
            7 -> "VOICE_COMMUNICATION"
            9 -> "UNPROCESSED"
            10 -> "VOICE_PERFORMANCE"
            else -> "UNKNOWN ($source)"
        }
    }
}
