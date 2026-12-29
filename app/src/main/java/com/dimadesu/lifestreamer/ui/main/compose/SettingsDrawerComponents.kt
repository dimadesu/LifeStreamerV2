package com.dimadesu.lifestreamer.ui.main.compose

import android.content.res.Configuration
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dimadesu.lifestreamer.R

/**
 * Renders a vertical scrollbar on the edge of the container when content overflows.
 */
fun Modifier.verticalScrollbar(
    scrollState: ScrollState,
    color: Color = Color(0x66FFFFFF),
    width: Dp = 3.dp
): Modifier = this.then(
    Modifier.drawWithContent {
        drawContent()
        val maxVal = scrollState.maxValue
        if (maxVal > 0) {
            val totalHeight = size.height
            val visibleRatio = (totalHeight / (totalHeight + maxVal)).coerceIn(0.15f, 1f)
            val thumbHeight = totalHeight * visibleRatio
            val scrollRatio = scrollState.value.toFloat() / maxVal.toFloat()
            val thumbOffset = (totalHeight - thumbHeight) * scrollRatio
            drawRoundRect(
                color = color,
                topLeft = Offset(size.width - width.toPx(), thumbOffset),
                size = Size(width.toPx(), thumbHeight),
                cornerRadius = CornerRadius(width.toPx() / 2, width.toPx() / 2)
            )
        }
    }
)

/**
 * Shared typography scale for settings drawers. Sizes are expressed directly in sp
 * so drawers respect the user's system font scaling (including Android 14+ non-linear
 * scaling) without overriding `LocalDensity`.
 */
object DrawerTextStyles {
    val panelTitle = TextStyle(
        fontSize = 14.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.sp
    )
    val sectionTitle = TextStyle(
        fontSize = 14.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.sp
    )
    val subsectionTitle = TextStyle(
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.6.sp
    )
    val rowTitle = TextStyle(
        fontSize = 16.sp,
        fontWeight = FontWeight.Medium
    )
    val dropdownItem = TextStyle(
        fontSize = 16.sp
    )
    val label = TextStyle(
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium
    )
    val valueBadge = TextStyle(
        fontSize = 14.sp,
        fontWeight = FontWeight.Bold
    )
    val monoInput = TextStyle(
        fontSize = 14.sp,
        fontFamily = FontFamily.Monospace
    )
    val note = TextStyle(
        fontSize = 14.sp,
        lineHeight = 18.sp
    )
    val warning = TextStyle(
        fontSize = 16.sp,
        lineHeight = 19.sp
    )
    val subtitle = TextStyle(
        fontSize = 13.sp
    )
    val compactNote = TextStyle(
        fontSize = 13.sp,
        lineHeight = 17.sp
    )
    val caption = TextStyle(
        fontSize = 12.sp
    )
    val protocolBadge = TextStyle(
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.7.sp
    )
}

private fun Modifier.settingsDrawerInsets(): Modifier =
    safeDrawingPadding().imePadding()

/**
 * Shared chrome of the settings drawers:
 * - Slides in as a side inspector from the right edge in landscape.
 * - Slides in as a bottom drawer in portrait.
 * - Wraps content height up to the full available safe-drawing + IME viewport,
 *   scrolling when content overflows.
 */
@Composable
fun SettingsDrawerPanel(
    isOpen: Boolean,
    title: String,
    closeContentDescription: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val compactTextStyle = LocalTextStyle.current.copy(
        lineHeight = TextUnit.Unspecified,
        letterSpacing = TextUnit.Unspecified
    )

    CompositionLocalProvider(LocalTextStyle provides compactTextStyle) {
    Box(modifier = modifier.fillMaxSize().settingsDrawerInsets()) {
        AnimatedVisibility(
            visible = isOpen,
            enter = if (isLandscape) {
                slideInHorizontally(initialOffsetX = { it }) + fadeIn()
            } else {
                slideInVertically(initialOffsetY = { it }) + fadeIn()
            },
            exit = if (isLandscape) {
                slideOutHorizontally(targetOffsetX = { it }) + fadeOut()
            } else {
                slideOutVertically(targetOffsetY = { it }) + fadeOut()
            },
            modifier = Modifier.align(
                if (isLandscape) Alignment.CenterEnd else Alignment.BottomCenter
            )
        ) {
            val scrollState = rememberScrollState()

            Surface(
                shape = RoundedCornerShape(20.dp),
                color = Color(0xF21C1C1E),
                tonalElevation = 10.dp,
                shadowElevation = 12.dp,
                border = BorderStroke(1.dp, Color(0x33FFFFFF)),
                modifier = Modifier
                    .then(
                        if (isLandscape) {
                            Modifier
                                .padding(end = 12.dp, top = 8.dp, bottom = 8.dp)
                                .widthIn(min = 320.dp, max = 360.dp)
                        } else {
                            Modifier
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                                .widthIn(min = 320.dp, max = 400.dp)
                        }
                    )
                    .wrapContentHeight()
            ) {
                Column(
                    modifier = Modifier
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .verticalScroll(scrollState)
                        .verticalScrollbar(scrollState),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_baseline_settings_24),
                                contentDescription = null,
                                tint = Color(0xFF4CAF50),
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = title,
                                modifier = Modifier.weight(1f, fill = false),
                                color = Color.White,
                                style = DrawerTextStyles.panelTitle
                            )
                        }

                        IconButton(
                            onClick = onClose,
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_baseline_close_24),
                                contentDescription = closeContentDescription,
                                tint = Color(0xB3FFFFFF),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    SettingsDrawerDivider()

                    content()
                }
            }
        }
    }
    }
}

