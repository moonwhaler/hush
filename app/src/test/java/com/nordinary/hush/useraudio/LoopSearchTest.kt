package com.nordinary.hush.useraudio

import com.nordinary.hush.engine.source.dsp.Rng
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

class LoopSearchTest {

  @Test
  fun aFadingRecordingLoopsWhereItIsSteady() {
    val signal = noise(60.0) { t -> if (t < 40) 1.0 else 10.0.pow(-(t - 40) / 20) }
    val best = find(signal).first()
    assertTrue("$best", best.end + best.crossfade <= 41.0)
    assertEquals(SeamQuality.SEAMLESS, search(signal).quality(best))
  }

  @Test
  fun aSwellingRecordingLoopsWhereItIsSteady() {
    val signal = noise(60.0) { t -> if (t > 20) 1.0 else 10.0.pow((t - 20) / 20) }
    val best = find(signal).first()
    assertTrue("$best", best.start >= 19.0)
  }

  @Test
  fun aGustIsKeptOutOfTheSeam() {
    val signal = noise(60.0) { t -> if (t in 52.0..58.0) 4.0 else 1.0 }
    val best = find(signal).first()
    for (from in listOf(best.start, best.end)) {
      val to = from + best.crossfade
      assertTrue("$best", to <= 52.0 || from >= 58.0)
    }
  }

  @Test
  fun steadyNoisePrefersTheLongestLoop() {
    val best = find(noise(60.0) { 1.0 }).first()
    assertTrue("$best", best.loopSeconds >= 50.0)
  }

  @Test
  fun aToneLoopsOnWholeCyclesWithAShortCrossfade() {
    val hertz = 220.0
    val signal = FloatArray((30 * RATE).toInt()) { (0.4 * sin(2 * PI * hertz * it / RATE)).toFloat() }
    val best = find(signal).first()
    val cycles = best.loopSeconds * hertz
    assertEquals("$best", 0.0, abs(cycles - cycles.roundToInt()), 0.02)
    assertEquals(LoopRange.MIN_CROSSFADE, best.crossfade, 1e-9)
  }

  @Test
  fun candidatesAreDistinct() {
    val found = find(noise(60.0) { 1.0 })
    assertTrue(found.size > 1)
    for (i in found.indices) {
      for (j in i + 1 until found.size) {
        val near = abs(found[i].start - found[j].start) < 2.0 && abs(found[i].end - found[j].end) < 2.0
        assertTrue("${found[i]} and ${found[j]}", !near)
      }
    }
  }

  @Test
  fun qualityNamesWhatDiffers() {
    val louder = noise(30.0) { t -> if (t < 15) 1.0 else 4.0 }
    assertEquals(SeamQuality.VOLUME_CHANGES, search(louder).quality(LoopRange(2.0, 20.0, 2.0)))

    val rng = Rng(3)
    var brown = 0.0
    val white = noise(15.0) { 1.0 }
    val darker = FloatArray(white.size) {
      brown = brown * 0.995 + rng.nextBipolar() * 0.1
      brown.toFloat()
    }
    val scale = rms(white) / rms(darker)
    val changing = white + FloatArray(darker.size) { darker[it] * scale }
    assertEquals(SeamQuality.SOUND_CHANGES, search(changing).quality(LoopRange(2.0, 20.0, 2.0)))
  }

  @Test
  fun snapMovesAnEdgeOffAClick() {
    val signal = noise(40.0) { t -> if (t in 30.3..30.6) 8.0 else 1.0 }
    val snapped = runBlocking {
      search(signal).snap(LoopRange(5.0, 30.2, 1.0), LoopEdge.END, ArrayAligner(signal))
    }

    assertTrue("$snapped", snapped.end in 30.6..30.71)
    assertEquals(5.0, snapped.start, 1e-9)
  }

  private fun find(signal: FloatArray): List<LoopRange> = runBlocking {
    search(signal).find(0.0..signal.size / RATE, ArrayAligner(signal))
  }

  private fun search(signal: FloatArray): LoopSearch {
    val extractor = LoopFeatureExtractor(RATE.toInt())
    signal.forEach(extractor::add)
    return LoopSearch(extractor.build(), signal.size / RATE)
  }

  private fun noise(seconds: Double, gain: (Double) -> Double): FloatArray {
    val rng = Rng(1)
    return FloatArray((seconds * RATE).toInt()) { (rng.nextBipolar() * 0.1 * gain(it / RATE)).toFloat() }
  }

  private fun rms(signal: FloatArray): Float = kotlin.math.sqrt(
    signal.sumOf {
      it.toDouble() * it
    } / signal.size,
  ).toFloat()

  private class ArrayAligner(private val signal: FloatArray) : SeamAligner {
    override suspend fun align(start: Double, end: Double): Alignment {
      val head = (start * RATE).roundToInt()
      val tail = (end * RATE).roundToInt()
      if (tail - LAG < 0 || tail + WINDOW + LAG > signal.size) return Alignment(0.0, 0F)
      return alignSamples(
        signal.copyOfRange(head, head + WINDOW),
        signal.copyOfRange(tail - LAG, tail + WINDOW + LAG),
        LAG,
      )
    }
  }

  private companion object {
    const val RATE = 48_000.0
    const val WINDOW = 4800
    const val LAG = 1200
  }
}
