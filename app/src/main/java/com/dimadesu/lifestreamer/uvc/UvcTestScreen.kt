package com.dimadesu.lifestreamer.uvc

import android.hardware.usb.UsbDevice
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.appcompat.R as AppCompatR
import com.dimadesu.lifestreamer.R
import com.dimadesu.lifestreamer.ui.theme.LifeStreamerTheme

/**
 * Compose migration of `res/layout/activity_uvc_test.xml` and `res/menu/menu_uvc_test.xml`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UvcTestScreen(
    isCameraConnected: Boolean,
    onBackClick: () -> Unit,
    onSelectDevice: () -> Unit,
    onVideoFormat: () -> Unit,
    onSafelyEject: () -> Unit,
    modifier: Modifier = Modifier,
    dialog: UvcDialogState = UvcDialogState.None,
    onDismissDialog: () -> Unit = {},
    onDeviceSelected: (UsbDevice) -> Unit = {},
    onVideoFormatConfirmed: (VideoFormatSelection) -> Unit = {},
    previewContent: @Composable () -> Unit = {}
) {
    val safeInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    var menuExpanded by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Black,
        contentWindowInsets = safeInsets,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Configure USB Source",
                        fontSize = 20.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                expandedHeight = dimensionResource(AppCompatR.dimen.abc_action_bar_default_height_material),
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                },
                actions = {
                    Box {
                        IconButton(onClick = { menuExpanded = true }) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = stringResource(R.string.menu_uvc_test_overflow)
                            )
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.menu_uvc_test_text_01)) },
                                onClick = {
                                    menuExpanded = false
                                    onSelectDevice()
                                }
                            )
                            if (isCameraConnected) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.menu_uvc_test_text_02)) },
                                    onClick = {
                                        menuExpanded = false
                                        onVideoFormat()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.menu_uvc_test_text_03)) },
                                    onClick = {
                                        menuExpanded = false
                                        onSafelyEject()
                                    }
                                )
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                    navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                    actionIconContentColor = MaterialTheme.colorScheme.onSurface
                ),
                windowInsets = safeInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .padding(innerPadding),
            contentAlignment = Alignment.Center
        ) {
            previewContent()

            if (!isCameraConnected) {
                Text(
                    text = stringResource(R.string.activity_uvc_test_text_01),
                    color = Color.White,
                    fontSize = 20.sp
                )
            }
        }
    }

    UvcTestDialogs(
        dialog = dialog,
        onDismiss = onDismissDialog,
        onDeviceSelected = onDeviceSelected,
        onVideoFormatConfirmed = onVideoFormatConfirmed
    )
}

@Preview(showBackground = true, widthDp = 412, heightDp = 915)
@Composable
private fun UvcTestScreenPreview() {
    LifeStreamerTheme {
        UvcTestScreen(
            isCameraConnected = false,
            onBackClick = {},
            onSelectDevice = {},
            onVideoFormat = {},
            onSafelyEject = {}
        )
    }
}

@Composable
private fun UvcTestDialogs(
    dialog: UvcDialogState,
    onDismiss: () -> Unit,
    onDeviceSelected: (UsbDevice) -> Unit,
    onVideoFormatConfirmed: (VideoFormatSelection) -> Unit
) {
    val properties = DialogProperties(usePlatformDefaultWidth = false)
    when (dialog) {
        UvcDialogState.None -> Unit
        is UvcDialogState.DeviceList -> Dialog(onDismissRequest = onDismiss, properties = properties) {
            val items = dialog.devices.map { device ->
                DeviceListItem(
                    title = device.productName ?: device.manufacturerName.orEmpty(),
                    subtitle = device.deviceName,
                    isSelected = device == dialog.selected
                )
            }
            DeviceListDialog(
                devices = items,
                onDeviceClick = { index ->
                    onDeviceSelected(dialog.devices[index])
                    onDismiss()
                },
                onCancel = onDismiss
            )
        }
        is UvcDialogState.VideoFormat -> Dialog(onDismissRequest = onDismiss, properties = properties) {
            var selection by remember(dialog) { mutableStateOf(dialog.initialSelection) }
            VideoFormatDialog(
                formats = dialog.formats,
                initialSelection = dialog.initialSelection,
                onSelectionChange = { selection = it },
                onConfirm = {
                    onVideoFormatConfirmed(selection)
                    onDismiss()
                },
                onCancel = onDismiss
            )
        }
    }
}
