package com.nordinary.hush.ui.presets

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.ShareCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nordinary.hush.R
import com.nordinary.hush.engine.SoundPlayerManager
import com.nordinary.hush.models.Preset
import com.nordinary.hush.models.SoundInfo
import com.nordinary.hush.ui.automation.DeviceChecklistSheet
import com.nordinary.hush.ui.components.ConfirmDialog
import com.nordinary.hush.ui.components.LocalSnackbarHostState
import com.nordinary.hush.ui.components.TextInputDialog
import com.nordinary.hush.ui.components.drawGlow
import com.nordinary.hush.ui.components.drawStars
import com.nordinary.hush.ui.components.softEdge
import com.nordinary.hush.ui.components.starField
import com.nordinary.hush.ui.player.PlayerViewModel
import com.nordinary.hush.ui.theme.LocalSky
import com.nordinary.hush.ui.theme.LocalSkyTime
import com.nordinary.hush.ui.theme.glassOr
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/**
 * The saved presets as cards in their order. Tapping a card plays the preset in place of the mix, with an undo in the
 * snackbar; the handle reorders the cards; the menu edits, copies, shares, deletes, attaches devices and adds shortcuts
 * to a preset.
 */
@Composable
fun PresetsTab(
  contentPadding: PaddingValues,
  modifier: Modifier = Modifier,
  viewModel: PresetsViewModel = hiltViewModel(),
  playerViewModel: PlayerViewModel = hiltViewModel(),
) {
  val presets by viewModel.presets.collectAsStateWithLifecycle()
  val activePresetId by viewModel.activePresetId.collectAsStateWithLifecycle()
  val state by viewModel.state.collectAsStateWithLifecycle()
  val appShortcutIds by viewModel.appShortcutIds.collectAsStateWithLifecycle()
  val snackbar = LocalSnackbarHostState.current
  val resources = LocalResources.current
  val context = LocalContext.current
  val haptics = LocalHapticFeedback.current
  val scope = rememberCoroutineScope()
  var renaming by rememberSaveable { mutableStateOf<Pair<Preset, Set<String>>?>(null) }
  var deleting by rememberSaveable { mutableStateOf<Pair<Preset, Boolean>?>(null) }
  var connecting by rememberSaveable { mutableStateOf<Preset?>(null) }

  LaunchedEffect(viewModel) {
    viewModel.messages.collect { snackbar.showSnackbar(it) }
  }

  val loaded = presets ?: return
  if (loaded.isEmpty()) {
    EmptyPresets(Modifier.padding(contentPadding))
    return
  }

  var items by remember(loaded) { mutableStateOf(loaded) }
  val listState = rememberLazyListState()
  val reorderState = rememberReorderableLazyListState(listState) { from, to ->
    items = items.toMutableList().apply {
      add(indexOfFirst { it.preset.id == to.key }, removeAt(indexOfFirst { it.preset.id == from.key }))
    }
    haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
  }

  fun moveBy(item: PresetsViewModel.PresetItem, offset: Int) {
    val from = items.indexOf(item)
    val to = (from + offset).coerceIn(items.indices)
    if (from == to) return
    items = items.toMutableList().apply { add(to, removeAt(from)) }
    viewModel.move(items.map { it.preset.id })
  }

  LazyColumn(
    state = listState,
    contentPadding = PaddingValues(
      start = 16.dp,
      end = 16.dp,
      top = contentPadding.calculateTopPadding() + 8.dp,
      bottom = contentPadding.calculateBottomPadding() + 16.dp,
    ),
    verticalArrangement = Arrangement.spacedBy(14.dp),
    modifier = modifier.fillMaxSize(),
  ) {
    items(items, key = { it.preset.id }) { item ->
      val preset = item.preset
      val active = preset.id == activePresetId
      ReorderableItem(reorderState, key = preset.id) { dragging ->
        PresetCard(
          item = item,
          active = active,
          status = when {
            !active -> null

            state == SoundPlayerManager.State.PLAYING -> stringResource(R.string.playing)

            state == SoundPlayerManager.State.PAUSING || state == SoundPlayerManager.State.PAUSED ->
              stringResource(R.string.paused)

            else -> null
          },
          playing = active && state == SoundPlayerManager.State.PLAYING,
          dragging = dragging,
          hasAppShortcut = preset.id in appShortcutIds,
          onClick = {
            val paused = state == SoundPlayerManager.State.PAUSING || state == SoundPlayerManager.State.PAUSED
            if (active && state == SoundPlayerManager.State.PLAYING) {
              viewModel.stop()
              return@PresetCard
            }

            if (active && paused) {
              viewModel.resume()
              return@PresetCard
            }

            val replaced = viewModel.play(preset) ?: return@PresetCard
            scope.launch {
              val result = snackbar.showSnackbar(
                message = resources.getString(R.string.playing_preset, preset.name),
                actionLabel = resources.getString(R.string.undo),
                duration = SnackbarDuration.Short,
              )

              if (result == SnackbarResult.ActionPerformed) viewModel.restore(replaced)
            }
          },
          onAction = { action ->
            when (action) {
              PresetAction.EDIT -> playerViewModel.edit(preset)

              PresetAction.PLAY_ON_CONNECT -> connecting = preset

              PresetAction.RENAME -> scope.launch { renaming = preset to viewModel.presetNames() }

              PresetAction.DUPLICATE -> viewModel.duplicate(preset)

              PresetAction.SHARE -> ShareCompat.IntentBuilder(context)
                .setType("text/plain")
                .setChooserTitle(R.string.share)
                .setText(viewModel.shareUrl(preset))
                .startChooser()

              PresetAction.ADD_APP_SHORTCUT -> viewModel.addAppShortcut(preset)

              PresetAction.REMOVE_APP_SHORTCUT -> viewModel.removeAppShortcut(preset)

              PresetAction.PIN -> viewModel.pin(preset)

              PresetAction.DELETE -> scope.launch { deleting = preset to viewModel.hasShortcuts(preset) }
            }
          },
          onMove = { offset -> moveBy(item, offset) },
          dragHandle = {
            if (items.size > 1) {
              IconButton(
                onClick = {},
                modifier = Modifier.draggableHandle(
                  onDragStarted = { haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) },
                  onDragStopped = {
                    haptics.performHapticFeedback(HapticFeedbackType.GestureEnd)
                    viewModel.move(items.map { it.preset.id })
                  },
                ),
              ) {
                Icon(
                  painterResource(R.drawable.sym_drag_indicator),
                  contentDescription = stringResource(R.string.reorder),
                )
              }
            }
          },
        )
      }
    }
  }

  renaming?.let { (preset, names) ->
    val taken = stringResource(R.string.preset_name_taken)
    TextInputDialog(
      title = stringResource(R.string.rename),
      label = stringResource(R.string.name),
      initial = preset.name,
      confirmLabel = stringResource(R.string.save),
      onConfirm = { if (it != preset.name) viewModel.rename(preset, it) },
      onDismiss = { renaming = null },
      validate = { if (it != preset.name && it in names) taken else null },
    )
  }

  connecting?.let { preset -> DeviceChecklistSheet(preset, onDismiss = { connecting = null }) }

  deleting?.let { (preset, hasShortcuts) ->
    ConfirmDialog(
      title = stringResource(R.string.delete_preset, preset.name),
      text = if (hasShortcuts) stringResource(R.string.delete_preset_detail) else null,
      confirmLabel = stringResource(R.string.delete),
      onConfirm = { viewModel.delete(preset) },
      onDismiss = { deleting = null },
    )
  }
}

