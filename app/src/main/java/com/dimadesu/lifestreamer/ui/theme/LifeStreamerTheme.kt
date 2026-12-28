package com.dimadesu.lifestreamer.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import com.dimadesu.lifestreamer.R

/**
 * Window background and default text color inherited from the application theme
 * (`Theme.AppCompat.NoActionBar` in AndroidManifest.xml).
 *
 * `AppTheme` in `styles.xml` is currently only applied to dialogs via `DialogUtils`,
 * while activities inherit the dark AppCompat theme (`material_grey_850` background
 * and `secondary_text_default_material_dark` text at 70% white).
 */
private val AppCompatDarkBackground = Color(0xFF303030)
private val AppCompatDarkText = Color(0xB3FFFFFF)

/**
 * Minimal Compose theme matching the existing XML color resources and dark
 * AppCompat window appearance for incremental XML-to-Compose migration.
 */
@Composable
fun LifeStreamerTheme(
    content: @Composable () -> Unit
) {
    val colorScheme = darkColorScheme(
        primary = colorResource(R.color.colorPrimary),
        primaryContainer = colorResource(R.color.colorPrimaryDark),
        secondary = colorResource(R.color.colorAccent),
        background = AppCompatDarkBackground,
        onBackground = AppCompatDarkText,
        surface = AppCompatDarkBackground,
        onSurface = AppCompatDarkText
    )

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
