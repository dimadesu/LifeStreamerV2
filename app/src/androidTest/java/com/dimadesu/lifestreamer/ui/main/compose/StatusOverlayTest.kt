package com.dimadesu.lifestreamer.ui.main.compose

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.Test

class StatusOverlayTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun hidesBadgesWhenStatusesAreNull() {
        composeTestRule.setContent {
            StatusOverlay(
                sourceStatus = null,
                reconnectionStatus = null
            )
        }

        composeTestRule.onNodeWithText("Connecting…").assertDoesNotExist()
        composeTestRule.onNodeWithText("Reconnecting…").assertDoesNotExist()
    }

    @Test
    fun displaysBothStatusMessagesWhenProvided() {
        composeTestRule.setContent {
            StatusOverlay(
                sourceStatus = "Connecting to RTMP source…",
                reconnectionStatus = "Reconnection failed. Retrying in 5 seconds"
            )
        }

        composeTestRule.onNodeWithText("Connecting to RTMP source…").assertIsDisplayed()
        composeTestRule.onNodeWithText("Reconnection failed. Retrying in 5 seconds").assertIsDisplayed()
    }
}
