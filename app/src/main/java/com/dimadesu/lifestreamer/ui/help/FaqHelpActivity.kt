package com.dimadesu.lifestreamer.ui.help

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import com.dimadesu.lifestreamer.R
import com.dimadesu.lifestreamer.ui.enableEdgeToEdgeForDarkBackground
import com.dimadesu.lifestreamer.ui.theme.LifeStreamerTheme

class FaqHelpActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdgeForDarkBackground()
        super.onCreate(savedInstanceState)
        setContent {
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
                    onBackClick = { onBackPressedDispatcher.onBackPressed() }
                )
            }
        }
    }
}
