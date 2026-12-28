package com.dimadesu.lifestreamer.uvc

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.dimadesu.lifestreamer.R
import com.dimadesu.lifestreamer.ui.theme.LifeStreamerTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class UvcTestScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun disconnectedShowsTipAndOnlySelectDeviceInMenu() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        var selectDeviceClicked = false

        composeTestRule.setContent {
            LifeStreamerTheme {
                UvcTestScreen(
                    isCameraConnected = false,
                    onBackClick = {},
                    onSelectDevice = { selectDeviceClicked = true },
                    onVideoFormat = {},
                    onSafelyEject = {}
                )
            }
        }

        composeTestRule.onNodeWithText("Configure USB Source").assertIsDisplayed()
        composeTestRule
            .onNodeWithText(context.getString(R.string.activity_uvc_test_text_01))
            .assertIsDisplayed()

        composeTestRule
            .onNodeWithContentDescription(context.getString(R.string.menu_uvc_test_overflow))
            .performClick()

        composeTestRule
            .onNodeWithText(context.getString(R.string.menu_uvc_test_text_01))
            .assertIsDisplayed()
        composeTestRule
            .onNodeWithText(context.getString(R.string.menu_uvc_test_text_02))
            .assertDoesNotExist()
        composeTestRule
            .onNodeWithText(context.getString(R.string.menu_uvc_test_text_03))
            .assertDoesNotExist()

        composeTestRule
            .onNodeWithText(context.getString(R.string.menu_uvc_test_text_01))
            .performClick()
        assertTrue(selectDeviceClicked)
    }

    @Test
    fun connectedHidesTipAndShowsAllMenuActions() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        var ejectClicked = false

        composeTestRule.setContent {
            LifeStreamerTheme {
                UvcTestScreen(
                    isCameraConnected = true,
                    onBackClick = {},
                    onSelectDevice = {},
                    onVideoFormat = {},
                    onSafelyEject = { ejectClicked = true }
                )
            }
        }

        composeTestRule
            .onNodeWithText(context.getString(R.string.activity_uvc_test_text_01))
            .assertDoesNotExist()

        composeTestRule
            .onNodeWithContentDescription(context.getString(R.string.menu_uvc_test_overflow))
            .performClick()

        composeTestRule
            .onNodeWithText(context.getString(R.string.menu_uvc_test_text_01))
            .assertIsDisplayed()
        composeTestRule
            .onNodeWithText(context.getString(R.string.menu_uvc_test_text_02))
            .assertIsDisplayed()
        composeTestRule
            .onNodeWithText(context.getString(R.string.menu_uvc_test_text_03))
            .assertIsDisplayed()
            .performClick()

        assertTrue(ejectClicked)
    }
}
