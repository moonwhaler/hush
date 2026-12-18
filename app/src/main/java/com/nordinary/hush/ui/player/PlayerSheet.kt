package com.nordinary.hush.ui.player

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nordinary.hush.R
import com.nordinary.hush.engine.SoundPlayerManager
import com.nordinary.hush.models.SoundSpeed
import com.nordinary.hush.models.getString
import com.nordinary.hush.ui.components.ActionRow
import com.nordinary.hush.ui.components.RowGroup
import com.nordinary.hush.ui.components.RowGroupDefaults
import com.nordinary.hush.ui.components.TextInputDialog
import com.nordinary.hush.ui.components.fadeTop
import com.nordinary.hush.ui.components.rememberExpandedSheetState
import com.nordinary.hush.ui.components.rememberSliderState
import com.nordinary.hush.ui.components.skyBackdrop
import com.nordinary.hush.ui.components.windDown
import com.nordinary.hush.ui.sounds.SoundTuneSheet
import com.nordinary.hush.ui.sounds.SpeedBadge
import com.nordinary.hush.ui.theme.LocalSky
import com.nordinary.hush.ui.theme.glassOr
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/**
 * The player as a bottom sheet.
 */
@Composable
internal fun PlayerSheet(
  viewModel: PlayerViewModel,
  remainingMillis: Long?,
  onAddSound: () -> Unit,
  onDismiss: () -> Unit,
) {
  val sky = LocalSky.current
  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = rememberExpandedSheetState(),
    containerColor = sky?.top ?: BottomSheetDefaults.ContainerColor,
    contentWindowInsets = { WindowInsets.safeDrawing.only(WindowInsetsSides.Top) },
  ) {
    Box(if (sky == null) Modifier else Modifier.skyBackdrop(sun = false).windDown(stars = false)) {
      PlayerContent(viewModel, remainingMillis, onAddSound, Modifier.navigationBarsPadding())
    }
  }
}

/**
 * The playing mix: a moon with the mix's name and the playback controls, main volume, each sound's volume with mute
 * and remove, adding a sound, the sleep timer, the output device, and a random mix and saving the mix as a preset, or
 * saving and discarding while a saved preset is edited.
 */