private enum class PresetAction(@StringRes val label: Int, @DrawableRes val icon: Int) {
  EDIT(R.string.edit_mix, R.drawable.sym_tune),
  PLAY_ON_CONNECT(R.string.play_on_connect, R.drawable.sym_bluetooth),
  RENAME(R.string.rename, R.drawable.sym_edit),
  DUPLICATE(R.string.duplicate, R.drawable.sym_content_copy),
  SHARE(R.string.share, R.drawable.sym_share),
  ADD_APP_SHORTCUT(R.string.add_to_app_shortcuts, R.drawable.sym_app_shortcut),
  REMOVE_APP_SHORTCUT(R.string.remove_from_app_shortcuts, R.drawable.sym_app_shortcut),
  PIN(R.string.add_to_home_screen, R.drawable.sym_add_to_home_screen),
  DELETE(R.string.delete, R.drawable.sym_delete),
}

/**
 * A preset as a card. On a tinted sky the card shows a translucent small sky of its own in the colours of
 * [mixSkyColors], its stars faint until the preset is [active], and glows while it is [playing].
 */
@Composable
private fun PresetCard(
  item: PresetsViewModel.PresetItem,
  active: Boolean,
  playing: Boolean,
  status: String?,
  dragging: Boolean,
  hasAppShortcut: Boolean,
  onClick: () -> Unit,
  onAction: (PresetAction) -> Unit,
  onMove: (offset: Int) -> Unit,
  dragHandle: @Composable () -> Unit,
) {
  val moveUp = stringResource(R.string.move_up)
  val moveDown = stringResource(R.string.move_down)
  val colors = MaterialTheme.colorScheme
  val sky = LocalSky.current?.takeIf { it.tinted && !dragging }
  val mixSky = remember(item.sounds, colors.primary, sky?.dark) {
    if (sky == null) emptyList() else mixSkyColors(item.sounds.map { it.group }, colors.primary, sky.dark)
  }

  val stars = remember(item.preset.id) { starField(MIX_STARS, item.preset.id.hashCode().toLong()) }
  val skyTime = LocalSkyTime.current
  val glow by animateFloatAsState(if (playing && sky != null) 1F else 0F, tween(GLOW_FADE_MILLIS))
  val cardColors = when {
    sky != null && active -> CardDefaults.cardColors(containerColor = sky.pill, contentColor = colors.onSurface)
    active -> CardDefaults.cardColors(colors.primaryContainer, colors.onPrimaryContainer)
    dragging -> CardDefaults.cardColors(containerColor = colors.surfaceContainerHigh)
    else -> CardDefaults.cardColors(containerColor = glassOr(colors.surfaceContainerHigh))
  }
  Card(
    onClick = onClick,
    shape = RoundedCornerShape(CARD_CORNER),
    colors = cardColors,
    elevation = CardDefaults.cardElevation(defaultElevation = if (dragging) 6.dp else 0.dp),
    border = softEdge(cardColors.contentColor),
    modifier = Modifier
      .fillMaxWidth()
      .drawBehind {
        if (glow > 0F) {
          drawGlow(colors.primaryContainer, glow, CARD_GLOW.toPx(), CARD_CORNER.toPx(), skyTime.floatValue)
        }
      }
      .semantics {
        customActions = listOf(
          CustomAccessibilityAction(moveUp) {
            onMove(-1)
            true
          },
          CustomAccessibilityAction(moveDown) {
            onMove(1)
            true
          },
        )
      },
  ) {
    Row(
      Modifier
        .drawBehind {
          if (mixSky.isEmpty() || sky == null) return@drawBehind
          drawMixSky(mixSky, MIX_SKY_ALPHA)
          if (sky.dark) {
            drawStars(
              stars,
              0F,
              0F,
              size.width.toInt(),
              Color.White,
              sky.look.starAlpha * if (active) 1F else STARS_REST_ALPHA,
            )
          }
        }
        .padding(start = 20.dp, end = 4.dp, top = 16.dp, bottom = 16.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(Modifier.weight(1F)) {
        Text(
          text = item.preset.name,
          style = MaterialTheme.typography.titleLarge,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )

        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
          SoundIcons(item.sounds, active)
          if (status != null) {
            Text(
              text = status,
              style = MaterialTheme.typography.labelLarge,
              color = colors.primary,
              maxLines = 1,
              modifier = Modifier.padding(start = 12.dp),
            )
          }
        }

        if (item.devices.isNotEmpty()) DeviceNames(item.devices)
      }

      PresetMenu(item.preset.name, hasAppShortcut, onAction)
      dragHandle()
    }
  }
}

