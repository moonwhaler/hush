@file:OptIn(UnstableApi::class)

package com.nordinary.hush.engine

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import androidx.annotation.OptIn
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaStyleNotificationHelper
import com.nordinary.hush.R

/**
 * Manages a media-styled notification displayed by the playback service when it runs in the
 * foreground.
 */
class SoundPlaybackNotificationManager(
  private val service: Service,
  mediaSession: MediaSession,
  contentPi: PendingIntent,
  resumePi: PendingIntent,
  pausePi: PendingIntent,
  stopPi: PendingIntent,
  skipToNextPresetPi: PendingIntent,
  skipToPrevPresetPi: PendingIntent,
) {

  private var isServiceInForeground = false
  private val defaultTitle = service.getString(R.string.unsaved_preset)
  private val notificationManager: NotificationManager = requireNotNull(service.getSystemService())
  private val stateTexts = mapOf(
    SoundPlayerManager.State.PLAYING to service.getString(R.string.playing),
    SoundPlayerManager.State.PAUSING to service.getString(R.string.pausing),
    SoundPlayerManager.State.PAUSED to service.getString(R.string.paused),
    SoundPlayerManager.State.STOPPING to service.getString(R.string.stopping),
  )

  private val style = MediaStyleNotificationHelper.MediaStyle(mediaSession)
  private val builder = NotificationCompat.Builder(service, CHANNEL_ID).apply {
    color = ContextCompat.getColor(service, R.color.md_theme_primary)
    setContentIntent(contentPi)
    setContentTitle(defaultTitle)
    setDeleteIntent(stopPi)
    setOngoing(true)
    setShowWhen(false)
    setSilent(true)
    setSmallIcon(R.drawable.launcher_24)
    setStyle(style)
    setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
  }

  private val skipPrevAction = NotificationCompat.Action(
    R.drawable.round_skip_previous_32,
    service.getString(R.string.skip_to_prev),
    skipToPrevPresetPi,
  )

  private val skipNextAction = NotificationCompat.Action(
    R.drawable.round_skip_next_32,
    service.getString(R.string.skip_to_next),
    skipToNextPresetPi,
  )

  private val pauseAction = NotificationCompat.Action(
    R.drawable.round_pause_32,
    service.getString(R.string.pause),
    pausePi,
  )

  private val playAction = NotificationCompat.Action(
    R.drawable.round_play_arrow_32,
    service.getString(R.string.play),
    resumePi,
  )

  private val closeAction = NotificationCompat.Action(
    R.drawable.round_close_32,
    service.getString(R.string.stop),
    stopPi,
  )

  private var soundPlayerManagerState = SoundPlayerManager.State.STOPPED
  private var currentPresetName = defaultTitle

  init {
    initChannel(service)
  }

  /**
   * Puts the service in the foreground. [setState] with [SoundPlayerManager.State.STOPPED] ends that.
   */
  @SuppressLint("ForegroundServiceType") // Lint reports the type as missing although the manifest declares it.
  fun enterForeground() {
    if (isServiceInForeground) return
    isServiceInForeground = true
    service.startForeground(NOTIFICATION_ID, builder.build())
  }

  fun setState(state: SoundPlayerManager.State) {
    soundPlayerManagerState = state
    builder.setContentText(stateTexts[state])
    updateForegroundNotification()
  }

  fun setPresetName(name: String?) {
    currentPresetName = name ?: defaultTitle
    builder.setContentTitle(currentPresetName)
    updateForegroundNotification()
  }

  private fun updateForegroundNotification() {
    if (soundPlayerManagerState == SoundPlayerManager.State.STOPPED) {
      if (isServiceInForeground) {
        isServiceInForeground = false
        ServiceCompat.stopForeground(service, ServiceCompat.STOP_FOREGROUND_REMOVE)
      }
      return
    }

    val isPresetSaved = currentPresetName != defaultTitle
    val actions = buildList {
      if (isPresetSaved) add(skipPrevAction)
      add(if (soundPlayerManagerState == SoundPlayerManager.State.PLAYING) pauseAction else playAction)
      if (isPresetSaved) add(skipNextAction)
      if (soundPlayerManagerState != SoundPlayerManager.State.STOPPING) add(closeAction)
    }

    builder.clearActions()
    actions.forEach(builder::addAction)
    style.setShowActionsInCompactView(*IntArray(minOf(actions.size, 3)) { it })

    if (isServiceInForeground) {
      notificationManager.notify(NOTIFICATION_ID, builder.build())
    } else {
      enterForeground()
    }
  }

  private fun initChannel(context: Context) {
    val channelName = context.getString(R.string.notification_channel_default__name)
    NotificationChannel(CHANNEL_ID, channelName, NotificationManager.IMPORTANCE_LOW)
      .apply {
        description = context.getString(R.string.notification_channel_default__description)
        lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        setShowBadge(false)
      }
      .also { NotificationManagerCompat.from(context).createNotificationChannel(it) }
  }

  companion object {
    private const val CHANNEL_ID = "com.nordinary.hush.default"

    @VisibleForTesting
    const val NOTIFICATION_ID = 0x01
  }
}
