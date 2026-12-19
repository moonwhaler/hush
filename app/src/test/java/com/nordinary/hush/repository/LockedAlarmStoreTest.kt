package com.nordinary.hush.repository

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.content.getSystemService
import androidx.test.core.app.ApplicationProvider
import com.google.gson.Gson
import com.nordinary.hush.models.Alarm
import com.nordinary.hush.models.LockedAlarms
import com.nordinary.hush.models.Preset
import com.nordinary.hush.service.MissedAlarmNotifier
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAlarmManager
import java.util.Calendar
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

@RunWith(RobolectricTestRunner::class)
class LockedAlarmStoreTest {

  private val context = ApplicationProvider.getApplicationContext<Context>()
  private val prefs = context.createDeviceProtectedStorageContext()
    .getSharedPreferences("locked_alarms", Context.MODE_PRIVATE)

  private val gson = Gson()
  private val alarmManager = requireNotNull(context.getSystemService<AlarmManager>())
  private val missedAlarmNotifier = mockk<MissedAlarmNotifier>(relaxed = true)
  private val settings = SettingsRepository.AlarmSettings(
    ringerMaxMinutes = 10,
    snoozeMinutes = 5,
    volumeRampMinutes = 1,
  )
  private lateinit var store: LockedAlarmStore

  @Before
  fun setUp() {
    val intents = mockk<AlarmScheduler.PendingIntentBuilder> {
      every { buildShowIntent(any()) } answers { pendingIntent(firstArg()) }
      every { buildTriggerIntent(any()) } answers { pendingIntent(firstArg()) }
    }
    store = LockedAlarmStore(context, gson, AlarmScheduler(alarmManager, intents), missedAlarmNotifier)
    Settings.Global.putInt(context.contentResolver, Settings.Global.BOOT_COUNT, 1)
    ShadowAlarmManager.setCanScheduleExactAlarms(true)
  }

  @Test
  fun store_keepsOnlyWhatARingNeeds() {
    val mix = Preset("Secret", sortedMapOf("noise.pink" to 0.5F, "user.1" to 1F), sortedMapOf("noise.pink" to 80))
    val recordings = Preset("Recordings", sortedMapOf("user.1" to 1F))
    store.store(
      listOf(alarm(1, 60, preset = mix), alarm(2, 60, preset = recordings), alarm(3, 60, isOn = false)),
      settings,
    )

    assertEquals(listOf(1, 2), store.read().alarms.map { it.id })
    val preset = requireNotNull(store.get(1)?.preset)
    assertEquals(mapOf("noise.pink" to 0.5F), preset.soundStates)
    assertEquals(mapOf("noise.pink" to 80), preset.soundSpeeds)
    assertNull(store.get(2)?.preset)
    val json = prefs.all.values.joinToString()
    assertFalse(json.contains("Secret") || json.contains("user.1"))
  }

  @Test
  fun onRing_andSnooze_areChanges() {
    store.store(listOf(alarm(1, 60)), settings)
    store.onRing(1)
    assertFalse(store.changes().single().isEnabled)
    assertTrue(scheduled().isEmpty())

    store.snooze(1)
    val change = store.changes().single()
    val remaining = requireNotNull(change.snoozedUntilMillis) - System.currentTimeMillis()
    assertTrue(remaining in 4.minutes.inWholeMilliseconds..5.minutes.inWholeMilliseconds)
    assertEquals(listOf(change.snoozedUntilMillis), scheduled())

    store.store(listOf(alarm(1, 60)), settings)
    assertEquals(listOf(change), store.read().alarms)

    store.clearChanges(listOf(change))
    assertTrue(store.changes().isEmpty())
    store.store(listOf(alarm(1, 60)), settings)
    assertTrue(store.read().alarms.single().isEnabled)
  }

