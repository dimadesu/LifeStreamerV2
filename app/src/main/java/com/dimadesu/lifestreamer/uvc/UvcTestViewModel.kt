package com.dimadesu.lifestreamer.uvc

import android.hardware.usb.UsbDevice
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel

/** Which dialog (if any) is currently shown on the UVC screen. */
sealed interface UvcDialogState {
    data object None : UvcDialogState

    data class DeviceList(
        val devices: List<UsbDevice>,
        val selected: UsbDevice?
    ) : UvcDialogState

    data class VideoFormat(
        val formats: List<VideoFormatOption>,
        val initialSelection: VideoFormatSelection
    ) : UvcDialogState
}

/**
 * UI state for [UvcTestActivity]. The camera helper itself is still owned by the activity, so
 * camera-bound state is reset via [onCameraReleased] when the activity is destroyed.
 */
class UvcTestViewModel : ViewModel() {
    var isCameraConnected by mutableStateOf(false)

    var dialog: UvcDialogState by mutableStateOf(UvcDialogState.None)
        private set

    fun showDialog(state: UvcDialogState) {
        dialog = state
    }

    fun dismissDialog() {
        dialog = UvcDialogState.None
    }

    /** The activity's camera helper was released, so camera-dependent state is stale. */
    fun onCameraReleased() {
        isCameraConnected = false
        dialog = UvcDialogState.None
    }
}
