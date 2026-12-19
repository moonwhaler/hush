package com.nordinary.hush.receiver

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.os.UserManager
import androidx.test.core.app.ApplicationProvider
import com.nordinary.hush.di.AlarmRepositoryModule
import com.nordinary.hush.repository.AlarmRepository
import com.nordinary.hush.repository.LockedAlarmStore
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.UninstallModules
import io.mockk.called
import io.mockk.clearMocks
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@HiltAndroidTest
@UninstallModules(AlarmRepositoryModule::class)
@RunWith(RobolectricTestRunner::class)
class AlarmInitReceiverTest {

  @get:Rule
  val hiltRule = HiltAndroidRule(this)

  @BindValue
  internal lateinit var alarmRepositoryMock: AlarmRepository

  @BindValue
  internal lateinit var lockedAlarmsMock: LockedAlarmStore

  private lateinit var receiver: AlarmInitReceiver

  @Before
  fun setUp() {
    alarmRepositoryMock = mockk(relaxed = true)
    lockedAlarmsMock = mockk(relaxed = true)
    receiver = AlarmInitReceiver()
  }

  @Test
  fun onReceive() {
    mapOf(
      AlarmInitReceiver.ACTION_INIT to true,
      AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED to true,
      Intent.ACTION_LOCKED_BOOT_COMPLETED to true,
      Intent.ACTION_BOOT_COMPLETED to true,
      "android.intent.action.QUICKBOOT_POWERON" to true,
      Intent.ACTION_TIME_CHANGED to true,
      Intent.ACTION_TIMEZONE_CHANGED to true,
      "malformed-action" to false,
    ).forEach { (action, shouldUpdateAlarms) ->
      for (canScheduleAlarms in arrayOf(false, true)) {
        clearMocks(alarmRepositoryMock)
        every { alarmRepositoryMock.canScheduleAlarms() } returns canScheduleAlarms
        receiver.onReceive(ApplicationProvider.getApplicationContext(), Intent(action))

        coVerify(exactly = 1, timeout = 5000) {
          when {
            !shouldUpdateAlarms -> alarmRepositoryMock wasNot called
            canScheduleAlarms -> alarmRepositoryMock.rescheduleAll()
            else -> alarmRepositoryMock.disableAll()
          }
        }
      }
    }
  }

  @Test
  fun onReceive_beforeTheFirstUnlock() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    shadowOf(context.getSystemService(UserManager::class.java)).setUserUnlocked(false)
    receiver.onReceive(context, Intent(Intent.ACTION_LOCKED_BOOT_COMPLETED))
    verify(exactly = 1) { lockedAlarmsMock.rescheduleAll() }
    verify { alarmRepositoryMock wasNot called }
  }
}