  @Test
  fun aRecentlyMissedAlarmRingsAfterTheStart() {
    val upcoming = alarm(3, minuteOfDay(ago = (-2).hours))
    store.store(listOf(alarm(1, minuteOfDay(5.minutes)), alarm(2, minuteOfDay(8.minutes)), upcoming), settings)
    restart(offFor = 20.minutes)
    store.rescheduleAll()

    val late = store.read().alarms.first { it.id == 1 }
    assertFalse(late.isEnabled)
    assertTrue(scheduled().contains(late.snoozedUntilMillis))
    verify(exactly = 1) { missedAlarmNotifier.notify(2, any()) }
    verify(exactly = 0) { missedAlarmNotifier.notify(1, any()) }
    assertFalse(store.read().alarms.first { it.id == 3 }.isChanged)

    store.onRing(1)
    assertNull(store.read().alarms.first { it.id == 1 }.snoozedUntilMillis)
  }

  @Test
  fun anAlarmMissedLongAgoOnlyNotifies() {
    val minute = minuteOfDay(2.hours)
    store.store(listOf(alarm(1, minute), alarm(2, minute, days = 0b1111111)), settings)
    restart(offFor = 3.days)
    store.rescheduleAll()

    verify(exactly = 1) {
      missedAlarmNotifier.notify(1, match { System.currentTimeMillis() - it > 2.days.inWholeMilliseconds })
      missedAlarmNotifier.notify(2, match { System.currentTimeMillis() - it < 1.days.inWholeMilliseconds })
    }
    val (once, daily) = store.read().alarms
    assertFalse(once.isEnabled)
    assertTrue(daily.isEnabled)
    assertEquals(1, scheduled().size)
  }

  @Test
  fun aSnoozeThatEndedWhileOffRings() {
    val alarm = alarm(1, 60, isOn = false).copy(
      snoozedUntilMillis =
      System.currentTimeMillis() - 1.minutes.inWholeMilliseconds,
    )
    store.store(listOf(alarm), settings)
    restart(offFor = 5.minutes)
    store.rescheduleAll()
    assertEquals(listOf(store.read().alarms.single().snoozedUntilMillis), scheduled())
    assertTrue(requireNotNull(scheduled().single()) > requireNotNull(alarm.snoozedUntilMillis))
  }

  @Test
  fun missedAlarmsAreHandledOncePerStart() {
    store.store(listOf(alarm(1, minuteOfDay(2.hours))), settings)
    rewind(3.hours)
    store.rescheduleAll()
    verify(exactly = 0) { missedAlarmNotifier.notify(any(), any()) }

    restart(offFor = 3.hours)
    repeat(2) { store.rescheduleAll() }
    verify(exactly = 1) { missedAlarmNotifier.notify(1, any()) }
  }

  /** Starts the phone again after the copy was saved [offFor] ago. */
  private fun restart(offFor: Duration) {
    rewind(offFor)
    val bootCount = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT)
    Settings.Global.putInt(context.contentResolver, Settings.Global.BOOT_COUNT, bootCount + 1)
  }

  private fun rewind(duration: Duration) {
    val copy = gson.fromJson(prefs.getString("alarms", null), LockedAlarms::class.java)
    val savedAt = System.currentTimeMillis() - duration.inWholeMilliseconds
    prefs.edit().putString("alarms", gson.toJson(copy.copy(savedAtMillis = savedAt))).commit()
  }

  private fun scheduled(): List<Long?> = shadowOf(alarmManager).scheduledAlarms.map { it.triggerAtMs }

  private fun minuteOfDay(ago: Duration): Int {
    val calendar = Calendar.getInstance()
    calendar.timeInMillis -= ago.inWholeMilliseconds
    return calendar.get(Calendar.HOUR_OF_DAY) * 60 + calendar.get(Calendar.MINUTE)
  }

  private fun pendingIntent(alarm: Alarm): PendingIntent =
    PendingIntent.getBroadcast(context, alarm.id, Intent("test"), PendingIntent.FLAG_IMMUTABLE)

  private fun alarm(id: Int, minuteOfDay: Int, isOn: Boolean = true, days: Int = 0, preset: Preset? = null) = Alarm(
    id = id,
    label = "label",
    isEnabled = isOn,
    minuteOfDay = minuteOfDay,
    weeklySchedule = days,
    preset = preset,
    vibrate = true,
  )
}
