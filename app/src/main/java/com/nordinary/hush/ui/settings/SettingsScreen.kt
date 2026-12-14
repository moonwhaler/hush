package com.nordinary.hush.ui.settings

import androidx.annotation.DrawableRes
import androidx.annotation.Keep
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nordinary.hush.BuildConfig
import com.nordinary.hush.R
import com.nordinary.hush.repository.UserSoundSource
import com.nordinary.hush.ui.automation.AutomationPage
import com.nordinary.hush.ui.components.ActionRow
import com.nordinary.hush.ui.components.DetailScaffold
import com.nordinary.hush.ui.components.LocalSnackbarHostState
import com.nordinary.hush.ui.components.RowGroup
import com.nordinary.hush.ui.sounds.SoundActions
import com.nordinary.hush.ui.theme.ColorSource
import com.nordinary.hush.ui.theme.ThemeMode
import kotlinx.serialization.Serializable

/**
 * A settings page, listed on the [parent] page or, without one, on the settings hub.
 */
@Keep
@Serializable
enum class SettingsPage(@StringRes val title: Int, @DrawableRes val icon: Int, val parent: SettingsPage? = null) {
  APPEARANCE(R.string.appearance, R.drawable.sym_palette),
  PLAYBACK(R.string.playback, R.drawable.sym_tune),
  PRESETS(R.string.presets, R.drawable.sym_library_music),
  SOUNDS(R.string.sounds, R.drawable.sym_graphic_eq),
  ALARMS(R.string.alarms, R.drawable.sym_alarm),
  AUTOMATION(R.string.automation, R.drawable.sym_bluetooth),
  BACKUP(R.string.backup_and_restore, R.drawable.sym_settings_backup_restore),
  ABOUT(R.string.about, R.drawable.sym_info),
  RECORDINGS(R.string.recordings, R.drawable.sym_mic, parent = SOUNDS),
  IMPORTS(R.string.imported_sounds, R.drawable.sym_upload_file, parent = SOUNDS),
  FREESOUND_SOUNDS(R.string.from_freesound, R.drawable.sym_cloud, parent = SOUNDS),
  FREESOUND(R.string.freesound, R.drawable.sym_travel_explore, parent = SOUNDS),
}

@Composable
fun SettingsScreen(onBack: () -> Unit, onOpen: (SettingsPage) -> Unit, viewModel: SettingsViewModel = hiltViewModel()) {
  val summaries = pageSummaries(viewModel)

  DetailScaffold(title = stringResource(R.string.settings), onBack = onBack) { padding ->
    LazyColumn(contentPadding = padding) {
      item {
        RowGroup {
          SettingsPage.entries.filter { it.parent == null && it != SettingsPage.ABOUT }.forEach { page ->
            row { HubRow(page, summaries[page], onOpen) }
          }
        }
      }

      item {
        Spacer(Modifier.height(16.dp))
        RowGroup { row { HubRow(SettingsPage.ABOUT, summaries[SettingsPage.ABOUT], onOpen) } }
        Spacer(Modifier.height(24.dp))
      }
    }
  }
}

/**
 * The summary of each page's current values, shown under its title where the page is listed.
 */
