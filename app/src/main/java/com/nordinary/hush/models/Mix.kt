package com.nordinary.hush.models

import java.io.Serializable
import java.util.SortedMap
import kotlin.math.roundToInt

/**
 * The sounds of a mix with their [volumes], and the [speeds] in percent of those that do not play at
 * [SoundSpeed.DEFAULT].
 */
data class Mix(
  val volumes: SortedMap<String, Float> = sortedMapOf(),
  val speeds: SortedMap<String, Int> = sortedMapOf(),
) : Serializable

/**
 * Playback speeds in percent of a sound's natural pace.
 */
object SoundSpeed {
  const val DEFAULT = 100
  const val MIN = 50
  const val MAX = 150
  const val STEP = 5

  /**
   * Rounds [percent] to a multiple of [STEP] within [MIN] and [MAX].
   */
  fun normalize(percent: Int): Int = ((percent.toFloat() / STEP).roundToInt() * STEP).coerceIn(MIN, MAX)

  /**
   * The speed in percent that a slider at [fraction] of the natural pace stands for.
   */
  fun fromFraction(fraction: Float): Int = normalize((fraction * 100).roundToInt())

  /**
   * Keeps the [speeds] of the sounds in [soundIds], normalised, without those at [DEFAULT].
   */
  fun forSounds(speeds: Map<String, Int>, soundIds: Set<String>): SortedMap<String, Int> =
    speeds.filterKeys { it in soundIds }.mapValues { normalize(it.value) }.filterValues { it != DEFAULT }.toSortedMap()
}