@Composable
internal fun PlayerContent(
  viewModel: PlayerViewModel,
  remainingMillis: Long?,
  onAddSound: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val state by viewModel.state.collectAsStateWithLifecycle()
  val volume by viewModel.volume.collectAsStateWithLifecycle()
  val sounds by viewModel.sounds.collectAsStateWithLifecycle()
  val preset by viewModel.preset.collectAsStateWithLifecycle()
  val changed by viewModel.changed.collectAsStateWithLifecycle()
  val stopAt by viewModel.stopAtMillis.collectAsStateWithLifecycle()
  val stopStart by viewModel.stopStartMillis.collectAsStateWithLifecycle()
  val ringUsed by viewModel.timerRingUsed.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val haptics = LocalHapticFeedback.current
  val scope = rememberCoroutineScope()
  val output = rememberOutputDevice()
  val playing = state == SoundPlayerManager.State.PLAYING
  var customTimer by rememberSaveable { mutableStateOf(false) }
  var preview by remember { mutableStateOf<Int?>(null) }
  LaunchedEffect(stopAt) { preview = null }
  var presetNames by remember { mutableStateOf<Set<String>?>(null) }
  val askName: () -> Unit = { scope.launch { presetNames = viewModel.presetNames() } }
  var tuneSoundId by rememberSaveable { mutableStateOf<String?>(null) }
  val rowColor = glassOr(RowGroupDefaults.sheetRowColor)
  val scroll = rememberScrollState()

  Column(
    modifier
      .fadeTop(TOP_FADE) { scroll.value > 0 }
      .verticalScroll(scroll)
      .padding(bottom = 16.dp),
  ) {
    val timer = timerStatus(preview, remainingMillis)
    PlayerScene(
      name = preset?.name ?: stringResource(R.string.unsaved_preset),
      status = playerStatus(state = state, soundCount = sounds.size, timer = null, changed = changed),
      timer = timer ?: stringResource(R.string.sleep_timer_hint).takeUnless { changed || ringUsed },
      playing = playing,
      dial = {
        TimerDial(
          remainingMillis = remainingMillis,
          lit = remainingShare(stopStart, stopAt, remainingMillis),
          playing = playing,
          preview = preview,
          state = timer ?: stringResource(R.string.sleep_timer_off_state),
          teach = !ringUsed,
          onPreview = { preview = it },
          onSet = viewModel::setStopOnRing,
        )
      },
      timerActions = {
        if (remainingMillis != null) {
          TextButton(onClick = { viewModel.extendStop(PlayerViewModel.TIMER_EXTENSION) }) {
            Text(stringResource(R.string.sleep_timer_add_five))
          }

          TextButton(onClick = viewModel::clearStop) { Text(stringResource(R.string.sleep_timer_off)) }
        }

        TextButton(onClick = { customTimer = true }) {
          ButtonLabel(R.drawable.sym_timer, stringResource(R.string.sleep_timer_stop_after))
        }
      },
      onStop = viewModel::stop,
      onTogglePlayback = {
        haptics.performHapticFeedback(if (playing) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn)
        viewModel.togglePlayback()
      },
    )

    VolumeRow(
      label = stringResource(R.string.main_volume),
      icon = R.drawable.sym_volume_up,
      volume = volume,
      onChange = viewModel::setVolume,
      showLabel = true,
      modifier = Modifier.padding(start = 12.dp, end = 24.dp, top = 16.dp),
    )

    RowGroup(title = stringResource(R.string.sounds), rowColor = rowColor) {
      sounds.forEach { sound ->
        row {
          val name = context.getString(sound.info.name)
          VolumeRow(
            label = name,
            icon = sound.info.iconRes,
            muted = sound.muted,
            volume = sound.volume,
            onChange = { viewModel.setSoundVolume(sound.info.id, it) },
            iconDescription = stringResource(if (sound.muted) R.string.unmute_sound else R.string.mute_sound, name),
            onIconClick = { viewModel.setSoundMuted(sound.info.id, !sound.muted) },
            enabled = !sound.muted,
            showLabel = true,
            badge = if (sound.info.speedAdjustable && sound.speed != SoundSpeed.DEFAULT) {
              { SpeedBadge(sound.speed, stringResource(R.string.speed_percent, sound.speed)) }
            } else {
              null
            },
            trailing = {
              IconButton(onClick = { tuneSoundId = sound.info.id }) {
                Icon(painterResource(R.drawable.sym_tune), stringResource(R.string.adjust_sound, name))
              }

              IconButton(onClick = { viewModel.remove(sound.info.id) }) {
                Icon(painterResource(R.drawable.sym_close), stringResource(R.string.remove_sound, name))
              }
            },
            modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
          )
        }
      }

      row {
        ActionRow(title = stringResource(R.string.add_sound_to_mix), icon = R.drawable.sym_add, onClick = onAddSound)
      }
    }

    RowGroup(title = stringResource(R.string.output), rowColor = rowColor) {
      row {
        ActionRow(
          title = output.name ?: stringResource(R.string.output_this_phone),
          icon = output.icon,
          onClick = { openOutputSwitcher(context) },
          trailing = { Icon(painterResource(R.drawable.sym_chevron_right), contentDescription = null) },
        )
      }
    }

    Row(
      Modifier.padding(horizontal = 24.dp).padding(top = 24.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      val half = Modifier.weight(1F)
      if (changed) {
        OutlinedButton(onClick = viewModel::revert, modifier = half) {
          Text(stringResource(R.string.revert), maxLines = 1)
        }

        Button(onClick = { viewModel.saveChanges() }, enabled = sounds.isNotEmpty(), modifier = half) {
          ButtonLabel(R.drawable.sym_check, stringResource(R.string.save))
        }
      } else {
        FilledTonalButton(onClick = viewModel::playRandomMix, modifier = half) {
          ButtonLabel(R.drawable.sym_shuffle, stringResource(R.string.random_mix))
        }

        if (preset == null) {
          Button(
            onClick = askName,
            enabled = sounds.isNotEmpty(),
            modifier = half,
          ) { ButtonLabel(R.drawable.sym_playlist_add, stringResource(R.string.save_as_preset)) }
        } else {
          Button(onClick = {}, enabled = false, modifier = half) {
            ButtonLabel(R.drawable.sym_check, stringResource(R.string.mix_saved))
          }
        }
      }
    }

    if (changed) {
      TextButton(
        onClick = askName,
        enabled = sounds.isNotEmpty(),
        modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp),
      ) { Text(stringResource(R.string.save_as_new_preset)) }
    }
  }

  sounds.firstOrNull { it.info.id == tuneSoundId }?.let { sound ->
    SoundTuneSheet(
      sound = sound.info,
      volume = sound.volume,
      speed = sound.speed,
      onVolumeChange = { viewModel.setSoundVolume(sound.info.id, it) },
      onSpeedChange = { viewModel.setSoundSpeed(sound.info.id, it) },
      onDismiss = { tuneSoundId = null },
    )
  }

  if (customTimer) {
    DurationDialog(
      onConfirm = viewModel::scheduleStop,
      onDismiss = { customTimer = false },
    )
  }

  presetNames?.let { names ->
    val taken = stringResource(R.string.preset_name_taken)
    TextInputDialog(
      title = stringResource(if (changed) R.string.save_as_new_preset else R.string.save_as_preset),
      label = stringResource(R.string.name),
      initial = "",
      confirmLabel = stringResource(R.string.save),
      onConfirm = viewModel::saveAsPreset,
      onDismiss = { presetNames = null },
      validate = { if (it in names) taken else null },
    )
  }
}

