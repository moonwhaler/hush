package com.nordinary.hush.ui.packs

import android.net.ConnectivityManager
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.getSystemService
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nordinary.hush.R
import com.nordinary.hush.models.getString
import com.nordinary.hush.packs.InstalledPack
import com.nordinary.hush.packs.PackDownload
import com.nordinary.hush.packs.PackInstaller
import com.nordinary.hush.packs.RepoPack
import com.nordinary.hush.packs.nameText
import com.nordinary.hush.ui.components.ConfirmDialog
import com.nordinary.hush.ui.components.DetailScaffold
import com.nordinary.hush.ui.components.LocalSnackbarHostState
import com.nordinary.hush.ui.components.TextInputDialog
import com.nordinary.hush.ui.theme.glassOr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private const val METERED_CONFIRMATION_BYTES = 20L * 1024 * 1024

@Composable
fun PacksScreen(onBack: () -> Unit, viewModel: PacksViewModel = hiltViewModel()) {
  val items by viewModel.items.collectAsStateWithLifecycle()
  val indexState by viewModel.indexState.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val snackbar = LocalSnackbarHostState.current
  val scope = rememberCoroutineScope()
  var addingFromGitHub by rememberSaveable { mutableStateOf(false) }
  var meteredDownload by rememberSaveable { mutableStateOf<PackDownload?>(null) }
  var repoPack by rememberSaveable { mutableStateOf<RepoPack?>(null) }
  var removing by rememberSaveable { mutableStateOf<Pair<String, List<String>>?>(null) }

  fun install(download: PackDownload) {
    val metered = context.getSystemService<ConnectivityManager>()?.isActiveNetworkMetered == true
    if (metered &&
      download.size > METERED_CONFIRMATION_BYTES
    ) {
      meteredDownload = download
    } else {
      viewModel.install(download)
    }
  }

  DetailScaffold(title = stringResource(R.string.packs), onBack = onBack) { padding ->
    LazyColumn(
      contentPadding = PaddingValues(
        start = 16.dp,
        end = 16.dp,
        top = padding.calculateTopPadding(),
        bottom = padding.calculateBottomPadding() + 24.dp,
      ),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      item {
        Column(Modifier.padding(horizontal = 8.dp)) {
          Text(
            text = stringResource(R.string.packs_description),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )

          TextButton(onClick = { addingFromGitHub = true }, modifier = Modifier.padding(top = 4.dp)) {
            Icon(painterResource(R.drawable.sym_add), contentDescription = null)
            Spacer(Modifier.padding(start = 8.dp))
            Text(stringResource(R.string.packs_add_from_github))
          }
        }
      }

      items(items, key = { it.id }) { item ->
        PackCard(
          item = item,
          onPrimary = {
            if (item.installState is PackInstaller.State.AwaitingConfirmation) {
              viewModel.confirm(item.key)
            } else {
              item.download?.let(::install)
            }
          },
          onSecondary = {
            when {
              item.installState != null -> viewModel.cancel(item.key)

              item.installed != null -> scope.launch {
                removing = item.id to viewModel.presetsUsing(item.installed).map { it.name }
              }
            }
          },
          modifier = Modifier.animateItem(),
        )
      }

      when (indexState) {
        PacksViewModel.IndexState.LOADING -> item {
          Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
        }

        PacksViewModel.IndexState.FAILED -> item {
          Column(Modifier.padding(horizontal = 8.dp, vertical = 16.dp)) {
            Text(stringResource(R.string.packs_index_failed), style = MaterialTheme.typography.bodyLarge)
            FilledTonalButton(onClick = viewModel::loadIndex, modifier = Modifier.padding(top = 8.dp)) {
              Text(stringResource(R.string.retry))
            }
          }
        }

        PacksViewModel.IndexState.LOADED -> Unit
      }
    }
  }

  if (addingFromGitHub) {
    val invalid = stringResource(R.string.packs_invalid_url)
    TextInputDialog(
      title = stringResource(R.string.packs_add_from_github),
      label = stringResource(R.string.packs_repository_url),
      initial = "",
      confirmLabel = stringResource(R.string.packs_look_up),
      onConfirm = { url ->
        scope.launch {
          try {
            repoPack = viewModel.lookUp(url)
          } catch (e: CancellationException) {
            throw e
          } catch (e: Exception) {
            snackbar.showSnackbar(packErrorText(context, e))
          }
        }
      },
      onDismiss = { addingFromGitHub = false },
      validate = { if (it.startsWith("https://github.com/")) null else invalid },
    )
  }

  repoPack?.let { pack ->
    ConfirmDialog(
      title = stringResource(R.string.packs_repo_title, pack.name),
      text = listOfNotNull(
        stringResource(R.string.packs_repo_message, pack.repoUrl, Formatter.formatShortFileSize(context, pack.size)),
        stringResource(R.string.packs_repo_no_checksum).takeIf { pack.sha256 == null },
      ).joinToString("\n\n"),
      confirmLabel = stringResource(R.string.packs_install),
      onConfirm = { install(PackDownload.of(pack)) },
      onDismiss = { repoPack = null },
    )
  }

  meteredDownload?.let { download ->
    ConfirmDialog(
      title = stringResource(R.string.packs_metered_title),
      text = stringResource(R.string.packs_metered_message, Formatter.formatShortFileSize(context, download.size)),
      confirmLabel = stringResource(R.string.packs_download),
      onConfirm = { viewModel.install(download) },
      onDismiss = { meteredDownload = null },
    )
  }

  removing?.let { (id, presets) ->
    val pack = items.find { it.id == id }?.installed ?: return@let
    val removed = stringResource(R.string.packs_removed)
    ConfirmDialog(
      title = stringResource(R.string.packs_remove_title, context.getString(pack.pack.nameText)),
      text = if (presets.isEmpty()) {
        stringResource(R.string.packs_remove_message)
      } else {
        stringResource(R.string.packs_remove_message_presets, presets.joinToString())
      },
      confirmLabel = stringResource(R.string.packs_remove),
      onConfirm = {
        scope.launch {
          viewModel.remove(pack)
          snackbar.showSnackbar(removed)
        }
      },
      onDismiss = { removing = null },
    )
  }
}

