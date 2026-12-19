package com.dimadesu.lifestreamer.mediamtx

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.PowerManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.dimadesu.lifestreamer.mediamtx.mtxmobile.Mtxmobile
import com.dimadesu.lifestreamer.mediamtx.mtxmobile.StatusListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.atomic.AtomicReference

/**
 * Manages the embedded MediaMTX server (RTMP + SRT) lifecycle, wake/Wi-Fi locks,
 * and network interface IP discovery for displaying copyable server URLs in the UI.
 */
@SuppressLint("StaticFieldLeak")
object MediaMtxManager {

    private const val TAG = "MediaMtxManager"

    const val DEFAULT_RTMP_PORT = 1935
    const val DEFAULT_SRT_PORT = 8890
    const val DEFAULT_STREAM_PATH = "publish/live"
    const val PROTOCOL_RTMP = "RTMP"
    const val PROTOCOL_SRT = "SRT"

    /**
     * Represents a copyable server URL entry for a specific network interface.
     */
    data class ServerUrlEntry(
        val interfaceName: String,
        val protocol: String,
        val url: String
    )

    // Single-parallelism dispatcher runs launched jobs in submission order, so a fast
    // start/stop/start sequence is applied in the order it was requested.
    @OptIn(ExperimentalCoroutinesApi::class)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val lifecycleMutex = Mutex()

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val _serverUrls = MutableStateFlow<List<ServerUrlEntry>>(
        buildServerUrls(emptyList())
    )
    val serverUrls: StateFlow<List<ServerUrlEntry>> = _serverUrls.asStateFlow()

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var hotspotReceiver: BroadcastReceiver? = null
    @Volatile
    private var registeredContext: Context? = null
    private val hotspotRefreshJob = AtomicReference<Job?>(null)

    /**
     * Staggered follow-up delays after a hotspot/tethering broadcast. Android fires
     * WIFI_AP_STATE_CHANGED before IpServer finishes assigning the SoftAP IPv4 address
     * (or tearing it down), so a single immediate scan often misses the new/removed IP.
     * Delays are sequential, giving rescans at roughly +400ms, +1000ms and +2000ms.
     */
    private val hotspotRefreshDelaysMs = longArrayOf(400L, 600L, 1_000L)

    /**
     * Interfaces that are never useful for an external device (e.g. an action camera) to
     * reach the server over the LAN: loopback, cellular, VPN tunnels, Wi-Fi Direct / Aware,
     * IPv6 transition (CLAT) and assorted kernel virtual/tunnel devices.
     */
    private val excludedInterfaceRegex = Regex(
        "(?i)^(lo|rmnet|r_rmnet|ccmni|pdp|wwan|mhi|epdg|v4-|clat|tun|tap|ppp|ipsec|ip_vti|ip6_vti|" +
            "p2p|aware|nan|dummy|ifb|sit|ip6tnl|gre|gretap|erspan|ip6gre|veth).*"
    )

    /**
     * Notified by the native server (on a Go-owned thread) after a listener fails
     * unrecoverably and the server has shut itself down.
     */
    private val nativeStatusListener by lazy {
        object : StatusListener {
            override fun onFatalError(message: String?) {
                Log.e(TAG, "Embedded MediaMTX server stopped after fatal error: $message")
                scope.launch {
                    lifecycleMutex.withLock {
                        // The server may have been restarted in the meantime.
                        if (isNativeRunningSafe()) return@withLock
                        unregisterNetworkObserversLocked()
                        _isRunning.value = false
                        _lastError.value = message ?: "Server stopped unexpectedly"
                        releaseWakeLocksLocked()
                    }
                }
            }
        }
    }
    private var statusListenerRegistered = false

    /**
     * Start the embedded MediaMTX server on [rtmpPort] and [srtPort].
     * Acquires partial WakeLock and WifiLock and begins observing network interfaces.
     */
    fun start(
        context: Context,
        rtmpPort: Int = DEFAULT_RTMP_PORT,
        srtPort: Int = DEFAULT_SRT_PORT
    ) {
        val appContext = context.applicationContext
        scope.launch {
            lifecycleMutex.withLock {
                refreshUrlsInternal(rtmpPort, srtPort)
                registerNetworkObserversLocked(appContext, rtmpPort, srtPort)

                if (isNativeRunningSafe()) {
                    _isRunning.value = true
                    _lastError.value = null
                    acquireWakeLocksLocked(appContext)
                    return@withLock
                }

                try {
                    if (!statusListenerRegistered) {
                        Mtxmobile.setStatusListener(nativeStatusListener)
                        statusListenerRegistered = true
                    }
                    Log.i(TAG, "Starting embedded MediaMTX server (RTMP :$rtmpPort, SRT :$srtPort)")
                    Mtxmobile.start(rtmpPort.toLong(), srtPort.toLong())
                    _isRunning.value = true
                    _lastError.value = null
                    acquireWakeLocksLocked(appContext)
                    refreshUrlsInternal(rtmpPort, srtPort)
                    Log.i(TAG, "Embedded MediaMTX server started")
                } catch (t: Throwable) {
                    Log.e(TAG, "Failed to start embedded MediaMTX server: ${t.message}", t)
                    unregisterNetworkObserversLocked()
                    _isRunning.value = false
                    _lastError.value = t.message ?: "Failed to start server"
                    releaseWakeLocksLocked()
                }
            }
        }
    }

