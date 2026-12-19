package com.nordinary.hush.ui.editor

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nordinary.hush.R
import com.nordinary.hush.data.models.UserSoundDto
import com.nordinary.hush.ui.components.DetailScaffold
import com.nordinary.hush.ui.components.LocalSnackbarHostState
import com.nordinary.hush.ui.components.rememberSliderState
import com.nordinary.hush.ui.nav.EditorRoute
import com.nordinary.hush.ui.recorder.rememberLeaveAction
import com.nordinary.hush.ui.theme.glassOr
import com.nordinary.hush.useraudio.LoopRange
import com.nordinary.hush.useraudio.SeamQuality
import java.util.UUID

@Composable
fun EditorScreen(onBack: () -> Unit, onSaved: () -> Unit, viewModel: EditorViewModel = hiltViewModel()) {
  val state by viewModel.state.collectAsStateWithLifecycle()
  val range by viewModel.range.collectAsStateWithLifecycle()
  val previewing by viewModel.isPreviewing.collectAsStateWithLifecycle()
  val snackbar = LocalSnackbarHostState.current
  val resources = LocalResources.current
  var name by rememberSaveable { mutableStateOf(viewModel.defaultName) }
  var nameMissing by rememberSaveable { mutableStateOf(false) }

  LaunchedEffect(viewModel) {
    viewModel.messages.collect { snackbar.showSnackbar(resources.getString(it)) }
  }

  LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.stopPreview() }

  LaunchedEffect(state) {
    if (state == EditorViewModel.State.Saved) onSaved()
  }

  val title = stringResource(if (viewModel.isEditing) R.string.user_sound_edit else R.string.user_sound_editor)
  val leave = rememberLeaveAction(unsaved = viewModel.holdsRecording(state), onBack = onBack)
  val saving = viewModel.isSaving(state)
  BackHandler(enabled = saving) {}
  DetailScaffold(title = title, onBack = { if (!saving) leave() }) { padding ->
    Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
      Box(Modifier.weight(1F).fillMaxWidth()) {
        EditorContent(state, range, previewing, name, nameMissing, viewModel) {
          name = it
          nameMissing = false
        }
      }

      if (state is EditorViewModel.State.Ready) {
        Row(
          Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
          horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          OutlinedButton(onClick = leave, modifier = Modifier.weight(1F)) { Text(stringResource(R.string.cancel)) }
          Button(
            onClick = { if (name.isBlank()) nameMissing = true else viewModel.save(name.trim()) },
            modifier = Modifier.weight(1F),
          ) { Text(stringResource(R.string.save)) }
        }
      }
    }
  }
}

@Composable
private fun BoxScope.EditorContent(
  state: EditorViewModel.State,
  range: LoopRange?,
  previewing: Boolean,
  name: String,
  nameMissing: Boolean,
  viewModel: EditorViewModel,
  onNameChange: (String) -> Unit,
) {
  when (val current = state) {
    is EditorViewModel.State.Loading -> Column(
      Modifier.align(Alignment.Center),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      LoadingIndicator()
      Spacer(Modifier.height(12.dp))
      Text(stringResource(current.textRes), style = MaterialTheme.typography.bodyLarge)
    }

    is EditorViewModel.State.Failed -> Text(
      text = stringResource(current.messageRes),
      style = MaterialTheme.typography.bodyLarge,
      modifier = Modifier.align(Alignment.Center).padding(32.dp),
    )

    is EditorViewModel.State.Ready -> range?.let { loop ->
      Column(
        Modifier
          .fillMaxSize()
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        OutlinedTextField(
          value = name,
          onValueChange = onNameChange,
          label = { Text(stringResource(R.string.name)) },
          singleLine = true,
          isError = nameMissing,
          supportingText = if (nameMissing) {
            { Text(stringResource(R.string.user_sound_name_missing)) }
          } else {
            null
          },
          modifier = Modifier.fillMaxWidth(),
        )

        val finding by viewModel.isFinding.collectAsStateWithLifecycle()
        TrimWaveform(
          current.scan,
          loop,
          previewing,
          finding,
          viewModel::previewProgress,
          onLoopChange = viewModel::setLoop,
          onEdgeReleased = viewModel::snapEdge,
        )

        FilledTonalButton(onClick = viewModel::togglePreview, modifier = Modifier.fillMaxWidth()) {
          Icon(
            painterResource(if (previewing) R.drawable.sym_stop_fill else R.drawable.sym_play_arrow_fill),
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )

          Spacer(Modifier.width(8.dp))
          Text(stringResource(if (previewing) R.string.user_sound_stop_preview else R.string.user_sound_preview))
        }

        LoopControls(loop, finding, viewModel)
      }
    }

    EditorViewModel.State.Saved -> Unit
  }
}

