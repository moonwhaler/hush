package com.nordinary.hush.repository

import android.app.AlarmManager
import android.app.AlarmManager.AlarmClockInfo
import android.app.PendingIntent
import android.os.Build
import androidx.room.withTransaction
import com.nordinary.hush.data.AppDatabase
import com.nordinary.hush.data.models.AlarmDto
import com.nordinary.hush.models.Alarm
import com.nordinary.hush.models.toDomainEntity
import com.nordinary.hush.models.toRoomDto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

class AlarmRepository(
  private val alarmManager: AlarmManager,
  private val presetRepository: PresetRepository,
  private val settingsRepository: SettingsRepository,
  private val appDb: AppDatabase,
  private val pendingIntentBuilder: PendingIntentBuilder,
) {

  /**
   * Saves and schedules [alarm]. A change of its time, its days or its switch ends a snooze.
   *
   * @return the id of the saved alarm.
   */
  suspend fun save(alarm: Alarm): Int {
    val previous = appDb.alarms().getById(alarm.id)
    val keepsSnooze = previous?.isEnabled == alarm.isEnabled &&
      previous.minuteOfDay == alarm.minuteOfDay &&
      previous.weeklySchedule == alarm.weeklySchedule

    return save(alarm.toRoomDto().copy(snoozedUntilMillis = previous?.snoozedUntilMillis.takeIf { keepsSnooze }))
  }

  suspend fun delete(alarm: Alarm) {
    alarmManager.cancel(alarm)
    appDb.alarms().deleteById(alarm.id)
  }

  suspend fun get(alarmId: Int): Alarm? {
    val alarmDto = appDb.alarms().getById(alarmId)
    val preset = alarmDto?.presetId?.let { presetRepository.get(it) }
    return alarmDto?.toDomainEntity(preset)
  }

  /**
   * @return a [Flow] of all alarms ordered by their time of day, with their presets.
   */
  fun listFlow(): Flow<List<Alarm>> {
    return combine(appDb.alarms().listFlow(), presetRepository.listFlow()) { alarms, presets ->
      val presetsById = presets.associateBy { it.id }
      alarms.map { it.toDomainEntity(it.presetId?.let(presetsById::get)) }
    }
  }

  fun canScheduleAlarms(): Boolean = alarmManager.canScheduleExactAlarms()

  /**
   * Schedules the next ring of an alarm that starts to ring. An alarm without weekdays turns off.
   */
  suspend fun onRing(alarmId: Int) {
    val alarm = appDb.alarms().getById(alarmId) ?: return
    save(alarm.copy(isEnabled = alarm.isEnabled && alarm.weeklySchedule != 0, snoozedUntilMillis = null))
  }

  suspend fun snooze(alarmId: Int) {
    val alarm = appDb.alarms().getById(alarmId) ?: return
    val snoozeMillis = settingsRepository.getAlarmSnoozeDuration().inWholeMilliseconds
    save(alarm.copy(snoozedUntilMillis = System.currentTimeMillis() + snoozeMillis))
  }

  suspend fun rescheduleAll() {
    appDb.alarms().listScheduled().forEach(::schedule)
  }

  /**
   * Cancels the scheduled triggers of all alarms without changing them.
   */
  suspend fun cancelAll() {
    appDb.alarms().list().forEach { alarmManager.cancel(it.toDomainEntity(null)) }
  }

  suspend fun disableAll() {
    appDb.withTransaction {
      appDb.alarms()
        .listScheduled()
        .forEach { alarmDto ->
          alarmManager.cancel(alarmDto.toDomainEntity(null)) // preset association is not needed here
          appDb.alarms().save(alarmDto.copy(isEnabled = false, snoozedUntilMillis = null))
        }
    }
  }

  private suspend fun save(alarmDto: AlarmDto): Int {
    val alarmId = appDb.alarms().save(alarmDto).toInt()
    schedule(alarmDto.copy(id = alarmId))
    return alarmId
  }

  /**
   * Replaces the scheduled trigger of an alarm with the end of its snooze or its next regular time.
   */
  private fun schedule(alarmDto: AlarmDto) {
    val alarm = alarmDto.toDomainEntity(null) // preset association is not needed here
    val now = System.currentTimeMillis()
    alarmManager.cancel(alarm)
    val triggerTimeMillis = alarmDto.snoozedUntilMillis?.takeIf { it > now }
      ?: alarm.getTriggerTimeMillis(now).takeIf { alarm.isEnabled }
      ?: return

    alarmManager.setAlarmClock(alarm, triggerTimeMillis)
  }

  private fun AlarmManager.setAlarmClock(alarm: Alarm, triggerTimeMillis: Long) {
    AlarmClockInfo(triggerTimeMillis, pendingIntentBuilder.buildShowIntent(alarm))
      .also { setAlarmClock(it, pendingIntentBuilder.buildTriggerIntent(alarm)) }
  }

  private fun AlarmManager.cancel(alarm: Alarm) {
    cancel(pendingIntentBuilder.buildTriggerIntent(alarm))
  }

  interface PendingIntentBuilder {
    fun buildShowIntent(alarm: Alarm): PendingIntent
    fun buildTriggerIntent(alarm: Alarm): PendingIntent
  }
}
