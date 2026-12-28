package com.dimadesu.lifestreamer.ui.help

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dimadesu.lifestreamer.R
import com.dimadesu.lifestreamer.ui.theme.LifeStreamerTheme

/**
 * Content block rendered inside [HelpScreen].
 */
sealed interface HelpBlock {
    data class Heading(@param:StringRes val textRes: Int) : HelpBlock
    data class Body(
        @param:StringRes val textRes: Int,
        val bottomPadding: Dp = 16.dp
    ) : HelpBlock
}

/**
 * Shared Compose screen for the app's static help pages, migrated from
 * `res/layout/activity_*_help.xml` and `res/layout/activity_known_issues.xml`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HelpScreen(
    topBarTitle: String,
    @StringRes pageTitleRes: Int,
    blocks: List<HelpBlock>,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val safeInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = safeInsets,
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Text(
                            text = topBarTitle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBackClick) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.action_back)
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface,
                        navigationIconContentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    windowInsets = safeInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                )
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.12f)
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 48.dp)
        ) {
            Text(
                text = stringResource(pageTitleRes),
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

            blocks.forEach { block ->
                when (block) {
                    is HelpBlock.Heading -> HelpSectionHeading(text = stringResource(block.textRes))
                    is HelpBlock.Body -> HelpSectionBody(
                        text = stringResource(block.textRes),
                        bottomPadding = block.bottomPadding
                    )
                }
            }
        }
    }
}

@Composable
private fun HelpSectionHeading(text: String) {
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
private fun HelpSectionBody(
    text: String,
    bottomPadding: Dp
) {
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
            .padding(bottom = bottomPadding)
    )
}

@Preview(showBackground = true, widthDp = 412, heightDp = 915)
@Composable
private fun HelpScreenPreview() {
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
            onBackClick = {}
        )
    }
}
