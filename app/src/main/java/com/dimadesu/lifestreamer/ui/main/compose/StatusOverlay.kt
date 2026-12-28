package com.dimadesu.lifestreamer.ui.main.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Centered source status message and 1/4-height reconnection status message,
 * migrated from `rtmpStatusText` and `reconnectionStatusText` in `main_fragment.xml`.
 */
@Composable
fun StatusOverlay(
    sourceStatus: String?,
    reconnectionStatus: String?,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.fillMaxSize()) {
        if (sourceStatus != null) {
            StatusBadge(
                text = sourceStatus,
                modifier = Modifier.align(Alignment.Center)
            )
        }
        if (reconnectionStatus != null) {
            StatusBadge(
                text = reconnectionStatus,
                // Matches ConstraintLayout vertical_bias = 0.25 (0.25 * 2 - 1 = -0.5).
                modifier = Modifier.align(BiasAlignment(horizontalBias = 0f, verticalBias = -0.5f))
            )
        }
    }
}

@Composable
private fun StatusBadge(
    text: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = text,
        color = Color.White,
        fontSize = 20.sp,
        fontWeight = FontWeight.Bold,
        modifier = modifier
            .background(Color(0x80000000))
            .padding(16.dp)
    )
}

@Preview(showBackground = true, backgroundColor = 0xFF1E1E1E, widthDp = 412, heightDp = 915)
@Composable
private fun StatusOverlayPreview() {
    StatusOverlay(
        sourceStatus = "Connecting to RTMP source…",
        reconnectionStatus = "Reconnection failed. Retrying in 5 seconds"
    )
}
