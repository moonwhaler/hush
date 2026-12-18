package com.nordinary.hush.engine

import com.nordinary.hush.engine.mixer.ConstantSource
import com.nordinary.hush.engine.mixer.FadeEnd
import com.nordinary.hush.engine.source.SoundSource
import com.nordinary.hush.engine.source.SoundSourceFactory
import com.nordinary.hush.models.SoundGroup
import com.nordinary.hush.models.SoundInfo
import com.nordinary.hush.models.Text
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

@RunWith(RobolectricTestRunner::class)
class MixerSoundPlayerTest {

  private val mixer = FakeMixer()
  private val scope = CoroutineScope(Job())
  private val source = ConstantSource(0.5F)

  @Test
  fun play_addsVoiceAndFadesIn() {
    val player = player()
    player.setFadeInDuration(3.seconds)
    player.setVolume(0.5F)
    player.play()

    assertEquals(SoundPlayer.State.PLAYING, player.state)
    val voice = mixer.voices.getValue(1)
    assertEquals(source, voice.source)
    assertEquals(0.25F, voice.gain)
    mixer.fades.single().run {
      assertEquals(1F, target)
      assertEquals(3.seconds, duration)
      assertEquals(FadeEnd.NONE, end)
    }
  }

  @Test
  fun play_buffersWhileSourceIsCreated() = runTest {
    val deferred = CompletableDeferred<SoundSource>()
    val player = MixerSoundPlayer({ _, _ -> deferred.await() }, mixer, this, 1L)
    player.play()
    assertEquals(SoundPlayer.State.BUFFERING, player.state)
    player.play()

    deferred.complete(source)
    advanceUntilIdle()
    assertEquals(SoundPlayer.State.PLAYING, player.state)
    assertEquals(1, mixer.voices.size)
  }

  @Test
  fun pauseWhileBuffering_cancelsSourceCreation() = runTest {
    val factory = SoundSourceFactory { _, _ -> CompletableDeferred<SoundSource>().await() }
    val player = MixerSoundPlayer(factory, mixer, this, 1L)
    player.play()
    player.pause(false)
    assertEquals(SoundPlayer.State.PAUSED, player.state)

    player.play()
    assertEquals(SoundPlayer.State.BUFFERING, player.state)
    player.stop(false)
    assertEquals(SoundPlayer.State.STOPPED, player.state)
    advanceUntilIdle()
    assertTrue(mixer.voices.isEmpty())
  }

  @Test
  fun pause_fadesOutThenPauses() {
    val player = player()
    player.setFadeOutDuration(4.seconds)
    player.play()
    player.pause(false)

    assertEquals(SoundPlayer.State.PAUSING, player.state)
    val fade = mixer.fades.last()
    assertEquals(0F, fade.target)
    assertEquals(4.seconds, fade.duration)
    assertEquals(FadeEnd.PAUSE, fade.end)
    fade.onDone()
    assertEquals(SoundPlayer.State.PAUSED, player.state)

    player.play()
    assertEquals(SoundPlayer.State.PLAYING, player.state)
    assertEquals(1F, mixer.fades.last().target)
    assertEquals(1, mixer.voices.size)
  }

  @Test
  fun pauseWhilePausing_keepsRunningFade() {
    val player = player()
    player.play()
    player.pause(false)
    val fades = mixer.fades.size
    player.pause(false)
    assertEquals(fades, mixer.fades.size)
    assertEquals(SoundPlayer.State.PAUSING, player.state)
  }

  @Test
  fun stopWhilePaused_removesVoiceAtOnce() {
    val player = player()
    player.play()
    player.pause(true)
    player.stop(false)
    assertEquals(SoundPlayer.State.STOPPED, player.state)
    assertEquals(Duration.ZERO, mixer.fades.last().duration)
    assertEquals(FadeEnd.REMOVE, mixer.fades.last().end)
  }

  @Test
  fun immediatePause_pausesAtOnce() {
    val player = player()
    player.play()
    player.pause(true)
    assertEquals(SoundPlayer.State.PAUSED, player.state)
    assertEquals(Duration.ZERO, mixer.fades.last().duration)
    assertEquals(FadeEnd.PAUSE, mixer.fades.last().end)
  }

