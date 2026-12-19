package com.nordinary.hush.repository

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import androidx.core.content.getSystemService
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.nordinary.hush.data.AlarmDao
import com.nordinary.hush.data.AppDatabase
import com.nordinary.hush.data.models.AlarmDto
import com.nordinary.hush.models.Alarm
import com.nordinary.hush.models.Preset
import com.nordinary.hush.models.toLockedAlarm
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAlarmManager
import java.util.*
import kotlin.time.Duration.Companion.minutes

@RunWith(RobolectricTestRunner::class)
class AlarmRepositoryTest {

  private lateinit var presetRepositoryMock: PresetRepository
  private lateinit var settingsRepositoryMock: SettingsRepository
  private lateinit var pendingIntentBuilderMock: AlarmScheduler.PendingIntentBuilder
  private lateinit var lockedAlarmsMock: LockedAlarmStore
  private lateinit var alarmDaoMock: AlarmDao
  private lateinit var shadowAlarmManager: ShadowAlarmManager
  private lateinit var repository: AlarmRepository

  @Before
  fun setUp() {
    mockkStatic("androidx.room.RoomDatabaseKt")

    val context = ApplicationProvider.getApplicationContext<Context>()
    presetRepositoryMock = mockk(relaxed = true)
    settingsRepositoryMock = mockk(relaxed = true)
    pendingIntentBuilderMock = mockk(relaxed = true)
    alarmDaoMock = mockk(relaxed = true)
    lockedAlarmsMock = mockk(relaxed = true) {
      every { changes() } returns emptyList()
    }
    val appDb = mockk<AppDatabase> {
      every { alarms() } returns alarmDaoMock
      val transactionLambda = slot<suspend () -> Unit>()
      coEvery { withTransaction(capture(transactionLambda)) } coAnswers { transactionLambda.captured.invoke() }
    }

    val alarmManager = requireNotNull(context.getSystemService<AlarmManager>())
    shadowAlarmManager = shadowOf(alarmManager)
    repository = AlarmRepository(
      scheduler = AlarmScheduler(alarmManager, pendingIntentBuilderMock),
      presetRepository = presetRepositoryMock,
      settingsRepository = settingsRepositoryMock,
      appDb = appDb,
      lockedAlarms = lockedAlarmsMock,
    )
  }

  @After
  fun tearDown() {
    unmockkAll()
  }

  @Test
  fun saveAndDelete() = runTest {
    assertNull(shadowAlarmManager.peekNextScheduledAlarm())

    val triggerPendingIntent = mockk<PendingIntent>(relaxed = true)
    val showPendingIntent = mockk<PendingIntent>(relaxed = true)
    every { pendingIntentBuilderMock.buildTriggerIntent(match { it.id == 1 }) } returns triggerPendingIntent
    every { pendingIntentBuilderMock.buildShowIntent(match { it.id == 1 }) } returns showPendingIntent
    coEvery { alarmDaoMock.save(any()) } returns 1

    val savedId = repository.save(buildAlarm(id = 0, minuteOfDay = 120))
    assertEquals(1, savedId)
    coVerify(exactly = 1, timeout = 5000L) {
      alarmDaoMock.save(buildAlarmDto(id = 0, minuteOfDay = 120))
    }

    verify(atLeast = 1) {
      pendingIntentBuilderMock.buildTriggerIntent(withArg { assertEquals(savedId, it.id) })
      pendingIntentBuilderMock.buildShowIntent(withArg { assertEquals(savedId, it.id) })
    }

    var nextAlarm = shadowAlarmManager.peekNextScheduledAlarm()
    assertNotNull(nextAlarm)
    val calendar = Calendar.getInstance()
    calendar.timeInMillis = requireNotNull(nextAlarm).triggerAtMs
    assertEquals(2, calendar.get(Calendar.HOUR_OF_DAY))

    // should cancel and update the registered system alarm
    repository.save(buildAlarm(id = 1, minuteOfDay = 240))
    coVerify(exactly = 1, timeout = 5000L) {
      alarmDaoMock.save(buildAlarmDto(id = 1, minuteOfDay = 240))
    }

    assertEquals(1, shadowAlarmManager.scheduledAlarms.size)
    nextAlarm = shadowAlarmManager.peekNextScheduledAlarm()
    assertNotNull(nextAlarm)
    calendar.timeInMillis = requireNotNull(nextAlarm).triggerAtMs
    assertEquals(4, calendar.get(Calendar.HOUR_OF_DAY))

    repository.delete(buildAlarm(id = 1, minuteOfDay = 360))
    coVerify(exactly = 1, timeout = 5000L) { alarmDaoMock.deleteById(1) }
    assertNull(shadowAlarmManager.peekNextScheduledAlarm())
  }

