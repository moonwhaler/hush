package com.nordinary.hush.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import com.nordinary.hush.R
import com.nordinary.hush.ui.components.Moon
import com.nordinary.hush.ui.theme.LocalSky
import com.nordinary.hush.ui.theme.LocalSkyTime
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The sleep timer as a dial: around a moon with the [lit] share of the timer left, a ring with a scale in minutes whose
 * arc from 12 o'clock is the time left, one turn being [DIAL_TURN_MINUTES]; the scale's top reads 0 without a timer. A timer longer than a turn fills the ring
 * and adds an outer line. Dragging along the ring moves the time from where it stands in steps of [DIAL_STEP_MINUTES],
 * shown through [preview] and [onPreview] while the finger moves, and sets it with [onSet] when lifted, 0 turning the
 * timer off. A tap on the ring or its scale sets the time there. While a new time is dragged, it stands in the moon.
 * While [playing] on the sky the moon glows; paused, the dial dims. As a slider it reads its [state].
 *
 * With [teach], a dial without a timer shows once how it is used: the handle glides a few minutes along the ring and
 * back, without setting anything, until the dial is touched.
 */
@Composable
internal fun TimerDial(
  remainingMillis: Long?,
  lit: Float,
  playing: Boolean,
  preview: Int?,
  state: String,
  teach: Boolean,
  onPreview: (Int?) -> Unit,
  onSet: (Int) -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = MaterialTheme.colorScheme
  val label = stringResource(R.string.sleep_timer)
  val alpha = if (playing) 1F else PAUSED_ALPHA
  val accent = colors.primary.copy(alpha = alpha)
  val track = colors.onSurface.copy(alpha = TRACK_ALPHA * alpha)
  val dragging = preview != null
  val scaleAlpha by animateFloatAsState(if (remainingMillis == null || dragging) 1F else RUNNING_SCALE_ALPHA)
  val scaleTop = if (remainingMillis == null && !dragging) 0 else DIAL_TURN_MINUTES
  val moonAlpha by animateFloatAsState(if (dragging) DRAGGED_MOON_ALPHA else 1F)
  val scaleColor = colors.onSurfaceVariant
  val textMeasurer = rememberTextMeasurer()
  val numberStyle = MaterialTheme.typography.labelSmall
  val glows = playing && LocalSky.current != null
  val skyTime = LocalSkyTime.current
  val minutes = preview?.toFloat() ?: remainingMillis?.let { it / MILLIS_PER_MINUTE } ?: 0F
  val startMinutes by rememberUpdatedState(minOf(minutes, DIAL_TURN_MINUTES.toFloat()))
  val currentOnPreview by rememberUpdatedState(onPreview)
  val currentOnSet by rememberUpdatedState(onSet)
  val shown = remember { Animatable(minutes) }
  var demoPending by rememberSaveable { mutableStateOf(teach) }

  LaunchedEffect(minutes, dragging, demoPending) {
    if (dragging || abs(minutes - shown.value) < GLIDE_FROM_MINUTES) {
      shown.snapTo(minutes)
    } else {
      shown.animateTo(minutes, GLIDE)
    }

    if (remainingMillis != null) demoPending = false
    if (!demoPending || coroutineContext[MotionDurationScale]?.scaleFactor == 0F) return@LaunchedEffect

    delay(DEMO_DELAY_MILLIS)
    shown.animateTo(DEMO_MINUTES, tween(DEMO_MILLIS))
    shown.animateTo(0F, GLIDE)
    demoPending = false
  }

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
      .dialGestures(
        minutes = { startMinutes },
        onTouch = { demoPending = false },
        onPreview = { currentOnPreview(it) },
        onSet = { currentOnSet(it) },
      ),
  ) {
    Canvas(Modifier.fillMaxSize()) {
      val radius = RING_RADIUS.toPx()
      val width = RING_WIDTH.toPx()
      drawScale(textMeasurer, numberStyle, scaleColor.copy(alpha = alpha * scaleAlpha), scaleTop)
      drawCircle(track, radius, style = Stroke(width))
      val sweep = (shown.value / DIAL_TURN_MINUTES).coerceIn(0F, 1F) * 360F
      if (sweep > 0F) drawDialArc(accent, radius, sweep, width)
      if (shown.value > DIAL_TURN_MINUTES) {
        drawCircle(accent, radius + width / 2 + OUTER_GAP.toPx(), style = Stroke(OUTER_WIDTH.toPx()))
      } else {
        drawKnob(accent, colors.surface.copy(alpha = alpha), radius, sweep, KNOB_RADIUS.toPx())
      }
    }

    Moon(
      lit = if (dragging) 1F else lit,
      color = accent.copy(alpha = alpha * moonAlpha),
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

    preview?.let { DraggedTime(it) }
  }
}

/**
 * Drags along the dial's ring from the [minutes] it stands at, and taps on the ring, its marks and its numbers. Touches
 * of the moon only call [onTouch], as every touch of the dial does.
 */
