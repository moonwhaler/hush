package com.nordinary.hush.receiver

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.IntentCompat
import com.nordinary.hush.bluetooth.DeviceConnectHandler
import com.nordinary.hush.bluetooth.displayName
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.runBlocking
import javax.inject.Inject

/**
 * Receives the audio connections of Bluetooth devices. The broadcast lets the app start playback from the
 * background, so the device's preset can play while the app is closed.
 */
@AndroidEntryPoint
class DeviceConnectReceiver : BroadcastReceiver() {

  @set:Inject
  internal lateinit var handler: DeviceConnectHandler

  override fun onReceive(context: Context, intent: Intent) {
    if (intent.action !in ACTIONS) return
    if (intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1) != BluetoothProfile.STATE_CONNECTED) return
    val device = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
      ?: return

    runBlocking { handler.onConnected(device.address, device.displayName()) }
  }

  companion object {
    const val ACTION_A2DP_CONNECTION = "android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED"
    const val ACTION_LE_AUDIO_CONNECTION = "android.bluetooth.action.LE_AUDIO_CONNECTION_STATE_CHANGED"
    private val ACTIONS = setOf(ACTION_A2DP_CONNECTION, ACTION_LE_AUDIO_CONNECTION)
  }
}
