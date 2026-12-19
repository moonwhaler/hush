package com.nordinary.hush.repository

import android.content.Context
import android.provider.Settings
import android.util.Log
import androidx.core.content.edit
import com.google.gson.Gson
import com.google.gson.JsonParseException
import com.nordinary.hush.models.Alarm
import com.nordinary.hush.models.LockedAlarm
import com.nordinary.hush.models.LockedAlarms
import com.nordinary.hush.models.toDomainEntity
import com.nordinary.hush.models.toLockedAlarm
import com.nordinary.hush.service.MissedAlarmNotifier
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.minutes

/**
 * Keeps [LockedAlarms] in storage that is readable before the first unlock, and changes the alarms there until the user's
 * storage opens. [AlarmRepository] writes the copy and takes over its [changes].
 *
 * The first access after a start of the phone handles the alarms that were due while it was off: the latest one rings if
 * it is at most [AlarmScheduler.MAX_LATENESS] late, the others leave a notification.
 */
@Singleton
class LockedAlarmStore @Inject constructor(
  @ApplicationContext private val context: Context,
  private val gson: Gson,
  private val scheduler: AlarmScheduler,
  private val missedAlarmNotifier: MissedAlarmNotifier,
) {

  private val prefs by lazy {
    context.createDeviceProtectedStorageContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  }

  /**
   * Replaces the copy with the [alarms] that still have to ring. Alarms among the [changes] keep their state.
   */
  @Synchronized
  fun store(alarms: List<Alarm>, settings: SettingsRepository.AlarmSettings) {
    val changed = changes()
    val changedIds = changed.map { it.id }
    val others = alarms
      .filter { (it.isEnabled || it.snoozedUntilMillis != null) && it.id !in changedIds }
      .map { it.toLockedAlarm() }

    write(
      LockedAlarms(
        ringerMaxMinutes = settings.ringerMaxMinutes,
        snoozeMinutes = settings.snoozeMinutes,
        volumeRampMinutes = settings.volumeRampMinutes,
        alarms = changed + others,
      ),
    )
  }

  /**
   * @return the copy, without alarms if there is none.
   */
  @Synchronized
  fun read(): LockedAlarms {
    val stored = try {
      gson.fromJson(prefs.getString(KEY_ALARMS, null), LockedAlarms::class.java)
    } catch (e: JsonParseException) {
      Log.w(LOG_TAG, "read: can't read the copy of the alarms", e)
      null
    }

    stored ?: return LockedAlarms()
    return if (stored.bootCount == bootCount()) stored else write(handleMissed(stored))
  }

  fun get(alarmId: Int): Alarm? = read().alarms.find { it.id == alarmId }?.toDomainEntity()

  /**
   * Schedules the next ring of an alarm that starts to ring, as [AlarmRepository.onRing] does.
   */
  fun onRing(alarmId: Int) = change(alarmId) { it.rung(snoozedUntilMillis = null) }

  fun snooze(alarmId: Int) {
    val snoozedUntil = System.currentTimeMillis() + read().snoozeMinutes.minutes.inWholeMilliseconds
    change(alarmId) { it.copy(snoozedUntilMillis = snoozedUntil, isChanged = true) }
  }

  fun rescheduleAll() {
    if (scheduler.canSchedule()) read().alarms.forEach { scheduler.schedule(it.toDomainEntity()) }
  }

  /**
   * @return the alarms that changed while the user's storage was locked, until [clearChanges].
   */
  fun changes(): List<LockedAlarm> = read().alarms.filter { it.isChanged }

  @Synchronized
  fun clearChanges(changes: List<LockedAlarm>) {
    val copy = read()
    write(copy.copy(alarms = copy.alarms.map { if (it in changes) it.copy(isChanged = false) else it }))
  }

  @Synchronized
  private fun change(alarmId: Int, change: (LockedAlarm) -> LockedAlarm) {
    val copy = read()
    val changed = change(copy.alarms.find { it.id == alarmId } ?: return)
    write(copy.copy(alarms = copy.alarms.map { if (it.id == alarmId) changed else it }))
    scheduler.schedule(changed.toDomainEntity())
  }

  private fun handleMissed(copy: LockedAlarms): LockedAlarms {
    val now = System.currentTimeMillis()
    val missed = copy.alarms
      .mapNotNull { alarm -> alarm.lastDueMillis(copy.savedAtMillis, now)?.let { alarm.id to it } }
      .toMap()
    val lateId = missed
      .filterValues { it >= now - AlarmScheduler.MAX_LATENESS.inWholeMilliseconds }
      .maxByOrNull { it.value }
      ?.key

    (missed - setOfNotNull(lateId)).forEach { (id, dueMillis) -> missedAlarmNotifier.notify(id, dueMillis) }
    val alarms = copy.alarms.map {
      if (it.id in missed) it.rung(snoozedUntilMillis = if (it.id == lateId) now else null) else it
    }
    return copy.copy(alarms = alarms)
  }

  /**
   * @return the last time between [sinceMillis] and [nowMillis] at which the alarm had to ring, or `null`.
   */
  private fun LockedAlarm.lastDueMillis(sinceMillis: Long, nowMillis: Long): Long? {
    val alarm = toDomainEntity()
    val regular = if (isEnabled) {
      generateSequence(alarm.getTriggerTimeMillis(sinceMillis)) { last ->
        alarm.getTriggerTimeMillis(last).takeIf { weeklySchedule != 0 }
      }.takeWhile { it <= nowMillis }.lastOrNull()
    } else {
      null
    }

    return listOfNotNull(regular, snoozedUntilMillis?.takeIf { it <= nowMillis }).maxOrNull()
  }

  private fun LockedAlarm.rung(snoozedUntilMillis: Long?): LockedAlarm =
    copy(isEnabled = isEnabled && weeklySchedule != 0, snoozedUntilMillis = snoozedUntilMillis, isChanged = true)

  private fun write(copy: LockedAlarms): LockedAlarms {
    val current = copy.copy(savedAtMillis = System.currentTimeMillis(), bootCount = bootCount())
    prefs.edit(commit = true) { putString(KEY_ALARMS, gson.toJson(current)) }
    return current
  }

  private fun bootCount(): Int = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)

  private companion object {
    const val LOG_TAG = "LockedAlarmStore"
    const val PREFS_NAME = "locked_alarms"
    const val KEY_ALARMS = "alarms"
  }
}
