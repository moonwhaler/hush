package com.nordinary.hush.ui.sounds

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nordinary.hush.R
import com.nordinary.hush.models.SoundGroup
import com.nordinary.hush.models.SoundSpeed
import com.nordinary.hush.ui.components.LocalSnackbarHostState
import com.nordinary.hush.ui.nav.EditorRoute
import com.nordinary.hush.ui.theme.glassOr
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Where the add-sounds sheet and the sound sheet of a user sound lead.
 */
class SoundActions(
  val browsePacks: () -> Unit,
  val searchFreesound: () -> Unit,
  val record: () -> Unit,
  val import: (Uri) -> Unit,
  val edit: (EditorRoute) -> Unit,
  val manage: () -> Unit,
)

@Composable
fun SoundsTab(
  soundActions: SoundActions,
  contentPadding: PaddingValues,
  modifier: Modifier = Modifier,
  viewModel: SoundsViewModel = hiltViewModel(),
) {
  val sections by viewModel.sections.collectAsStateWithLifecycle()
  val states by viewModel.soundStates.collectAsStateWithLifecycle()
  val volumes by viewModel.soundVolumes.collectAsStateWithLifecycle()
  val speeds by viewModel.soundSpeeds.collectAsStateWithLifecycle()
  val query by viewModel.query.collectAsStateWithLifecycle()
  val source by viewModel.source.collectAsStateWithLifecycle()
  val hintDismissed by viewModel.isHintDismissed.collectAsStateWithLifecycle()
  val favourites by viewModel.favourites.collectAsStateWithLifecycle()
  var sheetSoundId by rememberSaveable { mutableStateOf<String?>(null) }
  var showAddSheet by rememberSaveable { mutableStateOf(false) }
  val searchOpen by viewModel.searchOpen.collectAsStateWithLifecycle()
  val snackbar = LocalSnackbarHostState.current
  val resources = LocalResources.current
  val importAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    uri?.also(soundActions.import)
  }

  LaunchedEffect(viewModel) {
    viewModel.messages.collect { snackbar.showSnackbar(resources.getString(it)) }
  }

  val grid = rememberLazyGridState()
  RestoreScrollAfterSearch(grid, searchOpen)
  BackHandler(enabled = searchOpen, onBack = viewModel::closeSearch)
  Column(modifier.fillMaxSize().padding(top = contentPadding.calculateTopPadding())) {
    if (searchOpen) {
      Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SearchField(query, onQueryChange = { viewModel.query.value = it }, onClose = viewModel::closeSearch)
        SourceChips(source, onSelect = { viewModel.source.value = it })
      }
    }

    Box(Modifier.weight(1F)) {
      LazyVerticalGrid(
        columns = GridCells.Adaptive(80.dp),
        contentPadding = PaddingValues(
          start = 16.dp,
          end = 16.dp,
          top = 8.dp,
          bottom = contentPadding.calculateBottomPadding() + 96.dp,
        ),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        state = grid,
        modifier = Modifier.fillMaxSize(),
      ) {
        if (!hintDismissed) {
          fullWidth("hint") { HintCard(onDismiss = viewModel::dismissHint) }
        }

        val loaded = sections ?: return@LazyVerticalGrid
        if (loaded.isEmpty()) {
          fullWidth("empty") {
            Text(
              text = stringResource(if (query.isBlank()) R.string.no_sounds_in_source else R.string.no_matching_sounds),
              style = MaterialTheme.typography.bodyLarge,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.padding(vertical = 32.dp, horizontal = 8.dp),
            )
          }
        }

        loaded.forEach { section ->
          fullWidth("header-${section.key}") {
            SectionHeader(
              title = stringResource(section.title),
              collapsed = section.collapsed,
              onToggle = { viewModel.setCollapsed(section.key, !section.collapsed) },
              onManage = soundActions.manage.takeIf { section.key == SoundGroup.USER.name },
            )
          }

          if (!section.collapsed) {
            items(section.sounds, key = { "${section.key}-${it.id}" }) { sound ->
              SoundTile(
                sound = sound,
                state = states[sound.id],
                volume = volumes[sound.id] ?: 1F,
                speed = speeds[sound.id] ?: SoundSpeed.DEFAULT,
                favourite = sound.id in favourites,
                onClick = { viewModel.toggle(sound) },
                onLongClick = { sheetSoundId = sound.id },
                onVolumeChange = { viewModel.setVolume(sound.id, it) },
                modifier = Modifier.animateItem(),
              )
            }
          }
        }
      }

      FloatingActionButton(
        onClick = { showAddSheet = true },
        modifier = Modifier
          .align(Alignment.BottomEnd)
          .padding(end = 16.dp, bottom = contentPadding.calculateBottomPadding() + 16.dp),
      ) {
        Icon(painterResource(R.drawable.sym_add), contentDescription = stringResource(R.string.add_sounds))
      }
    }
  }

  val sheetSound = sheetSoundId?.let { id -> sections?.flatMap { it.sounds }?.find { it.id == id } }
  if (sheetSound != null) {
    SoundSheet(sheetSound, viewModel, onEdit = soundActions.edit, onDismiss = { sheetSoundId = null })
  }

  if (showAddSheet) {
    AddSoundsSheet(
      actions = soundActions,
      onImport = { importAudio.launch(arrayOf("audio/*")) },
      onDismiss = { showAddSheet = false },
    )
  }
}

/**
 * Brings [grid] back to where it was before the search opened, once the closed search lists all sounds again.
 */
