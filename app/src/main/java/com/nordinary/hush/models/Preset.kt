package com.nordinary.hush.models

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.nordinary.hush.data.models.PresetDto
import java.io.Serializable
import java.lang.reflect.Type
import java.util.*

/**
 * A saved mix: its sounds with their volumes in [soundStates] and the speeds in percent of the sounds that do not play
 * at [SoundSpeed.DEFAULT] in [soundSpeeds].
 */
data class Preset(
  val id: String,
  val name: String,
  val soundStates: SortedMap<String, Float>,
  val soundSpeeds: SortedMap<String, Int> = sortedMapOf(),
) : Serializable {

  constructor(name: String, sounds: SortedMap<String, Float>, speeds: SortedMap<String, Int> = sortedMapOf()) :
    this(UUID.randomUUID().toString(), name, sounds, speeds)

  constructor(name: String, mix: Mix) : this(name, mix.volumes, mix.speeds)

  val mix: Mix get() = Mix(soundStates, soundSpeeds)

  /**
   * This preset with its speeds normalised and limited to its sounds.
   */
  fun normalized(): Preset = copy(soundSpeeds = SoundSpeed.forSounds(soundSpeeds, soundStates.keys))

  /**
   * @return this preset with only the sounds whose ids match [predicate], or `null` if there are none.
   */
  fun withSounds(predicate: (String) -> Boolean): Preset? {
    val kept = soundStates.filterKeys(predicate)
    if (kept.isEmpty()) return null
    return copy(soundStates = kept.toSortedMap(), soundSpeeds = soundSpeeds.filterKeys(predicate).toSortedMap())
  }

  companion object {
    val GSON_TYPE_SOUND_STATES: Type = TypeToken
      .getParameterized(SortedMap::class.java, String::class.java, Float::class.javaObjectType)
      .type

    val GSON_TYPE_SOUND_SPEEDS: Type = TypeToken
      .getParameterized(SortedMap::class.java, String::class.java, Int::class.javaObjectType)
      .type
  }
}

fun PresetDto.toDomainEntity(gson: Gson): Preset {
  return Preset(
    id = id,
    name = name,
    soundStates = gson.fromJson(soundStatesJson, Preset.GSON_TYPE_SOUND_STATES),
    soundSpeeds = gson.fromJson(soundSpeedsJson, Preset.GSON_TYPE_SOUND_SPEEDS),
  ).normalized()
}

fun Preset.toRoomDto(gson: Gson, sortOrder: Int): PresetDto {
  return PresetDto(
    id = id,
    name = name,
    soundStatesJson = gson.toJson(soundStates),
    soundSpeedsJson = gson.toJson(soundSpeeds),
    sortOrder = sortOrder,
  )
}
