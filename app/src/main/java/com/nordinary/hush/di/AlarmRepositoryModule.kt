package com.nordinary.hush.di

import com.nordinary.hush.data.AppDatabase
import com.nordinary.hush.repository.AlarmRepository
import com.nordinary.hush.repository.AlarmScheduler
import com.nordinary.hush.repository.LockedAlarmStore
import com.nordinary.hush.repository.PresetRepository
import com.nordinary.hush.repository.SettingsRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AlarmRepositoryModule {

  @Provides
  @Singleton
  fun alarmRepository(
    scheduler: AlarmScheduler,
    presetRepository: PresetRepository,
    settingsRepository: SettingsRepository,
    appDb: AppDatabase,
    lockedAlarms: LockedAlarmStore,
  ): AlarmRepository = AlarmRepository(scheduler, presetRepository, settingsRepository, appDb, lockedAlarms)
}
