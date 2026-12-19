package com.nordinary.hush.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import java.time.LocalTime

/**
 * The current epoch time, read when the screen appears and at each full minute while [running].
 */
@Composable
internal fun rememberNow(running: Boolean = true): State<Long> {
  val lifecycle = LocalLifecycleOwner.current.lifecycle
  return produceState(System.currentTimeMillis(), running, lifecycle) {
    if (!running) return@produceState
    lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
      while (true) {
        value = System.currentTimeMillis()
        delay(MINUTE_MILLIS - value % MINUTE_MILLIS)
      }
    }
  }
}

/**
 * The minute of the day, moving on with [rememberNow] while [running].
 */
@Composable
internal fun rememberMinuteOfDay(running: Boolean = true): Int {
  val now by rememberNow(running)
  return remember(now) { currentMinuteOfDay() }
}

internal fun currentMinuteOfDay(): Int = LocalTime.now().let { it.hour * 60 + it.minute }

private const val MINUTE_MILLIS = 60_000L
