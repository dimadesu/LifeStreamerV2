package com.dimadesu.lifestreamer.uvc

import android.content.Context
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.util.Log
import com.herohan.uvcapp.CameraException
import com.herohan.uvcapp.CameraHelper
import com.herohan.uvcapp.ICameraHelper
import com.serenegiant.usb.Size
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Lightweight device identifier so [UvcSourceCoordinator] can be tested on the JVM
 * without constructing framework [UsbDevice] instances.
 */
data class UvcDeviceRef(
    val deviceName: String,
    val usbDevice: UsbDevice? = null
)

/**
 * Abstraction over [CameraHelper] and [UsbManager] for [UvcSourceCoordinator].
 */
interface IUvcCameraBackend {
    interface StateCallback {
        fun onAttach(device: UvcDeviceRef)
        fun onDeviceOpen(device: UvcDeviceRef, isFirstOpen: Boolean)
        fun onCameraOpen(device: UvcDeviceRef)
        fun onCameraClose(device: UvcDeviceRef)
        fun onDeviceClose(device: UvcDeviceRef)
        fun onDetach(device: UvcDeviceRef)
        fun onCancel(device: UvcDeviceRef)
        fun onError(device: UvcDeviceRef?, message: String?)
    }

    val cameraHelper: CameraHelper?
    val deviceList: List<UvcDeviceRef>

    fun setStateCallback(callback: StateCallback?)
    fun hasPermission(device: UvcDeviceRef): Boolean
    fun selectDevice(device: UvcDeviceRef)
    fun openCamera(size: Size?)
    fun startPreview()
    fun stopPreview()
    fun closeCamera()
    fun release()
}

/**
 * Production [IUvcCameraBackend] backed by UVCAndroid's [CameraHelper] and Android's [UsbManager].
 */
class RealUvcCameraBackend(context: Context) : IUvcCameraBackend {
    private val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
    private val helper = CameraHelper()

    @Volatile
    private var currentCallback: IUvcCameraBackend.StateCallback? = null

    override val cameraHelper: CameraHelper
        get() = helper

    override val deviceList: List<UvcDeviceRef>
        get() = helper.deviceList?.map { UvcDeviceRef(it.deviceName, it) } ?: emptyList()

    override fun setStateCallback(callback: IUvcCameraBackend.StateCallback?) {
        currentCallback = callback
        if (callback == null) {
            return
        }
        helper.setStateCallback(object : ICameraHelper.StateCallback {
            override fun onAttach(device: UsbDevice) {
                currentCallback?.onAttach(UvcDeviceRef(device.deviceName, device))
            }

            override fun onDeviceOpen(device: UsbDevice, isFirstOpen: Boolean) {
                currentCallback?.onDeviceOpen(UvcDeviceRef(device.deviceName, device), isFirstOpen)
            }

            override fun onCameraOpen(device: UsbDevice) {
                currentCallback?.onCameraOpen(UvcDeviceRef(device.deviceName, device))
            }

            override fun onCameraClose(device: UsbDevice) {
                currentCallback?.onCameraClose(UvcDeviceRef(device.deviceName, device))
            }

            override fun onDeviceClose(device: UsbDevice) {
                currentCallback?.onDeviceClose(UvcDeviceRef(device.deviceName, device))
            }

            override fun onDetach(device: UsbDevice) {
                currentCallback?.onDetach(UvcDeviceRef(device.deviceName, device))
            }

            override fun onCancel(device: UsbDevice) {
                currentCallback?.onCancel(UvcDeviceRef(device.deviceName, device))
            }

            override fun onError(device: UsbDevice?, e: CameraException?) {
                val ref = device?.let { UvcDeviceRef(it.deviceName, it) }
                currentCallback?.onError(ref, e?.toString())
            }
        })
    }

    override fun hasPermission(device: UvcDeviceRef): Boolean {
        val raw = device.usbDevice ?: return false
        return usbManager.hasPermission(raw)
    }

    override fun selectDevice(device: UvcDeviceRef) {
        device.usbDevice?.let { helper.selectDevice(it) }
    }

    override fun openCamera(size: Size?) {
        helper.openCamera(size)
    }

    override fun startPreview() {
        helper.startPreview()
    }

    override fun stopPreview() {
        helper.stopPreview()
    }

    override fun closeCamera() {
        helper.closeCamera()
    }

    override fun release() {
        helper.release()
    }
}

/**
 * Coordinates USB (UVC) camera lifecycle, waiting-on-bitmap fallback, permission prompts,
 * and automatic hotplug attachment/detachment.
 */
