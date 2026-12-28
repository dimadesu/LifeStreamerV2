package com.dimadesu.lifestreamer.uvc

import android.content.Context
import android.hardware.usb.UsbDevice
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dimadesu.lifestreamer.R
import com.dimadesu.lifestreamer.ui.theme.LifeStreamerTheme
import java.util.function.Consumer

/**
 * Display model for a single USB device row inside [DeviceListDialogContent].
 */
data class DeviceListItem(
    val title: String,
    val subtitle: String,
    val isSelected: Boolean
)

/**
 * Compose migration of `res/layout/fragment_device_list.xml` and
 * `res/layout/fragment_device_item.xml`.
 */
@Composable
fun DeviceListDialogContent(
    devices: List<DeviceListItem>,
    onDeviceClick: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    if (devices.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.fragment_device_list_text_01),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium
            )
        }
    } else {
        LazyColumn(
            modifier = modifier
                .fillMaxWidth()
                .heightIn(max = 360.dp)
                .padding(horizontal = 10.dp)
        ) {
            itemsIndexed(devices) { index, device ->
                DeviceListRow(
                    device = device,
                    onClick = { onDeviceClick(index) }
                )
            }
        }
    }
}

@Composable
private fun DeviceListRow(
    device: DeviceListItem,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(
                selected = device.isSelected,
                role = Role.RadioButton,
                onClick = onClick
            )
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(
            selected = device.isSelected,
            onClick = null
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp)
        ) {
            Text(
                text = device.title,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 16.sp
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = device.subtitle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 14.sp
            )
        }
    }
}

/**
 * Java interop helper used by [DeviceListDialogFragment].
 */
object DeviceListDialogViews {
    @JvmStatic
    fun create(
        context: Context,
        devices: List<UsbDevice>,
        selectedDevice: UsbDevice?,
        onDeviceSelect: Consumer<UsbDevice>
    ): ComposeView {
        val items = devices.map { device ->
            DeviceListItem(
                title = device.productName ?: device.manufacturerName.orEmpty(),
                subtitle = device.deviceName,
                isSelected = device == selectedDevice
            )
        }
        return ComposeView(context).apply {
            setContent {
                LifeStreamerTheme(darkTheme = isSystemInDarkTheme()) {
                    DeviceListDialogContent(
                        devices = items,
                        onDeviceClick = { index ->
                            onDeviceSelect.accept(devices[index])
                        }
                    )
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun DeviceListDialogContentPreview() {
    LifeStreamerTheme(darkTheme = false) {
        DeviceListDialogContent(
            devices = listOf(
                DeviceListItem("Osmo Action 4", "/dev/bus/usb/001/002", isSelected = true),
                DeviceListItem("Cam Link 4K", "/dev/bus/usb/001/003", isSelected = false)
            ),
            onDeviceClick = {}
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun DeviceListDialogEmptyPreview() {
    LifeStreamerTheme(darkTheme = false) {
        DeviceListDialogContent(
            devices = emptyList(),
            onDeviceClick = {}
        )
    }
}
