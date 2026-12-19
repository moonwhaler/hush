package com.nordinary.hush.service

import android.app.BackgroundServiceStartNotAllowedException
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.content.getSystemService
import androidx.core.os.postDelayed
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.AudioAttributes
import com.nordinary.hush.activity.MainActivity
import com.nordinary.hush.engine.AudioFocusManager
import com.nordinary.hush.engine.MixerSoundPlayer
import com.nordinary.hush.engine.SoundLibrary
import com.nordinary.hush.engine.SoundPlaybackMediaSession
import com.nordinary.hush.engine.SoundPlaybackNotificationManager
import com.nordinary.hush.engine.SoundPlayer
import com.nordinary.hush.engine.SoundPlayerManager
import com.nordinary.hush.engine.mixer.AudioMixer
import com.nordinary.hush.engine.mixer.AudioTrackSink
import com.nordinary.hush.engine.source.recorded.OpusClipLoader
import com.nordinary.hush.ext.bindServiceCallbackFlow
import com.nordinary.hush.ext.defaultPreferences
import com.nordinary.hush.ext.getSerializableCompat
import com.nordinary.hush.ext.keyFlow
import com.nordinary.hush.models.Mix
import com.nordinary.hush.models.Preset
import com.nordinary.hush.models.SoundSpeed
import com.nordinary.hush.repository.PresetRepository
import com.nordinary.hush.repository.SettingsRepository
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes

@AndroidEntryPoint
class SoundPlaybackService : LifecycleService(), SoundPlayerManager.Listener {

  @set:Inject
  internal lateinit var presetRepository: PresetRepository

  @set:Inject
  internal lateinit var settingsRepository: SettingsRepository

  @set:Inject
  internal lateinit var soundLibrary: SoundLibrary

  private val handler = Handler(Looper.getMainLooper())
  private val prefs by lazy { defaultPreferences() }
  private val soundPlayerStates = mutableMapOf<String, SoundPlayer.State>()
  private val soundPlayerVolumes = mutableMapOf<String, Float>()
  private val soundPlayerSpeeds = mutableMapOf<String, Int>()

  private val soundPlayerManagerStateFlow = MutableStateFlow(SoundPlayerManager.State.STOPPED)
  private val soundPlayerManagerVolumeFlow = MutableStateFlow(1F)
  private val soundPlayerStatesFlow = MutableStateFlow(soundPlayerStates.toMap())
  private val soundPlayerVolumesFlow = MutableStateFlow(soundPlayerVolumes.toMap())
  private val soundPlayerSpeedsFlow = MutableStateFlow(soundPlayerSpeeds.toMap())
  private val mutedSoundsFlow = MutableStateFlow(emptySet<String>())
  private val currentMixFlow = MutableStateFlow(Mix())
  private val originIdFlow = MutableStateFlow<String?>(null)
  private val playingPresetFlow = combine(currentMixFlow, originIdFlow, ::Pair)
    .flatMapLatest { (mix, originId) ->
      combine(
        originId?.let(presetRepository::getByIdFlow) ?: flowOf(null),
        presetRepository.getByMixFlow(mix),
        soundLibrary.entries,
      ) { origin, match, _ -> resolvePlayingPreset(mix, origin, match) }
    }
    .stateIn(lifecycleScope, SharingStarted.WhileSubscribed(), null)

  private val serviceBinder = Binder(
    soundPlayerManagerStateFlow = soundPlayerManagerStateFlow,
    soundPlayerManagerVolumeFlow = soundPlayerManagerVolumeFlow,
    soundPlayerStatesFlow = soundPlayerStatesFlow,
    soundPlayerVolumesFlow = soundPlayerVolumesFlow,
    soundPlayerSpeedsFlow = soundPlayerSpeedsFlow,
    mutedSoundsFlow = mutedSoundsFlow,
    currentMixFlow = currentMixFlow,
    playingPresetFlow = playingPresetFlow,
  )

  private val mainActivityPi: PendingIntent by lazy {
    val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    PendingIntent.getActivity(this, 0x28, Intent(this, MainActivity::class.java), piFlags)
  }

  private val mediaSession: SoundPlaybackMediaSession by lazy {
    SoundPlaybackMediaSession(this, mainActivityPi)
  }

  private val notificationManager: SoundPlaybackNotificationManager by lazy {
    SoundPlaybackNotificationManager(
      service = this,
      mediaSession = mediaSession.session,
      contentPi = mainActivityPi,
      resumePi = buildResumeActionPendingIntent(this),
      pausePi = buildPauseActionPendingIntent(this),
      stopPi = buildStopActionPendingIntent(this),
      skipToNextPresetPi = buildSkipToNextPresetActionPendingIntent(this),
      skipToPrevPresetPi = buildSkipToPrevPresetActionPendingIntent(this),
    )
  }

  private val audioMixer: AudioMixer by lazy {
    AudioMixer(AudioTrackSink.Factory(this), ContextCompat.getMainExecutor(this))
  }

