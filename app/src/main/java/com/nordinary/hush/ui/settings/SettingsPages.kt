package com.nordinary.hush.ui.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nordinary.hush.BuildConfig
import com.nordinary.hush.R
import com.nordinary.hush.models.SoundGroup
import com.nordinary.hush.models.SoundInfo
import com.nordinary.hush.models.getString
import com.nordinary.hush.repository.SettingsRepository
import com.nordinary.hush.ui.components.ActionRow
import com.nordinary.hush.ui.components.ConfirmDialog
import com.nordinary.hush.ui.components.RowGroup
import com.nordinary.hush.ui.components.SliderRow
import com.nordinary.hush.ui.components.SwitchRow
import com.nordinary.hush.ui.components.rememberOpenUrl
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

@Composable
internal fun PlaybackPage(viewModel: SettingsViewModel) {
  val playback by viewModel.playback.collectAsStateWithLifecycle()
  val isPlaying by viewModel.isPlaying.collectAsStateWithLifecycle()
  val settings = playback ?: return
  val seconds = @Composable { value: Int -> stringResource(R.string.seconds_value, value) }

  RowGroup(title = stringResource(R.string.fades)) {
    row {
      SliderRow(
        title = stringResource(R.string.sound_fade_in_duration),
        value = settings.fadeInSeconds,
        range = SettingsRepository.FADE_SECONDS,
        valueLabel = { seconds(it) },
        onValueChangeFinished = { viewModel.setInt(R.string.sound_fade_in_duration_key, it) },
      )
    }

    row {
      SliderRow(
        title = stringResource(R.string.sound_fade_out_duration),
        value = settings.fadeOutSeconds,
        range = SettingsRepository.FADE_SECONDS,
        valueLabel = { seconds(it) },
        onValueChangeFinished = { viewModel.setInt(R.string.sound_fade_out_duration_key, it) },
      )
    }

    row {
      ActionRow(
        title = stringResource(R.string.preview_fades),
        summary = stringResource(if (isPlaying) R.string.preview_fades_summary else R.string.preview_fades_unavailable),
        icon = R.drawable.sym_play_arrow,
        enabled = isPlaying,
        onClick = viewModel::previewFades,
      )
    }
  }

  RowGroup(title = stringResource(R.string.playback_behaviour)) {
    row {
      SwitchRow(
        title = stringResource(R.string.ignore_audio_focus_changes),
        summary = stringResource(R.string.ignore_audio_focus_changes_summary),
        checked = settings.ignoreAudioFocusChanges,
        onCheckedChange = { viewModel.setBoolean(R.string.ignore_audio_focus_changes_key, it) },
      )
    }

    row {
      SwitchRow(
        title = stringResource(R.string.enable_media_buttons),
        summary = stringResource(R.string.enable_media_buttons_summary),
        checked = settings.mediaButtons,
        onCheckedChange = { viewModel.setBoolean(R.string.enable_media_buttons_key, it) },
      )
    }
  }
}

@Composable
internal fun PresetsPage(viewModel: SettingsViewModel) {
  var confirmRemoveShortcuts by rememberSaveable { mutableStateOf(false) }
  RowGroup(title = stringResource(R.string.shortcuts)) {
    row {
      ActionRow(
        title = stringResource(R.string.remove_all_app_shortcuts),
        summary = stringResource(R.string.remove_all_app_shortcuts_summary),
        icon = R.drawable.sym_app_shortcut,
        onClick = { confirmRemoveShortcuts = true },
      )
    }
  }

  if (confirmRemoveShortcuts) {
    ConfirmDialog(
      title = stringResource(R.string.remove_all_app_shortcuts),
      text = stringResource(R.string.remove_all_app_shortcuts_confirmation),
      confirmLabel = stringResource(R.string.delete),
      onConfirm = viewModel::removeAllAppShortcuts,
      onDismiss = { confirmRemoveShortcuts = false },
    )
  }
}

