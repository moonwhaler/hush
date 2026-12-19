package com.nordinary.hush.ui.sounds

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nordinary.hush.R
import com.nordinary.hush.engine.SoundLibrary
import com.nordinary.hush.engine.SoundPlayer
import com.nordinary.hush.models.SoundGroup
import com.nordinary.hush.models.SoundInfo
import com.nordinary.hush.models.getString
import com.nordinary.hush.repository.PresetSoundRemover
import com.nordinary.hush.repository.SettingsRepository
import com.nordinary.hush.repository.SoundRepository
import com.nordinary.hush.repository.UserSoundRepository
import com.nordinary.hush.repository.UserSoundSource
import com.nordinary.hush.service.SoundPlaybackService
import com.nordinary.hush.ui.nav.EditorRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID
import javax.inject.Inject

@HiltViewModel
class SoundsViewModel @Inject constructor(
  @ApplicationContext private val context: Context,
  soundRepository: SoundRepository,
  private val settings: SettingsRepository,
  private val userSoundRepository: UserSoundRepository,
  private val presetSoundRemover: PresetSoundRemover,
  private val playbackController: SoundPlaybackService.Controller,
) : ViewModel() {

  val query = MutableStateFlow("")
  val source = MutableStateFlow(SourceFilter.ALL)

  private val _searchOpen = MutableStateFlow(false)
  val searchOpen: StateFlow<Boolean> = _searchOpen

  val soundStates: StateFlow<Map<String, SoundPlayer.State>> = playbackController.getSoundStates()
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyMap())

  val soundVolumes: StateFlow<Map<String, Float>> = playbackController.getSoundVolumes()
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyMap())

  val soundSpeeds: StateFlow<Map<String, Int>> = playbackController.getSoundSpeeds()
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyMap())

  val isHintDismissed: StateFlow<Boolean> = settings.isSoundsHintDismissedFlow()
    .stateIn(viewModelScope, SharingStarted.Eagerly, true)

  val favourites: StateFlow<Set<String>> = settings.favouriteSoundsFlow()
    .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

  private val library = combine(
    soundRepository.listInfo(),
    settings.favouriteSoundsFlow(),
    settings.collapsedGroupsFlow(),
  ) { sounds, favourites, collapsed -> Triple(sounds, favourites, collapsed) }

  /**
   * The sounds the user recorded, imported or found on Freesound, by where they come from.
   */
  val userSounds: StateFlow<Map<UserSoundSource, List<SoundInfo>>> =
    combine(soundRepository.listInfo(), userSoundRepository.idsBySource()) { sounds, idsBySource ->
      idsBySource.mapValues { (_, ids) -> sounds.filter { it.id in ids } }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

  val sections: StateFlow<List<Section>?> = combine(library, query, source) { (sounds, favourites, collapsed), q, s ->
    buildSections(sounds, favourites, collapsed, q.trim(), s)
  }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

  private val _messages = Channel<Int>(Channel.BUFFERED)
  val messages = _messages.receiveAsFlow()

  fun toggle(sound: SoundInfo) {
    val state = soundStates.value[sound.id]
    if (state == null || state == SoundPlayer.State.STOPPED || state == SoundPlayer.State.STOPPING) {
      playbackController.playSound(sound.id)
    } else {
      playbackController.stopSound(sound.id)
    }
  }

  fun setVolume(soundId: String, volume: Float) = playbackController.setSoundVolume(soundId, volume)

  fun setSpeed(soundId: String, percent: Int) = playbackController.setSoundSpeed(soundId, percent)

  fun setFavourite(soundId: String, favourite: Boolean) = settings.setFavourite(soundId, favourite)

  fun setCollapsed(key: String, collapsed: Boolean) = settings.setGroupsCollapsed(listOf(key), collapsed)

  /**
   * Collapses every shown section, or expands them all when every one is collapsed.
   */
  fun toggleAllCollapsed() {
    val shown = sections.value.orEmpty()
    settings.setGroupsCollapsed(shown.map { it.key }, collapsed = !shown.all { it.collapsed })
  }

  fun dismissHint() = settings.dismissSoundsHint()

  fun openSearch() {
    _searchOpen.value = true
  }

  /**
   * Closes the search and shows all sounds again.
   */
  fun closeSearch() {
    _searchOpen.value = false
    query.value = ""
    source.value = SourceFilter.ALL
  }

  suspend fun presetsUsing(soundId: String): List<String> {
    return presetSoundRemover.presetsUsing(setOf(soundId)).map { it.name }
  }

  /**
   * Stops the user sound with [soundId] and returns the editor route for its loop, or null if the sound is gone.
   */
  suspend fun editRoute(soundId: String): EditorRoute? {
    val sound = userSoundRepository.get(soundId) ?: return null
    playbackController.stopSound(soundId)
    val original = userSoundRepository.originalFile(sound)
    val sourceUri = Uri.fromFile(original ?: userSoundRepository.file(sound)).toString()
    val loopStart = original?.let { sound.loopStartSeconds } ?: 0.0
    return EditorRoute.forSound(UUID.randomUUID().toString(), sound, sourceUri, loopStart)
  }

  fun delete(soundId: String) = viewModelScope.launch {
    playbackController.stopSound(soundId)
    userSoundRepository.delete(soundId)
    _messages.send(R.string.user_sound_deleted)
  }

  private fun buildSections(
    sounds: List<SoundInfo>,
    favourites: Set<String>,
    collapsed: Set<String>,
    query: String,
    source: SourceFilter,
  ): List<Section> {
    val locale = Locale.getDefault()
    val visible = sounds.filter { sound ->
      source.matches(sound) &&
        (query.isEmpty() || searchText(sound).lowercase(locale).contains(query.lowercase(locale)))
    }

    val favouriteSounds = visible.filter { it.id in favourites }
    // A query shows its matches in every group, collapsed or not.
    val isCollapsed = { key: String -> query.isEmpty() && key in collapsed }
    val favouriteSection = Section(FAVOURITES_KEY, R.string.favourites, favouriteSounds, isCollapsed(FAVOURITES_KEY))
    val groups = visible.groupBy { it.group }
    val groupSections = GROUP_ORDER.mapNotNull { group ->
      groups[group]?.let { Section(group.name, group.titleRes, it, isCollapsed(group.name)) }
    }

    return if (favouriteSounds.isEmpty()) groupSections else listOf(favouriteSection) + groupSections
  }

  private fun searchText(sound: SoundInfo): String {
    return listOfNotNull(context.getString(sound.name), sound.pack?.let { context.getString(it) })
      .plus(sound.credits.flatMap { listOf(it.title, it.author) })
      .joinToString(" ")
  }

  data class Section(val key: String, val title: Int, val sounds: List<SoundInfo>, val collapsed: Boolean)

  enum class SourceFilter(val label: Int) {
    ALL(R.string.source_all),
    BUILT_IN(R.string.source_built_in),
    PACKS(R.string.source_packs),
    MINE(R.string.source_mine),
    ;

    fun matches(sound: SoundInfo): Boolean = when (this) {
      ALL -> true
      BUILT_IN -> sound.pack == null && !sound.id.startsWith(SoundLibrary.USER_ID_PREFIX)
      PACKS -> sound.pack != null
      MINE -> sound.id.startsWith(SoundLibrary.USER_ID_PREFIX)
    }
  }

  companion object {
    const val FAVOURITES_KEY = "FAVOURITES"
    private const val STOP_TIMEOUT_MILLIS = 5000L
    private val GROUP_ORDER = listOf(
      SoundGroup.NOISE,
      SoundGroup.WATER,
      SoundGroup.NATURE,
      SoundGroup.PLACES,
      SoundGroup.HOME,
      SoundGroup.USER,
    )
  }
}