class UvcSourceCoordinator(
    private val backendFactory: () -> IUvcCameraBackend,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val host: Host
) {
    interface Host {
        fun isVideoSourceUvc(): Boolean
        fun isVideoSourceBitmap(): Boolean
        suspend fun switchToUvcSource(backend: IUvcCameraBackend)
        suspend fun switchToBitmapFallback()
        fun startBlurTransition()
        fun onUvcCameraReady(backend: IUvcCameraBackend)
        fun getSavedVideoConfig(device: UvcDeviceRef): Size?
        fun postUvcStatus(message: String?)
        fun postToast(message: String)
        fun postError(message: String)
    }

    companion object {
        private const val TAG = "UvcSourceCoordinator"

        const val STATUS_WAITING_FOR_CAMERA = "Waiting for USB camera"
        const val STATUS_WAITING_FOR_PERMISSION = "Waiting for USB permission"
        const val STATUS_CONNECTING = "Connecting USB camera"
        const val STATUS_PERMISSION_DENIED = "USB permission denied\nWaiting for USB camera"
        const val STATUS_CAMERA_ERROR = "USB camera error\nWaiting for USB camera"
    }

    @Volatile
    var isActive: Boolean = false
        private set

    private var activeBackend: IUvcCameraBackend? = null
    private var activeDeviceName: String? = null
    private var isOpeningDevice: Boolean = false
    private var isCameraOpen: Boolean = false
    private var transitionJob: Job? = null

    /**
     * Enables USB source mode.
     *
     * - If a permitted UVC device is already attached, switches directly to [UvcVideoSource].
     * - If a UVC device is attached without USB permission, switches to bitmap fallback and
     *   requests permission.
     * - If no UVC device is attached, switches to bitmap fallback and waits for `onAttach`.
     */
    suspend fun enable() {
        val staleBackend = disable()

        val backend = backendFactory()
        activeBackend = backend
        isActive = true
        activeDeviceName = null
        isOpeningDevice = false
        isCameraOpen = false

        // Release any previous helper asynchronously off the caller path
        staleBackend?.let { old ->
            scope.launch(ioDispatcher) {
                releaseBackendQuietly(old, closeFirst = true)
            }
        }

        backend.setStateCallback(createCallback(backend))

        val devices = backend.deviceList
        if (devices.isEmpty()) {
            Log.i(TAG, "No UVC devices connected - switching to bitmap fallback and waiting")
            host.postUvcStatus(STATUS_WAITING_FOR_CAMERA)
            host.switchToBitmapFallback()
            return
        }

        val device = devices[0]
        Log.i(TAG, "Selecting initial UVC device: ${device.deviceName}")
        activeDeviceName = device.deviceName
        isOpeningDevice = true

        if (!backend.hasPermission(device)) {
            Log.d(TAG, "No USB permission yet for ${device.deviceName} - switching to bitmap while requesting")
            host.postUvcStatus(STATUS_WAITING_FOR_PERMISSION)
            host.switchToBitmapFallback()
            if (isActive && activeBackend === backend) {
                backend.selectDevice(device)
            }
            return
        }

        Log.d(TAG, "USB permission already granted for ${device.deviceName} - switching directly to UVC")
        host.postUvcStatus(STATUS_CONNECTING)
        try {
            host.switchToUvcSource(backend)
            if (isActive && activeBackend === backend) {
                backend.selectDevice(device)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to switch directly to UVC source: ${e.message}", e)
            activeDeviceName = null
            isOpeningDevice = false
            host.postUvcStatus(STATUS_CAMERA_ERROR)
            host.switchToBitmapFallback()
            host.postError("Failed to switch to USB camera: ${e.message}")
        }
    }

    /**
     * Disables USB source mode, clears status, and returns the previous backend for the caller
     * to close/release after switching away from [UvcVideoSource].
     */
    fun disable(): IUvcCameraBackend? {
        isActive = false
        transitionJob?.cancel()
        transitionJob = null
        activeDeviceName = null
        isOpeningDevice = false
        isCameraOpen = false
        host.postUvcStatus(null)

        val old = activeBackend
        activeBackend = null
        old?.setStateCallback(null)
        return old
    }

    /**
     * Disables USB source mode and releases any active backend asynchronously on [ioDispatcher].
     */
    fun disableAndReleaseAsync() {
        val old = disable() ?: return
        scope.launch(ioDispatcher) {
            releaseBackendQuietly(old, closeFirst = true)
        }
    }

    /**
     * Synchronously stops preview, closes, and releases the active backend (used on teardown).
     */
    fun releaseBlocking() {
        val old = disable() ?: return
        try {
            old.stopPreview()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to stop UVC preview on release: ${e.message}")
        }
        releaseBackendQuietly(old, closeFirst = true)
    }

    private fun createCallback(backend: IUvcCameraBackend): IUvcCameraBackend.StateCallback {
        return object : IUvcCameraBackend.StateCallback {
            override fun onAttach(device: UvcDeviceRef) {
                if (!isActive || activeBackend !== backend) {
                    Log.d(TAG, "Ignoring onAttach for ${device.deviceName} - coordinator inactive or stale backend")
                    return
                }
                if (activeDeviceName != null || isOpeningDevice || isCameraOpen) {
                    Log.d(TAG, "Ignoring duplicate onAttach for ${device.deviceName} (active=$activeDeviceName, opening=$isOpeningDevice, open=$isCameraOpen)")
                    return
                }

                Log.i(TAG, "UVC camera attached: ${device.deviceName}")
                activeDeviceName = device.deviceName
                isOpeningDevice = true
                isCameraOpen = false

                if (backend.hasPermission(device)) {
                    host.postUvcStatus(STATUS_CONNECTING)
                } else {
                    host.postUvcStatus(STATUS_WAITING_FOR_PERMISSION)
                }
                backend.selectDevice(device)
            }

            override fun onDeviceOpen(device: UvcDeviceRef, isFirstOpen: Boolean) {
                if (!isActive || activeBackend !== backend) {
                    Log.d(TAG, "Ignoring onDeviceOpen for ${device.deviceName} - coordinator inactive or stale backend")
                    return
                }
                Log.d(TAG, "UVC device opened: ${device.deviceName} (isFirstOpen=$isFirstOpen)")
                activeDeviceName = device.deviceName
                host.postUvcStatus(STATUS_CONNECTING)

                transitionJob?.cancel()
                transitionJob = scope.launch {
                    try {
                        if (!isActive || activeBackend !== backend) return@launch
                        if (!host.isVideoSourceUvc()) {
                            if (host.isVideoSourceBitmap()) {
                                host.startBlurTransition()
                            }
                            host.switchToUvcSource(backend)
                        }
                        if (!isActive || activeBackend !== backend) return@launch
                        val savedConfig = host.getSavedVideoConfig(device)
                        backend.openCamera(savedConfig)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e(TAG, "Error opening UVC device ${device.deviceName}: ${e.message}", e)
                        if (isActive && activeBackend === backend) {
                            activeDeviceName = null
                            isOpeningDevice = false
                            isCameraOpen = false
                            host.postUvcStatus(STATUS_CAMERA_ERROR)
                            host.switchToBitmapFallback()
                        }
                    }
                }
            }

            override fun onCameraOpen(device: UvcDeviceRef) {
                if (!isActive || activeBackend !== backend) {
                    Log.d(TAG, "Ignoring onCameraOpen for ${device.deviceName} - coordinator inactive or stale backend")
                    return
                }
                Log.i(TAG, "UVC camera opened and ready: ${device.deviceName}")
                isOpeningDevice = false
                isCameraOpen = true
                host.postUvcStatus(null)
                host.onUvcCameraReady(backend)
            }

            override fun onCameraClose(device: UvcDeviceRef) {
                Log.d(TAG, "UVC camera closed: ${device.deviceName}")
            }

            override fun onDeviceClose(device: UvcDeviceRef) {
                Log.d(TAG, "UVC device closed: ${device.deviceName}")
            }

            override fun onDetach(device: UvcDeviceRef) {
                if (!isActive || activeBackend !== backend) {
                    Log.d(TAG, "Ignoring onDetach for ${device.deviceName} - coordinator inactive or stale backend")
                    return
                }
                if (activeDeviceName != null && activeDeviceName != device.deviceName) {
                    Log.d(TAG, "Ignoring detach for unrelated device ${device.deviceName} (active=$activeDeviceName)")
                    return
                }

                Log.w(TAG, "UVC camera detached: ${device.deviceName} - falling back to bitmap")
                resetDeviceStateAndFallback(backend, STATUS_WAITING_FOR_CAMERA)
            }

            override fun onCancel(device: UvcDeviceRef) {
                if (!isActive || activeBackend !== backend) {
                    Log.d(TAG, "Ignoring onCancel for ${device.deviceName} - coordinator inactive or stale backend")
                    return
                }
                Log.d(TAG, "UVC camera permission cancelled: ${device.deviceName}")
                host.postToast("USB permission denied")
                resetDeviceStateAndFallback(backend, STATUS_PERMISSION_DENIED)
            }

            override fun onError(device: UvcDeviceRef?, message: String?) {
                if (!isActive || activeBackend !== backend) {
                    Log.d(TAG, "Ignoring onError - coordinator inactive or stale backend")
                    return
                }
                Log.e(TAG, "UVC camera error for ${device?.deviceName}: $message")
                resetDeviceStateAndFallback(backend, STATUS_CAMERA_ERROR)
            }
        }
    }

    private fun resetDeviceStateAndFallback(backend: IUvcCameraBackend, statusMessage: String) {
        transitionJob?.cancel()
        activeDeviceName = null
        isOpeningDevice = false
        isCameraOpen = false
        host.postUvcStatus(statusMessage)
        transitionJob = scope.launch {
            if (!isActive || activeBackend !== backend) return@launch
            if (!host.isVideoSourceBitmap()) {
                host.switchToBitmapFallback()
            }
        }
    }

    private fun releaseBackendQuietly(backend: IUvcCameraBackend, closeFirst: Boolean) {
        try {
            if (closeFirst) {
                backend.closeCamera()
            }
            backend.release()
        } catch (e: Exception) {
            Log.w(TAG, "Error releasing UVC backend: ${e.message}")
        }
    }
}