@Composable
internal fun FreesoundPage(viewModel: SettingsViewModel) {
  val savedKey by viewModel.freesoundApiKey.collectAsStateWithLifecycle()
  val keyTest by viewModel.keyTest.collectAsStateWithLifecycle()
  val keyState = rememberTextFieldState(savedKey.orEmpty())
  var revealed by rememberSaveable { mutableStateOf(false) }
  val clipboard = LocalClipboard.current
  val scope = rememberCoroutineScope()
  val openUrl = rememberOpenUrl()
  val applyUrl = stringResource(R.string.freesound_apply_url)

  LaunchedEffect(keyState) {
    snapshotFlow { keyState.text.toString() }.drop(1).collect(viewModel::setFreesoundApiKey)
  }

  RowGroup {
    row {
      Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
          text = stringResource(R.string.freesound_api_key_dialog_message),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        OutlinedSecureTextField(
          state = keyState,
          label = { Text(stringResource(R.string.freesound_api_key)) },
          textObfuscationMode = if (revealed) TextObfuscationMode.Visible else TextObfuscationMode.RevealLastTyped,
          modifier = Modifier.fillMaxWidth(),
          trailingIcon = {
            Row {
              IconButton(
                onClick = {
                  scope.launch {
                    val text = clipboard.getClipEntry()?.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text
                    if (text != null) keyState.setTextAndPlaceCursorAtEnd(text.toString().trim())
                  }
                },
              ) {
                Icon(painterResource(R.drawable.sym_content_paste), stringResource(R.string.paste))
              }

              IconButton(onClick = { revealed = !revealed }) {
                Icon(
                  painterResource(if (revealed) R.drawable.sym_visibility_off else R.drawable.sym_visibility),
                  stringResource(if (revealed) R.string.hide_key else R.string.show_key),
                )
              }
            }
          },
        )

        Row(verticalAlignment = Alignment.CenterVertically) {
          Button(
            onClick = viewModel::testFreesoundApiKey,
            enabled = keyState.text.isNotBlank() && keyTest != SettingsViewModel.KeyTest.Running,
          ) {
            Text(stringResource(R.string.test_key))
          }

          Spacer(Modifier.width(16.dp))
          when (val test = keyTest) {
            SettingsViewModel.KeyTest.Idle -> Unit

            SettingsViewModel.KeyTest.Running -> LoadingIndicator(Modifier.size(32.dp))

            SettingsViewModel.KeyTest.Passed -> KeyTestResult(
              R.drawable.sym_check_circle_fill,
              stringResource(R.string.key_works),
              false,
            )

            is SettingsViewModel.KeyTest.Failed -> KeyTestResult(R.drawable.sym_error_fill, test.message, true)
          }
        }
      }
    }

    row {
      ActionRow(
        title = stringResource(R.string.freesound_get_api_key),
        summary = stringResource(R.string.freesound_get_api_key_summary),
        icon = R.drawable.sym_open_in_new,
        onClick = { openUrl(applyUrl) },
      )
    }
  }
}

