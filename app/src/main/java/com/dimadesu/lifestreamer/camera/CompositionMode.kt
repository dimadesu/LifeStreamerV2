package com.dimadesu.lifestreamer.camera

import android.graphics.RectF

/**
 * Defines the layout configuration for compositing multiple video input streams into a single frame.
 */
enum class CompositionMode(val displayName: String) {
    /**
     * Single input source (full screen).
     */
    SINGLE("Single Camera"),

    /**
     * Picture-in-Picture: Primary camera full screen, secondary camera in top-right overlay.
     */
    PIP_TOP_RIGHT("PiP (Top Right)"),

    /**
     * Picture-in-Picture: Primary camera full screen, secondary camera in top-left overlay.
     */
    PIP_TOP_LEFT("PiP (Top Left)"),

    /**
     * Picture-in-Picture: Primary camera full screen, secondary camera in bottom-right overlay.
     */
    PIP_BOTTOM_RIGHT("PiP (Bottom Right)"),

    /**
     * Picture-in-Picture: Primary camera full screen, secondary camera in bottom-left overlay.
     */
    PIP_BOTTOM_LEFT("PiP (Bottom Left)"),

    /**
     * Split screen: Primary camera on left 50%, secondary camera on right 50%.
     */
    SIDE_BY_SIDE("Split (Side-by-Side)"),

    /**
     * Split screen: Primary camera on top 50%, secondary camera on bottom 50%.
     */
    TOP_BOTTOM("Split (Top-Bottom)");

    /**
     * Returns normalized target rectangles [left, top, right, bottom] in range [0..1]
     * for each input given the total count of inputs and output viewport dimensions.
     *
     * For PiP modes, edge margins are anchored to `min(viewportWidth, viewportHeight)` so
     * horizontal and vertical pixel spacing from the frame edges are equal across aspect ratios
     * and scale proportionally across output resolutions.
     */
    fun getNormalizedRects(
        inputCount: Int,
        viewportWidth: Int = 0,
        viewportHeight: Int = 0
    ): List<RectF> {
        if (inputCount <= 1 || this == SINGLE) {
            return List(inputCount) { rectOf(0f, 0f, 1f, 1f) }
        }

        val (marginX, marginY) = computeNormalizedPipMargins(viewportWidth, viewportHeight)

        return when (this) {
            PIP_TOP_RIGHT -> listOf(
                rectOf(0f, 0f, 1f, 1f),
                rectOf(
                    1f - marginX - PIP_SIZE_FRACTION,
                    marginY,
                    1f - marginX,
                    marginY + PIP_SIZE_FRACTION
                )
            )
            PIP_TOP_LEFT -> listOf(
                rectOf(0f, 0f, 1f, 1f),
                rectOf(
                    marginX,
                    marginY,
                    marginX + PIP_SIZE_FRACTION,
                    marginY + PIP_SIZE_FRACTION
                )
            )
            PIP_BOTTOM_RIGHT -> listOf(
                rectOf(0f, 0f, 1f, 1f),
                rectOf(
                    1f - marginX - PIP_SIZE_FRACTION,
                    1f - marginY - PIP_SIZE_FRACTION,
                    1f - marginX,
                    1f - marginY
                )
            )
            PIP_BOTTOM_LEFT -> listOf(
                rectOf(0f, 0f, 1f, 1f),
                rectOf(
                    marginX,
                    1f - marginY - PIP_SIZE_FRACTION,
                    marginX + PIP_SIZE_FRACTION,
                    1f - marginY
                )
            )
            SIDE_BY_SIDE -> listOf(
                rectOf(0f, 0f, 0.5f, 1f),
                rectOf(0.5f, 0f, 1f, 1f)
            )
            TOP_BOTTOM -> listOf(
                rectOf(0f, 0f, 1f, 0.5f),
                rectOf(0f, 0.5f, 1f, 1f)
            )
        }
    }

    companion object {
        const val PIP_SIZE_FRACTION = 0.30f
        const val PIP_MARGIN_SHORT_SIDE_FRACTION = 0.05f

        private fun computeNormalizedPipMargins(
            viewportWidth: Int,
            viewportHeight: Int
        ): Pair<Float, Float> {
            if (viewportWidth <= 0 || viewportHeight <= 0) {
                return PIP_MARGIN_SHORT_SIDE_FRACTION to PIP_MARGIN_SHORT_SIDE_FRACTION
            }
            return if (viewportWidth <= viewportHeight) {
                val marginX = PIP_MARGIN_SHORT_SIDE_FRACTION
                val marginY = PIP_MARGIN_SHORT_SIDE_FRACTION * viewportWidth / viewportHeight
                marginX to marginY
            } else {
                val marginX = PIP_MARGIN_SHORT_SIDE_FRACTION * viewportHeight / viewportWidth
                val marginY = PIP_MARGIN_SHORT_SIDE_FRACTION
                marginX to marginY
            }
        }

        private fun rectOf(left: Float, top: Float, right: Float, bottom: Float): RectF =
            RectF(left, top, right, bottom).apply {
                this.left = left
                this.top = top
                this.right = right
                this.bottom = bottom
            }
    }
}

