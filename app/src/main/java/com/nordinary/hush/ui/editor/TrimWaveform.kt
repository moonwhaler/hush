package com.nordinary.hush.ui.editor

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.nordinary.hush.R
import com.nordinary.hush.ui.theme.glassOr
import com.nordinary.hush.useraudio.AudioScan
import com.nordinary.hush.useraudio.LoopEdge
import com.nordinary.hush.useraudio.LoopRange
import com.nordinary.hush.useraudio.bucketPeaks
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The recording's waveform with the loop marked on it. Dragging an edge of the loop trims it, dragging inside the
 * loop slides it, two fingers zoom and a double tap switches between the whole file and the loop; while zoomed, a
 * drag outside the loop scrolls. [onEdgeReleased] runs when the user lets go of an edge. While the preview plays, a
 * line marks what is heard; while [finding], a light sweeps across the waveform.
 */
@Composable
internal fun TrimWaveform(
  scan: AudioScan,
  loop: LoopRange,
  previewing: Boolean,
  finding: Boolean,
  progress: () -> Float?,
  onLoopChange: (start: Double, end: Double) -> Unit,
  onEdgeReleased: (LoopEdge) -> Unit,
  modifier: Modifier = Modifier,
) {
  val duration = scan.durationSeconds
  val viewport = remember(scan) { TrimViewport.around(loop, duration) }
  val bars = remember(scan) { BarCache(scan.peaks) }
  val currentLoop by rememberUpdatedState(loop)
  val haptics = LocalHapticFeedback.current
  val density = LocalDensity.current
  val inset = with(density) { INSET.toPx() }
  var width by remember { mutableFloatStateOf(0F) }
  var grip by remember { mutableStateOf<Grip?>(null) }
  var playhead by remember { mutableStateOf<Float?>(null) }
  LaunchedEffect(previewing) {
    playhead = null
    while (previewing) {
      withFrameNanos { playhead = progress() }
    }
  }

  val sweep = if (finding) {
    rememberInfiniteTransition(label = "sweep").animateFloat(
      initialValue = 0F,
      targetValue = 1F,
      animationSpec = infiniteRepeatable(tween(SWEEP_MILLIS, easing = LinearEasing), RepeatMode.Restart),
      label = "sweep",
    )
  } else {
    null
  }

  val colors = MaterialTheme.colorScheme
  val textMeasurer = rememberTextMeasurer()
  val labelStyle = MaterialTheme.typography.labelMedium.copy(color = colors.inverseOnSurface)
  val description = stringResource(R.string.user_sound_waveform)
  val startLabel = stringResource(R.string.user_sound_loop_start)
  val endLabel = stringResource(R.string.user_sound_loop_end)

  fun startBounds(end: Double) = max(0.0, end - LoopRange.MAX_LOOP)..end - LoopRange.MIN_LOOP
  fun endBounds(start: Double) =
    start + LoopRange.MIN_LOOP..min(start + LoopRange.MAX_LOOP, duration - LoopRange.MIN_CROSSFADE)

  Column(modifier) {
    Box(
      Modifier
        .fillMaxWidth()
        .height(WAVEFORM_HEIGHT)
        .clip(RoundedCornerShape(24.dp))
        .background(glassOr(colors.surfaceContainer))
        .systemGestureExclusion()
        .onSizeChanged { width = it.width - 2 * inset }
        .semantics { contentDescription = description }
        .pointerInput(scan) {
          var lastTap = 0L
          awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val area = size.width - 2 * inset
            val atDown = currentLoop
            val target = gripAt(down.position.x - inset, atDown, viewport, area, TOUCH_RADIUS.toPx())
            var active: Grip? = null
            var slop = Offset.Zero
            var start = atDown.start
            var end = atDown.end
            var slide = 0.0
            var pinched = false
            var scrolledAway = false

            fun move(dx: Float, x: Float) {
              val seconds = dx / area * viewport.length
              val edge = EDGE_ZONE.toPx()
              val panned = when {
                active == Grip.VIEW || active == Grip.LOOP -> 0.0
                x < inset + edge -> viewport.panBy(-viewport.length * EDGE_PAN)
                x > inset + area - edge -> viewport.panBy(viewport.length * EDGE_PAN)
                else -> 0.0
              }

              when (active) {
                Grip.START -> {
                  start += seconds + panned
                  onLoopChange(start.coerceIn(startBounds(atDown.end)), atDown.end)
                }

                Grip.END -> {
                  end += seconds + panned
                  onLoopChange(atDown.start, end.coerceIn(endBounds(atDown.start)))
                }

                Grip.LOOP -> {
                  slide += seconds
                  val step = (slide / SLIDE_STEP).roundToInt() * SLIDE_STEP
                  val shift = step.coerceIn(-atDown.start, duration - atDown.crossfade - atDown.end)
                  onLoopChange(atDown.start + shift, atDown.end + shift)
                }

                Grip.VIEW -> viewport.panBy(-seconds)

                null -> Unit
              }
            }

            while (true) {
              val event = awaitPointerEvent()
              val pressed = event.changes.filter { it.pressed }
              if (pressed.isEmpty()) break
              if (pressed.size > 1 || pinched) {
                if (!pinched) {
                  pinched = true
                  active = null
                  grip = null
                }

                if (pressed.size > 1) {
                  val centroid = event.calculateCentroid()
                  viewport.zoomBy(event.calculateZoom(), viewport.timeAt(centroid.x - inset, area))
                  viewport.panBy(-event.calculatePan().x / area * viewport.length)
                }

                event.changes.forEach { it.consume() }
                continue
              }

              val change = pressed.first()
              if (active == null) {
                slop += change.positionChange()
                if (slop.getDistance() < viewConfiguration.touchSlop) continue
                if (abs(slop.y) > abs(slop.x) || (target == Grip.VIEW && !viewport.zoomed)) {
                  scrolledAway = true
                  break
                }

                active = target
                grip = target
                haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                move(slop.x, change.position.x)
              } else {
                move(change.positionChange().x, change.position.x)
              }

              change.consume()
            }

            val released = currentLoop
            when (active) {
              Grip.START -> onEdgeReleased(LoopEdge.START)
              Grip.END -> onEdgeReleased(LoopEdge.END)
              else -> Unit
            }

            grip = null
            if (active == null && !pinched && !scrolledAway) {
              if (down.uptimeMillis - lastTap < viewConfiguration.doubleTapTimeoutMillis) {
                viewport.toggle(released)
                lastTap = 0L
              } else {
                lastTap = down.uptimeMillis
              }
            }
          }
        },
    ) {
      Canvas(Modifier.fillMaxSize()) {
        val area = size.width - 2 * inset
        if (area <= 0F) return@Canvas
        drawBars(bars, viewport, loop, area, inset, colors.primary, colors.tertiary, colors.outlineVariant)
        drawHandle(inset + viewport.xOf(loop.start, area), colors.primary, colors.onPrimary)
        drawHandle(inset + viewport.xOf(loop.end, area), colors.primary, colors.onPrimary)
        playhead?.let { drawPlayhead(it, loop, viewport, area, inset, colors.onSurface) }
        sweep?.let { drawSweep(it.value, colors.primary) }
        if (viewport.zoomed) drawScrollIndicator(viewport, duration, area, inset, colors.onSurface)

        val dragged = when (grip) {
          Grip.START -> loop.start
          Grip.END -> loop.end
          else -> null
        }

        if (dragged != null) {
          val text = textMeasurer.measure(formatTime(dragged), labelStyle)
          val padding = 8.dp.toPx()
          val bubble = Size(text.size.width + padding * 2, text.size.height + padding)
          val x = (inset + viewport.xOf(dragged, area) - bubble.width / 2).coerceIn(0F, size.width - bubble.width)
          val top = 6.dp.toPx()
          drawRoundRect(colors.inverseSurface, Offset(x, top), bubble, CornerRadius(bubble.height / 2))
          drawText(text, topLeft = Offset(x + padding, top + padding / 2))
        }
      }

      HandleNode(startLabel, loop.start, duration, viewport, width, inset) { onLoopChange(it, loop.end) }
      HandleNode(endLabel, loop.end, duration, viewport, width, inset) { onLoopChange(loop.start, it) }
    }

    Text(
      text = stringResource(R.string.user_sound_trim_hint),
      style = MaterialTheme.typography.bodySmall,
      color = colors.onSurfaceVariant,
      modifier = Modifier.padding(start = 16.dp, top = 6.dp),
    )
  }
}

