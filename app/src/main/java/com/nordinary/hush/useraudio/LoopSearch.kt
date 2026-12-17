package com.nordinary.hush.useraudio

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * How alike the two stretches that a loop's crossfade blends sound. A seam that may be audible names what differs
 * most: the volume or the sound itself.
 */
enum class SeamQuality { SEAMLESS, SMOOTH, VOLUME_CHANGES, SOUND_CHANGES }

enum class LoopEdge { START, END }

/**
 * How far a loop end moves, in seconds, so the audio after it matches the audio after the loop start sample by
 * sample, and the normalized correlation of the two there.
 */
data class Alignment(val lagSeconds: Double, val correlation: Float)

fun interface SeamAligner {
  suspend fun align(start: Double, end: Double): Alignment
}

/**
 * Finds loops in an audio file of [durationSeconds] whose crossfade blends two stretches that sound alike: the
 * stretches after the loop start and after the loop end match in spectral shape and in their volume over time.
 * Tonal and periodic sounds also line up sample by sample and get a short crossfade; noise gets a longer one.
 */
class LoopSearch(private val features: LoopFeatures, private val durationSeconds: Double) {

  private val frameSeconds = features.frameSeconds
  private val subFrames = max(1, (SUB_SECONDS / frameSeconds).roundToInt())

  /**
   * How alike [range]'s seam sounds, or null where the features end before the stretches it blends.
   */
  fun quality(range: LoopRange): SeamQuality? = compareAt(range.start, range.end, subsFor(range.crossfade))?.quality

  /**
   * Up to [MAX_CANDIDATES] distinct loops within [bounds], best first: the longest loops whose seam is
   * [SeamQuality.SEAMLESS], then the others by how alike their seams sound.
   */
  suspend fun find(bounds: ClosedFloatingPointRange<Double>, aligner: SeamAligner): List<LoopRange> {
    val coarse = coarseCandidates(bounds)
    val found = ArrayList<Scored>()
    for (candidate in coarse) {
      currentCoroutineContext().ensureActive()
      val (start, end) = refine(candidate.range.start, candidate.range.end, bounds)
      found += finish(start, end, candidate.comparison, aligner)
    }

    val picked = ArrayList<LoopRange>()
    for (candidate in found.sortedWith(RANKING)) {
      if (picked.none { it.isNear(candidate.range) }) picked += candidate.range
      if (picked.size == MAX_CANDIDATES) break
    }

    return picked
  }

  /**
   * [range] with its [edge] moved within [SNAP_REACH] seconds to where the seam sounds most alike, keeping the
   * crossfade.
   */
  suspend fun snap(range: LoopRange, edge: LoopEdge, aligner: SeamAligner): LoopRange {
    val subs = subsFor(range.crossfade)
    val fixedAt = if (edge == LoopEdge.START) range.end else range.start
    val fixed = describe(fixedAt, subs) ?: return range
    val moved = if (edge == LoopEdge.START) range.start else range.end
    val limits = if (edge == LoopEdge.START) {
      max(0.0, range.end - LoopRange.MAX_LOOP)..range.end - LoopRange.MIN_LOOP
    } else {
      range.start + LoopRange.MIN_LOOP..min(range.start + LoopRange.MAX_LOOP, durationSeconds - range.crossfade)
    }

    var best = moved
    var bestScore = Float.MAX_VALUE
    var at = max(moved - SNAP_REACH, limits.start)
    while (at <= min(moved + SNAP_REACH, limits.endInclusive)) {
      val other = describe(at, subs)
      if (other != null) {
        val score = compare(fixed, 0, other, 0, subs).score
        if (score < bestScore - IMPROVEMENT || (score <= bestScore && abs(at - moved) < abs(best - moved))) {
          best = at
          bestScore = score
        }
      }

      at += frameSeconds
    }

    var start = if (edge == LoopEdge.START) best else range.start
    var end = if (edge == LoopEdge.END) best else range.end
    val alignment = aligner.align(start, end)
    if (alignment.correlation >= ALIGN_CORRELATION) {
      if (edge == LoopEdge.START) start -= alignment.lagSeconds else end += alignment.lagSeconds
    }

    return LoopRange(start, end, range.crossfade).constrainedTo(durationSeconds)
  }

