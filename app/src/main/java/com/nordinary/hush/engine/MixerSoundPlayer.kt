package com.nordinary.hush.engine

import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.media3.common.AudioAttributes
import com.nordinary.hush.engine.mixer.FadeEnd
import com.nordinary.hush.engine.mixer.Mixer
import com.nordinary.hush.engine.source.SoundSourceFactory
import com.nordinary.hush.engine.source.recorded.ClipLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.IOException
import kotlin.random.Random
import kotlin.time.Duration

/**
 * A [SoundPlayer] that plays one voice on a [Mixer]. It creates the voice's source on the first
 * [play] and stays in [SoundPlayer.State.BUFFERING] until the source is ready.
 */
class MixerSoundPlayer @VisibleForTesting constructor(
  private val sourceFactory: SoundSourceFactory,
  private val mixer: Mixer,
  private val scope: CoroutineScope,
  private val seed: Long,
) : SoundPlayer() {

  private var fadeInDuration = Duration.ZERO
  private var fadeOutDuration = Duration.ZERO
  private var volume = 1F
  private var speed = 1F
  private var voiceId: Int? = null
  private var sourceJob: Job? = null

  override fun setFadeInDuration(duration: Duration) {
    fadeInDuration = duration
  }

  override fun setFadeOutDuration(duration: Duration) {
    fadeOutDuration = duration
  }

  override fun setAudioAttributes(attrs: AudioAttributes) {
    mixer.setAudioAttributes(attrs)
  }

  override fun setVolume(volume: Float) {
    this.volume = volume
    voiceId?.let { mixer.setGain(it, gain()) }
  }

  override fun setSpeed(speed: Float) {
    this.speed = speed
    voiceId?.let { mixer.setSpeed(it, speed) }
  }

  override fun play() {
    check(state != State.STOPPED) { "cannot re-use a stopped sound player" }
    val voiceId = voiceId
    if (voiceId != null) {
      state = State.PLAYING
      mixer.fade(voiceId, 1F, fadeInDuration, FadeEnd.NONE)
    } else if (sourceJob == null) {
      state = State.BUFFERING
      sourceJob = scope.launch(start = CoroutineStart.UNDISPATCHED) { createVoice() }
    }
  }

  override fun pause(immediate: Boolean) {
    fadeOut(immediate, FadeEnd.PAUSE, State.PAUSING, State.PAUSED)
  }

  override fun stop(immediate: Boolean) {
    fadeOut(immediate, FadeEnd.REMOVE, State.STOPPING, State.STOPPED)
  }

  private fun fadeOut(immediate: Boolean, end: FadeEnd, transitionState: State, endState: State) {
    if (state == State.STOPPED) return
    if (!immediate && (state == transitionState || state == endState)) return
    sourceJob?.cancel()
    sourceJob = null
    val voiceId = voiceId
    if (voiceId != null && !immediate && state != State.PAUSED) {
      state = transitionState
      mixer.fade(voiceId, 0F, fadeOutDuration, end) { state = endState }
      return
    }

    voiceId?.let { mixer.fade(it, 0F, Duration.ZERO, end) }
    state = endState
  }

  private suspend fun createVoice() {
    val source = try {
      sourceFactory.create(mixer.sampleRate, seed)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      onSourceFailed(e)
      return
    } catch (e: OutOfMemoryError) {
      // Decoded clips are large: a long bed takes tens of megabytes.
      onSourceFailed(e)
      return
    }

    source.setSpeed(speed)
    val voiceId = mixer.addVoice(source, gain()) { onVoiceFailed() }
    this.voiceId = voiceId
    sourceJob = null
    state = State.PLAYING
    mixer.fade(voiceId, 1F, fadeInDuration, FadeEnd.NONE)
  }

  private fun onSourceFailed(error: Throwable) {
    Log.w(LOG_TAG, "createVoice: failed to create the sound source", error)
    state = State.STOPPED
  }

  private fun onVoiceFailed() {
    voiceId = null
    state = State.STOPPED
  }

  private fun gain(): Float = volume * volume

  /**
   * Builds [MixerSoundPlayer]s for the sounds in [library], loading recorded clips through
   * [clipLoader]. A player resolves its sound when it creates the source, after the library has
   * loaded the user's sounds, and stops if the sound does not exist.
   */
  class Factory(
    private val mixer: Mixer,
    private val scope: CoroutineScope,
    private val library: SoundLibrary,
    private val clipLoader: ClipLoader,
  ) : SoundPlayer.Factory {

    override fun buildPlayer(soundId: String): SoundPlayer? {
      if (!library.mayPlay(soundId)) return null
      val sourceFactory = SoundSourceFactory { sampleRate, seed ->
        val entry = library.find(soundId) ?: throw IOException("unknown sound $soundId")
        entry.sourceFactory(clipLoader).create(sampleRate, seed)
      }

      return MixerSoundPlayer(sourceFactory, mixer, scope, Random.nextLong())
    }
  }

  private companion object {
    const val LOG_TAG = "MixerSoundPlayer"
  }
}
