package com.nordinary.hush.data.models

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "alarm")
data class AlarmDto(
  @PrimaryKey(autoGenerate = true) val id: Int,
  val label: String?,
  val isEnabled: Boolean,
  val minuteOfDay: Int,
  val weeklySchedule: Int,
  val presetId: String?,
  val vibrate: Boolean,
  /** The epoch time at which the alarm rings again after a snooze, or `null` when it isn't snoozed. */
  val snoozedUntilMillis: Long? = null,
)
