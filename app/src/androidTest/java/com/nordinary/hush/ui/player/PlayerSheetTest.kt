package com.nordinary.hush.ui.player

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.nordinary.hush.R
import com.nordinary.hush.models.Preset
import com.nordinary.hush.repository.PresetRepository
import com.nordinary.hush.repository.SettingsRepository.HomeTab
import com.nordinary.hush.testing.FakePlayback
import com.nordinary.hush.testing.clearSettings
import com.nordinary.hush.testing.launchHome
import com.nordinary.hush.testing.string
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import javax.inject.Inject
import kotlin.math.cos
import kotlin.math.sin

@HiltAndroidTest
class PlayerSheetTest {

  @get:Rule(order = 0)
  val hiltRule = HiltAndroidRule(this)

  @get:Rule(order = 1)
  val composeRule = createEmptyComposeRule()

  private val playback = FakePlayback()

  @BindValue
  @JvmField
  val controller = playback.controller

  @Inject
  lateinit var presetRepository: PresetRepository

  private val saved = Preset("Calm", sortedMapOf(WHITE_NOISE to 0.8F))

  @Before
  fun setUp() {
    clearSettings()
    hiltRule.inject()
    playback.play(WHITE_NOISE)
  }

  @After
  fun tearDown() = clearSettings()

  @Test
  fun dialSetsTheStop() {
    launchHome(HomeTab.SOUNDS).use {
      openSheet()
      dial().performSemanticsAction(SemanticsActions.SetProgress) { it(30F) }
      verify(timeout = 5000) { controller.scheduleStop(30 * 60_000L) }
    }
  }

  @Test
  fun draggingTheRingSetsTheStop() {
    launchHome(HomeTab.SOUNDS).use {
      openSheet()
      dial().performTouchInput {
        val radius = width / 2F - 10.dp.toPx()
        val points = (0..9).map { step ->
          val angle = Math.toRadians(step * 10.0 - 90.0)
          center + Offset(radius * cos(angle).toFloat(), radius * sin(angle).toFloat())
        }
        down(points.first())
        points.drop(1).forEach { moveTo(it) }
        up()
      }
      verify(timeout = 5000) { controller.scheduleStop(30 * 60_000L) }
    }
  }

  @Test
  fun dialAtZeroClearsTheStop() {
    playback.stopAt.value = System.currentTimeMillis() + 30 * 60_000L
    launchHome(HomeTab.SOUNDS).use {
      openSheet()
      dial().performSemanticsAction(SemanticsActions.SetProgress) { it(0F) }
      verify(timeout = 5000) { controller.clearStopSchedule() }
    }
  }

  @Test
  fun plusFiveExtendsTheStop() {
    playback.stopAt.value = System.currentTimeMillis() + 30 * 60_000L
    launchHome(HomeTab.SOUNDS).use {
      openSheet()
      composeRule.onNodeWithText(string(R.string.sleep_timer_add_five)).performClick()
      verify(timeout = 5000) { controller.scheduleStop(more(34 * 60_000L), true) }
    }
  }

  @Test
  fun stopAfterOpensTheDurationDialog() {
    launchHome(HomeTab.SOUNDS).use {
      openSheet()
      composeRule.onNodeWithText(string(R.string.sleep_timer_stop_after)).performClick()
      composeRule.onNodeWithText(string(R.string.okay)).assertExists()
    }
  }

  @Test
  fun removeButtonStopsTheSound() {
    launchHome(HomeTab.SOUNDS).use {
      openSheet()
      composeRule
        .onNodeWithContentDescription(string(R.string.remove_sound, string(R.string.sound_noise_white)))
        .performClick()
      verify(timeout = 5000) { controller.stopSound(WHITE_NOISE) }
    }
  }

  @Test
  fun tuneButtonShowsTheDescription() {
    launchHome(HomeTab.SOUNDS).use {
      openSheet()
      composeRule
        .onNodeWithContentDescription(string(R.string.adjust_sound, string(R.string.sound_noise_white)))
        .performClick()
      composeRule.onNodeWithText(string(R.string.sound_noise_white_description)).assertExists()
    }
  }

  @Test
  fun tuneSheetChangesTheSpeedOfATexture() {
    playback.play(WIND)
    launchHome(HomeTab.SOUNDS).use {
      openSheet()
      composeRule
        .onNodeWithContentDescription(string(R.string.adjust_sound, string(R.string.sound_texture_wind)))
        .performScrollTo()
        .performClick()
      composeRule.onNode(hasContentDescription(string(R.string.speed)) and hasProgress()).performSemanticsAction(
        SemanticsActions.SetProgress,
      ) { it(0.6F) }
      verify(timeout = 5000) { controller.setSoundSpeed(WIND, 60) }
      composeRule.onNodeWithContentDescription(string(R.string.speed_percent, 60)).assertExists()
    }
  }

