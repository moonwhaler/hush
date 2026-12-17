package com.nordinary.hush.engine

import android.util.Log
import com.nordinary.hush.models.Preset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn

/**
 * All sounds that Hush can play: the user's sounds from [userEntries], [SoundCatalog], and the
 * sounds of installed packs from [packEntries]. A source that fails contributes no sounds.
 */
class SoundLibrary(
  userEntries: Flow<List<SoundCatalog.Entry>>,
  packEntries: Flow<List<SoundCatalog.Entry>>,
  scope: CoroutineScope,
) {

  /**
   * The library's entries, or `null` until the user's sounds and the packs are loaded.
   */
  val entries: StateFlow<List<SoundCatalog.Entry>?> =
    combine(userEntries.orEmptyOnError("user sounds"), packEntries.orEmptyOnError("packs")) { user, packs ->
      user + SoundCatalog.entries + packs
    }.stateIn(scope, SharingStarted.Eagerly, null)

  /**
   * Waits until the user's sounds and the packs are loaded and returns the library's entries.
   */
  suspend fun snapshot(): List<SoundCatalog.Entry> = entries.filterNotNull().first()

  suspend fun find(soundId: String): SoundCatalog.Entry? {
    return SoundCatalog.find(soundId) ?: snapshot().firstOrNull { it.info.id == soundId }
  }

  /**
   * @return [preset] without the sounds that are not in the library, or `null` if none remain.
   */
  suspend fun playable(preset: Preset): Preset? {
    val ids = snapshot().mapTo(HashSet()) { it.info.id }
    return preset.withSounds { it in ids }
  }

  /**
   * Returns `false` for a sound that is not in the library. Before the library is loaded, it returns
   * `true` for every user sound and pack sound id.
   */
  fun mayPlay(soundId: String): Boolean {
    if (SoundCatalog.find(soundId) != null) return true
    val loaded = entries.value ?: return soundId.startsWith(USER_ID_PREFIX) || soundId.startsWith(PACK_ID_PREFIX)
    return loaded.any { it.info.id == soundId }
  }

  /**
   * @return [preset] without the sounds that [mayPlay] rejects, or `null` if none remain.
   */
  fun mayPlay(preset: Preset): Preset? = preset.withSounds(::mayPlay)

  private fun Flow<List<SoundCatalog.Entry>>.orEmptyOnError(name: String) = catch { e ->
    Log.w(LOG_TAG, "failed to load $name", e)
    emit(emptyList())
  }

  private fun Preset.withSounds(predicate: (String) -> Boolean): Preset? {
    val kept = soundStates.filterKeys(predicate)
    if (kept.isEmpty()) return null
    return copy(soundStates = kept.toSortedMap(), soundSpeeds = soundSpeeds.filterKeys(predicate).toSortedMap())
  }

  companion object {
    /**
     * The prefix of the ids of the user's sounds.
     */
    const val USER_ID_PREFIX = "user."

    /**
     * The prefix of the ids of sounds from packs.
     */
    const val PACK_ID_PREFIX = "pack."

    private const val LOG_TAG = "SoundLibrary"
  }
}
