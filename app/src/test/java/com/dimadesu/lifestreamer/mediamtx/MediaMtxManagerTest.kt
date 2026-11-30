package com.dimadesu.lifestreamer.mediamtx

import org.junit.Assert.assertEquals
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
    fun `buildServerUrls includes RTMP and SRT publish URLs for each active interface`() {
        val ipPairs = listOf(
            "wlan0" to "192.168.1.42",
            "ap0" to "192.168.43.1"
        )
        val urls = MediaMtxManager.buildServerUrls(ipPairs)

        assertEquals(7, urls.size)
        assertEquals(
            MediaMtxManager.ServerUrlEntry(
                interfaceName = "wlan0",
                protocol = "RTMP",
                url = "rtmp://192.168.1.42:1935/publish/live"
            ),
            urls[3]
        )
        assertEquals(
            MediaMtxManager.ServerUrlEntry(
                interfaceName = "wlan0 (publish)",
                protocol = "SRT",
                url = "srt://192.168.1.42:8890?streamid=publish:publish/live"
            ),
            urls[4]
        )
        assertEquals(
            MediaMtxManager.ServerUrlEntry(
                interfaceName = "ap0",
                protocol = "RTMP",
                url = "rtmp://192.168.43.1:1935/publish/live"
            ),
            urls[5]
        )
        assertEquals(
            MediaMtxManager.ServerUrlEntry(
                interfaceName = "ap0 (publish)",
                protocol = "SRT",
                url = "srt://192.168.43.1:8890?streamid=publish:publish/live"
            ),
            urls[6]
        )
    }
}