    /**
     * Stop the embedded MediaMTX server and release WakeLock/WifiLock and network observers.
     */
    fun stop() {
        scope.launch {
            lifecycleMutex.withLock {
                unregisterNetworkObserversLocked()
                releaseWakeLocksLocked()
                try {
                    if (isNativeRunningSafe()) {
                        Log.i(TAG, "Stopping embedded MediaMTX server")
                        Mtxmobile.stop()
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "Error stopping embedded MediaMTX server: ${t.message}", t)
                } finally {
                    _isRunning.value = false
                    _lastError.value = null
                }
            }
        }
    }

    /**
     * Force a refresh of the device's IP addresses and generated RTMP / SRT URLs.
     */
    fun refreshUrls(
        rtmpPort: Int = DEFAULT_RTMP_PORT,
        srtPort: Int = DEFAULT_SRT_PORT
    ) {
        scope.launch {
            refreshUrlsInternal(rtmpPort, srtPort)
        }
    }

    private fun refreshUrlsInternal(rtmpPort: Int, srtPort: Int) {
        val ipPairs = getDeviceIpPairs()
        _serverUrls.value = buildServerUrls(ipPairs, rtmpPort, srtPort)
    }

    /**
     * Pure helper to build RTMP and SRT URLs from a list of `(interfaceName, ipv4Address)` pairs.
     * Results are grouped by protocol with all RTMP entries first, followed by all SRT entries.
     */
    internal fun buildServerUrls(
        ipPairs: List<Pair<String, String>>,
        rtmpPort: Int = DEFAULT_RTMP_PORT,
        srtPort: Int = DEFAULT_SRT_PORT,
        streamPath: String = DEFAULT_STREAM_PATH
    ): List<ServerUrlEntry> {
        val rtmpEntries = mutableListOf<ServerUrlEntry>()
        val srtEntries = mutableListOf<ServerUrlEntry>()

        // Always include localhost entries first within each protocol group
        rtmpEntries.add(
            ServerUrlEntry(
                interfaceName = "localhost",
                protocol = PROTOCOL_RTMP,
                url = "rtmp://localhost:$rtmpPort/$streamPath"
            )
        )
        srtEntries.add(
            ServerUrlEntry(
                interfaceName = "localhost (read / source)",
                protocol = PROTOCOL_SRT,
                url = "srt://localhost:$srtPort?streamid=read:$streamPath"
            )
        )
        srtEntries.add(
            ServerUrlEntry(
                interfaceName = "localhost (publish)",
                protocol = PROTOCOL_SRT,
                url = "srt://localhost:$srtPort?streamid=publish:$streamPath"
            )
        )

        for ((ifName, ip) in ipPairs) {
            rtmpEntries.add(
                ServerUrlEntry(
                    interfaceName = ifName,
                    protocol = PROTOCOL_RTMP,
                    url = "rtmp://$ip:$rtmpPort/$streamPath"
                )
            )
            srtEntries.add(
                ServerUrlEntry(
                    interfaceName = "$ifName (publish)",
                    protocol = PROTOCOL_SRT,
                    url = "srt://$ip:$srtPort?streamid=publish:$streamPath"
                )
            )
        }
        return rtmpEntries + srtEntries
    }

