package com.nordinary.hush.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nordinary.hush.R
import com.nordinary.hush.models.getString
import com.nordinary.hush.repository.UserSoundSource
import com.nordinary.hush.ui.components.ActionRow
import com.nordinary.hush.ui.components.LocalSnackbarHostState
import com.nordinary.hush.ui.components.RowGroup
import com.nordinary.hush.ui.sounds.SoundActions
import com.nordinary.hush.ui.sounds.SoundSheet
import com.nordinary.hush.ui.sounds.SoundsViewModel

/**
 * The library's management: the sound packs, the user's own sounds by where they come from, and the online sources.
 */
@Composable
internal fun SoundsPage(
  viewModel: SettingsViewModel,
  onOpen: (SettingsPage) -> Unit,
  onOpenPacks: () -> Unit,
  sounds: SoundsViewModel = hiltViewModel(),
) {
  val userSounds by sounds.userSounds.collectAsStateWithLifecycle()
  val summaries = pageSummaries(viewModel)

  RowGroup {
    row {
      NavRow(
        title = stringResource(R.string.packs),
        summary = stringResource(R.string.manage_packs_summary),
        icon = R.drawable.sym_inventory_2,
        onClick = onOpenPacks,
      )
    }
  }

  RowGroup(title = stringResource(R.string.sound_group_user)) {
    UserSoundSource.entries.forEach { source ->
      row {
        HubRow(source.page, soundCount(userSounds[source].orEmpty().size), onOpen)
      }
    }
  }

  RowGroup(title = stringResource(R.string.online_sources)) {
    row { HubRow(SettingsPage.FREESOUND, summaries[SettingsPage.FREESOUND], onOpen) }
  }
}

/**
 * The user's sounds from [source], each opening its sheet to play, edit, rename or delete it, and a row to add another.
 */
@Composable
internal fun UserSoundsPage(
  source: UserSoundSource,
  actions: SoundActions,
  sounds: SoundsViewModel = hiltViewModel(),
) {
  val userSounds by sounds.userSounds.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val snackbar = LocalSnackbarHostState.current
  val resources = LocalResources.current
  var sheetSoundId by rememberSaveable { mutableStateOf<String?>(null) }

  LaunchedEffect(sounds) {
    sounds.messages.collect { snackbar.showSnackbar(resources.getString(it)) }
  }

  val importAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    uri?.also(actions.import)
  }

  val shown = userSounds[source].orEmpty()
  RowGroup {
    shown.forEach { sound ->
      row {
        NavRow(
          title = context.getString(sound.name),
          summary = null,
          icon = sound.iconRes,
          onClick = { sheetSoundId = sound.id },
          chevron = false,
        )
      }
    }
  }

  if (shown.isNotEmpty()) Spacer(Modifier.height(16.dp))
  RowGroup {
    row {
      when (source) {
        UserSoundSource.RECORDING -> ActionRow(
          title = stringResource(R.string.user_sound_record),
          icon = R.drawable.sym_mic,
          onClick = actions.record,
        )

        UserSoundSource.IMPORT -> ActionRow(
          title = stringResource(R.string.user_sound_import),
          icon = R.drawable.sym_upload_file,
          onClick = { importAudio.launch(arrayOf("audio/*")) },
        )

        UserSoundSource.FREESOUND -> ActionRow(
          title = stringResource(R.string.freesound_search),
          icon = R.drawable.sym_travel_explore,
          onClick = actions.searchFreesound,
        )
      }
    }
  }

  shown.find { it.id == sheetSoundId }?.let { sound ->
    SoundSheet(sound, sounds, onEdit = actions.edit, onDismiss = { sheetSoundId = null })
  }
}

@Composable
private fun soundCount(count: Int): String =
  if (count == 0) stringResource(R.string.none) else pluralStringResource(R.plurals.sound_count, count, count)

private val UserSoundSource.page: SettingsPage
  get() = when (this) {
    UserSoundSource.RECORDING -> SettingsPage.RECORDINGS
    UserSoundSource.IMPORT -> SettingsPage.IMPORTS
    UserSoundSource.FREESOUND -> SettingsPage.FREESOUND_SOUNDS
  }
