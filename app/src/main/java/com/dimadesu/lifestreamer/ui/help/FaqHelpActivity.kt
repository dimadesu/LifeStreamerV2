package com.dimadesu.lifestreamer.ui.help

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import com.dimadesu.lifestreamer.ui.enableEdgeToEdgeForDarkBackground
import com.dimadesu.lifestreamer.ui.theme.LifeStreamerTheme

class FaqHelpActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdgeForDarkBackground()
        super.onCreate(savedInstanceState)
        setContent {
            LifeStreamerTheme {
                FaqHelpScreen()
            }
        }

        // Enable back button in action bar
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = "FAQ"
    }

    override fun onSupportNavigateUp(): Boolean {
        onBackPressedDispatcher.onBackPressed()
        return true
    }
}
