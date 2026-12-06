package com.dimadesu.lifestreamer.camera

import org.junit.Assert.assertEquals
import org.junit.Test

class CompositionModeTest {

    @Test
    fun `pip corners have equal horizontal and vertical pixel margins across resolutions and aspect ratios`() {
        val resolutions = listOf(
            3840 to 2160,
            1920 to 1080,
            1280 to 720,
            854 to 480,
            1080 to 1920,
            720 to 1280,
            1440 to 1080,
            1080 to 1080
        )

        for ((width, height) in resolutions) {
            val expectedMarginPx = 0.05f * minOf(width, height)

            val topRight = CompositionMode.PIP_TOP_RIGHT.getNormalizedRects(2, width, height)[1]
            assertEquals("PIP_TOP_RIGHT right margin at ${width}x$height", expectedMarginPx, (1f - topRight.right) * width, 0.01f)
            assertEquals("PIP_TOP_RIGHT top margin at ${width}x$height", expectedMarginPx, topRight.top * height, 0.01f)
            assertEquals(0.30f, topRight.right - topRight.left, 1e-5f)
            assertEquals(0.30f, topRight.bottom - topRight.top, 1e-5f)

            val topLeft = CompositionMode.PIP_TOP_LEFT.getNormalizedRects(2, width, height)[1]
            assertEquals("PIP_TOP_LEFT left margin at ${width}x$height", expectedMarginPx, topLeft.left * width, 0.01f)
            assertEquals("PIP_TOP_LEFT top margin at ${width}x$height", expectedMarginPx, topLeft.top * height, 0.01f)
            assertEquals(0.30f, topLeft.right - topLeft.left, 1e-5f)
            assertEquals(0.30f, topLeft.bottom - topLeft.top, 1e-5f)

            val bottomRight = CompositionMode.PIP_BOTTOM_RIGHT.getNormalizedRects(2, width, height)[1]
            assertEquals("PIP_BOTTOM_RIGHT right margin at ${width}x$height", expectedMarginPx, (1f - bottomRight.right) * width, 0.01f)
            assertEquals("PIP_BOTTOM_RIGHT bottom margin at ${width}x$height", expectedMarginPx, (1f - bottomRight.bottom) * height, 0.01f)
            assertEquals(0.30f, bottomRight.right - bottomRight.left, 1e-5f)
            assertEquals(0.30f, bottomRight.bottom - bottomRight.top, 1e-5f)

            val bottomLeft = CompositionMode.PIP_BOTTOM_LEFT.getNormalizedRects(2, width, height)[1]
            assertEquals("PIP_BOTTOM_LEFT left margin at ${width}x$height", expectedMarginPx, bottomLeft.left * width, 0.01f)
            assertEquals("PIP_BOTTOM_LEFT bottom margin at ${width}x$height", expectedMarginPx, (1f - bottomLeft.bottom) * height, 0.01f)
            assertEquals(0.30f, bottomLeft.right - bottomLeft.left, 1e-5f)
            assertEquals(0.30f, bottomLeft.bottom - bottomLeft.top, 1e-5f)
        }
    }

    @Test
    fun `same aspect ratio produces identical normalized rects across stream and preview resolutions`() {
        val rect720p = CompositionMode.PIP_TOP_RIGHT.getNormalizedRects(2, 1280, 720)[1]
        val rect1080p = CompositionMode.PIP_TOP_RIGHT.getNormalizedRects(2, 1920, 1080)[1]
        val rect4k = CompositionMode.PIP_TOP_RIGHT.getNormalizedRects(2, 3840, 2160)[1]

        assertEquals(rect1080p.left, rect720p.left, 1e-6f)
        assertEquals(rect1080p.top, rect720p.top, 1e-6f)
        assertEquals(rect1080p.right, rect720p.right, 1e-6f)
        assertEquals(rect1080p.bottom, rect720p.bottom, 1e-6f)

        assertEquals(rect1080p.left, rect4k.left, 1e-6f)
        assertEquals(rect1080p.top, rect4k.top, 1e-6f)
        assertEquals(rect1080p.right, rect4k.right, 1e-6f)
        assertEquals(rect1080p.bottom, rect4k.bottom, 1e-6f)
    }

    @Test
    fun `fallback without viewport dimensions keeps default 5 percent normalized margin`() {
        val pip = CompositionMode.PIP_TOP_RIGHT.getNormalizedRects(2)[1]
        assertEquals(0.65f, pip.left, 1e-6f)
        assertEquals(0.05f, pip.top, 1e-6f)
        assertEquals(0.95f, pip.right, 1e-6f)
        assertEquals(0.35f, pip.bottom, 1e-6f)
    }
}