@Composable
private fun DeviceNames(names: List<String>) {
  Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
    Icon(
      painterResource(R.drawable.sym_bluetooth),
      contentDescription = null,
      modifier = Modifier.size(16.dp),
    )

    Text(
      text = names.joinToString(),
      style = MaterialTheme.typography.labelLarge,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
      modifier = Modifier.padding(start = 6.dp),
    )
  }
}

@Composable
private fun SoundIcons(sounds: List<SoundInfo>, active: Boolean) {
  val shown = if (sounds.size > MAX_ICONS) sounds.take(MAX_ICONS - 1) else sounds
  val colors = MaterialTheme.colorScheme
  val container = when {
    LocalSky.current?.tinted == true -> colors.onSurface.copy(
      alpha = if (active) ICON_ACTIVE_ALPHA else ICON_REST_ALPHA,
    )

    active -> colors.primary

    else -> colors.secondaryContainer
  }

  val shape = RoundedCornerShape(8.dp)
  Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    shown.forEach { sound ->
      Surface(shape = shape, color = container, modifier = Modifier.size(ICON_SIZE)) {
        Box(contentAlignment = Alignment.Center) {
          Icon(painterResource(sound.iconRes), contentDescription = null, modifier = Modifier.size(18.dp))
        }
      }
    }

    if (sounds.size > shown.size) {
      Surface(shape = shape, color = container, modifier = Modifier.size(ICON_SIZE)) {
        Box(contentAlignment = Alignment.Center) {
          Text(
            stringResource(R.string.more_count, sounds.size - shown.size),
            style = MaterialTheme.typography.labelMedium,
          )
        }
      }
    }
  }
}

