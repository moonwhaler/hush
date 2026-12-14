package com.nordinary.hush.ui.automation

import android.Manifest
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nordinary.hush.R
import com.nordinary.hush.ext.startAppDetailsSettingsActivity
import com.nordinary.hush.models.Preset
import com.nordinary.hush.ui.automation.AutomationViewModel.BluetoothState
import com.nordinary.hush.ui.automation.AutomationViewModel.DeviceOption
import com.nordinary.hush.ui.components.ConfirmDialog
import com.nordinary.hush.ui.components.rememberExpandedSheetState

/**
 * The "Nearby devices" permission. [request] shows the system request; [grant] does so too, or opens the app
 * settings once the system no longer shows it ([blocked]).
 */
class BluetoothPermission(val request: () -> Unit, val grant: () -> Unit, val blocked: Boolean)

@Composable
fun rememberBluetoothPermission(onResult: () -> Unit): BluetoothPermission {
  val activity = LocalActivity.current
  val context = LocalContext.current
  var blocked by rememberSaveable { mutableStateOf(false) }
  val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
    blocked = !granted && activity != null &&
      !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.BLUETOOTH_CONNECT)
    onResult()
  }

  val request = { launcher.launch(Manifest.permission.BLUETOOTH_CONNECT) }
  return BluetoothPermission(request, if (blocked) context::startAppDetailsSettingsActivity else request, blocked)
}

/**
 * The devices that play [preset] when they connect, as a checklist of the paired audio devices. Checking a device of
 * another preset asks to move it.
 */
@Composable
fun DeviceChecklistSheet(preset: Preset, onDismiss: () -> Unit, viewModel: AutomationViewModel = hiltViewModel()) {
  var moving by remember { mutableStateOf<DeviceOption?>(null) }
  DeviceSheet(
    title = stringResource(R.string.play_on_connect_title, preset.name),
    viewModel = viewModel,
    onDismiss = onDismiss,
    shows = { device, bluetooth -> device.presetId == preset.id || (bluetooth.canList && !device.notPaired) },
  ) { device ->
    val checked = device.presetId == preset.id
    ListItem(
      supportingContent = when {
        device.notPaired -> {
          { Text(stringResource(R.string.device_not_paired)) }
        }

        !checked && device.presetName != null -> {
          { Text(stringResource(R.string.device_plays, device.presetName)) }
        }

        else -> null
      },
      trailingContent = { Checkbox(checked = checked, onCheckedChange = null) },
      modifier = Modifier.toggleable(value = checked, role = Role.Checkbox) {
        when {
          checked -> viewModel.detach(device)
          device.presetId != null -> moving = device
          else -> viewModel.attach(device, preset.id)
        }
      },
    ) { Text(device.name) }
  }

  moving?.let { device ->
    MoveDeviceDialog(device, preset, onConfirm = { viewModel.attach(device, preset.id) }, onDismiss = { moving = null })
  }
}

/**
 * Picks one of the paired audio devices; devices that play a preset show which.
 */
@Composable
fun DevicePickerSheet(viewModel: AutomationViewModel, onPick: (DeviceOption) -> Unit, onDismiss: () -> Unit) {
  DeviceSheet(
    title = stringResource(R.string.choose_device),
    viewModel = viewModel,
    onDismiss = onDismiss,
    shows = { device, bluetooth -> bluetooth.canList && !device.notPaired },
  ) { device ->
    ListItem(
      supportingContent = device.presetName?.let { { Text(stringResource(R.string.device_plays, it)) } },
      modifier = Modifier.clickable(role = Role.Button) {
        onPick(device)
        onDismiss()
      },
    ) { Text(device.name) }
  }
}

@Composable
fun MoveDeviceDialog(device: DeviceOption, to: Preset, onConfirm: () -> Unit, onDismiss: () -> Unit) {
  ConfirmDialog(
    title = stringResource(R.string.move_device_title, device.name),
    text = stringResource(R.string.move_device_text, device.name, device.presetName.orEmpty(), to.name),
    confirmLabel = stringResource(R.string.move),
    onConfirm = onConfirm,
    onDismiss = onDismiss,
  )
}

/**
 * A sheet of the devices that [shows] keeps. It asks for the permission when it opens and reads the devices again
 * whenever the app returns, and explains why no devices can be listed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DeviceSheet(
  title: String,
  viewModel: AutomationViewModel,
  onDismiss: () -> Unit,
  shows: (DeviceOption, BluetoothState) -> Boolean,
  item: @Composable (DeviceOption) -> Unit,
) {
  val bluetooth by viewModel.bluetooth.collectAsStateWithLifecycle()
  val devices by viewModel.devices.collectAsStateWithLifecycle()
  val permission = rememberBluetoothPermission(viewModel::refresh)
  LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }
  LaunchedEffect(Unit) { if (!bluetooth.hasPermission) permission.request() }

  val shown = devices.orEmpty().filter { shows(it, bluetooth) }
  ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberExpandedSheetState()) {
    Text(
      text = title,
      style = MaterialTheme.typography.titleLarge,
      modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
    )

    BluetoothNotice(bluetooth, permission, shown.isNotEmpty())
    LazyColumn(Modifier.navigationBarsPadding()) {
      items(shown, key = { it.address }) { item(it) }
    }
  }
}

/**
 * Explains why no devices can be listed: a missing permission, Bluetooth being off or no paired audio devices.
 */
@Composable
private fun BluetoothNotice(bluetooth: BluetoothState, permission: BluetoothPermission, hasDevices: Boolean) {
  val text = when {
    !bluetooth.hasPermission -> R.string.bluetooth_permission_needed
    !bluetooth.isOn -> R.string.bluetooth_off
    !hasDevices -> R.string.no_audio_devices
    else -> return
  }

  Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
    Text(stringResource(text), color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (!bluetooth.hasPermission) {
      Button(onClick = permission.grant, modifier = Modifier.padding(top = 12.dp)) {
        Text(stringResource(if (permission.blocked) R.string.open_app_settings else R.string.allow))
      }
    }
  }
}
