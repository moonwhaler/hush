package com.nordinary.hush.activity

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nordinary.hush.ext.isUserUnlocked
import com.nordinary.hush.repository.SettingsRepository
import com.nordinary.hush.ui.alarms.AlarmRinger
import com.nordinary.hush.ui.theme.Appearance
import com.nordinary.hush.ui.theme.HushTheme
import dagger.Lazy
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class AlarmRingerActivity : ComponentActivity() {

  @set:Inject
  internal lateinit var serviceController: ServiceController

  @set:Inject
  internal lateinit var settingsRepository: Lazy<SettingsRepository>

  private var alarmIntent by mutableStateOf(Intent())

  private val serviceBroadcastReceiver = object : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
      when (intent.action) {
        ACTION_UPDATE -> showAlarm(intent)
        ACTION_DISMISS -> finish()
      }
    }
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    enableEdgeToEdge()
    super.onCreate(savedInstanceState)
    alarmIntent = intent
    ContextCompat.registerReceiver(
      this,
      serviceBroadcastReceiver,
      IntentFilter(ACTION_DISMISS).apply { addAction(ACTION_UPDATE) },
      ContextCompat.RECEIVER_NOT_EXPORTED,
    )
    showWhenLocked()
    onBackPressedDispatcher.addCallback(this) { } // the ringer closes only through snooze or dismiss
    setContent {
      HushTheme(if (isUserUnlocked) userAppearance() else Appearance()) {
        val alarmId = alarmIntent.getIntExtra(EXTRA_ALARM_ID, -1)
        AlarmRinger(
          time = alarmIntent.getStringExtra(EXTRA_ALARM_TRIGGER_TIME) ?: "",
          label = alarmIntent.getStringExtra(EXTRA_ALARM_LABEL),
          onSnooze = { serviceController.snooze(alarmId) },
          onDismiss = { serviceController.dismiss(alarmId) },
        )
      }
    }
  }

  @Composable
  private fun userAppearance(): Appearance {
    val settings = settingsRepository.get()
    val appearanceFlow = remember { settings.appearanceFlow() }
    return appearanceFlow.collectAsStateWithLifecycle(settings.appearance()).value
  }

  override fun onDestroy() {
    unregisterReceiver(serviceBroadcastReceiver)
    super.onDestroy()
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    showAlarm(intent)
  }

  private fun showAlarm(intent: Intent) {
    setIntent(intent)
    alarmIntent = intent
  }

  override fun onResume() {
    super.onResume()
    window.attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
    WindowCompat.getInsetsController(window, window.decorView).apply {
      systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
      hide(WindowInsetsCompat.Type.systemBars())
    }
  }

  private fun showWhenLocked() {
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    setShowWhenLocked(true)
    setTurnScreenOn(true)
  }

  companion object {
    private const val ACTION_DISMISS = "dismiss"
    private const val ACTION_UPDATE = "update"
    private const val EXTRA_ALARM_ID = "alarmId"
    private const val EXTRA_ALARM_LABEL = "alarmLabel"
    private const val EXTRA_ALARM_TRIGGER_TIME = "alarmTriggerTime"

    fun buildIntent(
      context: Context,
      alarmId: Int,
      alarmLabel: String?,
      alarmTriggerTime: String,
    ): Intent {
      return Intent(context, AlarmRingerActivity::class.java)
        .putExtra(EXTRA_ALARM_ID, alarmId)
        .putExtra(EXTRA_ALARM_LABEL, alarmLabel)
        .putExtra(EXTRA_ALARM_TRIGGER_TIME, alarmTriggerTime)
    }

    /**
     * Changes an open ringer screen to the given alarm.
     */
    fun update(context: Context, alarmId: Int, alarmLabel: String?, alarmTriggerTime: String) {
      Intent(ACTION_UPDATE)
        .setPackage(context.packageName)
        .putExtras(buildIntent(context, alarmId, alarmLabel, alarmTriggerTime))
        .also { context.sendBroadcast(it) }
    }

    fun dismiss(context: Context) {
      Intent(ACTION_DISMISS)
        .setPackage(context.packageName)
        .also { context.sendBroadcast(it) }
    }
  }

  interface ServiceController {
    fun dismiss(alarmId: Int)
    fun snooze(alarmId: Int)
  }
}
