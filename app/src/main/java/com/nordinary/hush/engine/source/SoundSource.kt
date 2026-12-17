package com.nordinary.hush.engine.source

/**
 * A stateful producer of interleaved stereo audio for one mixer voice.
 *
 * Implementations run on the mixer's render thread and must neither block nor allocate in
 * [render].
 */
interface SoundSource {

  /**
   * Overwrites the first `frames * 2` samples of [out] with interleaved stereo audio.
   */
  fun render(out: FloatArray, frames: Int)

  /**
   * Sets the playback speed, 1 being the natural pace. Sources without a pace ignore it.
   */
  fun setSpeed(speed: Float) = Unit

  /**
   * Frees resources held by this source. The mixer calls it once, after the last [render].
   */
  fun release() = Unit
}

/**
 * Creates [SoundSource] instances. The player stays buffering while [create] suspends.
 */
fun interface SoundSourceFactory {
  suspend fun create(sampleRate: Int, seed: Long): SoundSource
}
