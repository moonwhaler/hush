package com.nordinary.hush.ui.automation

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nordinary.hush.R
import com.nordinary.hush.models.Preset
import com.nordinary.hush.ui.automation.AutomationViewModel.DeviceOption
import com.nordinary.hush.ui.components.ActionRow
import com.nordinary.hush.ui.components.RowGroup
import com.nordinary.hush.ui.components.SwitchRow
import com.nordinary.hush.ui.presets.PresetPickerSheet
import java.io.Serializable

/**
 * The switch for playing mixes on connect and the devices that play a mix, one row per device.
 */
@Composable
fun AutomationPage(viewModel: AutomationViewModel = hiltViewModel()) {
  val enabled by viewModel.enabled.collectAsStateWithLifecycle()
  val bluetooth by viewModel.bluetooth.collectAsStateWithLifecycle()
  val devices by viewModel.devices.collectAsStateWithLifecycle()
  val presets by viewModel.presets.collectAsStateWithLifecycle()
  val permission = rememberBluetoothPermission(viewModel::refresh)
  var picking by rememberSaveable { mutableStateOf(false) }
  var choosing by rememberSaveable { mutableStateOf<MixChoice?>(null) }
  var moving by rememberSaveable { mutableStateOf<Pair<DeviceOption, Preset>?>(null) }
  LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }

  val attached = devices.orEmpty().filter { it.presetId != null }
  RowGroup {
    row {
      SwitchRow(
        title = stringResource(R.string.play_mixes_on_connect),
        summary = stringResource(R.string.play_mixes_on_connect_summary),
        checked = enabled,
        onCheckedChange = viewModel::setEnabled,
      )
    }
  }

  if (!bluetooth.hasPermission && attached.isNotEmpty()) {
    Spacer(Modifier.height(16.dp))
    RowGroup {
      row {
        ActionRow(
          title = stringResource(R.string.bluetooth_permission_missing),
          summary = stringResource(R.string.bluetooth_permission_needed),
          icon = R.drawable.sym_bluetooth,
          onClick = permission.grant,
        )
      }
    }
  }

  RowGroup(title = stringResource(R.string.devices)) {
    attached.forEach { device ->
      row {
        ActionRow(
          title = device.name,
          summary = stringResource(
            if (device.notPaired) R.string.device_plays_not_paired else R.string.device_plays,
            device.presetName.orEmpty(),
          ),
          icon = R.drawable.sym_headphones,
          onClick = { choosing = MixChoice(device, confirmMove = false) },
          trailing = {
            IconButton(onClick = { viewModel.detach(device) }) {
              Icon(
                painterResource(R.drawable.sym_delete),
                contentDescription = stringResource(R.string.remove_device, device.name),
              )
            }
          },
        )
      }
    }

    row {
      ActionRow(
        title = stringResource(R.string.add_device),
        icon = R.drawable.sym_add,
        onClick = { picking = true },
      )
    }
  }

  if (picking) {
    DevicePickerSheet(
      viewModel = viewModel,
      onPick = { choosing = MixChoice(it, confirmMove = it.presetId != null) },
      onDismiss = { picking = false },
    )
  }

  choosing?.let { (device, confirmMove) ->
    PresetPickerSheet(
      presets = presets,
      selectedId = device.presetId,
      allowRandom = false,
      onPick = { preset ->
        when {
          preset == null || preset.id == device.presetId -> Unit
          confirmMove -> moving = device to preset
          else -> viewModel.attach(device, preset.id)
        }
      },
      onDismiss = { choosing = null },
    )
  }

  moving?.let { (device, preset) ->
    MoveDeviceDialog(device, preset, onConfirm = { viewModel.attach(device, preset.id) }, onDismiss = { moving = null })
  }
}

/**
 * A device whose preset is being chosen. [confirmMove] asks before taking the device from the preset it plays.
 */
private data class MixChoice(val device: DeviceOption, val confirmMove: Boolean) : Serializable