  @Test
  fun get() = runTest {
    coEvery { alarmDaoMock.getById(1) } returns null
    assertNull(repository.get(1))

    val mockPreset = mockk<Preset>()
    coEvery { presetRepositoryMock.get(any()) } returns mockPreset
    coEvery { alarmDaoMock.getById(1) } returns buildAlarmDto(
      id = 1,
      minuteOfDay = 120,
      presetId = "test-preset-id",
    )

    assertEquals(buildAlarm(id = 1, minuteOfDay = 120, preset = mockPreset), repository.get(1))
  }

  @Test
  fun listFlow() = runTest {
    val presets = listOf(Preset("preset-1", sortedMapOf()), Preset("preset-2", sortedMapOf()))
    val input = listOf(
      buildAlarmDto(id = 1, minuteOfDay = 1, presetId = presets[0].id),
      buildAlarmDto(id = 2, minuteOfDay = 2, presetId = "deleted"),
      buildAlarmDto(id = 3, minuteOfDay = 3),
    )

    val output = input.map { dto ->
      buildAlarm(
        id = dto.id,
        minuteOfDay = dto.minuteOfDay,
        isEnabled = dto.isEnabled,
        preset = presets.find { it.id == dto.presetId },
      )
    }

    every { presetRepositoryMock.listFlow() } returns flowOf(presets)
    every { alarmDaoMock.listFlow() } returns flowOf(input)
    assertEquals(output, repository.listFlow().first())
  }

  @Test
  fun canScheduleAlarms() {
    val inputs = arrayOf(true, false)
    for (input in inputs) {
      ShadowAlarmManager.setCanScheduleExactAlarms(input)
      assertEquals(input, repository.canScheduleAlarms())
    }
  }

  @Test
  fun onRing_turnsOffAnAlarmWithoutWeekdays() = runTest {
    storeAlarm(buildAlarmDto(id = 1, minuteOfDay = 120))
    repository.rescheduleAll()
    repository.onRing(1)
    assertFalse(storedAlarm.isEnabled)
    assertNull(shadowAlarmManager.peekNextScheduledAlarm())
  }

  @Test
  fun onRing_schedulesTheNextDayOfAWeeklyAlarm() = runTest {
    storeAlarm(buildAlarmDto(id = 1, minuteOfDay = 360, weeklySchedule = 0b1111111, snoozedUntilMillis = 1))
    val before = buildAlarm(id = 1, minuteOfDay = 360, weeklySchedule = 0b1111111).getTriggerTimeMillis()
    repository.onRing(1)
    assertTrue(storedAlarm.isEnabled)
    assertNull(storedAlarm.snoozedUntilMillis)
    assertEquals(before, shadowAlarmManager.peekNextScheduledAlarm()?.triggerAtMs)
  }

  @Test
  fun onRing_leavesAnAlarmOffThatWasTurnedOff() = runTest {
    storeAlarm(buildAlarmDto(id = 1, minuteOfDay = 360, isEnabled = false, weeklySchedule = 0b1111111))
    repository.onRing(1)
    assertNull(shadowAlarmManager.peekNextScheduledAlarm())
  }

