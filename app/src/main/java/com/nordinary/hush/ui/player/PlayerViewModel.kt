package com.nordinary.hush.ui.player

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nordinary.hush.R
import com.nordinary.hush.engine.SoundPlayer
import com.nordinary.hush.engine.SoundPlayerManager
import com.nordinary.hush.engine.isActive
import com.nordinary.hush.models.Mix
import com.nordinary.hush.models.Preset
import com.nordinary.hush.models.SoundInfo
import com.nordinary.hush.models.SoundSpeed
import com.nordinary.hush.repository.PresetRepository
import com.nordinary.hush.repository.SettingsRepository
import com.nordinary.hush.repository.SoundRepository
import com.nordinary.hush.service.SoundPlaybackService
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.max
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

@HiltViewModel
class PlayerViewModel @Inject constructor(
  @ApplicationContext private val context: Context,
  soundRepository: SoundRepository,
  private val settings: SettingsRepository,
  private val presetRepository: PresetRepository,
  private val controller: SoundPlaybackService.Controller,
  private val savedState: SavedStateHandle,
) : ViewModel() {

  val isSheetOpen: StateFlow<Boolean> = savedState.getStateFlow(KEY_SHEET_OPEN, false)

  val state: StateFlow<SoundPlayerManager.State> = controller.getState()
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), SoundPlayerManager.State.STOPPED)

  val volume: StateFlow<Float> = controller.getVolume()
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), 1F)

  /**
   * The saved preset the playing mix belongs to, or null; see [SoundPlaybackService.Controller.getCurrentPreset].
   */
  val preset: StateFlow<Preset?> = controller.getCurrentPreset()
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

  /**
   * Whether the playing mix differs from [preset].
   */
  val changed: StateFlow<Boolean> = controller.isPresetChanged()
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), false)

  val stopAtMillis: StateFlow<Long?> = controller.getStopScheduleMillis()
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

  val stopStartMillis: StateFlow<Long?> = controller.getStopScheduleStartMillis()
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

  /**
   * Whether a sleep timer was ever set with the dial's ring.
   */
  val timerRingUsed: StateFlow<Boolean> = settings.timerRingUsedFlow()
    .stateIn(viewModelScope, SharingStarted.Eagerly, settings.isTimerRingUsed())

  private val library: StateFlow<List<SoundInfo>> = soundRepository.listInfo()
    .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

  private val favourites: StateFlow<Set<String>> = settings.favouriteSoundsFlow()
    .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

  val sounds: StateFlow<List<PlayingSound>> = combine(
    library,
    controller.getSoundStates(),
    controller.getSoundVolumes(),
    controller.getSoundSpeeds(),
    controller.getMutedSounds(),
  ) { library, states, volumes, speeds, muted ->
    library
      .filter { states[it.id].isActive() }
      .map {
        PlayingSound(
          info = it,
          state = states.getValue(it.id),
          volume = volumes[it.id] ?: 1F,
          speed = speeds[it.id] ?: SoundSpeed.DEFAULT,
          muted = it.id in muted,
        )
      }
  }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyList())

  private val _messages = Channel<String>(Channel.BUFFERED)
  val messages = _messages.receiveAsFlow()

  fun openSheet() {
    savedState[KEY_SHEET_OPEN] = true
  }

  fun closeSheet() {
    savedState[KEY_SHEET_OPEN] = false
  }

  /**
   * Plays [preset] and opens the sheet to change its mix, if any of its sounds can play.
   */
  fun edit(preset: Preset) {
    if (controller.playPreset(preset)) openSheet()
  }

  /**
   * Saves the playing mix to [preset]. The preset keeps its sounds that are not in the library, such as sounds of a
   * pack that is not installed, since they cannot play and so cannot be part of the mix.
   */
  fun saveChanges() = viewModelScope.launch {
    val preset = preset.value ?: return@launch
    val mix = currentMix()
    if (mix.volumes.isEmpty()) return@launch

    val libraryIds = library.value.mapTo(HashSet()) { it.id }
    val unavailable = preset.soundStates.filterKeys { it !in libraryIds }
    val unavailableSpeeds = preset.soundSpeeds.filterKeys { it !in libraryIds }
    presetRepository.save(
      preset.copy(
        soundStates = (unavailable + mix.volumes).toSortedMap(),
        soundSpeeds = (unavailableSpeeds + mix.speeds).toSortedMap(),
      ),
    )
    _messages.send(context.getString(R.string.preset_changes_saved, preset.name))
  }

  /**
   * Plays [preset]'s saved mix again.
   */
  fun revert() {
    preset.value?.let(controller::playPreset)
  }

  fun togglePlayback() {
    if (state.value == SoundPlayerManager.State.PLAYING) controller.pause() else controller.resume()
  }

  fun stop() = controller.stop()

  fun setVolume(volume: Float) = controller.setVolume(volume)

  fun setSoundVolume(soundId: String, volume: Float) = controller.setSoundVolume(soundId, volume)

  fun setSoundSpeed(soundId: String, percent: Int) = controller.setSoundSpeed(soundId, percent)

  fun setSoundMuted(soundId: String, muted: Boolean) = controller.setSoundMuted(soundId, muted)

  fun remove(soundId: String) = controller.stopSound(soundId)

  /**
   * Replaces the mix with two to four random sounds at random volumes, picked from the favourites when there are at
   * least two, else from the whole library.
   */
  fun playRandomMix() {
    val ids = library.value.map { it.id }
    val favouriteIds = ids.filter { it in favourites.value }
    val pool = if (favouriteIds.size >= 2) favouriteIds else ids
    if (pool.isEmpty()) return

    val mix = pool.shuffled()
      .take(Random.nextInt(2, 5))
      .associateWith { (Random.nextInt(7, 18) * 5) / 100F }
      .toSortedMap()

    controller.playPreset(Preset("", mix))
  }

  fun scheduleStop(after: Duration) = controller.scheduleStop(after.inWholeMilliseconds)

  /**
   * Stops playback [minutes] from now, as set on the dial's ring, or turns the sleep timer off at 0.
   */
  fun setStopOnRing(minutes: Int) {
    if (minutes == 0) {
      clearStop()
    } else {
      scheduleStop(minutes.minutes)
      settings.setTimerRingUsed()
    }
  }

  fun extendStop(by: Duration) {
    val remaining = max((stopAtMillis.value ?: 0L) - System.currentTimeMillis(), 0L)
    controller.scheduleStop(remaining + by.inWholeMilliseconds, extend = true)
  }

  fun clearStop() = controller.clearStopSchedule()

  suspend fun presetNames(): Set<String> = presetRepository.names()

  /**
   * Saves the playing mix as a new preset named [name], which the mix then belongs to.
   */
  fun saveAsPreset(name: String) = viewModelScope.launch {
    if (currentMix().volumes.isEmpty()) return@launch

    controller.saveCurrentPreset(name)
    _messages.send(context.getString(R.string.preset_saved_as, name))
  }

  private fun currentMix(): Mix {
    val sounds = sounds.value
    return Mix(
      volumes = sounds.associate { it.info.id to it.volume }.toSortedMap(),
      speeds = sounds.filter { it.speed != SoundSpeed.DEFAULT }.associate { it.info.id to it.speed }.toSortedMap(),
    )
  }

  data class PlayingSound(
    val info: SoundInfo,
    val state: SoundPlayer.State,
    val volume: Float,
    val speed: Int,
    val muted: Boolean,
  )

  companion object {
    val TIMER_EXTENSION = 5.minutes
    private const val STOP_TIMEOUT_MILLIS = 5000L
    private const val KEY_SHEET_OPEN = "sheetOpen"
  }
}
