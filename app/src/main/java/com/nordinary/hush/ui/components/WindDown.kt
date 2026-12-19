package com.nordinary.hush.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.nordinary.hush.ui.theme.LocalSkyTime
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * How far the screen has wound down before a sleep timer stops the sounds: 0 until the last
 * [WIND_DOWN_MILLIS] of the timer, then rising evenly to 1 at the stop. A timer shorter than four times that winds
 * down over its last quarter. [totalMillis] is null for a timer of unknown length.
 */
internal fun windDownLevel(remainingMillis: Long, totalMillis: Long?): Float {
  val window = if (totalMillis != null && totalMillis < 4 * WIND_DOWN_MILLIS) totalMillis / 4 else WIND_DOWN_MILLIS
  if (window <= 0) return 0F
  return (1F - remainingMillis.toFloat() / window).coerceIn(0F, 1F)
}

/**
 * The winding down of the screen: [veil] is the share of it that shows, between 0 and 1. A touch lifts the veil
 * for a while.
 */
@Stable
class WindDownState internal constructor() {
  internal var level by mutableFloatStateOf(0F)
  internal var timerRuns by mutableStateOf(false)
  internal var stopAtMillis = 0L
  internal val awake = Animatable(0F)
  internal val touches = Channel<Unit>(Channel.CONFLATED)

  val veil: Float get() = level * (1F - awake.value)

  fun touch() {
    if (level > 0F) touches.trySend(Unit)
  }
}

/**
 * The winding down of the screen around this content, or null where screens do not wind down.
 */
val LocalWindDown = compositionLocalOf<WindDownState?> { null }

/**
 * Follows the sleep timer that started at [startMillis] and stops the sounds at [stopAtMillis] while sounds are
 * [playing]. Once the timer has stopped the sounds, the veil stays until the next touch.
 */
@Composable
fun rememberWindDown(stopAtMillis: Long?, startMillis: Long?, playing: Boolean): WindDownState {
  val state = remember { WindDownState() }
  val lifecycle = LocalLifecycleOwner.current.lifecycle
  LaunchedEffect(stopAtMillis, startMillis, playing, lifecycle) {
    state.timerRuns = stopAtMillis != null && playing
    if (stopAtMillis != null) state.stopAtMillis = stopAtMillis
    if (stopAtMillis == null || !playing) {
      val endedEarly = System.currentTimeMillis() < state.stopAtMillis
      if (endedEarly) state.level = 0F
      return@LaunchedEffect
    }

    lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
      while (true) {
        val now = System.currentTimeMillis()
        state.level = windDownLevel(stopAtMillis - now, startMillis?.let { stopAtMillis - it })
        delay(1000)
      }
    }
  }

  LaunchedEffect(state) {
    state.touches.receiveAsFlow().collectLatest {
      state.awake.animateTo(1F, tween(WAKE_MILLIS))
      if (!state.timerRuns) {
        state.level = 0F
        state.awake.snapTo(0F)
        return@collectLatest
      }

      delay(AWAKE_MILLIS)
      state.awake.animateTo(0F, tween(DOZE_MILLIS))
    }
  }

  return state
}

/**
 * Winds this content down with [LocalWindDown]: a dark veil over it, with [stars] of the night sky on top. Any touch
 * lifts the veil and still reaches the content.
 */
@Composable
fun Modifier.windDown(stars: Boolean = true): Modifier {
  val state = LocalWindDown.current ?: return this
  val time = LocalSkyTime.current
  val field = remember { starField() }
  return pointerInput(state) {
    awaitEachGesture {
      awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
      state.touch()
    }
  }.drawWithContent {
    drawContent()
    val veil = state.veil
    if (veil <= 0F) return@drawWithContent
    drawRect(Color.Black, alpha = VEIL_ALPHA * veil)
    if (stars) drawStars(field, time.floatValue, 0F, size.width.toInt(), Color.White, veil)
  }
}

private const val WIND_DOWN_MILLIS = 5 * 60_000L
private const val VEIL_ALPHA = 0.6F
private const val WAKE_MILLIS = 300
private const val AWAKE_MILLIS = 10_000L
private const val DOZE_MILLIS = 3000
