package com.nordinary.hush.ui.freesound

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nordinary.hush.R
import com.nordinary.hush.online.RemoteSound
import com.nordinary.hush.ui.components.DetailScaffold
import com.nordinary.hush.ui.components.LocalSnackbarHostState
import com.nordinary.hush.ui.nav.EditorRoute
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun FreesoundScreen(
  onBack: () -> Unit,
  onOpenSettings: () -> Unit,
  onOpenEditor: (EditorRoute) -> Unit,
  viewModel: FreesoundViewModel = hiltViewModel(),
) {
  val state by viewModel.state.collectAsStateWithLifecycle()
  val snackbar = LocalSnackbarHostState.current
  val focus = LocalFocusManager.current
  var query by rememberSaveable { mutableStateOf("") }
  val missingKey = state.status == FreesoundViewModel.Status.MISSING_KEY

  LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshKey() }
  LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.stopPreview() }
  LaunchedEffect(viewModel) {
    viewModel.events.collect { event ->
      when (event) {
        is FreesoundViewModel.Event.OpenEditor -> onOpenEditor(event.route)
        is FreesoundViewModel.Event.Error -> launch { snackbar.showSnackbar(event.message) }
      }
    }
  }

  val message = when (state.status) {
    FreesoundViewModel.Status.MISSING_KEY -> stringResource(R.string.freesound_missing_key)
    FreesoundViewModel.Status.FAILED -> state.error
    FreesoundViewModel.Status.DONE -> stringResource(R.string.freesound_no_results).takeIf { state.sounds.isEmpty() }
    else -> null
  }

  DetailScaffold(title = stringResource(R.string.freesound_search), onBack = onBack) { padding ->
    LazyColumn(
      contentPadding = PaddingValues(
        start = 16.dp,
        end = 16.dp,
        top = padding.calculateTopPadding(),
        bottom = padding.calculateBottomPadding() + 24.dp,
      ),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      item {
        Text(
          text = stringResource(R.string.freesound_search_description),
          style = MaterialTheme.typography.bodyLarge,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(horizontal = 8.dp),
        )
      }

      item {
        TextField(
          value = query,
          onValueChange = { query = it },
          enabled = !missingKey,
          placeholder = { Text(stringResource(R.string.freesound_search_hint)) },
          leadingIcon = { Icon(painterResource(R.drawable.sym_search), contentDescription = null) },
          singleLine = true,
          shape = CircleShape,
          colors = TextFieldDefaults.colors(
            focusedIndicatorColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedIndicatorColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            disabledIndicatorColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
          ),
          keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
          keyboardActions = KeyboardActions(
            onSearch = {
              focus.clearFocus()
              viewModel.search(query)
            },
          ),
          modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        )
      }

      items(state.sounds, key = { it.id }) { sound ->
        ResultRow(
          sound = sound,
          previewing = sound.id == state.previewing,
          downloading = sound.id == state.downloading,
          canUse = state.downloading == null,
          onPreview = { viewModel.togglePreview(sound) },
          onUse = { viewModel.use(sound) },
          modifier = Modifier.animateItem(),
        )
      }

      if (state.status == FreesoundViewModel.Status.LOADING) {
        item {
          Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
        }
      }

      if (message != null) {
        item {
          Column(Modifier.padding(horizontal = 8.dp, vertical = 16.dp)) {
            Text(message, style = MaterialTheme.typography.bodyLarge)
            if (missingKey || state.status == FreesoundViewModel.Status.FAILED) {
              FilledTonalButton(
                onClick = if (missingKey) onOpenSettings else viewModel::retry,
                modifier = Modifier.padding(top = 8.dp),
              ) {
                Text(stringResource(if (missingKey) R.string.freesound_open_settings else R.string.retry))
              }
            }
          }
        }
      }

      if (state.hasMore && state.status == FreesoundViewModel.Status.DONE) {
        item {
          Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            TextButton(onClick = viewModel::loadMore) { Text(stringResource(R.string.freesound_load_more)) }
          }
        }
      }
    }
  }
}

@Composable
private fun ResultRow(
  sound: RemoteSound,
  previewing: Boolean,
  downloading: Boolean,
  canUse: Boolean,
  onPreview: () -> Unit,
  onUse: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val credit = sound.credit
  val seconds = sound.durationSeconds.roundToInt()
  Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = modifier) {
    Row(
      Modifier.padding(start = 8.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      FilledTonalIconToggleButton(checked = previewing, onCheckedChange = { onPreview() }) {
        Icon(
          painterResource(if (previewing) R.drawable.sym_stop_fill else R.drawable.sym_play_arrow_fill),
          contentDescription = stringResource(
            if (previewing) R.string.freesound_stop_preview else R.string.freesound_preview,
          ),
          modifier = Modifier.size(20.dp),
        )
      }

      Column(Modifier.weight(1F).padding(horizontal = 8.dp)) {
        Text(credit.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
          text = stringResource(
            R.string.freesound_result_meta,
            credit.author,
            String.format(LocalConfiguration.current.locales[0], "%d:%02d", seconds / 60, seconds % 60),
            credit.license,
          ),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
      }

      FilledTonalButton(onClick = onUse, enabled = canUse) {
        Text(stringResource(if (downloading) R.string.freesound_downloading else R.string.freesound_use))
      }
    }
  }
}
