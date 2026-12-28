package com.dimadesu.lifestreamer.ui.help

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import com.dimadesu.lifestreamer.R
import com.dimadesu.lifestreamer.ui.enableEdgeToEdgeForDarkBackground
import com.dimadesu.lifestreamer.ui.theme.LifeStreamerTheme

class KnownIssuesActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdgeForDarkBackground()
        super.onCreate(savedInstanceState)
        setContent {
            LifeStreamerTheme {
                HelpScreen(
                    topBarTitle = "Known issues and workarounds",
                    pageTitleRes = R.string.activity_known_issues_text_01,
                    blocks = listOf(
                        HelpBlock.Heading(R.string.activity_known_issues_text_02),
                        HelpBlock.Body(R.string.activity_known_issues_text_03),
                        HelpBlock.Body(R.string.activity_known_issues_text_04),
                        HelpBlock.Heading(R.string.activity_known_issues_text_05),
                        HelpBlock.Body(R.string.activity_known_issues_text_06),
                        HelpBlock.Body(R.string.activity_known_issues_text_07),
                        HelpBlock.Body(R.string.activity_known_issues_text_08),
                        HelpBlock.Body(R.string.activity_known_issues_text_09),
                        HelpBlock.Body(R.string.activity_known_issues_text_10),
                        HelpBlock.Heading(R.string.activity_known_issues_text_11),
                        HelpBlock.Body(R.string.activity_known_issues_text_12),
                        HelpBlock.Body(R.string.activity_known_issues_text_13),
                        HelpBlock.Body(R.string.activity_known_issues_text_14)
                    ),
                    onBackClick = { onBackPressedDispatcher.onBackPressed() }
                )
            }
        }
    }
}
