package com.nordinary.hush.ui.automation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nordinary.hush.bluetooth.PairedAudioDevices
import com.nordinary.hush.bluetooth.PairedDevice
import com.nordinary.hush.models.Preset
import com.nordinary.hush.repository.DeviceTriggerRepository
import com.nordinary.hush.repository.PresetRepository
import com.nordinary.hush.repository.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.Serializable
import javax.inject.Inject

@HiltViewModel
class AutomationViewModel @Inject constructor(
  private val triggers: DeviceTriggerRepository,
  private val settings: SettingsRepository,
  private val pairedDevices: PairedAudioDevices,
  presetRepository: PresetRepository,
) : ViewModel() {

  private val _bluetooth = MutableStateFlow(readBluetooth())
  val bluetooth: StateFlow<BluetoothState> = _bluetooth.asStateFlow()

  val enabled: StateFlow<Boolean> = settings.playOnConnectFlow()
    .stateIn(viewModelScope, SharingStarted.Eagerly, settings.isPlayOnConnect())

  val presets: StateFlow<List<Preset>> = presetRepository.listFlow()
    .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

  /**
   * The paired audio devices and the attached devices, by name, or null until they load.
   */
  val devices: StateFlow<List<DeviceOption>?> = combine(
    triggers.listFlow(),
    presetRepository.listFlow(),
    _bluetooth,
  ) { triggers, presets, bluetooth ->
    val presetNames = presets.associate { it.id to it.name }
    val attached = triggers.filter { it.presetId in presetNames }.associateBy { it.address }
    val paired = bluetooth.devices.associateBy { it.address }
    (paired.keys + attached.keys).map { address ->
      val trigger = attached[address]
      DeviceOption(
        address = address,
        name = paired[address]?.name ?: attached.getValue(address).name,
        presetId = trigger?.presetId,
        presetName = trigger?.presetId?.let(presetNames::get),
        notPaired = bluetooth.canList && address !in paired,
      )
    }.sortedBy { it.name.lowercase() }
  }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

  /**
   * Reads the permission, the Bluetooth state and the paired devices again.
   */
  fun refresh() {
    _bluetooth.value = readBluetooth()
  }

  fun setEnabled(enabled: Boolean) = settings.setPlayOnConnect(enabled)

  fun attach(device: DeviceOption, presetId: String) = viewModelScope.launch {
    triggers.attach(device.address, device.name, presetId)
  }

  fun detach(device: DeviceOption) = viewModelScope.launch { triggers.detach(device.address) }

  private fun readBluetooth() = BluetoothState(
    hasPermission = pairedDevices.hasPermission(),
    isOn = pairedDevices.isBluetoothOn(),
    devices = pairedDevices.list(),
  )

  data class BluetoothState(val hasPermission: Boolean, val isOn: Boolean, val devices: List<PairedDevice>) {
    val canList: Boolean get() = hasPermission && isOn
  }

  /**
   * A paired or attached device with the preset it plays, if any. [notPaired] marks an attached device that the
   * phone no longer lists as paired.
   */
  data class DeviceOption(
    val address: String,
    val name: String,
    val presetId: String?,
    val presetName: String?,
    val notPaired: Boolean,
  ) : Serializable
}
