package com.nordinary.hush.engine.source.recorded

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

class StretchedBedTest {

  private val sampleRate = 48_000
  private val loopFrames = sampleRate * 2

  @Test
  fun speedOne_passesTheBedUnchanged() {
    val expected = FloatArray(10_000 * 2)
    ClipLoop(sine(), 123).addTo(expected, 10_000)
    val out = render(StretchedBed(ClipLoop(sine(), 123), sampleRate), 10_000, 999)
    assertArrayEquals(expected, out, 0F)
  }

  @Test
  fun otherSpeeds_keepPitchAndLevelAndConsumeInputAtTheirSpeed() {
    for (speed in listOf(0.5F, 0.75F, 1.25F, 1.5F)) {
      val counter = CountingBed(ClipLoop(sine(), 0))
      val bed = StretchedBed(counter, sampleRate).apply { setSpeed(speed) }
      val out = render(bed, sampleRate * 3)
      val tail = left(out).copyOfRange(sampleRate, sampleRate * 3)
      val crossings = tail.indices.drop(1).count { (tail[it - 1] < 0) != (tail[it] < 0) }
      assertEquals("frequency at $speed", FREQUENCY, crossings / 2.0 / 2.0, 3.0)
      assertEquals("level at $speed", AMPLITUDE / sqrt(2.0), rms(tail), 0.02)
      assertEquals("input at $speed", sampleRate * 3 * speed.toDouble(), counter.frames.toDouble(), 6_000.0)
    }
  }

  @Test
  fun speedChanges_keepTheLevel() {
    val bed = StretchedBed(ClipLoop(sine(), 0), sampleRate)
    val out = FloatArray(0).toMutableList()
    for ((speed, seconds) in listOf(1F to 1, 0.5F to 1, 1F to 1, 1.5F to 1, 1F to 1)) {
      bed.setSpeed(speed)
      out += render(bed, sampleRate * seconds).asList()
    }

    val signal = left(out.toFloatArray())
    val window = 1_024
    val steady = 20 * log10(AMPLITUDE / sqrt(2.0))
    for (w in 4 until signal.size / window) {
      val level = 20 * log10(rms(signal.copyOfRange(w * window, (w + 1) * window)))
      assertTrue("window $w at $level dB", kotlin.math.abs(level - steady) < 1.0)
    }
  }

  private fun sine() = PcmClip(
    ShortArray(loopFrames * 2) {
      (AMPLITUDE * 32767 * sin(2 * PI * FREQUENCY * (it / 2) / sampleRate)).toInt().toShort()
    },
  )

  private fun render(bed: BedLoop, frames: Int, block: Int = 1_024): FloatArray {
    val out = FloatArray(frames * 2)
    val buffer = FloatArray(block * 2)
    var done = 0
    while (done < frames) {
      val n = minOf(block, frames - done)
      buffer.fill(0F)
      bed.addTo(buffer, n)
      buffer.copyInto(out, done * 2, 0, n * 2)
      done += n
    }

    return out
  }

  private fun left(out: FloatArray) = FloatArray(out.size / 2) { out[it * 2] }

  private fun rms(signal: FloatArray) = sqrt(signal.sumOf { it.toDouble() * it } / signal.size)

  private class CountingBed(private val bed: BedLoop) : BedLoop {
    var frames = 0L

    override fun addTo(out: FloatArray, frames: Int) {
      this.frames += frames
      bed.addTo(out, frames)
    }
  }

  private companion object {
    // 441 Hz repeats every 2400 frames at 48 kHz, so the two-second loop is seamless.
    const val FREQUENCY = 441.0
    const val AMPLITUDE = 0.5
  }
}
