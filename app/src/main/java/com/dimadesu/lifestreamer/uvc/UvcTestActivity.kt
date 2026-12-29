package com.dimadesu.lifestreamer.uvc

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.TextureView
import android.view.View
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.dimadesu.lifestreamer.ui.main.MainActivity
import com.dimadesu.lifestreamer.ui.theme.LifeStreamerTheme
import com.google.gson.Gson
import com.herohan.uvcapp.CameraHelper
import com.herohan.uvcapp.ICameraHelper
import com.serenegiant.usb.IButtonCallback
import com.serenegiant.usb.Size
import com.serenegiant.usb.USBMonitor
import com.serenegiant.widget.AspectRatioTextureView

class UvcTestActivity : AppCompatActivity() {

    private lateinit var previewView: AspectRatioTextureView
    private val viewModel: UvcTestViewModel by viewModels()

    /** Camera preview width. */
    private var previewWidth = DEFAULT_WIDTH

    /** Camera preview height. */
    private var previewHeight = DEFAULT_HEIGHT

    private var cameraHelper: ICameraHelper? = null

    private var usbDevice: UsbDevice? = null
    private val stateCallback: ICameraHelper.StateCallback = MyCameraHelperCallback()

    private var isCameraConnected: Boolean
        get() = viewModel.isCameraConnected
        set(value) {
            viewModel.isCameraConnected = value
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)

        previewView = AspectRatioTextureView(this).apply { visibility = View.INVISIBLE }

        setContent {
            LifeStreamerTheme {
                UvcTestScreen(
                    isCameraConnected = viewModel.isCameraConnected,
                    onBackClick = { onSupportNavigateUp() },
                    onSelectDevice = { showDeviceListDialog() },
                    onVideoFormat = { showVideoFormatDialog() },
                    onSafelyEject = { safelyEject() },
                    dialog = viewModel.dialog,
                    onDismissDialog = viewModel::dismissDialog,
                    onDeviceSelected = { selectDevice(it) },
                    onVideoFormatConfirmed = { applyVideoFormat(it) },
                    previewContent = {
                        AndroidView(
                            factory = { previewView },
                            modifier = Modifier.fillMaxWidth(),
                            update = { view ->
                                view.visibility =
                                    if (viewModel.isCameraConnected) View.VISIBLE else View.INVISIBLE
                            }
                        )
                    }
                )
            }
        }

