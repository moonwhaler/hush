package com.nordinary.hush.di

import com.nordinary.hush.bluetooth.PairedAudioDevices
import com.nordinary.hush.bluetooth.SystemPairedAudioDevices
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
interface BluetoothModule {

  @Binds
  fun pairedAudioDevices(devices: SystemPairedAudioDevices): PairedAudioDevices
}
