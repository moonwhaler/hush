package com.nordinary.hush.useraudio

import com.nordinary.hush.useraudio.AudioScan.Companion.PEAKS_PER_SECOND
import org.junit.Assert.assertEquals
import org.junit.Test

class LoopFinderTest {

  @Test
  fun soundBounds_leaveOutSilenceAtBothEnds() {
    val peaks = level(0.001F, 2.0) + level(0.6F, 10.0) + level(0.001F, 2.0)
    val bounds = LoopFinder.soundBounds(peaks)
    assertEquals(2.0, bounds.start, 1e-9)
    assertEquals(12.0, bounds.endInclusive, 1e-9)
  }

  @Test
  fun soundBounds_skipTheEdgesTheyAreAskedTo() {
    val peaks = level(0.9F, 0.2) + level(0.4F, 10.0) + level(0.9F, 0.2)
    val bounds = LoopFinder.soundBounds(peaks, skip = 0.3)
    assertEquals(0.3, bounds.start, 1e-9)
    assertEquals(10.1, bounds.endInclusive, 1e-9)
  }

  @Test
  fun initialRange_isTheLongestLoopFromTheStartOfTheSound() {
    assertRange(LoopRange(0.0, 10.0, 2.0), LoopFinder.initialRange(scan(level(0.5F, 12.0)), recording = false))
    assertRange(LoopRange(0.0, 180.0, 2.0), LoopFinder.initialRange(scan(level(0.5F, 600.0)), recording = false))
  }

  @Test
  fun initialRange_startsAndEndsInsideTheSound() {
    val peaks = level(0.001F, 2.0) + level(0.6F, 10.0) + level(0.001F, 2.0)
    val range = LoopFinder.initialRange(scan(peaks), recording = true)
    assertRange(LoopRange(2.0, 10.0, 2.0), range)
  }

  private fun level(value: Float, seconds: Double) = FloatArray((seconds * PEAKS_PER_SECOND).toInt()) { value }

  private fun window(seconds: Double) = (seconds * PEAKS_PER_SECOND).toInt()

  private fun scan(peaks: FloatArray) =
    AudioScan(SAMPLE_RATE, 1, peaks.size.toLong() * SAMPLE_RATE / PEAKS_PER_SECOND, peaks)

  private fun assertRange(expected: LoopRange, actual: LoopRange) {
    assertEquals(expected.start, actual.start, 1e-9)
    assertEquals(expected.end, actual.end, 1e-9)
    assertEquals(expected.crossfade, actual.crossfade, 1e-9)
  }

  private companion object {
    const val SAMPLE_RATE = 48_000
  }
}
