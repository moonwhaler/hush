package com.nordinary.hush.engine.mixer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.math.abs
import kotlin.math.ceil

class MixerEngineTest {

  private val doneEvents = mutableListOf<Triple<Int, Int, Boolean>>()
  private lateinit var engine: MixerEngine
  private val lookahead = ceil(Limiter.LOOKAHEAD_SECONDS * SAMPLE_RATE).toInt()

  @Before
  fun setUp() {
    doneEvents.clear()
    engine = MixerEngine(SAMPLE_RATE) { id, seq, removed -> doneEvents += Triple(id, seq, removed) }
  }

  @Test
  fun newVoice_isSilentUntilFaded() {
    engine.apply(MixerEngine.Command.Add(1, ConstantSource(0.5F), 1F))
    assertTrue(engine.isSilent)
    assertTrue(render(100).all { it == 0F })
  }

  @Test
  fun fade_rampsSquaredLevelLinearlyPerFrame() {
    val source = ConstantSource(0.5F)
    engine.apply(MixerEngine.Command.Add(1, source, 1F))
    engine.apply(fade(1, 1F, 400, FadeEnd.NONE, seq = 1))
    val out = render(400 + lookahead).drop(lookahead * 2)
    for (frame in 0 until 400) {
      val level = (frame + 1) / 400F
      assertEquals(0.5F * level * level, out[frame * 2], 1e-5F)
      assertEquals(out[frame * 2], out[frame * 2 + 1])
    }

    assertEquals(listOf(Triple(1, 1, false)), doneEvents)
  }

  @Test
  fun fadeDone_firesInTheBlockWhereTheRampCompletes() {
    engine.apply(MixerEngine.Command.Add(1, ConstantSource(0.5F), 1F))
    engine.apply(fade(1, 1F, 150, FadeEnd.NONE, seq = 3))
    render(100)
    assertTrue(doneEvents.isEmpty())
    render(100)
    assertEquals(listOf(Triple(1, 3, false)), doneEvents)
  }

  @Test
  fun supersededFade_neverReportsDone() {
    engine.apply(MixerEngine.Command.Add(1, ConstantSource(0.5F), 1F))
    engine.apply(fade(1, 1F, 1000, FadeEnd.NONE, seq = 1))
    render(100)
    engine.apply(fade(1, 0F, 100, FadeEnd.PAUSE, seq = 2))
    render(2000)
    assertEquals(listOf(Triple(1, 2, false)), doneEvents)
  }

  @Test
  fun pausedVoice_isNotRenderedAndResumes() {
    val source = ConstantSource(0.5F)
    engine.apply(MixerEngine.Command.Add(1, source, 1F))
    engine.apply(fade(1, 1F, 10, FadeEnd.NONE, seq = 1))
    render(100)
    engine.apply(fade(1, 0F, 10, FadeEnd.PAUSE, seq = 2))
    render(100)
    assertTrue(engine.isSilent)
    val calls = source.renderCalls
    render(100)
    assertEquals(calls, source.renderCalls)

    engine.apply(fade(1, 1F, 10, FadeEnd.NONE, seq = 3))
    assertFalse(engine.isSilent)
    render(100)
    assertEquals(calls + 1, source.renderCalls)
  }

  @Test
  fun removeFade_releasesSourceAndDropsVoice() {
    val source = ConstantSource(0.5F)
    engine.apply(MixerEngine.Command.Add(1, source, 1F))
    engine.apply(fade(1, 1F, 10, FadeEnd.NONE, seq = 1))
    render(100)
    engine.apply(fade(1, 0F, 10, FadeEnd.REMOVE, seq = 2))
    render(100)
    assertTrue(source.released)
    assertEquals(Triple(1, 2, true), doneEvents.last())

    engine.apply(fade(1, 1F, 10, FadeEnd.NONE, seq = 3))
    assertTrue(engine.isSilent)
  }

  @Test
  fun silencingPausedVoice_appliesEndWithoutWaking() {
    val source = ConstantSource(0.5F)
    engine.apply(MixerEngine.Command.Add(1, source, 1F))
    engine.apply(fade(1, 1F, 10, FadeEnd.NONE, seq = 1))
    engine.apply(fade(1, 0F, 10, FadeEnd.PAUSE, seq = 2))
    render(100)

    engine.apply(fade(1, 0F, 10, FadeEnd.PAUSE, seq = 3))
    assertTrue(engine.isSilent)
    engine.apply(fade(1, 0F, 10, FadeEnd.REMOVE, seq = 4))
    assertTrue(engine.isSilent)
    assertTrue(source.released)
    assertEquals(listOf(Triple(1, 3, false), Triple(1, 4, true)), doneEvents.drop(1))
  }

