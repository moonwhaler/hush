package com.nordinary.hush.ui.recorder

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.nordinary.hush.R
import com.nordinary.hush.ui.components.ConfirmDialog

/**
 * Returns the action that leaves a screen: it asks before it runs [onBack] while the screen holds an [unsaved]
 * recording. The system's back does the same.
 */
@Composable
fun rememberLeaveAction(unsaved: Boolean, onBack: () -> Unit): () -> Unit {
  var asking by rememberSaveable { mutableStateOf(false) }
  BackHandler(enabled = unsaved) { asking = true }
  if (asking && unsaved) {
    ConfirmDialog(
      title = stringResource(R.string.recording_discard_title),
      text = stringResource(R.string.recording_discard_message),
      confirmLabel = stringResource(R.string.recording_discard),
      onConfirm = onBack,
      onDismiss = { asking = false },
      dismissLabel = stringResource(R.string.recording_keep),
    )
  }

  return if (unsaved) ({ asking = true }) else onBack
}
