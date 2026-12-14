package com.nordinary.hush.ui.automation

import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import com.nordinary.hush.R
import com.nordinary.hush.activity.MainActivity
import com.nordinary.hush.bluetooth.PairedAudioDevices
import com.nordinary.hush.bluetooth.PairedDevice
import com.nordinary.hush.di.BluetoothModule
import com.nordinary.hush.models.Preset
import com.nordinary.hush.repository.DeviceTriggerRepository
import com.nordinary.hush.repository.PresetRepository
import com.nordinary.hush.repository.SettingsRepository
import com.nordinary.hush.repository.SettingsRepository.HomeTab
import com.nordinary.hush.testing.FakePairedDevices
import com.nordinary.hush.testing.FakePlayback
import com.nordinary.hush.testing.clearSettings
import com.nordinary.hush.testing.launchHome
import com.nordinary.hush.testing.string
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.UninstallModules
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import javax.inject.Inject

@HiltAndroidTest
@UninstallModules(BluetoothModule::class)
class AutomationTest {

  @get:Rule(order = 0)
  val hiltRule = HiltAndroidRule(this)

  @get:Rule(order = 1)
  val composeRule = createEmptyComposeRule()

  private val playback = FakePlayback()
  private val paired = FakePairedDevices(listOf(PairedDevice(CAR, "Car"), PairedDevice(HEADPHONES, "Headphones")))

  @BindValue
  @JvmField
  val controller = playback.controller

  @BindValue
  @JvmField
  val pairedDevices: PairedAudioDevices = paired

  @Inject
  lateinit var presetRepository: PresetRepository

  @Inject
  lateinit var triggers: DeviceTriggerRepository

  @Inject
  lateinit var settings: SettingsRepository

  private val context = ApplicationProvider.getApplicationContext<Context>()
  private val alpha = Preset("Alpha", sortedMapOf("noise.white" to 0.5F))
  private val beta = Preset("Beta", sortedMapOf("noise.pink" to 0.5F))

  @Before
  fun setUp() = runBlocking {
    clearSettings()
    hiltRule.inject()
    presetRepository.save(alpha)
    presetRepository.save(beta)
  }

  @After
  fun tearDown() = clearSettings()

  @Test
  fun checkingADeviceInTheMixMenuAttachesItAndShowsItOnTheCard() {
    launchHome(HomeTab.PRESETS).use {
      openChecklist("Alpha")
      clickLast("Headphones")
      composeRule.waitUntil(5000) { presetOf(HEADPHONES) == alpha.id }

      Espresso.pressBack()
      composeRule.onNodeWithText("Headphones").assertExists()
    }
  }

  @Test
  fun uncheckingADeviceDetachesIt() {
    attach(HEADPHONES, "Headphones", alpha)
    launchHome(HomeTab.PRESETS).use {
      openChecklist("Alpha")
      clickLast("Headphones")
      composeRule.waitUntil(5000) { presetOf(HEADPHONES) == null }
    }
  }

  @Test
  fun checkingADeviceOfAnotherMixAsksToMoveIt() {
    attach(HEADPHONES, "Headphones", beta)
    launchHome(HomeTab.PRESETS).use {
      openChecklist("Alpha")
      composeRule.onNodeWithText(string(R.string.device_plays, "Beta")).assertExists()
      clickLast("Headphones")
      composeRule.onNodeWithText(string(R.string.move)).performClick()
      composeRule.waitUntil(5000) { presetOf(HEADPHONES) == alpha.id }
    }
  }

  @Test
  fun automationPageChangesTheMixAndRemovesTheDevice() {
    attach(HEADPHONES, "Headphones", alpha)
    launchAutomation().use {
      composeRule.onNodeWithText(string(R.string.device_plays, "Alpha")).assertExists()
      composeRule.onNodeWithText("Headphones").performClick()
      clickLast("Beta")
      composeRule.waitUntil(5000) { presetOf(HEADPHONES) == beta.id }

      composeRule.onNodeWithContentDescription(string(R.string.remove_device, "Headphones")).performClick()
      composeRule.waitUntil(5000) { presetOf(HEADPHONES) == null }
    }
  }

  @Test
  fun addDeviceAttachesThePickedDeviceToTheChosenMix() {
    attach(HEADPHONES, "Headphones", alpha)
    launchAutomation().use {
      composeRule.onNodeWithText(string(R.string.add_device)).performClick()
      clickLast("Car")
      clickLast("Beta")
      composeRule.waitUntil(5000) { presetOf(CAR) == beta.id }

      composeRule.onNodeWithText(string(R.string.add_device)).performClick()
      clickLast("Headphones")
      clickLast("Beta")
      composeRule.onNodeWithText(string(R.string.move)).performClick()
      composeRule.waitUntil(5000) { presetOf(HEADPHONES) == beta.id }
    }
  }

  @Test
  fun hubSummaryAndSwitch() {
    attach(HEADPHONES, "Headphones", alpha)
    launchSettings().use {
      val count = context.resources.getQuantityString(R.plurals.automation_device_count, 1, 1)
      composeRule.onNodeWithText(count).assertExists()
      composeRule.onNodeWithText(string(R.string.automation)).performClick()
      composeRule.onNodeWithText(string(R.string.play_mixes_on_connect)).performClick()
      composeRule.waitUntil(5000) { !settings.isPlayOnConnect() }
    }
  }

  @Test
  fun missingPermissionShowsAWarningAndKeepsTheDevice() {
    paired.permission = false
    attach(HEADPHONES, "Headphones", alpha)
    launchAutomation().use {
      composeRule.onNodeWithText(string(R.string.bluetooth_permission_missing)).assertExists()
      composeRule.onNodeWithText(string(R.string.device_plays, "Alpha")).assertExists()
    }
  }

  @Test
  fun anUnpairedDeviceIsMarked() {
    attach(SPEAKER, "Speaker", alpha)
    launchAutomation().use {
      composeRule.onNodeWithText(string(R.string.device_plays_not_paired, "Alpha")).assertExists()
    }
  }

  /**
   * Clicks the topmost node with [text]; an open sheet lies above the screen behind it.
   */
  private fun clickLast(text: String) {
    composeRule.onAllNodes(hasText(text) and hasClickAction()).onLast().performClick()
  }

  private fun openChecklist(preset: String) {
    composeRule.onNodeWithContentDescription(string(R.string.preset_options, preset)).performClick()
    composeRule.onNodeWithText(string(R.string.play_on_connect)).performClick()
  }

  private fun attach(address: String, name: String, preset: Preset) = runBlocking {
    triggers.attach(address, name, preset.id)
  }

  private fun presetOf(address: String) = runBlocking { triggers.get(address)?.presetId }

  private fun launchSettings(): ActivityScenario<MainActivity> {
    return ActivityScenario.launch(
      Intent(context, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES),
    )
  }

  private fun launchAutomation(): ActivityScenario<MainActivity> {
    return launchSettings().also { composeRule.onNodeWithText(string(R.string.automation)).performClick() }
  }

  private companion object {
    const val HEADPHONES = "AA:AA:AA:AA:AA:AA"
    const val CAR = "CC:CC:CC:CC:CC:CC"
    const val SPEAKER = "DD:DD:DD:DD:DD:DD"
  }
}
