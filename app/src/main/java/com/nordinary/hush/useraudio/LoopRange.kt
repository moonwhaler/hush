package com.nordinary.hush.useraudio

import com.nordinary.hush.engine.source.recorded.CLIP_SAMPLE_RATE
import kotlin.math.floor
import kotlin.math.min

/**
 * The section of an audio file that a user sound loops, in seconds: the loop runs from [start] to
 * [end], and the audio from [end] to [end] + [crossfade] is crossfaded into the loop's head.
 */
data class LoopRange(val start: Double, val end: Double, val crossfade: Double) {

  val loopSeconds: Double get() = end - start

  /**
   * Returns this range moved into an audio file of [duration] seconds, on a grid of
   * [STEP] seconds: the loop lasts [MIN_LOOP] to [MAX_LOOP] seconds, the crossfade lasts
   * [MIN_CROSSFADE] to [MAX_CROSSFADE] seconds and at most half the loop, and the crossfade ends
   * within the file.
   */
  fun constrainedTo(duration: Double): LoopRange {
    require(duration >= MIN_DURATION) { "duration must be at least $MIN_DURATION s" }
    var fade = snap(crossfade.coerceIn(MIN_CROSSFADE, MAX_CROSSFADE))
    fade = min(fade, snap(duration - MIN_LOOP))
    val end = snap(end.coerceIn(MIN_LOOP, duration - fade))
    var start = snap(start.coerceIn(0.0, end - MIN_LOOP))
    if (end - start > MAX_LOOP) start = end - MAX_LOOP
    fade = min(fade, snap((end - start) / 2))
    return LoopRange(start, end, fade)
  }

  companion object {
    const val STEP = 1.0 / CLIP_SAMPLE_RATE
    const val MIN_LOOP = 5.0
    const val MAX_LOOP = 180.0
    const val MIN_CROSSFADE = 0.5
    const val MAX_CROSSFADE = 5.0
    const val DEFAULT_CROSSFADE = 2.0

    /** The shortest audio file that holds a loop with its crossfade. */
    const val MIN_DURATION = MIN_LOOP + MIN_CROSSFADE

    private fun snap(seconds: Double): Double = floor(seconds / STEP + 1e-6) * STEP
  }
}
