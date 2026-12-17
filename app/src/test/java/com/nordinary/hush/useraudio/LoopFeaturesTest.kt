package com.nordinary.hush.useraudio

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class LoopFeaturesTest {

  @Test
  fun framesLastAboutTwentyMilliseconds() {
    assertEquals(1024.0 / 48_000, features(FloatArray(48_000), 48_000).frameSeconds, 1e-12)
    assertEquals(1024.0 / 44_100, features(FloatArray(44_100), 44_100).frameSeconds, 1e-12)
    assertEquals(128.0 / 8_000, features(FloatArray(8_000), 8_000).frameSeconds, 1e-12)
  }

  @Test
  fun aToneLandsInTheBandThatHoldsItsFrequency() {
    val rate = 48_000
    val tone = FloatArray(rate) { (0.5 * sin(2 * PI * 1000 * it / rate)).toFloat() }
    val features = features(tone, rate)
    val frame = features.frames / 2
    val loudest = (0 until LoopFeatures.BANDS).maxBy { features.power[frame * LoopFeatures.BANDS + it] }
    val nyquist = rate / 2.0
    val from = 50 * Math.pow(nyquist / 50, loudest.toDouble() / LoopFeatures.BANDS)
    val to = 50 * Math.pow(nyquist / 50, (loudest + 1.0) / LoopFeatures.BANDS)
    assertEquals("band $loudest spans $from to $to Hz", true, 1000.0 in from * 0.9..to * 1.1)
    assertEquals(0.125, features.loudness[frame].toDouble(), 0.005)
  }

  private fun features(signal: FloatArray, rate: Int): LoopFeatures {
    val extractor = LoopFeatureExtractor(rate)
    signal.forEach(extractor::add)
    return extractor.build()
  }
}
