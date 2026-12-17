package com.nordinary.hush.engine.source.dsp

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/**
 * A phase vocoder with identity phase locking (Laroche and Dolson) that changes the speed of stereo audio and keeps
 * its pitch. It analyses Hann windows of [size] frames and writes [hop] frames per window, with four windows
 * overlapping. The phase advance comes from the sum of both channels and turns both by the same angle, which keeps
 * the stereo image. One complex FFT transforms both channels at once.
 *
 * For each window, the caller fills [left] and [right] with the input from the analysis position on and calls
 * [process] with the number of input frames between this and the previous analysis position.
 */
class PhaseVocoder(val size: Int) {

  val hop = size / 4
  val left = FloatArray(size)
  val right = FloatArray(size)

  private val bins = size / 2 + 1
  private val window = FloatArray(size) { (0.5 - 0.5 * cos(2 * PI * it / size)).toFloat() }
  private val fft = Fft(size)
  private val re = FloatArray(size)
  private val im = FloatArray(size)
  private val leftRe = FloatArray(bins)
  private val leftIm = FloatArray(bins)
  private val rightRe = FloatArray(bins)
  private val rightIm = FloatArray(bins)
  private val magnitude = FloatArray(bins)
  private val phase = FloatArray(bins)
  private val previousPhase = FloatArray(bins)
  private val synthesisPhase = FloatArray(bins)
  private val peaks = IntArray(bins)
  private val overlap = FloatArray(size * 2)
  private var first = true

  /**
   * Starts over: the next window keeps its phases, so the output follows the input without a phase offset.
   */
  fun reset() {
    overlap.fill(0F)
    first = true
  }

  /**
   * Analyses [left] and [right], which follow the previous window by [advance] frames, and writes the next [hop]
   * interleaved stereo frames to [out] from [offset] on.
   */
  fun process(advance: Int, out: FloatArray, offset: Int) {
    for (n in 0 until size) {
      re[n] = left[n] * window[n]
      im[n] = right[n] * window[n]
    }

    fft.transform(re, im, inverse = false)
    analyse()
    if (first || advance <= 0) {
      phase.copyInto(synthesisPhase)
      first = false
    } else {
      advancePhases(advance.toFloat())
    }

    rotate()
    synthesise()
    phase.copyInto(previousPhase)
    overlap.copyInto(out, offset, 0, hop * 2)
    overlap.copyInto(overlap, 0, hop * 2, size * 2)
    overlap.fill(0F, (size - hop) * 2, size * 2)
  }

  /**
   * Splits the spectrum of left + i · right into both channels and takes magnitude and phase of their sum.
   */
  private fun analyse() {
    for (k in 0 until bins) {
      val m = (size - k) % size
      val zr = re[k]
      val zi = im[k]
      val cr = re[m]
      val ci = -im[m]
      leftRe[k] = (zr + cr) * 0.5F
      leftIm[k] = (zi + ci) * 0.5F
      rightRe[k] = (zi - ci) * 0.5F
      rightIm[k] = (cr - zr) * 0.5F
      val sumRe = leftRe[k] + rightRe[k]
      val sumIm = leftIm[k] + rightIm[k]
      magnitude[k] = sumRe * sumRe + sumIm * sumIm
      phase[k] = atan2(sumIm, sumRe)
    }
  }

  /**
   * Advances the phase of each spectral peak by its instantaneous frequency over one output hop and keeps the phase
   * of every other bin relative to its nearest peak.
   */
  private fun advancePhases(advance: Float) {
    var count = 0
    for (k in 0 until bins) {
      val m = magnitude[k]
      val peak = (k < 1 || m > magnitude[k - 1]) && (k < 2 || m > magnitude[k - 2]) &&
        (k > bins - 2 || m >= magnitude[k + 1]) && (k > bins - 3 || m >= magnitude[k + 2])
      if (peak) peaks[count++] = k
    }

    for (p in 0 until count) {
      val k = peaks[p]
      val omega = TWO_PI * k / size
      val deviation = wrap(phase[k] - previousPhase[k] - omega * advance)
      synthesisPhase[k] = wrap(synthesisPhase[k] + (omega + deviation / advance) * hop)
    }

    var p = 0
    for (k in 0 until bins) {
      while (p + 1 < count && peaks[p + 1] - k < k - peaks[p]) p++
      val peak = if (count == 0) k else peaks[p]
      if (peak != k) synthesisPhase[k] = synthesisPhase[peak] + phase[k] - phase[peak]
    }
  }

  private fun rotate() {
    for (k in 0 until bins) {
      val angle = synthesisPhase[k] - phase[k]
      val c = cos(angle)
      val s = sin(angle)
      val lr = leftRe[k]
      val li = leftIm[k]
      val rr = rightRe[k]
      val ri = rightIm[k]
      val edge = k == 0 || k == size / 2
      leftRe[k] = lr * c - li * s
      leftIm[k] = if (edge) 0F else lr * s + li * c
      rightRe[k] = rr * c - ri * s
      rightIm[k] = if (edge) 0F else rr * s + ri * c
    }
  }

  /**
   * Packs both channels into one spectrum left + i · right, transforms it back and overlaps it into the output.
   */
  private fun synthesise() {
    for (k in 0 until size) {
      val mirrored = k > size / 2
      val bin = if (mirrored) size - k else k
      val sign = if (mirrored) -1F else 1F
      re[k] = leftRe[bin] - sign * rightIm[bin]
      im[k] = sign * leftIm[bin] + rightRe[bin]
    }

    fft.transform(re, im, inverse = true)
    val scale = 1F / (size * WINDOW_POWER_SUM)
    for (n in 0 until size) {
      val w = window[n] * scale
      overlap[n * 2] += re[n] * w
      overlap[n * 2 + 1] += im[n] * w
    }
  }

  private fun wrap(angle: Float): Float = angle - TWO_PI * floor((angle + PI_F) / TWO_PI)

  private companion object {
    const val PI_F = PI.toFloat()
    const val TWO_PI = (2 * PI).toFloat()

    // Sum of the squared Hann window over four overlapping windows.
    const val WINDOW_POWER_SUM = 1.5F
  }
}
