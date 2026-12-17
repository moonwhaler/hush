package com.nordinary.hush.engine.source

import com.nordinary.hush.engine.source.Generator.Companion.RIGHT_CHANNEL_SEED
import com.nordinary.hush.engine.source.dsp.Biquad
import com.nordinary.hush.engine.source.dsp.Rng
import com.nordinary.hush.engine.source.dsp.SlowRandom
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow

/**
 * Rain built from four layers: a soft wash of distant rain, a dense patter of short, soft clicks
 * from drops hitting surfaces, a few drops falling into water that ring with a rising pitch, and
 * occasional heavier drops close by with a small splash. The intensity drifts slowly; each channel
 * has its own drops, and a high shelf softens the top end. Its energy sits in the mids, where it
 * sounds louder than its K-weighted level, so it is calibrated [LOUDNESS_OFFSET_DB] below
 * [Generator.TARGET_LOUDNESS_DB].
 */
class RainSource(private val sampleRate: Int, seed: Long) : Generator(sampleRate) {

  private val intensity = SlowRandom(Rng(seed - 1), controlRate, 8F, 25F)
  private val left = Channel(seed)
  private val right = Channel(seed + RIGHT_CHANNEL_SEED)
  private var amount = 0F

  override fun control() {
    amount = 0.75F + 0.5F * intensity.tick()
  }

  override fun renderFrame(out: FloatArray, index: Int) {
    out[index] = GAIN * left.next()
    out[index + 1] = GAIN * right.next()
  }

  private inner class Channel(seed: Long) {
    private val rng = Rng(seed)
    private val pink = PinkChannel(Rng(seed + 1))
    private val washLow = Biquad().apply { setHighPass(sampleRate, 300F, 0.707F) }
    private val washHigh = Biquad().apply { setLowPass(sampleRate, 3500F, 0.6F) }
    private val soften = Biquad().apply { setHighShelf(sampleRate, 4000F, -6F) }
    private val patterFilter = Biquad()
    private val splashFilter = Biquad().apply { setLowPass(sampleRate, 2500F, 0.707F) }
    private val bubbles = Array(MAX_BUBBLES) { Bubble() }
    private var patterEnvelope = 0F
    private var patterDecay = 0F
    private var splashEnvelope = 0F
    private var splashDecay = 0F

    fun next(): Float {
      val rate = amount * speed / sampleRate
      val patterChance = rate * PATTER_RATE
      if (rng.nextFloat() < patterChance) {
        val a = rng.nextFloat()
        patterEnvelope += 0.1F + 0.9F * a * a * a
        patterDecay = decayFor(rng.nextFloat(0.0008F, 0.002F))
        patterFilter.setBandPass(sampleRate, logUniform(600F, 3000F), 1.2F)
      }

      if (rng.nextFloat() < rate * PLINK_RATE) {
        val a = rng.nextFloat()
        startBubble(logUniform(900F, 2500F), rng.nextFloat(0.003F, 0.008F), 0.1F + 0.3F * a * a)
      }

      if (rng.nextFloat() < rate * CLOSE_RATE) {
        startBubble(logUniform(500F, 1600F), rng.nextFloat(0.01F, 0.03F), rng.nextFloat(0.5F, 1F))
        splashEnvelope += rng.nextFloat(0.4F, 1F)
        splashDecay = decayFor(rng.nextFloat(0.003F, 0.008F))
      }

      val noise = rng.nextBipolar()
      val wash = washHigh.process(washLow.process(pink.next()))
      val patter = patterFilter.process(patterEnvelope * noise)
      val splash = splashFilter.process(splashEnvelope * noise)
      patterEnvelope *= patterDecay
      splashEnvelope *= splashDecay

      var plinks = 0F
      for (bubble in bubbles) if (bubble.active) plinks += bubble.next()
      return soften.process(amount * WASH_MIX * wash + PATTER_MIX * patter + PLINK_MIX * plinks + SPLASH_MIX * splash)
    }

    private fun startBubble(frequency: Float, duration: Float, amplitude: Float) {
      val bubble = bubbles.firstOrNull { !it.active } ?: return
      bubble.start(frequency, duration, amplitude)
    }

    private fun logUniform(min: Float, max: Float) = min * (max / min).pow(rng.nextFloat())
  }

  /**
   * A decaying sine whose pitch rises while it fades, as a drop does when it hits water.
   */
  private inner class Bubble {
    var active = false
      private set
    private var phase = 0F
    private var step = 0F
    private var sweep = 1F
    private var amplitude = 0F
    private var decay = 0F

    fun start(frequency: Float, duration: Float, amplitude: Float) {
      active = true
      phase = 0F
      step = frequency / sampleRate
      sweep = exp(ln(1F + BUBBLE_RISE) / (3 * duration * sampleRate))
      this.amplitude = amplitude
      decay = decayFor(duration)
    }

    fun next(): Float {
      val value = amplitude * sine(phase)
      phase += step
      if (phase >= 1F) phase -= 1F
      step *= sweep
      amplitude *= decay
      if (amplitude < SILENT) active = false
      return value
    }
  }

  private fun decayFor(seconds: Float) = exp(-1F / (seconds * sampleRate))

  companion object {
    const val LOUDNESS_OFFSET_DB = -4.0

    private const val GAIN = 0.4666F
    private const val MAX_BUBBLES = 24
    private const val PATTER_RATE = 1200F
    private const val PLINK_RATE = 6F
    private const val CLOSE_RATE = 3F
    private const val WASH_MIX = 0.05F
    private const val PATTER_MIX = 0.6F
    private const val PLINK_MIX = 0.05F
    private const val SPLASH_MIX = 0.5F
    private const val BUBBLE_RISE = 0.25F
    private const val SILENT = 1e-4F

    /**
     * Sine of one period in [0, 1), from a parabola with one correction step.
     */
    private fun sine(phase: Float): Float {
      val x = 2F * (if (phase < 0.5F) phase else phase - 1F)
      val y = 4F * x * (1F - abs(x))
      return 0.225F * (y * abs(y) - y) + y
    }
  }
}
