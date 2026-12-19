package com.nordinary.hush.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.annotation.StringRes
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.getSystemService
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.nordinary.hush.R
import com.nordinary.hush.engine.AudioFocusManager
import com.nordinary.hush.engine.SoundPlayerManager
import com.nordinary.hush.ext.isUserUnlocked
import com.nordinary.hush.models.Alarm
import com.nordinary.hush.models.Preset
import dagger.Lazy
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.lastOrNull
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@AndroidEntryPoint
class AlarmRingerService : LifecycleService(), AudioFocusManager.Listener {

  // Lazy, because the user's storage is out of reach before the first unlock.
  @set:Inject
  internal lateinit var unlockedAlarms: Lazy<UnlockedAlarmSource>

  @set:Inject
  internal lateinit var lockedAlarms: Lazy<LockedAlarmSource>

  @set:Inject
  internal lateinit var missedAlarmNotifier: MissedAlarmNotifier

  @set:Inject
  internal lateinit var uiController: UiController

  /** The source of the alarm that rings. It plays on when the phone is unlocked. */
  private var ringingSource: AlarmSource? = null
  private var defaultRingtonePlayer: MediaPlayer? = null
  private var ringtoneVolumeJob: Job? = null
  private var autoDismissJob: Job? = null

  private val notificationManager: NotificationManager by lazy { requireNotNull(getSystemService()) }
  private val vibrator: Vibrator by lazy {
    requireNotNull(getSystemService<VibratorManager>()).defaultVibrator
  }

