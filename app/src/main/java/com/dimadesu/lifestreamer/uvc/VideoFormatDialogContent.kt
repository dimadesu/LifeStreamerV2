package com.dimadesu.lifestreamer.uvc

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dimadesu.lifestreamer.R
import com.dimadesu.lifestreamer.ui.theme.LifeStreamerTheme
import com.serenegiant.usb.Format
import com.serenegiant.usb.Size
import com.serenegiant.usb.UVCCamera
import java.util.function.Consumer

data class VideoFormatSelection(
    val type: Int,
    val width: Int,
    val height: Int,
    val fps: Int
)

data class VideoResolutionOption(
    val width: Int,
    val height: Int,
    val frameRates: List<Int>
) {
    val label: String get() = "${width}x${height}"
}

data class VideoFormatOption(
    val type: Int,
    val label: String,
    val resolutions: List<VideoResolutionOption>
)

/**
 * Normalizes [selection] against [formats] so it always points to a supported
 * format/resolution/frame rate combination.
 */
fun normalizeVideoFormatSelection(
    formats: List<VideoFormatOption>,
    selection: VideoFormatSelection
): VideoFormatSelection? {
    if (formats.isEmpty()) return null
    val format = formats.firstOrNull { it.type == selection.type } ?: formats.first()
    val resolution = format.resolutions.firstOrNull {
        it.width == selection.width && it.height == selection.height
    } ?: format.resolutions.firstOrNull() ?: return null
    val fps = resolution.frameRates.firstOrNull { it == selection.fps }
        ?: resolution.frameRates.firstOrNull()
        ?: return null
    return VideoFormatSelection(
        type = format.type,
        width = resolution.width,
        height = resolution.height,
        fps = fps
    )
}

/**
 * Compose migration of `res/layout/fragment_video_format.xml`.
 */
@Composable
fun VideoFormatDialogContent(
    formats: List<VideoFormatOption>,
    initialSelection: VideoFormatSelection,
    onSelectionChange: (VideoFormatSelection) -> Unit,
    modifier: Modifier = Modifier
) {
    var selection by remember(formats, initialSelection) {
        val normalized = normalizeVideoFormatSelection(formats, initialSelection) ?: initialSelection
        mutableStateOf(normalized)
    }

    val selectedFormat = formats.firstOrNull { it.type == selection.type } ?: formats.firstOrNull()
    val resolutions = selectedFormat?.resolutions.orEmpty()
    val selectedResolution = resolutions.firstOrNull {
        it.width == selection.width && it.height == selection.height
    } ?: resolutions.firstOrNull()
    val frameRates = selectedResolution?.frameRates.orEmpty()

    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 0.dp)
    ) {
        FormatDropdownRow(
            label = stringResource(R.string.fragment_video_format_text_01),
            selectedLabel = selectedFormat?.label.orEmpty(),
            options = formats.map { it.label },
            onOptionSelected = { index ->
                val format = formats[index]
                if (format.type != selection.type) {
                    val updated = normalizeVideoFormatSelection(
                        formats,
                        selection.copy(type = format.type)
                    ) ?: return@FormatDropdownRow
                    selection = updated
                    onSelectionChange(updated)
                }
            }
        )

        FormatDropdownRow(
            label = stringResource(R.string.fragment_video_format_text_02),
            selectedLabel = selectedResolution?.label.orEmpty(),
            options = resolutions.map { it.label },
            onOptionSelected = { index ->
                val resolution = resolutions[index]
                if (resolution.width != selection.width || resolution.height != selection.height) {
                    val updated = normalizeVideoFormatSelection(
                        formats,
                        selection.copy(width = resolution.width, height = resolution.height)
                    ) ?: return@FormatDropdownRow
                    selection = updated
                    onSelectionChange(updated)
                }
            }
        )

        FormatDropdownRow(
            label = stringResource(R.string.fragment_video_format_text_03),
            selectedLabel = if (frameRates.contains(selection.fps)) selection.fps.toString() else "",
            options = frameRates.map { it.toString() },
            onOptionSelected = { index ->
                val fps = frameRates[index]
                if (fps != selection.fps) {
                    val updated = selection.copy(fps = fps)
                    selection = updated
                    onSelectionChange(updated)
                }
            }
        )
    }
}

