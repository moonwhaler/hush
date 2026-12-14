package com.nordinary.hush.bluetooth

import com.nordinary.hush.repository.DeviceTriggerRepository
import com.nordinary.hush.repository.PresetRepository
import com.nordinary.hush.repository.SettingsRepository
import com.nordinary.hush.service.SoundPlaybackService
import javax.inject.Inject

/**
 * Plays the preset attached to a Bluetooth device when the device connects, unless a mix is playing.
 */
class DeviceConnectHandler @Inject constructor(
  private val settings: SettingsRepository,
  private val triggers: DeviceTriggerRepository,
  private val presets: PresetRepository,
  private val controller: SoundPlaybackService.Controller,
) {

  suspend fun onConnected(address: String, name: String) {
    if (!settings.isPlayOnConnect()) return
    val trigger = triggers.get(address) ?: return
    presets.get(trigger.presetId)?.let(controller::playPresetUnlessPlaying)
    if (trigger.name != name) triggers.rename(trigger, name)
  }
}
