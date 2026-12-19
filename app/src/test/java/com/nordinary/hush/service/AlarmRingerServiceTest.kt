package com.nordinary.hush.service

import android.app.NotificationManager
import android.content.Context
import android.os.UserManager
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.content.getSystemService
import androidx.test.core.app.ApplicationProvider
import com.nordinary.hush.TestDispatcherRule
import com.nordinary.hush.activity.AlarmRingerActivity
import com.nordinary.hush.di.AlarmRepositoryModule
import com.nordinary.hush.di.AlarmRingerModule
import com.nordinary.hush.models.Alarm
import com.nordinary.hush.models.LockedAlarms
import com.nordinary.hush.models.Preset
import com.nordinary.hush.repository.AlarmRepository
import com.nordinary.hush.repository.LockedAlarmStore
import com.nordinary.hush.repository.PresetRepository
import com.nordinary.hush.repository.SettingsRepository
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.UninstallModules
import io.mockk.called
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNotificationManager
import kotlin.time.Duration.Companion.minutes

@HiltAndroidTest
@UninstallModules(AlarmRepositoryModule::class, AlarmRingerModule::class)
@RunWith(RobolectricTestRunner::class)
class AlarmRingerServiceTest {

  @get:Rule
  val hiltRule = HiltAndroidRule(this)

  @get:Rule
  val testDispatcherRule = TestDispatcherRule()

  @BindValue
  internal lateinit var alarmRepositoryMock: AlarmRepository

  @BindValue
  internal lateinit var presetRepositoryMock: PresetRepository

  @BindValue
  internal lateinit var settingsRepositoryMock: SettingsRepository

  @BindValue
  internal lateinit var playbackServiceControllerMock: SoundPlaybackService.Controller

  @BindValue
  internal lateinit var uiControllerMock: AlarmRingerService.UiController

  @BindValue
  internal lateinit var serviceControllerMock: AlarmRingerActivity.ServiceController

  @BindValue
  internal lateinit var lockedAlarmsMock: LockedAlarmStore

  @BindValue
  internal lateinit var lockedPlayerMock: LockedAlarmPlayer

  private lateinit var vibrator: Vibrator
  private lateinit var shadowNotificationManager: ShadowNotificationManager

  @Before
  fun setUp() {
    alarmRepositoryMock = mockk(relaxed = true)
    presetRepositoryMock = mockk(relaxed = true)
    settingsRepositoryMock = mockk {
      every { getAlarmRingerMaxDuration() } returns 2.minutes
      every { getAlarmVolumeRampDuration() } returns 1.minutes
    }

    playbackServiceControllerMock = mockk(relaxed = true)
    uiControllerMock = mockk(relaxed = true)
    lockedAlarmsMock = mockk(relaxed = true) {
      every { read() } returns LockedAlarms(ringerMaxMinutes = 2, volumeRampMinutes = 1)
    }
    lockedPlayerMock = mockk(relaxed = true)
    serviceControllerMock = mockk(relaxed = true)

    val context = ApplicationProvider.getApplicationContext<Context>()
    vibrator = requireNotNull(context.getSystemService<VibratorManager>()?.defaultVibrator)
    shadowNotificationManager = shadowOf(context.getSystemService<NotificationManager>())
  }