@Composable
private fun KeyTestResult(icon: Int, text: String, error: Boolean) {
  val color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
  Row(verticalAlignment = Alignment.CenterVertically) {
    Icon(painterResource(icon), contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
    Spacer(Modifier.width(8.dp))
    Text(text, style = MaterialTheme.typography.bodyMedium, color = color)
  }
}

@Composable
internal fun AlarmsPage(viewModel: SettingsViewModel) {
  val alarms by viewModel.alarms.collectAsStateWithLifecycle()
  val settings = alarms ?: return
  val minutes = @Composable { value: Int -> stringResource(R.string.minutes_value, value) }

  RowGroup(title = stringResource(R.string.ringing)) {
    row {
      SliderRow(
        title = stringResource(R.string.alarm_ringer_max_duration),
        summary = stringResource(R.string.alarm_ringer_max_duration_summary),
        value = settings.ringerMaxMinutes,
        range = SettingsRepository.ALARM_MINUTES,
        valueLabel = { minutes(it) },
        onValueChangeFinished = { viewModel.setInt(R.string.alarm_ringer_max_duration_key, it) },
      )
    }

    row {
      SliderRow(
        title = stringResource(R.string.alarm_snooze_length),
        value = settings.snoozeMinutes,
        range = SettingsRepository.ALARM_MINUTES,
        valueLabel = { minutes(it) },
        onValueChangeFinished = { viewModel.setInt(R.string.alarm_snooze_length_key, it) },
      )
    }

    row {
      SliderRow(
        title = stringResource(R.string.alarm_gradually_increase_volume),
        value = settings.volumeRampMinutes,
        range = SettingsRepository.ALARM_RAMP_MINUTES,
        valueLabel = { minutes(it) },
        onValueChangeFinished = { viewModel.setInt(R.string.alarm_gradually_increase_volume_key, it) },
      )
    }
  }
}

@Composable
internal fun AboutPage(viewModel: SettingsViewModel, onOpenLicenses: () -> Unit) {
  val context = LocalContext.current
  val creditedSounds by viewModel.creditedSounds.collectAsStateWithLifecycle()
  val openUrl = rememberOpenUrl()
  val githubUrl = stringResource(R.string.app_github_url)
  val licenseUrl = stringResource(R.string.app_license_url)
  val upstreamUrl = stringResource(R.string.upstream_github_url)

  Column(
    horizontalAlignment = Alignment.CenterHorizontally,
    modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
  ) {
    Image(
      painterResource(R.drawable.launcher_108),
      contentDescription = null,
      modifier = Modifier
        .size(88.dp)
        .clip(CircleShape)
        .background(colorResource(R.color.ic_launcher_background)),
    )

    Spacer(Modifier.height(12.dp))
    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
    Text(
      text = stringResource(R.string.app_tagline),
      style = MaterialTheme.typography.titleMedium,
      color = MaterialTheme.colorScheme.primary,
    )

    Text(
      text = stringResource(R.string.version_summary, BuildConfig.VERSION_NAME),
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    Spacer(Modifier.height(8.dp))
    Text(
      text = stringResource(R.string.app_description),
      style = MaterialTheme.typography.bodyLarge,
      modifier = Modifier.padding(horizontal = 32.dp),
    )
  }

  RowGroup {
    row {
      ActionRow(stringResource(R.string.source_code), icon = R.drawable.sym_code, onClick = { openUrl(githubUrl) })
    }
    row {
      ActionRow(stringResource(R.string.app_license), icon = R.drawable.sym_description, onClick = {
        openUrl(licenseUrl)
      })
    }

    row {
      ActionRow(
        title = stringResource(R.string.based_on),
        summary = stringResource(R.string.upstream_copyright),
        icon = R.drawable.sym_favorite,
        onClick = { openUrl(upstreamUrl) },
      )
    }
  }

  if (creditedSounds.isNotEmpty()) {
    Text(
      text = stringResource(R.string.sound_recordings),
      style = MaterialTheme.typography.headlineSmall,
      modifier = Modifier.padding(start = 32.dp, end = 32.dp, top = 32.dp),
    )
  }

  creditedSounds.sortedBy { it.group == SoundGroup.USER }.groupBy { creditGroup(it) }.forEach { (group, sounds) ->
    RowGroup(title = group) {
      sounds.forEach { sound ->
        sound.credits.forEach { credit ->
          row {
            ActionRow(
              title = context.getString(sound.name),
              summary = stringResource(R.string.credit_summary, credit.title, credit.author, credit.license),
              onClick = { openUrl(credit.url) },
            )
          }
        }
      }
    }
  }

  RowGroup(title = stringResource(R.string.third_party_attributions)) {
    row { ActionRow(stringResource(R.string.oss_licenses), icon = R.drawable.sym_code, onClick = onOpenLicenses) }
  }
}

/**
 * The heading [sound]'s credits are listed under: its pack, the user's own sounds, or the sounds that come with Hush.
 */
@Composable
private fun creditGroup(sound: SoundInfo): String = when {
  sound.pack != null -> LocalContext.current.getString(sound.pack)
  sound.group == SoundGroup.USER -> stringResource(R.string.sound_group_user)
  else -> stringResource(R.string.app_name)
}
