package com.nordinary.hush.ui.alarms

import android.Manifest
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.rule.GrantPermissionRule
import com.nordinary.hush.R
import com.nordinary.hush.models.Alarm
import com.nordinary.hush.repository.AlarmRepository
import com.nordinary.hush.repository.SettingsRepository.HomeTab
import com.nordinary.hush.testing.FakePlayback
import com.nordinary.hush.testing.clearSettings
import com.nordinary.hush.testing.launchHome
import com.nordinary.hush.testing.string
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import javax.inject.Inject

@HiltAndroidTest
class AlarmsTabTest {

  @get:Rule(order = 0)
  val hiltRule = HiltAndroidRule(this)

  @get:Rule(order = 1)
  val composeRule = createEmptyComposeRule()

  private val playback = FakePlayback()

  @BindValue
  @JvmField
  val controller = playback.controller

  @get:Rule(order = 2)
  val notifications: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)

  @Inject
  lateinit var alarmRepository: AlarmRepository

  @Before
  fun setUp() {
    clearSettings()
    hiltRule.inject()
  }

  @After
  fun tearDown() = runBlocking {
    alarms().forEach { alarmRepository.delete(it) }
    clearSettings()
  }

  @Test
  fun addingAnAlarmSavesIt() {
    launchHome(HomeTab.ALARMS).use {
      composeRule.onNode(hasContentDescription(string(R.string.add_alarm)) and hasClickAction()).performClick()
      composeRule.onNodeWithText(string(R.string.okay)).performClick()
      composeRule.waitUntil(5000) { alarms().size == 1 }
    }
  }

  @Test
  fun theTimeCanBeTyped() {
    launchHome(HomeTab.ALARMS).use {
      composeRule.onNode(hasContentDescription(string(R.string.add_alarm)) and hasClickAction()).performClick()
      composeRule.onNode(hasContentDescription("text input", substring = true, ignoreCase = true)).performClick()
      val fields = composeRule.onAllNodes(hasSetTextAction())
      fields[0].performTextReplacement("6")
      fields[1].performTextReplacement("45")
      composeRule.onNodeWithText(string(R.string.okay)).performClick()
      composeRule.waitUntil(5000) { alarms().isNotEmpty() }
      assertEquals(6 * 60 + 45, alarms().single().minuteOfDay % (12 * 60))
    }
  }

  @Test
  fun switchAndLabelChangeTheAlarm() {
    val id = runBlocking {
      alarmRepository.save(
        Alarm(
          id = 0,
          label = null,
          isEnabled = true,
          minuteOfDay = 8 * 60,
          weeklySchedule = 0,
          preset = null,
          vibrate = true,
        ),
      )
    }

    launchHome(HomeTab.ALARMS).use {
      composeRule.onNode(isToggleable()).performClick()
      composeRule.waitUntil(5000) { alarm(id)?.isEnabled == false }

      // the middle of the card is its time, which opens the time picker
      composeRule.onNodeWithContentDescription(string(R.string.show_details))
        .performTouchInput { click(percentOffset(0.5F, 0.85F)) }
      composeRule.onNodeWithText(string(R.string.add_label)).performClick()
      composeRule.onNode(hasSetTextAction()).performTextInput("Gym")
      composeRule.onNodeWithText(string(R.string.save)).performClick()
      composeRule.waitUntil(5000) { alarm(id)?.label == "Gym" }
    }
  }

  @Test
  fun switchingOffEndsTheSnooze() {
    val id = runBlocking {
      val id = alarmRepository.save(
        Alarm(
          id = 0,
          label = null,
          isEnabled = false,
          minuteOfDay = 8 * 60,
          weeklySchedule = 0,
          preset = null,
          vibrate = true,
        ),
      )
      alarmRepository.snooze(id)
      id
    }

    launchHome(HomeTab.ALARMS).use {
      val snoozed = string(R.string.alarm_snoozed_until, "")
      composeRule.onNodeWithText(snoozed, substring = true).assertExists()
      composeRule.onNode(isToggleable()).assertIsOn().performClick()
      composeRule.waitUntil(5000) { alarm(id)?.snoozedUntilMillis == null }
      composeRule.onNodeWithText(string(R.string.not_scheduled), substring = true).assertExists()
      composeRule.onNode(isToggleable()).assertIsOff()
    }
  }

  private fun alarms() = runBlocking { alarmRepository.listFlow().first() }

  private fun alarm(id: Int) = runBlocking { alarmRepository.get(id) }
}
