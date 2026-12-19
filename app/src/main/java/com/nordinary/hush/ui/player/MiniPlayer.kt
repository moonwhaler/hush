package com.nordinary.hush.ui.player

import android.text.format.DateUtils
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.nordinary.hush.R
import com.nordinary.hush.engine.SoundPlayerManager
import com.nordinary.hush.ui.components.LocalSnackbarHostState
import com.nordinary.hush.ui.components.barColor
import com.nordinary.hush.ui.components.frosted
import com.nordinary.hush.ui.theme.glassOr
import com.nordinary.hush.ui.theme.pillOr
import kotlinx.coroutines.delay
import kotlin.math.ceil

/**
 * A bar with the playing mix that shows while sounds play or are paused. Tapping it opens the player sheet.
 */
@Composable
fun MiniPlayer(
  onAddSound: () -> Unit,
  modifier: Modifier = Modifier,
  viewModel: PlayerViewModel = hiltViewModel(),
) {
  val state by viewModel.state.collectAsStateWithLifecycle()
  val sounds by viewModel.sounds.collectAsStateWithLifecycle()
  val preset by viewModel.preset.collectAsStateWithLifecycle()
  val changed by viewModel.changed.collectAsStateWithLifecycle()
  val stopAt by viewModel.stopAtMillis.collectAsStateWithLifecycle()
  val stopStart by viewModel.stopStartMillis.collectAsStateWithLifecycle()
  val remaining = rememberRemainingMillis(stopAt)
  val snackbar = LocalSnackbarHostState.current
  val haptics = LocalHapticFeedback.current
  val sheetOpen by viewModel.isSheetOpen.collectAsStateWithLifecycle()
  val visible = state.isShown
  val playing = state == SoundPlayerManager.State.PLAYING

  LaunchedEffect(viewModel) {
    viewModel.messages.collect { snackbar.showSnackbar(it) }
  }

  // A sheet that was open when the sounds ended stays closed for the next mix.
  var wasVisible by remember { mutableStateOf(false) }
  LaunchedEffect(visible) {
    if (wasVisible && !visible) viewModel.closeSheet()
    wasVisible = visible
  }

  AnimatedVisibility(
    visible = visible,
    enter = expandVertically(tween(APPEAR_MILLIS)) + fadeIn(tween(APPEAR_MILLIS)),
    exit = shrinkVertically(tween(APPEAR_MILLIS)) + fadeOut(tween(APPEAR_MILLIS)),
    modifier = modifier,
  ) {
    val shape = RoundedCornerShape(28.dp)
    Surface(
      onClick = viewModel::openSheet,
      shape = shape,
      color = barColor(MaterialTheme.colorScheme.secondaryContainer),
      modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp).frosted(shape),
    ) {
      Row(
        Modifier.padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        SoundIcons(sounds.take(3).map { it.info.iconRes }, pillOr(MaterialTheme.colorScheme.secondaryContainer))
        Column(Modifier.weight(1F).padding(horizontal = 12.dp)) {
          Text(
            text = preset?.name ?: stringResource(R.string.unsaved_preset),
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )

          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (remaining != null) MiniTimer(remaining, remainingShare(stopStart, stopAt, remaining))

            Text(
              text = playerStatus(
                state = state,
                soundCount = sounds.size,
                timer = remaining?.let { stringResource(R.string.stops_in, formatRemaining(it)) },
                changed = changed,
              ),
              style = MaterialTheme.typography.bodySmall,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }

        FilledIconButton(
          onClick = {
            haptics.performHapticFeedback(if (playing) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn)
            viewModel.togglePlayback()
          },
        ) {
          Icon(
            painterResource(if (playing) R.drawable.sym_pause_fill else R.drawable.sym_play_arrow_fill),
            contentDescription = stringResource(if (playing) R.string.pause else R.string.play),
          )
        }

        IconButton(onClick = viewModel::stop) {
          Icon(painterResource(R.drawable.sym_stop_fill), contentDescription = stringResource(R.string.stop))
        }
      }
    }
  }

  if (sheetOpen && visible) {
    PlayerSheet(
      viewModel = viewModel,
      remainingMillis = remaining,
      onAddSound = {
        viewModel.closeSheet()
        onAddSound()
      },
      onDismiss = viewModel::closeSheet,
    )
  }
}

