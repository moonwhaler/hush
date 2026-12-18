package com.nordinary.hush.service

import android.os.SystemClock
import kotlinx.coroutines.delay
import kotlin.math.min
import kotlin.time.Duration

/**
 * Raises the volume of a ringing alarm from 0 to 1 over [duration] through [setVolume].
 */
internal suspend fun rampVolume(duration: Duration, setVolume: (Float) -> Unit) {
  val startTime = SystemClock.elapsedRealtime()
  do {
    val elapsed = SystemClock.elapsedRealtime() - startTime
    val volume = if (duration.isPositive()) min(1F, elapsed.toFloat() / duration.inWholeMilliseconds) else 1F
    setVolume(volume)
    delay(250)
  } while (volume < 1F)
}
