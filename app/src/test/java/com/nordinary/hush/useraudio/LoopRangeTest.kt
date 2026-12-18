package com.nordinary.hush.useraudio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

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

  @Test
  fun movesStayInsideFilesOfEveryLength() {
    val random = Random(1)
    repeat(20_000) {
      val duration = random.nextInt(264_000, 2_000_000) / 48_000.0 + random.nextDouble() * 1e-5
      val whole = LoopRange(0.0, duration, random.nextDouble(0.5, 5.0)).constrainedTo(duration)
      val short = LoopRange(duration, duration, 0.5).constrainedTo(duration)
      listOf(whole, short).forEach { range ->
        val moves = listOf(-1e-9, 1e-9, -60.0, 60.0).flatMap {
          listOf(
            range.withStart(range.start + it),
            range.withEnd(range.end + it, duration),
            range.movedBy(it, duration),
          )
        }

        (moves + range).forEach { moved ->
          val result = moved.constrainedTo(duration)
          assertTrue("$moved in $duration", result.start >= 0 && result.end + result.crossfade <= duration + 1e-9)
          assertTrue("$moved in $duration", result.loopSeconds >= LoopRange.MIN_LOOP - 1e-9)
        }
      }
    }
  }

  @Test
  fun movedBy_keepsTheLoopLength() {
    val range = LoopRange(10.0, 20.0, 2.0)
    assertRange(LoopRange(0.0, 10.0, 2.0), range.movedBy(-15.0, 30.0))
    assertRange(LoopRange(18.0, 28.0, 2.0), range.movedBy(15.0, 30.0))
  }

  @Test
  fun withStartAndEnd_limitTheLoopLength() {
    val range = LoopRange(10.0, 20.0, 2.0)
    assertRange(LoopRange(15.0, 20.0, 2.0), range.withStart(19.0))
    assertRange(LoopRange(10.0, 15.0, 2.0), range.withEnd(11.0, 30.0))
    assertRange(LoopRange(10.0, 190.0, 2.0), range.withEnd(250.0, 300.0))
  }

  private fun assertRange(expected: LoopRange, actual: LoopRange) {
    assertEquals(expected.start, actual.start, 1e-9)
    assertEquals(expected.end, actual.end, 1e-9)
    assertEquals(expected.crossfade, actual.crossfade, 1e-9)
  }
}
