package com.nordinary.hush.engine.source.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * In-place iterative radix-2 complex FFT of [size] points, a power of two. The inverse transform is not scaled.
 */
class Fft(private val size: Int) {

  init {
    require(size >= 2 && size and (size - 1) == 0) { "size must be a power of two" }
  }

  private val cosTable = FloatArray(size / 2) { cos(2 * PI * it / size).toFloat() }
  private val sinTable = FloatArray(size / 2) { sin(2 * PI * it / size).toFloat() }
  private val reversed = IntArray(size).also {
    val bits = Integer.numberOfTrailingZeros(size)
    for (i in 0 until size) it[i] = Integer.reverse(i) ushr (Int.SIZE_BITS - bits)
  }

  fun transform(re: FloatArray, im: FloatArray, inverse: Boolean) {
    for (i in 0 until size) {
      val j = reversed[i]
      if (j <= i) continue
      var t = re[i]
      re[i] = re[j]
      re[j] = t
      t = im[i]
      im[i] = im[j]
      im[j] = t
    }

    val sign = if (inverse) 1F else -1F
    var length = 2
    while (length <= size) {
      val half = length / 2
      val step = size / length
      var start = 0
      while (start < size) {
        var k = 0
        for (i in start until start + half) {
          val wr = cosTable[k]
          val wi = sign * sinTable[k]
          val j = i + half
          val tr = re[j] * wr - im[j] * wi
          val ti = re[j] * wi + im[j] * wr
          re[j] = re[i] - tr
          im[j] = im[i] - ti
          re[i] += tr
          im[i] += ti
          k += step
        }

        start += length
      }

      length *= 2
    }
  }
}
