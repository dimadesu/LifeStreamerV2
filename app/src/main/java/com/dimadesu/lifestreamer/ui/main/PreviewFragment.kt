/*
 * Copyright (C) 2021 Thibault B.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.dimadesu.lifestreamer.ui.main

import android.Manifest
import android.annotation.SuppressLint
import io.github.thibaultbee.streampack.core.elements.sources.video.camera.CameraSettings
import io.github.thibaultbee.streampack.core.interfaces.setCameraId
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresPermission
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import com.dimadesu.lifestreamer.ApplicationConstants
import com.dimadesu.lifestreamer.R
import com.dimadesu.lifestreamer.models.StreamOrientation
import com.dimadesu.lifestreamer.models.StreamStatus
import com.dimadesu.lifestreamer.ui.main.compose.CameraControlsBottomDrawer
import com.dimadesu.lifestreamer.ui.main.compose.RtmpSettingsBottomDrawer
import com.dimadesu.lifestreamer.ui.main.audio.AudioSourceBottomDrawer
import com.dimadesu.lifestreamer.ui.main.endpoint.EndpointSettingsBottomDrawer
import com.dimadesu.lifestreamer.ui.main.video.VideoSettingsBottomDrawer
import com.dimadesu.lifestreamer.ui.main.compose.SourceControlsBar
import com.dimadesu.lifestreamer.ui.main.compose.SrtlaStatsBottomDrawer
import com.dimadesu.lifestreamer.ui.main.compose.StatusOverlay
import com.dimadesu.lifestreamer.ui.main.compose.TopLeftControlsBar
import com.dimadesu.lifestreamer.ui.main.compose.TopRightControlsBar
import com.dimadesu.lifestreamer.ui.help.FaqHelpActivity
import com.dimadesu.lifestreamer.ui.help.KnownIssuesActivity
import com.dimadesu.lifestreamer.ui.help.RtmpHelpActivity
import com.dimadesu.lifestreamer.ui.help.SrtHelpActivity
import com.dimadesu.lifestreamer.ui.help.UvcHelpActivity
import com.dimadesu.lifestreamer.ui.theme.LifeStreamerTheme
import com.dimadesu.lifestreamer.utils.DialogUtils
import com.dimadesu.lifestreamer.utils.PermissionManager
import com.dimadesu.lifestreamer.utils.NetworkUtils
import io.github.thibaultbee.streampack.core.interfaces.IStreamer
import io.github.thibaultbee.streampack.core.interfaces.IWithVideoSource
import io.github.thibaultbee.streampack.core.elements.sources.video.IPreviewableSource
import io.github.thibaultbee.streampack.core.streamers.single.SingleStreamer
import io.github.thibaultbee.streampack.ui.views.PreviewView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import android.widget.Toast

class PreviewFragment : Fragment() {
    private var previewContainer: FrameLayout? = null
    private var previewView: PreviewView? = null

    private val previewViewModel: PreviewViewModel by viewModels {
        PreviewViewModelFactory(requireActivity().application)
    }

    // Remember the orientation AND rotation that was locked when streaming started
    // This allows us to restore the exact same orientation when returning from background
    private var rememberedLockedOrientation: Int? = null
    private var rememberedRotation: Int? = null
    private var pendingLocalNetworkRtmpIndex: Int? = null

    // MediaProjection permission launcher - connects to MediaProjectionHelper
    private lateinit var mediaProjectionLauncher: ActivityResultLauncher<Intent>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Initialize MediaProjection launcher with helper
        mediaProjectionLauncher = previewViewModel.mediaProjectionHelper.registerLauncher(this)
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        val hostContext = requireContext()
        val preview = PreviewView(hostContext).apply {
            enableZoomOnPinch = true
            position = PreviewView.Position.CENTER
            scaleMode = PreviewView.ScaleMode.FIT
        }
        val frameContainer = FrameLayout(hostContext).apply {
            clipChildren = false
            clipToPadding = false
            addView(
                preview,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    Gravity.CENTER
                )
            )
            addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
                val widthChanged = (right - left) != (oldRight - oldLeft)
                val heightChanged = (bottom - top) != (oldBottom - oldTop)
                if (widthChanged || heightChanged) {
                    updatePreviewTransform()
                }
            }
        }
        previewView = preview
        previewContainer = frameContainer

        val rootView = ComposeView(hostContext).apply {
            keepScreenOn = true
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                LifeStreamerTheme {
                    // MaterialTheme sets LocalTextStyle to bodyLarge (lineHeight = 24.sp,
                    // letterSpacing = 0.5.sp). Clear those defaults on the main screen so
                    // compact HUD overlays and drawer rows use natural font metrics.
                    val naturalTextStyle = LocalTextStyle.current.copy(
                        lineHeight = TextUnit.Unspecified,
                        letterSpacing = TextUnit.Unspecified
                    )
                    CompositionLocalProvider(LocalTextStyle provides naturalTextStyle) {
                        val sourceStatus by previewViewModel.sourceStatusLiveData.observeAsState()
                        val reconnectionStatus by previewViewModel.reconnectionStatusLiveData.observeAsState()

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0xFF1E1E1E))
                        ) {
                            AndroidView(
                                factory = { frameContainer },
                                modifier = Modifier.fillMaxSize()
                            )

                            StatusOverlay(
                                sourceStatus = sourceStatus,
                                reconnectionStatus = reconnectionStatus
                            )

                            TopLeftControlsBar(
                                onQuit = { (requireActivity() as? MainActivity)?.exitApp() },
                                onRtmpHelp = { startActivity(Intent(requireContext(), RtmpHelpActivity::class.java)) },
                                onSrtHelp = { startActivity(Intent(requireContext(), SrtHelpActivity::class.java)) },
                                onUvcHelp = { startActivity(Intent(requireContext(), UvcHelpActivity::class.java)) },
                                onKnownIssues = { startActivity(Intent(requireContext(), KnownIssuesActivity::class.java)) },
                                onFaq = { startActivity(Intent(requireContext(), FaqHelpActivity::class.java)) },
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .safeDrawingPadding()
                                    .padding(10.dp)
                            )

                            Column(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .fillMaxHeight()
                                    .safeDrawingPadding(),
                                horizontalAlignment = Alignment.End
                            ) {
                                TopRightControlsBar(
                                    viewModel = previewViewModel,
                                    modifier = Modifier.padding(end = 20.dp)
                                )
                                SourceControlsBar(
                                    viewModel = previewViewModel,
                                    onSelectCamera = { cameraId ->
                                        previewViewModel.selectCamera(cameraId)
                                    },
                                    onToggleRtmpSource = { rtmpIndex ->
                                        toggleVideoSourceWithExplanation(rtmpIndex = rtmpIndex)
                                    },
                                    onToggleUvc = {
                                        previewViewModel.toggleUvcSource()
                                    },
                                    onLaunchUvcTest = {
                                        val intent = Intent(requireContext(), com.dimadesu.lifestreamer.uvc.UvcTestActivity::class.java)
                                        startActivity(intent)
                                    },
                                    onToggleScreen = {
                                        previewViewModel.toggleScreenSource(mediaProjectionLauncher)
                                    },
                                    onToggleMonitorAudio = {
                                        previewViewModel.toggleMonitorAudio()
                                    },
                                    onToggleBluetoothMic = {
                                        previewViewModel.setUseBluetoothMic(!(previewViewModel.useBluetoothMic.value ?: false))
                                    },
                                    onToggleSystemAudio = {
                                        val isTurningOn = previewViewModel.useSystemAudioForCameraLiveData.value != true
                                        if (isTurningOn && !previewViewModel.sysAudioExplanationShown) {
                                            if (childFragmentManager.findFragmentByTag(ExplanationDialogFragment.SYS_AUDIO_TAG) == null) {
                                                ExplanationDialogFragment.newInstance(
                                                    R.string.audio_out_explanation_title,
                                                    R.string.audio_out_explanation_message,
                                                    ExplanationDialogFragment.SYS_AUDIO_TAG
                                                ).show(childFragmentManager, ExplanationDialogFragment.SYS_AUDIO_TAG)
                                            }
                                        } else {
                                            previewViewModel.toggleSystemAudioForCamera(mediaProjectionLauncher)
                                        }
                                    },
                                    onToggleAudioDebug = {
                                        previewViewModel.audioDrawer.toggleDrawer()
                                    },
                                    onToggleSrtlaStats = {
                                        previewViewModel.toggleSrtlaStats()
                                    },
                                    onToggleLive = {
                                        toggleLiveStream()
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 16.dp)
                                )
                            }

                            SrtlaStatsBottomDrawer(viewModel = previewViewModel)
                            CameraControlsBottomDrawer(viewModel = previewViewModel)
                            RtmpSettingsBottomDrawer(viewModel = previewViewModel)
                            AudioSourceBottomDrawer(viewModel = previewViewModel)
                            VideoSettingsBottomDrawer(viewModel = previewViewModel)
                            EndpointSettingsBottomDrawer(viewModel = previewViewModel)
                        }
                    }
                }
            }
        }
        bindProperties()
        return rootView
    }

    @SuppressLint("MissingPermission")
    private fun bindProperties() {
        childFragmentManager.setFragmentResultListener(
            ExplanationDialogFragment.SYS_AUDIO_TAG, viewLifecycleOwner
        ) { _, result ->
            if (result.getBoolean(ExplanationDialogFragment.RESULT_CONFIRMED)) {
                previewViewModel.sysAudioExplanationShown = true
                previewViewModel.toggleSystemAudioForCamera(mediaProjectionLauncher)
            }
        }

        childFragmentManager.setFragmentResultListener(
            ExplanationDialogFragment.RTMP_AUDIO_TAG, viewLifecycleOwner
        ) { _, result ->
            if (result.getBoolean(ExplanationDialogFragment.RESULT_CONFIRMED)) {
                previewViewModel.rtmpAudioExplanationShown = true
                val rtmpIndex = previewViewModel.pendingRtmpIndex ?: return@setFragmentResultListener
                previewViewModel.pendingRtmpIndex = null
                previewViewModel.toggleVideoSource(mediaProjectionLauncher, rtmpIndex = rtmpIndex)
            }
        }


        // Dynamically adjust preview aspect ratio to match the stream resolution.
        // Also called from onConfigurationChanged so rotation re-applies the correct scale.
        previewViewModel.videoConfigLiveData.observe(viewLifecycleOwner) { config ->
            applyPreviewScale(config)
        }

        previewViewModel.streamerErrorLiveData.observe(viewLifecycleOwner) { error ->
            error?.let {
                showError("Oops", it)
                previewViewModel.clearStreamerError() // Clear after showing to prevent re-show on rotation
            }
        }

        previewViewModel.endpointErrorLiveData.observe(viewLifecycleOwner) { error ->
            error?.let {
                showError("Endpoint error", it)
                previewViewModel.clearEndpointError() // Clear after showing to prevent re-show on rotation
            }
        }

        previewViewModel.toastMessageLiveData.observe(viewLifecycleOwner) { message ->
            message?.let {
                Toast.makeText(requireContext(), it, Toast.LENGTH_SHORT).show()
                previewViewModel.clearToastMessage() // Clear after showing to prevent re-show on rotation
            }
        }

        // SCO negotiation state is provided by the Service and exposed via ViewModel.scoStateLiveData
        // It will update the bound `audioScoStatusText` through data binding.

        // Reconnection status is now displayed via data binding in the layout XML
        // No need for manual observer - the TextView will automatically show/hide

        // Lock/unlock orientation based on streaming state and reconnection status
        // Keep orientation locked during STARTING, CONNECTING, and STREAMING
        previewViewModel.isStreamingLiveData.observe(viewLifecycleOwner) { isStreaming ->
            val currentStatus = previewViewModel.streamStatus.value
            val isReconnecting = previewViewModel.isReconnectingLiveData.value ?: false
            Log.d(TAG, "Streaming state changed to: $isStreaming, status: $currentStatus, reconnecting: $isReconnecting")
            if (isStreaming) {
                // Check if Service already has a saved orientation (lifecycle restoration)
                // If so, don't lock again - onStart()/onResume() will restore it
                if (shouldLockOrientation("isStreamingLiveData observer")) {
                    lockOrientation()
                }
            } else {
                // Only unlock if we're truly stopped AND not reconnecting
                val shouldStayLocked = currentStatus == com.dimadesu.lifestreamer.models.StreamStatus.STARTING ||
                                      currentStatus == com.dimadesu.lifestreamer.models.StreamStatus.CONNECTING ||
                                      isReconnecting
                if (!shouldStayLocked) {
                    unlockOrientation()
                } else {
                    Log.d(TAG, "Keeping orientation locked - status: $currentStatus, reconnecting: $isReconnecting")
                }
            }
        }
        
        // Also observe streamStatus to handle orientation during state transitions
        lifecycleScope.launch {
            previewViewModel.streamStatus.collect { status ->
                when (status) {
                    com.dimadesu.lifestreamer.models.StreamStatus.STARTING -> {
                        // Lock orientation as soon as we start attempting to stream
                        // But check Service first - if already saved, don't re-lock
                        if (shouldLockOrientation("STARTING")) {
                            lockOrientation()
                            Log.d(TAG, "Locked orientation during STARTING")
                        }
                    }
                    com.dimadesu.lifestreamer.models.StreamStatus.CONNECTING -> {
                        // Ensure orientation stays locked during reconnection
                        // But check Service first - if already saved, don't re-lock
                        if (shouldLockOrientation("CONNECTING")) {
                            lockOrientation()
                            Log.d(TAG, "Locked orientation during CONNECTING/reconnection")
                        }
                    }
                    com.dimadesu.lifestreamer.models.StreamStatus.NOT_STREAMING,
                    com.dimadesu.lifestreamer.models.StreamStatus.ERROR -> {
                        // Unlock orientation only when truly stopped and not reconnecting
                        val isReconnecting = previewViewModel.isReconnectingLiveData.value ?: false
                        if (previewViewModel.isStreamingLiveData.value == false && !isReconnecting) {
                            unlockOrientation()
                        } else {
                            Log.d(TAG, "Keeping lock despite $status - streaming: ${previewViewModel.isStreamingLiveData.value}, reconnecting: $isReconnecting")
                        }
                    }
                    com.dimadesu.lifestreamer.models.StreamStatus.STREAMING -> {
                        // Orientation should already be locked by isStreamingLiveData observer
                        // This is just a safety check - but DON'T re-lock if we already have one
                        // Check both Service and Fragment to avoid overwriting during lifecycle
                        if (shouldLockOrientation("STREAMING safety check")) {
                            lockOrientation()
                            Log.d(TAG, "Safety lock during STREAMING")
                        }
                    }
                }
            }
        }


        // Apply orientation setting changes in real-time when not streaming
        lifecycleScope.launch {
            previewViewModel.streamOrientationFlow.collect { orientation ->
                val isStreaming = previewViewModel.streamStatus.value.let { status ->
                    status == com.dimadesu.lifestreamer.models.StreamStatus.STARTING ||
                    status == com.dimadesu.lifestreamer.models.StreamStatus.CONNECTING ||
                    status == com.dimadesu.lifestreamer.models.StreamStatus.STREAMING
                }
                if (!isStreaming) {
                    val fixedRotation = orientation.toSurfaceRotation()
                    if (fixedRotation != null) {
                        val activityOrientation = fixedRotation.toActivityOrientation()
                        requireActivity().requestedOrientation = activityOrientation
                        Log.d(TAG, "Orientation setting changed to $orientation, applied: $activityOrientation")
                    } else {
                        requireActivity().requestedOrientation = ApplicationConstants.supportedOrientation
                        Log.d(TAG, "Orientation setting changed to Auto, unlocked")
                    }
                }
            }
        }

        previewViewModel.streamerLiveData.observe(viewLifecycleOwner) { streamer ->
            if (streamer is IStreamer) {
                // TODO: For background streaming, we don't want to automatically stop streaming
                // when the app goes to background. The service should handle this.
                // TODO: Remove this observer when streamer is released
                // lifecycle.addObserver(StreamerViewModelLifeCycleObserver(streamer))
                Log.d(TAG, "Streamer lifecycle observer disabled for background streaming support")
            } else {
                Log.e(TAG, "Streamer is not a ICoroutineStreamer")
            }
            if (streamer is IWithVideoSource) {
                inflateStreamerPreview(streamer)
            } else {
                Log.e(TAG, "Can't start preview, streamer is not a IVideoStreamer")
            }
        }


        // Rebind preview when streaming stops to ensure preview is active
        previewViewModel.isStreamingLiveData.observe(viewLifecycleOwner) { isStreaming ->
            if (isStreaming == false) {
                Log.d(TAG, "Streaming stopped - re-attaching preview if possible")
                try {
                    inflateStreamerPreview()
                } catch (t: Throwable) {
                    Log.w(TAG, "Failed to re-attach preview after stop: ${t.message}")
                }
            }
        }
    }

    /**
     * Helper to check if we should lock orientation for a NEW stream.
     * Returns true if orientation should be locked (no saved state exists).
     * If Service has a saved orientation but Fragment doesn't, restores UI to match Service.
     * Logs appropriate message if orientation is already saved.
     */
    private fun shouldLockOrientation(context: String): Boolean {
        val savedRotation = previewViewModel.service?.getSavedStreamingOrientation()
        
        // If Service has saved orientation but Fragment doesn't have it yet, restore UI now
        if (savedRotation != null && rememberedLockedOrientation == null) {
            val orientation = savedRotation.toActivityOrientation()
            requireActivity().requestedOrientation = orientation
            rememberedLockedOrientation = orientation
            rememberedRotation = savedRotation
            Log.d(TAG, "$context: Restored UI orientation from Service saved rotation: $orientation (rotation: $savedRotation)")
            return false // Already handled, don't call lockOrientation()
        }
        
        return if (savedRotation == null && rememberedLockedOrientation == null) {
            true // No saved orientation, proceed with lock
        } else {
            Log.d(TAG, "$context: Already have saved orientation (Service: $savedRotation, Fragment: $rememberedLockedOrientation), not re-locking")
            false
        }
    }

    private fun lockOrientation() {
        // If a fixed orientation is set, use that; otherwise lock to current sensor rotation.
        val fixedRotation = previewViewModel.streamOrientationFlow.value.toSurfaceRotation()
        val rotation = if (fixedRotation != null) {
            fixedRotation
        } else if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            requireActivity().display?.rotation ?: android.view.Surface.ROTATION_0
        } else {
            @Suppress("DEPRECATION")
            requireActivity().windowManager.defaultDisplay.rotation
        }
        val currentOrientation = rotation.toActivityOrientation()

        rememberedLockedOrientation = currentOrientation
        rememberedRotation = rotation
        requireActivity().requestedOrientation = currentOrientation
        Log.d(TAG, "Orientation locked to: $currentOrientation (rotation: $rotation)")

        previewViewModel.service?.lockStreamRotation(rotation)
    }

    private fun unlockOrientation() {
        rememberedLockedOrientation = null
        rememberedRotation = null
        // When a fixed orientation is configured, keep the activity locked to it after
        // streaming stops — don't revert to free sensor rotation.
        val fixedRotation = previewViewModel.streamOrientationFlow.value.toSurfaceRotation()
        if (fixedRotation != null) {
            val fixedActivityOrientation = fixedRotation.toActivityOrientation()
            requireActivity().requestedOrientation = fixedActivityOrientation
            Log.d(TAG, "Orientation kept at fixed setting: $fixedActivityOrientation after stream stop")
        } else {
            requireActivity().requestedOrientation = ApplicationConstants.supportedOrientation
            Log.d(TAG, "Orientation unlocked and remembered orientation cleared")
        }
    }


    private fun startStream() {
        Log.d(TAG, "startStream() called - checking if MediaProjection is required")

        // Check if MediaProjection is required for this streaming setup
        if (previewViewModel.requiresMediaProjection()) {
            Log.d(TAG, "MediaProjection required - using startStreamWithMediaProjection")
            // Use MediaProjection-enabled streaming for RTMP sources
            // Note: Errors are displayed via streamerErrorLiveData observer, no need for onError callback
            previewViewModel.startStreamWithMediaProjection(
                mediaProjectionLauncher,
                onSuccess = {
                    Log.d(TAG, "MediaProjection stream started successfully")
                },
                onError = { error ->
                    // Error already posted to streamerErrorLiveData by ViewModel
                    // Just log it here to avoid double error dialogs
                    Log.e(TAG, "MediaProjection stream failed: $error")
                }
            )
        } else {
            Log.d(TAG, "Regular streaming - using standard startStream")
            // Use the main startStream method for camera sources
            previewViewModel.startStream()
        }
    }

    private fun stopStream() {
        previewViewModel.stopStream()
    }

    /**
     * Unbind the streamer service before [android.content.Context.stopService] so
     * a started+bound CameraStreamerService can actually be destroyed on Quit.
     */
    fun prepareForExit() {
        previewViewModel.prepareForExit()
    }

    override fun onDestroyView() {
        previewView = null
        previewContainer = null
        super.onDestroyView()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        applyPreviewScale(previewViewModel.videoConfigLiveData.value)
    }

    /**
     * Sizes the PreviewView to exactly match the stream resolution, then visually scales it
     * down (via scaleX/scaleY) so it fits inside the available screen area.
     * Using scale instead of layout resize avoids SurfaceView surface destruction, which
     * would otherwise crash the Samsung Camera HAL during active streams.
     */
    private fun applyPreviewScale(config: io.github.thibaultbee.streampack.core.streamers.single.VideoConfig?) {
        config ?: return
        val width = config.resolution.width
        val height = config.resolution.height
        if (width <= 0 || height <= 0) return

        val isPortrait = resources.configuration.orientation ==
                android.content.res.Configuration.ORIENTATION_PORTRAIT
        val targetW = if (isPortrait) height else width
        val targetH = if (isPortrait) width else height

        val preview = previewView ?: return
        val container = previewContainer ?: return

        // Set the layout size so StreamPack selects the correct camera resolution
        val lp = preview.layoutParams as FrameLayout.LayoutParams
        lp.width = targetW
        lp.height = targetH
        lp.gravity = Gravity.CENTER
        preview.layoutParams = lp

        // After the layout pass (or immediately if already laid out), scale the view down to fit
        updatePreviewTransform()
        container.post {
            updatePreviewTransform()
        }
    }

    private fun updatePreviewTransform() {
        val preview = previewView ?: return
        val container = previewContainer ?: return
        val lp = preview.layoutParams as? FrameLayout.LayoutParams ?: return
        val targetW = lp.width
        val targetH = lp.height
        if (targetW <= 0 || targetH <= 0) return

        val availableWidth = container.width.toFloat()
        val availableHeight = container.height.toFloat()
        if (availableWidth > 0 && availableHeight > 0) {
            val scale = kotlin.math.min(
                availableWidth / targetW.toFloat(),
                availableHeight / targetH.toFloat()
            )
            preview.pivotX = targetW / 2f
            preview.pivotY = targetH / 2f
            preview.scaleX = scale
            preview.scaleY = scale
        }
    }

    private fun showPermissionError(vararg permissions: String) {
        Log.e(TAG, "Permission not granted: ${permissions.joinToString { ", " }}")
        if (permissions.contains(NetworkUtils.ACCESS_LOCAL_NETWORK)) {
            DialogUtils.showLocalNetworkPermissionAlertDialog(requireContext())
        } else {
            DialogUtils.showPermissionAlertDialog(requireContext())
        }
    }

    private fun showError(title: String, message: String) {
        Log.e(TAG, "Error: $title, $message")
        DialogUtils.showAlertDialog(requireContext(), "Error: $title", message)
    }

    @SuppressLint("MissingPermission")
    override fun onStart() {
        super.onStart()
        
        // Restore orientation lock IMMEDIATELY in onStart() (before onResume()) to prevent
        // the Activity from rotating when returning from background during streaming.
        // Use the Service's saved orientation as the source of truth, since Fragment member
        // variables can be reset during lifecycle transitions.
        val status = previewViewModel.streamStatus.value
        val isInStreamingProcess = status == com.dimadesu.lifestreamer.models.StreamStatus.STARTING ||
            status == com.dimadesu.lifestreamer.models.StreamStatus.CONNECTING ||
            status == com.dimadesu.lifestreamer.models.StreamStatus.STREAMING
        
        if (isInStreamingProcess) {
            // Get saved orientation from Service (source of truth)
            val savedRotation = previewViewModel.service?.getSavedStreamingOrientation()
            if (savedRotation != null) {
                val orientation = savedRotation.toActivityOrientation()
                requireActivity().requestedOrientation = orientation
                rememberedLockedOrientation = orientation
                rememberedRotation = savedRotation
                Log.d(TAG, "onStart: Restored orientation from Service: $orientation (rotation: $savedRotation)")
            } else {
                Log.d(TAG, "onStart: No saved orientation in Service, will lock in observer")
            }
        }
        
        // NOTE: Permission request moved to onResume() to fix preview freeze when quickly
        // going to settings and back (StreamPack fix 78f1dc28c)
    }

    override fun onPause() {
        super.onPause()
        previewViewModel.onUiPaused()
        // DO NOT stop streaming when going to background - the service should continue streaming
        // DO NOT stop preview either when the camera is being used for streaming -
        // the camera source is shared between preview and streaming, so stopping preview
        // would also stop the streaming. Instead, let the preview continue running.
        Log.d(TAG, "onPause() - app going to background, keeping both preview and stream active via service")
        
        // Note: We used to stop preview here, but that was causing streaming to stop
        // because the camera source is shared. For background streaming to work properly,
        // we need to keep the camera active.
        // stopStream()
    }

    override fun onResume() {
        super.onResume()
        previewViewModel.onUiResumed()
        Log.d(TAG, "onResume() - app returning to foreground, preview should already be active")
        
        // Request permissions in onResume() instead of onStart() to fix preview freeze
        // when quickly going to settings and back (StreamPack fix 78f1dc28c)
        requestCameraAndMicrophonePermissions()

        if (ContextCompat.checkSelfPermission(
                requireContext(),
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            // FIRST: Restore orientation lock if streaming, BEFORE restarting preview
            // Get saved orientation from Service (source of truth)
            val currentStatus = previewViewModel.streamStatus.value
            val isInStreamingProcess = currentStatus == com.dimadesu.lifestreamer.models.StreamStatus.STARTING ||
                                       currentStatus == com.dimadesu.lifestreamer.models.StreamStatus.CONNECTING ||
                                       currentStatus == com.dimadesu.lifestreamer.models.StreamStatus.STREAMING
            
            
            if (isInStreamingProcess) {
                Log.d(TAG, "onResume: Secondary check - restoring orientation from Service (status: $currentStatus)")
                
                // Get saved rotation from Service (survives Fragment lifecycle)
                val savedRotation = previewViewModel.service?.getSavedStreamingOrientation()
                if (savedRotation != null) {
                    val orientation = savedRotation.toActivityOrientation()
                    requireActivity().requestedOrientation = orientation
                    rememberedLockedOrientation = orientation
                    rememberedRotation = savedRotation
                    Log.d(TAG, "Restored orientation from Service: $orientation (rotation: $savedRotation)")
                } else {
                    // Fallback to locking current orientation if we don't have a saved one
                    lockOrientation()
                    Log.d(TAG, "No saved orientation in Service, locked to current position")
                }
                
                // SECOND: Give the orientation change time to propagate before restarting preview
                // This prevents the preview from starting in the wrong orientation
                lifecycleScope.launch {
                    delay(100) // Small delay to allow orientation to stabilize
                    try {
                        inflateStreamerPreview()
                    } catch (e: Exception) {
                        Log.w(TAG, "Error while inflating/starting preview on resume: ${e.message}")
                    }
                }
            } else {
                Log.d(TAG, "App returned to foreground - not streaming, applying orientation setting")
                // Not streaming - apply orientation setting (unlock for Auto, keep fixed for others)
                // This also handles the case where stream was stopped from notification while app was in background
                if (rememberedLockedOrientation != null) {
                    unlockOrientation() // respects fixed setting internally
                    Log.d(TAG, "Applied orientation after stream stop")
                } else {
                    // Apply fixed orientation even if we were never locked (e.g. fresh resume)
                    val fixedRotation = previewViewModel.streamOrientationFlow.value.toSurfaceRotation()
                    if (fixedRotation != null) {
                        val fixedActivityOrientation = fixedRotation.toActivityOrientation()
                        requireActivity().requestedOrientation = fixedActivityOrientation
                        Log.d(TAG, "Applied fixed orientation setting on resume: $fixedActivityOrientation")
                    }
                }
                // Start preview immediately
                try {
                    inflateStreamerPreview()
                } catch (e: Exception) {
                    Log.w(TAG, "Error while inflating/starting preview on resume: ${e.message}")
                }
            }

            // THIRD: Handle service foreground recovery if streaming
            if (isInStreamingProcess) {
                previewViewModel.service?.let { service ->
                    try {
                        service.handleForegroundRecovery()
                        Log.d(TAG, "Foreground recovery completed")
                    } catch (t: Throwable) {
                        Log.w(TAG, "Foreground recovery failed: ${t.message}")
                    }
                }
            }
        }
        
        // Reload audio settings from DataStore (may have changed in Settings activity)
        // and apply if they differ from current values
        previewViewModel.audioDrawer.reloadAndApplyIfChanged()
    }

    @RequiresPermission(Manifest.permission.CAMERA)
    private fun inflateStreamerPreview() {
        val streamer = previewViewModel.streamerLiveData.value
        if (streamer is IWithVideoSource) {
            inflateStreamerPreview(streamer)
        } else {
            Log.e(TAG, "Can't start preview, streamer is not a video streamer")
        }
    }

    @RequiresPermission(Manifest.permission.CAMERA)
    private fun inflateStreamerPreview(streamer: IWithVideoSource) {
        val preview = previewView ?: return
        // Set camera settings button when camera is started
        preview.listener = object : PreviewView.PreviewListener {
            override fun onPreviewStarted() {
                Log.i(TAG, "Preview started")
            }
        }

        // Keep zoom slider in sync when the user pinch-zooms on the preview.
        // The listener is dispatched on the main thread (PreviewView wraps it with post{}).
        preview.setZoomListener(object : CameraSettings.Zoom.OnZoomChangedListener {
            override fun onZoomChanged(zoomRatio: Float) {
                previewViewModel.onZoomRationOnPinchChanged(zoomRatio)
            }
        })

        // If the preview already uses the same streamer, no need to set it again.
        lifecycleScope.launch {
            try {
                preview.setVideoSourceProvider(streamer)
                Log.d(TAG, "Preview streamer assigned")
            } catch (e: Exception) {
                Log.w(TAG, "Failed to set video source provider: ${e.message}")
            }
        }
    }

    private fun toggleLiveStream() {
        val currentStatus = previewViewModel.streamStatus.value
        Log.d(TAG, "Live button clicked - currentStatus: $currentStatus")
        when (currentStatus) {
            StreamStatus.NOT_STREAMING, StreamStatus.ERROR -> {
                Log.d(TAG, "Starting stream...")
                lifecycleScope.launch {
                    startStreamIfPermissions(previewViewModel.requiredPermissions())
                }
            }
            StreamStatus.STARTING, StreamStatus.CONNECTING, StreamStatus.STREAMING -> {
                Log.d(TAG, "Stopping stream...")
                stopStream()
            }
        }
    }

    private suspend fun startStreamIfPermissions(permissions: List<String>) {
        when {
            PermissionManager.hasPermissions(
                requireContext(), *permissions.toTypedArray()
            ) -> {
                // Log detailed permission status before starting stream
                permissions.forEach { permission ->
                    val isGranted = ContextCompat.checkSelfPermission(requireContext(), permission) == PackageManager.PERMISSION_GRANTED
                    Log.i(TAG, "Permission $permission: granted=$isGranted")
                }
                
                // Special check for RECORD_AUDIO AppOps
                if (permissions.contains(Manifest.permission.RECORD_AUDIO)) {
                    try {
                        val appOpsManager = requireContext().getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
                        val mode = appOpsManager.checkOpNoThrow(
                            AppOpsManager.OPSTR_RECORD_AUDIO,
                            android.os.Process.myUid(),
                            requireContext().packageName
                        )
                        Log.i(TAG, "RECORD_AUDIO AppOps mode: $mode (${if (mode == AppOpsManager.MODE_ALLOWED) "ALLOWED" else "BLOCKED"})")
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to check RECORD_AUDIO AppOps", e)
                    }
                }
                
                if (previewViewModel.ensureStreamerServiceStarted()) {
                    startStream()
                } else {
                    showError(
                        "Streaming service unavailable",
                        "The camera service could not start. Check camera and microphone permissions."
                    )
                }
            }

            else -> {
                Log.w(TAG, "Missing permissions, requesting: ${permissions.joinToString()}")
                requestLiveStreamPermissionsLauncher.launch(
                    permissions.toTypedArray()
                )
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestCameraAndMicrophonePermissions() {
        // Include POST_NOTIFICATIONS on API 33+ so the app asks for it during app open
        val permissionsToCheck = mutableListOf<String>().apply {
            add(Manifest.permission.CAMERA)
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
        }

        lifecycleScope.launch {
            if (previewViewModel.ensureStreamerServiceStarted()) {
                inflateStreamerPreview()
                previewViewModel.initializeVideoSource()
                previewViewModel.loadAvailableCameras()
            }
        }

        when {
            PermissionManager.hasPermissions(
                requireContext(), *permissionsToCheck.toTypedArray()
            ) -> Unit

            shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) -> {
                showPermissionError(Manifest.permission.RECORD_AUDIO)
                requestCameraAndMicrophonePermissionsLauncher.launch(
                    arrayOf(
                        Manifest.permission.RECORD_AUDIO
                    )
                )
            }

            shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) -> {
                showPermissionError(Manifest.permission.CAMERA)
                requestCameraAndMicrophonePermissionsLauncher.launch(
                    arrayOf(
                        Manifest.permission.CAMERA
                    )
                )
            }

            else -> {
                requestCameraAndMicrophonePermissionsLauncher.launch(
                    permissionsToCheck.toTypedArray()
                )
            }
        }
    }

    private val requestLiveStreamPermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val missingPermissions = permissions.toList().filter {
            !it.second
        }.map { it.first }

        if (missingPermissions.isEmpty()) {
            lifecycleScope.launch {
                if (previewViewModel.ensureStreamerServiceStarted()) {
                    startStream()
                } else {
                    showPermissionError(
                        Manifest.permission.CAMERA,
                        Manifest.permission.RECORD_AUDIO
                    )
                }
            }
        } else {
            showPermissionError(*missingPermissions.toTypedArray())
        }
    }

    private val requestLocalNetworkPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            previewViewModel.reconcileLocalNetworkServices()
        }
        val rtmpIndex = pendingLocalNetworkRtmpIndex
        pendingLocalNetworkRtmpIndex = null
        if (granted && rtmpIndex != null) {
            toggleVideoSourceWithExplanation(rtmpIndex)
        } else if (rtmpIndex != null) {
            showPermissionError(NetworkUtils.ACCESS_LOCAL_NETWORK)
        }
    }

    @SuppressLint("MissingPermission")
    private val requestCameraAndMicrophonePermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val missingPermissions = permissions.toList().filter {
            !it.second
        }.map { it.first }

        if (permissions[Manifest.permission.RECORD_AUDIO] == true) {
            // Apply any pending audio config now that permission is granted
            previewViewModel.applyPendingAudioConfig()
            Log.d(TAG, "RECORD_AUDIO permission granted - applying pending audio config")
        }
        if (
            PermissionManager.hasPermissions(
                requireContext(),
                Manifest.permission.CAMERA,
                Manifest.permission.RECORD_AUDIO
            )
        ) {
            lifecycleScope.launch {
                if (previewViewModel.ensureStreamerServiceStarted()) {
                    inflateStreamerPreview()
                    previewViewModel.initializeVideoSource()
                    previewViewModel.loadAvailableCameras()
                }
            }
        }
        // POST_NOTIFICATIONS is optional for preview; if granted, we can create
        // or update our notification channel. If not granted, continue normally.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val notifGranted = permissions[Manifest.permission.POST_NOTIFICATIONS] == true
            Log.d(TAG, "POST_NOTIFICATIONS granted=$notifGranted")
            // Optionally create silent notification channel here if granted
            if (notifGranted) {
                try {
                    previewViewModel.service?.let { service ->
                        // Ensure channel exists
                        service.run {
                            // customNotificationUtils exists in the service - calling via reflection
                            // would be heavy; just log for now and allow service to recreate channel when needed
                        }
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "Failed to ensure notification channel after permission grant: ${t.message}")
                }
            }
        }
        if (missingPermissions.isNotEmpty()) {
            showPermissionError(*missingPermissions.toTypedArray())
        }
    }



    /**
     * Toggle RTMP video source. Uses direct ExoPlayer audio capture without requiring MediaProjection.
     */
    private fun toggleVideoSourceWithExplanation(rtmpIndex: Int) {
        lifecycleScope.launch {
            val isSwitchingToSource = previewViewModel.activeRtmpIndex.value != rtmpIndex
            if (
                isSwitchingToSource &&
                previewViewModel.rtmpSourceRequiresLocalNetworkPermission(rtmpIndex) &&
                ContextCompat.checkSelfPermission(
                    requireContext(),
                    NetworkUtils.ACCESS_LOCAL_NETWORK
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                pendingLocalNetworkRtmpIndex = rtmpIndex
                requestLocalNetworkPermissionLauncher.launch(
                    NetworkUtils.ACCESS_LOCAL_NETWORK
                )
            } else {
                previewViewModel.toggleVideoSource(mediaProjectionLauncher, rtmpIndex = rtmpIndex)
            }
        }
    }

    companion object {
        private const val TAG = "PreviewFragment"
    }

    private fun Int.toActivityOrientation(): Int = when (this) {
        android.view.Surface.ROTATION_0 -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        android.view.Surface.ROTATION_90 -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        android.view.Surface.ROTATION_180 -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT
        android.view.Surface.ROTATION_270 -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
        else -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }

}