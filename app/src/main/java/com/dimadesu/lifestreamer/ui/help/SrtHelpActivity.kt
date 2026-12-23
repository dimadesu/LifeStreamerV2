package com.dimadesu.lifestreamer.ui.help

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.dimadesu.lifestreamer.databinding.ActivitySrtHelpBinding
import com.dimadesu.lifestreamer.ui.applySystemBarAndCutoutPadding
import com.dimadesu.lifestreamer.ui.enableEdgeToEdgeWithoutDeprecatedWindowApis

class SrtHelpActivity : AppCompatActivity() {
    private lateinit var binding: ActivitySrtHelpBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdgeWithoutDeprecatedWindowApis()
        super.onCreate(savedInstanceState)
        binding = ActivitySrtHelpBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.applySystemBarAndCutoutPadding()

        // Enable back button in action bar
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = "SRT Source Help"
    }

    override fun onSupportNavigateUp(): Boolean {
        onBackPressedDispatcher.onBackPressed()
        return true
    }
}
