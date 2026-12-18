package com.nordinary.hush.ui.editor

import android.content.Context
import android.net.Uri
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipeLeft
import androidx.lifecycle.SavedStateHandle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import com.nordinary.hush.HiltTestActivity
import com.nordinary.hush.R
import com.nordinary.hush.data.models.UserSoundDto
import com.nordinary.hush.repository.UserSoundRepository
import com.nordinary.hush.testing.string
import com.nordinary.hush.ui.components.LocalSnackbarHostState
import com.nordinary.hush.ui.nav.EditorRoute
import com.nordinary.hush.ui.nav.HomeRoute
import com.nordinary.hush.useraudio.LoopRange
import com.nordinary.hush.useraudio.userSoundSource
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.inject.Inject
import kotlin.math.PI
import kotlin.math.sin

@HiltAndroidTest
class EditorScreenTest {

  @get:Rule(order = 0)
  val hiltRule = HiltAndroidRule(this)

  @get:Rule(order = 1)
  val composeRule = createAndroidComposeRule<HiltTestActivity>()

  @Inject
  lateinit var userSounds: UserSoundRepository

  private val context = ApplicationProvider.getApplicationContext<Context>()
  private val input = File(context.cacheDir, "editor-test.wav")

  @After
  fun tearDown() {
    input.delete()
    userSoundSource(context, SESSION_ID).delete()
  }

  @Test
  fun startHandleMovesTheLoop() {
    openEditor()
    setStart(3F)
    composeRule.onNodeWithText("0:03.0 to", substring = true).assertExists()
  }

  @Test
  fun aNewSoundGetsAFoundLoop() {
    openEditor()
    composeRule.onNodeWithText(string(R.string.user_sound_try_another)).assertExists()
    composeRule.onNodeWithText(string(R.string.user_sound_seam_seamless)).assertExists()
  }

  @Test
  fun tryAnotherChangesTheLoop() {
    openEditor()
    val before = handleSeconds(R.string.user_sound_loop_start) to handleSeconds(R.string.user_sound_loop_end)
    composeRule.onNodeWithText(string(R.string.user_sound_try_another)).performScrollTo().performClick()
    composeRule.waitForIdle()
    val after = handleSeconds(R.string.user_sound_loop_start) to handleSeconds(R.string.user_sound_loop_end)
    assertNotEquals(before, after)
  }

  @Test
  fun movingAnEdgeWhileFindingKeepsTheUsersLoop() {
    openEditor(seconds = 90, awaitFinder = false)
    setStart(3F)
    awaitFinder()
    assertEquals(3F, handleSeconds(R.string.user_sound_loop_start), 1e-3F)
  }

  @Test
  fun slidersAreLabelled() {
    openEditor()
    val sliders = composeRule.onAllNodes(hasSetProgress).fetchSemanticsNodes()
    assertEquals(3, sliders.size)
    sliders.forEach { assertTrue(it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().isNotEmpty()) }
  }

  @Test
  fun anEditedSoundOpensAtItsLoop() {
    openEditor { uri ->
      EditorRoute(
        SESSION_ID,
        UserSoundDto.Kind.RECORDING,
        uri,
        soundId = "user.sine",
        soundName = "Sine",
        loopStartSeconds = 2.0,
        loopSeconds = 5.0,
        crossfadeSeconds = 1.0,
      )
    }

    composeRule.onNodeWithText("0:02.0 to 0:07.0", substring = true).assertExists()
    composeRule.onNodeWithText(string(R.string.user_sound_find_loop)).assertExists()
  }

  @Test
  fun draggingTheEndShortensTheLoop() {
    openEditor()
    val before = handleSeconds(R.string.user_sound_loop_end)
    composeRule.onNodeWithContentDescription(string(R.string.user_sound_loop_end))
      .performTouchInput { swipeLeft(startX = centerX, endX = centerX - 200F) }
    composeRule.waitForIdle()
    assertTrue(handleSeconds(R.string.user_sound_loop_end) < before - 1F)
  }

  @Test
  fun aNewSoundLoopsAfterItsLeadingSilence() {
    openEditor(seconds = 90, silentSeconds = 3)
    assertTrue(handleSeconds(R.string.user_sound_loop_start) >= 3F - 0.05F)
  }