/**
 * An invisible node over an edge of the loop for accessibility services, which set the edge to an exact time.
 */
@Composable
private fun HandleNode(
  label: String,
  seconds: Double,
  duration: Double,
  viewport: TrimViewport,
  width: Float,
  inset: Float,
  onSet: (Double) -> Unit,
) {
  val radius = with(LocalDensity.current) { TOUCH_RADIUS.toPx() }
  Box(
    Modifier
      .offset { IntOffset((inset + viewport.xOf(seconds, width) - radius).roundToInt(), 0) }
      .size(TOUCH_RADIUS * 2, WAVEFORM_HEIGHT)
      .semantics {
        contentDescription = label
        progressBarRangeInfo = ProgressBarRangeInfo(seconds.toFloat(), 0F..duration.toFloat())
        setProgress { value ->
          onSet(value.toDouble())
          true
        }
      },
  )
}

private enum class Grip { START, END, LOOP, VIEW }

private fun gripAt(x: Float, loop: LoopRange, viewport: TrimViewport, width: Float, radius: Float): Grip {
  val start = viewport.xOf(loop.start, width)
  val end = viewport.xOf(loop.end, width)
  val toStart = abs(x - start)
  val toEnd = abs(x - end)
  return when {
    min(toStart, toEnd) <= radius -> if (toStart < toEnd) Grip.START else Grip.END
    x > start && x < end -> Grip.LOOP
    else -> Grip.VIEW
  }
}

