package com.nordinary.hush.engine

import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import com.nordinary.hush.models.Mix
import com.nordinary.hush.models.SoundSpeed
import java.util.concurrent.ConcurrentHashMap
import kotlin.properties.Delegates.observable
import kotlin.time.Duration

/**
 * [SoundPlayerManager] is responsible for managing the state and lifecycle of [SoundPlayer]
 * instances for each and every sound. The class provides methods to set fade-in and fade-out
 * durations and adjust the volumes of all sound players. It also provides methods to play, stop and set volumes and
 * speeds of individual sounds, play presets, and pause, resume and stop all sounds.
 *
 * [SoundPlayerManager.State] enum represents playback states of the sound player manager. The
 * manager initialises in [SoundPlayerManager.State.STOPPED] state. There's no terminal state in
 * manager's lifecycle. [SoundPlayerManager.State.PAUSING] and [SoundPlayerManager.State.STOPPING]
 * are special states that the manager temporarily assumes to indicate that all sounds are either in
 * pausing or in stopping states.
 */
class SoundPlayerManager(
  private val soundPlayerFactory: SoundPlayer.Factory,
  private val audioFocusManager: AudioFocusManager,
  private val listener: Listener,
) : AudioFocusManager.Listener {

  private var fadeInDuration = Duration.ZERO
  private var fadeOutDuration = Duration.ZERO
  private var audioAttrs = DEFAULT_AUDIO_ATTRIBUTES
  private var volume = 1F
  private var shouldResumeOnFocusGain = false

  private val soundPlayers = ConcurrentHashMap<String, SoundPlayer>()
  private val soundPlayerVolumes = ConcurrentHashMap<String, Float>()
  private val soundPlayerSpeeds = ConcurrentHashMap<String, Int>()
  private val mutedSounds = ConcurrentHashMap.newKeySet<String>()

  var state by observable(State.STOPPED) { _, oldValue, newValue ->
    if (oldValue != newValue) listener.onSoundPlayerManagerStateChange(newValue)
  }
    private set

  init {
    audioFocusManager.setAudioAttributes(audioAttrs)
    audioFocusManager.setListener(this)
  }

  override fun onAudioFocusGained() {
    if (shouldResumeOnFocusGain) {
      shouldResumeOnFocusGain = false
      resume()
    }
  }

  override fun onAudioFocusLost(transient: Boolean) {
    when (state) {
      State.PLAYING -> {
        shouldResumeOnFocusGain = transient
        pausePlayers(true)
      }

      // The user or the sleep timer already ended the playback, so it doesn't come back.
      State.PAUSING -> pause(true)

      State.STOPPING -> stop(true)

      State.PAUSED, State.STOPPED -> Unit
    }
  }

  /**
   * Sets the duration for fading in sounds.
   */
  fun setFadeInDuration(duration: Duration) {
    fadeInDuration = duration
    soundPlayers.values.forEach { it.setFadeInDuration(duration) }
  }

  /**
   * Sets the duration for fading out sounds.
   */
  fun setFadeOutDuration(duration: Duration) {
    fadeOutDuration = duration
    soundPlayers.values.forEach { it.setFadeOutDuration(duration) }
  }

  /**
   * Updates the [AudioAttributes] that the sounds use for playback.
   */
  fun setAudioAttributes(attrs: AudioAttributes) {
    if (attrs == audioAttrs) {
      return
    }

    audioAttrs = attrs
    audioFocusManager.setAudioAttributes(attrs)
    soundPlayers.values.forEach { it.setAudioAttributes(attrs) }
  }

  /**
   * Sets a global multiplier used to scale individual volumes of all sounds.
   *
   * @param volume must be >= 0 and <= 1.
   * @throws IllegalArgumentException if the volume is not within the accepted range.
   */
  fun setVolume(volume: Float) {
    require(volume in 0F..1F) { "volume must be in range [0, 1]" }
    this.volume = volume
    soundPlayers.forEach { (soundId, player) -> player.setVolume(playerVolume(soundId)) }

    listener.onSoundPlayerManagerVolumeChange(volume)
  }

  /**
   * Sets the volume of a specific sound identified by the [soundId] parameter.
   *
   * @param volume must be >= 0 and <= 1.
   * @throws IllegalArgumentException if the volume is not within the accepted range.
   */
  fun setSoundVolume(soundId: String, volume: Float) {
    require(volume in 0F..1F) { "volume must be in range [0, 1]" }
    soundPlayerVolumes[soundId] = volume
    soundPlayers[soundId]?.setVolume(playerVolume(soundId))
    listener.onSoundVolumeChange(soundId, volume)
  }

  /**
   * Sets the speed of the sound identified by [soundId] in percent of its natural pace, normalised by
   * [SoundSpeed.normalize].
   */
  fun setSoundSpeed(soundId: String, percent: Int) {
    val speed = SoundSpeed.normalize(percent)
    soundPlayerSpeeds[soundId] = speed
    soundPlayers[soundId]?.setSpeed(speed / 100F)
    listener.onSoundSpeedChange(soundId, speed)
  }

  /**
   * Silences the sound identified by [soundId] while keeping its volume, or plays it at its volume
   * again. Playing a preset, stopping all sounds or stopping the sound itself unmutes it.
   */
  fun setSoundMuted(soundId: String, muted: Boolean) {
    val changed = if (muted) mutedSounds.add(soundId) else mutedSounds.remove(soundId)
    if (!changed) {
      return
    }

    soundPlayers[soundId]?.setVolume(playerVolume(soundId))
    listener.onMutedSoundsChange(mutedSounds.toSet())
  }

  /**
   * Plays the sound identified by the [soundId] parameter, at [DEFAULT_SOUND_VOLUME] unless it has
   * a volume already. It also resumes all sounds if the [SoundPlayerManager] is in the
   * [State.PAUSED]. It ignores sounds that don't exist.
   */
  fun playSound(soundId: String) {
    if (!soundPlayerVolumes.containsKey(soundId)) setSoundVolume(soundId, DEFAULT_SOUND_VOLUME)
    if (!initSoundPlayer(soundId)) {
      Log.w(LOG_TAG, "playSound: ignoring unknown sound $soundId")
      return
    }

    val player = soundPlayers.getValue(soundId)
    listener.onSoundStateChange(soundId, player.state)
    if (!audioFocusManager.hasFocus || state == State.PAUSING || state == State.PAUSED) {
      resume()
    } else {
      player.play()
    }
  }

  /**
   * Stops the sound identified by the [soundId] parameter.
   */
  fun stopSound(soundId: String) {
    soundPlayers[soundId]?.stop(false)
  }

  /**
   * Stops all sounds immediately or with a fade-out effect.
   *
   * @param immediate whether the stop should be immediate or if the sounds should perform a
   * fade-out effect before stopping.
   */
  fun stop(immediate: Boolean) {
    shouldResumeOnFocusGain = false
    unmuteAll()
    soundPlayers.values.forEach { it.stop(immediate) }
  }

  /**
   * Pauses all sounds immediately or with a fade-out effect.
   *
   * @param immediate whether the pause should be immediate or if the sounds should perform a
   * fade-out effect before pausing.
   */
  fun pause(immediate: Boolean) {
    shouldResumeOnFocusGain = false
    pausePlayers(immediate)
    abandonUnusedFocus()
  }

  private fun pausePlayers(immediate: Boolean) {
    val isManagerStopping = this.state == State.STOPPING
    soundPlayers.values.forEach { player ->
      // When the manager is stopping, every sound pauses. Otherwise the sounds that are stopping keep stopping.
      if (player.state != SoundPlayer.State.STOPPING || isManagerStopping) {
        player.pause(immediate)
      }
    }
  }

  /**
   * Resumes all sounds that are in [SoundPlayer.State.PAUSED]. It does nothing without sounds.
   */
  fun resume() {
    if (soundPlayers.isEmpty()) {
      return
    }

    if (audioFocusManager.hasFocus) {
      soundPlayers.values.forEach { it.play() }
    } else {
      shouldResumeOnFocusGain = true
      audioFocusManager.requestFocus()
      reconcileState()
    }
  }

  /**
   * Plays the sounds of [mix] at its volumes and speeds, stopping the ones that are not in it. Sounds
   * without a speed in [mix] play at [SoundSpeed.DEFAULT]. It ignores sounds that don't exist.
   */
  fun playPreset(mix: Mix) {
    val soundStates = mix.volumes
    // start needed sounds before stopping the not-needed ones. Because it is possible that all
    // sounds need to be stopped before any sound in preset is started. It will cause manager to go
    // into stopping state unnecessarily.
    val soundsToStop = soundPlayers.keys.subtract(soundStates.keys)
    unmuteAll()
    soundStates.forEach { (soundId, volume) ->
      if (!initSoundPlayer(soundId)) {
        Log.w(LOG_TAG, "playPreset: ignoring unknown sound $soundId")
        return@forEach
      }

      setSoundVolume(soundId, volume)
      setSoundSpeed(soundId, mix.speeds[soundId] ?: SoundSpeed.DEFAULT)
      if (soundPlayers[soundId]?.state != SoundPlayer.State.PLAYING) {
        playSound(soundId)
      }
    }

    soundsToStop.forEach(this::stopSound)
  }

  /**
   * @return the currently active (buffering, playing, pausing or paused) sounds with their volumes
   * and speeds.
   */
  fun getCurrentMix(): Mix {
    val active = soundPlayers.filterValues {
      state == State.STOPPING ||
        (it.state != SoundPlayer.State.STOPPING && it.state != SoundPlayer.State.STOPPED)
    }.keys

    return Mix(
      volumes = active.associateWith { soundPlayerVolumes[it] ?: 1F }.toSortedMap(),
      speeds = SoundSpeed.forSounds(soundPlayerSpeeds, active),
    )
  }

  /**
   * Ensures that a sound player in a non-terminal state exists for [soundId].
   *
   * @return `false` if the sound doesn't exist.
   */
  private fun initSoundPlayer(soundId: String): Boolean {
    if (soundPlayers.containsKey(soundId) && soundPlayers[soundId]?.state != SoundPlayer.State.STOPPED) {
      return true
    }

    val player = soundPlayerFactory.buildPlayer(soundId) ?: return false
    soundPlayers[soundId] = player.also { p ->
      p.setFadeInDuration(fadeInDuration)
      p.setFadeOutDuration(fadeOutDuration)
      p.setAudioAttributes(audioAttrs)
      p.setVolume(playerVolume(soundId))
      p.setSpeed((soundPlayerSpeeds[soundId] ?: SoundSpeed.DEFAULT) / 100F)
      p.setStateChangeListener { onSoundPlayerStateChange(soundId, it) }
    }
    return true
  }

  private fun onSoundPlayerStateChange(soundId: String, state: SoundPlayer.State) {
    Log.d(LOG_TAG, "onSoundPlayerStateChange: $soundId=$state")
    if (state == SoundPlayer.State.STOPPED) {
      soundPlayers.remove(soundId)
      setSoundMuted(soundId, false)
    }

    reconcileState()
    abandonUnusedFocus()
    listener.onSoundStateChange(soundId, state)
  }

  /**
   * Lets other apps play at their full volume unless the sounds play or wait for the focus to come back.
   */
  private fun abandonUnusedFocus() {
    if (state == State.STOPPED || (state == State.PAUSED && !shouldResumeOnFocusGain)) {
      audioFocusManager.abandonFocus()
    }
  }

  private fun playerVolume(soundId: String): Float {
    return if (soundId in mutedSounds) 0F else volume * (soundPlayerVolumes[soundId] ?: 1F)
  }

  private fun unmuteAll() {
    if (mutedSounds.isEmpty()) {
      return
    }

    val muted = mutedSounds.toList()
    mutedSounds.clear()
    muted.forEach { soundPlayers[it]?.setVolume(playerVolume(it)) }
    listener.onMutedSoundsChange(emptySet())
  }

  private fun reconcileState() {
    val soundPlayerStates = soundPlayers.values.map { it.state }
    state = when {
      soundPlayerStates.isEmpty() -> State.STOPPED

      soundPlayerStates.all { it == SoundPlayer.State.STOPPING } -> State.STOPPING

      soundPlayerStates.all { it == SoundPlayer.State.PAUSED } -> State.PAUSED

      // some players may be stopping during the pause transition.
      soundPlayerStates.all {
        it == SoundPlayer.State.PAUSING || it == SoundPlayer.State.PAUSED ||
          it == SoundPlayer.State.STOPPING
      } -> State.PAUSING

      else -> State.PLAYING
    }
  }

  companion object {
    private const val LOG_TAG = "SoundPlayerManager"

    /**
     * Volume of a sound that starts playing without a volume of its own.
     */
    const val DEFAULT_SOUND_VOLUME = 0.5F

    /**
     * Audio attributes that the [SoundPlayerManager] should use to perform its playback on the
     * music audio stream.
     */
    val DEFAULT_AUDIO_ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
      .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
      .setUsage(C.USAGE_MEDIA)
      .setAllowedCapturePolicy(C.ALLOW_CAPTURE_BY_SYSTEM)
      .build()

    /**
     * Audio attributes that the [SoundPlayerManager] should use to perform its playback on the
     * alarm audio stream.
     */
    val ALARM_AUDIO_ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
      .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
      .setUsage(C.USAGE_ALARM)
      .setAllowedCapturePolicy(C.ALLOW_CAPTURE_BY_SYSTEM)
      .build()
  }

  /**
   * Represents the current playback state of the [SoundPlayerManager].
   */
  enum class State {
    /**
     * At least one sound in the manager is currently in buffering or playing state.
     */
    PLAYING,

    /**
     * All sounds in the manager are currently in pausing state.
     */
    PAUSING,

    /**
     * All sounds in the manager are currently in paused state.
     */
    PAUSED,

    /**
     * All sounds in the manager are currently in stopping state.
     */
    STOPPING,

    /**
     * All sounds in the manager are currently in stopped state.
     */
    STOPPED,
  }

  /**
   * A listener interface for observing changes in the playback state of a [SoundPlayerManager] and
   * the playback state, volume and speed of the [SoundPlayer]s it manages.
   */
  interface Listener {

    /**
     * Invoked when the playback state of the sound player manager changes
     */
    fun onSoundPlayerManagerStateChange(state: State)

    /**
     * Invoked when the volume of the sound player manager changes.
     */
    fun onSoundPlayerManagerVolumeChange(volume: Float)

    /**
     * Invoked when the state of a sound player changes.
     */
    fun onSoundStateChange(soundId: String, state: SoundPlayer.State)

    /**
     * Invoked when the volume of a sound player changes.
     */
    fun onSoundVolumeChange(soundId: String, volume: Float)

    /**
     * Invoked when the speed of a sound player changes, in percent of its natural pace.
     */
    fun onSoundSpeedChange(soundId: String, speed: Int)

    /**
     * Invoked when sounds are muted or unmuted, with the ids of all muted sounds.
     */
    fun onMutedSoundsChange(soundIds: Set<String>)
  }
}