  @Test
  fun snooze_outlastsRescheduling() = runTest {
    every { settingsRepositoryMock.getAlarmSnoozeDuration() } returns 10.minutes
    for (weeklySchedule in listOf(0, 0b1111111)) {
      storeAlarm(buildAlarmDto(id = 1, minuteOfDay = 360, weeklySchedule = weeklySchedule))
      repository.onRing(1)
      val before = System.currentTimeMillis()
      repository.snooze(1)
      val snoozedUntil = requireNotNull(storedAlarm.snoozedUntilMillis)
      assertTrue(snoozedUntil - before in 10.minutes.inWholeMilliseconds..11.minutes.inWholeMilliseconds)

      repository.cancelAll()
      repository.rescheduleAll()
      assertEquals(snoozedUntil, shadowAlarmManager.scheduledAlarms.single().triggerAtMs)

      repository.onRing(1)
      assertNull(storedAlarm.snoozedUntilMillis)
      assertNotEquals(snoozedUntil, shadowAlarmManager.peekNextScheduledAlarm()?.triggerAtMs)
    }
  }

  @Test
  fun rescheduleAll_skipsASnoozeInThePast() = runTest {
    storeAlarm(buildAlarmDto(id = 1, minuteOfDay = 360, isEnabled = false, snoozedUntilMillis = 1))
    repository.rescheduleAll()
    assertNull(shadowAlarmManager.peekNextScheduledAlarm())
  }

  @Test
  fun save_endsTheSnoozeOnlyWithANewTimeOrSwitch() = runTest {
    val snoozedUntil = System.currentTimeMillis() + 10.minutes.inWholeMilliseconds
    val snoozed =
      buildAlarmDto(id = 1, minuteOfDay = 360, weeklySchedule = 0b1111111, snoozedUntilMillis = snoozedUntil)
    val alarm = buildAlarm(id = 1, minuteOfDay = 360, weeklySchedule = 0b1111111)
      .copy(snoozedUntilMillis = snoozedUntil)

    storeAlarm(snoozed)
    repository.save(alarm.copy(label = "label"))
    assertEquals(snoozedUntil, shadowAlarmManager.peekNextScheduledAlarm()?.triggerAtMs)

    repository.save(alarm.copy(isEnabled = false))
    assertNull(shadowAlarmManager.peekNextScheduledAlarm())

    storeAlarm(snoozed)
    repository.save(alarm.copy(minuteOfDay = 420))
    assertNull(storedAlarm.snoozedUntilMillis)
  }

  @Test
  fun save_withoutSnoozeEndsTheSnoozeOfAnAlarmThatIsOff() = runTest {
    val snoozedUntil = System.currentTimeMillis() + 10.minutes.inWholeMilliseconds
    storeAlarm(buildAlarmDto(id = 1, minuteOfDay = 360, isEnabled = false, snoozedUntilMillis = snoozedUntil))
    repository.save(buildAlarm(id = 1, minuteOfDay = 360, isEnabled = false))
    assertNull(storedAlarm.snoozedUntilMillis)
    assertNull(shadowAlarmManager.peekNextScheduledAlarm())
  }

  @Test
  fun rescheduleAll_ringsASnoozeThatJustEnded() = runTest {
    val snoozedUntil = System.currentTimeMillis() - 1000
    storeAlarm(buildAlarmDto(id = 1, minuteOfDay = 360, isEnabled = false, snoozedUntilMillis = snoozedUntil))
    repository.rescheduleAll()
    assertEquals(snoozedUntil, shadowAlarmManager.peekNextScheduledAlarm()?.triggerAtMs)
  }

