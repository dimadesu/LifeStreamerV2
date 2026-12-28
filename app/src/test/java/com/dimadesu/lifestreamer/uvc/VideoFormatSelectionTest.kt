package com.dimadesu.lifestreamer.uvc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoFormatSelectionTest {

    private val formats = listOf(
        VideoFormatOption(
            type = 1,
            label = "MJPEG",
            resolutions = listOf(
                VideoResolutionOption(1920, 1080, listOf(60, 30)),
                VideoResolutionOption(1280, 720, listOf(30))
            )
        ),
        VideoFormatOption(
            type = 2,
            label = "YUV",
            resolutions = listOf(
                VideoResolutionOption(640, 480, listOf(15))
            )
        )
    )

    @Test
    fun returnsNullWhenFormatsEmpty() {
        assertNull(normalizeVideoFormatSelection(emptyList(), VideoFormatSelection(1, 1920, 1080, 30)))
    }

    @Test
    fun keepsValidSelectionUnchanged() {
        val selection = VideoFormatSelection(type = 1, width = 1920, height = 1080, fps = 30)
        assertEquals(selection, normalizeVideoFormatSelection(formats, selection))
    }

    @Test
    fun fallsBackResolutionAndFpsWhenSwitchingFormat() {
        val selection = VideoFormatSelection(type = 2, width = 1920, height = 1080, fps = 60)
        assertEquals(
            VideoFormatSelection(type = 2, width = 640, height = 480, fps = 15),
            normalizeVideoFormatSelection(formats, selection)
        )
    }

    @Test
    fun fallsBackFpsWhenResolutionDoesNotSupportCurrentFps() {
        val selection = VideoFormatSelection(type = 1, width = 1280, height = 720, fps = 60)
        assertEquals(
            VideoFormatSelection(type = 1, width = 1280, height = 720, fps = 30),
            normalizeVideoFormatSelection(formats, selection)
        )
    }
}
