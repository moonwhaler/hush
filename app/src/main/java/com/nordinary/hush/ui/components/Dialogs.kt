package com.nordinary.hush.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.TimePickerDialogDefaults
import androidx.compose.material3.TimePickerDisplayMode
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.nordinary.hush.R

@Composable
fun ConfirmDialog(
  title: String,
  text: String?,
  confirmLabel: String,
  onConfirm: () -> Unit,
  onDismiss: () -> Unit,
  dismissLabel: String = stringResource(R.string.cancel),
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = text?.let { { Text(it) } },
    confirmButton = {
      TextButton(
        onClick = {
          onConfirm()
          onDismiss()
        },
      ) { Text(confirmLabel) }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text(dismissLabel) } },
  )
}

/**
 * Asks for a line of text, which may be blank when [allowBlank] is set. [validate] returns an error message for
 * invalid input, or null.
 */
@Composable
fun TextInputDialog(
  title: String,
  label: String,
  initial: String,
  confirmLabel: String,
  onConfirm: (String) -> Unit,
  onDismiss: () -> Unit,
  allowBlank: Boolean = false,
  validate: (String) -> String? = { null },
) {
  var value by rememberSaveable(stateSaver = TextFieldValue.Saver) {
    mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length)))
  }

  val error = validate(value.text.trim())
  val focus = remember { FocusRequester() }
  LaunchedEffect(Unit) { focus.requestFocus() }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
          value = value,
          onValueChange = { value = it },
          label = { Text(label) },
          singleLine = true,
          isError = error != null && value.text.isNotBlank(),
          supportingText = error?.takeIf { value.text.isNotBlank() }?.let { { Text(it) } },
          keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
          modifier = Modifier.focusRequester(focus),
        )
      }
    },
    confirmButton = {
      TextButton(
        enabled = error == null && (allowBlank || value.text.isNotBlank()),
        onClick = {
          onConfirm(value.text.trim())
          onDismiss()
        },
      ) { Text(confirmLabel) }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
  )
}

@Composable
fun TimeDialog(
  title: String,
  minuteOfDay: Int,
  is24Hour: Boolean,
  onConfirm: (Int) -> Unit,
  onDismiss: () -> Unit,
) {
  val state = rememberTimePickerState(minuteOfDay / 60, minuteOfDay % 60, is24Hour)
  var typing by rememberSaveable { mutableStateOf(false) }
  TimePickerDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    modeToggleButton = {
      TimePickerDialogDefaults.DisplayModeToggle(
        onDisplayModeChange = { typing = !typing },
        displayMode = if (typing) TimePickerDisplayMode.Input else TimePickerDisplayMode.Picker,
      )
    },
    confirmButton = {
      TextButton(
        onClick = {
          onConfirm(state.hour * 60 + state.minute)
          onDismiss()
        },
      ) { Text(stringResource(R.string.okay)) }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
  ) {
    if (typing) TimeInput(state) else TimePicker(state)
  }
}
