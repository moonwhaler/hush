package com.nordinary.hush.repository

import androidx.room.withTransaction
import com.nordinary.hush.data.AppDatabase
import com.nordinary.hush.data.models.AlarmDto
import com.nordinary.hush.models.Alarm
import com.nordinary.hush.models.toDomainEntity
import com.nordinary.hush.models.toRoomDto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class AlarmRepository(
  private val scheduler: AlarmScheduler,
  private val presetRepository: PresetRepository,
  private val settingsRepository: SettingsRepository,
  private val appDb: AppDatabase,
  private val lockedAlarms: LockedAlarmStore,
) {

  private val mergeLock = Mutex()

  /**
   * Saves and schedules [alarm] with its snooze. A change of its time, its days or its switch ends the snooze.
   *
   * @return the id of the saved alarm.
   */
  suspend fun save(alarm: Alarm): Int {
    mergeLockedChanges()
    val previous = appDb.alarms().getById(alarm.id)
    val endsSnooze = previous != null &&
      (
        previous.isEnabled != alarm.isEnabled ||
          previous.minuteOfDay != alarm.minuteOfDay ||
          previous.weeklySchedule != alarm.weeklySchedule
        )

    return save(alarm.toRoomDto().copy(snoozedUntilMillis = alarm.snoozedUntilMillis.takeUnless { endsSnooze }))
  }

  suspend fun delete(alarm: Alarm) {
    mergeLockedChanges()
    scheduler.cancel(alarm)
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

  fun canScheduleAlarms(): Boolean = scheduler.canSchedule()

  /**
   * Schedules the next ring of an alarm that starts to ring. An alarm without weekdays turns off.
   */
  suspend fun onRing(alarmId: Int) {
    mergeLockedChanges()
    val alarm = appDb.alarms().getById(alarmId) ?: return
    save(alarm.copy(isEnabled = alarm.isEnabled && alarm.weeklySchedule != 0, snoozedUntilMillis = null))
  }

  suspend fun snooze(alarmId: Int) {
    mergeLockedChanges()
    val alarm = appDb.alarms().getById(alarmId) ?: return
    val snoozeMillis = settingsRepository.getAlarmSnoozeDuration().inWholeMilliseconds
    save(alarm.copy(snoozedUntilMillis = System.currentTimeMillis() + snoozeMillis))
  }

  suspend fun rescheduleAll() {
    mergeLockedChanges()
    appDb.alarms().listScheduled().forEach(::schedule)
  }

  /**
   * Keeps the copy of the alarms up to date that rings them before the first unlock. Every ring of an alarm renews it.
   */
  suspend fun keepLockedCopy() {
    mergeLockedChanges()
    combine(listFlow(), settingsRepository.alarmsFlow(), ::Pair).collect { (alarms, settings) ->
      mergeLockedChanges()
      lockedAlarms.store(alarms, settings)
    }
  }

  /**
   * Cancels the scheduled triggers of all alarms without changing them.
   */
  suspend fun cancelAll() {
    appDb.alarms().list().forEach { scheduler.cancel(it.toDomainEntity(null)) }
  }

  suspend fun disableAll() {
    mergeLockedChanges()
    appDb.withTransaction {
      appDb.alarms()
        .listScheduled()
        .forEach { alarmDto ->
          scheduler.cancel(alarmDto.toDomainEntity(null)) // preset association is not needed here
          appDb.alarms().save(alarmDto.copy(isEnabled = false, snoozedUntilMillis = null))
        }
    }
  }

  private suspend fun save(alarmDto: AlarmDto): Int {
    val alarmId = appDb.alarms().save(alarmDto).toInt()
    schedule(alarmDto.copy(id = alarmId))
    return alarmId
  }

  private fun schedule(alarmDto: AlarmDto) {
    scheduler.schedule(alarmDto.toDomainEntity(null)) // preset association is not needed here
  }

  /**
   * Takes over what happened to the alarms before the first unlock.
   */
  private suspend fun mergeLockedChanges() = mergeLock.withLock {
    val changes = lockedAlarms.changes()
    if (changes.isEmpty()) return@withLock
    appDb.withTransaction {
      changes.forEach { change ->
        appDb.alarms().getById(change.id)
          ?.copy(isEnabled = change.isEnabled, snoozedUntilMillis = change.snoozedUntilMillis)
          ?.let { appDb.alarms().save(it) }
      }
    }
    lockedAlarms.clearChanges(changes)
  }
}