    /**
     * Returns `(interfaceName, ipv4Address)` pairs for active LAN-facing interfaces
     * (e.g. Wi-Fi `wlan0`, hotspot `ap0` / `swlan0`, USB tethering `rndis0`).
     * Cellular, VPN, Wi-Fi Direct and other virtual interfaces are skipped.
     */
    internal fun getDeviceIpPairs(): List<Pair<String, String>> {
        val results = mutableListOf<Pair<String, String>>()
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return results
            while (interfaces.hasMoreElements()) {
                val nif = interfaces.nextElement()
                val ifName = nif.name ?: continue
                val usable = try {
                    nif.isUp && !nif.isLoopback && !nif.isPointToPoint && !nif.isVirtual
                } catch (_: Exception) {
                    false
                }
                if (!usable || !isLanInterfaceName(ifName)) continue
                val addrs = nif.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (!addr.isLoopbackAddress && !addr.isLinkLocalAddress && addr is Inet4Address) {
                        val host = addr.hostAddress ?: continue
                        results.add(ifName to host)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error enumerating network interfaces: ${e.message}")
        }
        return results
    }

    /**
     * Pure helper: whether an interface with this name can plausibly be reached by
     * another device on the local network.
     */
    internal fun isLanInterfaceName(ifName: String): Boolean {
        return ifName.isNotBlank() && !excludedInterfaceRegex.matches(ifName)
    }

    private fun isNativeRunningSafe(): Boolean {
        return try {
            Mtxmobile.isRunning()
        } catch (_: Throwable) {
            false
        }
    }

    private fun registerNetworkObserversLocked(
        appContext: Context,
        rtmpPort: Int,
        srtPort: Int
    ) {
        if (registeredContext != null) return
        registeredContext = appContext

        try {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            connectivityManager = cm
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    refreshUrls(rtmpPort, srtPort)
                }

                override fun onLost(network: Network) {
                    refreshUrls(rtmpPort, srtPort)
                }

                override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                    refreshUrls(rtmpPort, srtPort)
                }
            }
            networkCallback = callback
            val request = NetworkRequest.Builder()
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm?.registerNetworkCallback(request, callback)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to register network callback: ${e.message}")
        }

        try {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    scheduleHotspotUrlRefreshes(rtmpPort, srtPort)
                }
            }
            hotspotReceiver = receiver
            val filter = IntentFilter().apply {
                addAction("android.net.wifi.WIFI_AP_STATE_CHANGED")
                addAction("android.net.conn.TETHER_STATE_CHANGED")
            }
            // TETHER_STATE_CHANGED is broadcast by the Tethering Mainline module
            // (NETWORK_STACK_UID, not SYSTEM_UID), so Android 13+ drops it when registered
            // with RECEIVER_NOT_EXPORTED. This receiver ignores intent extras and only
            // triggers a read-only rescan of local network interfaces.
            ContextCompat.registerReceiver(
                appContext,
                receiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
        } catch (e: Exception) {
            Log.w(TAG, "Failed to register hotspot broadcast receiver: ${e.message}")
        }
    }

    private fun scheduleHotspotUrlRefreshes(rtmpPort: Int, srtPort: Int) {
        refreshUrls(rtmpPort, srtPort)
        if (registeredContext == null) return
        val job = scope.launch {
            for (delayMs in hotspotRefreshDelaysMs) {
                delay(delayMs)
                if (registeredContext == null) return@launch
                refreshUrlsInternal(rtmpPort, srtPort)
            }
        }
        hotspotRefreshJob.getAndSet(job)?.cancel()
        if (registeredContext == null) {
            hotspotRefreshJob.compareAndSet(job, null)
            job.cancel()
        }
    }

    private fun unregisterNetworkObserversLocked() {
        val ctx = registeredContext ?: return
        registeredContext = null
        hotspotRefreshJob.getAndSet(null)?.cancel()

        try {
            val cb = networkCallback
            if (cb != null) {
                connectivityManager?.unregisterNetworkCallback(cb)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to unregister network callback: ${e.message}")
        } finally {
            networkCallback = null
            connectivityManager = null
        }

        try {
            val receiver = hotspotReceiver
            if (receiver != null) {
                ctx.unregisterReceiver(receiver)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to unregister hotspot receiver: ${e.message}")
        } finally {
            hotspotReceiver = null
        }
    }

    @SuppressLint("WakelockTimeout")
    private fun acquireWakeLocksLocked(appContext: Context) {
        try {
            val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            if (pm != null && wakeLock?.isHeld != true) {
                wakeLock = pm.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "lifestreamer:mediamtx_wakelock"
                ).apply {
                    setReferenceCounted(false)
                    @Suppress("DEPRECATION")
                    acquire()
                }
                Log.i(TAG, "Acquired partial WakeLock for MediaMTX server")
            }

            val wm = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            if (wm != null && wifiLock?.isHeld != true) {
                @Suppress("DEPRECATION")
                wifiLock = wm.createWifiLock(
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF,
                    "lifestreamer:mediamtx_wifi_lock"
                ).apply {
                    setReferenceCounted(false)
                    acquire()
                }
                Log.i(TAG, "Acquired WifiLock for MediaMTX server")
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to acquire WakeLock/WifiLock for MediaMTX: ${e.message}")
        }
    }

    private fun releaseWakeLocksLocked() {
        try {
            wifiLock?.let { if (it.isHeld) it.release() }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to release WifiLock: ${e.message}")
        } finally {
            wifiLock = null
        }

        try {
            wakeLock?.let { if (it.isHeld) it.release() }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to release WakeLock: ${e.message}")
        } finally {
            wakeLock = null
        }
    }
}