  @Test
  fun ringer() = runTest {
    val presetTypePredefined = 1
    val presetTypeRandom = 2

    data class TestCase(
      val alarm: Alarm,
      val getRandomPreset: Preset?,
      val expectedPresetType: Int,
      val expectVibrate: Boolean,
    )

    val testCases = arrayOf(
      TestCase(
        alarm = buildAlarm(preset = null, true),
        getRandomPreset = Preset("preset-2", sortedMapOf("noise.brown" to 1F)),
        expectedPresetType = presetTypeRandom,
        expectVibrate = true,
      ),
      TestCase(
        alarm = buildAlarm(preset = Preset("test-preset", sortedMapOf("noise.pink" to 1F)), false),
        getRandomPreset = Preset("preset-1", sortedMapOf("noise.white" to 1F)),
        expectedPresetType = presetTypePredefined,
        expectVibrate = false,
      ),
      TestCase(
        alarm = buildAlarm(preset = Preset("dead-preset", sortedMapOf("crickets" to 1F)), false),
        getRandomPreset = Preset("preset-3", sortedMapOf("texture.rain" to 1F)),
        expectedPresetType = presetTypeRandom,
        expectVibrate = false,
      ),
    )

    for (testCase in testCases) {
      clearMocks(alarmRepositoryMock, presetRepositoryMock, playbackServiceControllerMock)
      vibrator.cancel() // ShadowVibrator doesn't have an API to reset its state.
      advanceUntilIdle()

      coEvery { presetRepositoryMock.getRandom() } returns testCase.getRandomPreset
      coEvery { alarmRepositoryMock.get(testCase.alarm.id) } returns testCase.alarm

      val context = ApplicationProvider.getApplicationContext<Context>()
      val serviceController = Robolectric.buildService(
        AlarmRingerService::class.java,
        AlarmRingerService.buildRingIntent(context, testCase.alarm.id),
      ).create()

      serviceController.startCommand(0, 0)
      verify(exactly = 1) {
        playbackServiceControllerMock.startAlarm(
          withArg { preset: Preset ->
            when (testCase.expectedPresetType) {
              presetTypeRandom -> assertEquals(testCase.getRandomPreset, preset)
              presetTypePredefined -> assertEquals(preset, testCase.alarm.preset)
              else -> throw UnsupportedOperationException()
            }
          },
          1.minutes,
        )
      }

      coVerify(exactly = 1) { alarmRepositoryMock.onRing(testCase.alarm.id) }

      assertEquals(testCase.expectVibrate, shadowOf(vibrator).isVibrating)
      val notifications = shadowNotificationManager.activeNotifications
        .filter { it.id == AlarmRingerService.notificationId(testCase.alarm.id) }
      assertEquals(1, notifications.size)
      assertTrue(notifications.firstOrNull()?.isOngoing ?: false)
    }
  }

  @Test
  fun ringer_withoutPresetAndRingtone_playsAGeneratedSound() = runTest {
    coEvery { presetRepositoryMock.getRandom() } returns null
    coEvery { alarmRepositoryMock.get(1) } returns buildAlarm(null, true)
    val context = ApplicationProvider.getApplicationContext<Context>()
    Robolectric.buildService(AlarmRingerService::class.java, AlarmRingerService.buildRingIntent(context, 1))
      .create()
      .startCommand(0, 0)

    verify(exactly = 1) {
      playbackServiceControllerMock.startAlarm(match { it.soundStates.keys == setOf("noise.white") }, 1.minutes)
    }
  }

  @Test
  fun ringer_overARingingAlarm_changesToTheNewAlarm() = runTest {
    coEvery { alarmRepositoryMock.get(1) } returns buildAlarm(null, vibrate = true)
    coEvery { alarmRepositoryMock.get(2) } returns buildAlarm(null, vibrate = false).copy(id = 2, label = "second")
    val context = ApplicationProvider.getApplicationContext<Context>()
    val service = Robolectric.buildService(AlarmRingerService::class.java).create().get()
    service.onStartCommand(AlarmRingerService.buildRingIntent(context, 1), 0, 0)
    assertTrue(shadowOf(vibrator).isVibrating)

    service.onStartCommand(AlarmRingerService.buildRingIntent(context, 2), 0, 1)
    verify(exactly = 1) { uiControllerMock.update(2, "second", any()) }
    assertEquals(AlarmRingerService.notificationId(2), shadowOf(service).lastForegroundNotificationId)
    assertFalse(shadowOf(vibrator).isVibrating)
  }

  @Test
  fun ringer_withAToneOverAMix_stopsTheMix() = runTest {
    coEvery { presetRepositoryMock.getRandom() } returns null
    coEvery { alarmRepositoryMock.get(1) } returns buildAlarm(Preset("", sortedMapOf("noise.pink" to 1F)), false)
    coEvery { alarmRepositoryMock.get(2) } returns buildAlarm(null, false).copy(id = 2)
    val context = ApplicationProvider.getApplicationContext<Context>()
    val service = Robolectric.buildService(AlarmRingerService::class.java).create().get()
    service.onStartCommand(AlarmRingerService.buildRingIntent(context, 1), 0, 0)
    verify(exactly = 1, timeout = 5000) { playbackServiceControllerMock.startAlarm(any(), any()) }
    verify(exactly = 0) { playbackServiceControllerMock.stopAlarm() }
    service.onStartCommand(AlarmRingerService.buildRingIntent(context, 2), 0, 1)
    verify(exactly = 1, timeout = 5000) { playbackServiceControllerMock.stopAlarm() }
  }