  @Test
  fun pinchingZoomsIntoTheWaveform() {
    openEditor(seconds = 90)
    val end = composeRule.onNodeWithContentDescription(string(R.string.user_sound_loop_end))
    val before = end.getBoundsInRoot().left
    composeRule.onNodeWithContentDescription(string(R.string.user_sound_waveform)).performTouchInput {
      pinch(center - Offset(40F, 0F), center + Offset(40F, 0F), center - Offset(300F, 0F), center + Offset(300F, 0F))
    }

    composeRule.waitForIdle()
    assertNotEquals(before, end.getBoundsInRoot().left)
  }

  @Test
  fun leavingTheEditorWhileSavingKeepsTheSound() {
    hiltRule.inject()
    val navController = openRecording(seconds = 120)
    composeRule.onNodeWithText(string(R.string.save)).performClick()
    awaitText(R.string.user_sound_saving)
    composeRule.runOnUiThread { navController.popBackStack() }

    composeRule.waitUntil(60_000) { runBlocking { userSounds.entries().first().isNotEmpty() } }
    composeRule.waitUntil(5_000) { !userSoundSource(context, SESSION_ID).exists() }
  }

  @Test
  fun backWaitsForTheSave() {
    hiltRule.inject()
    val navController = openRecording(seconds = 120)
    composeRule.onNodeWithText(string(R.string.save)).performClick()
    awaitText(R.string.user_sound_saving)
    composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
    composeRule.runOnIdle { assertTrue(navController.currentDestination?.hasRoute<EditorRoute>() == true) }
    composeRule.waitUntil(60_000) { runBlocking { userSounds.entries().first().isNotEmpty() } }
  }

  @Test
  fun aFailedSaveKeepsTheRecording() {
    val source = userSoundSource(context, SESSION_ID)
    writeSine(source, 12, 0)
    val repository = mockk<UserSoundRepository> {
      coEvery { add(any(), any(), any(), any(), any(), any(), any()) } throws IOException("disk full")
    }
    val handle = SavedStateHandle(mapOf("sessionId" to SESSION_ID, "kind" to UserSoundDto.Kind.RECORDING))
    val viewModel = composeRule.runOnUiThread { EditorViewModel(context, repository, handle) }
    composeRule.waitUntil(20_000) { viewModel.state.value is EditorViewModel.State.Ready }
    composeRule.runOnUiThread { viewModel.save("Sine") }
    composeRule.waitUntil(5_000) { viewModel.state.value is EditorViewModel.State.Ready }
    coVerify(exactly = 1) { repository.add(any(), any(), any(), any(), any(), any(), any()) }
    assertTrue(source.exists())
  }

  @Test
  fun leavingARecordingAsksFirst() {
    val navController = openRecording(seconds = 12)
    composeRule.onNodeWithText(string(R.string.cancel)).performClick()
    composeRule.onNodeWithText(string(R.string.recording_keep)).performClick()
    composeRule.onNodeWithText(string(R.string.recording_discard_title)).assertDoesNotExist()
    composeRule.onNodeWithText(string(R.string.save)).assertExists()
    assertTrue(userSoundSource(context, SESSION_ID).exists())

    composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
    composeRule.onNodeWithText(string(R.string.recording_discard)).performClick()
    composeRule.waitUntil(5_000) { !userSoundSource(context, SESSION_ID).exists() }
    composeRule.runOnIdle { assertTrue(navController.currentDestination?.hasRoute<HomeRoute>() == true) }
  }

  @Test
  fun leavingAnImportDoesNotAsk() {
    openRecording(seconds = 12, kind = UserSoundDto.Kind.IMPORT)
    composeRule.onNodeWithText(string(R.string.cancel)).performClick()
    composeRule.waitUntil(5_000) { !userSoundSource(context, SESSION_ID).exists() }
  }

  @Test
  fun theLoopOutlastsTheProcess() {
    writeSine(userSoundSource(context, SESSION_ID), 60, 0)
    val handle = SavedStateHandle(mapOf("sessionId" to SESSION_ID, "kind" to UserSoundDto.Kind.RECORDING))
    val first = composeRule.runOnUiThread { EditorViewModel(context, mockk(), handle) }
    composeRule.waitUntil(20_000) { first.state.value is EditorViewModel.State.Ready && !first.isFinding.value }
    composeRule.runOnUiThread {
      first.setLoop(7.0, 21.0)
      first.setCrossfade(1.5)
    }

    val second = composeRule.runOnUiThread { EditorViewModel(context, mockk(), handle) }
    composeRule.waitUntil(20_000) { second.state.value is EditorViewModel.State.Ready }
    composeRule.waitForIdle()
    assertEquals(LoopRange(7.0, 21.0, 1.5), second.range.value)
  }

