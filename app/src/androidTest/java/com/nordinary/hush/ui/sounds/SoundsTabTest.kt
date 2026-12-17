package com.nordinary.hush.ui.sounds

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.test.espresso.Espresso
import com.nordinary.hush.R
import com.nordinary.hush.repository.SettingsRepository.HomeTab
import com.nordinary.hush.testing.FakePlayback
import com.nordinary.hush.testing.clearSettings
import com.nordinary.hush.testing.launchHome
import com.nordinary.hush.testing.string
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import io.mockk.verify
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@HiltAndroidTest
class SoundsTabTest {

  @get:Rule(order = 0)
  val hiltRule = HiltAndroidRule(this)

  @get:Rule(order = 1)
  val composeRule = createEmptyComposeRule()

  private val playback = FakePlayback()

  @BindValue
  @JvmField
  val controller = playback.controller

  private val whiteNoise get() = hasText(string(R.string.sound_noise_white)) and hasClickAction()
  private val wind get() = hasText(string(R.string.sound_texture_wind)) and hasClickAction()

  @Before
  fun setUp() = clearSettings()

  @After
  fun tearDown() = clearSettings()

  @Test
  fun tappingATileTogglesItsSound() {
    launchHome(HomeTab.SOUNDS).use {
      composeRule.onNode(whiteNoise).performClick()
      verify(timeout = 5000) { controller.playSound(WHITE_NOISE) }

      val playing = string(R.string.sound_playing_at, (FakePlayback.VOLUME * 100).toInt())
      composeRule.waitUntil(5000) {
        composeRule.onAllNodes(whiteNoise and hasStateDescription(playing)).fetchSemanticsNodes().isNotEmpty()
      }

      composeRule.onNode(whiteNoise).performClick()
      verify(timeout = 5000) { controller.stopSound(WHITE_NOISE) }
    }
  }

  @Test
  fun holdingATileOpensItsOptions() {
    launchHome(HomeTab.SOUNDS).use {
      composeRule.onNode(whiteNoise).performTouchInput { longClick() }
      composeRule.onNodeWithText(string(R.string.sound_noise_white_description)).assertExists()
    }
  }

  @Test
  fun slidingSidewaysOnAPlayingSoundChangesItsVolume() {
    launchHome(HomeTab.SOUNDS).use {
      composeRule.onNode(whiteNoise).performClick()
      verify(timeout = 5000) { controller.playSound(WHITE_NOISE) }

      composeRule.onNode(whiteNoise).performTouchInput { swipeRight() }
      verify(timeout = 5000) { controller.setSoundVolume(WHITE_NOISE, more(FakePlayback.VOLUME)) }
    }
  }

  @Test
  fun aPlayingTextureHasASpeedSliderAndNoiseHasNone() {
    playback.play(WIND)
    playback.play(WHITE_NOISE)
    launchHome(HomeTab.SOUNDS).use {
      composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(wind)
      composeRule.onNode(wind).performSemanticsAction(SemanticsActions.OnLongClick)
      composeRule.onNode(hasContentDescription(string(R.string.speed)) and hasProgress()).performSemanticsAction(
        SemanticsActions.SetProgress,
      ) { it(0.75F) }
      verify(timeout = 5000) { controller.setSoundSpeed(WIND, 75) }
      Espresso.pressBack()

      composeRule.onNode(whiteNoise).performTouchInput { longClick() }
      composeRule.onNodeWithText(string(R.string.sound_noise_white_description)).assertExists()
      composeRule.onNode(hasContentDescription(string(R.string.speed)) and hasProgress()).assertDoesNotExist()
    }
  }

  @Test
  fun aTileShowsItsSpeedWhileItPlays() {
    playback.play(WIND)
    playback.soundSpeeds.value = mapOf(WIND to 75)
    launchHome(HomeTab.SOUNDS).use {
      composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(wind)
      val playing = string(R.string.sound_playing_at_speed, (FakePlayback.VOLUME * 100).toInt(), 75)
      composeRule.waitUntil(5000) {
        composeRule.onAllNodes(wind and hasStateDescription(playing)).fetchSemanticsNodes().isNotEmpty()
      }
    }
  }

  @Test
  fun searchOpensFromTheTopBarAndFiltersTheSounds() {
    launchHome(HomeTab.SOUNDS).use {
      composeRule.onNodeWithContentDescription(string(R.string.search_and_filter)).performClick()
      composeRule.onNode(hasSetTextAction()).performTextInput(string(R.string.sound_noise_pink))
      composeRule.waitUntil(5000) { composeRule.onAllNodes(whiteNoise).fetchSemanticsNodes().isEmpty() }

      composeRule.onNodeWithContentDescription(string(R.string.clear_search)).performClick()
      composeRule.waitUntil(5000) { composeRule.onAllNodes(whiteNoise).fetchSemanticsNodes().isNotEmpty() }

      composeRule.onNodeWithContentDescription(string(R.string.close_search)).performClick()
      composeRule.waitUntil(5000) { composeRule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty() }
    }
  }

  @Test
  fun searchShowsMatchesInCollapsedGroups() {
    launchHome(HomeTab.SOUNDS).use {
      composeRule.onNodeWithContentDescription(string(R.string.collapse_all)).performClick()
      composeRule.waitUntil(5000) { composeRule.onAllNodes(whiteNoise).fetchSemanticsNodes().isEmpty() }

      composeRule.onNodeWithContentDescription(string(R.string.search_and_filter)).performClick()
      composeRule.onNode(hasSetTextAction()).performTextInput(string(R.string.sound_noise_white))
      composeRule.waitUntil(5000) { composeRule.onAllNodes(whiteNoise).fetchSemanticsNodes().isNotEmpty() }
    }
  }

  private fun hasProgress() = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)

  private fun hasStateDescription(value: String) = SemanticsMatcher.expectValue(
    SemanticsProperties.StateDescription,
    value,
  )

  @Test
  fun collapseAllHidesEveryGroupAndExpandAllShowsThemAgain() {
    launchHome(HomeTab.SOUNDS).use {
      composeRule.onNodeWithContentDescription(string(R.string.collapse_all)).performClick()
      composeRule.waitUntil(5000) { composeRule.onAllNodes(whiteNoise).fetchSemanticsNodes().isEmpty() }

      composeRule.onNodeWithContentDescription(string(R.string.expand_all)).performClick()
      composeRule.waitUntil(5000) { composeRule.onAllNodes(whiteNoise).fetchSemanticsNodes().isNotEmpty() }
    }
  }

  private companion object {
    const val WHITE_NOISE = "noise.white"
    const val WIND = "texture.wind"
  }
}
