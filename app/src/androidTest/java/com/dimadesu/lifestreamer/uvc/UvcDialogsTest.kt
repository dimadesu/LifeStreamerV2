package com.dimadesu.lifestreamer.uvc

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.dimadesu.lifestreamer.R
import com.dimadesu.lifestreamer.ui.theme.LifeStreamerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class UvcDialogsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun deviceListShowsEmptyMessageWhenNoDevices() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext

        composeTestRule.setContent {
            LifeStreamerTheme(darkTheme = false) {
                DeviceListDialogContent(
                    devices = emptyList(),
                    onDeviceClick = {}
                )
            }
        }

        composeTestRule
            .onNodeWithText(context.getString(R.string.fragment_device_list_text_01))
            .assertIsDisplayed()
    }

    @Test
    fun deviceListRendersSelectionAndHandlesClicks() {
        var clickedIndex = -1

        composeTestRule.setContent {
            LifeStreamerTheme(darkTheme = false) {
                DeviceListDialogContent(
                    devices = listOf(
                        DeviceListItem("Osmo Action 4", "/dev/bus/usb/001/002", isSelected = true),
                        DeviceListItem("Cam Link 4K", "/dev/bus/usb/001/003", isSelected = false)
                    ),
                    onDeviceClick = { clickedIndex = it }
                )
            }
        }

        composeTestRule.onNodeWithText("Osmo Action 4").assertIsSelected()
        composeTestRule.onNodeWithText("Cam Link 4K").assertIsNotSelected().performClick()
        assertEquals(1, clickedIndex)
    }

    @Test
    fun videoFormatCascadesSelectionWhenFormatChanges() {
        val formats = listOf(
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
        var latestSelection: VideoFormatSelection? = null

        composeTestRule.setContent {
            LifeStreamerTheme(darkTheme = false) {
                VideoFormatDialogContent(
                    formats = formats,
                    initialSelection = VideoFormatSelection(1, 1920, 1080, 60),
                    onSelectionChange = { latestSelection = it }
                )
            }
        }

        composeTestRule.onNodeWithText("MJPEG").performClick()
        composeTestRule.onNodeWithText("YUV").performClick()

        composeTestRule.onNodeWithText("640x480").assertIsDisplayed()
        composeTestRule.onNodeWithText("15").assertIsDisplayed()
        assertEquals(
            VideoFormatSelection(type = 2, width = 640, height = 480, fps = 15),
            latestSelection
        )
    }

    @Test
    fun videoFormatScrollsVerticallyInShortLandscapeContainer() {
        val formats = listOf(
            VideoFormatOption(
                type = 1,
                label = "MJPEG",
                resolutions = listOf(
                    VideoResolutionOption(1920, 1080, listOf(60, 30))
                )
            )
        )
        var latestSelection: VideoFormatSelection? = null

        composeTestRule.setContent {
            LifeStreamerTheme(darkTheme = false) {
                Box(modifier = Modifier.height(140.dp)) {
                    VideoFormatDialogContent(
                        formats = formats,
                        initialSelection = VideoFormatSelection(1, 1920, 1080, 60),
                        onSelectionChange = { latestSelection = it }
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("60").performScrollTo().assertIsDisplayed().performClick()
        composeTestRule.onNodeWithText("30").performClick()

        assertEquals(
            VideoFormatSelection(type = 1, width = 1920, height = 1080, fps = 30),
            latestSelection
        )
    }

    @Test
    fun deviceListScrollsVerticallyInShortLandscapeContainer() {
        var clickedIndex = -1
        val devices = (1..8).map { index ->
            DeviceListItem("USB Camera $index", "/dev/bus/usb/001/00$index", isSelected = index == 1)
        }

        composeTestRule.setContent {
            LifeStreamerTheme(darkTheme = false) {
                Box(modifier = Modifier.height(140.dp)) {
                    DeviceListDialogContent(
                        devices = devices,
                        onDeviceClick = { clickedIndex = it }
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("USB Camera 8").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(7, clickedIndex)
    }
}