/**
 * The mix's name, its [status], the [timer] text and the stop and play buttons beside the sleep timer's [dial], or below
 * it where [dialFitsBeside] finds no room, with the [timerActions] in a row below both.
 */
@Composable
private fun PlayerScene(
  name: String,
  status: String,
  timer: String?,
  playing: Boolean,
  dial: @Composable () -> Unit,
  timerActions: @Composable () -> Unit,
  onStop: () -> Unit,
  onTogglePlayback: () -> Unit,
) {
  BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 24.dp).testTag(PLAYER_SCENE_TAG)) {
    val beside = dialFitsBeside(maxWidth, LocalDensity.current.fontScale)
    val mix = @Composable { alignment: Alignment.Horizontal, modifier: Modifier ->
      MixHeader(name, status, timer, playing, alignment, onStop, onTogglePlayback, modifier)
    }

    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
      if (beside) {
        Row(horizontalArrangement = Arrangement.spacedBy(DIAL_GAP)) {
          mix(Alignment.Start, Modifier.weight(1F).align(Alignment.CenterVertically))
          dial()
        }
      } else {
        dial()
        mix(Alignment.CenterHorizontally, Modifier)
      }

      Row(
        Modifier.padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
      ) { timerActions() }
    }
  }
}

/**
 * Whether a scene [width] wide has room for the mix's name and buttons beside the dial at the system's [fontScale].
 */
internal fun dialFitsBeside(width: Dp, fontScale: Float): Boolean =
  width - DIAL_SIZE - DIAL_GAP >= MIN_HEADER_WIDTH * fontScale

/**
 * The playing mix in words, with the stop and play buttons. The [timer] text is always one line high, also while it is
 * empty, and shrinks rather than wraps, so nothing moves while the dial is dragged.
 */
@Composable
private fun MixHeader(
  name: String,
  status: String,
  timer: String?,
  playing: Boolean,
  alignment: Alignment.Horizontal,
  onStop: () -> Unit,
  onTogglePlayback: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val textAlign = if (alignment == Alignment.Start) TextAlign.Start else TextAlign.Center
  Column(modifier, horizontalAlignment = alignment) {
    Text(
      text = name,
      style = MaterialTheme.typography.headlineSmall,
      textAlign = textAlign,
      maxLines = 3,
      overflow = TextOverflow.Ellipsis,
    )

    val statusStyle = MaterialTheme.typography.bodyMedium
    val statusColor = MaterialTheme.colorScheme.onSurfaceVariant
    Text(text = status, style = statusStyle, color = statusColor, textAlign = textAlign)
    Text(
      text = timer.orEmpty(),
      style = statusStyle,
      color = statusColor,
      textAlign = textAlign,
      maxLines = 1,
      autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = statusStyle.fontSize),
      modifier = Modifier
        .height(with(LocalDensity.current) { statusStyle.lineHeight.toDp() })
        .wrapContentHeight(unbounded = true),
    )

    Row(
      Modifier.padding(top = 12.dp),
      horizontalArrangement = Arrangement.spacedBy(16.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      FilledTonalIconButton(onClick = onStop) {
        Icon(painterResource(R.drawable.sym_stop_fill), contentDescription = stringResource(R.string.stop))
      }

      FilledIconButton(
        onClick = onTogglePlayback,
        shapes = IconButtonDefaults.shapes(),
        modifier = Modifier.size(IconButtonDefaults.mediumContainerSize()),
      ) {
        Icon(
          painterResource(if (playing) R.drawable.sym_pause_fill else R.drawable.sym_play_arrow_fill),
          contentDescription = stringResource(if (playing) R.string.pause else R.string.play),
          modifier = Modifier.size(IconButtonDefaults.mediumIconSize),
        )
      }
    }
  }
}

