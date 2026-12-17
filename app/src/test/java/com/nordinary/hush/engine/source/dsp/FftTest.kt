package com.nordinary.hush.engine.source.dsp

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot

class FftTest {

  @Test
  fun forward_findsACosineInItsBin() {
    val size = 64
    val re = FloatArray(size) { cos(2 * PI * 5 * it / size).toFloat() }
    val im = FloatArray(size)
    Fft(size).transform(re, im, inverse = false)
    for (k in 0 until size) {
      val expected = if (k == 5 || k == size - 5) size / 2F else 0F
      assertEquals("bin $k", expected, hypot(re[k], im[k]), 1e-3F)
    }
  }

  @Test
  fun inverse_restoresTheInputScaledBySize() {
    val size = 256
    val input = FloatArray(size) { ((it * 37) % 101 - 50) / 50F }
    val re = input.copyOf()
    val im = FloatArray(size)
    val fft = Fft(size)
    fft.transform(re, im, inverse = false)
    fft.transform(re, im, inverse = true)
    assertArrayEquals(input, FloatArray(size) { re[it] / size }, 1e-5F)
  }
}