@Composable
private fun LoopControls(loop: LoopRange, finding: Boolean, viewModel: EditorViewModel) {
  val found by viewModel.isFoundLoop.collectAsStateWithLifecycle()
  val quality by viewModel.quality.collectAsStateWithLifecycle()
  val crossfadeLabel = stringResource(R.string.user_sound_crossfade)
  val crossfadeSlider = rememberSliderState(
    loop.crossfade.toFloat(),
    valueRange = LoopRange.MIN_CROSSFADE.toFloat()..LoopRange.MAX_CROSSFADE.toFloat(),
  )
  LaunchedEffect(crossfadeSlider, loop.crossfade) { crossfadeSlider.value = loop.crossfade.toFloat() }
  Column(
    Modifier
      .clip(RoundedCornerShape(24.dp))
      .background(glassOr(MaterialTheme.colorScheme.surfaceContainer))
      .padding(horizontal = 20.dp, vertical = 16.dp),
  ) {
    ValueTitle(stringResource(R.string.user_sound_loop), stringResource(R.string.seconds, loop.loopSeconds.toFloat()))
    Text(
      text = stringResource(R.string.user_sound_loop_range, formatTime(loop.start), formatTime(loop.end)),
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      modifier = Modifier.padding(top = 12.dp),
    ) {
      FilledTonalButton(onClick = viewModel::findLoop, enabled = !finding) {
        Icon(painterResource(R.drawable.sym_auto_awesome), contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(
          stringResource(
            when {
              finding -> R.string.user_sound_finding_loop
              found -> R.string.user_sound_try_another
              else -> R.string.user_sound_find_loop
            },
          ),
        )
      }

      quality?.let { SeamChip(it, onClick = viewModel::explainQuality) }
    }

    Spacer(Modifier.height(16.dp))
    ValueTitle(crossfadeLabel, stringResource(R.string.seconds, loop.crossfade.toFloat()))
    Slider(
      state = crossfadeSlider,
      onValueChange = {
        crossfadeSlider.value = it
        viewModel.setCrossfade(it.toDouble())
      },
      modifier = Modifier.semantics { contentDescription = crossfadeLabel },
    )
  }
}

/**
 * How alike the two sides of the loop's seam sound; tapping it explains a seam that may be audible.
 */
@Composable
private fun SeamChip(quality: SeamQuality, onClick: () -> Unit) {
  val colors = MaterialTheme.colorScheme
  val audible = quality == SeamQuality.VOLUME_CHANGES || quality == SeamQuality.SOUND_CHANGES
  val (icon, tint) = when {
    audible -> R.drawable.sym_info to colors.error
    quality == SeamQuality.SEAMLESS -> R.drawable.sym_check_circle_fill to colors.primary
    else -> R.drawable.sym_check to colors.secondary
  }

  AssistChip(
    onClick = onClick,
    label = {
      Text(
        stringResource(
          when (quality) {
            SeamQuality.SEAMLESS -> R.string.user_sound_seam_seamless
            SeamQuality.SMOOTH -> R.string.user_sound_seam_smooth
            SeamQuality.VOLUME_CHANGES, SeamQuality.SOUND_CHANGES -> R.string.user_sound_seam_audible
          },
        ),
      )
    },
    leadingIcon = {
      Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(AssistChipDefaults.IconSize))
    },
    colors = AssistChipDefaults.assistChipColors(leadingIconContentColor = tint),
  )
}

/**
 * A control's [title] with its current [value] at the end of the line.
 */
@Composable
private fun ValueTitle(title: String, value: String) {
  Row(verticalAlignment = Alignment.CenterVertically) {
    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1F))
    Text(value, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
  }
}

/**
 * The editor route for an audio file the user picked at [uri].
 */
fun importRoute(context: Context, uri: Uri): EditorRoute {
  val name = context.contentResolver
    .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
    ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }

  return EditorRoute(UUID.randomUUID().toString(), UserSoundDto.Kind.IMPORT, uri.toString(), name)
}