/**
 * The span of the file in view, in seconds.
 */
@Stable
private class TrimViewport(private val duration: Double, start: Double, length: Double) {
  var start by mutableDoubleStateOf(start)
    private set
  var length by mutableDoubleStateOf(length)
    private set

  val zoomed: Boolean get() = length < duration - 1e-6

  fun timeAt(x: Float, width: Float): Double = start + x / width * length

  fun xOf(seconds: Double, width: Float): Float = ((seconds - start) / length * width).toFloat()

  /**
   * Scrolls by [seconds] as far as the file allows and returns how far it scrolled.
   */
  fun panBy(seconds: Double): Double {
    val before = start
    show(start + seconds, length)
    return start - before
  }

  fun zoomBy(factor: Float, anchor: Double) {
    if (factor == 1F) return
    val next = (length / factor).coerceIn(min(MIN_VIEW_SECONDS, duration), duration)
    show(anchor - (anchor - start) / length * next, next)
  }

  /**
   * Shows the whole file, or [loop] with a margin when the whole file is in view.
   */
  fun toggle(loop: LoopRange) {
    if (zoomed) show(0.0, duration) else showAround(loop)
  }

  fun showAround(loop: LoopRange) {
    val margin = loop.loopSeconds * LOOP_MARGIN
    show(loop.start - margin, loop.loopSeconds + loop.crossfade + margin * 2)
  }

  private fun show(from: Double, seconds: Double) {
    length = seconds.coerceIn(min(MIN_VIEW_SECONDS, duration), duration)
    start = from.coerceIn(0.0, duration - length)
  }

  companion object {
    fun around(loop: LoopRange, duration: Double) = TrimViewport(duration, 0.0, duration).apply {
      if (duration > WHOLE_FILE_SECONDS) showAround(loop)
    }
  }
}

/**
 * The bars of the waveform for one zoom level, on a time grid fixed to the file's start, so scrolling only moves
 * them. Levels are scaled to the file's loudest peak, so quiet recordings fill the view too.
 */
private class BarCache(private val peaks: FloatArray) {
  private var peaksPerBar = 0.0
  private var bars = FloatArray(0)
  val scale = 1F / max(peaks.maxOrNull() ?: 0F, MIN_SCALED_PEAK)

  fun at(peaksPerBar: Double): FloatArray {
    if (peaksPerBar != this.peaksPerBar) {
      this.peaksPerBar = peaksPerBar
      bars = bucketPeaks(peaks, peaksPerBar)
    }

    return bars
  }
}

private fun DrawScope.drawBars(
  cache: BarCache,
  viewport: TrimViewport,
  loop: LoopRange,
  width: Float,
  inset: Float,
  loopColor: Color,
  tailColor: Color,
  outsideColor: Color,
) {
  val barStep = BAR_STEP.toPx()
  val secondsPerBar = viewport.length / (width / barStep)
  val bars = cache.at(secondsPerBar * AudioScan.PEAKS_PER_SECOND)
  val top = BARS_TOP.toPx()
  val middle = top + (size.height - top - BARS_BOTTOM.toPx()) / 2
  val reach = middle - top
  val loopLeft = inset + viewport.xOf(loop.start, width)
  val loopRight = inset + viewport.xOf(loop.end, width)
  drawRect(loopColor.copy(alpha = SELECTION_ALPHA), Offset(loopLeft, 0F), Size(loopRight - loopLeft, size.height))

  val first = floor(viewport.start / secondsPerBar).toInt().coerceAtLeast(0)
  val last = ceil((viewport.start + viewport.length) / secondsPerBar).toInt().coerceAtMost(bars.lastIndex)
  val tailEnd = loop.end + loop.crossfade
  for (bar in first..last) {
    val time = (bar + 0.5) * secondsPerBar
    val color = when {
      time in loop.start..loop.end -> loopColor
      time in loop.end..tailEnd -> tailColor
      else -> outsideColor
    }

    val x = inset + viewport.xOf(bar * secondsPerBar, width)
    val half = max(1F, (bars[bar] * cache.scale).coerceAtMost(1F) * reach)
    drawRect(color, Offset(x, middle - half), Size(barStep - 1F, half * 2))
  }
}

