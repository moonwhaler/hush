package com.nordinary.hush.engine.source.recorded

import com.nordinary.hush.engine.source.dsp.Rng
import kotlin.math.pow

/**
 * Plays one-shot [clips] at random intervals, gains and stereo positions. The speed divides the intervals; the clips
 * play as recorded.
 */
internal class ClipLayer(
  private val clips: List<PcmClip>,
  private val params: LayerParams,
  sampleRate: Int,
  seed: Long,
) {

  private val rng = Rng(seed)
  private val minGapFrames = (params.minGapSeconds * sampleRate).toInt().coerceAtLeast(1)
  private val maxGapFrames = (params.maxGapSeconds * sampleRate).toInt().coerceAtLeast(minGapFrames)
  private val clipIndex = IntArray(params.maxOverlap) { -1 }
  private val position = IntArray(params.maxOverlap)
  private val leftGain = FloatArray(params.maxOverlap)
  private val rightGain = FloatArray(params.maxOverlap)
  private var lastClip = -1
  private var framesUntilEvent = (rng.nextFloat() * maxGapFrames).toInt()
  private var speed = 1F

  fun setSpeed(speed: Float) {
    framesUntilEvent = (framesUntilEvent * this.speed / speed).toInt()
    this.speed = speed
  }

  fun addTo(out: FloatArray, frames: Int) {
    var done = 0
    while (done < frames) {
      if (framesUntilEvent == 0) {
        startEvent()
        val gap = minGapFrames + rng.nextFloat() * (maxGapFrames - minGapFrames)
        framesUntilEvent = (gap / speed).toInt().coerceAtLeast(1)
      }

      val chunk = minOf(frames - done, framesUntilEvent)
      for (slot in clipIndex.indices) {
        if (clipIndex[slot] >= 0) mix(slot, out, done, chunk)
      }

      framesUntilEvent -= chunk
      done += chunk
    }
  }

  private fun startEvent() {
    val slot = clipIndex.indexOf(-1)
    if (slot < 0) return
    val avoid = if (clips.size > 1) lastClip else -1
    var next = (rng.nextFloat() * (if (avoid >= 0) clips.size - 1 else clips.size)).toInt()
    if (avoid in 0..next) next++
    lastClip = next

    val gain = 10F.pow(rng.nextFloat(params.minGainDb, params.maxGainDb) / 20)
    val pan = rng.nextFloat(-params.maxPan, params.maxPan)
    clipIndex[slot] = next
    position[slot] = 0
    leftGain[slot] = gain * minOf(1F, 1F - pan) * SHORT_TO_FLOAT
    rightGain[slot] = gain * minOf(1F, 1F + pan) * SHORT_TO_FLOAT
  }

  private fun mix(slot: Int, out: FloatArray, offset: Int, frames: Int) {
    val samples = clips[clipIndex[slot]].samples
    val count = minOf(frames, samples.size / 2 - position[slot])
    var i = offset * 2
    var s = position[slot] * 2
    repeat(count) {
      out[i++] += samples[s++] * leftGain[slot]
      out[i++] += samples[s++] * rightGain[slot]
    }

    position[slot] += count
    if (position[slot] * 2 == samples.size) clipIndex[slot] = -1
  }
}
