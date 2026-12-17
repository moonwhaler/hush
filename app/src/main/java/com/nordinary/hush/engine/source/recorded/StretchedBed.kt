package com.nordinary.hush.engine.source.recorded

import com.nordinary.hush.engine.source.dsp.PhaseVocoder
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.sin

/**
 * Plays [bed] at a variable speed with its pitch kept. Until the speed first differs from 1 it passes the bed through
 * unchanged; from then on a [PhaseVocoder] reads it from an input buffer that the bed fills in order. The switch
 * crossfades over one vocoder window between the bed and the vocoder, both at the same input position and with the
 * vocoder held at speed 1, where its output matches the bed in phase; the gains therefore sum to 1. The vocoder stays
 * on after the speed returns to 1, because its phases no longer match the bed's and a crossfade back could cancel
 * tonal parts. Speed changes glide over a few hops; the speed set before the first [addTo] applies at once.
 */
internal class StretchedBed(private val bed: BedLoop, sampleRate: Int) : BedLoop {

  private val vocoder = PhaseVocoder(if (sampleRate > 48_000) 4096 else 2048)
  private val size = vocoder.size
  private val hop = vocoder.hop
  private val capacity = size * 4
  private val input = FloatArray(capacity * 2)
  private val pull = FloatArray(PULL_FRAMES * 2)
  private val dry = FloatArray(hop * 2)
  private val wet = FloatArray(hop * 2)
  private val output = FloatArray(hop * 2)
  private val fadeIn = FloatArray(size) { sin((it + 0.5) / size * PI / 2).let { s -> s * s }.toFloat() }

  private var written = 0L
  private var position = 0.0
  private var analysisFrame = 0L
  private var target = 1F
  private var speed = 1F
  private var mode = Mode.DRY
  private var fadeFrame = 0
  private var outputRead = hop
  private var started = false

  override fun setSpeed(speed: Float) {
    target = speed
    if (!started) this.speed = speed
  }

  override fun addTo(out: FloatArray, frames: Int) {
    if (!started) {
      started = true
      if (speed != 1F) startVocoder(preRoll = false)
    }

    var done = 0
    while (done < frames) {
      if (outputRead == hop) {
        nextHop()
        outputRead = 0
      }

      val n = minOf(frames - done, hop - outputRead)
      var o = done * 2
      var s = outputRead * 2
      repeat(n * 2) { out[o++] += output[s++] }
      outputRead += n
      done += n
    }
  }

  private fun nextHop() {
    when (mode) {
      Mode.DRY -> {
        if (target != 1F) {
          startVocoder(preRoll = true)
          nextHop()
          return
        }

        readDry()
        dry.copyInto(output)
      }

      Mode.TO_VOCODER -> {
        readDry()
        runVocoder(1F)
        for (i in 0 until hop) {
          val g = fadeIn[fadeFrame + i]
          val h = 1F - g
          output[i * 2] = wet[i * 2] * g + dry[i * 2] * h
          output[i * 2 + 1] = wet[i * 2 + 1] * g + dry[i * 2 + 1] * h
        }

        fadeFrame += hop
        if (fadeFrame == size) mode = Mode.VOCODER
      }

      Mode.VOCODER -> {
        speed += (target - speed) * SMOOTHING
        runVocoder(speed)
        wet.copyInto(output)
      }
    }
  }

  /**
   * Starts the vocoder at the current position. With [preRoll], it first analyses the [PRE_ROLL_HOPS] hops before it,
   * so that its output has reached full level when the crossfade starts.
   */
  private fun startVocoder(preRoll: Boolean) {
    vocoder.reset()
    if (preRoll) {
      val start = position
      position -= PRE_ROLL_HOPS * hop
      analysisFrame = floor(position).toLong()
      repeat(PRE_ROLL_HOPS) { runVocoder(1F) }
      position = start
      mode = Mode.TO_VOCODER
      fadeFrame = 0
    } else {
      analysisFrame = floor(position).toLong()
      mode = Mode.VOCODER
    }
  }

  private fun readDry() {
    val start = position.toLong()
    fill(start + hop)
    var j = Math.floorMod(start, capacity.toLong()).toInt()
    for (i in 0 until hop) {
      dry[i * 2] = input[j * 2]
      dry[i * 2 + 1] = input[j * 2 + 1]
      if (++j == capacity) j = 0
    }

    if (mode == Mode.DRY) position += hop
  }

  private fun runVocoder(speed: Float) {
    val frame = floor(position).toLong()
    fill(frame + size)
    var j = Math.floorMod(frame, capacity.toLong()).toInt()
    for (n in 0 until size) {
      vocoder.left[n] = input[j * 2]
      vocoder.right[n] = input[j * 2 + 1]
      if (++j == capacity) j = 0
    }

    vocoder.process((frame - analysisFrame).toInt(), wet, 0)
    analysisFrame = frame
    position += hop * speed
  }

  /**
   * Pulls the bed into the input buffer until it holds the frames before [end].
   */
  private fun fill(end: Long) {
    while (written < end) {
      val n = minOf(PULL_FRAMES.toLong(), end - written).toInt()
      pull.fill(0F, 0, n * 2)
      bed.addTo(pull, n)
      var j = Math.floorMod(written, capacity.toLong()).toInt()
      for (i in 0 until n) {
        input[j * 2] = pull[i * 2]
        input[j * 2 + 1] = pull[i * 2 + 1]
        if (++j == capacity) j = 0
      }

      written += n
    }
  }

  private enum class Mode { DRY, TO_VOCODER, VOCODER }

  private companion object {
    const val PULL_FRAMES = 256
    const val PRE_ROLL_HOPS = 3
    const val SMOOTHING = 0.15F
  }
}
