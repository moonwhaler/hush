package com.nordinary.hush.ui.presets

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nordinary.hush.R
import com.nordinary.hush.engine.SoundPlayerManager
import com.nordinary.hush.models.Preset
import com.nordinary.hush.models.SoundInfo
import com.nordinary.hush.repository.DeviceTriggerRepository
import com.nordinary.hush.repository.PresetRepository
import com.nordinary.hush.repository.PresetShortcuts
import com.nordinary.hush.repository.SoundRepository
import com.nordinary.hush.service.SoundPlaybackService
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.SortedMap
import javax.inject.Inject

@HiltViewModel
class PresetsViewModel @Inject constructor(
  @ApplicationContext private val context: Context,
  soundRepository: SoundRepository,
  deviceTriggers: DeviceTriggerRepository,
  private val presetRepository: PresetRepository,
  private val shortcuts: PresetShortcuts,
  private val controller: SoundPlaybackService.Controller,
) : ViewModel() {

  /**
   * The saved presets in their order, or null until they load.
   */
  val presets: StateFlow<List<PresetItem>?> = combine(
    presetRepository.listFlow(),
    soundRepository.listInfo(),
    deviceTriggers.listFlow(),
  ) { presets, library, triggers ->
    val sounds = library.associateBy { it.id }
    val devices = triggers.groupBy({ it.presetId }, { it.name })
    presets.map { preset ->
      PresetItem(preset, preset.soundStates.keys.mapNotNull(sounds::get), devices[preset.id].orEmpty())
    }
  }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

  val activePresetId: StateFlow<String?> = controller.getCurrentPreset().map { it?.id }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

  val state: StateFlow<SoundPlayerManager.State> = controller.getState()
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), SoundPlayerManager.State.STOPPED)

  val appShortcutIds: StateFlow<Set<String>> = shortcuts.appShortcutIds

  private val mix: StateFlow<SortedMap<String, Float>> = controller.getCurrentMix()
    .stateIn(viewModelScope, SharingStarted.Eagerly, sortedMapOf())

  private val _messages = Channel<String>(Channel.BUFFERED)
  val messages = _messages.receiveAsFlow()

  init {
    viewModelScope.launch { shortcuts.refresh() }
  }

  /**
   * Replaces the playing mix with [preset].
   *
   * @return the replaced mix under the id of the preset it belonged to, for [restore], or null when nothing else was
   * playing.
   */
  fun play(preset: Preset): Preset? {
    val replaced = mix.value.takeIf { it.isNotEmpty() && it != preset.soundStates }?.let { previous ->
      activePresetId.value?.let { Preset(it, "", previous) } ?: Preset("", previous)
    }
    controller.playPreset(preset)
    return replaced
  }

  fun restore(replaced: Preset) = controller.playPreset(replaced)

  fun stop() = controller.stop()

  fun resume() = controller.resume()

  fun move(presetIds: List<String>) = viewModelScope.launch { presetRepository.move(presetIds) }

  suspend fun presetNames(): Set<String> = presetRepository.names()

  fun rename(preset: Preset, name: String) = viewModelScope.launch {
    val renamed = preset.copy(name = name)
    presetRepository.save(renamed)
    shortcuts.rename(renamed)
  }

  /**
   * Saves a copy of [preset] under the first free name of "<name> copy", "<name> copy 2" and so on.
   */
  fun duplicate(preset: Preset) = viewModelScope.launch {
    val names = presetRepository.names()
    val base = context.getString(R.string.preset_copy_name, preset.name)
    val name = generateSequence(1) { it + 1 }
      .map { if (it == 1) base else "$base $it" }
      .first { it !in names }

    presetRepository.save(Preset(name, preset.soundStates))
  }

  suspend fun hasShortcuts(preset: Preset): Boolean = shortcuts.hasShortcuts(preset.id)

  fun delete(preset: Preset) = viewModelScope.launch {
    if (activePresetId.value == preset.id) controller.stop()
    presetRepository.delete(preset.id)
    shortcuts.remove(listOf(preset.id))
    _messages.send(context.getString(R.string.preset_deleted_named, preset.name))
  }

  fun shareUrl(preset: Preset): String = presetRepository.writeAsUrl(preset)

  fun addAppShortcut(preset: Preset) = viewModelScope.launch {
    shortcuts.addAppShortcut(preset)
    _messages.send(context.getString(R.string.app_shortcut_created))
  }

  fun removeAppShortcut(preset: Preset) = viewModelScope.launch {
    shortcuts.removeAppShortcut(preset.id)
    _messages.send(context.getString(R.string.app_shortcut_removed))
  }

  fun pin(preset: Preset) {
    if (!shortcuts.pin(preset)) {
      viewModelScope.launch {
        _messages.send(context.getString(R.string.pinned_shortcut_creation_failed))
      }
    }
  }

  /**
   * A saved preset with the library's info on its sounds and the names of the devices that play it on connect;
   * sounds missing from the library are left out.
   */
  data class PresetItem(val preset: Preset, val sounds: List<SoundInfo>, val devices: List<String>)

  private companion object {
    const val STOP_TIMEOUT_MILLIS = 5000L
  }
}
