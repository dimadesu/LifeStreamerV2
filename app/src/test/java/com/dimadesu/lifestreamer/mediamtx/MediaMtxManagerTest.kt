package com.dimadesu.lifestreamer.mediamtx

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaMtxManagerTest {

    @Test
    fun `buildServerUrls returns localhost entries when no network interfaces exist`() {
        val urls = MediaMtxManager.buildServerUrls(emptyList())

        assertEquals(3, urls.size)
        assertEquals(
            MediaMtxManager.ServerUrlEntry(
                interfaceName = "localhost",
                protocol = "RTMP",
                url = "rtmp://localhost:1935/publish/live"
            ),
            urls[0]
        )
        assertEquals(
            MediaMtxManager.ServerUrlEntry(
                interfaceName = "localhost (publish)",
                protocol = "SRT",
                url = "srt://localhost:8890?streamid=publish:publish/live"
            ),
            urls[1]
        )
        assertEquals(
            MediaMtxManager.ServerUrlEntry(
                interfaceName = "localhost (read / source)",
                protocol = "SRT",
                url = "srt://localhost:8890?streamid=read:publish/live"
            ),
            urls[2]
        )
    }

    @Test
    fun `buildServerUrls groups all RTMP entries before SRT entries for active interfaces`() {
        val ipPairs = listOf(
            "wlan0" to "192.168.1.42",
            "ap0" to "192.168.43.1"
        )
        val urls = MediaMtxManager.buildServerUrls(ipPairs)

        assertEquals(
            listOf(
                MediaMtxManager.ServerUrlEntry(
                    interfaceName = "localhost",
                    protocol = "RTMP",
                    url = "rtmp://localhost:1935/publish/live"
                ),
                MediaMtxManager.ServerUrlEntry(
                    interfaceName = "wlan0",
                    protocol = "RTMP",
                    url = "rtmp://192.168.1.42:1935/publish/live"
                ),
                MediaMtxManager.ServerUrlEntry(
                    interfaceName = "ap0",
                    protocol = "RTMP",
                    url = "rtmp://192.168.43.1:1935/publish/live"
                ),
                MediaMtxManager.ServerUrlEntry(
                    interfaceName = "localhost (publish)",
                    protocol = "SRT",
                    url = "srt://localhost:8890?streamid=publish:publish/live"
                ),
                MediaMtxManager.ServerUrlEntry(
                    interfaceName = "localhost (read / source)",
                    protocol = "SRT",
                    url = "srt://localhost:8890?streamid=read:publish/live"
                ),
                MediaMtxManager.ServerUrlEntry(
                    interfaceName = "wlan0 (publish)",
                    protocol = "SRT",
                    url = "srt://192.168.1.42:8890?streamid=publish:publish/live"
                ),
                MediaMtxManager.ServerUrlEntry(
                    interfaceName = "ap0 (publish)",
                    protocol = "SRT",
                    url = "srt://192.168.43.1:8890?streamid=publish:publish/live"
                )
            ),
            urls
        )
    }

    @Test
    fun `isLanInterfaceName accepts Wi-Fi, hotspot and tethering interfaces`() {
        listOf("wlan0", "wlan1", "swlan0", "ap0", "softap0", "ap_br_wlan2", "rndis0", "usb0", "ncm0", "eth0", "bt-pan")
            .forEach { assertTrue("$it should be listed", MediaMtxManager.isLanInterfaceName(it)) }
    }

    @Test
    fun `isLanInterfaceName rejects cellular, VPN, Wi-Fi Direct and virtual interfaces`() {
        listOf(
            "lo", "rmnet_data0", "rmnet0", "r_rmnet_data0", "ccmni0", "pdp0", "wwan0", "v4-rmnet_data0", "clat4",
            "tun0", "tap0", "ppp0", "ipsec0", "p2p0", "p2p-wlan0-0", "aware_data0", "nan0", "dummy0", "ifb0",
            "sit0", "ip6tnl0", "veth0", ""
        ).forEach { assertFalse("'$it' should be hidden", MediaMtxManager.isLanInterfaceName(it)) }
    }
}
