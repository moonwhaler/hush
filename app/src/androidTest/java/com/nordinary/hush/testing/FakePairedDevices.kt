package com.nordinary.hush.testing

import com.nordinary.hush.bluetooth.PairedAudioDevices
import com.nordinary.hush.bluetooth.PairedDevice

/**
 * Paired audio devices that a test sets; the permission and Bluetooth are on unless a test turns them off.
 */
class FakePairedDevices(
  var devices: List<PairedDevice> = emptyList(),
  var permission: Boolean = true,
  var bluetoothOn: Boolean = true,
) : PairedAudioDevices {

  override fun hasPermission(): Boolean = permission

  override fun isBluetoothOn(): Boolean = bluetoothOn

  override fun list(): List<PairedDevice> = if (permission && bluetoothOn) devices else emptyList()
}
