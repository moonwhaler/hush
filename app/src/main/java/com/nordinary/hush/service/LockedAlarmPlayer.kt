package com.nordinary.hush.service

import android.content.Context
import androidx.core.content.ContextCompat
import com.nordinary.hush.engine.AudioFocusManager
import com.nordinary.hush.engine.MixerSoundPlayer
import com.nordinary.hush.engine.SoundLibrary
import com.nordinary.hush.engine.SoundPlayer
import com.nordinary.hush.engine.SoundPlayerManager
import com.nordinary.hush.engine.mixer.AudioMixer
import com.nordinary.hush.engine.mixer.AudioTrackSink
import com.nordinary.hush.engine.source.recorded.OpusClipLoader
import com.nordinary.hush.models.Mix
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.time.Duration

/**
 * Plays the sounds that come with Hush as an alarm. Unlike [SoundPlaybackService] it needs neither the database nor the
 * settings, which are out of reach until the first unlock.
 */
internal class LockedAlarmPlayer @Inject constructor(@ApplicationContext private val context: Context) {

  private val scope = MainScope()
  private var volumeJob: Job? = null

  private val manager by lazy {
    val mixer = AudioMixer(AudioTrackSink.Factory(context), ContextCompat.getMainExecutor(context))
    val library = SoundLibrary(userEntries = flowOf(emptyList()), packEntries = flowOf(emptyList()), scope)
    SoundPlayerManager(
      soundPlayerFactory = MixerSoundPlayer.Factory(mixer, scope, library, OpusClipLoader(context.assets)),
      audioFocusManager = AudioFocusManager(context),
      listener = NoListener,
    ).apply { setAudioAttributes(SoundPlayerManager.ALARM_AUDIO_ATTRIBUTES) }
  }

  fun play(mix: Mix, volumeRamp: Duration) {
    volumeJob?.cancel()
    manager.setVolume(0F)
    manager.playPreset(mix)
    volumeJob = scope.launch { controlAlarmVolume(context, volumeRamp, manager::setVolume) }
  }

  fun stop() {
    volumeJob?.cancel()
    manager.stop(true)
  }

  private object NoListener : SoundPlayerManager.Listener {
    override fun onSoundPlayerManagerStateChange(state: SoundPlayerManager.State) = Unit
    override fun onSoundPlayerManagerVolumeChange(volume: Float) = Unit
    override fun onSoundStateChange(soundId: String, state: SoundPlayer.State) = Unit
    override fun onSoundVolumeChange(soundId: String, volume: Float) = Unit
    override fun onSoundSpeedChange(soundId: String, speed: Int) = Unit
    override fun onMutedSoundsChange(soundIds: Set<String>) = Unit
  }
}
