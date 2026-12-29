package com.dimadesu.lifestreamer.ui.main.compose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsDrawerLayoutTest {

    @Test
    fun `short trailing measures trailing first so long leading uses remaining width`() {
        val rowWidth = 328
        val gap = 12
        val trailingNatural = 115 // e.g. "10000 Kbps"

        val allocation = planTwoColumnAllocation(
            maxRowWidthPx = rowWidth,
            gapPx = gap,
            trailingNaturalWidthPx = trailingNatural
        )

        assertTrue(allocation.measureTrailingFirst)
        assertEquals(174, allocation.firstMaxWidthPx)
        val leadingAvailable = (rowWidth - gap - trailingNatural)
        assertEquals(201, leadingAvailable)
        assertTrue(leadingAvailable + gap + trailingNatural <= rowWidth)
    }

    @Test
    fun `long trailing measures leading first so leading keeps fair share and gap is preserved`() {
        val rowWidth = 328
        val gap = 12
        val leadingNatural = 138 // e.g. "Stream orientation"
        val trailingNatural = 235 // e.g. "Auto (follow device rotation)"

        val allocation = planTwoColumnAllocation(
            maxRowWidthPx = rowWidth,
            gapPx = gap,
            trailingNaturalWidthPx = trailingNatural
        )

        assertFalse(allocation.measureTrailingFirst)
        assertEquals(142, allocation.firstMaxWidthPx)
        val measuredLeading = minOf(leadingNatural, allocation.firstMaxWidthPx)
        val trailingMax = rowWidth - gap - measuredLeading
        assertEquals(178, trailingMax)
        assertEquals(rowWidth, measuredLeading + gap + trailingMax)
    }

    @Test
    fun `short leading with long trailing lets trailing reclaim unused leading share`() {
        val rowWidth = 328
        val gap = 12
        val leadingNatural = 60 // e.g. "Encoder"
        val trailingNatural = 235

        val allocation = planTwoColumnAllocation(
            maxRowWidthPx = rowWidth,
            gapPx = gap,
            trailingNaturalWidthPx = trailingNatural
        )

        assertFalse(allocation.measureTrailingFirst)
        val measuredLeading = minOf(leadingNatural, allocation.firstMaxWidthPx)
        val trailingMax = rowWidth - gap - measuredLeading
        assertEquals(256, trailingMax)
        assertTrue(trailingMax >= trailingNatural)
    }

    @Test
    fun `both sides overflowing stay within row width with full gap`() {
        val rowWidth = 288
        val gap = 12
        val leadingNatural = 200
        val trailingNatural = 240

        val allocation = planTwoColumnAllocation(
            maxRowWidthPx = rowWidth,
            gapPx = gap,
            trailingNaturalWidthPx = trailingNatural
        )

        assertFalse(allocation.measureTrailingFirst)
        val measuredLeading = minOf(leadingNatural, allocation.firstMaxWidthPx)
        val trailingMax = rowWidth - gap - measuredLeading
        assertTrue(measuredLeading > 0)
        assertTrue(trailingMax > 0)
        assertEquals(rowWidth, measuredLeading + gap + trailingMax)
    }

    @Test
    fun `row narrower than gap clamps cleanly to zero without negative widths`() {
        val allocation = planTwoColumnAllocation(
            maxRowWidthPx = 8,
            gapPx = 12,
            trailingNaturalWidthPx = 100
        )

        assertFalse(allocation.measureTrailingFirst)
        assertEquals(0, allocation.firstMaxWidthPx)
    }
}
