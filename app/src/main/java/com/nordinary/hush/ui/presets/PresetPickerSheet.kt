package com.nordinary.hush.ui.presets

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.nordinary.hush.R
import com.nordinary.hush.models.Preset
import com.nordinary.hush.ui.components.rememberExpandedSheetState

/**
 * Picks one of [presets] or, with null and [allowRandom], a random preset. [selectedId] marks the current choice.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PresetPickerSheet(
  presets: List<Preset>,
  selectedId: String?,
  onPick: (Preset?) -> Unit,
  onDismiss: () -> Unit,
  allowRandom: Boolean = true,
) {
  var query by rememberSaveable { mutableStateOf("") }
  val shown = presets.filter { it.name.contains(query.trim(), ignoreCase = true) }

  @Composable
  fun Option(label: String, selected: Boolean, preset: Preset?) {
    ListItem(
      trailingContent = { RadioButton(selected = selected, onClick = null) },
      modifier = Modifier.selectable(selected = selected, role = Role.RadioButton) {
        onPick(preset)
        onDismiss()
      },
    ) { Text(label) }
  }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = rememberExpandedSheetState(),
  ) {
    Text(
      text = stringResource(R.string.select_preset),
      style = MaterialTheme.typography.titleLarge,
      modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
    )

    if (presets.size > SEARCH_THRESHOLD) {
      TextField(
        value = query,
        onValueChange = { query = it },
        placeholder = { Text(stringResource(R.string.search_preset)) },
        leadingIcon = { Icon(painterResource(R.drawable.sym_search), contentDescription = null) },
        singleLine = true,
        shape = CircleShape,
        colors = TextFieldDefaults.colors(
          focusedIndicatorColor = Color.Transparent,
          unfocusedIndicatorColor = Color.Transparent,
        ),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
      )
    }

    LazyColumn(Modifier.navigationBarsPadding()) {
      if (allowRandom && query.isBlank()) {
        item { Option(stringResource(R.string.random_preset), selectedId == null, null) }
      }

      items(shown, key = { it.id }) { preset -> Option(preset.name, preset.id == selectedId, preset) }
    }
  }
}

private const val SEARCH_THRESHOLD = 8
