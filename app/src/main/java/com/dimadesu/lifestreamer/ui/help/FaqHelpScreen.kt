package com.dimadesu.lifestreamer.ui.help

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dimadesu.lifestreamer.R
import com.dimadesu.lifestreamer.ui.theme.LifeStreamerTheme

/**
 * Compose migration of `res/layout/activity_faq_help.xml`.
 *
 * Mapping notes:
 * - `ScrollView(fillViewport = true)` with `applySystemBarAndCutoutPadding()` ->
 *   `Column` with `fillMaxSize()`, `windowInsetsPadding(systemBars union displayCutout)`,
 *   and `verticalScroll(rememberScrollState())`.
 * - Inner `LinearLayout(padding = 16dp, paddingBottom = 48dp)` ->
 *   `padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 48.dp)`.
 * - Body `TextView` (`16sp`, `lineSpacingMultiplier = 1.2`) ->
 *   `fontSize = 16.sp`, `lineHeight = 22.5.sp` (1.2x Roboto's ~18.75sp line metrics),
 *   keeping `includeFontPadding = true` for parity with the original `TextView`.
 */
@Composable
fun FaqHelpScreen(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 48.dp)
    ) {
        Text(
            text = stringResource(R.string.activity_faq_help_text_01),
            color = MaterialTheme.colorScheme.onBackground,
            style = MaterialTheme.typography.headlineMedium.copy(
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 33.sp,
                platformStyle = PlatformTextStyle(includeFontPadding = true)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp)
        )

        FaqSectionHeading(text = stringResource(R.string.activity_faq_help_text_02))
        FaqSectionBody(text = stringResource(R.string.activity_faq_help_text_03))

        FaqSectionHeading(text = stringResource(R.string.activity_faq_help_text_04))
        FaqSectionBody(text = stringResource(R.string.activity_faq_help_text_05))
    }
}

@Composable
private fun FaqSectionHeading(text: String) {
    Text(
        text = text,
        color = MaterialTheme.colorScheme.onBackground,
        style = MaterialTheme.typography.titleLarge.copy(
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 24.sp,
            platformStyle = PlatformTextStyle(includeFontPadding = true)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 8.dp)
    )
}

@Composable
private fun FaqSectionBody(text: String) {
    Text(
        text = text,
        color = MaterialTheme.colorScheme.onBackground,
        style = MaterialTheme.typography.bodyLarge.copy(
            fontSize = 16.sp,
            lineHeight = 22.5.sp,
            platformStyle = PlatformTextStyle(includeFontPadding = true)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp)
    )
}

@Preview(showBackground = true, widthDp = 412, heightDp = 915)
@Composable
private fun FaqHelpScreenPreview() {
    LifeStreamerTheme {
        FaqHelpScreen()
    }
}
