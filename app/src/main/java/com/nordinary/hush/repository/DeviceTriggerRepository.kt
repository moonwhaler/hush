package com.nordinary.hush.repository

import com.nordinary.hush.data.AppDatabase
import com.nordinary.hush.data.models.DeviceTriggerDto
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The Bluetooth devices that play a preset when they connect. A device plays at most one preset.
 */
@Singleton
class DeviceTriggerRepository @Inject constructor(private val appDb: AppDatabase) {

  fun listFlow(): Flow<List<DeviceTriggerDto>> = appDb.deviceTriggers().listFlow()

  suspend fun get(address: String): DeviceTriggerDto? = appDb.deviceTriggers().get(address)

  /**
   * Makes the device with [address] play the preset with [presetId], in place of any preset it played before.
   */
  suspend fun attach(address: String, name: String, presetId: String) {
    appDb.deviceTriggers().save(DeviceTriggerDto(address, name, presetId))
  }

  suspend fun detach(address: String) = appDb.deviceTriggers().delete(address)

  suspend fun rename(trigger: DeviceTriggerDto, name: String) = appDb.deviceTriggers().save(trigger.copy(name = name))
}
