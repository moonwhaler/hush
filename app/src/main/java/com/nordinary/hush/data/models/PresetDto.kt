package com.nordinary.hush.data.models

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "preset")
data class PresetDto(
  @PrimaryKey val id: String,
  val name: String,
  val soundStatesJson: String,
  @ColumnInfo(name = "sound_speeds_json", defaultValue = "{}") val soundSpeedsJson: String = "{}",
  @ColumnInfo(name = "sort_order", defaultValue = "0") val sortOrder: Int = 0,
)
