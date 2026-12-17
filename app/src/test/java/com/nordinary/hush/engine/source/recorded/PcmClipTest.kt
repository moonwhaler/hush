package com.nordinary.hush.engine.source.recorded

import com.nordinary.hush.engine.source.dsp.Rng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

class PcmClipTest {

  @Test
  fun loopWithCrossfade_dropsTail() {
    val clip = PcmClip(ShortArray(2 * 1000)).loopWithCrossfade(200)
    assertEquals(800, clip.frames)
  }

  @Test
  fun loopWithCrossfade_joinsEndToStartSmoothly() {
    val clip =
      PcmClip(ShortArray(2 * 12_000) { (sin(2 * PI * 37.3 * (it / 2) / 48_000) * 20_000).roundToInt().toShort() })
    val loop = clip.loopWithCrossfade(2000)
    val frames = loop.frames
    val maxStep = (1 until frames).maxOf { abs(loop.samples[it * 2] - loop.samples[(it - 1) * 2]) }
    val seamStep = abs(loop.samples[0] - loop.samples[(frames - 1) * 2])
    assertTrue("seam step $seamStep, max step $maxStep", seamStep <= maxStep * 1.05)
  }

  @Test
  fun loopWithCrossfade_keepsLevelOfUncorrelatedNoise() {
    val rng = Rng(1)
    val clip = PcmClip(ShortArray(2 * 48_000) { (rng.nextBipolar() * 10_000).roundToInt().toShort() })
    val loop = clip.loopWithCrossfade(12_000)
    val fade = rmsDb(loop.samples, 0, 12_000)
    val rest = rmsDb(loop.samples, 12_000, 36_000)
    assertEquals(rest, fade, 0.5)
  }

  @Test
  fun loopWithCrossfade_keepsLevelOfStretchesThatLineUp() {
    val clip =
      PcmClip(ShortArray(2 * 48_000) { (sin(2 * PI * 100 * (it / 2) / 48_000) * 20_000).roundToInt().toShort() })
    val loop = clip.loopWithCrossfade(12_000)
    for (i in 0 until 12_000 * 2) assertEquals(clip.samples[i].toDouble(), loop.samples[i].toDouble(), 1.0)
  }

  @Test
  fun seamCorrelation_isOneForStretchesThatLineUpAndNearZeroForNoise() {
    val tone =
      PcmClip(ShortArray(2 * 48_000) { (sin(2 * PI * 100 * (it / 2) / 48_000) * 20_000).roundToInt().toShort() })
    assertEquals(1.0, tone.seamCorrelation(12_000), 1e-3)
    val rng = Rng(2)
    val noise = PcmClip(ShortArray(2 * 48_000) { (rng.nextBipolar() * 10_000).roundToInt().toShort() })
    assertEquals(0.0, noise.seamCorrelation(12_000), 0.05)
  }

  private fun rmsDb(samples: ShortArray, fromFrame: Int, toFrame: Int): Double {
    var sum = 0.0
    for (i in fromFrame * 2 until toFrame * 2) sum += samples[i].toDouble() * samples[i]
    return 20 * log10(sqrt(sum / ((toFrame - fromFrame) * 2)))
  }
}