@Composable
private fun Modifier.dialGestures(
  minutes: () -> Float,
  onTouch: () -> Unit,
  onPreview: (Int?) -> Unit,
  onSet: (Int) -> Unit,
): Modifier {
  val haptics = LocalHapticFeedback.current
  return pointerInput(Unit) {
    awaitEachGesture {
      val down = awaitFirstDown(requireUnconsumed = false)
      onTouch()
      val center = Offset(size.width / 2F, size.height / 2F)
      val distance = (down.position - center).getDistance()
      if (distance < MOON_SIZE.toPx() / 2 || distance > size.width / 2F) return@awaitEachGesture

      val stopsFling = down.isConsumed
      val start = snapDialMinutes(minutes())
      val slop = awaitTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
      if (slop == null) {
        val tapped = tapDialMinutes(dialAngle(down.position - center))
        val lifted = currentEvent.changes.any { it.id == down.id && it.changedToUp() }
        if (lifted && !stopsFling && tapped != null && tapped != start) {
          haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
          onSet(tapped)
        }
        return@awaitEachGesture
      }

      var exact = minutes()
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
          onPreview(snapped)
        }
      }

      move(slop.position)
      val lifted = drag(slop.id) { change ->
        move(change.position)
        change.consume()
      }

      if (lifted && shown != start) onSet(shown) else onPreview(null)
    }
  }
}

/**
 * The [minutes] being dragged, in the place of the moon; the dial's state says them to screen readers.
 */
@Composable
private fun DraggedTime(minutes: Int) {
  Text(
    text = stringResource(if (minutes == 0) R.string.sleep_timer_off_state else R.string.minutes_short, minutes),
    color = MaterialTheme.colorScheme.onSurface,
    style = MaterialTheme.typography.headlineMedium,
    maxLines = 1,
    autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 21.sp),
    modifier = Modifier.width(PREVIEW_WIDTH).wrapContentWidth().clearAndSetSemantics {},
  )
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

/**
 * The dial's scale outside the ring: a mark every [MARK_MINUTES], longer and with its number every [NUMBER_MINUTES],
 * the one at 12 o'clock being [top].
 */
private fun DrawScope.drawScale(measurer: TextMeasurer, style: TextStyle, color: Color, top: Int) {
  val numberStyle = style.copy(fontSize = min(style.fontSize.toDp(), MAX_NUMBER_SIZE).toSp())
  for (minutes in MARK_MINUTES..DIAL_TURN_MINUTES step MARK_MINUTES) {
    val numbered = minutes % NUMBER_MINUTES == 0
    val angle = minutes * 360F / DIAL_TURN_MINUTES
    drawLine(
      color = color,
      start = dialPoint(MARK_START.toPx(), angle),
      end = dialPoint((MARK_START + if (numbered) LONG_MARK else SHORT_MARK).toPx(), angle),
      strokeWidth = MARK_WIDTH.toPx(),
      cap = StrokeCap.Round,
    )

    if (numbered) {
      val number = measurer.measure((if (minutes == DIAL_TURN_MINUTES) top else minutes).toString(), numberStyle)
      val position = dialPoint(NUMBER_RADIUS.toPx(), angle)
      drawText(number, color, position - Offset(number.size.width / 2F, number.size.height / 2F))
    }
  }
}

/**
 * The point [distance] from the dial's centre at [angle] degrees clockwise from 12 o'clock.
 */
private fun DrawScope.dialPoint(distance: Float, angle: Float): Offset {
  val radians = Math.toRadians(angle.toDouble())
  return center + Offset(distance * sin(radians).toFloat(), -distance * cos(radians).toFloat())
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
  val position = dialPoint(radius, sweep)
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

/**
 * The minutes a tap at [angle] sets, rounded to the dial's step, or null at 12 o'clock, where the scale both starts and
 * ends.
 */
internal fun tapDialMinutes(angle: Float): Int? =
  snapDialMinutes(angle / 360F * DIAL_TURN_MINUTES).takeIf { it in 1..<DIAL_TURN_MINUTES }

internal const val DIAL_TURN_MINUTES = 120
internal const val DIAL_STEP_MINUTES = 5
internal val DIAL_SIZE = 170.dp
internal val RING_RADIUS = 52.dp

private const val MILLIS_PER_MINUTE = 60_000F
private const val PAUSED_ALPHA = 0.5F
private const val TRACK_ALPHA = 0.28F
private const val RUNNING_SCALE_ALPHA = 0.45F
private const val DRAGGED_MOON_ALPHA = 0.25F
private const val MARK_MINUTES = 10
private const val NUMBER_MINUTES = 30
private const val DEMO_MINUTES = 20F
private const val DEMO_DELAY_MILLIS = 600L
private const val DEMO_MILLIS = 700
private const val GLIDE_FROM_MINUTES = 0.5F
private const val GLOW_ALPHA = 0.3F
private const val GLOW_REACH = 1.25F
private const val GLOW_BREATH = 0.04F
private const val GLOW_PACE = 0.6F
private const val MINI_TRACK_ALPHA = 0.25F
private val MOON_SIZE = 78.dp
private val PREVIEW_WIDTH = 84.dp
private val MARK_START = 65.dp
private val SHORT_MARK = 2.5.dp
private val LONG_MARK = 4.dp
private val MARK_WIDTH = 1.5.dp
private val NUMBER_RADIUS = 78.dp
private val MAX_NUMBER_SIZE = 12.dp
private val RING_WIDTH = 6.dp
private val KNOB_RADIUS = 10.dp
private val KNOB_RIM = 2.dp
private val OUTER_GAP = 3.dp
private val OUTER_WIDTH = 2.dp
private val MINI_SIZE = 16.dp
private val MINI_MOON_SIZE = 10.dp
private val MINI_RING_WIDTH = 1.5.dp
private val GLIDE = spring<Float>(stiffness = Spring.StiffnessMediumLow)
