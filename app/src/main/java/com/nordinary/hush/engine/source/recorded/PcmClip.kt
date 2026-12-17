package com.nordinary.hush.engine.source.recorded

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Interleaved stereo 16-bit PCM.
 */
class PcmClip(val samples: ShortArray) {

  val frames: Int get() = samples.size / 2

  /**
   * Turns a clip that runs [fadeFrames] past its loop length into a seamless loop: the extra tail
   * is crossfaded into the head, and the result is [frames] - [fadeFrames] long.
   */
  fun loopWithCrossfade(fadeFrames: Int): PcmClip {
    val out = samples.copyOf((frames - fadeFrames) * 2)
    crossfadedHead(fadeFrames).copyInto(out)
    return PcmClip(out)
  }

  /**
   * The first [fadeFrames] of the loop that [loopWithCrossfade] makes: the head crossfaded with the tail. The gains
   * keep the power of the sum constant for the correlation the two stretches have (Fink, Holters and Zölzer,
   * DAFx-16): equal power for unrelated stretches such as noise, equal gain for stretches that line up.
   */
  fun crossfadedHead(fadeFrames: Int): ShortArray {
    val length = frames - fadeFrames
    require(fadeFrames in 0..length) { "crossfade of $fadeFrames frames does not fit $frames frames" }
    val correlation = seamCorrelation(fadeFrames)
    val out = ShortArray(fadeFrames * 2)
    for (i in 0 until fadeFrames) {
      val angle = (i + 0.5) / fadeFrames * PI / 2
      val norm = sqrt(1 + 2 * correlation * sin(angle) * cos(angle))
      val fadeIn = sin(angle) / norm
      val fadeOut = cos(angle) / norm
      for (c in 0..1) {
        val head = samples[i * 2 + c] * fadeIn
        val tail = samples[(length + i) * 2 + c] * fadeOut
        out[i * 2 + c] = toPcm16(head + tail)
      }
    }

    return out
  }

  /**
   * The normalized correlation, from 0 to 1, of the first [fadeFrames] with the [fadeFrames] after the loop length;
   * 0 where they are unrelated or opposed.
   */
  fun seamCorrelation(fadeFrames: Int): Double {
    val tail = (frames - fadeFrames) * 2
    var dot = 0.0
    var headEnergy = 0.0
    var tailEnergy = 0.0
    for (i in 0 until fadeFrames * 2) {
      val head = samples[i].toDouble()
      val end = samples[tail + i].toDouble()
      dot += head * end
      headEnergy += head * head
      tailEnergy += end * end
    }

    val norm = sqrt(headEnergy * tailEnergy)
    return if (norm > 0) (dot / norm).coerceIn(0.0, 1.0) else 0.0
  }
}

internal const val SHORT_TO_FLOAT = 1F / 32768

/**
 * Rounds [value] to the nearest 16-bit sample, clipping at full scale.
 */
internal fun toPcm16(value: Double): Short = value.roundToInt().coerceIn(-32768, 32767).toShort()