  @Test
  fun voices_areSummed() {
    engine.apply(MixerEngine.Command.Add(1, ConstantSource(0.2F), 1F))
    engine.apply(MixerEngine.Command.Add(2, ConstantSource(0.3F), 0.5F))
    engine.apply(fade(1, 1F, 0, FadeEnd.NONE, seq = 1))
    engine.apply(fade(2, 1F, 0, FadeEnd.NONE, seq = 2))
    val out = render(200)
    assertEquals(0.2F + 0.15F, out.last(), 1e-6F)
  }

  @Test
  fun setGain_rampsWhilePlayingAndJumpsWhilePaused() {
    engine.apply(MixerEngine.Command.Add(1, ConstantSource(0.5F), 1F))
    engine.apply(MixerEngine.Command.SetGain(1, 0.5F, 100))
    engine.apply(fade(1, 1F, 0, FadeEnd.NONE, seq = 1))
    assertEquals(0.25F, render(200).last(), 1e-6F)

    engine.apply(MixerEngine.Command.SetGain(1, 1F, 100))
    val out = render(100 + lookahead).drop(lookahead * 2)
    assertEquals(0.25F + 0.25F / 100, out[0], 1e-5F)
    assertEquals(0.5F, out.last(), 1e-6F)
  }

  @Test
  fun setSpeed_reachesTheSource() {
    val source = ConstantSource(0.5F)
    engine.apply(MixerEngine.Command.Add(1, source, 1F))
    engine.apply(MixerEngine.Command.SetSpeed(1, 0.75F))
    assertEquals(0.75F, source.lastSpeed)
  }

  @Test
  fun shortFade_hasBoundedSampleSteps() {
    val declick = 720
    engine.apply(MixerEngine.Command.Add(1, ConstantSource(0.8F), 1F))
    engine.apply(fade(1, 1F, 0, FadeEnd.NONE, seq = 1))
    render(100)
    engine.apply(fade(1, 0F, declick, FadeEnd.PAUSE, seq = 2, immediate = true))
    val out = render(declick + 100)
    val maxStep = (2 until out.size step 2).maxOf { abs(out[it] - out[it - 2]) }
    assertTrue("max step $maxStep", maxStep <= 2F / declick)
  }

  @Test
  fun flush_isRequestedOnlyAfterImmediateSilence() {
    engine.apply(MixerEngine.Command.Add(1, ConstantSource(0.5F), 1F))
    engine.apply(fade(1, 1F, 0, FadeEnd.NONE, seq = 1))
    render(100)
    engine.apply(fade(1, 0F, 10, FadeEnd.PAUSE, seq = 2))
    render(100)
    assertFalse(engine.consumeFlush())

    engine.apply(fade(1, 1F, 0, FadeEnd.NONE, seq = 3))
    render(100)
    engine.apply(fade(1, 0F, 10, FadeEnd.PAUSE, seq = 4, immediate = true))
    assertFalse(engine.consumeFlush())
    render(100)
    assertTrue(engine.consumeFlush())
    assertFalse(engine.consumeFlush())
  }

  @Test
  fun limiter_capsLoudPeaksAndPassesQuietSignals() {
    engine.apply(MixerEngine.Command.Add(1, ConstantSource(1F), 1F))
    engine.apply(MixerEngine.Command.Add(2, ConstantSource(1F), 1F))
    engine.apply(fade(1, 1F, 0, FadeEnd.NONE, seq = 1))
    engine.apply(fade(2, 1F, 0, FadeEnd.NONE, seq = 2))
    assertTrue(render(4800).all { abs(it) <= Limiter.THRESHOLD + 1e-6F })

    setUp()
    engine.apply(MixerEngine.Command.Add(1, ConstantSource(0.25F), 1F))
    engine.apply(fade(1, 1F, 0, FadeEnd.NONE, seq = 1))
    assertEquals(0.25F, render(4800).last(), 0F)
  }

  @Test
  fun busFade_scalesOutput() {
    engine.apply(MixerEngine.Command.Add(1, ConstantSource(0.5F), 1F))
    engine.apply(fade(1, 1F, 0, FadeEnd.NONE, seq = 1))
    render(100)
    engine.fadeBus(0F, 100)
    assertTrue(engine.isBusFading)
    assertEquals(0F, render(200).last(), 0F)
    assertFalse(engine.isBusFading)
  }

  @Test
  fun removeAll_releasesEverySource() {
    val a = ConstantSource(0.1F)
    val b = ConstantSource(0.1F)
    engine.apply(MixerEngine.Command.Add(4, a, 1F))
    engine.apply(MixerEngine.Command.Add(5, b, 1F))
    assertEquals(setOf(4, 5), engine.removeAll().toSet())
    assertTrue(a.released && b.released)
  }

  private fun fade(id: Int, target: Float, frames: Int, end: FadeEnd, seq: Int, immediate: Boolean = false) =
    MixerEngine.Command.Fade(id, target, frames, end, seq, immediate)

  private fun render(frames: Int): List<Float> {
    val out = FloatArray(frames * 2)
    engine.render(out, frames)
    return out.toList()
  }

  private companion object {
    const val SAMPLE_RATE = 48_000
  }
}