@Composable
internal fun pageSummaries(viewModel: SettingsViewModel): Map<SettingsPage, String?> {
  val appearance by viewModel.appearance.collectAsStateWithLifecycle()
  val playback by viewModel.playback.collectAsStateWithLifecycle()
  val alarms by viewModel.alarms.collectAsStateWithLifecycle()
  val freesoundKey by viewModel.freesoundApiKey.collectAsStateWithLifecycle()
  val lastBackupAt by viewModel.lastBackupAt.collectAsStateWithLifecycle()
  val automation by viewModel.automation.collectAsStateWithLifecycle()

  return mapOf(
    SettingsPage.APPEARANCE to stringResource(
      R.string.summary_pair,
      stringResource(appearance.mode.label),
      when (val source = appearance.colorSource) {
        ColorSource.Wallpaper -> stringResource(R.string.color_source_wallpaper)
        is ColorSource.Palette -> stringResource(source.palette.label)
        is ColorSource.Custom -> stringResource(R.string.color_source_custom)
      },
    ),
    SettingsPage.PLAYBACK to playback?.let {
      stringResource(
        R.string.summary_pair,
        stringResource(R.string.fade_in_summary, it.fadeInSeconds),
        stringResource(R.string.fade_out_summary, it.fadeOutSeconds),
      )
    },
    SettingsPage.PRESETS to stringResource(R.string.presets_settings_summary),
    SettingsPage.SOUNDS to stringResource(R.string.sounds_settings_summary),
    SettingsPage.FREESOUND to stringResource(
      if (freesoundKey == null) R.string.freesound_api_key_not_set else R.string.freesound_api_key_set,
    ),
    SettingsPage.ALARMS to alarms?.let {
      stringResource(R.string.alarms_settings_summary, it.snoozeMinutes, it.ringerMaxMinutes)
    },
    SettingsPage.AUTOMATION to automation?.let {
      when {
        !it.enabled -> stringResource(R.string.automation_off)
        it.devices == 0 -> stringResource(R.string.automation_no_devices)
        else -> pluralStringResource(R.plurals.automation_device_count, it.devices, it.devices)
      }
    },
    SettingsPage.BACKUP to
      (
        lastBackupAt?.let { stringResource(R.string.backup_last, formatTime(it)) }
          ?: stringResource(R.string.backup_never)
        ),
    SettingsPage.ABOUT to stringResource(R.string.version_summary, BuildConfig.VERSION_NAME),
  )
}

@Composable
internal fun HubRow(page: SettingsPage, summary: String?, onOpen: (SettingsPage) -> Unit) {
  NavRow(stringResource(page.title), summary, page.icon, onClick = { onOpen(page) })
}

/**
 * A row with its [icon] on a tinted circle; [chevron] marks a row that opens a screen rather than a sheet.
 */
@Composable
internal fun NavRow(
  title: String,
  summary: String?,
  @DrawableRes icon: Int,
  onClick: () -> Unit,
  chevron: Boolean = true,
) {
  ActionRow(
    title = title,
    summary = summary,
    onClick = onClick,
    trailing = if (chevron) {
      {
        Icon(
          painterResource(R.drawable.sym_chevron_right),
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    } else {
      null
    },
    modifier = Modifier.padding(vertical = 4.dp),
    leading = {
      Box(
        Modifier.size(40.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          painterResource(icon),
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onPrimaryContainer,
          modifier = Modifier.size(22.dp),
        )
      }
    },
  )
}

@Composable
fun SettingsPageScreen(
  page: SettingsPage,
  onBack: () -> Unit,
  onOpen: (SettingsPage) -> Unit,
  onOpenLicenses: () -> Unit,
  soundActions: SoundActions,
  viewModel: SettingsViewModel = hiltViewModel(),
) {
  val snackbar = LocalSnackbarHostState.current
  val resources = LocalResources.current
  LaunchedEffect(viewModel) {
    viewModel.messages.collect { snackbar.showSnackbar(resources.getString(it)) }
  }

  DetailScaffold(title = stringResource(page.title), onBack = onBack) { padding ->
    LazyColumn(contentPadding = padding) {
      item {
        when (page) {
          SettingsPage.APPEARANCE -> AppearancePage(viewModel)
          SettingsPage.PLAYBACK -> PlaybackPage(viewModel)
          SettingsPage.PRESETS -> PresetsPage(viewModel)
          SettingsPage.SOUNDS -> SoundsPage(viewModel, onOpen, soundActions.browsePacks)
          SettingsPage.RECORDINGS -> UserSoundsPage(UserSoundSource.RECORDING, soundActions)
          SettingsPage.IMPORTS -> UserSoundsPage(UserSoundSource.IMPORT, soundActions)
          SettingsPage.FREESOUND_SOUNDS -> UserSoundsPage(UserSoundSource.FREESOUND, soundActions)
          SettingsPage.FREESOUND -> FreesoundPage(viewModel)
          SettingsPage.ALARMS -> AlarmsPage(viewModel)
          SettingsPage.AUTOMATION -> AutomationPage()
          SettingsPage.BACKUP -> BackupPage()
          SettingsPage.ABOUT -> AboutPage(viewModel, onOpenLicenses)
        }

        Spacer(Modifier.height(24.dp))
      }
    }
  }
}

val ThemeMode.label: Int
  get() = when (this) {
    ThemeMode.SYSTEM -> R.string.app_theme_system_default
    ThemeMode.LIGHT -> R.string.app_theme_light
    ThemeMode.DARK -> R.string.app_theme_dark
  }
