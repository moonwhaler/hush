package com.nordinary.hush.useraudio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LoopRangeTest {

  @Test
  fun constrainedTo_keepsTheCrossfadeInsideTheFile() {
    val range = LoopRange(0.0, 30.0, 3.0).constrainedTo(31.25)
    assertRange(LoopRange(0.0, 28.25, 3.0), range)
    assertTrue(range.end + range.crossfade <= 31.25)
  }

  @Test
  fun constrainedTo_limitsTheLoopLength() {
    assertRange(LoopRange(16.0, 21.0, 2.0), LoopRange(19.0, 21.0, 2.0).constrainedTo(60.0))
    assertRange(LoopRange(20.0, 200.0, 2.0), LoopRange(10.0, 200.0, 2.0).constrainedTo(300.0))
  }

  @Test
  fun constrainedTo_limitsTheCrossfade() {
    assertRange(LoopRange(0.0, 5.0, 2.5), LoopRange(0.0, 5.0, 4.0).constrainedTo(60.0))
    assertRange(LoopRange(0.0, 20.0, 5.0), LoopRange(0.0, 20.0, 9.0).constrainedTo(60.0))
    assertRange(LoopRange(0.0, 20.0, 0.5), LoopRange(0.0, 20.0, 0.1).constrainedTo(60.0))
  }

  @Test
  fun constrainedTo_fitsTheShortestFile() {
    val longest = LoopRange(0.0, LoopRange.MAX_LOOP, LoopRange.DEFAULT_CROSSFADE)
    assertRange(LoopRange(0.0, 5.0, 0.5), longest.constrainedTo(LoopRange.MIN_DURATION))
  }

  private fun assertRange(expected: LoopRange, actual: LoopRange) {
    assertEquals(expected.start, actual.start, 1e-9)
    assertEquals(expected.end, actual.end, 1e-9)
    assertEquals(expected.crossfade, actual.crossfade, 1e-9)
  }
}
