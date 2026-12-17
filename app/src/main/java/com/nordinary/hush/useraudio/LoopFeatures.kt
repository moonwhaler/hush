package com.nordinary.hush.useraudio

import com.nordinary.hush.engine.source.dsp.Fft
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * The spectral shape and loudness of an audio file over time, one frame per [frameSeconds]: [power] holds the mean
 * power of [BANDS] log-spaced frequency bands for each frame in turn, [loudness] each frame's mean square.
 */
class LoopFeatures(val frameSeconds: Double, val power: FloatArray, val loudness: FloatArray) {

  val frames: Int get() = loudness.size

  companion object {
    const val BANDS = 24
    val EMPTY = LoopFeatures(FRAME_SECONDS, FloatArray(0), FloatArray(0))
  }
}

/**
 * Builds [LoopFeatures] from mono samples at [sampleRate], from -1 to 1, added one at a time. Frames last the power of
 * two of samples nearest to [FRAME_SECONDS] and do not overlap.
 */
class LoopFeatureExtractor(private val sampleRate: Int) {

  private val size = 2.0.pow((ln(sampleRate * FRAME_SECONDS) / ln(2.0)).roundToInt()).toInt().coerceAtLeast(MIN_FRAME)
  private val fft = Fft(size)
  private val window = FloatArray(size) { (0.5 - 0.5 * cos(2 * PI * it / size)).toFloat() }
  private val bandStarts = IntArray(LoopFeatures.BANDS + 1).also { starts ->
    val nyquist = sampleRate / 2.0
    for (band in 0..LoopFeatures.BANDS) {
      val hertz = LOWEST_HERTZ * (nyquist / LOWEST_HERTZ).pow(band.toDouble() / LoopFeatures.BANDS)
      starts[band] = (hertz * size / sampleRate).toInt().coerceIn(1, size / 2)
    }
  }

  private val samples = FloatArray(size)
  private val re = FloatArray(size)
  private val im = FloatArray(size)
  private var filled = 0
  private var power = FloatArray(LoopFeatures.BANDS * INITIAL_FRAMES)
  private var loudness = FloatArray(INITIAL_FRAMES)
  private var frames = 0

  fun add(sample: Float) {
    samples[filled++] = sample
    if (filled == size) {
      analyse()
      filled = 0
    }
  }

  fun build(): LoopFeatures = LoopFeatures(
    size.toDouble() / sampleRate,
    power.copyOf(frames * LoopFeatures.BANDS),
    loudness.copyOf(frames),
  )

  private fun analyse() {
    if (frames == loudness.size) {
      loudness = loudness.copyOf(frames * 2)
      power = power.copyOf(frames * 2 * LoopFeatures.BANDS)
    }

    var square = 0.0
    for (i in 0 until size) {
      square += samples[i] * samples[i]
      re[i] = samples[i] * window[i]
      im[i] = 0F
    }

    fft.transform(re, im, inverse = false)
    for (band in 0 until LoopFeatures.BANDS) {
      val from = bandStarts[band]
      val to = maxOf(bandStarts[band + 1], from + 1)
      var sum = 0.0
      for (bin in from until to) sum += re[bin] * re[bin] + im[bin] * im[bin]
      power[frames * LoopFeatures.BANDS + band] = (sum / (to - from) / size).toFloat()
    }

    loudness[frames++] = (square / size).toFloat()
  }

  private companion object {
    const val MIN_FRAME = 64
    const val LOWEST_HERTZ = 50.0
    const val INITIAL_FRAMES = 1024
  }
}

private const val FRAME_SECONDS = 0.02
