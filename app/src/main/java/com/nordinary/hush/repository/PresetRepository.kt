package com.nordinary.hush.repository

import android.net.Uri
import androidx.core.net.toUri
import androidx.room.withTransaction
import com.google.gson.Gson
import com.google.gson.JsonParseException
import com.nordinary.hush.data.AppDatabase
import com.nordinary.hush.engine.SoundLibrary
import com.nordinary.hush.models.Mix
import com.nordinary.hush.models.Preset
import com.nordinary.hush.models.toDomainEntity
import com.nordinary.hush.models.toRoomDto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.*
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PresetRepository @Inject constructor(
  private val appDb: AppDatabase,
  private val gson: Gson,
  private val soundLibrary: SoundLibrary,
) {

  /**
   * Saves the given preset. It overwrites the existing preset with the same id and keeps its place in
   * the order; a new preset goes last.
   *
   * @throws IllegalArgumentException if [Preset.id] is missing.
   */
  suspend fun save(preset: Preset) {
    require(preset.id.isNotBlank()) { "preset must contain a valid ID" }
    appDb.withTransaction {
      val presets = appDb.presets()
      val sortOrder = presets.getById(preset.id)?.sortOrder ?: ((presets.maxSortOrder() ?: -1) + 1)
      presets.save(preset.toRoomDto(gson, sortOrder))
    }
  }

  /**
   * @return a [Flow] of all saved presets in their order.
   */
  fun listFlow(): Flow<List<Preset>> = appDb.presets().listFlow().map { presets ->
    presets.map { it.toDomainEntity(gson) }
  }

  /**
   * Orders the saved presets as [presetIds] lists them.
   */
  suspend fun move(presetIds: List<String>) {
    appDb.withTransaction {
      presetIds.forEachIndexed { sortOrder, id -> appDb.presets().setSortOrder(id, sortOrder) }
    }
  }

  /**
   * @return the names of all saved presets.
   */
  suspend fun names(): Set<String> = appDb.presets().list().mapTo(mutableSetOf()) { it.name }

  /**
   * Deletes the preset with given id and the devices that play it. No-op if such a preset doesn't exist.
   */
  suspend fun delete(id: String) {
    appDb.withTransaction {
      appDb.presets().deleteById(id)
      appDb.deviceTriggers().deleteByPreset(id)
    }
  }

  /**
   * @return the preset with given id. Returns `null` if the [Preset] with given id doesn't exist.
   */
  suspend fun get(id: String): Preset? {
    return appDb.presets()
      .getById(id)
      ?.toDomainEntity(gson)
  }

  /**
   * @return a [Flow] that emits the preset with given id, or `null` while no such preset exists.
   */
  fun getByIdFlow(id: String): Flow<Preset?> {
    return appDb.presets()
      .getByIdFlow(id)
      .map { it?.toDomainEntity(gson) }
  }

  /**
   * @return a [Flow] that emits the first preset with exactly the sounds, volumes and speeds of [mix].
   */
  fun getByMixFlow(mix: Mix): Flow<Preset?> {
    return appDb.presets()
      .getByMixJsonFlow(gson.toJson(mix.volumes), gson.toJson(mix.speeds))
      .map { it?.toDomainEntity(gson) }
  }

  /**
   * @return a [Preset] randomly picked from the saved presets that have sounds in the
   * [SoundLibrary], without the sounds that are not, or `null` if there is no such preset.
   */
  suspend fun getRandom(): Preset? {
    return appDb.presets()
      .list()
      .mapNotNull { soundLibrary.playable(it.toDomainEntity(gson)) }
      .randomOrNull()
  }

  /**
   * @return the preset that follows the [currentPreset] in the presets' order, or the first preset
   * after the last one. Returns `null` if the [currentPreset] is not saved.
   */
  suspend fun getNextPreset(currentPreset: Preset): Preset? {
    val presets = appDb.presets()
    val sortOrder = presets.getById(currentPreset.id)?.sortOrder ?: return null
    return (presets.getNext(sortOrder) ?: presets.getFirst())?.toDomainEntity(gson)
  }

  /**
   * @return the preset that precedes the [currentPreset] in the presets' order, or the last preset
   * before the first one. Returns `null` if the [currentPreset] is not saved.
   */
  suspend fun getPreviousPreset(currentPreset: Preset): Preset? {
    val presets = appDb.presets()
    val sortOrder = presets.getById(currentPreset.id)?.sortOrder ?: return null
    return (presets.getPrevious(sortOrder) ?: presets.getLast())?.toDomainEntity(gson)
  }

  /**
   * @return `true` if a preset with the given [name] already exists.
   */
  suspend fun existsByName(name: String): Boolean {
    return appDb.presets().countByName(name) > 0
  }

  /**
   * Decodes a preset from a self-contained URL generated using [writeAsUrl].
   *
   * @return the contained [Preset] if the URL is valid, or `null` [Preset] if the URL is invalid.
   */
  fun readFromUrl(url: String): Preset? {
    val uri = url.toUri()
    if (uri.getQueryParameter(URI_PARAM_VERSION) != URI_VERSION_1) {
      return null
    }

    val name = uri.getQueryParameter(URI_PARAM_NAME) ?: ""
    val soundStatesJson = uri.getQueryParameter(URI_PARAM_SOUND_STATES) ?: return null
    val soundSpeedsJson = uri.getQueryParameter(URI_PARAM_SOUND_SPEEDS)
    return try {
      val volumes: Map<String, Float?>? = gson.fromJson(soundStatesJson, Preset.GSON_TYPE_SOUND_STATES)
      val speeds: Map<String, Int?>? = soundSpeedsJson?.let { gson.fromJson(it, Preset.GSON_TYPE_SOUND_SPEEDS) }
      val soundStates =
        volumes?.mapValues { (_, volume) -> volume?.takeIf { it in 0F..1F } ?: return null } ?: return null
      val soundSpeeds = speeds.orEmpty().mapValues { (_, speed) -> speed ?: return null }
      Preset(name, soundStates.toSortedMap(), soundSpeeds.toSortedMap()).normalized()
    } catch (e: JsonParseException) {
      null
    }
  }

  /**
   * Encodes the preset to a self-contained URL.
   */
  fun writeAsUrl(preset: Preset): String {
    return Uri.Builder()
      .scheme(URI_SCHEME)
      .authority(URI_AUTHORITY_PRESET)
      .appendQueryParameter(URI_PARAM_VERSION, URI_VERSION_1)
      .appendQueryParameter(URI_PARAM_NAME, preset.name)
      .appendQueryParameter(URI_PARAM_SOUND_STATES, gson.toJson(preset.soundStates))
      .apply {
        if (preset.soundSpeeds.isNotEmpty()) {
          appendQueryParameter(
            URI_PARAM_SOUND_SPEEDS,
            gson.toJson(preset.soundSpeeds),
          )
        }
      }
      .build()
      .toString()
  }

  companion object {
    private const val URI_PARAM_VERSION = "v"
    private const val URI_PARAM_NAME = "n"
    private const val URI_PARAM_SOUND_STATES = "s"
    private const val URI_PARAM_SOUND_SPEEDS = "p"

    private const val URI_VERSION_1 = "1"

    const val URI_SCHEME = "hush"
    const val URI_AUTHORITY_PRESET = "preset"
  }
}