private fun DrawScope.drawHandle(x: Float, color: Color, onColor: Color) {
  if (x < 0F || x > size.width) return
  val line = 2.dp.toPx()
  drawRect(color, Offset(x - line / 2, 0F), Size(line, size.height))
  val grip = Size(GRIP_WIDTH.toPx(), GRIP_HEIGHT.toPx())
  val top = (size.height - grip.height) / 2
  drawRoundRect(color, Offset(x - grip.width / 2, top), grip, CornerRadius(grip.width / 2))
  val notch = Size(line, grip.height * 0.4F)
  drawRect(onColor, Offset(x - notch.width / 2, top + (grip.height - notch.height) / 2), notch)
}

/**
 * Marks what the preview plays at [position] in the loop. Right after the loop point the crossfade plays the audio
 * after the loop end fading out under the loop start fading in, so a second line follows that tail while it fades.
 */
private fun DrawScope.drawPlayhead(
  position: Float,
  loop: LoopRange,
  viewport: TrimViewport,
  width: Float,
  inset: Float,
  color: Color,
) {
  val elapsed = position * loop.loopSeconds
  val blend = if (loop.crossfade > 0) (elapsed / loop.crossfade).coerceAtMost(1.0) else 1.0
  drawPlayheadLine(inset + viewport.xOf(loop.start + elapsed, width), color, sin(blend * PI / 2).toFloat())
  if (blend < 1.0) {
    drawPlayheadLine(inset + viewport.xOf(loop.end + elapsed, width), color, cos(blend * PI / 2).toFloat())
  }
}

/**
 * A soft band of light at [position], from 0 to 1, across the waveform.
 */
private fun DrawScope.drawSweep(position: Float, color: Color) {
  val band = size.width * SWEEP_WIDTH
  val x = -band + position * (size.width + band)
  drawRect(
    Brush.horizontalGradient(
      listOf(Color.Transparent, color.copy(alpha = SWEEP_ALPHA), Color.Transparent),
      startX = x,
      endX = x + band,
    ),
  )
}

private fun DrawScope.drawPlayheadLine(x: Float, color: Color, alpha: Float) {
  drawRect(color.copy(alpha = alpha), Offset(x - 1.dp.toPx(), 0F), Size(2.dp.toPx(), size.height))
}

private fun DrawScope.drawScrollIndicator(
  viewport: TrimViewport,
  duration: Double,
  width: Float,
  inset: Float,
  color: Color,
) {
  val height = 3.dp.toPx()
  val y = size.height - 8.dp.toPx()
  val radius = CornerRadius(height / 2)
  drawRoundRect(color.copy(alpha = 0.12F), Offset(inset, y), Size(width, height), radius)
  val left = (viewport.start / duration * width).toFloat()
  val thumb = max(height * 2, (viewport.length / duration * width).toFloat())
  drawRoundRect(color.copy(alpha = 0.45F), Offset(inset + left, y), Size(thumb, height), radius)
}

internal fun formatTime(seconds: Double): String {
  val tenths = (seconds * 10).roundToInt()
  return String.format(Locale.getDefault(), "%d:%02d.%d", tenths / 600, tenths / 10 % 60, tenths % 10)
}

private val WAVEFORM_HEIGHT = 200.dp
private val INSET = 16.dp
private val TOUCH_RADIUS = 24.dp
private val EDGE_ZONE = 32.dp
private val BAR_STEP = 3.dp
private val BARS_TOP = 36.dp
private val BARS_BOTTOM = 16.dp
private val GRIP_WIDTH = 10.dp
private val GRIP_HEIGHT = 36.dp
private const val EDGE_PAN = 0.02
private const val SLIDE_STEP = 0.1
private const val SWEEP_MILLIS = 1400
private const val SWEEP_WIDTH = 0.35F
private const val SWEEP_ALPHA = 0.22F
private const val MIN_VIEW_SECONDS = 4.0
private const val WHOLE_FILE_SECONDS = 60.0
private const val LOOP_MARGIN = 0.15
private const val SELECTION_ALPHA = 0.08F
private const val MIN_SCALED_PEAK = 0.05F
