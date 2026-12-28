package com.dimadesu.lifestreamer.ui.help

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import com.dimadesu.lifestreamer.R
import com.dimadesu.lifestreamer.ui.enableEdgeToEdgeForDarkBackground
import com.dimadesu.lifestreamer.ui.theme.LifeStreamerTheme

class RtmpHelpActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdgeForDarkBackground()
        super.onCreate(savedInstanceState)
        setContent {
            LifeStreamerTheme {
                HelpScreen(
                    topBarTitle = "RTMP Source Help",
                    pageTitleRes = R.string.activity_rtmp_help_text_01,
                    blocks = listOf(
                        HelpBlock.Heading(R.string.activity_rtmp_help_text_02),
                        HelpBlock.Body(R.string.activity_rtmp_help_text_03),
                        HelpBlock.Heading(R.string.activity_rtmp_help_text_04),
                        HelpBlock.Body(R.string.activity_rtmp_help_text_05),
                        HelpBlock.Heading(R.string.activity_rtmp_help_text_06),
                        HelpBlock.Body(R.string.activity_rtmp_help_text_07),
                        HelpBlock.Heading(R.string.activity_rtmp_help_text_08),
                        HelpBlock.Body(R.string.activity_rtmp_help_text_09)
                    ),
                    onBackClick = { onBackPressedDispatcher.onBackPressed() }
                )
            }
        }
    }
}