/**
 * Full dialog (title, content, buttons) rendered in Compose so the real dialog and the
 * Android Studio preview are identical. The content scrolls only if it does not fit.
 */
@Composable
fun VideoFormatDialog(
    formats: List<VideoFormatOption>,
    initialSelection: VideoFormatSelection,
    onSelectionChange: (VideoFormatSelection) -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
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
            modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(top = 16.dp, bottom = 8.dp)) {
                Text(
                    text = "Video Format",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp)
                )
                VideoFormatDialogContent(
                    formats = formats,
                    initialSelection = initialSelection,
                    onSelectionChange = onSelectionChange,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 24.dp, end = 16.dp, top = 8.dp)
                ) {
                    TextButton(onClick = onCancel) { Text("Cancel") }
                    TextButton(onClick = onConfirm) { Text("OK") }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FormatDropdownRow(
    label: String,
    selectedLabel: String,
    options: List<String>,
    onOptionSelected: (Int) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = label,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.sp,
            modifier = Modifier.weight(0.4f)
        )
        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = { if (options.isNotEmpty()) expanded = it },
            modifier = Modifier.weight(0.6f)
        ) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (expanded) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outline
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 36.dp)
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.padding(start = 12.dp, end = 8.dp, top = 4.dp, bottom = 4.dp)
                ) {
                    Text(
                        text = selectedLabel,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded)
                }
            }
            ExposedDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false }
            ) {
                options.forEachIndexed { index, optionLabel ->
                    DropdownMenuItem(
                        text = { Text(text = optionLabel) },
                        onClick = {
                            expanded = false
                            onOptionSelected(index)
                        },
                        contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding
                    )
                }
            }
        }
    }
}

/**
 * Java interop helper used by [VideoFormatDialogFragment].
 */
object VideoFormatDialogViews {
    @JvmStatic
    fun create(
        context: Context,
        formats: List<Format>?,
        currentSize: Size,
        onSizeChange: Consumer<Size>
    ): ComposeView {
        val options = buildOptions(formats.orEmpty())
        val initial = VideoFormatSelection(
            type = currentSize.type,
            width = currentSize.width,
            height = currentSize.height,
            fps = currentSize.fps
        )
        normalizeVideoFormatSelection(options, initial)?.let { normalized ->
            currentSize.type = normalized.type
            currentSize.width = normalized.width
            currentSize.height = normalized.height
            currentSize.fps = normalized.fps
            onSizeChange.accept(currentSize)
        }
        return ComposeView(context).apply {
            setContent {
                LifeStreamerTheme(darkTheme = isSystemInDarkTheme()) {
                    VideoFormatDialogContent(
                        formats = options,
                        initialSelection = initial,
                        onSelectionChange = { updated ->
                            currentSize.type = updated.type
                            currentSize.width = updated.width
                            currentSize.height = updated.height
                            currentSize.fps = updated.fps
                            onSizeChange.accept(currentSize)
                        }
                    )
                }
            }
        }
    }

