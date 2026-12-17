package com.nordinary.hush.engine.source

/**
 * Base class for procedural sources. It renders frame by frame and calls [control] every
 * [CONTROL_PERIOD] frames at speed 1, independent of the block size passed to [render]. The speed scales how often
 * [control] runs, so everything timed in control ticks moves faster or slower.
 */
abstract class Generator(sampleRate: Int) : SoundSource {

  /**
   * Rate at which [control] runs, in Hz.
   */
  protected val controlRate = sampleRate.toFloat() / CONTROL_PERIOD

  private var controlClock = CONTROL_PERIOD.toFloat()

  /**
   * The playback speed, 1 being the natural pace.
   */
  protected var speed = 1F
    private set

  final override fun setSpeed(speed: Float) {
    this.speed = speed
  }

  final override fun render(out: FloatArray, frames: Int) {
    var index = 0
    repeat(frames) {
      if (controlClock >= CONTROL_PERIOD) {
        control()
        controlClock -= CONTROL_PERIOD
      }

      controlClock += speed
      renderFrame(out, index)
      index += 2
    }
  }

  /**
   * Updates slowly changing parameters such as filter cutoffs and envelopes.
   */
  protected open fun control() = Unit

  /**
   * Writes one stereo frame to `out[index]` and `out[index + 1]`.
   */
  protected abstract fun renderFrame(out: FloatArray, index: Int)

  companion object {
    const val CONTROL_PERIOD = 32

    /**
     * K-weighted RMS level (ITU-R BS.1770) in dBFS that the output gain of every generator is
     * calibrated to, so that all generators sound about equally loud.
     */
    const val TARGET_LOUDNESS_DB = -23.0

    /**
     * Seed offset that gives the right channel a random sequence independent of the left one.
     */
    const val RIGHT_CHANNEL_SEED = 0x5DEECE66DL
  }
}
