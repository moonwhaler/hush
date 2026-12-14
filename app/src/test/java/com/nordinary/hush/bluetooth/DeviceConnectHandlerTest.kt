package com.nordinary.hush.bluetooth

import com.nordinary.hush.data.models.DeviceTriggerDto
import com.nordinary.hush.models.Preset
import com.nordinary.hush.repository.DeviceTriggerRepository
import com.nordinary.hush.repository.PresetRepository
import com.nordinary.hush.repository.SettingsRepository
import com.nordinary.hush.service.SoundPlaybackService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test

class DeviceConnectHandlerTest {

  private val settings = mockk<SettingsRepository>()
  private val triggers = mockk<DeviceTriggerRepository>(relaxed = true)
  private val presets = mockk<PresetRepository>()
  private val controller = mockk<SoundPlaybackService.Controller>(relaxed = true)
  private val handler = DeviceConnectHandler(settings, triggers, presets, controller)
  private val sleep = Preset("sleep", "Sleep", sortedMapOf("rain" to 0.5F))
  private val trigger = DeviceTriggerDto(ADDRESS, "Headphones", sleep.id)

  @Before
  fun setUp() {
    every { settings.isPlayOnConnect() } returns true
    coEvery { triggers.get(any()) } returns null
    coEvery { triggers.get(ADDRESS) } returns trigger
    coEvery { presets.get(any()) } returns null
    coEvery { presets.get(sleep.id) } returns sleep
  }

  @Test
  fun playsThePresetOfAnAttachedDevice() = runTest {
    handler.onConnected(ADDRESS, "Headphones")
    verify(exactly = 1) { controller.playPresetUnlessPlaying(sleep) }
    coVerify(exactly = 0) { triggers.rename(any(), any()) }
  }

  @Test
  fun keepsTheDeviceNameCurrent() = runTest {
    handler.onConnected(ADDRESS, "My headphones")
    coVerify(exactly = 1) { triggers.rename(trigger, "My headphones") }
  }

  @Test
  fun ignoresUnknownDevices() = runTest {
    handler.onConnected("11:22:33:44:55:66", "Car")
    verify(exactly = 0) { controller.playPresetUnlessPlaying(any()) }
  }

  @Test
  fun ignoresDevicesWhileTurnedOff() = runTest {
    every { settings.isPlayOnConnect() } returns false
    handler.onConnected(ADDRESS, "Headphones")
    verify(exactly = 0) { controller.playPresetUnlessPlaying(any()) }
  }

  @Test
  fun ignoresDevicesOfMissingPresets() = runTest {
    coEvery { triggers.get(ADDRESS) } returns trigger.copy(presetId = "gone")
    handler.onConnected(ADDRESS, "Headphones")
    verify(exactly = 0) { controller.playPresetUnlessPlaying(any()) }
  }

  private companion object {
    const val ADDRESS = "AA:BB:CC:DD:EE:FF"
  }
}
