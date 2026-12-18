package com.nordinary.hush.service

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlin.math.min
import kotlin.time.Duration

/**
 * The share of its volume at which an alarm rings during a call, when the phone may be at the user's ear.
 */
private const val IN_CALL_VOLUME = 0.125F

/**
 * Raises the volume of a ringing alarm from 0 to 1 over [duration] through [setVolume], and lowers it to
 * [IN_CALL_VOLUME] of that during calls. It runs until it is cancelled.
 */
internal suspend fun controlAlarmVolume(context: Context, duration: Duration, setVolume: (Float) -> Unit) {
  combine(rampFlow(duration), inCallFlow(context)) { volume, inCall -> if (inCall) volume * IN_CALL_VOLUME else volume }
    .collect { setVolume(it) }
}

private fun rampFlow(duration: Duration): Flow<Float> = flow {
  val startTime = SystemClock.elapsedRealtime()
  do {
    val elapsed = SystemClock.elapsedRealtime() - startTime
    val volume = if (duration.isPositive()) min(1F, elapsed.toFloat() / duration.inWholeMilliseconds) else 1F
    emit(volume)
    delay(250)
  } while (volume < 1F)
}

private fun inCallFlow(context: Context): Flow<Boolean> = callbackFlow {
  val audioManager = requireNotNull(context.getSystemService<AudioManager>())
  val listener = AudioManager.OnModeChangedListener { trySend(isCall(it)) }
  audioManager.addOnModeChangedListener(ContextCompat.getMainExecutor(context), listener)
  trySend(isCall(audioManager.mode))
  awaitClose { audioManager.removeOnModeChangedListener(listener) }
}

private fun isCall(audioMode: Int): Boolean =
  audioMode == AudioManager.MODE_IN_CALL || audioMode == AudioManager.MODE_IN_COMMUNICATION