  private fun coarseCandidates(bounds: ClosedFloatingPointRange<Double>): List<Scored> {
    val step = max(COARSE_STEP, (bounds.endInclusive - bounds.start) / MAX_POINTS)
    val subs = subsFor(DESCRIPTOR_SECONDS)
    val width = subs * (BANDS + 1)
    val times = ArrayList<Double>()
    val described = ArrayList<FloatArray>()
    var t = bounds.start
    while (t + DESCRIPTOR_SECONDS <= bounds.endInclusive) {
      described += describe(t, subs) ?: break
      times += t
      t += step
    }

    val descriptors = FloatArray(times.size * width)
    described.forEachIndexed { i, descriptor -> descriptor.copyInto(descriptors, i * width) }
    val bestPerStart = ArrayList<Scored>()
    for (i in times.indices) {
      var best: Scored? = null
      for (j in i + 1 until times.size) {
        val length = times[j] - times[i]
        if (length < LoopRange.MIN_LOOP) continue
        if (length > LoopRange.MAX_LOOP) break
        val comparison = compare(descriptors, i * width, descriptors, j * width, subs)
        val scored = Scored(LoopRange(times[i], times[j], DESCRIPTOR_SECONDS), comparison)
        if (best == null || RANKING.compare(scored, best) < 0) best = scored
      }

      best?.let { bestPerStart += it }
    }

    val picked = ArrayList<Scored>()
    for (candidate in bestPerStart.sortedWith(RANKING)) {
      if (picked.none { it.range.isNear(candidate.range) }) picked += candidate
      if (picked.size == COARSE_CANDIDATES) break
    }

    return picked
  }

  private fun refine(start: Double, end: Double, bounds: ClosedFloatingPointRange<Double>): Pair<Double, Double> {
    val subs = subsFor(DESCRIPTOR_SECONDS)
    val starts = around(start, bounds.start, end - LoopRange.MIN_LOOP)
    val ends = around(end, start + LoopRange.MIN_LOOP, bounds.endInclusive - DESCRIPTOR_SECONDS)
    val heads = starts.map { describe(it, subs) }
    val tails = ends.map { describe(it, subs) }
    var best = start to end
    var bestScore = Float.MAX_VALUE
    for (i in starts.indices) {
      val head = heads[i] ?: continue
      for (j in ends.indices) {
        val tail = tails[j] ?: continue
        if (ends[j] - starts[i] !in LoopRange.MIN_LOOP..LoopRange.MAX_LOOP) continue
        val score = compare(head, 0, tail, 0, subs).score
        if (score < bestScore) {
          bestScore = score
          best = starts[i] to ends[j]
        }
      }
    }

    return best
  }

  /**
   * The candidate from [start] to [end] lined up and with its crossfade, rated like [coarse] where the features end
   * before the stretches its crossfade blends.
   */
  private suspend fun finish(start: Double, end: Double, coarse: Comparison, aligner: SeamAligner): Scored {
    val alignment = aligner.align(start, end)
    val aligned = if (alignment.correlation >= ALIGN_CORRELATION) end + alignment.lagSeconds else end
    val fade = fadeFor(start, aligned, alignment.correlation)
    val range = LoopRange(start, aligned, fade).constrainedTo(durationSeconds)
    return Scored(range, compareAt(range.start, range.end, subsFor(range.crossfade)) ?: coarse)
  }

  /**
   * The crossfade for a seam whose two sides correlate by [correlation]: short when they line up sample by sample,
   * otherwise longer the more their sound differs, as long as the longer crossfade sounds about as alike.
   */
  private fun fadeFor(start: Double, end: Double, correlation: Float): Double {
    if (correlation >= TONAL_CORRELATION) return LoopRange.MIN_CROSSFADE
    val room = min((end - start) / 2, durationSeconds - end)
    val base = compareAt(start, end, subsFor(MIN_NOISE_FADE)) ?: return min(LoopRange.DEFAULT_CROSSFADE, room)
    var fade = min((BASE_FADE + base.band * FADE_PER_DB).coerceIn(MIN_NOISE_FADE, MAX_FADE), room)
    while (fade > MIN_NOISE_FADE) {
      val longer = compareAt(start, end, subsFor(fade))
      if (longer != null && longer.score <= base.score + FADE_TOLERANCE) break
      fade -= SUB_SECONDS * 2
    }

    return max(fade, min(MIN_NOISE_FADE, room))
  }

  private fun compareAt(start: Double, end: Double, subs: Int): Comparison? {
    val head = describe(start, subs) ?: return null
    val tail = describe(end, subs) ?: return null
    return compare(head, 0, tail, 0, subs)
  }

  private fun around(center: Double, from: Double, to: Double): List<Double> {
    val steps = (REFINE_REACH / frameSeconds).roundToInt()
    return (-steps..steps).map { center + it * frameSeconds }.filter { it in from..to }.ifEmpty { listOf(center) }
  }

