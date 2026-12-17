package com.nordinary.hush.ui.sounds

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nordinary.hush.R
import com.nordinary.hush.engine.SoundPlayer
import com.nordinary.hush.models.SoundInfo
import com.nordinary.hush.models.SoundSpeed
import com.nordinary.hush.models.getString
import com.nordinary.hush.ui.components.drawGlow
import com.nordinary.hush.ui.components.softEdge
import com.nordinary.hush.ui.theme.LocalSky
import com.nordinary.hush.ui.theme.LocalSkyTime
import com.nordinary.hush.ui.theme.glassOr
import kotlin.math.roundToInt

fun SoundPlayer.State?.isActive(): Boolean {
  return this != null && this != SoundPlayer.State.STOPPED && this != SoundPlayer.State.STOPPING
}

/**
 * The volume after dragging [dragPx] sideways from [start] on a tile [tileWidthPx] wide: [DRAG_WIDTHS] tile widths
 * cover the whole range.
 */
internal fun draggedVolume(start: Float, dragPx: Float, tileWidthPx: Int): Float {
  if (tileWidthPx <= 0) return start
  return (start + dragPx / (tileWidthPx * DRAG_WIDTHS)).coerceIn(0F, 1F)
}

/**
 * A sound of the library as a rounded tile with its name below. Tapping toggles the sound, holding it opens
 * [onLongClick], and dragging sideways on a playing tile changes its volume, which shows in place of the name
 * meanwhile. A playing tile is lit: on the sky a glow grows with the volume and breathes, on a flat screen a ring
 * shows the volume. A playing tile whose [speed] differs from [SoundSpeed.DEFAULT] shows it in a badge.
 */
@Composable
fun SoundTile(
  sound: SoundInfo,
  state: SoundPlayer.State?,
  volume: Float,
  speed: Int,
  favourite: Boolean,
  onClick: () -> Unit,
  onLongClick: () -> Unit,
  onVolumeChange: (Float) -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val haptics = LocalHapticFeedback.current
  val active = state.isActive()
  val currentVolume by rememberUpdatedState(volume)
  val changeVolume by rememberUpdatedState(onVolumeChange)
  var draggedTo by remember { mutableStateOf<Float?>(null) }
  var dragStart by remember { mutableFloatStateOf(0F) }
  var dragPx by remember { mutableFloatStateOf(0F) }
  var widthPx by remember { mutableIntStateOf(0) }
  val shownVolume = draggedTo ?: volume
  val dragState = rememberDraggableState { delta ->
    dragPx += delta
    val next = draggedVolume(dragStart, dragPx, widthPx)
    if (next.toStep() != draggedTo?.toStep()) haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
    draggedTo = next
    changeVolume(next)
  }

  val colors = MaterialTheme.colorScheme
  val container by animateColorAsState(
    if (active) colors.primaryContainer else glassOr(colors.surfaceContainerHigh),
    tween(LIGHT_MILLIS),
  )

  val lit by animateFloatAsState(if (active) 1F else 0F, tween(LIGHT_MILLIS))
  val percent = (shownVolume * 100).roundToInt()
  val showSpeed = active && sound.speedAdjustable && speed != SoundSpeed.DEFAULT
  val stateText = when {
    showSpeed -> stringResource(R.string.sound_playing_at_speed, percent, speed)
    active -> stringResource(R.string.sound_playing_at, percent)
    else -> stringResource(R.string.sound_stopped)
  }
  val louder = stringResource(R.string.louder)
  val quieter = stringResource(R.string.quieter)
  Column(
    horizontalAlignment = Alignment.CenterHorizontally,
    modifier = modifier
      .onSizeChanged { widthPx = it.width }
      .semantics {
        role = Role.Switch
        stateDescription = stateText
        if (active) {
          customActions = listOf(louder to VOLUME_STEP, quieter to -VOLUME_STEP).map { (label, step) ->
            CustomAccessibilityAction(label) {
              changeVolume((currentVolume + step).coerceIn(0F, 1F))
              true
            }
          }
        }
      }
      .combinedClickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        onClickLabel = stringResource(if (active) R.string.stop else R.string.play),
        onLongClickLabel = stringResource(R.string.sound_options),
        onLongClick = {
          haptics.performHapticFeedback(HapticFeedbackType.LongPress)
          onLongClick()
        },
        onClick = {
          haptics.performHapticFeedback(if (active) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn)
          onClick()
        },
      )
      .draggable(
        state = dragState,
        orientation = Orientation.Horizontal,
        enabled = active,
        onDragStarted = {
          dragStart = currentVolume
          dragPx = 0F
          draggedTo = currentVolume
        },
        onDragStopped = { draggedTo = null },
      ),
  ) {
    val sky = LocalSky.current
    val skyTime = LocalSkyTime.current
    val content = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant
    Box(
      contentAlignment = Alignment.Center,
      modifier = Modifier
        .fillMaxWidth()
        .aspectRatio(1F)
        .drawBehind {
          when {
            lit == 0F -> Unit

            sky == null -> drawVolumeRing(colors.primary, lit, shownVolume)

            else -> drawGlow(
              color = colors.primaryContainer,
              lit = lit,
              reach = size.minDimension * (GLOW_MIN + GLOW_RANGE * shownVolume),
              corner = TILE_CORNER.toPx(),
              skySeconds = skyTime.floatValue,
            )
          }
        }
        .padding(if (sky == null) RING_SPACE else 0.dp)
        .background(container, RoundedCornerShape(TILE_CORNER))
        .border(softEdge(content), RoundedCornerShape(TILE_CORNER)),
    ) {
      if (state == SoundPlayer.State.BUFFERING) {
        LoadingIndicator(Modifier.size(36.dp))
      } else {
        Icon(
          painterResource(sound.iconRes),
          contentDescription = null,
          tint = content,
          modifier = Modifier.size(28.dp),
        )
      }

      if (showSpeed) {
        SpeedBadge(speed, description = null, modifier = Modifier.align(Alignment.TopStart).padding(4.dp))
      }

      if (favourite) {
        Icon(
          painterResource(R.drawable.sym_star_fill),
          contentDescription = stringResource(R.string.favourite),
          tint = colors.primary,
          modifier = Modifier.align(Alignment.TopEnd).size(BADGE_SIZE),
        )
      }
    }

    TileLabel(
      text = if (draggedTo == null) context.getString(sound.name) else stringResource(R.string.volume_percent, percent),
      color = if (active) colors.onSurface else colors.onSurfaceVariant,
      modifier = Modifier.padding(top = 6.dp),
    )
  }
}