  @Test
  fun keepLockedCopy_mergesBeforeItStores() = runTest {
    val snoozedUntil = System.currentTimeMillis() + 10.minutes.inWholeMilliseconds
    storeAlarm(buildAlarmDto(id = 1, minuteOfDay = 360))
    every { alarmDaoMock.listFlow() } answers { flowOf(listOf(storedAlarm)) }
    every { presetRepositoryMock.listFlow() } returns flowOf(emptyList())
    every { settingsRepositoryMock.alarmsFlow() } returns flowOf(SettingsRepository.AlarmSettings(10, 5, 1))
    val change = buildAlarm(id = 1, minuteOfDay = 360, isEnabled = false).toLockedAlarm()
      .copy(snoozedUntilMillis = snoozedUntil, isChanged = true)
    every { lockedAlarmsMock.changes() } returns listOf(change) andThen emptyList()

    repository.keepLockedCopy()
    assertFalse(storedAlarm.isEnabled)
    assertEquals(snoozedUntil, storedAlarm.snoozedUntilMillis)
    coVerifyOrder {
      alarmDaoMock.save(any())
      lockedAlarmsMock.clearChanges(listOf(change))
      lockedAlarmsMock.store(match { it.single().snoozedUntilMillis == snoozedUntil }, any())
    }
  }

  @Test
  fun rescheduleAllAndDisableAll() = runTest {
    val alarms = listOf(
      buildAlarmDto(id = 1, minuteOfDay = 120, isEnabled = true),
      buildAlarmDto(id = 2, minuteOfDay = 240, isEnabled = true),
      buildAlarmDto(id = 3, minuteOfDay = 360, isEnabled = true),
    )

    coEvery { alarmDaoMock.listScheduled() } returns alarms
    repository.rescheduleAll()
    assertEquals(alarms.size, shadowAlarmManager.scheduledAlarms.size)

    val calendar = Calendar.getInstance()
    assertEquals(
      alarms.map { it.minuteOfDay }.toSortedSet(),
      shadowAlarmManager.scheduledAlarms
        .map { alarm ->
          calendar.timeInMillis = alarm.triggerAtMs
          calendar.get(Calendar.HOUR_OF_DAY) * 60 + calendar.get(Calendar.MINUTE)
        }
        .toSortedSet(),
    )

    repository.disableAll()
    assertEquals(0, shadowAlarmManager.scheduledAlarms.size)
    alarms.forEach { alarm ->
      coVerify(exactly = 1, timeout = 5000L) { alarmDaoMock.save(alarm.copy(isEnabled = false)) }
    }
  }

  private lateinit var storedAlarm: AlarmDto

  /**
   * Makes the DAO mock hold [alarm] as its only row.
   */
  private fun storeAlarm(alarm: AlarmDto) {
    storedAlarm = alarm
    val intent = mockk<PendingIntent>(relaxed = true)
    every { pendingIntentBuilderMock.buildTriggerIntent(any()) } returns intent
    coEvery { alarmDaoMock.getById(alarm.id) } answers { storedAlarm }
    coEvery { alarmDaoMock.list() } answers { listOf(storedAlarm) }
    coEvery { alarmDaoMock.listScheduled() } answers { listOf(storedAlarm) }
    coEvery { alarmDaoMock.save(any()) } answers {
      storedAlarm = firstArg()
      storedAlarm.id.toLong()
    }
  }

  private fun buildAlarm(
    id: Int,
    minuteOfDay: Int,
    isEnabled: Boolean = true,
    weeklySchedule: Int = 0,
    preset: Preset? = null,
  ): Alarm {
    return Alarm(
      id = id,
      label = null,
      minuteOfDay = minuteOfDay,
      isEnabled = isEnabled,
      weeklySchedule = weeklySchedule,
      vibrate = true,
      preset = preset,
    )
  }

  private fun buildAlarmDto(
    id: Int,
    minuteOfDay: Int,
    isEnabled: Boolean = true,
    weeklySchedule: Int = 0,
    presetId: String? = null,
    snoozedUntilMillis: Long? = null,
  ): AlarmDto {
    return AlarmDto(
      id = id,
      label = null,
      minuteOfDay = minuteOfDay,
      isEnabled = isEnabled,
      weeklySchedule = weeklySchedule,
      vibrate = true,
      presetId = presetId,
      snoozedUntilMillis = snoozedUntilMillis,
    )
  }
}
