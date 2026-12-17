package com.nordinary.hush.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.nordinary.hush.R
import com.nordinary.hush.ui.components.Moon
import com.nordinary.hush.ui.theme.LocalSky
import com.nordinary.hush.ui.theme.LocalSkyTime
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The sleep timer as a dial: around a moon with the [lit] share of the timer left, a ring whose arc from 12 o'clock
 * is the time left, one turn being [DIAL_TURN_MINUTES]. A timer longer than a turn fills the ring and adds an outer
 * line. Dragging along the ring moves the time from where it stands in steps of [DIAL_STEP_MINUTES], shown through
 * [preview] and [onPreview] while the finger moves, and sets it with [onSet] when lifted, 0 turning the timer off.
 * The moon shows full while a new time is dragged. While [playing] on the sky the moon glows; paused, the dial dims.
 * As a slider it reads its [state].
 */
@Composable
internal fun TimerDial(
  remainingMillis: Long?,
  lit: Float,
  playing: Boolean,
  preview: Int?,
  state: String,
  onPreview: (Int?) -> Unit,
  onSet: (Int) -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = MaterialTheme.colorScheme
  val label = stringResource(R.string.sleep_timer)
  val alpha = if (playing) 1F else PAUSED_ALPHA
  val accent = colors.primary.copy(alpha = alpha)
  val track = colors.onSurface.copy(alpha = TRACK_ALPHA)
  val haptics = LocalHapticFeedback.current
  val glows = playing && LocalSky.current != null
  val skyTime = LocalSkyTime.current
  val minutes = preview?.toFloat() ?: remainingMillis?.let { it / MILLIS_PER_MINUTE } ?: 0F
  val startMinutes by rememberUpdatedState(minOf(minutes, DIAL_TURN_MINUTES.toFloat()))
  val currentOnPreview by rememberUpdatedState(onPreview)
  val currentOnSet by rememberUpdatedState(onSet)

  Box(
    contentAlignment = Alignment.Center,
    modifier = modifier
      .size(DIAL_SIZE)
      .semantics {
        contentDescription = label
        stateDescription = state
        progressBarRangeInfo = ProgressBarRangeInfo(
          minOf(minutes, DIAL_TURN_MINUTES.toFloat()),
          0F..DIAL_TURN_MINUTES.toFloat(),
          DIAL_TURN_MINUTES / DIAL_STEP_MINUTES - 1,
        )
        setProgress { target ->
          val snapped = snapDialMinutes(target)
          if (snapped != snapDialMinutes(startMinutes)) currentOnSet(snapped)
          true
        }
      }
      .pointerInput(Unit) {
        awaitEachGesture {
          val down = awaitFirstDown(requireUnconsumed = false)
          val center = Offset(size.width / 2F, size.height / 2F)
          if ((down.position - center).getDistance() < size.width / 2F * GRAB_FROM) return@awaitEachGesture
          val slop = awaitTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
            ?: return@awaitEachGesture

          val start = snapDialMinutes(startMinutes)
          var exact = startMinutes
          var angle = dialAngle(down.position - center)
          var shown = start
          val move = { position: Offset ->
            val next = dialAngle(position - center)
            exact = advanceDialMinutes(exact, angle, next)
            angle = next
            val snapped = snapDialMinutes(exact)
            if (snapped != shown) {
              shown = snapped
              haptics.performHapticFeedback(
                if (snapped == 0) HapticFeedbackType.Confirm else HapticFeedbackType.SegmentFrequentTick,
              )
              currentOnPreview(snapped)
            }
          }

          move(slop.position)
          val lifted = drag(slop.id) { change ->
            move(change.position)
            change.consume()
          }

          if (lifted && shown != start) currentOnSet(shown) else currentOnPreview(null)
        }
      },
  ) {
    Canvas(Modifier.fillMaxSize()) {
      val knob = KNOB_RADIUS.toPx()
      val radius = size.minDimension / 2 - knob
      val width = RING_WIDTH.toPx()
      drawCircle(track, radius, style = Stroke(width))
      val sweep = minOf(minutes / DIAL_TURN_MINUTES, 1F) * 360F
      if (sweep > 0F) drawDialArc(accent, radius, sweep, width)
      if (minutes > DIAL_TURN_MINUTES) {
        drawCircle(accent, radius + width / 2 + OUTER_GAP.toPx(), style = Stroke(OUTER_WIDTH.toPx()))
      } else {
        drawKnob(accent, colors.surface.copy(alpha = alpha), radius, sweep, knob)
      }
    }

    Moon(
      lit = if (preview != null) 1F else lit,
      color = accent,
      modifier = Modifier
        .size(MOON_SIZE)
        .drawBehind {
          if (!glows) return@drawBehind
          val moonRadius = size.minDimension / 2
          val reach = moonRadius * (GLOW_REACH + GLOW_BREATH * sin(skyTime.floatValue * GLOW_PACE))
          drawCircle(
            brush = Brush.radialGradient(
              moonRadius / reach to Color.Transparent,
              moonRadius / reach to accent.copy(alpha = GLOW_ALPHA),
              1F to accent.copy(alpha = 0F),
              radius = reach,
            ),
            radius = reach,
          )
        },
    )
  }
}

