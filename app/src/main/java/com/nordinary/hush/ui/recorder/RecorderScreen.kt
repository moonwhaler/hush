package com.nordinary.hush.ui.recorder

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.text.format.DateUtils
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nordinary.hush.R
import com.nordinary.hush.ui.components.DetailScaffold

@Composable
fun RecorderScreen(
  onBack: () -> Unit,
  onRecorded: (sessionId: String) -> Unit,
  viewModel: RecorderViewModel = hiltViewModel(),
) {
  val state by viewModel.state.collectAsStateWithLifecycle()
  val level by viewModel.level.collectAsStateWithLifecycle()
  val seconds by viewModel.recordedSeconds.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val activity = LocalActivity.current
  val recording = state == RecorderViewModel.State.RECORDING
  fun checkPermission() =
    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
  var hasPermission by remember { mutableStateOf(checkPermission()) }
  var denied by rememberSaveable { mutableStateOf(false) }
  val permissionRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
    denied = !granted
    hasPermission = granted
    viewModel.onPermissionResult(granted)
  }

  val view = LocalView.current
  DisposableEffect(recording) {
    view.keepScreenOn = recording
    onDispose { view.keepScreenOn = false }
  }

  LifecycleEventEffect(Lifecycle.Event.ON_START) { hasPermission = checkPermission() }
  LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
    if (activity?.isChangingConfigurations != true) viewModel.stop()
  }

  LaunchedEffect(state) {
    if (state == RecorderViewModel.State.FINISHED) onRecorded(viewModel.sessionId)
  }

  val leave = rememberLeaveAction(unsaved = recording, onBack = onBack)
  DetailScaffold(title = stringResource(R.string.recorder), onBack = leave) { padding ->
    Column(
      Modifier
        .fillMaxSize()
        .padding(padding)
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 24.dp, vertical = 8.dp),
      verticalArrangement = Arrangement.spacedBy(24.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Text(
        text = stringResource(R.string.recorder_hint),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      Text(DateUtils.formatElapsedTime(seconds.toLong()), style = MaterialTheme.typography.displayLarge)

      val animatedLevel by animateFloatAsState(level, label = "level")
      val levelLabel = stringResource(R.string.recorder_level)
      LinearWavyProgressIndicator(
        progress = { animatedLevel },
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = levelLabel },
      )

      Button(
        onClick = {
          when {
            recording -> viewModel.stop()
            hasPermission -> viewModel.start()
            else -> permissionRequest.launch(Manifest.permission.RECORD_AUDIO)
          }
        },
      ) {
        Icon(
          painterResource(if (recording) R.drawable.sym_stop_fill else R.drawable.sym_mic_fill),
          contentDescription = null,
          modifier = Modifier.size(18.dp),
        )

        Spacer(Modifier.width(8.dp))
        Text(stringResource(if (recording) R.string.recorder_stop else R.string.recorder_start))
      }

      if (state == RecorderViewModel.State.FAILED) {
        Text(stringResource(R.string.recorder_failed), color = MaterialTheme.colorScheme.error)
      }

      if (denied && !hasPermission) {
        Text(stringResource(R.string.recorder_permission_denied), color = MaterialTheme.colorScheme.error)
        val rationale = activity != null &&
          ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.RECORD_AUDIO)
        if (!rationale) {
          TextButton(
            onClick = {
              context.startActivity(
                Intent(
                  Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                  Uri.fromParts("package", context.packageName, null),
                ),
              )
            },
          ) {
            Text(stringResource(R.string.open_app_settings))
          }
        }
      }
    }
  }
}