@Composable
private fun PresetMenu(name: String, hasAppShortcut: Boolean, onAction: (PresetAction) -> Unit) {
  var open by remember { mutableStateOf(false) }
  val hidden = if (hasAppShortcut) PresetAction.ADD_APP_SHORTCUT else PresetAction.REMOVE_APP_SHORTCUT
  Box {
    IconButton(onClick = { open = true }) {
      Icon(
        painterResource(R.drawable.sym_more_vert),
        contentDescription = stringResource(R.string.preset_options, name),
      )
    }

    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
      PresetAction.entries.filter { it != hidden }.forEach { action ->
        val delete = action == PresetAction.DELETE
        if (delete) HorizontalDivider(Modifier.padding(vertical = 4.dp))
        DropdownMenuItem(
          text = { Text(stringResource(action.label)) },
          leadingIcon = { Icon(painterResource(action.icon), contentDescription = null) },
          colors = if (delete) {
            MenuDefaults.itemColors(
              textColor = MaterialTheme.colorScheme.error,
              leadingIconColor = MaterialTheme.colorScheme.error,
            )
          } else {
            MenuDefaults.itemColors()
          },
          onClick = {
            open = false
            onAction(action)
          },
        )
      }
    }
  }
}

@Composable
private fun EmptyPresets(modifier: Modifier = Modifier) {
  Column(
    modifier.fillMaxSize().padding(32.dp),
    verticalArrangement = Arrangement.Center,
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Icon(
      painterResource(R.drawable.sym_library_music),
      contentDescription = null,
      tint = MaterialTheme.colorScheme.primary,
      modifier = Modifier.size(48.dp),
    )

    Text(
      text = stringResource(R.string.no_presets),
      style = MaterialTheme.typography.titleLarge,
      modifier = Modifier.padding(top = 16.dp),
    )

    Text(
      text = stringResource(R.string.preset_info__description),
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      textAlign = TextAlign.Center,
      modifier = Modifier.padding(top = 8.dp),
    )
  }
}

private const val MAX_ICONS = 6
private const val MIX_STARS = 14
private const val MIX_SKY_ALPHA = 0.3F
private const val STARS_REST_ALPHA = 0.85F
private const val GLOW_FADE_MILLIS = 500
private const val ICON_REST_ALPHA = 0.1F
private const val ICON_ACTIVE_ALPHA = 0.18F
private val ICON_SIZE = 30.dp
private val CARD_CORNER = 24.dp
private val CARD_GLOW = 8.dp
