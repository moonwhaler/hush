package com.nordinary.hush.engine.source.recorded

/**
 * A looping bed that adds its next frames to a mix.
 */
internal interface BedLoop {
  fun addTo(out: FloatArray, frames: Int)

  /**
   * Sets the playback speed, 1 being as recorded.
   */
  fun setSpeed(speed: Float) = Unit
}

/**
 * Plays [clip] as an endless loop, starting at [startFrame].
 */
internal class ClipLoop(private val clip: PcmClip, startFrame: Int) : BedLoop {

  init {
    require(startFrame in 0 until clip.frames) { "start frame $startFrame outside the clip" }
  }

  private var position = startFrame * 2

  override fun addTo(out: FloatArray, frames: Int) {
    val samples = clip.samples
    var i = 0
    repeat(frames * 2) {
      out[i++] += samples[position] * SHORT_TO_FLOAT
      if (++position == samples.size) position = 0
    }
  }
}
