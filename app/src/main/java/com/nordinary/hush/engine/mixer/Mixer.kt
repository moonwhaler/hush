package com.nordinary.hush.engine.mixer

import androidx.media3.common.AudioAttributes
import com.nordinary.hush.engine.source.SoundSource
import kotlin.time.Duration

/**
 * Mixes the output of many [SoundSource]s into one audio stream.
 *
 * A voice's loudness is its gain multiplied by the square of its fade level. Voices start silent,
 * with a fade level of 0. All methods must be called from the thread on which the implementation
 * runs its callbacks.
 */
interface Mixer {

  /**
   * The sample rate at which sources must render.
   */
  val sampleRate: Int

  /**
   * Adds a silent, paused voice that renders [source].
   *
   * @param onFailure invoked when the mixer drops the voice after the audio output failed.
   * @return the id of the new voice, never reused by this mixer.
   */
  fun addVoice(source: SoundSource, gain: Float, onFailure: () -> Unit): Int

  /**
   * Ramps the gain of a voice to [gain] over a short, fixed duration.
   */
  fun setGain(voiceId: Int, gain: Float)

  /**
   * Sets the playback speed of a voice's source, 1 being its natural pace.
   */
  fun setSpeed(voiceId: Int, speed: Float)

  /**
   * Resumes the voice if it is paused and ramps its fade level to [target] over [duration], then
   * applies [end]. A later [fade] call on the same voice supersedes this one, and then [onDone] is
   * never invoked.
   */
  fun fade(voiceId: Int, target: Float, duration: Duration, end: FadeEnd, onDone: () -> Unit = {})

  /**
   * Sets the attributes of the audio output. Changing them reopens the output.
   */
  fun setAudioAttributes(attrs: AudioAttributes)

  /**
   * Stops all voices and frees the audio output. The mixer must not be used afterwards.
   */
  fun release()
}

/**
 * What happens to a voice when its fade completes.
 */
enum class FadeEnd {
  /**
   * The voice keeps playing.
   */
  NONE,

  /**
   * The voice stops rendering and keeps its source's state until the next fade.
   */
  PAUSE,

  /**
   * The voice is removed and its source is released.
   */
  REMOVE,
}