  private val wakeLock: PowerManager.WakeLock by lazy {
    requireNotNull(getSystemService<PowerManager>())
      .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "hush:AlarmRingerService")
      .apply { setReferenceCounted(false) }
  }

  private val audioFocusManager: AudioFocusManager by lazy {
    AudioFocusManager(this).also {
      it.setAudioAttributes(SoundPlayerManager.ALARM_AUDIO_ATTRIBUTES)
      it.setListener(this)
    }
  }

  override fun onCreate() {
    super.onCreate()
    Log.d(LOG_TAG, "onCreate: init notification channels")
    createNotificationChannel(
      channelId = CHANNEL_ID_RINGER,
      importance = NotificationManager.IMPORTANCE_HIGH,
      nameResId = R.string.notification_channel_alarm_primary__name,
      descriptionResId = R.string.notification_channel_alarm_primary__description,
    )

    notificationManager.deleteNotificationChannel(CHANNEL_ID_PRIMING)
  }

  override fun onDestroy() {
    if (wakeLock.isHeld) wakeLock.release()
    super.onDestroy()
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    intent ?: return super.onStartCommand(null, flags, startId)
    Log.d(LOG_TAG, "onStartCommand: received new intent")
    val alarmId = intent.getIntExtra(EXTRA_ALARM_ID, -1)
    when (intent.action) {
      ACTION_RING -> {
        val source = currentSource()
        wakeLock.acquire((source.ringerMaxDuration + 15.seconds).inWholeMilliseconds)
        lifecycleScope.launch { startRinger(source, alarmId) }
      }

      ACTION_SNOOZE -> lifecycleScope.launch { dismiss(alarmId, isSnoozed = true) }

      ACTION_DISMISS -> lifecycleScope.launch { dismiss(alarmId, isSnoozed = false) }
    }

    return super.onStartCommand(intent, flags, startId)
  }

  override fun onAudioFocusGained() {
    defaultRingtonePlayer?.start()
  }

  override fun onAudioFocusLost(transient: Boolean) {
    defaultRingtonePlayer?.pause()
  }

  private fun createNotificationChannel(
    channelId: String,
    importance: Int,
    @StringRes nameResId: Int,
    @StringRes descriptionResId: Int,
  ) {
    NotificationChannel(channelId, getString(nameResId), importance)
      .apply {
        description = getString(descriptionResId)
        lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        setShowBadge(false)
        enableVibration(false)
        setSound(null, null)
      }
      .also { notificationManager.createNotificationChannel(it) }
  }

  @SuppressLint("ForegroundServiceType") // Lint reports the type as missing although the manifest declares it.
  private suspend fun startRinger(source: AlarmSource, alarmId: Int) {
    val alarm = source.get(alarmId)
    if (alarm == null) {
      Log.w(LOG_TAG, "startRinger: alarm [id=$alarmId] not found, stopping service")
      stopService()
      return
    }

    val ringTimeMillis = System.currentTimeMillis()
    val alarmTriggerTime = formatRingTime(this, ringTimeMillis)

    // The system opens the ringer screen only for a new notification, not for the update of one. The notification of an
    // alarm that still rings goes away with the new id, and its open screen changes to this alarm.
    startForeground(notificationId(alarmId), buildRingerNotification(alarm, alarmTriggerTime))
    uiController.update(alarm.id, alarm.label, alarmTriggerTime)
    vibrator.cancel()
    releaseDefaultRingtone()
    source.onRing(alarmId)

    val preset = source.mixOf(alarm)
    // Within a source, a mix replaces the one before it.
    if (preset == null || ringingSource != source) ringingSource?.stop()
    ringingSource = source
    val ramp = minOf(source.volumeRampDuration, source.ringerMaxDuration - 1.minutes)

    if (preset != null) {
      Log.d(LOG_TAG, "startRinger: starting preset: $preset")
      source.play(preset, ramp)
    } else {
      Log.d(LOG_TAG, "startRinger: starting default ringtone")
      if (!playDefaultRingtone(ramp)) source.play(FALLBACK_PRESET, ramp)
    }

    if (alarm.vibrate) {
      startVibrating()
    }

    autoDismissJob?.cancel()
    autoDismissJob = lifecycleScope.launch {
      Log.d(LOG_TAG, "startRinger: start delayed auto dismiss job")
      delay(source.ringerMaxDuration)
      missedAlarmNotifier.notify(alarm.id, ringTimeMillis)
      dismiss(alarm.id, isSnoozed = false)
    }
  }

  private fun startVibrating() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      VibrationAttributes.Builder()
        .setUsage(VibrationAttributes.USAGE_ALARM)
        .build()
        .also { vibrator.vibrate(VibrationEffect.createWaveform(DEFAULT_VIBRATION_PATTERN, 0), it) }
    } else {
      AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .build()
        .also {
          @Suppress("DEPRECATION")
          vibrator.vibrate(VibrationEffect.createWaveform(DEFAULT_VIBRATION_PATTERN, 0), it)
        }
    }
  }

  private fun buildRingerNotification(alarm: Alarm, alarmTriggerTime: String): Notification {
    return NotificationCompat.Builder(this, CHANNEL_ID_RINGER)
      .setSmallIcon(R.drawable.round_alarm_24)
      .setContentTitle(getString(R.string.alarm))
      .setContentText(alarmTriggerTime)
      .addAction(
        R.drawable.round_snooze_24,
        getString(R.string.snooze),
        buildPendingServiceIntent(buildSnoozeIntent(this, alarm.id), 0x61),
      )
      .addAction(
        R.drawable.round_close_24,
        getString(R.string.dismiss),
        buildPendingServiceIntent(buildDismissIntent(this, alarm.id), 0x62),
      )
      .setFullScreenIntent(
        uiController.buildShowIntent(alarm.id, alarm.label, alarmTriggerTime)
          .let { PendingIntent.getActivity(this, 0x63, it, PI_FLAGS) },
        true,
      )
      .setShowWhen(false)
      .setOngoing(true)
      .setPriority(NotificationCompat.PRIORITY_HIGH)
      .setCategory(NotificationCompat.CATEGORY_ALARM)
      .setSound(null)
      .setVibrate(null)
      .build()
  }

  private fun buildPendingServiceIntent(intent: Intent, requestCode: Int): PendingIntent {
    return PendingIntent.getService(this, requestCode, intent, PI_FLAGS)
  }

  private suspend fun dismiss(alarmId: Int, isSnoozed: Boolean) {
    Log.d(LOG_TAG, "dismiss: alarm [id=$alarmId], snoozed=$isSnoozed")
    if (isSnoozed) currentSource().snooze(alarmId)

    vibrator.cancel()
    (ringingSource ?: currentSource()).stop()
    ringingSource = null
    releaseDefaultRingtone()

    uiController.dismiss()
    stopService()
  }

  private fun currentSource(): AlarmSource = if (isUserUnlocked) unlockedAlarms.get() else lockedAlarms.get()

  private fun stopService() {
    if (wakeLock.isHeld) wakeLock.release()
    ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    stopSelf()
  }

  /**
   * @return `false` if the device has no default ringtone or its file can't be played.
   */
  private fun playDefaultRingtone(ramp: Duration): Boolean {
    releaseDefaultRingtone()
    val ringtoneUri = getDefaultAlarmRingtoneUri() ?: return false
    val player = MediaPlayer()
    try {
      player.isLooping = true
      player.setDataSource(this, ringtoneUri)
      player.setAudioAttributes(
        AudioAttributes.Builder()
          .setUsage(AudioAttributes.USAGE_ALARM)
          .setLegacyStreamType(AudioManager.STREAM_ALARM)
          .build(),
      )
      player.prepare()
    } catch (e: Exception) {
      Log.w(LOG_TAG, "playDefaultRingtone: can't play $ringtoneUri", e)
      player.release()
      return false
    }

    defaultRingtonePlayer = player
    ringtoneVolumeJob = lifecycleScope.launch {
      controlAlarmVolume(this@AlarmRingerService, ramp) { player.setVolume(it, it) }
    }
    audioFocusManager.requestFocus()
    return true
  }

  private fun releaseDefaultRingtone() {
    ringtoneVolumeJob?.cancel()
    defaultRingtonePlayer?.release()
    defaultRingtonePlayer = null
    audioFocusManager.abandonFocus()
  }

  /**
   * @return the address of the user's alarm tone or else the ringtone. The system can play it also before the first
   * unlock, unlike the sound file behind it.
   */
  private fun getDefaultAlarmRingtoneUri(): Uri? {
    return listOf(RingtoneManager.TYPE_ALARM, RingtoneManager.TYPE_RINGTONE)
      .firstOrNull { RingtoneManager.getActualDefaultRingtoneUri(this, it) != null }
      ?.let(RingtoneManager::getDefaultUri)
  }

  companion object {
    private const val LOG_TAG = "AlarmRingerService"
    private const val ACTION_RING = "ring"
    private const val ACTION_SNOOZE = "snooze"
    private const val ACTION_DISMISS = "dismiss"
    private const val EXTRA_ALARM_ID = "alarmId"

    private const val CHANNEL_ID_RINGER = "com.nordinary.hush.alarms"

    /** A channel of Hush 1.6.1 and earlier. */
    private const val CHANNEL_ID_PRIMING = "com.nordinary.hush.alarmPriming"

    private const val NOTIFICATION_ID_ALARM_BASE = 0x10000

    /** A generated sound, which plays without any file. */
    private val FALLBACK_PRESET = Preset("", sortedMapOf("noise.white" to 1F))

    private val DEFAULT_VIBRATION_PATTERN = longArrayOf(500, 500, 500, 500, 500)
    private const val PI_FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    internal fun notificationId(alarmId: Int): Int = NOTIFICATION_ID_ALARM_BASE + alarmId

    fun buildRingIntent(context: Context, alarmId: Int): Intent {
      return Intent(context, AlarmRingerService::class.java)
        .setAction(ACTION_RING)
        .putExtra(EXTRA_ALARM_ID, alarmId)
    }

    fun buildSnoozeIntent(context: Context, alarmId: Int): Intent {
      return Intent(context, AlarmRingerService::class.java)
        .setAction(ACTION_SNOOZE)
        .putExtra(EXTRA_ALARM_ID, alarmId)
    }

    fun buildDismissIntent(context: Context, alarmId: Int): Intent {
      return Intent(context, AlarmRingerService::class.java)
        .setAction(ACTION_DISMISS)
        .putExtra(EXTRA_ALARM_ID, alarmId)
    }
  }

  interface UiController {
    fun buildShowIntent(alarmId: Int, alarmLabel: String?, alarmTriggerTime: String): Intent

    /** Changes the ringer screen to this alarm if it is open. */
    fun update(alarmId: Int, alarmLabel: String?, alarmTriggerTime: String)
    fun dismiss()
  }
}
