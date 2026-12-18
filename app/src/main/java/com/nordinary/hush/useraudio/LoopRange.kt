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
   * Returns this range with its start at [seconds], as near as the loop's shortest and longest length allow.
   */
  fun withStart(seconds: Double): LoopRange =
    copy(start = seconds.coerceAtMost(end - MIN_LOOP).coerceAtLeast(end - MAX_LOOP))

  /**
   * Returns this range with its end at [seconds], as near as the loop's shortest and longest length and an audio file
   * of [duration] seconds allow.
   */
  fun withEnd(seconds: Double, duration: Double): LoopRange =
    copy(end = seconds.coerceAtMost(min(start + MAX_LOOP, duration - MIN_CROSSFADE)).coerceAtLeast(start + MIN_LOOP))

  /**
   * Returns this range moved by [seconds], as far as an audio file of [duration] seconds allows.
   */
  fun movedBy(seconds: Double, duration: Double): LoopRange {
    val shift = seconds.coerceAtMost(duration - crossfade - end).coerceAtLeast(-start)
    return copy(start = start + shift, end = end + shift)
  }

  /**
   * Returns this range moved into an audio file of [duration] seconds, in whole frames at
   * [CLIP_SAMPLE_RATE]: the loop lasts [MIN_LOOP] to [MAX_LOOP] seconds, the crossfade lasts
   * [MIN_CROSSFADE] to [MAX_CROSSFADE] seconds and at most half the loop, and the crossfade ends
   * within the file.
   */
  fun constrainedTo(duration: Double): LoopRange {
    require(duration >= MIN_DURATION) { "duration must be at least $MIN_DURATION s" }
    val durationFrames = frames(duration)
    val minLoop = frames(MIN_LOOP)
    val fade = frames(crossfade).coerceIn(frames(MIN_CROSSFADE), frames(MAX_CROSSFADE))
      .coerceAtMost(durationFrames - minLoop)
    val end = frames(end).coerceIn(minLoop, durationFrames - fade)
    val start = frames(start).coerceIn(0, end - minLoop).coerceAtLeast(end - frames(MAX_LOOP))
    return LoopRange(seconds(start), seconds(end), seconds(min(fade, (end - start) / 2)))
  }

  companion object {
    const val MIN_LOOP = 5.0
    const val MAX_LOOP = 180.0
    const val MIN_CROSSFADE = 0.5
    const val MAX_CROSSFADE = 5.0
    const val DEFAULT_CROSSFADE = 2.0

    /** The shortest audio file that holds a loop with its crossfade. */
    const val MIN_DURATION = MIN_LOOP + MIN_CROSSFADE

    private fun frames(seconds: Double): Int = floor(seconds * CLIP_SAMPLE_RATE + 1e-6).toInt()

    private fun seconds(frames: Int): Double = frames.toDouble() / CLIP_SAMPLE_RATE
  }
}
