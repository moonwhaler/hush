package com.nordinary.hush.ui.home

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.window.core.layout.WindowSizeClass.Companion.WIDTH_DP_EXPANDED_LOWER_BOUND
import androidx.window.core.layout.WindowSizeClass.Companion.WIDTH_DP_MEDIUM_LOWER_BOUND
import com.nordinary.hush.R
import com.nordinary.hush.repository.SettingsRepository.HomeTab
import com.nordinary.hush.ui.alarms.AlarmsTab
import com.nordinary.hush.ui.components.LocalFrostSource
import com.nordinary.hush.ui.components.LocalSnackbarHostState
import com.nordinary.hush.ui.components.barColor
import com.nordinary.hush.ui.components.fadeBottom
import com.nordinary.hush.ui.components.frosted
import com.nordinary.hush.ui.components.rememberMinuteOfDay
import com.nordinary.hush.ui.components.skyBackdrop
import com.nordinary.hush.ui.player.MiniPlayer
import com.nordinary.hush.ui.player.PlayerPanel
import com.nordinary.hush.ui.presets.PresetsTab
import com.nordinary.hush.ui.sounds.SoundActions
import com.nordinary.hush.ui.sounds.SoundsCollapseAction
import com.nordinary.hush.ui.sounds.SoundsSearchAction
import com.nordinary.hush.ui.sounds.SoundsTab
import com.nordinary.hush.ui.theme.skyTopAppBarColors
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import java.time.LocalTime

private enum class TabItem(
  val tab: HomeTab,
  @StringRes val label: Int,
  @DrawableRes val icon: Int,
  @DrawableRes val selectedIcon: Int,
  val hasFab: Boolean,
) {
  SOUNDS(HomeTab.SOUNDS, R.string.sounds, R.drawable.sym_graphic_eq, R.drawable.sym_graphic_eq_fill, hasFab = true),
  PRESETS(
    HomeTab.PRESETS,
    R.string.presets,
    R.drawable.sym_library_music,
    R.drawable.sym_library_music_fill,
    hasFab = false,
  ),
  ALARMS(HomeTab.ALARMS, R.string.alarms, R.drawable.sym_alarm, R.drawable.sym_alarm_fill, hasFab = true),
}

@Composable
fun HomeScreen(
  tab: HomeTab,
  onTabChange: (HomeTab) -> Unit,
  focusedAlarmId: Int?,
  onAlarmFocused: () -> Unit,
  soundActions: SoundActions,
  onOpenSettings: () -> Unit,
  viewModel: HomeViewModel = hiltViewModel(),
) {
  LaunchedEffect(tab) { viewModel.onTabShown(tab) }
  val current = TabItem.entries.first { it.tab == tab }
  val sizeClass = currentWindowAdaptiveInfoV2().windowSizeClass
  val wide = sizeClass.isWidthAtLeastBreakpoint(WIDTH_DP_EXPANDED_LOWER_BOUND)
  val rail = sizeClass.isWidthAtLeastBreakpoint(WIDTH_DP_MEDIUM_LOWER_BOUND)
  val hour = rememberMinuteOfDay() / 60
  val title = if (tab == HomeTab.SOUNDS) greetingRes(hour) else current.label
  val frostSource = rememberHazeState()
  Row(Modifier.fillMaxSize().skyBackdrop()) {
    if (rail) {
      NavigationRail(containerColor = Color.Transparent) {
        TabItem.entries.forEach { item ->
          val selected = item.tab == tab
          NavigationRailItem(
            selected = selected,
            onClick = { onTabChange(item.tab) },
            icon = { TabIcon(item, selected) },
            label = { Text(stringResource(item.label)) },
          )
        }
      }
    }

    Scaffold(
      modifier = Modifier.weight(1F),
      containerColor = Color.Transparent,
      contentColor = MaterialTheme.colorScheme.onBackground,
      topBar = {
        TopAppBar(
          title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
              if (tab == HomeTab.SOUNDS) {
                Icon(
                  painterResource(R.drawable.sym_hush),
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(28.dp),
                )
                Spacer(Modifier.width(10.dp))
              }
              Text(stringResource(title))
            }
          },
          actions = {
            if (tab == HomeTab.SOUNDS) {
              SoundsCollapseAction()
              SoundsSearchAction()
            }
            IconButton(onClick = onOpenSettings) {
              Icon(painterResource(R.drawable.sym_settings), contentDescription = stringResource(R.string.settings))
            }
          },
          colors = skyTopAppBarColors(),
        )
      },
      snackbarHost = {
        SnackbarHost(
          LocalSnackbarHostState.current,
          Modifier.padding(bottom = if (current.hasFab) FAB_CLEARANCE else 0.dp),
        )
      },
      bottomBar = {
        CompositionLocalProvider(LocalFrostSource provides frostSource) {
          Column(Modifier.windowInsetsPadding(WindowInsets.navigationBars)) {
            if (!wide) MiniPlayer(onAddSound = { onTabChange(HomeTab.SOUNDS) })
            if (!rail) TabsPill(selected = tab, onSelect = onTabChange)
          }
        }
      },
    ) { padding ->
      // Lists end at the clear top bar, scroll on below the floating bars and fade out there.
      val below = PaddingValues(bottom = padding.calculateBottomPadding())
      Box(
        Modifier
          .padding(top = padding.calculateTopPadding())
          .clipToBounds()
          .fadeBottom(below.calculateBottomPadding())
          .hazeSource(frostSource),
      ) {
        when (tab) {
          HomeTab.SOUNDS -> SoundsTab(soundActions, contentPadding = below)
          HomeTab.PRESETS -> PresetsTab(contentPadding = below)
          HomeTab.ALARMS -> AlarmsTab(focusedAlarmId, onAlarmFocused, contentPadding = below)
        }
      }
    }

    if (wide) PlayerPanel(onAddSound = { onTabChange(HomeTab.SOUNDS) })
  }
}

/**
 * The tabs as a rounded bar that floats above the screen's content.
 */
@Composable
private fun TabsPill(selected: HomeTab, onSelect: (HomeTab) -> Unit) {
  Surface(
    shape = CircleShape,
    color = barColor(MaterialTheme.colorScheme.surfaceContainer),
    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp).frosted(CircleShape),
  ) {
    Row(Modifier.padding(6.dp).selectableGroup()) {
      TabItem.entries.forEach { item ->
        val active = item.tab == selected
        val container by animateColorAsState(
          if (active) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
          tween(TAB_FADE_MILLIS),
        )

        val content = with(MaterialTheme.colorScheme) { if (active) onSecondaryContainer else onSurfaceVariant }
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          modifier = Modifier
            .weight(1F)
            .clip(CircleShape)
            .background(container)
            .selectable(selected = active, role = Role.Tab, onClick = { onSelect(item.tab) })
            .padding(vertical = 8.dp),
        ) {
          CompositionLocalProvider(LocalContentColor provides content) {
            TabIcon(item, active)
            Text(stringResource(item.label), style = MaterialTheme.typography.labelMedium, maxLines = 1)
          }
        }
      }
    }
  }
}

@Composable
private fun TabIcon(item: TabItem, selected: Boolean) {
  Icon(painterResource(if (selected) item.selectedIcon else item.icon), contentDescription = null)
}

private const val TAB_FADE_MILLIS = 300

/**
 * The height of a tab's floating action button and its margin, so snackbars show above the button.
 */
private val FAB_CLEARANCE = 72.dp
