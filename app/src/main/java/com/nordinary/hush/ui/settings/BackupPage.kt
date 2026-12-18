package com.nordinary.hush.ui.settings

import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nordinary.hush.R
import com.nordinary.hush.backup.AutoBackup
import com.nordinary.hush.backup.BackupEstimate
import com.nordinary.hush.backup.BackupInterval
import com.nordinary.hush.backup.BackupSummary
import com.nordinary.hush.backup.BackupTasks
import com.nordinary.hush.backup.RestoreMode
import com.nordinary.hush.backup.RestoreResult
import com.nordinary.hush.ui.components.ActionRow
import com.nordinary.hush.ui.components.ChoiceRow
import com.nordinary.hush.ui.components.ExpandedSheet
import com.nordinary.hush.ui.components.LocalSnackbarHostState
import com.nordinary.hush.ui.components.RowGroup
import com.nordinary.hush.ui.components.RowGroupDefaults
import com.nordinary.hush.ui.components.SwitchRow
import java.time.LocalDate

@Composable
internal fun BackupPage(viewModel: BackupViewModel = hiltViewModel()) {
  val status by viewModel.status.collectAsStateWithLifecycle()
  val work by viewModel.work.collectAsStateWithLifecycle()
  val pendingRestore by viewModel.pendingRestore.collectAsStateWithLifecycle()
  val result by viewModel.result.collectAsStateWithLifecycle()
  var creating by rememberSaveable { mutableStateOf(false) }
  val snackbar = LocalSnackbarHostState.current
  val resources = LocalResources.current
  LaunchedEffect(viewModel) {
    viewModel.messages.collect { snackbar.showSnackbar(resources.getString(it)) }
  }

  val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(AutoBackup.MIME_TYPE)) { uri ->
    uri?.also(viewModel::create)
  }

  val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    uri?.also(viewModel::inspect)
  }

  val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
    uri?.also(viewModel::setFolder)
  }

  val lastBackupAt = status.lastBackupAt
  RowGroup(title = stringResource(R.string.backup)) {
    row {
      ActionRow(
        title = stringResource(R.string.create_backup),
        summary = when {
          work == BackupTasks.Work.CREATING -> stringResource(R.string.backing_up)
          lastBackupAt != null -> stringResource(R.string.backup_last, formatTime(lastBackupAt))
          else -> stringResource(R.string.create_backup_summary)
        },
        icon = R.drawable.sym_backup,
        enabled = work == null,
        onClick = { creating = true },
        trailing = if (work == BackupTasks.Work.CREATING) ({ Progress() }) else null,
      )
    }

    row {
      ActionRow(
        title = stringResource(R.string.restore_backup),
        summary = stringResource(
          if (work == BackupTasks.Work.RESTORING) R.string.restoring else R.string.restore_backup_summary,
        ),
        icon = R.drawable.sym_restore_page,
        enabled = work == null,
        onClick = { open.launch(OPEN_TYPES) },
        trailing = if (work == BackupTasks.Work.RESTORING) ({ Progress() }) else null,
      )
    }
  }

  val autoOn = status.folder != null
  RowGroup(title = stringResource(R.string.auto_backup)) {
    row {
      SwitchRow(
        title = stringResource(R.string.auto_backup_switch),
        summary = stringResource(R.string.auto_backup_summary),
        checked = autoOn,
        onCheckedChange = { if (it) pickFolder.launch(null) else viewModel.turnOffAutoBackup() },
      )
    }

    if (autoOn && status.failures > 0) {
      row {
        ActionRow(
          title = stringResource(R.string.auto_backup_failed),
          summary = stringResource(R.string.auto_backup_failed_summary),
          icon = R.drawable.sym_error_fill,
          destructive = true,
          onClick = { pickFolder.launch(status.folder) },
        )
      }
    }

    if (autoOn) {
      row {
        ActionRow(
          title = stringResource(R.string.auto_backup_folder),
          summary = status.folderName ?: stringResource(R.string.auto_backup_choose_folder),
          icon = R.drawable.sym_folder,
          onClick = { pickFolder.launch(status.folder) },
        )
      }

      row {
        ChoiceRow(
          title = stringResource(R.string.auto_backup_interval),
          options = BackupInterval.entries,
          selected = status.interval,
          label = { stringResource(it.label) },
          onSelect = viewModel::setInterval,
        )
      }
    }
  }

  if (autoOn) {
    Text(
      text = stringResource(R.string.auto_backup_rules),
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.padding(horizontal = 32.dp, vertical = 12.dp),
    )
  }

  if (creating) {
    val estimate by viewModel.estimate.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.loadEstimate() }
    CreateBackupSheet(
      estimate = estimate,
      includeOriginals = status.includeOriginals,
      onIncludeOriginals = viewModel::setIncludeOriginals,
      onSave = {
        creating = false
        save.launch("hush-backup-${LocalDate.now()}.zip")
      },
      onDismiss = { creating = false },
    )
  }

  pendingRestore?.let { pending ->
    RestoreDialog(pending.summary, onRestore = viewModel::restore, onDismiss = viewModel::dismissRestore)
  }

  result?.let {
    ResultDialog(it, onDownloadPacks = viewModel::downloadMissingPacks, onDismiss = viewModel::dismissResult)
  }
}

