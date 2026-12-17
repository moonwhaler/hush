package com.nordinary.hush.engine.source.recorded

import com.nordinary.hush.engine.source.renderFrames
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipSourcesTest {

  @Test
  fun loop_wrapsAroundFromStartFrame() {
    val clip = PcmClip(ShortArray(2 * 4) { (it / 2 * 8192).toShort() })
    val out = FloatArray(2 * 6)
    ClipLoop(clip, 2).addTo(out, 6)
    assertEquals(listOf(0.5F, 0.75F, 0F, 0.25F, 0.5F, 0.75F), out.filterIndexed { i, _ -> i % 2 == 0 })
  }

  @Test
  fun streamedLoop_playsRecordedFirstPassThenCrossfadedLoop() {
    val clip = PcmClip(ShortArray(2 * 1000) { (it * 37 % 4000 - 2000).toShort() })
    val loop = StreamedLoop(clip.samples.copyOf(), 200, 0)
    loop.onDecoded(300)

    val first = FloatArray(2 * 500)
    loop.addTo(first, 500)
    assertArrayEquals(floats(clip.samples.copyOf(2 * 300)), first.copyOf(2 * 300), 0F)
    assertTrue(first.drop(2 * 300).all { it == 0F })

    loop.onComplete()
    val rest = FloatArray(2 * 1300)
    loop.addTo(rest, 1300)
    val expected = clip.samples.copyOfRange(2 * 300, 2 * 800) + clip.loopWithCrossfade(200).samples
    assertArrayEquals(floats(expected), rest, 0F)
  }

  @Test
  fun streamedLoop_startsAtItsStartFrameAndWaitsForTheHead() {
    val clip = PcmClip(ShortArray(2 * 1000) { (it * 37 % 4000 - 2000).toShort() })
    val loop = StreamedLoop(clip.samples.copyOf(), 200, 500)
    loop.onDecoded(500)

    val first = FloatArray(2 * 400)
    loop.addTo(first, 400)
    assertArrayEquals(floats(clip.samples.copyOfRange(2 * 500, 2 * 800)), first.copyOf(2 * 300), 0F)
    assertTrue(first.drop(2 * 300).all { it == 0F })

    loop.onComplete()
    val rest = FloatArray(2 * 800)
    loop.addTo(rest, 800)
    assertArrayEquals(floats(clip.loopWithCrossfade(200).samples), rest, 0F)
  }

  @Test
  fun layer_spacesEventsWithinGapRange() {
    val starts = eventStarts(layer(listOf(clip(100, 1000)), minGap = 0.1F, maxGap = 0.2F), seconds = 20)
    val gaps = starts.zipWithNext { a, b -> b - a }
    assertTrue(gaps.size in 99..201)
    assertTrue(gaps.all { it in 4_800..9_600 })
  }

  @Test
  fun layer_dividesGapsBySpeed() {
    val slow = layer(listOf(clip(100, 1000)), minGap = 0.1F, maxGap = 0.2F).apply { setSpeed(0.5F) }
    val gaps = eventStarts(slow, seconds = 20).zipWithNext { a, b -> b - a }
    assertTrue(gaps.size in 49..101)
    assertTrue(gaps.all { it in 9_600..19_200 })
  }

  @Test
  fun layer_neverRepeatsAClipImmediately() {
    val clips = listOf(clip(100, 1000), clip(100, 2000), clip(100, 3000))
    val out = renderFrames(source(layer(clips, minGap = 0.05F, maxGap = 0.1F)), 48_000 * 10)
    val values = eventStarts(out).map { (out[it * 2] * 32768).toInt() }
    assertTrue(values.toSet().size == 3)
    assertTrue(values.zipWithNext().none { (a, b) -> a == b })
  }

  @Test
  fun layer_capsOverlappingEvents() {
    val out =
      renderFrames(source(layer(listOf(clip(48_000, 1000)), minGap = 0.01F, maxGap = 0.02F, maxOverlap = 2)), 48_000)
    val peak = out.maxOf { it } * 32768
    assertEquals(2000F, peak, 2F)
  }

  @Test
  fun recordedSource_isBlockSizeIndependentAndDeterministic() {
    val build = {
      RecordedSource(
        ClipLoop(PcmClip(ShortArray(2 * 999) { (it * 7 % 2000).toShort() }), 17),
        listOf(layer(listOf(clip(300, 500), clip(200, -700)), minGap = 0.01F, maxGap = 0.05F)),
      )
    }

    assertArrayEquals(renderFrames(build(), 20_000, 1024), renderFrames(build(), 20_000, 333), 0F)
  }

  private fun floats(samples: ShortArray) = FloatArray(samples.size) { samples[it] * SHORT_TO_FLOAT }

  private fun clip(frames: Int, value: Int) = PcmClip(ShortArray(frames * 2) { value.toShort() })

  private fun layer(clips: List<PcmClip>, minGap: Float, maxGap: Float, maxOverlap: Int = 4) =
    ClipLayer(clips, LayerParams(minGap, maxGap, 0F, 0F, 0F, maxOverlap), 48_000, 42L)

  private fun source(layer: ClipLayer) = RecordedSource(null, listOf(layer))

  private fun eventStarts(layer: ClipLayer, seconds: Int) = eventStarts(renderFrames(source(layer), 48_000 * seconds))

  private fun eventStarts(out: FloatArray) =
    (0 until out.size / 2).filter { out[it * 2] != 0F && (it == 0 || out[(it - 1) * 2] == 0F) }
}
