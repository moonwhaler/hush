package com.nordinary.hush.models

import com.nordinary.hush.data.models.AlarmDto
import java.util.*

data class Alarm(
  val id: Int,
  val label: String?,
  val isEnabled: Boolean,
  val minuteOfDay: Int,
  val weeklySchedule: Int,
  val preset: Preset?,
  val vibrate: Boolean,
  /** The epoch time at which the alarm rings again after a snooze, or `null` when it isn't snoozed. */
  val snoozedUntilMillis: Long? = null,
) {

  fun getTriggerTimeMillis(): Long {
    return getTriggerTimeMillis(System.currentTimeMillis())
  }

  fun getTriggerTimeMillis(currentTimeInMillis: Long): Long {
    val calendar = Calendar.getInstance()
    calendar.timeInMillis = currentTimeInMillis

    val currentMinuteOfDay = calendar.get(Calendar.HOUR_OF_DAY) * 60 + calendar.get(Calendar.MINUTE)
    val currentDay = calendar.get(Calendar.DAY_OF_WEEK)
    val firstDay = if (minuteOfDay > currentMinuteOfDay) 0 else 1
    val daysToAdd = (firstDay..firstDay + 6).firstOrNull { days ->
      (weeklySchedule shr ((currentDay + days - 1) % 7)) and 1 == 1
    } ?: firstDay

    calendar.add(Calendar.DAY_OF_MONTH, daysToAdd)
    calendar.set(Calendar.HOUR_OF_DAY, minuteOfDay / 60)
    calendar.set(Calendar.MINUTE, minuteOfDay % 60)
    calendar.set(Calendar.SECOND, 0)
    calendar.set(Calendar.MILLISECOND, 0)
    return calendar.timeInMillis
  }
}

fun AlarmDto.toDomainEntity(preset: Preset?): Alarm {
  return Alarm(
    id = id,
    label = label,
    isEnabled = isEnabled,
    minuteOfDay = minuteOfDay,
    weeklySchedule = weeklySchedule,
    preset = preset,
    vibrate = vibrate,
    snoozedUntilMillis = snoozedUntilMillis,
  )
}

fun Alarm.toRoomDto(): AlarmDto {
  return AlarmDto(
    id = id,
    label = label,
    isEnabled = isEnabled,
    minuteOfDay = minuteOfDay,
    weeklySchedule = weeklySchedule,
    presetId = preset?.id,
    vibrate = vibrate,
    snoozedUntilMillis = snoozedUntilMillis,
  )
}