@Composable
private fun CreateBackupSheet(
  estimate: BackupEstimate?,
  includeOriginals: Boolean,
  onIncludeOriginals: (Boolean) -> Unit,
  onSave: () -> Unit,
  onDismiss: () -> Unit,
) {
  val context = LocalContext.current
  ExpandedSheet(onDismissRequest = onDismiss) {
    Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) {
      Text(
        text = stringResource(R.string.create_backup),
        style = MaterialTheme.typography.headlineSmall,
        modifier = Modifier.padding(horizontal = 24.dp),
      )

      if (estimate != null) {
        Text(
          text = contentsText(estimate.presets, estimate.sounds, estimate.alarms, settings = true),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )

        if (estimate.originalBytes > 0) {
          RowGroup(rowColor = RowGroupDefaults.sheetRowColor) {
            row {
              SwitchRow(
                title = stringResource(R.string.include_originals),
                summary = stringResource(
                  R.string.include_originals_summary,
                  Formatter.formatShortFileSize(context, estimate.originalBytes),
                ),
                checked = includeOriginals,
                onCheckedChange = onIncludeOriginals,
              )
            }
          }
        }
      }

      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 16.dp),
      ) {
        val bytes = estimate?.let { it.soundBytes + if (includeOriginals) it.originalBytes else 0 }
        Text(
          text = bytes?.let {
            stringResource(R.string.backup_size, Formatter.formatShortFileSize(context, it))
          }.orEmpty(),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.weight(1F),
        )

        Button(onClick = onSave, enabled = estimate != null) { Text(stringResource(R.string.save)) }
      }
    }
  }
}

