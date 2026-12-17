package com.nordinary.hush.engine.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class GeneratorSpeedTest {

  @Test
  fun speed_scalesHowOftenControlRuns() {
    for (speed in listOf(0.5F, 0.75F, 1F, 1.25F, 1.5F)) {
      val generator = CountingGenerator().apply { setSpeed(speed) }
      renderFrames(generator, 48_000)
      assertEquals("speed $speed", 1_500 * speed.toDouble(), generator.controls.toDouble(), 1.0)
    }
  }

  @Test
  fun surf_bringsFewerWavesWhenSlower() {
    assertTrue(swells(0.5F) < swells(1F))
  }

  private fun swells(speed: Float): Int {
    val sampleRate = 48_000
    val surf = SurfSource(sampleRate, 1L).apply { setSpeed(speed) }
    val left = channel(renderFrames(surf, sampleRate * 120), 0)
    val window = sampleRate / 2
    val levels = (0 until left.size / window).map { w ->
      sqrt((0 until window).sumOf { left[w * window + it].toDouble().let { x -> x * x } } / window)
    }

    val median = levels.sorted()[levels.size / 2]
    var count = 0
    var below = true
    for (level in levels) {
      if (below && level > median * 1.2) {
        count++
        below = false
      } else if (level < median * 0.8) {
        below = true
      }
    }

    return count
  }

  private class CountingGenerator : Generator(48_000) {
    var controls = 0

    override fun control() {
      controls++
    }

    override fun renderFrame(out: FloatArray, index: Int) {
      out[index] = 0F
      out[index + 1] = 0F
    }
  }
}