@Composable
private fun RestoreScrollAfterSearch(grid: LazyGridState, searchOpen: Boolean) {
  var beforeSearch by remember { mutableStateOf<Pair<Int, Int>?>(null) }
  LaunchedEffect(searchOpen) {
    if (searchOpen) {
      beforeSearch = grid.firstVisibleItemIndex to grid.firstVisibleItemScrollOffset
      return@LaunchedEffect
    }

    val (index, offset) = beforeSearch ?: return@LaunchedEffect
    beforeSearch = null
    withTimeoutOrNull(RESTORE_TIMEOUT) { snapshotFlow { grid.layoutInfo.totalItemsCount }.first { it > index } }
    grid.scrollToItem(index, offset)
  }
}

private fun LazyGridScope.fullWidth(key: String, content: @Composable () -> Unit) {
  item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }
}

/**
 * The top bar button that opens the search and filters of the Sounds tab, and closes them again. It stays lit while
 * they are open.
 */
@Composable
fun SoundsSearchAction(viewModel: SoundsViewModel = hiltViewModel()) {
  val open by viewModel.searchOpen.collectAsStateWithLifecycle()
  IconToggleButton(checked = open, onCheckedChange = { if (it) viewModel.openSearch() else viewModel.closeSearch() }) {
    Icon(painterResource(R.drawable.sym_search), contentDescription = stringResource(R.string.search_and_filter))
  }
}

/**
 * Collapses all sound groups, or expands them when all are collapsed. Hidden while searching.
 */
@Composable
fun SoundsCollapseAction(viewModel: SoundsViewModel = hiltViewModel()) {
  val open by viewModel.searchOpen.collectAsStateWithLifecycle()
  val sections by viewModel.sections.collectAsStateWithLifecycle()
  val shown = sections.orEmpty()
  if (open || shown.isEmpty()) return
  val allCollapsed = shown.all { it.collapsed }
  IconButton(onClick = viewModel::toggleAllCollapsed) {
    Icon(
      painterResource(if (allCollapsed) R.drawable.sym_unfold_more else R.drawable.sym_unfold_less),
      contentDescription = stringResource(if (allCollapsed) R.string.expand_all else R.string.collapse_all),
    )
  }
}

@Composable
private fun SearchField(query: String, onQueryChange: (String) -> Unit, onClose: () -> Unit) {
  val focus = remember { FocusRequester() }
  LaunchedEffect(focus) { focus.requestFocus() }
  TextField(
    value = query,
    onValueChange = onQueryChange,
    placeholder = { Text(stringResource(R.string.search_sounds)) },
    leadingIcon = { Icon(painterResource(R.drawable.sym_search), contentDescription = null) },
    trailingIcon = {
      IconButton(onClick = { if (query.isEmpty()) onClose() else onQueryChange("") }) {
        Icon(
          painterResource(R.drawable.sym_close),
          contentDescription = stringResource(if (query.isEmpty()) R.string.close_search else R.string.clear_search),
        )
      }
    },
    singleLine = true,
    shape = RoundedCornerShape(28.dp),
    colors = TextFieldDefaults.colors(
      focusedIndicatorColor = Color.Transparent,
      unfocusedIndicatorColor = Color.Transparent,
      focusedContainerColor = glassOr(MaterialTheme.colorScheme.surfaceContainerHigh),
      unfocusedContainerColor = glassOr(MaterialTheme.colorScheme.surfaceContainerHigh),
    ),
    modifier = Modifier.fillMaxWidth().focusRequester(focus),
  )
}

@Composable
private fun SourceChips(selected: SoundsViewModel.SourceFilter, onSelect: (SoundsViewModel.SourceFilter) -> Unit) {
  LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    items(SoundsViewModel.SourceFilter.entries) { filter ->
      FilterChip(
        selected = filter == selected,
        onClick = { onSelect(filter) },
        label = { Text(stringResource(filter.label)) },
      )
    }
  }
}

@Composable
private fun HintCard(onDismiss: () -> Unit) {
  Card(
    colors = CardDefaults.cardColors(
      containerColor = glassOr(MaterialTheme.colorScheme.secondaryContainer),
      contentColor = MaterialTheme.colorScheme.onSurface,
    ),
    shape = RoundedCornerShape(24.dp),
  ) {
    Column(Modifier.padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 4.dp)) {
      Text(stringResource(R.string.library_hint_title), style = MaterialTheme.typography.titleMedium)
      Spacer(Modifier.height(4.dp))
      Text(stringResource(R.string.library_hint), style = MaterialTheme.typography.bodyMedium)
      TextButton(
        onClick = onDismiss,
        modifier = Modifier.align(Alignment.End),
      ) {
        Text(stringResource(R.string.got_it))
      }
    }
  }
}

@Composable
private fun SectionHeader(title: String, collapsed: Boolean, onToggle: () -> Unit, onManage: (() -> Unit)? = null) {
  val rotation by animateFloatAsState(if (collapsed) -90F else 0F)
  val state = stringResource(if (collapsed) R.string.collapsed else R.string.expanded)
  Row(
    verticalAlignment = Alignment.CenterVertically,
    modifier = Modifier
      .fillMaxWidth()
      .padding(top = 4.dp)
      .clickable(onClick = onToggle)
      .semantics {
        heading()
        stateDescription = state
      }
      .padding(vertical = 8.dp, horizontal = 4.dp),
  ) {
    Text(
      text = title,
      style = MaterialTheme.typography.labelLarge,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.weight(1F),
    )

    if (onManage != null) {
      IconButton(onClick = onManage, modifier = Modifier.size(32.dp)) {
        Icon(
          painterResource(R.drawable.sym_settings),
          contentDescription = stringResource(R.string.manage_sounds),
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.size(18.dp),
        )
      }
    }

    Icon(
      painterResource(R.drawable.sym_expand_more),
      contentDescription = null,
      tint = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.size(20.dp).rotate(rotation),
    )
  }
}

private const val RESTORE_TIMEOUT = 1_000L