/**
 * The sleep timer in small: a thin ring whose arc is the [remainingMillis] on the dial's scale around a moon with the
 * [lit] share of the timer left.
 */
@Composable
internal fun MiniTimer(remainingMillis: Long, lit: Float, modifier: Modifier = Modifier) {
  val accent = MaterialTheme.colorScheme.primary
  Box(contentAlignment = Alignment.Center, modifier = modifier.size(MINI_SIZE)) {
    Canvas(Modifier.fillMaxSize()) {
      val width = MINI_RING_WIDTH.toPx()
      val radius = (size.minDimension - width) / 2
      drawCircle(accent.copy(alpha = MINI_TRACK_ALPHA), radius, style = Stroke(width))
      drawDialArc(accent, radius, minOf(remainingMillis / MILLIS_PER_MINUTE / DIAL_TURN_MINUTES, 1F) * 360F, width)
    }

    Moon(lit = lit, color = accent, modifier = Modifier.size(MINI_MOON_SIZE))
  }
}

private fun DrawScope.drawDialArc(color: Color, radius: Float, sweep: Float, width: Float) {
  drawArc(
    color = color,
    startAngle = -90F,
    sweepAngle = sweep,
    useCenter = false,
    topLeft = Offset(center.x - radius, center.y - radius),
    size = Size(radius * 2, radius * 2),
    style = Stroke(width, cap = StrokeCap.Round),
  )
}

private fun DrawScope.drawKnob(
  color: Color,
  rim: Color,
  radius: Float,
  sweep: Float,
  knob: Float,
) {
  val angle = Math.toRadians((sweep - 90F).toDouble())
  val position = Offset(
    center.x + radius * cos(angle).toFloat(),
    center.y + radius * sin(angle).toFloat(),
  )
  drawCircle(rim, knob, position)
  drawCircle(color, knob - KNOB_RIM.toPx(), position)
}

/**
 * The angle of [offset] from the dial's centre, in degrees clockwise from 12 o'clock (0 to 360).
 */
internal fun dialAngle(offset: Offset): Float {
  val degrees = Math.toDegrees(atan2(offset.x, -offset.y).toDouble()).toFloat()
  return (degrees + 360F) % 360F
}

/**
 * [minutes] moved by the turn from the angle [from] to [to] (degrees), the shorter way round, kept between 0 and one
 * turn: a drag past 12 o'clock stops at the end instead of wrapping.
 */
internal fun advanceDialMinutes(minutes: Float, from: Float, to: Float): Float {
  val delta = ((to - from + 540F) % 360F) - 180F
  return (minutes + delta / 360F * DIAL_TURN_MINUTES).coerceIn(0F, DIAL_TURN_MINUTES.toFloat())
}

/**
 * [minutes] rounded to the dial's step, between 0 and one turn.
 */
internal fun snapDialMinutes(minutes: Float): Int =
  ((minutes / DIAL_STEP_MINUTES).roundToInt() * DIAL_STEP_MINUTES).coerceIn(0, DIAL_TURN_MINUTES)

internal const val DIAL_TURN_MINUTES = 120
internal const val DIAL_STEP_MINUTES = 5

private const val MILLIS_PER_MINUTE = 60_000F
private const val PAUSED_ALPHA = 0.5F
private const val TRACK_ALPHA = 0.12F
private const val GRAB_FROM = 0.55F
private const val GLOW_ALPHA = 0.3F
private const val GLOW_REACH = 1.25F
private const val GLOW_BREATH = 0.04F
private const val GLOW_PACE = 0.6F
private const val MINI_TRACK_ALPHA = 0.25F
private val DIAL_SIZE = 150.dp
private val MOON_SIZE = 100.dp
private val RING_WIDTH = 6.dp
private val KNOB_RADIUS = 10.dp
private val KNOB_RIM = 2.dp
private val OUTER_GAP = 3.dp
private val OUTER_WIDTH = 2.dp
private val MINI_SIZE = 16.dp
private val MINI_MOON_SIZE = 10.dp
private val MINI_RING_WIDTH = 1.5.dp
