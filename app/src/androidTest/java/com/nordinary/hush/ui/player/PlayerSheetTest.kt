package com.nordinary.hush.ui.player

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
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
import androidx.compose.ui.unit.DpRect
import com.nordinary.hush.R
import com.nordinary.hush.models.Preset
import com.nordinary.hush.repository.PresetRepository
import com.nordinary.hush.repository.SettingsRepository.HomeTab
import com.nordinary.hush.testing.FakePlayback
import com.nordinary.hush.testing.clearSettings
import com.nordinary.hush.testing.launchHome
import com.nordinary.hush.testing.string
import com.nordinary.hush.testing.withAnimations
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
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
  fun aNewMixStartsWithAClosedSheet() {
    launchHome(HomeTab.SOUNDS).use {
      openSheet()
      controller.stopSound(WHITE_NOISE)
      composeRule.onNodeWithTag(PLAYER_SCENE_TAG).assertDoesNotExist()
      playback.play(WHITE_NOISE)
      composeRule.onNodeWithText(string(R.string.unsaved_preset)).assertExists()
      composeRule.onNodeWithTag(PLAYER_SCENE_TAG).assertDoesNotExist()
    }
  }

  @Test
  fun draggingTheRingSetsTheStop() {
    launchHome(HomeTab.SOUNDS).use {
      openSheet()
      dial().performTouchInput { dragRingTo30() }
      verify(timeout = 5000) { controller.scheduleStop(30 * 60_000L) }
    }
  }

  @Test
  fun tappingTheRingSetsTheStop() {
    launchHome(HomeTab.SOUNDS).use {
      openSheet()
      dial().performTouchInput { click(ringPoint(30)) }
      verify(timeout = 5000) { controller.scheduleStop(30 * 60_000L) }
    }
  }

  @Test
  fun tapsOnTheTopTheMoonAndTheCornerSetNothing() {
    launchHome(HomeTab.SOUNDS).use {
      openSheet()
      dial().performTouchInput { click(ringPoint(0)) }
      dial().performTouchInput { click(center) }
      dial().performTouchInput { click(Offset(1F, 1F)) }
      composeRule.waitForIdle()
      verify(exactly = 0) { controller.scheduleStop(any(), any()) }
      verify(exactly = 0) { controller.clearStopSchedule() }
    }
  }

  @Test
  fun tapOnTheHandleKeepsTheStop() {
    playback.stopAt.value = System.currentTimeMillis() + 30 * 60_000L
    launchHome(HomeTab.SOUNDS).use {
      openSheet()
      dial().performTouchInput { click(ringPoint(30)) }
      composeRule.waitForIdle()
      verify(exactly = 0) { controller.scheduleStop(any(), any()) }
    }
  }

  @Test
  fun hintGoesOnceTheRingSetATimer() {
    launchHome(HomeTab.SOUNDS).use {
      openSheet()
      hint().assertExists()
      dial().performTouchInput { click(ringPoint(30)) }
      composeRule.onNodeWithText(string(R.string.sleep_timer_off)).performClick()
      composeRule.onNodeWithText(string(R.string.sleep_timer_off)).assertDoesNotExist()
      hint().assertDoesNotExist()
    }
  }

  @Test
  fun hintStaysAfterStopAfter() {
    launchHome(HomeTab.SOUNDS).use {
      openSheet()
      composeRule.onNodeWithText(string(R.string.sleep_timer_stop_after)).performClick()
      composeRule.onNodeWithText(string(R.string.okay)).performClick()
      composeRule.onNodeWithText(string(R.string.sleep_timer_off)).performClick()
      hint().assertExists()
    }
  }

  @Test
  fun demoMovesTheHandleAndSetsNothing() {
    withAnimations {
      launchHome(HomeTab.SOUNDS).use {
        val rest = openSheetBeforeTheDemo()
        assertTrue(advanceUntil { differs(ringColor(DEMO_PASSES), rest) })
        assertTrue(advanceUntil { !differs(ringColor(DEMO_PASSES), rest) })
        verify(exactly = 0) { controller.scheduleStop(any(), any()) }
        verify(exactly = 0) { controller.clearStopSchedule() }
      }
    }
  }

  @Test
  fun dragDuringTheDemoSetsTheDraggedStop() {
    withAnimations {
      launchHome(HomeTab.SOUNDS).use {
        val rest = openSheetBeforeTheDemo()
        assertTrue(advanceUntil { differs(ringColor(DEMO_PASSES), rest) })
        composeRule.mainClock.autoAdvance = true
        dial().performTouchInput { dragRingTo30() }
        verify(timeout = 5000) { controller.scheduleStop(30 * 60_000L) }
      }
    }
  }

  @Test
  fun turningTheTimerOffPlaysNoDemo() {
    playback.stopAt.value = System.currentTimeMillis() + 30 * 60_000L
    withAnimations {
      launchHome(HomeTab.SOUNDS).use {
        openSheet()
        composeRule.mainClock.autoAdvance = false
        val arc = ringColor(DEMO_PASSES)
        composeRule.onNodeWithText(string(R.string.sleep_timer_off)).performClick()
        assertTrue(advanceUntil { differs(ringColor(DEMO_PASSES), arc) })
        assertFalse(advanceUntil { !differs(ringColor(DEMO_PASSES), arc) })
      }
    }
  }

  @Test
  fun dialSitsBesideTheMix() {
    launchHome(HomeTab.SOUNDS).use {
      openSheet()
      val name = inScene(hasText(string(R.string.unsaved_preset))).getBoundsInRoot()
      val play = inScene(hasContentDescription(string(R.string.pause))).getBoundsInRoot()
      val dial = dial().getBoundsInRoot()
      assertTrue(name.right <= dial.left)
      assertTrue(play.right <= dial.left)
      assertTrue(play.top < dial.bottom)
    }
  }

  @Test
  fun nothingMovesWhileTheTimerIsSetAndTurnedOff() {
    val long = Preset("Rain on the old tin roof behind the mountain cabin", sortedMapOf(WHITE_NOISE to 0.8F))
    playback.currentPreset.value = long
    launchHome(HomeTab.SOUNDS).use {
      openSheet(long.name)
      hint().assertExists()
      val rest = sceneBounds(long.name)
      dial().performTouchInput { down(ringPoint(0)) }
      (5 until DIAL_TURN_MINUTES step 5).forEach { minutes ->
        dial().performTouchInput { moveTo(ringPoint(minutes)) }
        assertEquals("at $minutes minutes", rest, sceneBounds(long.name))
      }
      dial().performTouchInput { up() }
      composeRule.onNodeWithText(string(R.string.sleep_timer_off)).assertExists()
      assertEquals("with the timer set", rest, sceneBounds(long.name))
      composeRule.onNodeWithText(string(R.string.sleep_timer_off)).performClick()
      composeRule.onNodeWithText(string(R.string.sleep_timer_off)).assertDoesNotExist()
      assertEquals("with the timer off", rest, sceneBounds(long.name))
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
      inScene(hasText(string(R.string.unsaved_preset))).assertExists()
      inScene(hasContentDescription(string(R.string.pause))).performClick()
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

  private fun inScene(matcher: SemanticsMatcher) =
    composeRule.onNode(matcher and hasAnyAncestor(hasTestTag(PLAYER_SCENE_TAG)))

  private fun sceneBounds(name: String): List<DpRect> =
    listOf(inScene(hasText(name)), inScene(hasContentDescription(string(R.string.pause))), dial())
      .map { it.getBoundsInRoot() }

  private fun dial() = composeRule.onNodeWithContentDescription(string(R.string.sleep_timer))

  private fun hint() = composeRule.onNodeWithText(string(R.string.sleep_timer_hint), substring = true)

  private fun TouchInjectionScope.ringPoint(minutes: Int): Offset =
    ringPoint(center, RING_RADIUS.toPx(), minutes)

  private fun ringPoint(center: Offset, radius: Float, minutes: Int): Offset {
    val angle = Math.toRadians(minutes * 360.0 / DIAL_TURN_MINUTES)
    return center + Offset(radius * sin(angle).toFloat(), -radius * cos(angle).toFloat())
  }

  private fun TouchInjectionScope.dragRingTo30() {
    down(ringPoint(0))
    (3..30 step 3).forEach { moveTo(ringPoint(it)) }
    up()
  }

  private fun ringColor(minutes: Int): Color {
    val pixels = dial().captureToImage().toPixelMap()
    val center = Offset(pixels.width / 2F, pixels.height / 2F)
    val point = ringPoint(center, with(composeRule.density) { RING_RADIUS.toPx() }, minutes)
    return pixels[point.x.roundToInt(), point.y.roundToInt()]
  }

  /**
   * Opens the sheet with the clock held before the dial's demo, and returns the colour of the empty ring.
   */
  private fun openSheetBeforeTheDemo(): Color {
    composeRule.waitForIdle()
    composeRule.mainClock.autoAdvance = false
    composeRule.onNodeWithText(string(R.string.unsaved_preset)).performClick()
    assertTrue(
      advanceUntil {
        composeRule.onAllNodesWithContentDescription(string(R.string.sleep_timer)).fetchSemanticsNodes().isNotEmpty()
      },
    )
    composeRule.mainClock.advanceTimeBy(SHEET_SETTLE_MILLIS)
    return ringColor(DEMO_PASSES)
  }

  private fun differs(color: Color, from: Color): Boolean =
    abs(color.luminance() - from.luminance()) > ARC_CONTRAST

  private fun advanceUntil(condition: () -> Boolean): Boolean {
    repeat(DEMO_FRAMES) {
      composeRule.mainClock.advanceTimeBy(DEMO_STEP_MILLIS)
      if (condition()) return true
    }
    return false
  }

  private companion object {
    const val WHITE_NOISE = "noise.white"
    const val WIND = "texture.wind"
    const val DEMO_PASSES = 10
    const val DEMO_STEP_MILLIS = 100L
    const val DEMO_FRAMES = 30
    const val SHEET_SETTLE_MILLIS = 400L
    const val ARC_CONTRAST = 0.15F
  }
}
