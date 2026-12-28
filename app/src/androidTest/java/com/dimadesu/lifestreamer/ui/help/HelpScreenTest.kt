package com.dimadesu.lifestreamer.ui.help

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

class HelpScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun displaysTopBarTitleAndContentBlocks() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext

        composeTestRule.setContent {
            LifeStreamerTheme {
                HelpScreen(
                    topBarTitle = "FAQ",
                    pageTitleRes = R.string.activity_faq_help_text_01,
                    blocks = listOf(
                        HelpBlock.Heading(R.string.activity_faq_help_text_02),
                        HelpBlock.Body(R.string.activity_faq_help_text_03),
                        HelpBlock.Heading(R.string.activity_faq_help_text_04),
                        HelpBlock.Body(R.string.activity_faq_help_text_05)
                    ),
                    onBackClick = {}
                )
            }
        }

        composeTestRule.onNodeWithText("FAQ").assertIsDisplayed()

        listOf(
            R.string.activity_faq_help_text_01,
            R.string.activity_faq_help_text_02,
            R.string.activity_faq_help_text_03,
            R.string.activity_faq_help_text_04,
            R.string.activity_faq_help_text_05
        ).forEach { resId ->
            composeTestRule
                .onNodeWithText(context.getString(resId))
                .assertIsDisplayed()
        }
    }

    @Test
    fun backButtonInvokesCallback() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        var backClicked = false

        composeTestRule.setContent {
            LifeStreamerTheme {
                HelpScreen(
                    topBarTitle = "RTMP Source Help",
                    pageTitleRes = R.string.activity_rtmp_help_text_01,
                    blocks = listOf(
                        HelpBlock.Heading(R.string.activity_rtmp_help_text_02),
                        HelpBlock.Body(R.string.activity_rtmp_help_text_03)
                    ),
                    onBackClick = { backClicked = true }
                )
            }
        }

        composeTestRule
            .onNodeWithContentDescription(context.getString(R.string.action_back))
            .performClick()

        assertTrue(backClicked)
    }
}
