package com.nordinary.hush.activity

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import androidx.test.core.app.ActivityScenario.launch
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.intent.Intents
import androidx.test.espresso.intent.matcher.IntentMatchers.*
import com.nordinary.hush.di.AlarmRepositoryModule
import com.nordinary.hush.models.Alarm
import com.nordinary.hush.repository.AlarmRepository
import com.nordinary.hush.repository.SettingsRepository.HomeTab
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.UninstallModules
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import org.hamcrest.Matchers.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.*
import kotlin.random.Random

@HiltAndroidTest
@UninstallModules(AlarmRepositoryModule::class)
class SetAlarmHandlerActivityTest {

  @get:Rule
  val hiltRule = HiltAndroidRule(this)

  @BindValue
  internal lateinit var alarmRepositoryMock: AlarmRepository

  @Before
  fun setUp() {
    alarmRepositoryMock = mockk(relaxed = true)
    every { alarmRepositoryMock.canScheduleAlarms() } returns true
  }

  @Test
  fun setAlarmIntent() {
    data class TestCase(
      val setAlarmIntent: Intent,
      val expectedAlarm: Alarm?,
      val shouldOpenAlarms: Boolean,
    )

    val context = ApplicationProvider.getApplicationContext<Context>()
    arrayOf(
      TestCase(
        setAlarmIntent = Intent(context, SetAlarmHandlerActivity::class.java),
        expectedAlarm = null,
        shouldOpenAlarms = false,
      ),
      TestCase(
        setAlarmIntent = buildSetAlarmIntent(hour = null, minute = null),
        expectedAlarm = null,
        shouldOpenAlarms = true,
      ),
      TestCase(
        setAlarmIntent = buildSetAlarmIntent(hour = 30, minute = 0),
        expectedAlarm = null,
        shouldOpenAlarms = true,
      ),
      TestCase(
        setAlarmIntent = buildSetAlarmIntent(hour = 1, minute = 10, days = arrayListOf(8)),
        expectedAlarm = null,
        shouldOpenAlarms = true,
      ),
      TestCase(
        setAlarmIntent = buildSetAlarmIntent(hour = 1, minute = 10),
        expectedAlarm = buildAlarm(minuteOfDay = 70),
        shouldOpenAlarms = true,
      ),
      TestCase(
        setAlarmIntent = buildSetAlarmIntent(
          hour = 2,
          minute = 20,
          days = arrayListOf(
            Calendar.SUNDAY,
            Calendar.TUESDAY,
            Calendar.THURSDAY,
            Calendar.SATURDAY,
          ),
          vibrate = false,
          message = "test-label",
        ),
        expectedAlarm = buildAlarm(
          minuteOfDay = 140,
          weeklySchedule = 0b1010101,
          label = "test-label",
          vibrate = false,
        ),
        shouldOpenAlarms = true,
      ),
      TestCase(
        setAlarmIntent = buildSetAlarmIntent(hour = 4, minute = 0)
          .putExtra(AlarmClock.EXTRA_SKIP_UI, true),
        expectedAlarm = buildAlarm(minuteOfDay = 240),
        shouldOpenAlarms = false,
      ),
    ).forEach { testCase ->
      try {
        Intents.init()
        val savedAlarmId = Random.nextInt()
        coEvery { alarmRepositoryMock.save(any()) } returns savedAlarmId
        launch<SetAlarmHandlerActivity>(testCase.setAlarmIntent).use {
          coVerify(exactly = if (testCase.expectedAlarm != null) 1 else 0, timeout = 5000) {
            alarmRepositoryMock.save(
              withArg { actual ->
                assertEquals(testCase.expectedAlarm, actual)
              },
            )
          }

          Intents.intended(
            allOf(
              hasComponent(ComponentName(context, MainActivity::class.java)),
              hasExtra(MainActivity.EXTRA_TAB, HomeTab.ALARMS.name),
              if (testCase.expectedAlarm != null) {
                hasExtra(MainActivity.EXTRA_ALARM_ID, savedAlarmId)
              } else {
                not(hasExtraWithKey(MainActivity.EXTRA_ALARM_ID))
              },
            ),
            Intents.times(if (testCase.shouldOpenAlarms) 1 else 0),
          )
        }
      } finally {
        Intents.release()
        clearMocks(alarmRepositoryMock, answers = false)
      }
    }
  }

  private fun buildSetAlarmIntent(
    hour: Int?,
    minute: Int?,
    days: ArrayList<Int>? = null,
    message: String? = null,
    vibrate: Boolean? = null,
  ): Intent {
    return Intent(ApplicationProvider.getApplicationContext(), SetAlarmHandlerActivity::class.java)
      .setAction(AlarmClock.ACTION_SET_ALARM)
      .apply { if (hour != null) putExtra(AlarmClock.EXTRA_HOUR, hour) }
      .apply { if (minute != null) putExtra(AlarmClock.EXTRA_MINUTES, minute) }
      .apply { if (days != null) putExtra(AlarmClock.EXTRA_DAYS, days) }
      .apply { if (vibrate != null) putExtra(AlarmClock.EXTRA_VIBRATE, vibrate) }
      .apply { if (message != null) putExtra(AlarmClock.EXTRA_MESSAGE, message) }
  }

  private fun buildAlarm(
    minuteOfDay: Int,
    weeklySchedule: Int = 0,
    label: String? = null,
    vibrate: Boolean = true,
  ): Alarm {
    return Alarm(
      id = 0,
      label = label,
      isEnabled = true,
      minuteOfDay = minuteOfDay,
      weeklySchedule = weeklySchedule,
      preset = null,
      vibrate = vibrate,
    )
  }
}