@Composable
private fun RestoreDialog(summary: BackupSummary, onRestore: (RestoreMode, Boolean) -> Unit, onDismiss: () -> Unit) {
  var restoreSettings by rememberSaveable { mutableStateOf(false) }
  var confirmReplace by rememberSaveable { mutableStateOf(false) }
  val replaceLabel = stringResource(if (summary.mixesOnly) R.string.restore_replace_mixes else R.string.restore_replace)
  if (confirmReplace) {
    var replaceSettings by rememberSaveable { mutableStateOf(true) }
    AlertDialog(
      onDismissRequest = onDismiss,
      title = { Text(replaceLabel) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Text(
            stringResource(
              if (summary.mixesOnly) R.string.restore_replace_mixes_confirm else R.string.restore_replace_confirm,
            ),
          )

          if (!summary.mixesOnly) {
            SwitchLine(R.string.restore_settings, replaceSettings, onCheckedChange = { replaceSettings = it })
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { onRestore(RestoreMode.REPLACE, replaceSettings) }) { Text(replaceLabel) }
      },
      dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )

    return
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.restore_title)) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
          text = summary.createdAt?.let { stringResource(R.string.restore_created, formatTime(it)) }
            ?: stringResource(R.string.restore_mix_file),
          style = MaterialTheme.typography.titleSmall,
        )

        Text(
          contentsText(summary.presets, summary.sounds, summary.alarms, settings = !summary.mixesOnly),
        )

        if (summary.withOriginals) Text(stringResource(R.string.restore_with_originals))
        if (summary.missingPacks > 0) {
          Text(pluralStringResource(R.plurals.restore_missing_packs, summary.missingPacks, summary.missingPacks))
        }

        Spacer(Modifier.height(4.dp))
        Text(
          text = stringResource(R.string.restore_merge_summary),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (!summary.mixesOnly) {
          SwitchLine(R.string.restore_settings, restoreSettings, onCheckedChange = { restoreSettings = it })
        }

        TextButton(
          onClick = { confirmReplace = true },
          colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
          contentPadding = PaddingValues(0.dp),
        ) { Text(replaceLabel) }
      }
    },
    confirmButton = {
      TextButton(onClick = { onRestore(RestoreMode.MERGE, restoreSettings) }) {
        Text(stringResource(R.string.restore_merge))
      }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
  )
}

@Composable
private fun ResultDialog(result: RestoreResult, onDownloadPacks: () -> Unit, onDismiss: () -> Unit) {
  val missing = result.missingPacks.size
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.restore_done)) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(contentsText(result.presets, result.sounds, result.alarms, result.settings))
        if (result.activeAlarms > 0) {
          Text(pluralStringResource(R.plurals.restore_active_alarms, result.activeAlarms, result.activeAlarms))
        }

        if (missing > 0) Text(pluralStringResource(R.plurals.restore_packs_missing, missing, missing))
      }
    },
    confirmButton = {
      if (missing > 0) {
        TextButton(onClick = onDownloadPacks) { Text(stringResource(R.string.download_packs)) }
      } else {
        TextButton(onClick = onDismiss) { Text(stringResource(R.string.okay)) }
      }
    },
    dismissButton = if (missing >
      0
    ) {
      ({ TextButton(onClick = onDismiss) { Text(stringResource(R.string.okay)) } })
    } else {
      null
    },
  )
}

@Composable
private fun SwitchLine(@StringRes title: Int, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
  Row(
    verticalAlignment = Alignment.CenterVertically,
    modifier = Modifier
      .fillMaxWidth()
      .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
  ) {
    Text(stringResource(title), modifier = Modifier.weight(1F))
    Switch(checked = checked, onCheckedChange = null)
  }
}

@Composable
private fun Progress() {
  CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
}

/**
 * The counts that aren't zero, and the settings if [settings] is set, as one line.
 */
@Composable
private fun contentsText(presets: Int, sounds: Int, alarms: Int, settings: Boolean): String {
  val parts = listOfNotNull(
    presets.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.backup_mixes, it, it) },
    sounds.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.backup_sounds, it, it) },
    alarms.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.backup_alarms, it, it) },
    if (settings) stringResource(R.string.backup_settings) else null,
  )

  return parts.joinToString(" · ").replaceFirstChar { it.titlecase() }
}

@Composable
internal fun formatTime(millis: Long): String {
  val flags = DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH
  return DateUtils.formatDateTime(LocalContext.current, millis, flags)
}

private val BackupInterval.label: Int
  get() = when (this) {
    BackupInterval.DAILY -> R.string.daily
    BackupInterval.WEEKLY -> R.string.weekly
  }

private val OPEN_TYPES =
  arrayOf(AutoBackup.MIME_TYPE, "application/x-zip-compressed", "application/json", "application/octet-stream")
