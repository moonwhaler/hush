package com.nordinary.hush.activity

import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.provider.AlarmClock
import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nordinary.hush.R
import com.nordinary.hush.engine.SoundPlayerManager
import com.nordinary.hush.repository.PresetRepository
import com.nordinary.hush.repository.SettingsRepository
import com.nordinary.hush.repository.SettingsRepository.HomeTab
import com.nordinary.hush.service.SoundPlaybackService
import com.nordinary.hush.ui.HushApp
import com.nordinary.hush.ui.components.LocalWindDown
import com.nordinary.hush.ui.components.rememberWindDown
import com.nordinary.hush.ui.components.windDown
import com.nordinary.hush.ui.intro.Intro
import com.nordinary.hush.ui.nav.LaunchRequest
import com.nordinary.hush.ui.settings.SettingsPage
import com.nordinary.hush.ui.theme.Contrast
import com.nordinary.hush.ui.theme.HushTheme
import com.nordinary.hush.ui.theme.LocalSky
import com.nordinary.hush.ui.theme.ThemeMode
import com.nordinary.hush.ui.theme.isDarkTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

  @set:Inject
  internal lateinit var playbackServiceController: SoundPlaybackService.Controller

  @set:Inject
  internal lateinit var presetRepository: PresetRepository

  @set:Inject
  internal lateinit var settingsRepository: SettingsRepository

  private val launchRequests = Channel<LaunchRequest>(Channel.UNLIMITED)

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    val reopened = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
    if (savedInstanceState == null && !reopened) handleIntent(intent)
    val initialTab = settingsRepository.launchTab()
    val requests = launchRequests.receiveAsFlow()
    val playIntro = savedInstanceState == null && settingsRepository.isIntroEnabled()
    setContent {
      val appearanceFlow = remember { settingsRepository.appearanceFlow() }
      val appearance by appearanceFlow.collectAsStateWithLifecycle(settingsRepository.appearance())
      LaunchedEffect(appearance.mode) {
        getSystemService(UiModeManager::class.java).setApplicationNightMode(
          when (appearance.mode) {
            ThemeMode.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
            ThemeMode.LIGHT -> UiModeManager.MODE_NIGHT_NO
            ThemeMode.DARK -> UiModeManager.MODE_NIGHT_YES
          },
        )
      }

      val dark = isDarkTheme(appearance)
      LaunchedEffect(dark) {
        val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
        enableEdgeToEdge(style, style)
      }

      val stopAt by remember { playbackServiceController.getStopScheduleMillis() }.collectAsStateWithLifecycle(null)
      val stopStart by remember { playbackServiceController.getStopScheduleStartMillis() }
        .collectAsStateWithLifecycle(null)

      val state by remember { playbackServiceController.getState() }
        .collectAsStateWithLifecycle(SoundPlayerManager.State.STOPPED)

      val touchExploration = getSystemService(AccessibilityManager::class.java).isTouchExplorationEnabled
      HushTheme(appearance) {
        val windDown = rememberWindDown(stopAt, stopStart, state == SoundPlayerManager.State.PLAYING).takeIf {
          LocalSky.current != null && appearance.contrast != Contrast.HIGH && !touchExploration
        }

        CompositionLocalProvider(LocalWindDown provides windDown) {
          Box(Modifier.fillMaxSize().windDown()) {
            HushApp(initialTab = initialTab, launchRequests = requests)
          }
        }
      }

      var introRunning by rememberSaveable { mutableStateOf(playIntro) }
      if (introRunning) Intro(onFinished = { introRunning = false })
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    handleIntent(intent)
  }

  private fun handleIntent(intent: Intent) {
    val dataString = intent.dataString ?: ""
    val request = when {
      intent.hasExtra(EXTRA_TAB) -> LaunchRequest.OpenTab(
        tab = HomeTab.valueOf(requireNotNull(intent.getStringExtra(EXTRA_TAB))),
        alarmId = intent.getIntExtra(EXTRA_ALARM_ID, -1).takeIf { it >= 0 },
      )

      intent.hasExtra(EXTRA_SETTINGS_PAGE) -> LaunchRequest.OpenSettingsPage(
        SettingsPage.valueOf(requireNotNull(intent.getStringExtra(EXTRA_SETTINGS_PAGE))),
      )

      Intent.ACTION_APPLICATION_PREFERENCES == intent.action -> LaunchRequest.OpenSettings

      AlarmClock.ACTION_SHOW_ALARMS == intent.action -> LaunchRequest.OpenTab(HomeTab.ALARMS)

      Intent.ACTION_VIEW == intent.action &&
        dataString.startsWith("${PresetRepository.URI_SCHEME}://${PresetRepository.URI_AUTHORITY_PRESET}") -> {
        val preset = presetRepository.readFromUrl(dataString)
        if (preset != null) {
          playbackServiceController.playPreset(preset)
          null
        } else {
          LaunchRequest.Message(R.string.preset_url_invalid)
        }
      }

      else -> null
    }

    request?.also(launchRequests::trySend)
  }

  companion object {
    internal const val EXTRA_TAB = "tab"
    internal const val EXTRA_ALARM_ID = "alarmId"
    private const val EXTRA_SETTINGS_PAGE = "settingsPage"

    /**
     * An intent that opens [tab] of the main screen; [alarmId] expands that alarm on the alarms tab.
     */
    fun intent(context: Context, tab: HomeTab, alarmId: Int? = null): Intent {
      return Intent(context, MainActivity::class.java)
        .putExtra(EXTRA_TAB, tab.name)
        .apply { if (alarmId != null) putExtra(EXTRA_ALARM_ID, alarmId) }
    }

    /**
     * An intent that opens the backup settings.
     */
    fun backupIntent(context: Context): Intent {
      return Intent(context, MainActivity::class.java)
        .putExtra(EXTRA_SETTINGS_PAGE, SettingsPage.BACKUP.name)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
  }
}
