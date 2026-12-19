package com.nordinary.hush

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import com.nordinary.hush.backup.AutoBackup
import com.nordinary.hush.backup.BackupRestorer
import com.nordinary.hush.ext.isUserUnlocked
import com.nordinary.hush.receiver.AlarmInitReceiver
import com.nordinary.hush.repository.AlarmRepository
import com.nordinary.hush.useraudio.deleteOldUserSoundSources
import dagger.Lazy
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class HushApplication : Application() {

  // Lazy, because an alarm can start the app before the first unlock, when the user's storage is out of reach.
  @Inject
  lateinit var autoBackup: Lazy<AutoBackup>

  @Inject
  lateinit var alarmRepository: Lazy<AlarmRepository>

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  private var started = false

  private val unlockReceiver = object : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = start()
  }

  override fun onCreate() {
    super.onCreate()
    ContextCompat.registerReceiver(
      this,
      unlockReceiver,
      IntentFilter(Intent.ACTION_USER_UNLOCKED),
      ContextCompat.RECEIVER_NOT_EXPORTED,
    )
    if (isUserUnlocked) start()
  }

  private fun start() {
    if (started) return
    started = true
    unregisterReceiver(unlockReceiver)
    Intent(this, AlarmInitReceiver::class.java)
      .setAction(AlarmInitReceiver.ACTION_INIT)
      .also { sendBroadcast(it) }

    autoBackup.get().ensureScheduled()
    scope.launch { alarmRepository.get().keepLockedCopy() }
    scope.launch(Dispatchers.IO) {
      BackupRestorer.deleteStaging(this@HushApplication)
      deleteOldUserSoundSources(this@HushApplication)
    }
  }
}
