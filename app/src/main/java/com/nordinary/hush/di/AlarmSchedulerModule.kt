package com.nordinary.hush.di

import android.app.PendingIntent
import android.content.Context
import androidx.core.content.getSystemService
import com.nordinary.hush.activity.MainActivity
import com.nordinary.hush.models.Alarm
import com.nordinary.hush.repository.AlarmScheduler
import com.nordinary.hush.repository.SettingsRepository
import com.nordinary.hush.service.AlarmRingerService
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AlarmSchedulerModule {

  @Provides
  @Singleton
  fun alarmScheduler(@ApplicationContext context: Context): AlarmScheduler {
    val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    val piBuilder = object : AlarmScheduler.PendingIntentBuilder {
      override fun buildShowIntent(alarm: Alarm): PendingIntent {
        return MainActivity.intent(context, SettingsRepository.HomeTab.ALARMS, alarm.id)
          .let { PendingIntent.getActivity(context, alarm.id, it, piFlags) }
      }

      override fun buildTriggerIntent(alarm: Alarm): PendingIntent {
        return AlarmRingerService.buildRingIntent(context, alarm.id)
          .let { PendingIntent.getForegroundService(context, alarm.id, it, piFlags) }
      }
    }

    return AlarmScheduler(requireNotNull(context.getSystemService()), piBuilder)
  }
}
