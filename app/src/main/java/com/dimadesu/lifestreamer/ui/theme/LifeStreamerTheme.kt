package com.dimadesu.lifestreamer.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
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
 * Minimal Compose theme matching the existing XML color resources.
 *
 * Defaults to [darkTheme] = `true` to match activities inheriting
 * `Theme.AppCompat.NoActionBar`. Dialogs built via `DialogUtils` use
 * `R.style.AppTheme` (`Theme.Material3.DayNight.NoActionBar`), so they pass
 * `isSystemInDarkTheme()`.
 */
@Composable
fun LifeStreamerTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val primary = colorResource(R.color.colorPrimary)
    val primaryContainer = colorResource(R.color.colorPrimaryDark)
    val secondary = colorResource(R.color.colorAccent)

    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = primary,
            primaryContainer = primaryContainer,
            secondary = secondary,
            background = AppCompatDarkBackground,
            onBackground = AppCompatDarkText,
            surface = AppCompatDarkBackground,
            onSurface = AppCompatDarkText
        )
    } else {
        lightColorScheme(
            primary = primary,
            primaryContainer = primaryContainer,
            secondary = secondary
        )
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