@Composable
private fun ButtonLabel(@DrawableRes icon: Int, text: String) {
  Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(18.dp))
  Spacer(Modifier.width(8.dp))
  Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

internal const val PLAYER_SCENE_TAG = "playerScene"

private val TOP_FADE = 24.dp
private val DIAL_GAP = 12.dp
private val MIN_HEADER_WIDTH = 130.dp

@Composable
private fun VolumeRow(
  label: String,
  icon: Int,
  volume: Float,
  onChange: (Float) -> Unit,
  modifier: Modifier = Modifier,
  iconDescription: String? = null,
  onIconClick: (() -> Unit)? = null,
  muted: Boolean = false,
  enabled: Boolean = true,
  showLabel: Boolean = false,
  badge: @Composable (() -> Unit)? = null,
  trailing: @Composable (() -> Unit)? = null,
) {
  val state = rememberSliderState(volume)
  val percent = stringResource(R.string.percent, (state.value * 100).roundToInt())
  Row(modifier, verticalAlignment = Alignment.CenterVertically) {
    if (onIconClick != null) {
      BadgedBox(
        badge = {
          Badge(
            containerColor = if (muted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
            contentColor = if (muted) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onSecondary,
            modifier = Modifier.offset((-8).dp, 8.dp),
          ) {
            Icon(
              painterResource(if (muted) R.drawable.sym_volume_off else R.drawable.sym_volume_up),
              contentDescription = null,
              modifier = Modifier.size(12.dp),
            )
          }
        },
      ) {
        FilledTonalIconButton(onClick = onIconClick) { Icon(painterResource(icon), iconDescription) }
      }
    } else {
      Icon(
        painterResource(icon),
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(12.dp),
      )
    }

    Column(Modifier.weight(1F).padding(start = 8.dp)) {
      if (showLabel) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.weight(1F),
          ) {
            Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1F, fill = false))
            badge?.invoke()
          }

          Text(percent, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
      }

      Slider(
        state = state,
        onValueChange = {
          state.value = it
          onChange(it)
        },
        enabled = enabled,
        modifier = Modifier.semantics { contentDescription = label },
      )
    }

    trailing?.let { Row(Modifier.align(Alignment.Bottom)) { it() } }
  }
}

@Composable
private fun DurationDialog(onConfirm: (Duration) -> Unit, onDismiss: () -> Unit) {
  var steps by rememberSaveable { mutableFloatStateOf(DEFAULT_CUSTOM_STEPS) }
  val slider = rememberSliderState(steps, steps = MAX_CUSTOM_STEPS.toInt() - 2, valueRange = 1F..MAX_CUSTOM_STEPS)
  val duration = (steps.roundToInt() * CUSTOM_STEP_MINUTES).minutes
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.sleep_timer_stop_after)) },
    text = {
      Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(formatDuration(duration), style = MaterialTheme.typography.displaySmall)
        Spacer(Modifier.size(16.dp))
        val label = stringResource(R.string.sleep_timer_stop_after)
        Slider(
          state = slider,
          onValueChange = {
            slider.value = it
            steps = it
          },
          modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
        )
      }
    },
    confirmButton = {
      TextButton(
        onClick = {
          onConfirm(duration)
          onDismiss()
        },
      ) { Text(stringResource(R.string.okay)) }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
  )
}

/**
 * The sleep timer's part of the status: the [preview] minutes being dragged, else the [remainingMillis], or null
 * without a timer.
 */
@Composable
private fun timerStatus(preview: Int?, remainingMillis: Long?): String? = when {
  preview == 0 -> stringResource(R.string.sleep_timer_off_state)
  preview != null -> stringResource(R.string.stops_in, formatDuration(preview.minutes))
  remainingMillis != null -> stringResource(R.string.stops_in, formatRemaining(remainingMillis))
  else -> null
}

@Composable
private fun formatDuration(duration: Duration): String {
  val minutes = duration.inWholeMinutes.toInt()
  return when {
    minutes < 60 -> stringResource(R.string.minutes_short, minutes)
    minutes % 60 == 0 -> stringResource(R.string.hours_short, minutes / 60)
    else -> stringResource(R.string.hours_minutes_short, minutes / 60, minutes % 60)
  }
}

private const val CUSTOM_STEP_MINUTES = 5
private const val DEFAULT_CUSTOM_STEPS = 24F
private const val MAX_CUSTOM_STEPS = 96F