/**
 * The player as a pane beside the tabs on wide screens, shown while sounds play or are paused.
 */
@Composable
fun PlayerPanel(
  onAddSound: () -> Unit,
  modifier: Modifier = Modifier,
  viewModel: PlayerViewModel = hiltViewModel(),
) {
  val state by viewModel.state.collectAsStateWithLifecycle()
  val stopAt by viewModel.stopAtMillis.collectAsStateWithLifecycle()
  val remaining = rememberRemainingMillis(stopAt)
  val snackbar = LocalSnackbarHostState.current

  LaunchedEffect(viewModel) {
    viewModel.messages.collect { snackbar.showSnackbar(it) }
  }

  AnimatedVisibility(
    visible = state.isShown,
    enter = expandHorizontally() + fadeIn(),
    exit = shrinkHorizontally() + fadeOut(),
    modifier = modifier,
  ) {
    Surface(
      shape = RoundedCornerShape(28.dp),
      color = glassOr(MaterialTheme.colorScheme.surfaceContainerLow),
      contentColor = MaterialTheme.colorScheme.onSurface,
      modifier = Modifier
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.End))
        .padding(12.dp)
        .width(PANEL_WIDTH)
        .fillMaxHeight(),
    ) {
      PlayerContent(viewModel, remaining, onAddSound, Modifier.padding(top = 24.dp))
    }
  }
}

private val PANEL_WIDTH = 400.dp

private const val APPEAR_MILLIS = 450

/**
 * The share of a sleep timer that is left: [remainingMillis] of the time between [startMillis] and [stopAtMillis].
 * No timer, or one without a known start, counts as just set.
 */
internal fun remainingShare(startMillis: Long?, stopAtMillis: Long?, remainingMillis: Long?): Float {
  if (stopAtMillis == null || remainingMillis == null) return 1F
  val total = stopAtMillis - (startMillis ?: return 1F)
  if (total <= 0) return 1F
  return (remainingMillis.toFloat() / total).coerceIn(0F, 1F)
}

internal val SoundPlayerManager.State.isShown: Boolean
  get() = this != SoundPlayerManager.State.STOPPED && this != SoundPlayerManager.State.STOPPING

/**
 * "Changed" while the mix differs from its saved preset, else the number of sounds unless paused; then "Paused" when
 * paused and the [timer] text when there is one.
 */
@Composable
internal fun playerStatus(
  state: SoundPlayerManager.State,
  soundCount: Int,
  timer: String?,
  changed: Boolean,
): String {
  val paused = state == SoundPlayerManager.State.PAUSING || state == SoundPlayerManager.State.PAUSED
  val parts = buildList {
    when {
      changed -> add(stringResource(R.string.mix_changed))
      !paused -> add(pluralStringResource(R.plurals.sound_count, soundCount, soundCount))
    }
    if (paused) add(stringResource(R.string.paused))
    if (timer != null) add(timer)
  }
  return parts.joinToString(" · ")
}

internal fun formatRemaining(millis: Long): String = DateUtils.formatElapsedTime(ceil(millis / 1000.0).toLong())

/**
 * The milliseconds left until [stopAtMillis], updated every second, or null when nothing is scheduled.
 */
@Composable
internal fun rememberRemainingMillis(stopAtMillis: Long?): Long? {
  var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
  val lifecycle = LocalLifecycleOwner.current.lifecycle
  LaunchedEffect(stopAtMillis, lifecycle) {
    if (stopAtMillis == null) return@LaunchedEffect
    lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
      while (true) {
        now = System.currentTimeMillis()
        delay((stopAtMillis - now).mod(1000L) + 1)
      }
    }
  }

  return stopAtMillis?.let { it - now }?.takeIf { it > 0 }
}

@Composable
private fun SoundIcons(icons: List<Int>, borderColor: Color) {
  Row(horizontalArrangement = Arrangement.spacedBy((-12).dp)) {
    icons.forEach { icon ->
      Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(36.dp).border(2.dp, borderColor, CircleShape),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(18.dp))
        }
      }
    }
  }
}
