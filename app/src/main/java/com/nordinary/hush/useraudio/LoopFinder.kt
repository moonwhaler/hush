package com.nordinary.hush.useraudio

import com.nordinary.hush.useraudio.AudioScan.Companion.PEAKS_PER_SECOND
import kotlin.math.roundToInt

/**
 * Finds the audible part and a first loop in the peak levels of an [AudioScan], one level per 1 / [PEAKS_PER_SECOND]
 * seconds.
 */
object LoopFinder {

  /**
   * The span in seconds from the first to the end of the last window that is louder than near silence, measured
   * against the file's loud parts, skipping [skip] seconds at both ends. The whole file when nothing stands out.
   */
  fun soundBounds(peaks: FloatArray, skip: Double = 0.0): ClosedFloatingPointRange<Double> {
    val duration = peaks.size.toDouble() / PEAKS_PER_SECOND
    val from = (skip * PEAKS_PER_SECOND).roundToInt()
    val to = peaks.size - 1 - from
    if (from > to) return 0.0..duration
    val loud = peaks.sorted()[((peaks.size - 1) * LOUD_PERCENTILE).toInt()]
    val threshold = loud * SILENCE_SHARE
    val first = (from..to).firstOrNull { peaks[it] > threshold } ?: return 0.0..duration
    val last = (to downTo from).first { peaks[it] > threshold }
    return first.toDouble() / PEAKS_PER_SECOND..(last + 1.0) / PEAKS_PER_SECOND
  }

  /**
   * The range a new sound starts with: the longest loop within the audible part of [scan], whose crossfade tail ends
   * in it too. Recordings also skip the sound of the record button at their ends.
   */
  fun initialRange(scan: AudioScan, recording: Boolean): LoopRange {
    val bounds = searchBounds(scan, recording)
    val fade = LoopRange.DEFAULT_CROSSFADE
    val start = bounds.start
    val end = minOf(start + LoopRange.MAX_LOOP, bounds.endInclusive - fade)
    return LoopRange(start, end, fade).constrainedTo(scan.durationSeconds)
  }

  /**
   * The audible part of [scan] in seconds; recordings also skip the sound of the record button at their ends.
   */
  fun searchBounds(scan: AudioScan, recording: Boolean): ClosedFloatingPointRange<Double> =
    soundBounds(scan.peaks, if (recording) RECORDING_EDGE else 0.0)

  private const val LOUD_PERCENTILE = 0.95
  private const val SILENCE_SHARE = 0.04F
  private const val RECORDING_EDGE = 0.3
}
