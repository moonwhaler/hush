package com.nordinary.hush.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/**
 * The phone's paired Bluetooth audio devices: headphones, speakers and car kits.
 */
interface PairedAudioDevices {

  /**
   * Whether the app holds the "Nearby devices" permission that listing and connection events need.
   */
  fun hasPermission(): Boolean

  fun isBluetoothOn(): Boolean

  /**
   * The paired audio devices by name, or an empty list without the permission or while Bluetooth is off.
   */
  fun list(): List<PairedDevice>
}

data class PairedDevice(val address: String, val name: String)

/**
 * The name the system shows for the device: the user's alias, else the device's own name, else its address.
 */
@SuppressLint("MissingPermission")
fun BluetoothDevice.displayName(): String = alias ?: name ?: address

class SystemPairedAudioDevices @Inject constructor(
  @ApplicationContext private val context: Context,
) : PairedAudioDevices {

  private val adapter get() = context.getSystemService<BluetoothManager>()?.adapter

  override fun hasPermission(): Boolean {
    return ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
      PackageManager.PERMISSION_GRANTED
  }

  override fun isBluetoothOn(): Boolean = adapter?.isEnabled == true

  @SuppressLint("MissingPermission")
  override fun list(): List<PairedDevice> {
    if (!hasPermission()) return emptyList()
    return adapter?.bondedDevices.orEmpty()
      .filter { it.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.AUDIO_VIDEO }
      .map { PairedDevice(it.address, it.displayName()) }
      .sortedBy { it.name.lowercase() }
  }
}