@Composable
private fun PackCard(item: PackItem, onPrimary: () -> Unit, onSecondary: () -> Unit, modifier: Modifier = Modifier) {
  val context = LocalContext.current
  val state = item.installState
  val colors = MaterialTheme.colorScheme
  val mutedColor = if (item.installed != null) colors.onSecondaryContainer else colors.onSurfaceVariant
  Surface(
    shape = RoundedCornerShape(24.dp),
    color = glassOr(if (item.installed != null) colors.secondaryContainer else colors.surfaceContainer),
    modifier = modifier.fillMaxWidth(),
  ) {
    Column(Modifier.padding(20.dp)) {
      Text(context.getString(item.name), style = MaterialTheme.typography.titleLarge)
      if (item.author.isNotEmpty()) {
        Text(
          item.author,
          style = MaterialTheme.typography.bodyMedium,
          color = mutedColor,
        )
      }

      val description = context.getString(item.description)
      if (description.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        Text(description, style = MaterialTheme.typography.bodyMedium)
      }

      val meta = listOfNotNull(
        item.sounds?.let { pluralStringResource(R.plurals.packs_sound_count, it, it) },
        item.size?.let { Formatter.formatShortFileSize(context, it) },
        item.licenses.takeIf { it.isNotEmpty() }?.joinToString(),
      ).joinToString(" · ")

      if (meta.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        Text(meta, style = MaterialTheme.typography.labelMedium, color = mutedColor)
      }

      when {
        state is PackInstaller.State.Downloading && state.total > 0 -> {
          Spacer(Modifier.height(12.dp))
          LinearWavyProgressIndicator(progress = {
            state.written.toFloat() / state.total
          }, modifier = Modifier.fillMaxWidth())
        }

        state is PackInstaller.State.Downloading || state == PackInstaller.State.Verifying -> {
          Spacer(Modifier.height(12.dp))
          LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
      }

      val status = when (state) {
        is PackInstaller.State.Downloading -> stringResource(
          R.string.packs_downloading,
          Formatter.formatShortFileSize(context, state.written),
        )

        PackInstaller.State.Verifying -> stringResource(R.string.packs_verifying)

        is PackInstaller.State.AwaitingConfirmation -> listOfNotNull(
          stringResource(R.string.packs_confirm_replace).takeIf { state.replacesOtherSource },
          state.affectedPresets.takeIf { it.isNotEmpty() }
            ?.let { stringResource(R.string.packs_confirm_presets, it.joinToString()) },
        ).joinToString(" ")

        is PackInstaller.State.Failed -> packErrorText(context, state.error)

        null -> item.installed?.let { stringResource(R.string.packs_installed_version, it.pack.version) }
      }

      if (!status.isNullOrEmpty()) {
        Spacer(Modifier.height(8.dp))
        Text(
          text = status,
          style = MaterialTheme.typography.bodyMedium,
          color = if (state is PackInstaller.State.Failed) {
            MaterialTheme.colorScheme.error
          } else {
            mutedColor
          },
        )
      }

      val showPrimary = when (state) {
        is PackInstaller.State.AwaitingConfirmation, is PackInstaller.State.Failed -> true
        null -> item.download != null
        else -> false
      }

      val showSecondary = state != null || item.installed != null
      if (showPrimary || showSecondary) {
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.align(Alignment.End)) {
          if (showSecondary) {
            TextButton(onClick = onSecondary, colors = ButtonDefaults.textButtonColors(contentColor = mutedColor)) {
              Text(stringResource(if (state == null) R.string.packs_remove else R.string.cancel))
            }
          }

          if (showPrimary) {
            Button(onClick = onPrimary) {
              Text(
                stringResource(
                  when {
                    state is PackInstaller.State.AwaitingConfirmation -> R.string.packs_continue
                    state is PackInstaller.State.Failed -> R.string.retry
                    item.installed != null -> R.string.packs_update
                    else -> R.string.packs_install
                  },
                ),
              )
            }
          }
        }
      }
    }
  }
}
