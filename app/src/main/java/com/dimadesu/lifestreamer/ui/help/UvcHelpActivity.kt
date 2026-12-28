package com.dimadesu.lifestreamer.ui.help

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.ui.unit.dp
import com.dimadesu.lifestreamer.R
import com.dimadesu.lifestreamer.ui.enableEdgeToEdgeForDarkBackground
import com.dimadesu.lifestreamer.ui.theme.LifeStreamerTheme

class UvcHelpActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdgeForDarkBackground()
        super.onCreate(savedInstanceState)
        setContent {
            LifeStreamerTheme {
                HelpScreen(
                    topBarTitle = "USB Source Help",
                    pageTitleRes = R.string.activity_uvc_help_text_01,
                    blocks = listOf(
                        HelpBlock.Heading(R.string.activity_uvc_help_text_02),
                        HelpBlock.Body(R.string.activity_uvc_help_text_03),
                        HelpBlock.Body(R.string.activity_uvc_help_text_04),
                        HelpBlock.Heading(R.string.activity_uvc_help_text_05),
                        HelpBlock.Body(R.string.activity_uvc_help_text_06),
                        HelpBlock.Body(R.string.activity_uvc_help_text_07),
                        HelpBlock.Body(R.string.activity_uvc_help_text_08),
                        HelpBlock.Heading(R.string.activity_uvc_help_text_09),
                        HelpBlock.Body(R.string.activity_uvc_help_text_10, bottomPadding = 24.dp),
                        HelpBlock.Body(R.string.activity_uvc_help_text_11, bottomPadding = 24.dp),
                        HelpBlock.Heading(R.string.activity_uvc_help_text_12),
                        HelpBlock.Body(R.string.activity_uvc_help_text_13, bottomPadding = 24.dp),
                        HelpBlock.Heading(R.string.activity_uvc_help_text_14),
                        HelpBlock.Body(R.string.activity_uvc_help_text_15, bottomPadding = 24.dp),
                        HelpBlock.Body(R.string.activity_uvc_help_text_16, bottomPadding = 24.dp),
                        HelpBlock.Heading(R.string.activity_uvc_help_text_17),
                        HelpBlock.Body(R.string.activity_uvc_help_text_18),
                        HelpBlock.Body(R.string.activity_uvc_help_text_19),
                        HelpBlock.Body(R.string.activity_uvc_help_text_20),
                        HelpBlock.Heading(R.string.activity_uvc_help_text_21),
                        HelpBlock.Body(R.string.activity_uvc_help_text_22),
                        HelpBlock.Heading(R.string.activity_uvc_help_text_23),
                        HelpBlock.Body(R.string.activity_uvc_help_text_24),
                        HelpBlock.Heading(R.string.activity_uvc_help_text_25),
                        HelpBlock.Body(R.string.activity_uvc_help_text_26),
                        HelpBlock.Body(R.string.activity_uvc_help_text_27),
                        HelpBlock.Body(R.string.activity_uvc_help_text_28)
                    ),
                    onBackClick = { onBackPressedDispatcher.onBackPressed() }
                )
            }
        }
    }
}
