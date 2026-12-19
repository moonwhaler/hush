package com.nordinary.hush.service

import com.nordinary.hush.engine.SoundLibrary
import com.nordinary.hush.models.Alarm
import com.nordinary.hush.models.Preset
import com.nordinary.hush.repository.AlarmRepository
import com.nordinary.hush.repository.LockedAlarmStore
import com.nordinary.hush.repository.PresetRepository
import com.nordinary.hush.repository.SettingsRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/**
 * The alarms, their settings and the playback of their mixes for [AlarmRingerService].
 */
internal interface AlarmSource {
  val ringerMaxDuration: Duration
  val volumeRampDuration: Duration

  suspend fun get(alarmId: Int): Alarm?
  suspend fun onRing(alarmId: Int)
  suspend fun snooze(alarmId: Int)

  /**
   * @return the mix that [alarm] plays, or `null` if it plays the phone's alarm tone.
   */
  suspend fun mixOf(alarm: Alarm): Preset?

  fun play(preset: Preset, volumeRamp: Duration)
  fun stop()
}

/**
 * The alarms as the user set them.
 */
@Singleton
internal class UnlockedAlarmSource @Inject constructor(
  private val alarmRepository: AlarmRepository,
  private val presetRepository: PresetRepository,
  private val settingsRepository: SettingsRepository,
  private val soundLibrary: SoundLibrary,
  private val playbackServiceController: SoundPlaybackService.Controller,
) : AlarmSource {

  override val ringerMaxDuration get() = settingsRepository.getAlarmRingerMaxDuration()
  override val volumeRampDuration get() = settingsRepository.getAlarmVolumeRampDuration()

  override suspend fun get(alarmId: Int) = alarmRepository.get(alarmId)
  override suspend fun onRing(alarmId: Int) = alarmRepository.onRing(alarmId)
  override suspend fun snooze(alarmId: Int) = alarmRepository.snooze(alarmId)

  override suspend fun mixOf(alarm: Alarm) =
    alarm.preset?.let { soundLibrary.playable(it) } ?: presetRepository.getRandom()

  override fun play(preset: Preset, volumeRamp: Duration) = playbackServiceController.startAlarm(preset, volumeRamp)
  override fun stop() = playbackServiceController.stopAlarm()
}

/**
 * The copy of the alarms that is readable from the start of the phone to its first unlock.
 */
@Singleton
internal class LockedAlarmSource @Inject constructor(
  private val store: LockedAlarmStore,
  private val player: LockedAlarmPlayer,
) : AlarmSource {

  override val ringerMaxDuration get() = store.read().ringerMaxMinutes.minutes
  override val volumeRampDuration get() = store.read().volumeRampMinutes.minutes

  override suspend fun get(alarmId: Int) = store.get(alarmId)
  override suspend fun onRing(alarmId: Int) = store.onRing(alarmId)
  override suspend fun snooze(alarmId: Int) = store.snooze(alarmId)
  override suspend fun mixOf(alarm: Alarm) = alarm.preset

  override fun play(preset: Preset, volumeRamp: Duration) = player.play(preset.mix, volumeRamp)
  override fun stop() = player.stop()
}