  /**
   * The level in dB of each band and of the whole signal over [subs] stretches of [SUB_SECONDS] from [seconds] on,
   * or null where the file ends before them.
   */
  private fun describe(seconds: Double, subs: Int): FloatArray? {
    val first = floor(seconds / frameSeconds + 1e-6).toInt()
    if (first < 0 || first + subs * subFrames > features.frames) return null
    val out = FloatArray(subs * (BANDS + 1))
    for (sub in 0 until subs) {
      val from = first + sub * subFrames
      val offset = sub * (BANDS + 1)
      for (band in 0 until BANDS) {
        var sum = 0.0
        for (frame in from until from + subFrames) sum += features.power[frame * BANDS + band]
        out[offset + band] = decibels((sum / subFrames).toFloat())
      }

      var loud = 0.0
      for (frame in from until from + subFrames) loud += features.loudness[frame]
      out[offset + BANDS] = decibels((loud / subFrames).toFloat())
    }

    return out
  }

  private fun compare(a: FloatArray, aOffset: Int, b: FloatArray, bOffset: Int, subs: Int): Comparison {
    var band = 0F
    var envelope = 0F
    for (sub in 0 until subs) {
      val base = sub * (BANDS + 1)
      val aLevel = a[aOffset + base + BANDS]
      val bLevel = b[bOffset + base + BANDS]
      for (i in 0 until BANDS) band += abs(a[aOffset + base + i] - aLevel - (b[bOffset + base + i] - bLevel))
      envelope += abs(aLevel - bLevel)
    }

    return Comparison(band / (subs * BANDS), envelope / subs)
  }

  private fun subsFor(seconds: Double): Int = max(MIN_SUBS, (seconds / SUB_SECONDS).roundToInt())

  private fun LoopRange.isNear(other: LoopRange): Boolean =
    abs(start - other.start) < DISTINCT_SECONDS && abs(end - other.end) < DISTINCT_SECONDS

  /**
   * How much two stretches differ: [band] is the mean difference in dB of their spectral shapes, the band levels
   * relative to the overall level, and [envelope] that of their volume over time.
   */
  private class Comparison(val band: Float, val envelope: Float) {
    val score: Float get() = band + envelope

    val quality: SeamQuality
      get() = when {
        band <= SEAMLESS_DB && envelope <= SEAMLESS_DB -> SeamQuality.SEAMLESS
        band <= SMOOTH_DB && envelope <= SMOOTH_DB -> SeamQuality.SMOOTH
        envelope >= band -> SeamQuality.VOLUME_CHANGES
        else -> SeamQuality.SOUND_CHANGES
      }
  }

  private class Scored(val range: LoopRange, val comparison: Comparison)

  private companion object {
    const val BANDS = LoopFeatures.BANDS
    const val SUB_SECONDS = 0.25
    const val MIN_SUBS = 2
    const val DESCRIPTOR_SECONDS = 1.0
    const val COARSE_STEP = 0.25
    const val MAX_POINTS = 4000
    const val COARSE_CANDIDATES = 12
    const val MAX_CANDIDATES = 6
    const val DISTINCT_SECONDS = 2.0
    const val REFINE_REACH = 0.25
    const val SNAP_REACH = 0.5
    const val IMPROVEMENT = 0.05F
    const val ALIGN_CORRELATION = 0.5F
    const val TONAL_CORRELATION = 0.7F
    const val MIN_NOISE_FADE = 1.0
    const val BASE_FADE = 1.5
    const val FADE_PER_DB = 0.5
    const val MAX_FADE = 4.0
    const val FADE_TOLERANCE = 0.5F
    const val SEAMLESS_DB = 1.5F
    const val SMOOTH_DB = 3F
    const val LENGTH_BUCKET = 5.0
    const val SILENCE_DB = -100F

    fun decibels(power: Float): Float = max(SILENCE_DB, 10 * log10(power.toDouble()).toFloat())

    /**
     * Seamless loops first, the longest of them first; then the others from the most alike seam on.
     */
    val RANKING = Comparator<Scored> { a, b ->
      val aSeamless = a.comparison.quality == SeamQuality.SEAMLESS
      val bSeamless = b.comparison.quality == SeamQuality.SEAMLESS
      when {
        aSeamless != bSeamless -> if (aSeamless) -1 else 1
        aSeamless -> compareValuesBy(a, b, { -floor(it.range.loopSeconds / LENGTH_BUCKET) }, { it.comparison.score })
        else -> a.comparison.score.compareTo(b.comparison.score)
      }
    }
  }
}
