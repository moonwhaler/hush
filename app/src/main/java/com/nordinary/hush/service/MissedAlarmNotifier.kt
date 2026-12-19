package com.nordinary.hush.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.text.format.DateUtils
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationCompat
import androidx.core.content.getSystemService
import com.nordinary.hush.R
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/**
 * Tells the user about alarms that nobody dismissed or that were due while the phone was off.
 */
class MissedAlarmNotifier @Inject constructor(@ApplicationContext private val context: Context) {

  fun notify(alarmId: Int, ringTimeMillis: Long) {
    val manager = requireNotNull(context.getSystemService<NotificationManager>())
    NotificationChannel(
      CHANNEL_ID,
      context.getString(R.string.notification_channel_missed_alarms__name),
      NotificationManager.IMPORTANCE_LOW,
    ).apply {
      description = context.getString(R.string.notification_channel_missed_alarms__description)
      lockscreenVisibility = Notification.VISIBILITY_PUBLIC
      setShowBadge(false)
    }.also { manager.createNotificationChannel(it) }

    NotificationCompat.Builder(context, CHANNEL_ID)
      .setSmallIcon(R.drawable.round_alarm_24)
      .setContentTitle(context.getString(R.string.alarm_missed))
      .setContentText(formatRingTime(context, ringTimeMillis))
      .setShowWhen(true)
      .setAutoCancel(true)
      .build()
      .also { manager.notify(notificationId(alarmId), it) }
  }

  companion object {
    private const val CHANNEL_ID = "com.nordinary.hush.missedAlarms"
    private const val NOTIFICATION_ID_BASE = 0x20000

    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    internal fun notificationId(alarmId: Int): Int = NOTIFICATION_ID_BASE + alarmId
  }
}

/**
 * The weekday and the time of a ring, as the ringer screen and the notifications show it.
 */
internal fun formatRingTime(context: Context, millis: Long): String =
  DateUtils.formatDateTime(context, millis, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_TIME)