        checkCameraHelper()
    }

    override fun onSupportNavigateUp(): Boolean {
        // Always navigate to main screen, even if this activity was launched directly via USB intent
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(intent)
        finish()
        return true
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)

        if (intent.action == UsbManager.ACTION_USB_DEVICE_ATTACHED && !isCameraConnected) {
            usbDevice = getParcelableExtraCompat(intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
            usbDevice?.let { selectDevice(it) }
        }
    }

    private fun <T> getParcelableExtraCompat(intent: Intent, name: String, clazz: Class<T>): T? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(name, clazz)
        } else {
            @Suppress("DEPRECATION", "UNCHECKED_CAST")
            intent.getParcelableExtra<android.os.Parcelable>(name) as T?
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)

        if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            if (requestCode == REQUEST_CAMERA_PERMISSION) {
                usbDevice?.let { selectDevice(it) }
            }
        } else {
            Toast.makeText(this, "Permission denied", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onStart() {
        super.onStart()
        initPreviewView()
    }

    override fun onDestroy() {
        super.onDestroy()
        clearCameraHelper()
        viewModel.onCameraReleased()
    }

    private fun showVideoFormatDialog() {
        val helper = cameraHelper ?: return
        val size = helper.previewSize ?: return
        val formats = buildVideoFormatOptions(helper.supportedFormatList.orEmpty())
        val current = VideoFormatSelection(size.type, size.width, size.height, size.fps)
        val initial = normalizeVideoFormatSelection(formats, current) ?: current
        viewModel.showDialog(UvcDialogState.VideoFormat(formats, initial))
    }

    private fun applyVideoFormat(selection: VideoFormatSelection) {
        val camera = cameraHelper ?: return
        if (!isCameraConnected || camera.isRecording) return
        val size = camera.previewSize?.clone() ?: return
        size.type = selection.type
        size.width = selection.width
        size.height = selection.height
        size.fps = selection.fps

        camera.stopPreview()
        camera.setPreviewSize(size)
        camera.startPreview()
        resizePreviewView(size)
        // save selected preview size
        setSavedPreviewSize(size)
    }

    private fun showDeviceListDialog() {
        val devices = cameraHelper?.deviceList.orEmpty()
        viewModel.showDialog(UvcDialogState.DeviceList(devices, usbDevice))
    }

    private fun safelyEject() {
        cameraHelper?.closeCamera()
    }

    private fun checkCameraHelper() {
        if (!isCameraConnected) {
            clearCameraHelper()
        }
        initCameraHelper()
    }

    private fun initCameraHelper() {
        if (cameraHelper == null) {
            val helper = CameraHelper()
            cameraHelper = helper
            helper.setStateCallback(stateCallback)

            setCustomImageCaptureConfig(helper)
            setCustomVideoCaptureConfig(helper)
        }
    }

    private fun clearCameraHelper() {
        if (DEBUG) Log.v(TAG, "clearCameraHelper:")
        cameraHelper?.release()
        cameraHelper = null
    }

    private fun initPreviewView() {
        previewView.setAspectRatio(previewWidth, previewHeight)
        previewView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                cameraHelper?.addSurface(surface, false)
            }

            override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {}

            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                cameraHelper?.removeSurface(surface)
                return false
            }

            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
        }
    }

    private fun attachNewDevice(device: UsbDevice) {
        if (usbDevice == null) {
            usbDevice = device
            selectDevice(device)
        }
    }

    /**
     * In Android 9+, connecting to the UVC camera requires the CAMERA permission.
     */
    private fun selectDevice(device: UsbDevice) {
        if (DEBUG) Log.v(TAG, "selectDevice:device=" + device.deviceName)

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED
        ) {
            isCameraConnected = false
            updateUIControls()

            cameraHelper?.selectDevice(device)
        } else {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.CAMERA),
                REQUEST_CAMERA_PERMISSION
            )
        }
    }

    private inner class MyCameraHelperCallback : ICameraHelper.StateCallback {
        override fun onAttach(device: UsbDevice) {
            if (DEBUG) Log.v(TAG, "onAttach:device=" + device.deviceName)

            attachNewDevice(device)
        }

        /** After obtaining USB device permissions, connect the USB camera. */
        override fun onDeviceOpen(device: UsbDevice, isFirstOpen: Boolean) {
            if (DEBUG) Log.v(TAG, "onDeviceOpen:device=" + device.deviceName)

            cameraHelper?.let { helper ->
                helper.openCamera(getSavedPreviewSize())

                helper.setButtonCallback(IButtonCallback { button, state ->
                    Toast.makeText(
                        this@UvcTestActivity,
                        "onButton(button=$button; state=$state)",
                        Toast.LENGTH_SHORT
                    ).show()
                })
            }
        }

        override fun onCameraOpen(device: UsbDevice) {
            if (DEBUG) Log.v(TAG, "onCameraOpen:device=" + device.deviceName)

            val helper = cameraHelper ?: return

            helper.startPreview()

            // After connecting to the camera, you can get preview size of the camera
            helper.previewSize?.let { resizePreviewView(it) }

            previewView.surfaceTexture?.let { helper.addSurface(it, false) }

            isCameraConnected = true
            updateUIControls()
        }

        override fun onCameraClose(device: UsbDevice) {
            if (DEBUG) Log.v(TAG, "onCameraClose:device=" + device.deviceName)

            val texture = previewView.surfaceTexture
            if (cameraHelper != null && texture != null) {
                cameraHelper?.removeSurface(texture)
            }

            isCameraConnected = false
            updateUIControls()
        }

        override fun onDeviceClose(device: UsbDevice) {
            if (DEBUG) Log.v(TAG, "onDeviceClose:device=" + device.deviceName)
        }

        override fun onDetach(device: UsbDevice) {
            if (DEBUG) Log.v(TAG, "onDetach:device=" + device.deviceName)

            if (device == usbDevice) {
                usbDevice = null
            }
        }

        override fun onCancel(device: UsbDevice) {
            if (DEBUG) Log.v(TAG, "onCancel:device=" + device.deviceName)

            if (device == usbDevice) {
                usbDevice = null
            }
        }
    }

    private fun resizePreviewView(size: Size) {
        // Update the preview size
        previewWidth = size.width
        previewHeight = size.height
        // Set the aspect ratio of TextureView to match the aspect ratio of the camera
        previewView.setAspectRatio(previewWidth, previewHeight)
    }

    private fun updateUIControls() {
        // State is Compose snapshot state, safe to update from any thread.
        viewModel.isCameraConnected = isCameraConnected
    }

    private fun getSavedPreviewSize(): Size? {
        val device = usbDevice ?: return null
        val key = SAVED_SIZE_KEY_PREFIX + USBMonitor.getProductKey(device)
        val sizeStr = getSharedPreferences(PREFS_NAME, MODE_PRIVATE).getString(key, null)
        if (sizeStr.isNullOrEmpty()) {
            return null
        }
        return Gson().fromJson(sizeStr, Size::class.java)
    }

    private fun setSavedPreviewSize(size: Size) {
        val device = usbDevice ?: return
        val key = SAVED_SIZE_KEY_PREFIX + USBMonitor.getProductKey(device)
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit {
            putString(key, Gson().toJson(size))
        }
    }

    private fun setCustomImageCaptureConfig(helper: ICameraHelper) {
        helper.imageCaptureConfig = helper.imageCaptureConfig.setJpegCompressionQuality(90)
    }

    private fun setCustomVideoCaptureConfig(helper: ICameraHelper) {
        helper.videoCaptureConfig = helper.videoCaptureConfig
            .setBitRate((1024 * 1024 * 25 * 0.25).toInt())
            .setVideoFrameRate(25)
            .setIFrameInterval(1)
    }

    companion object {
        private val TAG = UvcTestActivity::class.java.simpleName
        private const val DEBUG = true

        private const val DEFAULT_WIDTH = 640
        private const val DEFAULT_HEIGHT = 480

        private const val REQUEST_CAMERA_PERMISSION = 102

        private const val PREFS_NAME = "uvc_camera_prefs"
        private const val SAVED_SIZE_KEY_PREFIX = "saved_preview_size_"
    }
}