/**
 * A label of up to two lines that breaks only between words. It reaches [LABEL_BLEED] into the gap on each side, and
 * its text shrinks, down to [LABEL_MIN_SIZE], until its longest word fits.
 */
@Composable
private fun TileLabel(text: String, color: Color, modifier: Modifier = Modifier) {
  val measurer = rememberTextMeasurer()
  val base = MaterialTheme.typography.labelMedium.copy(hyphens = Hyphens.None, letterSpacing = 0.sp)
  BoxWithConstraints(modifier, contentAlignment = Alignment.TopCenter) {
    val labelWidth = maxWidth + LABEL_BLEED * 2
    val width = with(LocalDensity.current) { labelWidth.roundToPx() }
    val style = remember(text, width, base) {
      val words = text.split(' ')
      generateSequence(base.fontSize) { (it.value - LABEL_SIZE_STEP.value).sp }
        .takeWhile { it >= LABEL_MIN_SIZE }
        .map { base.copy(fontSize = it) }
        .firstOrNull { style -> words.all { measurer.measure(it, style, softWrap = false).size.width <= width } }
        ?: base.copy(fontSize = LABEL_MIN_SIZE)
    }
    Text(
      text = text,
      style = style,
      color = color,
      textAlign = TextAlign.Center,
      minLines = 2,
      maxLines = 2,
      overflow = TextOverflow.Ellipsis,
      modifier = Modifier.requiredWidth(labelWidth),
    )
  }
}

private val LABEL_BLEED = 6.dp
private val LABEL_MIN_SIZE = 10.sp
private val LABEL_SIZE_STEP = 0.5.sp

/**
 * The volume as a line around the tile, for screens without a sky.
 */
private fun DrawScope.drawVolumeRing(color: Color, lit: Float, volume: Float) {
  val stroke = Stroke(width = RING_WIDTH.toPx(), cap = StrokeCap.Round)
  val inset = stroke.width / 2
  val outline = Path().apply {
    addRoundRect(
      RoundRect(
        inset,
        inset,
        size.width - inset,
        size.height - inset,
        CornerRadius(TILE_CORNER.toPx() + RING_SPACE.toPx()),
      ),
    )
  }

  drawPath(outline, color.copy(alpha = 0.2F * lit), style = stroke)
  val measure = PathMeasure().apply { setPath(outline, forceClosed = false) }
  val played = Path()
  measure.getSegment(0F, measure.length * volume, played)
  drawPath(played, color.copy(alpha = lit), style = stroke)
}

private fun Float.toStep(): Int = (this / VOLUME_STEP).roundToInt()

private const val DRAG_WIDTHS = 2F
private const val VOLUME_STEP = 0.1F
private const val LIGHT_MILLIS = 500
private const val GLOW_MIN = 0.08F
private const val GLOW_RANGE = 0.22F
private val TILE_CORNER = 22.dp
private val RING_WIDTH = 3.dp
private val RING_SPACE = 6.dp
private val BADGE_SIZE = 16.dp
