package com.nordinary.hush.activity

import android.app.Activity
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ActivityScenario.launchActivityForResult
import androidx.test.core.app.ApplicationProvider
import com.nordinary.hush.R
import com.nordinary.hush.di.AlarmRingerModule
import com.nordinary.hush.service.AlarmRingerService
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.UninstallModules
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@HiltAndroidTest
@UninstallModules(AlarmRingerModule::class)
class AlarmRingerActivityTest {

  @get:Rule(order = 0)
  val hiltRule = HiltAndroidRule(this)

  @get:Rule(order = 1)
  val composeRule = createEmptyComposeRule()

  @BindValue
  internal lateinit var serviceController: AlarmRingerActivity.ServiceController

  @BindValue
  internal lateinit var uiController: AlarmRingerService.UiController

  private lateinit var activityScenario: ActivityScenario<AlarmRingerActivity>

  @Before
  fun setup() {
    serviceController = mockk()
    uiController = mockk()
    activityScenario = launchActivityForResult(
      AlarmRingerActivity.buildIntent(
        context = ApplicationProvider.getApplicationContext(),
        alarmId = ALARM_ID,
        alarmLabel = ALARM_LABEL,
        alarmTriggerTime = ALARM_TRIGGER_TIME,
      ),
    )
  }

  @Test
  fun alarmTriggerTimeAndLabel() {
    composeRule.onNodeWithText(ALARM_LABEL).assertIsDisplayed()
    composeRule.onNodeWithText(ALARM_TRIGGER_TIME).assertIsDisplayed()
  }

  @Test
  fun dismiss() {
    every { serviceController.dismiss(any()) } returns Unit
    composeRule.onNodeWithText(string(R.string.dismiss)).performClick()

    verify(exactly = 1, timeout = 5000L) { serviceController.dismiss(ALARM_ID) }
  }

  @Test
  fun snooze() {
    every { serviceController.snooze(any()) } returns Unit
    composeRule.onNodeWithText(string(R.string.snooze)).performClick()

    verify(exactly = 1, timeout = 5000L) { serviceController.snooze(ALARM_ID) }
  }

  @Test
  fun snooze_afterAnotherAlarmRings() {
    every { serviceController.snooze(any()) } returns Unit
    AlarmRingerActivity.update(ApplicationProvider.getApplicationContext(), 2, "second", "Sunday, 01:05 PM")
    composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText("second").fetchSemanticsNodes().isNotEmpty() }
    composeRule.onNodeWithText("Sunday, 01:05 PM").assertIsDisplayed()
    composeRule.onNodeWithText(string(R.string.snooze)).performClick()

    verify(exactly = 1, timeout = 5000L) { serviceController.snooze(2) }
  }

  @Test
  fun dismissActivity() {
    AlarmRingerActivity.dismiss(ApplicationProvider.getApplicationContext())
    Assert.assertEquals(Activity.RESULT_CANCELED, activityScenario.result?.resultCode)
  }

  private fun string(resId: Int): String = ApplicationProvider.getApplicationContext<Context>().getString(resId)

  companion object {
    private const val ALARM_ID = 1
    private const val ALARM_LABEL = "test_alarm_label"
    private const val ALARM_TRIGGER_TIME = "Sunday, 01:00 PM"
  }
}
