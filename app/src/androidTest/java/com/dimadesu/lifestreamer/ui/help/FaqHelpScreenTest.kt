package com.dimadesu.lifestreamer.ui.help

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import com.dimadesu.lifestreamer.R
import com.dimadesu.lifestreamer.ui.theme.LifeStreamerTheme
import org.junit.Rule
import org.junit.Test

class FaqHelpScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun displaysAllFaqSections() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext

        composeTestRule.setContent {
            LifeStreamerTheme {
                FaqHelpScreen()
            }
        }

        val expectedStringIds = listOf(
            R.string.activity_faq_help_text_01,
            R.string.activity_faq_help_text_02,
            R.string.activity_faq_help_text_03,
            R.string.activity_faq_help_text_04,
            R.string.activity_faq_help_text_05
        )

        expectedStringIds.forEach { resId ->
            composeTestRule
                .onNodeWithText(context.getString(resId))
                .assertIsDisplayed()
        }
    }
}
