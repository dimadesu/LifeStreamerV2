package com.dimadesu.lifestreamer.uvc

import com.herohan.uvcapp.CameraHelper
import com.serenegiant.usb.Size
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class UvcSourceCoordinatorTest {

    private class FakeBackend(
        var devices: MutableList<UvcDeviceRef> = mutableListOf(),
        val permittedDevices: MutableSet<String> = mutableSetOf()
    ) : IUvcCameraBackend {
        override val cameraHelper: CameraHelper? = null
        override val deviceList: List<UvcDeviceRef> get() = devices

        var callback: IUvcCameraBackend.StateCallback? = null
        val selectedDevices = mutableListOf<UvcDeviceRef>()
        val openedSizes = mutableListOf<Size?>()
        var startPreviewCalls = 0
        var stopPreviewCalls = 0
        var closeCameraCalls = 0
        var releaseCalls = 0

        override fun setStateCallback(callback: IUvcCameraBackend.StateCallback?) {
            this.callback = callback
        }

        override fun hasPermission(device: UvcDeviceRef): Boolean {
            return permittedDevices.contains(device.deviceName)
        }

        override fun selectDevice(device: UvcDeviceRef) {
            selectedDevices.add(device)
        }

        override fun openCamera(size: Size?) {
            openedSizes.add(size)
        }

        override fun startPreview() {
            startPreviewCalls++
        }

        override fun stopPreview() {
            stopPreviewCalls++
        }

        override fun closeCamera() {
            closeCameraCalls++
        }

        override fun release() {
            releaseCalls++
        }
    }

    private enum class VideoSourceKind { CAMERA, BITMAP, UVC }

    private class RecordingHost : UvcSourceCoordinator.Host {
        var currentSource = VideoSourceKind.CAMERA
        var blurTransitions = 0
        var uvcSwitches = 0
        var bitmapSwitches = 0
        var cameraReadyCalls = 0
        var savedConfigToReturn: Size? = null
        val statusHistory = mutableListOf<String?>()
        val toasts = mutableListOf<String>()
        val errors = mutableListOf<String>()
        var throwOnSwitchToUvc: Exception? = null

        val lastStatus: String? get() = statusHistory.lastOrNull()

        override fun isVideoSourceUvc(): Boolean = currentSource == VideoSourceKind.UVC

        override fun isVideoSourceBitmap(): Boolean = currentSource == VideoSourceKind.BITMAP

        override suspend fun switchToUvcSource(backend: IUvcCameraBackend) {
            throwOnSwitchToUvc?.let { throw it }
            uvcSwitches++
            currentSource = VideoSourceKind.UVC
        }

        override suspend fun switchToBitmapFallback() {
            bitmapSwitches++
            currentSource = VideoSourceKind.BITMAP
        }

        override fun startBlurTransition() {
            blurTransitions++
        }

        override fun onUvcCameraReady(backend: IUvcCameraBackend) {
            cameraReadyCalls++
        }

        override fun getSavedVideoConfig(device: UvcDeviceRef): Size? = savedConfigToReturn

        override fun postUvcStatus(message: String?) {
            statusHistory.add(message)
        }

        override fun postToast(message: String) {
            toasts.add(message)
        }

        override fun postError(message: String) {
            errors.add(message)
        }
    }

    private fun newCoordinator(
        backendQueue: ArrayDeque<FakeBackend>,
        scope: CoroutineScope,
        host: RecordingHost
    ): UvcSourceCoordinator {
        return UvcSourceCoordinator(
            backendFactory = { backendQueue.removeFirst() },
            scope = scope,
            ioDispatcher = Dispatchers.Unconfined,
            host = host
        )
    }

    @Test
    fun enable_withNoDevices_switchesToBitmapAndWaitsForCamera() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val backend = FakeBackend()
        val host = RecordingHost()
        val coordinator = newCoordinator(ArrayDeque(listOf(backend)), scope, host)

        coordinator.enable()

        assertTrue(coordinator.isActive)
        assertEquals(VideoSourceKind.BITMAP, host.currentSource)
        assertEquals(1, host.bitmapSwitches)
        assertEquals(0, host.uvcSwitches)
        assertEquals(UvcSourceCoordinator.STATUS_WAITING_FOR_CAMERA, host.lastStatus)
        assertTrue(backend.selectedDevices.isEmpty())
        assertTrue(host.errors.isEmpty())

        scope.cancel()
    }

    @Test
    fun enableWithNoDevice_thenAttachOpenCameraOpen_transitionsToUvcAndClearsStatus() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val device = UvcDeviceRef("usb-cam-1")
        val backend = FakeBackend()
        val host = RecordingHost()
        val savedSize = Size(0, 1920, 1080, 30, emptyList())
        host.savedConfigToReturn = savedSize
        val coordinator = newCoordinator(ArrayDeque(listOf(backend)), scope, host)

        coordinator.enable()
        assertEquals(VideoSourceKind.BITMAP, host.currentSource)
        assertEquals(UvcSourceCoordinator.STATUS_WAITING_FOR_CAMERA, host.lastStatus)

        // User plugs in USB camera later (no permission yet)
        backend.devices.add(device)
        backend.callback!!.onAttach(device)
        assertEquals(listOf(device), backend.selectedDevices)
        assertEquals(UvcSourceCoordinator.STATUS_WAITING_FOR_PERMISSION, host.lastStatus)
        assertEquals(0, host.blurTransitions)

        // User grants permission -> onDeviceOpen fires
        backend.permittedDevices.add(device.deviceName)
        backend.callback!!.onDeviceOpen(device, isFirstOpen = true)

        assertEquals(1, host.blurTransitions)
        assertEquals(VideoSourceKind.UVC, host.currentSource)
        assertEquals(1, host.uvcSwitches)
        assertEquals(listOf<Size?>(savedSize), backend.openedSizes)
        assertEquals(UvcSourceCoordinator.STATUS_CONNECTING, host.lastStatus)

        // Camera finishes opening -> onCameraOpen fires
        backend.callback!!.onCameraOpen(device)
        assertEquals(1, host.cameraReadyCalls)
        assertNull(host.lastStatus)

        scope.cancel()
    }

    @Test
    fun enable_withPermittedDevice_switchesDirectlyToUvc_andIgnoresDuplicate150msAttach() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val device = UvcDeviceRef("usb-cam-1")
        val backend = FakeBackend(
            devices = mutableListOf(device),
            permittedDevices = mutableSetOf(device.deviceName)
        )
        val host = RecordingHost()
        val coordinator = newCoordinator(ArrayDeque(listOf(backend)), scope, host)

        coordinator.enable()

        assertTrue(coordinator.isActive)
        assertEquals(VideoSourceKind.UVC, host.currentSource)
        assertEquals(0, host.bitmapSwitches)
        assertEquals(1, host.uvcSwitches)
        assertEquals(listOf(device), backend.selectedDevices)
        assertEquals(UvcSourceCoordinator.STATUS_CONNECTING, host.lastStatus)

        // USBMonitor's 150ms initial scan fires onAttach for the already-selected device
        backend.callback!!.onAttach(device)
        assertEquals(1, backend.selectedDevices.size)

        // Device opens -> already on UVC so no duplicate switch or blur transition
        backend.callback!!.onDeviceOpen(device, isFirstOpen = true)
        assertEquals(1, host.uvcSwitches)
        assertEquals(0, host.blurTransitions)
        assertEquals(1, backend.openedSizes.size)

        backend.callback!!.onCameraOpen(device)
        assertNull(host.lastStatus)
        assertEquals(1, host.cameraReadyCalls)

        scope.cancel()
    }

    @Test
    fun enable_withUnpermittedDevice_switchesToBitmapRequestsPermission_thenTransitionsOnOpen() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val device = UvcDeviceRef("usb-cam-1")
        val backend = FakeBackend(devices = mutableListOf(device))
        val host = RecordingHost()
        val coordinator = newCoordinator(ArrayDeque(listOf(backend)), scope, host)

        coordinator.enable()

        assertEquals(VideoSourceKind.BITMAP, host.currentSource)
        assertEquals(1, host.bitmapSwitches)
        assertEquals(0, host.uvcSwitches)
        assertEquals(UvcSourceCoordinator.STATUS_WAITING_FOR_PERMISSION, host.lastStatus)
        assertEquals(listOf(device), backend.selectedDevices)

        // Duplicate attach from USBMonitor should be ignored while permission prompt is up
        backend.callback!!.onAttach(device)
        assertEquals(1, backend.selectedDevices.size)

        // Permission granted
        backend.callback!!.onDeviceOpen(device, isFirstOpen = true)
        assertEquals(1, host.blurTransitions)
        assertEquals(VideoSourceKind.UVC, host.currentSource)
        assertEquals(1, backend.openedSizes.size)

        backend.callback!!.onCameraOpen(device)
        assertNull(host.lastStatus)

        scope.cancel()
    }

    @Test
    fun onCancel_resetsOpeningStateStaysOnBitmap_andAllowsLaterAttach() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val device = UvcDeviceRef("usb-cam-1")
        val backend = FakeBackend(devices = mutableListOf(device))
        val host = RecordingHost()
        val coordinator = newCoordinator(ArrayDeque(listOf(backend)), scope, host)

        coordinator.enable()
        assertEquals(VideoSourceKind.BITMAP, host.currentSource)

        // User denies USB permission dialog
        backend.callback!!.onCancel(device)
        assertEquals(VideoSourceKind.BITMAP, host.currentSource)
        assertEquals(UvcSourceCoordinator.STATUS_PERMISSION_DENIED, host.lastStatus)
        assertEquals(listOf("USB permission denied"), host.toasts)

        // User replugs camera and grants permission
        backend.permittedDevices.add(device.deviceName)
        backend.callback!!.onAttach(device)
        assertEquals(2, backend.selectedDevices.size)
        backend.callback!!.onDeviceOpen(device, isFirstOpen = true)
        assertEquals(VideoSourceKind.UVC, host.currentSource)

        scope.cancel()
    }

    @Test
    fun onDetach_switchesToBitmapAndAutoReconnectsOnNextAttach() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val device = UvcDeviceRef("usb-cam-1")
        val unrelatedDevice = UvcDeviceRef("usb-hub-other")
        val backend = FakeBackend(
            devices = mutableListOf(device),
            permittedDevices = mutableSetOf(device.deviceName)
        )
        val host = RecordingHost()
        val coordinator = newCoordinator(ArrayDeque(listOf(backend)), scope, host)

        coordinator.enable()
        backend.callback!!.onDeviceOpen(device, isFirstOpen = true)
        backend.callback!!.onCameraOpen(device)
        assertEquals(VideoSourceKind.UVC, host.currentSource)

        // Detach of an unrelated device is ignored
        backend.callback!!.onDetach(unrelatedDevice)
        assertEquals(VideoSourceKind.UVC, host.currentSource)

        // Detach of active camera switches to bitmap fallback with waiting overlay
        backend.callback!!.onDetach(device)
        assertEquals(VideoSourceKind.BITMAP, host.currentSource)
        assertEquals(UvcSourceCoordinator.STATUS_WAITING_FOR_CAMERA, host.lastStatus)

        // Replugging camera reconnects automatically
        backend.callback!!.onAttach(device)
        assertEquals(2, backend.selectedDevices.size)
        backend.callback!!.onDeviceOpen(device, isFirstOpen = false)
        assertEquals(VideoSourceKind.UVC, host.currentSource)
        backend.callback!!.onCameraOpen(device)
        assertNull(host.lastStatus)

        scope.cancel()
    }

    @Test
    fun onError_fallsBackToBitmapAndAllowsRetryOnAttach() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val device = UvcDeviceRef("usb-cam-1")
        val backend = FakeBackend(
            devices = mutableListOf(device),
            permittedDevices = mutableSetOf(device.deviceName)
        )
        val host = RecordingHost()
        val coordinator = newCoordinator(ArrayDeque(listOf(backend)), scope, host)

        coordinator.enable()
        backend.callback!!.onDeviceOpen(device, isFirstOpen = true)
        assertEquals(VideoSourceKind.UVC, host.currentSource)

        backend.callback!!.onError(device, "CAMERA_OPEN_ERROR_BUSY")
        assertEquals(VideoSourceKind.BITMAP, host.currentSource)
        assertEquals(UvcSourceCoordinator.STATUS_CAMERA_ERROR, host.lastStatus)

        // Can recover on subsequent attach
        backend.callback!!.onAttach(device)
        assertEquals(2, backend.selectedDevices.size)

        scope.cancel()
    }

    @Test
    fun disable_clearsStatusMarksInactive_andIgnoresLateCallbacks() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val device = UvcDeviceRef("usb-cam-1")
        val backend = FakeBackend()
        val host = RecordingHost()
        val coordinator = newCoordinator(ArrayDeque(listOf(backend)), scope, host)

        coordinator.enable()
        val capturedCallback = backend.callback!!
        assertEquals(UvcSourceCoordinator.STATUS_WAITING_FOR_CAMERA, host.lastStatus)

        val returnedBackend = coordinator.disable()
        assertSame(backend, returnedBackend)
        assertFalse(coordinator.isActive)
        assertNull(host.lastStatus)
        assertNull(backend.callback)

        // Even if a previously captured callback fires late, coordinator ignores it
        capturedCallback.onAttach(device)
        capturedCallback.onDeviceOpen(device, isFirstOpen = true)
        capturedCallback.onCameraOpen(device)
        assertTrue(backend.selectedDevices.isEmpty())
        assertEquals(0, host.uvcSwitches)
        assertEquals(0, host.cameraReadyCalls)

        scope.cancel()
    }
}