  @Test
  fun stop_fadesOutThenRemovesVoice() {
    val player = player()
    player.play()
    player.stop(false)
    assertEquals(SoundPlayer.State.STOPPING, player.state)
    assertEquals(FadeEnd.REMOVE, mixer.fades.last().end)
    mixer.fades.last().onDone()
    assertEquals(SoundPlayer.State.STOPPED, player.state)
    assertThrows(IllegalStateException::class.java) { player.play() }
  }

  @Test
  fun immediateStop_stopsAtOnce() {
    val player = player()
    player.play()
    player.stop(true)
    assertEquals(SoundPlayer.State.STOPPED, player.state)
    assertEquals(Duration.ZERO, mixer.fades.last().duration)
    assertEquals(FadeEnd.REMOVE, mixer.fades.last().end)

    val fades = mixer.fades.size
    player.pause(true)
    player.stop(false)
    assertEquals(fades, mixer.fades.size)
  }

  @Test
  fun setVolume_rampsSquaredGain() {
    val player = player()
    player.play()
    player.setVolume(0.8F)
    assertEquals(0.64F, mixer.voices.getValue(1).gain, 1e-6F)
  }

  @Test
  fun setSpeed_reachesTheSourceBeforeAndAfterItsVoiceExists() {
    val player = player()
    player.setSpeed(0.5F)
    player.play()
    assertEquals(0.5F, source.lastSpeed)

    player.setSpeed(1.25F)
    assertEquals(1.25F, mixer.voices.getValue(1).speed)
  }

  @Test
  fun setAudioAttributes_isForwarded() {
    player().setAudioAttributes(SoundPlayerManager.ALARM_AUDIO_ATTRIBUTES)
    assertEquals(SoundPlayerManager.ALARM_AUDIO_ATTRIBUTES, mixer.audioAttributes)
  }

  @Test
  fun sourceCreationFailure_stopsPlayer() {
    val player = MixerSoundPlayer({ _, _ -> throw IllegalStateException() }, mixer, scope, 1L)
    player.play()
    assertEquals(SoundPlayer.State.STOPPED, player.state)
  }

  @Test
  fun sourceWithoutMemory_stopsPlayer() {
    val player = MixerSoundPlayer({ _, _ -> throw OutOfMemoryError() }, mixer, scope, 1L)
    player.play()
    assertEquals(SoundPlayer.State.STOPPED, player.state)
  }

  @Test
  fun mixerFailure_stopsPlayer() {
    val player = player()
    player.play()
    mixer.voices.getValue(1).onFailure()
    assertEquals(SoundPlayer.State.STOPPED, player.state)
  }

  @Test
  fun factory_buildsPlayersForLibrarySoundsOnly() = runTest {
    val library = SoundLibrary(flowOf(emptyList()), flowOf(emptyList()), backgroundScope)
    runCurrent()
    val factory = MixerSoundPlayer.Factory(mixer, scope, library) { error("no recorded sounds in this test") }
    assertNotNull(factory.buildPlayer("noise.white"))
    assertNull(factory.buildPlayer("crickets"))
    assertNull(factory.buildPlayer("user.missing"))
  }

  @Test
  fun factory_resolvesUserSoundsOnceLoaded() = runTest {
    val userSounds = MutableSharedFlow<List<SoundCatalog.Entry>>()
    val library = SoundLibrary(userSounds, flowOf(emptyList()), backgroundScope)
    runCurrent()
    val factory = MixerSoundPlayer.Factory(mixer, this, library) { error("no recorded sounds in this test") }
    val player = requireNotNull(factory.buildPlayer("user.a"))
    val missing = requireNotNull(factory.buildPlayer("user.b"))
    player.play()
    missing.play()
    assertEquals(SoundPlayer.State.BUFFERING, player.state)

    val info = SoundInfo("user.a", SoundGroup.USER, Text.Plain("a"), Text.Plain("a"), 0)
    userSounds.emit(listOf(SoundCatalog.Entry(info, SoundCatalog.Source.Generated { _, _ -> source })))
    runCurrent()
    advanceUntilIdle()
    assertEquals(SoundPlayer.State.PLAYING, player.state)
    assertEquals(SoundPlayer.State.STOPPED, missing.state)
  }

  private fun player() = MixerSoundPlayer({ _, _ -> source }, mixer, scope, 1L)
}