/**
 * Subtle divider separating sections inside settings drawers.
 */
@Composable
fun SettingsDrawerDivider(
    modifier: Modifier = Modifier,
    color: Color = Color(0x22FFFFFF)
) {
    HorizontalDivider(
        color = color,
        thickness = 0.5.dp,
        modifier = modifier
    )
}

/**
 * Muted explanatory note shown below a setting control.
 */
@Composable
fun SettingsNoteText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color(0x99FFFFFF)
) {
    Text(
        text = text,
        color = color,
        style = DrawerTextStyles.note,
        modifier = modifier
    )
}

/**
 * Orange note about a limitation of the settings above it.
 */
@Composable
fun SettingsWarningText(text: String) {
    Text(
        text = text,
        color = Color(0xFFFFB74D),
        style = DrawerTextStyles.warning
    )
}

/**
 * Title with an on/off switch, optional leading icon, optional compact subtitle next to
 * the switch, and optional full-width explanation underneath.
 */
@Composable
fun SettingsSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    summaryColor: Color = Color(0x99FFFFFF),
    @DrawableRes iconRes: Int? = null,
    iconTint: Color = Color(0xB3FFFFFF),
    subtitle: String? = null,
    subtitleColor: Color = Color(0x80FFFFFF)
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                if (iconRes != null) {
                    Icon(
                        painter = painterResource(id = iconRes),
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column {
                    Text(
                        text = title,
                        color = Color.White,
                        style = DrawerTextStyles.rowTitle
                    )
                    if (subtitle != null) {
                        Text(
                            text = subtitle,
                            color = subtitleColor,
                            style = DrawerTextStyles.subtitle
                        )
                    }
                }
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = Color(0xFF4CAF50),
                    uncheckedThumbColor = Color(0xFFAAAAAA),
                    uncheckedTrackColor = Color(0x33FFFFFF),
                    uncheckedBorderColor = Color(0x44FFFFFF)
                )
            )
        }
        if (summary != null) {
            SettingsNoteText(
                text = summary,
                color = summaryColor,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

/**
 * Small bold heading that groups the settings below it.
 */
@Composable
fun SettingsSectionTitle(text: String) {
    Text(
        text = text,
        color = Color(0xFF4CAF50),
        style = DrawerTextStyles.sectionTitle
    )
}

/**
 * Shared styled monospace outlined text field for settings drawers.
 */
@Composable
internal fun SettingsDrawerTextField(
    value: String,
    onValueChange: (String) -> Unit,
    onDoneOrBlur: () -> Unit,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text
) {
    val focusManager = LocalFocusManager.current
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = false,
        maxLines = 4,
        textStyle = DrawerTextStyles.monoInput.copy(color = Color.White),
        keyboardOptions = KeyboardOptions(
            keyboardType = keyboardType,
            imeAction = ImeAction.Done
        ),
        keyboardActions = KeyboardActions(
            onDone = {
                focusManager.clearFocus()
                onDoneOrBlur()
            }
        ),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Color(0xFF4CAF50),
            unfocusedBorderColor = Color(0x44FFFFFF),
            cursorColor = Color(0xFF4CAF50),
            focusedContainerColor = Color(0x22000000),
            unfocusedContainerColor = Color(0x22000000)
        ),
        shape = RoundedCornerShape(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { focusState ->
                if (!focusState.isFocused) {
                    onDoneOrBlur()
                }
            }
    )
}

/**
 * Title with a single-line text field underneath.
 *
 * Typing does not save anything. The text is passed to [onCommit] when the user taps Done, leaves the
 * field or closes the drawer. Text that fails [isValid] is dropped and the field shows [value] again.
 * When [sanitize] is provided, committed text is normalized and reflected back in the field even if
 * the normalized value matches [value].
 */
@Composable
fun SettingsTextFieldRow(
    title: String,
    value: String,
    onCommit: (String) -> Unit,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    maxLength: Int? = null,
    isValid: (String) -> Boolean = { true },
    sanitize: (String) -> String = { it },
    summaryProvider: ((String) -> String)? = null
) {
    var text by remember(value) { mutableStateOf(value) }

    val commit = rememberUpdatedState {
        if (text != value) {
            if (isValid(text)) {
                val normalized = sanitize(text)
                text = normalized
                if (normalized != value) {
                    onCommit(normalized)
                }
            } else {
                text = value
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose { commit.value() }
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Text(
            text = title,
            color = Color.White,
            style = DrawerTextStyles.label
        )
        SettingsDrawerTextField(
            value = text,
            onValueChange = { newText ->
                val cleaned = newText.replace("\n", "")
                if (maxLength == null || cleaned.length <= maxLength) {
                    text = cleaned
                }
            },
            onDoneOrBlur = { commit.value() },
            keyboardType = keyboardType
        )
        if (summaryProvider != null) {
            SettingsNoteText(text = summaryProvider(text))
        }
    }
}

internal data class TwoColumnAllocation(
    val measureTrailingFirst: Boolean,
    val firstMaxWidthPx: Int
)

/**
 * Decides measurement order and max width for two horizontally adjacent slots inside a bounded
 * row with a guaranteed [gapPx] between them:
 * - Each side gets at least its share (`leadingShare` vs `1 - leadingShare`) when both want more
 *   width than fits.
 * - If the trailing side fits within its share, it is measured first so the leading side can use
 *   all remaining space; otherwise the leading side is measured first so the trailing side can
 *   reclaim any space the leading side doesn't use.
 */
internal fun planTwoColumnAllocation(
    maxRowWidthPx: Int,
    gapPx: Int,
    trailingNaturalWidthPx: Int,
    leadingShare: Float = 0.45f
): TwoColumnAllocation {
    val available = (maxRowWidthPx - gapPx).coerceAtLeast(0)
    val leadingTarget = (available * leadingShare).toInt()
    val trailingTarget = (available - leadingTarget).coerceAtLeast(0)
    return if (trailingNaturalWidthPx <= trailingTarget) {
        TwoColumnAllocation(
            measureTrailingFirst = true,
            firstMaxWidthPx = trailingTarget
        )
    } else {
        TwoColumnAllocation(
            measureTrailingFirst = false,
            firstMaxWidthPx = leadingTarget
        )
    }
}

/**
 * Two-column settings row that aligns [leading] to the start and [trailing] to the end while
 * guaranteeing at least [gap] between them and preventing either side from starving the other.
 */
@Composable
internal fun TwoColumnSettingsRow(
    leading: @Composable () -> Unit,
    trailing: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    gap: Dp = 12.dp,
    leadingShare: Float = 0.45f
) {
    Layout(
        content = {
            leading()
            trailing()
        },
        modifier = modifier.fillMaxWidth()
    ) { measurables, constraints ->
        require(measurables.size == 2) {
            "TwoColumnSettingsRow requires exactly 2 children (leading and trailing), got ${measurables.size}"
        }
        val leadingMeasurable = measurables[0]
        val trailingMeasurable = measurables[1]
        val gapPx = gap.roundToPx()
        val looseConstraints = constraints.copy(minWidth = 0, minHeight = 0)

        if (!constraints.hasBoundedWidth) {
            val leadingPlaceable = leadingMeasurable.measure(looseConstraints)
            val trailingPlaceable = trailingMeasurable.measure(looseConstraints)
            val width = (leadingPlaceable.width + gapPx + trailingPlaceable.width)
                .coerceAtLeast(constraints.minWidth)
            val height = maxOf(leadingPlaceable.height, trailingPlaceable.height)
                .coerceIn(constraints.minHeight, constraints.maxHeight)
            return@Layout layout(width, height) {
                leadingPlaceable.placeRelative(0, (height - leadingPlaceable.height) / 2)
                trailingPlaceable.placeRelative(
                    width - trailingPlaceable.width,
                    (height - trailingPlaceable.height) / 2
                )
            }
        }

        val rowWidth = constraints.maxWidth
        val available = (rowWidth - gapPx).coerceAtLeast(0)
        val trailingNaturalWidth = trailingMeasurable.maxIntrinsicWidth(Constraints.Infinity)
        val allocation = planTwoColumnAllocation(
            maxRowWidthPx = rowWidth,
            gapPx = gapPx,
            trailingNaturalWidthPx = trailingNaturalWidth,
            leadingShare = leadingShare
        )

        val leadingPlaceable: Placeable
        val trailingPlaceable: Placeable
        if (allocation.measureTrailingFirst) {
            trailingPlaceable = trailingMeasurable.measure(
                looseConstraints.copy(maxWidth = allocation.firstMaxWidthPx)
            )
            leadingPlaceable = leadingMeasurable.measure(
                looseConstraints.copy(maxWidth = (available - trailingPlaceable.width).coerceAtLeast(0))
            )
        } else {
            leadingPlaceable = leadingMeasurable.measure(
                looseConstraints.copy(maxWidth = allocation.firstMaxWidthPx)
            )
            trailingPlaceable = trailingMeasurable.measure(
                looseConstraints.copy(maxWidth = (available - leadingPlaceable.width).coerceAtLeast(0))
            )
        }

        val height = maxOf(leadingPlaceable.height, trailingPlaceable.height)
            .coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(rowWidth, height) {
            leadingPlaceable.placeRelative(0, (height - leadingPlaceable.height) / 2)
            trailingPlaceable.placeRelative(
                rowWidth - trailingPlaceable.width,
                (height - trailingPlaceable.height) / 2
            )
        }
    }
}

/**
 * Clean dropdown row with optional leading icon, title, and compact interactive selection pill.
 */
@Composable
fun <T> SettingsDropdownRow(
    title: String,
    currentValue: T,
    currentValueName: String,
    options: List<Pair<T, String>>,
    onSelectOption: (T) -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes iconRes: Int? = null
) {
    var expanded by remember { mutableStateOf(false) }

    TwoColumnSettingsRow(
        modifier = modifier.padding(vertical = 2.dp),
        leading = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (iconRes != null) {
                    Icon(
                        painter = painterResource(id = iconRes),
                        contentDescription = null,
                        tint = Color(0xB3FFFFFF),
                        modifier = Modifier.size(20.dp)
                    )
                }
                Text(
                    text = title,
                    color = Color.White,
                    style = DrawerTextStyles.rowTitle
                )
            }
        },
        trailing = {
            Box {
                Surface(
                    onClick = { expanded = true },
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0x2BFFFFFF),
                    border = BorderStroke(1.dp, Color(0x33FFFFFF)),
                    modifier = Modifier.wrapContentSize()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = currentValueName,
                            color = Color.White,
                            style = DrawerTextStyles.label,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Icon(
                            imageVector = Icons.Default.ArrowDropDown,
                            contentDescription = null,
                            tint = Color(0xCCFFFFFF),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                DropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false },
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    options.forEach { (optionVal, optionName) ->
                        val isSelected = optionVal == currentValue
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = optionName,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    style = DrawerTextStyles.dropdownItem
                                )
                            },
                            leadingIcon = if (isSelected) {
                                {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            } else null,
                            onClick = {
                                expanded = false
                                onSelectOption(optionVal)
                            }
                        )
                    }
                }
            }
        }
    )
}

/**
 * Shared styled Material3 slider for settings drawers, bridging externally-owned float
 * state onto [SliderState] with consistent drawer colors and range clamping.
 */
@Composable
internal fun SettingsDrawerSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    steps: Int = 0
) {
    val clampedSteps = steps.coerceAtLeast(0)
    val coercedValue = value.coerceIn(valueRange.start, valueRange.endInclusive)
    val sliderState = remember(valueRange, clampedSteps) {
        SliderState(
            value = coercedValue,
            steps = clampedSteps,
            trackRange = valueRange
        )
    }
    sliderState.value = coercedValue
    Slider(
        state = sliderState,
        onValueChange = onValueChange,
        colors = SliderDefaults.colors(
            thumbColor = Color.White,
            activeTrackColor = Color(0xFF4CAF50),
            inactiveTrackColor = Color(0x33FFFFFF)
        ),
        modifier = modifier.fillMaxWidth()
    )
}