  @Test
  fun tuneSheetOfANoiseHasNoSpeed() {
    launchHome(HomeTab.SOUNDS).use {
      openSheet()
      composeRule
        .onNodeWithContentDescription(string(R.string.adjust_sound, string(R.string.sound_noise_white)))
        .performClick()
      composeRule.onNodeWithText(string(R.string.sound_noise_white_description)).assertExists()
      composeRule.onNode(hasContentDescription(string(R.string.speed)) and hasProgress()).assertDoesNotExist()
    }
  }

  @Test
  fun saveWritesTheChangedSpeedToItsPreset() {
    playback.play(WIND)
    playback.soundSpeeds.value = mapOf(WIND to 80)
    val windMix = Preset("Breeze", sortedMapOf(WHITE_NOISE to FakePlayback.VOLUME, WIND to FakePlayback.VOLUME))
    runBlocking { presetRepository.save(windMix) }
    playback.currentPreset.value = windMix
    playback.presetChanged.value = true
    launchHome(HomeTab.SOUNDS).use {
      openSheet(windMix.name)
      composeRule.onNodeWithText(string(R.string.save)).performScrollTo().performClick()
      composeRule.waitUntil(5000) {
        runBlocking { presetRepository.get(windMix.id)?.soundSpeeds } == sortedMapOf(WIND to 80)
      }
    }
  }

  @Test
  fun slidersAreLabelled() {
    launchHome(HomeTab.SOUNDS).use {
      openSheet()
      val sliders = composeRule
        .onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
        .fetchSemanticsNodes()
      assertTrue(sliders.isNotEmpty())
      sliders.forEach { assertTrue(it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().isNotEmpty()) }
    }
  }

  @Test
  fun moonSceneShowsTheMixAndPausesIt() {
    launchHome(HomeTab.SOUNDS).use {
      openSheet()
      val inScene = hasAnyAncestor(hasTestTag(PLAYER_SCENE_TAG))
      composeRule.onNode(hasText(string(R.string.unsaved_preset)) and inScene).assertExists()
      composeRule.onNode(hasContentDescription(string(R.string.pause)) and inScene).performClick()
      verify(timeout = 5000) { controller.pause() }
    }
  }

  @Test
  fun unchangedSavedMixShowsSaved() {
    playback.currentPreset.value = saved
    launchHome(HomeTab.SOUNDS).use {
      openSheet(saved.name)
      composeRule.onNodeWithText(string(R.string.mix_saved)).performScrollTo().assertIsNotEnabled()
    }
  }

  @Test
  fun saveWritesTheChangedMixToItsPreset() {
    runBlocking { presetRepository.save(saved) }
    playback.currentPreset.value = saved
    playback.presetChanged.value = true
    launchHome(HomeTab.SOUNDS).use {
      openSheet(saved.name)
      composeRule.onAllNodes(hasText(string(R.string.mix_changed), substring = true)).onFirst().assertExists()
      composeRule.onNodeWithText(string(R.string.save)).performScrollTo().performClick()
      composeRule.waitUntil(5000) {
        runBlocking { presetRepository.get(saved.id)?.soundStates } == sortedMapOf(WHITE_NOISE to FakePlayback.VOLUME)
      }
    }
  }

  @Test
  fun revertPlaysThePresetAgain() {
    playback.currentPreset.value = saved
    playback.presetChanged.value = true
    launchHome(HomeTab.SOUNDS).use {
      openSheet(saved.name)
      composeRule.onNodeWithText(string(R.string.revert)).performScrollTo().performClick()
      verify(timeout = 5000) { controller.playPreset(saved) }
    }
  }

  @Test
  fun saveAsNewMixSavesTheMixUnderANewName() {
    playback.currentPreset.value = saved
    playback.presetChanged.value = true
    launchHome(HomeTab.SOUNDS).use {
      openSheet(saved.name)
      composeRule.onNodeWithText(string(R.string.save_as_new_preset)).performScrollTo().performClick()
      composeRule.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextInput("Calmer")
      composeRule.onAllNodes(hasText(string(R.string.save)) and hasClickAction()).onLast().performClick()
      verify(timeout = 5000) { controller.saveCurrentPreset("Calmer") }
    }
  }

  private fun hasProgress() = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)

  private fun openSheet(title: String = string(R.string.unsaved_preset)) {
    composeRule.onNodeWithText(title).performClick()
    composeRule.onNodeWithTag(PLAYER_SCENE_TAG).assertExists()
  }

  private fun dial() = composeRule.onNodeWithContentDescription(string(R.string.sleep_timer))

  private companion object {
    const val WHITE_NOISE = "noise.white"
    const val WIND = "texture.wind"
  }
}
