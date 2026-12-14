package com.nordinary.hush.receiver

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.nordinary.hush.bluetooth.DeviceConnectHandler
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import io.mockk.coVerify
import io.mockk.mockk
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
class DeviceConnectReceiverTest {

  @get:Rule
  val hiltRule = HiltAndroidRule(this)

  @BindValue
  internal val handlerMock: DeviceConnectHandler = mockk(relaxed = true)

  private val context = ApplicationProvider.getApplicationContext<Context>()
  private val device = context.getSystemService(BluetoothManager::class.java).adapter.getRemoteDevice(ADDRESS)

  @Before
  fun setUp() {
    hiltRule.inject()
  }

  @Test
  fun onReceive_passesAudioConnectionsToTheHandler() {
    listOf(DeviceConnectReceiver.ACTION_A2DP_CONNECTION, DeviceConnectReceiver.ACTION_LE_AUDIO_CONNECTION).forEach {
      DeviceConnectReceiver().onReceive(context, connection(it, BluetoothProfile.STATE_CONNECTED))
    }

    coVerify(exactly = 2) { handlerMock.onConnected(ADDRESS, any()) }
  }

  @Test
  fun onReceive_ignoresOtherStatesAndActions() {
    DeviceConnectReceiver().onReceive(
      context,
      connection(DeviceConnectReceiver.ACTION_A2DP_CONNECTION, BluetoothProfile.STATE_CONNECTING),
    )
    DeviceConnectReceiver().onReceive(context, connection(BluetoothDevice.ACTION_ACL_CONNECTED, -1))
    DeviceConnectReceiver().onReceive(context, connection("other", BluetoothProfile.STATE_CONNECTED))

    coVerify(exactly = 0) { handlerMock.onConnected(any(), any()) }
  }

  private fun connection(action: String, state: Int) = Intent(action)
    .putExtra(BluetoothDevice.EXTRA_DEVICE, device)
    .putExtra(BluetoothProfile.EXTRA_STATE, state)

  private companion object {
    const val ADDRESS = "AA:BB:CC:DD:EE:FF"
  }
}