  /**
   * Opens the editor on top of another screen.
   */
  private fun openRecording(
    seconds: Int,
    kind: UserSoundDto.Kind = UserSoundDto.Kind.RECORDING,
  ): NavHostController {
    writeSine(input, seconds, 0)
    lateinit var navController: NavHostController
    composeRule.setContent {
      navController = rememberNavController()
      MaterialTheme {
        CompositionLocalProvider(LocalSnackbarHostState provides remember { SnackbarHostState() }) {
          NavHost(navController, startDestination = HomeRoute) {
            composable<HomeRoute> {}
            composable<EditorRoute> { EditorScreen(onBack = navController::navigateUp, onSaved = {}) }
          }
        }
      }
    }

    val uri = Uri.fromFile(input).toString()
    composeRule.runOnUiThread {
      navController.navigate(EditorRoute(SESSION_ID, kind, uri, "Sine"))
    }

    awaitText(R.string.save)
    return navController
  }

  private fun awaitText(text: Int) = composeRule.waitUntil(10_000) {
    composeRule.onAllNodesWithText(string(text)).fetchSemanticsNodes().isNotEmpty()
  }

  private fun openEditor(
    seconds: Int = 12,
    silentSeconds: Int = 0,
    awaitFinder: Boolean = true,
    route: (sourceUri: String) -> EditorRoute = { EditorRoute(SESSION_ID, UserSoundDto.Kind.IMPORT, it, "Sine") },
  ) {
    writeSine(input, seconds, silentSeconds)
    val route = route(Uri.fromFile(input).toString())
    composeRule.setContent {
      MaterialTheme {
        CompositionLocalProvider(LocalSnackbarHostState provides remember { SnackbarHostState() }) {
          NavHost(rememberNavController(), startDestination = route) {
            composable<EditorRoute> { EditorScreen(onBack = {}, onSaved = {}) }
          }
        }
      }
    }

    awaitText(R.string.user_sound_loop)

    if (awaitFinder) awaitFinder()
  }

  private fun awaitFinder() {
    composeRule.waitUntil(20_000) {
      composeRule.onAllNodesWithText(string(R.string.user_sound_finding_loop)).fetchSemanticsNodes().isEmpty()
    }
  }

  private fun setStart(seconds: Float) {
    composeRule
      .onNode(hasContentDescription(string(R.string.user_sound_loop_start)) and hasSetProgress)
      .performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(seconds)) }
  }

  private fun handleSeconds(label: Int): Float = composeRule
    .onNode(hasContentDescription(string(label)) and hasSetProgress)
    .fetchSemanticsNode()
    .config[SemanticsProperties.ProgressBarRangeInfo]
    .current

  /**
   * Writes [seconds] of a mono 16-bit 220 Hz sine at 48 kHz as a WAV file, silent for its first [silentSeconds].
   */
  private fun writeSine(file: File, seconds: Int, silentSeconds: Int) {
    val frames = seconds * SAMPLE_RATE
    val silent = silentSeconds * SAMPLE_RATE
    val samples = ByteBuffer.allocate(frames * 2).order(ByteOrder.LITTLE_ENDIAN)
    repeat(frames) {
      val level = if (it < silent) 0.0 else sin(2 * PI * 220 * it / SAMPLE_RATE) * 8000
      samples.putShort(level.toInt().toShort())
    }

    val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
      .put("RIFF".toByteArray()).putInt(36 + frames * 2).put("WAVE".toByteArray())
      .put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
      .putInt(SAMPLE_RATE).putInt(SAMPLE_RATE * 2).putShort(2).putShort(16)
      .put("data".toByteArray()).putInt(frames * 2)

    file.outputStream().use {
      it.write(header.array())
      it.write(samples.array())
    }
  }

  private val hasSetProgress = SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)

  private companion object {
    const val SESSION_ID = "editor-test"
    const val SAMPLE_RATE = 48_000
  }
}