  private val audioFocusManager: AudioFocusManager by lazy { AudioFocusManager(this) }
  private val soundPlayerManager: SoundPlayerManager by lazy {
    SoundPlayerManager(
      soundPlayerFactory = MixerSoundPlayer.Factory(audioMixer, lifecycleScope, soundLibrary, OpusClipLoader(assets)),
      audioFocusManager = audioFocusManager,
      listener = this,
    )
  }

  /** The main volume to return to when the ringing alarm ends, or `null` while no alarm rings. */
  private var volumeBeforeAlarm: Float? = null
  private var alarmVolumeJob: Job? = null
  private var fadePreviewJob: Job? = null

  private val wakeLock: PowerManager.WakeLock by lazy {
    requireNotNull(getSystemService<PowerManager>())
      .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "hush:PlaybackService")
      .apply { setReferenceCounted(false) }
  }

  private val mediaSessionCallback = object : SoundPlaybackMediaSession.Callback {
    override fun onPlay() = soundPlayerManager.resume()
    override fun onStop() = soundPlayerManager.stop(false)
    override fun onPause() = pause(false)
    override fun onSkipToPrevious() = skipPreset(PRESET_SKIP_DIRECTION_PREV)
    override fun onSkipToNext() = skipPreset(PRESET_SKIP_DIRECTION_NEXT)
    override fun onSetVolume(volume: Float) = soundPlayerManager.setVolume(volume)
  }

  private val becomingNoisyReceiver = object : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
      if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
        if (volumeBeforeAlarm != null) return // a ringing alarm moves to the speaker
        Log.d(LOG_TAG, "onReceive: becoming noisy, immediately pausing playback")
        pause(true)
      }
    }
  }

  override fun onBind(intent: Intent): IBinder {
    super.onBind(intent)
    return serviceBinder
  }

  override fun onCreate() {
    super.onCreate()
    ContextCompat.registerReceiver(
      this,
      becomingNoisyReceiver,
      IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
      ContextCompat.RECEIVER_EXPORTED,
    )

    // a stop scheduled before the service was last destroyed still applies.
    val stopAtMillis = prefs.getLong(PREF_SCHEDULED_STOP_MILLIS, 0)
    if (stopAtMillis > System.currentTimeMillis()) scheduleStop(stopAtMillis)

    lifecycleScope.launch {
      playingPresetFlow.collect { playing ->
        notificationManager.setPresetName(playing?.preset?.name)
        mediaSession.setPresetName(playing?.preset?.name)
      }
    }

    // watch and adapt user settings as they change.
    lifecycleScope.launch {
      settingsRepository.shouldIgnoreAudioFocusChangesAsFlow()
        .collect { audioFocusManager.setDisabled(it) }
    }

    lifecycleScope.launch {
      settingsRepository.isMediaButtonsEnabledAsFlow().collect { isEnabled ->
        mediaSession.setCallback(if (isEnabled) mediaSessionCallback else null)
      }
    }

    lifecycleScope.launch {
      settingsRepository.getSoundFadeInDurationAsFlow()
        .collect { soundPlayerManager.setFadeInDuration(it) }
    }

    lifecycleScope.launch {
      settingsRepository.getSoundFadeOutDurationAsFlow()
        .collect { soundPlayerManager.setFadeOutDuration(it) }
    }
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    // Android 15 and later grant the audio focus in the background only to a foreground service.
    val startsForeground = intent?.action in FOREGROUND_ACTIONS
    if (startsForeground) notificationManager.enterForeground()

    when (intent?.action) {
      ACTION_PLAY_SOUND -> {
        val state = soundPlayerManagerStateFlow.value
        if (state == SoundPlayerManager.State.STOPPED || state == SoundPlayerManager.State.STOPPING) {
          originIdFlow.value = null
        }
        soundPlayerManager.playSound(getSoundIdExtra(intent))
      }

      ACTION_STOP_SOUND -> soundPlayerManager.stopSound(getSoundIdExtra(intent))

      ACTION_RESUME -> soundPlayerManager.resume()

      ACTION_PAUSE -> pause(intent.getBooleanExtra(INTENT_EXTRA_SKIP_FADE_TRANSITION, false))

      ACTION_PREVIEW_FADES -> previewFades()

      ACTION_STOP -> soundPlayerManager.stop(false)

      ACTION_SET_VOLUME -> {
        val volume = intent.getFloatExtra(INTENT_EXTRA_VOLUME, -1F)
        soundPlayerManager.setVolume(volume)
      }

      ACTION_SET_SOUND_VOLUME -> {
        val volume = intent.getFloatExtra(INTENT_EXTRA_VOLUME, -1F)
        soundPlayerManager.setSoundVolume(getSoundIdExtra(intent), volume)
      }

      ACTION_SET_SOUND_SPEED -> soundPlayerManager.setSoundSpeed(
        getSoundIdExtra(intent),
        intent.getIntExtra(INTENT_EXTRA_SPEED, SoundSpeed.DEFAULT),
      )

      ACTION_SET_SOUND_MUTED -> soundPlayerManager.setSoundMuted(
        getSoundIdExtra(intent),
        intent.getBooleanExtra(INTENT_EXTRA_MUTED, false),
      )

      ACTION_PLAY_PRESET -> playPreset(intent)

      ACTION_PLAY_PRESET_UNLESS_PLAYING -> {
        if (soundPlayerManager.state != SoundPlayerManager.State.PLAYING) playPreset(intent)
      }

      ACTION_CLEAR_STOP_SCHEDULE -> handler.removeCallbacksAndMessages(STOP_CALLBACK_TOKEN)

      ACTION_SCHEDULE_STOP -> {
        val atMillis = intent.getLongExtra(INTENT_EXTRA_SCHEDULED_STOP_AT_MILLIS, -1)
        require(atMillis > System.currentTimeMillis()) {
          "intent extra '${INTENT_EXTRA_SCHEDULED_STOP_AT_MILLIS}' must be greater than current timestamp"
        }
        scheduleStop(atMillis)
      }

      ACTION_START_ALARM -> startAlarm(intent)

      ACTION_STOP_ALARM -> stopAlarm()

      ACTION_SKIP_PRESET -> {
        val skipDir = intent.getIntExtra(INTENT_EXTRA_PRESET_SKIP_DIRECTION, 0)
        require(skipDir == PRESET_SKIP_DIRECTION_PREV || skipDir == PRESET_SKIP_DIRECTION_NEXT) {
          "intent extra '${INTENT_EXTRA_PRESET_SKIP_DIRECTION}=$skipDir' must be be one of '${PRESET_SKIP_DIRECTION_PREV}' or '${PRESET_SKIP_DIRECTION_NEXT}'"
        }

        skipPreset(skipDir)
      }

      ACTION_SAVE_CURRENT_PRESET -> {
        val presetName = intent.getStringExtra(INTENT_EXTRA_PRESET_NAME)
        require(presetName != null) { "$INTENT_EXTRA_PRESET_NAME must not be null" }
        val preset = Preset(presetName, soundPlayerManager.getCurrentMix())
        lifecycleScope.launch {
          require(!presetRepository.existsByName(preset.name)) { "preset with this name already exists" }
          presetRepository.save(preset)
          originIdFlow.value = preset.id
        }
      }
    }

    if (startsForeground && soundPlayerManager.state == SoundPlayerManager.State.STOPPED) {
      notificationManager.setState(SoundPlayerManager.State.STOPPED)
    }

    return super.onStartCommand(intent, flags, startId)
  }

  private fun pause(immediate: Boolean) {
    fadePreviewJob?.cancel()
    soundPlayerManager.pause(immediate)
  }

  /**
   * Fades the playing mix out and back in, unless something else pauses, stops or resumes it meanwhile.
   */
  private fun previewFades() {
    if (soundPlayerManager.state != SoundPlayerManager.State.PLAYING) return
    pause(false)
    fadePreviewJob = lifecycleScope.launch {
      soundPlayerManagerStateFlow.first { it != SoundPlayerManager.State.PAUSING }
      delay(FADE_PREVIEW_GAP)
      if (soundPlayerManager.state == SoundPlayerManager.State.PAUSED) soundPlayerManager.resume()
    }
  }

  /**
   * Plays a preset as an alarm: at a volume of its own and without the sleep timer of the mix before it.
   */
  private fun startAlarm(intent: Intent) {
    handler.removeCallbacksAndMessages(STOP_CALLBACK_TOKEN)
    prefs.edit { removeStopSchedule() }
    alarmVolumeJob?.cancel()
    volumeBeforeAlarm = volumeBeforeAlarm ?: soundPlayerManagerVolumeFlow.value
    setAudioAttributes(SoundPlayerManager.ALARM_AUDIO_ATTRIBUTES)
    soundPlayerManager.setVolume(0F)
    playPreset(intent)
    alarmVolumeJob = lifecycleScope.launch {
      val ramp = intent.getLongExtra(INTENT_EXTRA_RAMP_MILLIS, 0).milliseconds
      controlAlarmVolume(this@SoundPlaybackService, ramp, soundPlayerManager::setVolume)
    }
  }

  private fun stopAlarm() {
    val volume = volumeBeforeAlarm ?: return
    volumeBeforeAlarm = null
    alarmVolumeJob?.cancel()
    soundPlayerManager.pause(true)
    setAudioAttributes(SoundPlayerManager.DEFAULT_AUDIO_ATTRIBUTES)
    soundPlayerManager.setVolume(volume)
  }

  private fun setAudioAttributes(attributes: AudioAttributes) {
    soundPlayerManager.setAudioAttributes(attributes)
    mediaSession.setAudioAttributes(attributes)
  }

  private fun scheduleStop(atMillis: Long) {
    handler.removeCallbacksAndMessages(STOP_CALLBACK_TOKEN)
    handler.postDelayed(atMillis - System.currentTimeMillis(), STOP_CALLBACK_TOKEN) {
      pause(false)
      prefs.edit { removeStopSchedule() }
    }
  }

  override fun onDestroy() {
    Log.d(LOG_TAG, "onDestroy: releasing acquired resources")
    handler.removeCallbacksAndMessages(null)
    soundPlayerManager.stop(true)
    audioMixer.release()
    mediaSession.release()
    unregisterReceiver(becomingNoisyReceiver)
    if (wakeLock.isHeld) {
      wakeLock.release()
    }

    super.onDestroy()
  }

  override fun onSoundPlayerManagerStateChange(state: SoundPlayerManager.State) {
    soundPlayerManagerStateFlow.value = state
    mediaSession.setState(state)
    notificationManager.setState(state)
    if (state == SoundPlayerManager.State.PAUSED) {
      handler.postDelayed(10.minutes.inWholeMilliseconds, IDLE_TIMEOUT_CALLBACK_TOKEN) {
        soundPlayerManager.stop(true)
      }
    } else {
      handler.removeCallbacksAndMessages(IDLE_TIMEOUT_CALLBACK_TOKEN)
    }

    if (state == SoundPlayerManager.State.STOPPED) {
      Log.d(LOG_TAG, "onSoundPlayerManagerStateChange: playback stopped, releasing resources")
      originIdFlow.value = null
      wakeLock.release()
    } else {
      Log.d(LOG_TAG, "onSoundPlayerManagerStateChange: playback ongoing, ensuring resources")
      wakeLock.acquire(WAKELOCK_TIMEOUT)
    }
  }

  override fun onSoundPlayerManagerVolumeChange(volume: Float) {
    soundPlayerManagerVolumeFlow.value = volume
    mediaSession.setVolume(volume)
  }

  override fun onSoundStateChange(soundId: String, state: SoundPlayer.State) {
    soundPlayerStates[soundId] = state
    soundPlayerStatesFlow.value = soundPlayerStates.toMap()
    onCurrentPresetChange()
  }

  override fun onSoundVolumeChange(soundId: String, volume: Float) {
    soundPlayerVolumes[soundId] = volume
    soundPlayerVolumesFlow.value = soundPlayerVolumes.toMap()
    onCurrentPresetChange()
  }

  override fun onSoundSpeedChange(soundId: String, speed: Int) {
    soundPlayerSpeeds[soundId] = speed
    soundPlayerSpeedsFlow.value = soundPlayerSpeeds.toMap()
    onCurrentPresetChange()
  }

  override fun onMutedSoundsChange(soundIds: Set<String>) {
    mutedSoundsFlow.value = soundIds
  }

  /**
   * Resolves the playing [mix] as [Controller.getCurrentPreset] describes; [origin] is the preset the mix was last
   * started from, [match] a saved preset with exactly these sounds, volumes and speeds.
   */
  private fun resolvePlayingPreset(mix: Mix, origin: Preset?, match: Preset?) = when {
    origin != null && soundLibrary.mayPlay(origin)?.mix == mix -> PlayingPreset(origin, false)
    match != null -> PlayingPreset(match, false)
    origin != null -> PlayingPreset(origin, true)
    else -> null
  }

  @VisibleForTesting
  fun onCurrentPresetChange() {
    currentMixFlow.value = soundPlayerManager.getCurrentMix()
  }

  private fun getSoundIdExtra(intent: Intent): String {
    return requireNotNull(intent.getStringExtra(INTENT_EXTRA_SOUND_ID)) {
      "intent extra '${INTENT_EXTRA_SOUND_ID}' is required to send '${intent.action}' command"
    }
  }

  private fun playPreset(intent: Intent) {
    val preset = intent.extras?.getSerializableCompat(INTENT_EXTRA_PRESET, Preset::class)
    requireNotNull(preset) { "intent extra '${INTENT_EXTRA_PRESET}' is required to send '${intent.action}' command" }
    originIdFlow.value = preset.id
    soundPlayerManager.playPreset(preset.mix)
  }

  private fun skipPreset(direction: Int) {
    val current = playingPresetFlow.value?.preset ?: return
    lifecycleScope.launch {
      val nextPreset = findPlayablePreset(current, direction) ?: return@launch
      originIdFlow.value = nextPreset.id
      soundPlayerManager.playPreset(nextPreset.mix)
    }
  }

  /**
   * @return the nearest preset in [direction] from [current] that has playable sounds, with only those, or `null`.
   */
  private suspend fun findPlayablePreset(current: Preset, direction: Int): Preset? {
    val seen = mutableSetOf<String>()
    var preset = current
    while (seen.add(preset.id)) {
      preset = if (direction < 0) {
        presetRepository.getPreviousPreset(preset)
      } else {
        presetRepository.getNextPreset(preset)
      } ?: return null

      soundLibrary.mayPlay(preset)?.let { return it }
    }

    return null
  }

  companion object {
    private const val LOG_TAG = "SoundPlaybackService"
    private val FADE_PREVIEW_GAP = 600.milliseconds
    private const val WAKELOCK_TIMEOUT = 24 * 60 * 60 * 1000L
    private const val STOP_CALLBACK_TOKEN = "stopCallback"
    private const val IDLE_TIMEOUT_CALLBACK_TOKEN = "idleTimeoutCallback"
    private const val PREF_SCHEDULED_STOP_MILLIS = "scheduledStopMillis"
    private const val PREF_SCHEDULED_STOP_START_MILLIS = "scheduledStopStartMillis"

    private fun SharedPreferences.Editor.removeStopSchedule() {
      remove(PREF_SCHEDULED_STOP_MILLIS)
      remove(PREF_SCHEDULED_STOP_START_MILLIS)
    }

    private const val ACTION_PLAY_SOUND = "playSound"
    private const val ACTION_STOP_SOUND = "stopSound"
    private const val ACTION_PAUSE = "pause"
    private const val ACTION_PREVIEW_FADES = "previewFades"
    private const val ACTION_RESUME = "resume"
    private const val ACTION_STOP = "stop"
    private const val ACTION_PLAY_PRESET = "playPreset"
    private const val ACTION_PLAY_PRESET_UNLESS_PLAYING = "playPresetUnlessPlaying"
    private const val ACTION_SCHEDULE_STOP = "scheduleStop"
    private const val ACTION_CLEAR_STOP_SCHEDULE = "clearStopSchedule"
    private const val ACTION_START_ALARM = "startAlarm"
    private const val ACTION_STOP_ALARM = "stopAlarm"
    private const val ACTION_SKIP_PRESET = "skipPreset"
    private const val ACTION_SET_VOLUME = "setVolume"
    private const val ACTION_SET_SOUND_VOLUME = "setSoundVolume"
    private const val ACTION_SET_SOUND_MUTED = "setSoundMuted"
    private const val ACTION_SET_SOUND_SPEED = "setSoundSpeed"
    private const val ACTION_SAVE_CURRENT_PRESET = "saveCurrentPreset"

    /** The commands that can start the playback, sent as foreground service starts. */
    private val FOREGROUND_ACTIONS = setOf(
      ACTION_PLAY_SOUND,
      ACTION_RESUME,
      ACTION_PLAY_PRESET,
      ACTION_PLAY_PRESET_UNLESS_PLAYING,
      ACTION_START_ALARM,
      ACTION_SKIP_PRESET,
    )

    private const val INTENT_EXTRA_SOUND_ID = "soundId"
    private const val INTENT_EXTRA_PRESET = "preset"
    private const val INTENT_EXTRA_SCHEDULED_STOP_AT_MILLIS = "scheduledStopAtMillis"
    private const val INTENT_EXTRA_RAMP_MILLIS = "rampMillis"
    private const val INTENT_EXTRA_PRESET_SKIP_DIRECTION = "presetSkipDirection"
    private const val INTENT_EXTRA_VOLUME = "volume"
    private const val INTENT_EXTRA_MUTED = "muted"
    private const val INTENT_EXTRA_SPEED = "speed"
    private const val INTENT_EXTRA_SKIP_FADE_TRANSITION = "skipFadeTransition"
    private const val INTENT_EXTRA_PRESET_NAME = "presetName"

    private const val PRESET_SKIP_DIRECTION_NEXT = 1
    private const val PRESET_SKIP_DIRECTION_PREV = -1

    /**
     * Returns a [PendingIntent] that sends [ACTION_RESUME] command to the [SoundPlaybackService].
     */
    private fun buildResumeActionPendingIntent(context: Context): PendingIntent {
      return buildPendingIntent(context, 0x3A) { action = ACTION_RESUME }
    }

    /**
     * Returns a [PendingIntent] that sends [ACTION_PAUSE] command to the [SoundPlaybackService].
     */
    private fun buildPauseActionPendingIntent(context: Context): PendingIntent {
      return buildPendingIntent(context, 0x3B) { action = ACTION_PAUSE }
    }

    /**
     * Returns a [PendingIntent] that sends [ACTION_STOP] command to the [SoundPlaybackService].
     */
    private fun buildStopActionPendingIntent(context: Context): PendingIntent {
      return buildPendingIntent(context, 0x3C) { action = ACTION_STOP }
    }

    /**
     * Returns a [PendingIntent] that sends [ACTION_SKIP_PRESET] command with
     * [PRESET_SKIP_DIRECTION_PREV] to the [SoundPlaybackService].
     */
    private fun buildSkipToPrevPresetActionPendingIntent(context: Context): PendingIntent {
      return buildPendingIntent(context, 0x3E) {
        action = ACTION_SKIP_PRESET
        putExtra(INTENT_EXTRA_PRESET_SKIP_DIRECTION, PRESET_SKIP_DIRECTION_PREV)
      }
    }

    /**
     * Returns a [PendingIntent] that sends [ACTION_SKIP_PRESET] command with
     * [PRESET_SKIP_DIRECTION_NEXT] to the [SoundPlaybackService].
     */
    private fun buildSkipToNextPresetActionPendingIntent(context: Context): PendingIntent {
      return buildPendingIntent(context, 0x3F) {
        action = ACTION_SKIP_PRESET
        putExtra(INTENT_EXTRA_PRESET_SKIP_DIRECTION, PRESET_SKIP_DIRECTION_NEXT)
      }
    }

    private inline fun buildPendingIntent(
      context: Context,
      requestCode: Int,
      intentBuilder: Intent.() -> Unit,
    ): PendingIntent {
      val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

      val intent = Intent(context, SoundPlaybackService::class.java)
      intentBuilder.invoke(intent)
      return if (intent.action in FOREGROUND_ACTIONS) {
        PendingIntent.getForegroundService(context, requestCode, intent, piFlags)
      } else {
        PendingIntent.getService(context, requestCode, intent, piFlags)
      }
    }
  }

  private class Binder(
    val soundPlayerManagerStateFlow: Flow<SoundPlayerManager.State>,
    val soundPlayerManagerVolumeFlow: Flow<Float>,
    val soundPlayerStatesFlow: Flow<Map<String, SoundPlayer.State>>,
    val soundPlayerVolumesFlow: Flow<Map<String, Float>>,
    val soundPlayerSpeedsFlow: Flow<Map<String, Int>>,
    val mutedSoundsFlow: Flow<Set<String>>,
    val currentMixFlow: Flow<Mix>,
    val playingPresetFlow: Flow<PlayingPreset?>,
  ) : android.os.Binder()

  /**
   * The saved [preset] a playing mix belongs to, and whether the mix differs from it.
   */
  private data class PlayingPreset(val preset: Preset, val changed: Boolean)

  @Singleton
  class Controller @Inject constructor(
    @ApplicationContext private val context: Context,
    private val soundLibrary: SoundLibrary,
  ) {

    private val prefs by lazy { context.defaultPreferences() }

    /**
     * Sends the start command to the service with [ACTION_PLAY_SOUND].
     */
    fun playSound(soundId: String) {
      if (!soundLibrary.mayPlay(soundId)) {
        Log.w(LOG_TAG, "playSound: ignoring unknown sound $soundId")
        return
      }

      commandSoundPlaybackService {
        action = ACTION_PLAY_SOUND
        putExtra(INTENT_EXTRA_SOUND_ID, soundId)
      }
    }

    /**
     * Sends the start command to the service with [ACTION_STOP_SOUND].
     */
    fun stopSound(soundId: String) {
      commandSoundPlaybackService {
        action = ACTION_STOP_SOUND
        putExtra(INTENT_EXTRA_SOUND_ID, soundId)
      }
    }

    /**
     * Sends the start command to the service with [ACTION_SET_VOLUME].
     */
    fun setVolume(volume: Float) {
      require(volume in 0F..1F) { "volume must be in range [0, 1], got: $volume" }
      commandSoundPlaybackService {
        action = ACTION_SET_VOLUME
        putExtra(INTENT_EXTRA_VOLUME, volume)
      }
    }

    /**
     * Sends the start command to the service with [ACTION_SET_SOUND_VOLUME].
     */
    fun setSoundVolume(soundId: String, volume: Float) {
      require(volume in 0F..1F) { "volume must be in range [0, 1], got: $volume" }
      commandSoundPlaybackService {
        action = ACTION_SET_SOUND_VOLUME
        putExtra(INTENT_EXTRA_SOUND_ID, soundId)
        putExtra(INTENT_EXTRA_VOLUME, volume)
      }
    }

    /**
     * Sends the start command to the service with [ACTION_SET_SOUND_SPEED], with the speed in percent
     * of the sound's natural pace.
     */
    fun setSoundSpeed(soundId: String, percent: Int) {
      commandSoundPlaybackService {
        action = ACTION_SET_SOUND_SPEED
        putExtra(INTENT_EXTRA_SOUND_ID, soundId)
        putExtra(INTENT_EXTRA_SPEED, percent)
      }
    }

    /**
     * Sends the start command to the service with [ACTION_SET_SOUND_MUTED].
     */
    fun setSoundMuted(soundId: String, muted: Boolean) {
      commandSoundPlaybackService {
        action = ACTION_SET_SOUND_MUTED
        putExtra(INTENT_EXTRA_SOUND_ID, soundId)
        putExtra(INTENT_EXTRA_MUTED, muted)
      }
    }

    /**
     * Sends the start command to the service with [ACTION_PAUSE].
     */
    fun pause(skipFadeTransition: Boolean = false) {
      commandSoundPlaybackService {
        action = ACTION_PAUSE
        putExtra(INTENT_EXTRA_SKIP_FADE_TRANSITION, skipFadeTransition)
      }
    }

    /**
     * Sends the start command to the service with [ACTION_PREVIEW_FADES].
     */
    fun previewFades() {
      commandSoundPlaybackService { action = ACTION_PREVIEW_FADES }
    }

    /**
     * Sends the start command to the service with [ACTION_RESUME].
     */
    fun resume() {
      commandSoundPlaybackService { action = ACTION_RESUME }
    }

    /**
     * Sends the start command to the service with [ACTION_STOP].
     */
    fun stop() {
      commandSoundPlaybackService { action = ACTION_STOP }
    }

    /**
     * Sends the start command to the service with [ACTION_PLAY_PRESET]. Sounds of the [preset]
     * that don't exist are left out, and nothing is sent if none remain.
     *
     * @return whether the preset has sounds that may play.
     */
    fun playPreset(preset: Preset): Boolean = sendPreset(preset, ACTION_PLAY_PRESET)

    /**
     * Like [playPreset], but leaves a playing mix alone.
     */
    fun playPresetUnlessPlaying(preset: Preset) {
      sendPreset(preset, ACTION_PLAY_PRESET_UNLESS_PLAYING)
    }

    /**
     * Sends the start command to the service with [ACTION_START_ALARM]. The [preset] plays like in [playPreset], with
     * the main volume rising to its maximum over [ramp], until [stopAlarm].
     */
    fun startAlarm(preset: Preset, ramp: Duration) {
      sendPreset(preset, ACTION_START_ALARM) { putExtra(INTENT_EXTRA_RAMP_MILLIS, ramp.inWholeMilliseconds) }
    }

    /**
     * Sends the start command to the service with [ACTION_STOP_ALARM]. A ringing alarm pauses, and the main volume
     * returns to its level before the alarm.
     */
    fun stopAlarm() {
      commandSoundPlaybackService { action = ACTION_STOP_ALARM }
    }

    private fun sendPreset(preset: Preset, presetAction: String, putExtras: Intent.() -> Unit = {}): Boolean {
      val playable = soundLibrary.mayPlay(preset)
      if (playable == null) {
        Log.w(LOG_TAG, "sendPreset: preset ${preset.id} has no playable sounds")
        return false
      }

      commandSoundPlaybackService {
        action = presetAction
        putExtra(INTENT_EXTRA_PRESET, playable)
        putExtras()
      }

      return true
    }

    /**
     * Sends the start command to the service with [ACTION_SCHEDULE_STOP]. With [extend], a running schedule keeps
     * the time it started at.
     */
    fun scheduleStop(afterDurationMillis: Long, extend: Boolean = false) {
      val now = System.currentTimeMillis()
      val atMillis = now + afterDurationMillis
      prefs.edit(commit = true) {
        putLong(PREF_SCHEDULED_STOP_MILLIS, atMillis)
        if (!extend || !prefs.contains(PREF_SCHEDULED_STOP_START_MILLIS)) putLong(PREF_SCHEDULED_STOP_START_MILLIS, now)
      }
      commandSoundPlaybackService {
        action = ACTION_SCHEDULE_STOP
        putExtra(INTENT_EXTRA_SCHEDULED_STOP_AT_MILLIS, atMillis)
      }
    }

    /**
     * Sends the start command to the service with [ACTION_CLEAR_STOP_SCHEDULE].
     */
    fun clearStopSchedule() {
      prefs.edit { removeStopSchedule() }
      commandSoundPlaybackService { action = ACTION_CLEAR_STOP_SCHEDULE }
    }

    /**
     * Returns the remaining duration millis for the last automatic stop schedule for the sound
     * playback service.
     */
    fun getStopScheduleRemainingMillis(): Long {
      return max(prefs.getLong(PREF_SCHEDULED_STOP_MILLIS, 0) - System.currentTimeMillis(), 0)
    }

    /**
     * @return a [Flow] that emits the time in epoch millis at which the current stop schedule was set, or `null`
     * without one.
     */
    fun getStopScheduleStartMillis(): Flow<Long?> = prefs.keyFlow(PREF_SCHEDULED_STOP_START_MILLIS).map {
      prefs.getLong(PREF_SCHEDULED_STOP_START_MILLIS, 0).takeIf { it > 0 }
    }

    /**
     * @return a [Flow] that emits the time in epoch millis at which the sound playback service stops
     * the playback, or `null` when no stop is scheduled or the scheduled time has passed.
     */
    fun getStopScheduleMillis(): Flow<Long?> = prefs.keyFlow(PREF_SCHEDULED_STOP_MILLIS).map {
      prefs.getLong(PREF_SCHEDULED_STOP_MILLIS, 0).takeIf { it > System.currentTimeMillis() }
    }

    /**
     * Sends the start command to the service with [ACTION_SAVE_CURRENT_PRESET].
     */
    fun saveCurrentPreset(presetName: String) {
      commandSoundPlaybackService {
        action = ACTION_SAVE_CURRENT_PRESET
        putExtra(INTENT_EXTRA_PRESET_NAME, presetName)
      }
    }

    /**
     * @return a [Flow] that emits the current [SoundPlayerManager.State] of the
     * [SoundPlayerManager] instance being used by the [SoundPlaybackService].
     */
    fun getState(): Flow<SoundPlayerManager.State> =
      context.bindServiceCallbackFlow<SoundPlaybackService, Binder, SoundPlayerManager.State> { binder ->
        binder.soundPlayerManagerStateFlow
      }

    /**
     * @return a [Flow] that emits the current volume of the [SoundPlayerManager] instance being
     * used by the [SoundPlaybackService].
     */
    fun getVolume(): Flow<Float> =
      context.bindServiceCallbackFlow<SoundPlaybackService, Binder, Float> { binder ->
        binder.soundPlayerManagerVolumeFlow
      }

    /**
     * @return a [Flow] that emits a map of sound ids to their corresponding [SoundPlayer.State] for
     * all sounds managed by the [SoundPlayerManager] instance being used by the
     * [SoundPlaybackService]. If a sound is missing from the map, the callers must assume its state
     * to be [SoundPlayer.State.STOPPED].
     */
    fun getSoundStates(): Flow<Map<String, SoundPlayer.State>> =
      context.bindServiceCallbackFlow<SoundPlaybackService, Binder, Map<String, SoundPlayer.State>> { binder ->
        binder.soundPlayerStatesFlow
      }

    /**
     * @return a [Flow] that emits a map of sound ids to their corresponding volumes for all sounds
     * managed by the [SoundPlayerManager] instance being used by the [SoundPlaybackService]. If a
     * sound is missing from the map, the callers must assume its volume to be `1F`.
     */
    fun getSoundVolumes(): Flow<Map<String, Float>> =
      context.bindServiceCallbackFlow<SoundPlaybackService, Binder, Map<String, Float>> { binder ->
        binder.soundPlayerVolumesFlow
      }

    /**
     * @return a [Flow] that emits a map of sound ids to their speeds in percent for all sounds managed
     * by the [SoundPlayerManager] instance being used by the [SoundPlaybackService]. If a sound is
     * missing from the map, the callers must assume [SoundSpeed.DEFAULT].
     */
    fun getSoundSpeeds(): Flow<Map<String, Int>> =
      context.bindServiceCallbackFlow<SoundPlaybackService, Binder, Map<String, Int>> { binder ->
        binder.soundPlayerSpeedsFlow
      }

    /**
     * @return a [Flow] that emits the ids of the sounds that play muted in the [SoundPlayerManager]
     * instance being used by the [SoundPlaybackService].
     */
    fun getMutedSounds(): Flow<Set<String>> =
      context.bindServiceCallbackFlow<SoundPlaybackService, Binder, Set<String>> { binder -> binder.mutedSoundsFlow }

    /**
     * @return a [Flow] that emits the active sounds with their volumes and speeds in the
     * [SoundPlayerManager] instance being used by the [SoundPlaybackService].
     */
    fun getCurrentMix(): Flow<Mix> =
      context.bindServiceCallbackFlow<SoundPlaybackService, Binder, Mix> { binder -> binder.currentMixFlow }

    /**
     * @return a [Flow] that emits the saved preset the playing mix belongs to, or `null`. The mix
     * belongs to the preset it was last started from (played, skipped to or saved as) while it has
     * that preset's playable sounds, volumes and speeds; otherwise to a saved preset with exactly its
     * sounds, volumes and speeds; otherwise, changed, to the preset it was started from. Stopping the playback
     * forgets that preset.
     */
    fun getCurrentPreset(): Flow<Preset?> =
      context.bindServiceCallbackFlow<SoundPlaybackService, Binder, Preset?> { binder ->
        binder.playingPresetFlow.map { it?.preset }
      }

    /**
     * @return a [Flow] that emits whether the playing mix differs from the preset that
     * [getCurrentPreset] emits. The main volume and muted sounds are not part of a mix.
     */
    fun isPresetChanged(): Flow<Boolean> =
      context.bindServiceCallbackFlow<SoundPlaybackService, Binder, Boolean> { binder ->
        binder.playingPresetFlow.map { it?.changed == true }
      }

    private inline fun commandSoundPlaybackService(intentBuilder: Intent.() -> Unit) {
      val intent = Intent(context, SoundPlaybackService::class.java)
      intentBuilder.invoke(intent)
      if (intent.action in FOREGROUND_ACTIONS) {
        ContextCompat.startForegroundService(context, intent)
      } else {
        try {
          context.startService(intent)
        } catch (e: BackgroundServiceStartNotAllowedException) {
          // Hush is in the background and plays nothing, so there is nothing to change.
          Log.i(LOG_TAG, "commandSoundPlaybackService: ${intent.action} without playback", e)
        }
      }
    }
  }
}
