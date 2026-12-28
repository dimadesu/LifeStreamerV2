package com.dimadesu.lifestreamer.uvc

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dimadesu.lifestreamer.R
import com.dimadesu.lifestreamer.ui.theme.LifeStreamerTheme

/** Horizontal padding shared by the title, content and button row of UVC dialogs. */
internal val UvcDialogHorizontalPadding = 24.dp

/** Maximum dialog width. Keeps dialogs from stretching across wide/landscape screens. */
internal val UvcDialogMaxWidth = 360.dp

/**
 * Shared look for the UVC dialogs (device list, video format): rounded surface, compact
 * title, content that scrolls/shrinks only when it does not fit, and a button row.
 *
 * Only draws the dialog; the host provides the window. [content] gets a
 * `weight(1f, fill = false)` slot so it can use all remaining height.
 *
 * @param confirmText when null, only the dismiss button is shown.
 */
@Composable
fun UvcDialogSurface(
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    dismissText: String = stringResource(R.string.action_cancel),
    confirmText: String? = null,
    onConfirm: () -> Unit = {},
    content: @Composable (Modifier) -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
            modifier = Modifier.widthIn(max = UvcDialogMaxWidth).fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(top = 16.dp, bottom = 8.dp)) {
                Text(
                    text = title,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(
                        start = UvcDialogHorizontalPadding,
                        end = UvcDialogHorizontalPadding,
                        bottom = 8.dp
                    )
                )
                content(Modifier.weight(1f, fill = false))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = UvcDialogHorizontalPadding, end = 16.dp, top = 8.dp)
                ) {
                    TextButton(onClick = onDismiss) { Text(dismissText) }
                    if (confirmText != null) {
                        TextButton(onClick = onConfirm) { Text(confirmText) }
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 400)
@Composable
private fun UvcDialogSurfacePreview() {
    LifeStreamerTheme(darkTheme = false) {
        UvcDialogSurface(
            title = "Dialog title",
            onDismiss = {},
            confirmText = "OK"
        ) { modifier ->
            Text("Content", modifier = modifier.padding(horizontal = UvcDialogHorizontalPadding))
        }
    }
}