  @Test
  fun ringer_beforeTheFirstUnlock() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val userManager = shadowOf(context.getSystemService(UserManager::class.java))
    userManager.setUserUnlocked(false)
    val preset = Preset("", sortedMapOf("noise.pink" to 1F))
    every { lockedAlarmsMock.get(1) } returns buildAlarm(preset, vibrate = false)
    coEvery { alarmRepositoryMock.get(2) } returns buildAlarm(preset, vibrate = false).copy(id = 2)
    val service = Robolectric.buildService(AlarmRingerService::class.java).create().get()

    service.onStartCommand(AlarmRingerService.buildRingIntent(context, 1), 0, 0)
    verify(exactly = 1) {
      lockedAlarmsMock.onRing(1)
      lockedPlayerMock.play(preset.mix, 1.minutes)
    }
    verify {
      alarmRepositoryMock wasNot called
      playbackServiceControllerMock wasNot called
    }

    // an alarm after the unlock replaces it, and a snooze goes to the user's alarms
    userManager.setUserUnlocked(true)
    service.onStartCommand(AlarmRingerService.buildRingIntent(context, 2), 0, 1)
    verify(exactly = 1) {
      lockedPlayerMock.stop()
      playbackServiceControllerMock.startAlarm(preset, 1.minutes)
    }
    service.onStartCommand(AlarmRingerService.buildSnoozeIntent(context, 2), 0, 2)
    coVerify(exactly = 1) { alarmRepositoryMock.snooze(2) }
    verify(exactly = 0) { lockedAlarmsMock.snooze(any()) }
  }

  @Test
  fun ringerAutoDismiss() = runTest {
    coEvery { alarmRepositoryMock.get(1) } returns buildAlarm(null, true)
    every { settingsRepositoryMock.getAlarmRingerMaxDuration() } returns 2.minutes

    val context = ApplicationProvider.getApplicationContext<Context>()
    val serviceController = Robolectric.buildService(
      AlarmRingerService::class.java,
      AlarmRingerService.buildRingIntent(context, 1),
    ).create()

    serviceController.startCommand(0, 0)

    val advanceTimeBy = arrayOf(0.minutes, 1.minutes, 2.minutes)
    val expectDismissed = arrayOf(false, false, true)
    for (i in advanceTimeBy.indices) {
      this.advanceTimeBy(advanceTimeBy[i].inWholeMilliseconds)
      verify(exactly = if (expectDismissed[i]) 1 else 0) {
        playbackServiceControllerMock.stopAlarm()
        uiControllerMock.dismiss()
      }

      shadowNotificationManager.activeNotifications
        .filter {
          (expectDismissed[i] && it.id == MissedAlarmNotifier.notificationId(1)) ||
            it.id == AlarmRingerService.notificationId(1)
        }
        .also { assertTrue(it.isNotEmpty()) }
    }
  }

  @Test
  fun snooze() {
    coEvery { alarmRepositoryMock.get(1) } returns buildAlarm(null, true)
    val context = ApplicationProvider.getApplicationContext<Context>()
    val serviceController = Robolectric.buildService(
      AlarmRingerService::class.java,
      AlarmRingerService.buildSnoozeIntent(context, 1),
    ).create()

    serviceController.startCommand(0, 0)
    coVerify(exactly = 1, timeout = 5000) {
      playbackServiceControllerMock.stopAlarm()
      uiControllerMock.dismiss()
      alarmRepositoryMock.snooze(1)
    }

    shadowNotificationManager.activeNotifications
      .filter { it.id == AlarmRingerService.notificationId(1) }
      .also { assertTrue(it.isEmpty()) }
  }

  @Test
  fun dismiss() {
    coEvery { alarmRepositoryMock.get(1) } returns buildAlarm(null, true)
    val context = ApplicationProvider.getApplicationContext<Context>()
    val serviceController = Robolectric.buildService(
      AlarmRingerService::class.java,
      AlarmRingerService.buildDismissIntent(context, 1),
    ).create()

    serviceController.startCommand(0, 0)
    coVerify(exactly = 1, timeout = 5000) {
      playbackServiceControllerMock.stopAlarm()
      uiControllerMock.dismiss()
    }
    coVerify(exactly = 0) { alarmRepositoryMock.snooze(any()) }

    shadowNotificationManager.activeNotifications
      .filter { it.id == AlarmRingerService.notificationId(1) }
      .also { assertTrue(it.isEmpty()) }
  }

  private fun buildAlarm(preset: Preset?, vibrate: Boolean): Alarm {
    return Alarm(
      id = 1,
      label = "test-label",
      isEnabled = true,
      minuteOfDay = 0,
      weeklySchedule = 0,
      preset = preset,
      vibrate = vibrate,
    )
  }
}
