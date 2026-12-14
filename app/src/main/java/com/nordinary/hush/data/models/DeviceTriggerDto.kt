package com.nordinary.hush.data.models

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A paired Bluetooth device whose connection plays the preset with [presetId]. [name] is the device's name when it
 * was last seen.
 */
@Entity(tableName = "device_trigger")
data class DeviceTriggerDto(
  @PrimaryKey val address: String,
  val name: String,
  @ColumnInfo(name = "preset_id", index = true) val presetId: String,
)