    @JvmStatic
    fun createDialogView(
        context: Context,
        formats: List<Format>?,
        currentSize: Size,
        onSizeChange: Consumer<Size>,
        onConfirm: Runnable,
        onCancel: Runnable
    ): ComposeView {
        val options = buildOptions(formats.orEmpty())
        val initial = VideoFormatSelection(
            type = currentSize.type,
            width = currentSize.width,
            height = currentSize.height,
            fps = currentSize.fps
        )
        fun apply(selection: VideoFormatSelection) {
            currentSize.type = selection.type
            currentSize.width = selection.width
            currentSize.height = selection.height
            currentSize.fps = selection.fps
            onSizeChange.accept(currentSize)
        }
        normalizeVideoFormatSelection(options, initial)?.let { apply(it) }
        return ComposeView(context).apply {
            setContent {
                LifeStreamerTheme(darkTheme = isSystemInDarkTheme()) {
                    VideoFormatDialog(
                        formats = options,
                        initialSelection = initial,
                        onSelectionChange = { apply(it) },
                        onConfirm = { onConfirm.run() },
                        onCancel = { onCancel.run() }
                    )
                }
            }
        }
    }

    private fun buildOptions(formats: List<Format>): List<VideoFormatOption> {
        val result = LinkedHashMap<Int, Pair<String, LinkedHashMap<String, VideoResolutionOption>>>()
        for (format in formats) {
            val (frameType, label) = when (format.type) {
                UVCCamera.UVC_VS_FORMAT_UNCOMPRESSED -> UVCCamera.UVC_VS_FRAME_UNCOMPRESSED to "YUV"
                UVCCamera.UVC_VS_FORMAT_MJPEG -> UVCCamera.UVC_VS_FRAME_MJPEG to "MJPEG"
                else -> continue
            }
            val resMap = result.getOrPut(frameType) { label to LinkedHashMap() }.second
            for (descriptor in format.frameDescriptors) {
                val fpsList = descriptor.intervals.map { it.fps }
                val res = VideoResolutionOption(descriptor.width, descriptor.height, fpsList)
                resMap[res.label] = res
            }
        }
        return result.map { (type, entry) ->
            VideoFormatOption(
                type = type,
                label = entry.first,
                resolutions = entry.second.values.toList()
            )
        }
    }
}

@Preview(showBackground = true, widthDp = 400)
@Composable
private fun VideoFormatDialogPreview() {
    LifeStreamerTheme(darkTheme = false) {
        VideoFormatDialog(
            formats = previewFormats,
            initialSelection = VideoFormatSelection(type = 1, width = 1920, height = 1080, fps = 30),
            onSelectionChange = {},
            onConfirm = {},
            onCancel = {}
        )
    }
}

@Preview(showBackground = true, widthDp = 640, heightDp = 300)
@Composable
private fun VideoFormatDialogLandscapePreview() {
    LifeStreamerTheme(darkTheme = true) {
        VideoFormatDialog(
            formats = previewFormats,
            initialSelection = VideoFormatSelection(type = 1, width = 1920, height = 1080, fps = 30),
            onSelectionChange = {},
            onConfirm = {},
            onCancel = {}
        )
    }
}

private val previewFormats = listOf(
    VideoFormatOption(
        type = 1,
        label = "MJPEG",
        resolutions = listOf(
            VideoResolutionOption(1920, 1080, listOf(60, 30)),
            VideoResolutionOption(1280, 720, listOf(60, 30))
        )
    ),
    VideoFormatOption(
        type = 2,
        label = "YUV",
        resolutions = listOf(VideoResolutionOption(640, 480, listOf(30)))
    )
)

@Preview(showBackground = true)
@Composable
private fun VideoFormatDialogContentPreview() {
    LifeStreamerTheme(darkTheme = false) {
        VideoFormatDialogContent(
            formats = listOf(
                VideoFormatOption(
                    type = 1,
                    label = "MJPEG",
                    resolutions = listOf(
                        VideoResolutionOption(1920, 1080, listOf(60, 30)),
                        VideoResolutionOption(1280, 720, listOf(60, 30))
                    )
                ),
                VideoFormatOption(
                    type = 2,
                    label = "YUV",
                    resolutions = listOf(
                        VideoResolutionOption(640, 480, listOf(30))
                    )
                )
            ),
            initialSelection = VideoFormatSelection(type = 1, width = 1920, height = 1080, fps = 30),
            onSelectionChange = {}
        )
    }
}
