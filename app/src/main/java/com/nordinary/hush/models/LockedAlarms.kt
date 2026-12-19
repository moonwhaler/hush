package com.nordinary.hush.models

import com.nordinary.hush.engine.SoundCatalog

/**
 * The copy of the alarms that Hush reads while the user's storage is locked, from the start of the phone to its first
 * unlock. It leaves out everything an alarm doesn't need then, such as the names of mixes.
 *
 * @property savedAtMillis the time of the last change. Every alarm that was due before has rung.
 * @property bootCount the start of the phone whose missed alarms are handled.
 */
data class LockedAlarms(
  val savedAtMillis: Long = 0,
  val bootCount: Int = 0,
  val ringerMaxMinutes: Int = 0,
  val snoozeMinutes: Int = 0,
  val volumeRampMinutes: Int = 0,
  val alarms: List<LockedAlarm> = emptyList(),
)

/**
 * @property mix the sounds of the alarm's mix that play without the user's storage, or `null`.
 * @property isChanged whether [isEnabled] and [snoozedUntilMillis] changed while the user's storage was locked.
 */
data class LockedAlarm(
  val id: Int,
  val label: String?,
  val isEnabled: Boolean,
  val minuteOfDay: Int,
  val weeklySchedule: Int,
  val vibrate: Boolean,
  val snoozedUntilMillis: Long?,
  val mix: Mix?,
  val isChanged: Boolean = false,
)

fun LockedAlarm.toDomainEntity(): Alarm = Alarm(
  id = id,
  label = label,
  isEnabled = isEnabled,
  minuteOfDay = minuteOfDay,
  weeklySchedule = weeklySchedule,
  preset = mix?.let { Preset("", "", it.volumes, it.speeds) },
  vibrate = vibrate,
  snoozedUntilMillis = snoozedUntilMillis,
)

fun Alarm.toLockedAlarm(): LockedAlarm = LockedAlarm(
  id = id,
  label = label,
  isEnabled = isEnabled,
  minuteOfDay = minuteOfDay,
  weeklySchedule = weeklySchedule,
  vibrate = vibrate,
  snoozedUntilMillis = snoozedUntilMillis,
  mix = preset?.withSounds { SoundCatalog.find(it) != null }?.mix,
)
