package com.nordinary.hush.activity

import android.content.Intent
import android.os.Bundle
import android.provider.AlarmClock
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.nordinary.hush.R
import com.nordinary.hush.models.Alarm
import com.nordinary.hush.repository.AlarmRepository
import com.nordinary.hush.repository.SettingsRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import java.util.Calendar
import javax.inject.Inject

@AndroidEntryPoint
class SetAlarmHandlerActivity : ComponentActivity() {

  @set:Inject
  internal lateinit var alarmRepository: AlarmRepository

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    if (intent?.action != AlarmClock.ACTION_SET_ALARM) {
      finish()
      return
    }

    lifecycleScope.launch {
      val alarm = buildAlarmFromIntent()
      if (alarm == null) {
        startAlarmsFragment(null)
      } else {
        val savedId = alarmRepository.save(alarm)
        if (!intent.getBooleanExtra(AlarmClock.EXTRA_SKIP_UI, false)) {
          startAlarmsFragment(savedId)
        }
      }

      finish()
    }
  }

  private fun startAlarmsFragment(alarmId: Int?) {
    startActivity(MainActivity.intent(this, SettingsRepository.HomeTab.ALARMS, alarmId))
  }

  private fun buildAlarmFromIntent(): Alarm? {
    if (!intent.hasExtra(AlarmClock.EXTRA_HOUR) || !intent.hasExtra(AlarmClock.EXTRA_MINUTES)) {
      return null
    }

    val hours = intent.getIntExtra(AlarmClock.EXTRA_HOUR, 0)
    val minutes = intent.getIntExtra(AlarmClock.EXTRA_MINUTES, 0)
    val days = intent.getIntegerArrayListExtra(AlarmClock.EXTRA_DAYS).orEmpty()
    if (hours !in 0..23 || minutes !in 0..59 || days.any { it !in Calendar.SUNDAY..Calendar.SATURDAY }) {
      return null
    }

    return Alarm(
      id = 0,
      label = intent.getStringExtra(AlarmClock.EXTRA_MESSAGE),
      isEnabled = alarmRepository.canScheduleAlarms(),
      minuteOfDay = hours * 60 + minutes,
      weeklySchedule = days.fold(0) { schedule, day -> schedule or (1 shl (day - 1)) },
      preset = null,
      vibrate = intent.getBooleanExtra(AlarmClock.EXTRA_VIBRATE, true),
    )
  }
}
