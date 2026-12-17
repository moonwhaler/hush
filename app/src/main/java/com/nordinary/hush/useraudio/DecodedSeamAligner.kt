package com.nordinary.hush.useraudio

import com.nordinary.hush.engine.source.recorded.CLIP_SAMPLE_RATE
import com.nordinary.hush.engine.source.recorded.PcmClip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Lines up loop seams in [file] by decoding a short stretch after the loop start and around the loop end.
 */
class DecodedSeamAligner(private val file: File) : SeamAligner {

  override suspend fun align(start: Double, end: Double): Alignment = coroutineScope {
    val reach = MAX_LAG.toDouble() / CLIP_SAMPLE_RATE
    val window = WINDOW_FRAMES.toDouble() / CLIP_SAMPLE_RATE
    val head = async { mono(RangeDecoder.decode(file, start, window)) }
    val tail = async { mono(RangeDecoder.decode(file, end - reach, window + 2 * reach)) }
    withContext(Dispatchers.Default) { alignSamples(head.await(), tail.await(), MAX_LAG) }
  }

  private fun mono(clip: PcmClip) = FloatArray(clip.frames) { (clip.samples[it * 2] + clip.samples[it * 2 + 1]) / 2F }

  private companion object {
    const val WINDOW_FRAMES = CLIP_SAMPLE_RATE / 10
    const val MAX_LAG = CLIP_SAMPLE_RATE / 40
  }
}

/**
 * The lag within ±[maxLag] frames at which [tail] matches [head] best, by normalized correlation. [tail] holds
 * [maxLag] frames before the point that lines up with [head]'s first frame at lag 0, and [maxLag] after its end.
 */
internal fun alignSamples(head: FloatArray, tail: FloatArray, maxLag: Int): Alignment {
  val length = minOf(head.size, tail.size - 2 * maxLag)
  if (length <= 0) return Alignment(0.0, 0F)
  var headEnergy = 0.0
  for (i in 0 until length) headEnergy += head[i] * head[i]
  var tailEnergy = 0.0
  for (i in 0 until length) tailEnergy += tail[i] * tail[i]
  var bestLag = 0
  var best = 0.0
  for (offset in 0..2 * maxLag) {
    if (offset > 0) {
      val leaving = tail[offset - 1]
      val entering = tail[offset + length - 1]
      tailEnergy += entering * entering - leaving * leaving
    }

    var dot = 0.0
    for (i in 0 until length) dot += head[i] * tail[offset + i]
    val norm = sqrt(headEnergy * tailEnergy.coerceAtLeast(0.0))
    val correlation = if (norm > 0) dot / norm else 0.0
    if (correlation > best || (correlation == best && abs(offset - maxLag) < abs(bestLag))) {
      best = correlation
      bestLag = offset - maxLag
    }
  }

  return Alignment(bestLag.toDouble() / CLIP_SAMPLE_RATE, best.toFloat())
}
