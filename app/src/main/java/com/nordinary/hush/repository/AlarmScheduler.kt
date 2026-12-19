package com.nordinary.hush.repository

import android.app.AlarmManager
import android.app.AlarmManager.AlarmClockInfo
import android.app.PendingIntent
import com.nordinary.hush.models.Alarm
import kotlin.time.Duration.Companion.minutes

/**
 * Schedules the rings of alarms with the system.
 */
class AlarmScheduler(
  private val alarmManager: AlarmManager,
  private val pendingIntentBuilder: PendingIntentBuilder,
) {

  fun canSchedule(): Boolean = alarmManager.canScheduleExactAlarms()

  /**
   * Replaces the scheduled trigger of [alarm] with the end of its snooze or its next regular time. A snooze that ended up
   * to [MAX_LATENESS] ago triggers at once.
   */
  fun schedule(alarm: Alarm) {
    cancel(alarm)
    val now = System.currentTimeMillis()
    val triggerTimeMillis = alarm.snoozedUntilMillis?.takeIf { it >= now - MAX_LATENESS.inWholeMilliseconds }
      ?: alarm.getTriggerTimeMillis(now).takeIf { alarm.isEnabled }
      ?: return

    AlarmClockInfo(triggerTimeMillis, pendingIntentBuilder.buildShowIntent(alarm))
      .also { alarmManager.setAlarmClock(it, pendingIntentBuilder.buildTriggerIntent(alarm)) }
  }

  fun cancel(alarm: Alarm) {
    alarmManager.cancel(pendingIntentBuilder.buildTriggerIntent(alarm))
  }

  interface PendingIntentBuilder {
    fun buildShowIntent(alarm: Alarm): PendingIntent
    fun buildTriggerIntent(alarm: Alarm): PendingIntent
  }

  companion object {
    /** How late an alarm still rings. */
    val MAX_LATENESS = 10.minutes
  }
}
