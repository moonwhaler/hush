package com.nordinary.hush.service

import android.app.BackgroundServiceStartNotAllowedException
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.media.AudioManager
import com.nordinary.hush.engine.AudioFocusManager
import com.nordinary.hush.engine.SoundPlaybackMediaSession
import com.nordinary.hush.engine.SoundPlaybackNotificationManager
import com.nordinary.hush.engine.SoundPlayer
import com.nordinary.hush.engine.SoundPlayerManager
import com.nordinary.hush.engine.mixer.AudioMixer
import com.nordinary.hush.models.Mix
import com.nordinary.hush.models.Preset
import com.nordinary.hush.repository.PresetRepository
import com.nordinary.hush.repository.SettingsRepository
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.spyk
import io.mockk.unmockkAll
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ServiceController
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowPowerManager
import java.util.*
import java.util.concurrent.TimeUnit
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
class SoundPlaybackServiceTest {

  @get:Rule
  val hiltRule = HiltAndroidRule(this)

  @BindValue
  internal lateinit var presetRepositoryMock: PresetRepository

  @BindValue
  internal lateinit var settingsRepositoryMock: SettingsRepository

  private lateinit var robolectricServiceController: ServiceController<SoundPlaybackService>
  private lateinit var service: SoundPlaybackService
  private lateinit var controller: SoundPlaybackService.Controller

  @Before
  fun setUp() {
    mockkConstructor(
      AudioMixer::class,
      AudioFocusManager::class,
      SoundPlaybackMediaSession::class,
      SoundPlaybackNotificationManager::class,
      SoundPlayerManager::class,
    )

    presetRepositoryMock = mockk(relaxed = true)
    settingsRepositoryMock = mockk(relaxed = true)
    every { presetRepositoryMock.getByIdFlow(any()) } returns flowOf(null)
  }

  @After
  fun tearDown() {
    robolectricServiceController.destroy()
    unmockkAll()
  }

  @Test
  fun service_onDestroy_releasesMixer() {
    every { anyConstructed<SoundPlayerManager>().stop(any()) } returns Unit
    every { anyConstructed<AudioMixer>().release() } returns Unit
    setUpServiceAndController()
    robolectricServiceController.destroy()
    verify(exactly = 1) { anyConstructed<AudioMixer>().release() }
    setUpServiceAndController() // tearDown destroys the service again
  }

  @Test
  fun controller_stop_withoutPlaybackInTheBackground() {
    setUpServiceAndController()
    val context = mockk<Context>(relaxed = true) {
      every { startService(any()) } throws BackgroundServiceStartNotAllowedException("in background")
    }

    SoundPlaybackService.Controller(context, mockk()).stop()
    verify(exactly = 1) { context.startService(any()) }
  }

  @Test
  fun service_becomingNoisyReceiver() {
    every { anyConstructed<SoundPlayerManager>().pause(any()) } returns Unit
    setUpServiceAndController()
    service.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
    ShadowLooper.idleMainLooper()
    verify(exactly = 1) { anyConstructed<SoundPlayerManager>().pause(any()) }
  }

  @Test
  fun service_audioFocusManagement() {
    val ignoreAudioFocusStateFlow = MutableStateFlow(false)
    every { settingsRepositoryMock.shouldIgnoreAudioFocusChangesAsFlow() } returns ignoreAudioFocusStateFlow
    every { anyConstructed<AudioFocusManager>().setDisabled(any()) } returns Unit

    setUpServiceAndController()
    verify(exactly = 1) { anyConstructed<AudioFocusManager>().setDisabled(false) }

    ignoreAudioFocusStateFlow.value = true
    verify(exactly = 1) { anyConstructed<AudioFocusManager>().setDisabled(true) }
  }

  @Test
  fun service_mediaButtons() {
    val enableMediaButtonsStateFlow = MutableStateFlow(false)
    every { settingsRepositoryMock.isMediaButtonsEnabledAsFlow() } returns enableMediaButtonsStateFlow
    every { anyConstructed<SoundPlayerManager>().pause(any()) } returns Unit
    every { anyConstructed<SoundPlayerManager>().stop(any()) } returns Unit
    every { anyConstructed<SoundPlayerManager>().resume() } returns Unit
    every { anyConstructed<SoundPlayerManager>().playPreset(any()) } returns Unit

    var sessionCallback: SoundPlaybackMediaSession.Callback? = null
    every { anyConstructed<SoundPlaybackMediaSession>().setCallback(any()) } answers {
      sessionCallback = firstArg()
    }

    setUpServiceAndController()
    assertNull(sessionCallback)

    enableMediaButtonsStateFlow.value = true
    assertNotNull(sessionCallback)

    sessionCallback?.onPause()
    verify(exactly = 1) { anyConstructed<SoundPlayerManager>().pause(any()) }

    sessionCallback?.onPlay()
    verify(exactly = 1) { anyConstructed<SoundPlayerManager>().resume() }

    sessionCallback?.onStop()
    verify(exactly = 1) { anyConstructed<SoundPlayerManager>().stop(any()) }

    val currentPreset = Preset("current-preset", sortedMapOf("sound-1" to 0.8F))
    every { anyConstructed<SoundPlayerManager>().getCurrentMix() } returns currentPreset.mix
    coEvery { presetRepositoryMock.getByMixFlow(any()) } returns flowOf(currentPreset)
    service.onCurrentPresetChange()
    ShadowLooper.idleMainLooper()

    val nextPreset = Preset("next-preset", sortedMapOf("noise.white" to 1F))
    coEvery { presetRepositoryMock.getNextPreset(any()) } returns nextPreset
    sessionCallback?.onSkipToNext()
    verify(exactly = 1) { anyConstructed<SoundPlayerManager>().playPreset(nextPreset.mix) }

    val prevPreset = Preset("prev-preset", sortedMapOf("noise.pink" to 0F))
    coEvery { presetRepositoryMock.getPreviousPreset(any()) } returns prevPreset
    sessionCallback?.onSkipToPrevious()
    verify(exactly = 1) { anyConstructed<SoundPlayerManager>().playPreset(prevPreset.mix) }
  }

  @Test
  fun skipPreset_passesMixesWithoutPlayableSounds() {
    every { settingsRepositoryMock.isMediaButtonsEnabledAsFlow() } returns flowOf(true)
    every { anyConstructed<SoundPlayerManager>().playPreset(any()) } returns Unit
    var sessionCallback: SoundPlaybackMediaSession.Callback? = null
    every { anyConstructed<SoundPlaybackMediaSession>().setCallback(any()) } answers { sessionCallback = firstArg() }
    setUpServiceAndController()

    val current = Preset("current", sortedMapOf("noise.white" to 1F))
    val unplayable = Preset("unplayable", sortedMapOf("gone" to 1F))
    val next = Preset("next", sortedMapOf("noise.pink" to 1F, "gone" to 1F))
    every { anyConstructed<SoundPlayerManager>().getCurrentMix() } returns current.mix
    every { presetRepositoryMock.getByMixFlow(any()) } returns flowOf(current)
    service.onCurrentPresetChange()
    ShadowLooper.idleMainLooper()

    coEvery { presetRepositoryMock.getNextPreset(current) } returns unplayable
    coEvery { presetRepositoryMock.getNextPreset(unplayable) } returns next
    sessionCallback?.onSkipToNext()
    verify(exactly = 1) { anyConstructed<SoundPlayerManager>().playPreset(Mix(sortedMapOf("noise.pink" to 1F))) }

    coEvery { presetRepositoryMock.getNextPreset(unplayable) } returns unplayable
    sessionCallback?.onSkipToNext()
    verify(exactly = 1) { anyConstructed<SoundPlayerManager>().playPreset(any()) }
  }

  @Test
  fun resume_withoutSoundsLeavesTheForeground() {
    every { anyConstructed<SoundPlaybackNotificationManager>().enterForeground() } returns Unit
    every { anyConstructed<SoundPlaybackNotificationManager>().setState(any()) } returns Unit
    setUpServiceAndController()
    controller.resume()
    verifyOrder {
      anyConstructed<SoundPlaybackNotificationManager>().enterForeground()
      anyConstructed<SoundPlaybackNotificationManager>().setState(SoundPlayerManager.State.STOPPED)
    }
  }

  @Test
  fun previewFades_pausesAndResumesAPlayingMix() {
    var state = SoundPlayerManager.State.STOPPED
    fun moveTo(next: SoundPlayerManager.State) {
      state = next
      service.onSoundPlayerManagerStateChange(next)
    }

    every { anyConstructed<SoundPlayerManager>().state } answers { state }
    every { anyConstructed<SoundPlayerManager>().pause(any()) } answers { moveTo(SoundPlayerManager.State.PAUSING) }
    every { anyConstructed<SoundPlayerManager>().resume() } answers { moveTo(SoundPlayerManager.State.PLAYING) }
    setUpServiceAndController()
    controller.previewFades()
    verify(exactly = 0) { anyConstructed<SoundPlayerManager>().pause(any()) }

    moveTo(SoundPlayerManager.State.PLAYING)
    controller.previewFades()
    ShadowLooper.idleMainLooper(5, TimeUnit.SECONDS)
    verify(exactly = 0) { anyConstructed<SoundPlayerManager>().resume() }

    moveTo(SoundPlayerManager.State.PAUSED)
    ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
    verify(exactly = 1) { anyConstructed<SoundPlayerManager>().resume() }

    controller.previewFades()
    controller.pause()
    moveTo(SoundPlayerManager.State.PAUSED)
    ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
    verify(exactly = 1) { anyConstructed<SoundPlayerManager>().resume() }
  }

  @Test
  fun service_soundFadeDurations() {
    val fadeInDurationStateFlow = MutableStateFlow(Duration.ZERO)
    val fadeOutDurationStateFlow = MutableStateFlow(Duration.ZERO)
    every { settingsRepositoryMock.getSoundFadeInDurationAsFlow() } returns fadeInDurationStateFlow
    every { settingsRepositoryMock.getSoundFadeOutDurationAsFlow() } returns fadeOutDurationStateFlow
    every { anyConstructed<SoundPlayerManager>().setFadeInDuration(any()) } returns Unit
    every { anyConstructed<SoundPlayerManager>().setFadeOutDuration(any()) } returns Unit

    setUpServiceAndController()
    verify(exactly = 1) {
      anyConstructed<SoundPlayerManager>().setFadeInDuration(Duration.ZERO)
      anyConstructed<SoundPlayerManager>().setFadeOutDuration(Duration.ZERO)
    }

    fadeInDurationStateFlow.value = 2.minutes
    fadeOutDurationStateFlow.value = 4.minutes
    verify(exactly = 1) {
      anyConstructed<SoundPlayerManager>().setFadeInDuration(2.minutes)
      anyConstructed<SoundPlayerManager>().setFadeOutDuration(4.minutes)
    }
  }

  @Test
  fun service_mediaSession() {
    every { anyConstructed<SoundPlaybackMediaSession>().setPresetName(any()) } returns Unit
    setUpServiceAndController()
    listOf(
      Pair(Preset("test-preset-1", sortedMapOf("sound-1" to 1F, "sound-2" to 0.8F)), true),
      Pair(Preset("test-preset-2", sortedMapOf("sound-3" to 0.6F, "sound-4" to 0.4F)), false),
      Pair(Preset("test-preset-3", sortedMapOf("sound-5" to 0.2F, "sound-6" to 0F)), true),
    ).forEach { (preset, isSaved) ->
      every { anyConstructed<SoundPlayerManager>().getCurrentMix() } returns preset.mix
      every {
        presetRepositoryMock.getByMixFlow(preset.mix)
      } answers { flowOf(if (isSaved) preset else null) }

      service.onCurrentPresetChange()
      ShadowLooper.idleMainLooper()
      verify(atLeast = 1) {
        anyConstructed<SoundPlaybackMediaSession>()
          .setPresetName(if (isSaved) preset.name else null)
      }
    }
  }

  @Test
  fun service_notification() {
    every { anyConstructed<SoundPlaybackNotificationManager>().setPresetName(any()) } returns Unit
    setUpServiceAndController()
    listOf(
      Pair(Preset("test-preset-1", sortedMapOf("sound-1" to 1F, "sound-2" to 0.8F)), true),
      Pair(Preset("test-preset-2", sortedMapOf("sound-3" to 0.6F, "sound-4" to 0.4F)), false),
      Pair(Preset("test-preset-3", sortedMapOf("sound-5" to 0.2F, "sound-6" to 0F)), true),
    ).forEach { (preset, isSaved) ->
      every { anyConstructed<SoundPlayerManager>().getCurrentMix() } returns preset.mix
      every {
        presetRepositoryMock.getByMixFlow(preset.mix)
      } answers { flowOf(if (isSaved) preset else null) }

      service.onCurrentPresetChange()
      ShadowLooper.idleMainLooper()
      verify(atLeast = 1) {
        anyConstructed<SoundPlaybackNotificationManager>().setPresetName(if (isSaved) preset.name else null)
      }
    }
  }

  @Test
  fun service_wakeLock() {
    setUpServiceAndController()
    service.onSoundPlayerManagerStateChange(SoundPlayerManager.State.PLAYING)
    val wakeLock = ShadowPowerManager.getLatestWakeLock()
    assertTrue(wakeLock.isHeld)

    service.onSoundPlayerManagerStateChange(SoundPlayerManager.State.STOPPED)
    assertFalse(wakeLock.isHeld)
  }

  @Test
  fun service_idleTimeout() {
    every { anyConstructed<SoundPlayerManager>().stop(any()) } returns Unit
    setUpServiceAndController()

    service.onSoundPlayerManagerStateChange(SoundPlayerManager.State.PAUSED)
    ShadowLooper.idleMainLooper(5, TimeUnit.MINUTES)
    verify(exactly = 0) { anyConstructed<SoundPlayerManager>().stop(any()) }

    service.onSoundPlayerManagerStateChange(SoundPlayerManager.State.PLAYING)
    ShadowLooper.idleMainLooper(10, TimeUnit.MINUTES)
    verify(exactly = 0) { anyConstructed<SoundPlayerManager>().stop(any()) }

    service.onSoundPlayerManagerStateChange(SoundPlayerManager.State.PAUSED)
    ShadowLooper.idleMainLooper(5, TimeUnit.MINUTES)
    verify(exactly = 0) { anyConstructed<SoundPlayerManager>().stop(any()) }

    ShadowLooper.idleMainLooper(5, TimeUnit.MINUTES)
    verify(exactly = 1) { anyConstructed<SoundPlayerManager>().stop(any()) }
  }

  @Test
  fun controller_playSound() {
    every { anyConstructed<SoundPlayerManager>().playSound(any()) } returns Unit
    setUpServiceAndController()
    controller.playSound("noise.white")
    verify(exactly = 1) { anyConstructed<SoundPlayerManager>().playSound("noise.white") }
  }

  @Test
  fun controller_playSound_unknownSound() {
    every { anyConstructed<SoundPlayerManager>().playSound(any()) } returns Unit
    setUpServiceAndController()
    controller.playSound("test-sound-id")
    verify(exactly = 0) { anyConstructed<SoundPlayerManager>().playSound(any()) }
  }

  @Test
  fun controller_stopSound() {
    every { anyConstructed<SoundPlayerManager>().stopSound(any()) } returns Unit
    setUpServiceAndController()
    controller.stopSound("test-sound-id")
    verify(exactly = 1) { anyConstructed<SoundPlayerManager>().stopSound("test-sound-id") }
  }

  @Test
  fun controller_setVolume() {
    every { anyConstructed<SoundPlayerManager>().setVolume(any()) } returns Unit
    setUpServiceAndController()
    controller.setVolume(0.4F)
    verify(exactly = 1) { anyConstructed<SoundPlayerManager>().setVolume(0.4F) }
  }

  @Test
  fun controller_setSoundVolume() {
    every { anyConstructed<SoundPlayerManager>().setSoundVolume(any(), any()) } returns Unit
    setUpServiceAndController()
    controller.setSoundVolume("test-sound-id", 0.3F)
    verify(exactly = 1) {
      anyConstructed<SoundPlayerManager>().setSoundVolume("test-sound-id", 0.3F)
    }
  }

  @Test
  fun controller_setSoundSpeed() {
    every { anyConstructed<SoundPlayerManager>().setSoundSpeed(any(), any()) } returns Unit
    setUpServiceAndController()
    controller.setSoundSpeed("test-sound-id", 70)
    verify(exactly = 1) { anyConstructed<SoundPlayerManager>().setSoundSpeed("test-sound-id", 70) }
  }

  @Test
  fun controller_pause() {
    every { anyConstructed<SoundPlayerManager>().pause(any()) } returns Unit
    setUpServiceAndController()
    listOf(true, false).forEach { immediate ->
      controller.pause(immediate)
      verify(exactly = 1) { anyConstructed<SoundPlayerManager>().pause(immediate) }
    }
  }

  @Test
  fun controller_resume() {
    every { anyConstructed<SoundPlayerManager>().resume() } returns Unit
    setUpServiceAndController()
    controller.resume()
    verify(exactly = 1) { anyConstructed<SoundPlayerManager>().resume() }
  }

  @Test
  fun controller_stop() {
    every { anyConstructed<SoundPlayerManager>().stop(any()) } returns Unit
    setUpServiceAndController()
    controller.stop()
    verify(exactly = 1) { anyConstructed<SoundPlayerManager>().stop(any()) }
  }

  @Test
  fun controller_playPreset() {
    every { anyConstructed<SoundPlayerManager>().playPreset(any()) } returns Unit
    setUpServiceAndController()
    val testPreset = Preset("test-preset", sortedMapOf("noise.pink" to 1F, "sound-2" to 0.8F))
    controller.playPreset(testPreset)
    verify(exactly = 1) { anyConstructed<SoundPlayerManager>().playPreset(Mix(sortedMapOf("noise.pink" to 1F))) }
  }

  @Test
  fun controller_playPreset_passesTheSpeedsOfPlayableSounds() {
    every { anyConstructed<SoundPlayerManager>().playPreset(any()) } returns Unit
    setUpServiceAndController()
    val volumes = sortedMapOf("noise.pink" to 1F, "sound-2" to 0.8F)
    controller.playPreset(Preset("test-preset", volumes, sortedMapOf("noise.pink" to 80, "sound-2" to 60)))
    verify(exactly = 1) {
      anyConstructed<SoundPlayerManager>().playPreset(
        Mix(sortedMapOf("noise.pink" to 1F), sortedMapOf("noise.pink" to 80)),
      )
    }
  }

  @Test
  fun controller_playPresetUnlessPlaying() {
    every { anyConstructed<SoundPlayerManager>().playPreset(any()) } returns Unit
    every { anyConstructed<SoundPlayerManager>().state } returns SoundPlayerManager.State.PLAYING
    setUpServiceAndController()
    val preset = Preset("test-preset", sortedMapOf("noise.pink" to 1F))
    controller.playPresetUnlessPlaying(preset)
    verify(exactly = 0) { anyConstructed<SoundPlayerManager>().playPreset(any()) }

    every { anyConstructed<SoundPlayerManager>().state } returns SoundPlayerManager.State.PAUSED
    controller.playPresetUnlessPlaying(preset)
    verify(exactly = 1) { anyConstructed<SoundPlayerManager>().playPreset(preset.mix) }
  }

  @Test
  fun controller_playPreset_noPlayableSounds() {
    every { anyConstructed<SoundPlayerManager>().playPreset(any()) } returns Unit
    setUpServiceAndController()
    controller.playPreset(Preset("test-preset", sortedMapOf("sound-1" to 1F)))
    verify(exactly = 0) { anyConstructed<SoundPlayerManager>().playPreset(any()) }
  }

  @Test
  fun controller_scheduleStop_getStopScheduleRemainingMillis() {
    every { anyConstructed<SoundPlayerManager>().pause(any()) } returns Unit

    setUpServiceAndController()
    controller.scheduleStop(30000L)
    verify(exactly = 0) { anyConstructed<SoundPlayerManager>().pause(any()) }

    // update schedule
    controller.scheduleStop(60000L)

    val remainingMillis = controller.getStopScheduleRemainingMillis()
    assertTrue(remainingMillis in 55000..60000L)

    ShadowLooper.idleMainLooper(50, TimeUnit.SECONDS)
    verify(exactly = 0) { anyConstructed<SoundPlayerManager>().pause(any()) }

    ShadowLooper.idleMainLooper(15, TimeUnit.SECONDS)
    verify(exactly = 1) { anyConstructed<SoundPlayerManager>().pause(any()) }
  }

  @Test
  fun service_onCreate_restoresStopSchedule() = runTest {
    every { anyConstructed<SoundPlayerManager>().pause(any()) } returns Unit
    every { anyConstructed<SoundPlayerManager>().stop(any()) } returns Unit

    setUpServiceAndController()
    controller.scheduleStop(60000L)
    assertNotNull(controller.getStopScheduleMillis().first())

    robolectricServiceController.destroy()
    setUpServiceAndController()
    ShadowLooper.idleMainLooper(65, TimeUnit.SECONDS)
    verify(exactly = 1) { anyConstructed<SoundPlayerManager>().pause(any()) }
    assertNull(controller.getStopScheduleMillis().first())
  }

  @Test
  fun controller_clearStopSchedule_getStopScheduleRemainingMillis() {
    every { anyConstructed<SoundPlayerManager>().pause(any()) } returns Unit

    setUpServiceAndController()
    controller.scheduleStop(60000L)
    ShadowLooper.idleMainLooper(50, TimeUnit.SECONDS)

    controller.clearStopSchedule()
    assertEquals(0, controller.getStopScheduleRemainingMillis())
    verify(exactly = 0) { anyConstructed<SoundPlayerManager>().pause(any()) }

    ShadowLooper.idleMainLooper(15, TimeUnit.SECONDS)
    verify(exactly = 0) { anyConstructed<SoundPlayerManager>().pause(any()) }
  }

  @Test
  fun controller_startAlarm_raisesTheVolumeAndRestoresItAfterwards() {
    val volumes = setUpAlarmTest()
    controller.setVolume(0.1F)
    controller.startAlarm(alarmPreset, 1.minutes)
    verify(exactly = 1) {
      anyConstructed<SoundPlayerManager>().setAudioAttributes(SoundPlayerManager.ALARM_AUDIO_ATTRIBUTES)
      anyConstructed<SoundPlaybackMediaSession>().setAudioAttributes(SoundPlayerManager.ALARM_AUDIO_ATTRIBUTES)
      anyConstructed<SoundPlayerManager>().playPreset(alarmPreset.mix)
    }

    ShadowLooper.idleMainLooper(30, TimeUnit.SECONDS)
    assertEquals(0.5F, volumes.last(), 0.05F)
    ShadowLooper.idleMainLooper(31, TimeUnit.SECONDS)
    assertEquals(1F, volumes.last())

    controller.stopAlarm()
    ShadowLooper.idleMainLooper(1, TimeUnit.MINUTES)
    assertEquals(0.1F, volumes.last())
    verify(exactly = 1) {
      anyConstructed<SoundPlayerManager>().pause(true)
      anyConstructed<SoundPlayerManager>().setAudioAttributes(SoundPlayerManager.DEFAULT_AUDIO_ATTRIBUTES)
    }
  }

  @Test
  fun controller_startAlarm_withoutRampPlaysAtFullVolume() {
    val volumes = setUpAlarmTest()
    controller.setVolume(0F)
    controller.startAlarm(alarmPreset, Duration.ZERO)
    ShadowLooper.idleMainLooper()
    assertEquals(1F, volumes.last())
  }

  @Test
  fun controller_startAlarm_ringsQuietlyDuringACall() {
    val volumes = setUpAlarmTest()
    val audioManager = service.getSystemService(AudioManager::class.java)
    audioManager.mode = AudioManager.MODE_IN_CALL
    controller.startAlarm(alarmPreset, Duration.ZERO)
    ShadowLooper.idleMainLooper()
    assertEquals(0.125F, volumes.last())

    audioManager.mode = AudioManager.MODE_NORMAL
    ShadowLooper.idleMainLooper()
    assertEquals(1F, volumes.last())
  }

  @Test
  fun controller_startAlarm_overARingingAlarmKeepsTheVolumeBeforeBoth() {
    val volumes = setUpAlarmTest()
    controller.setVolume(0.3F)
    controller.startAlarm(alarmPreset, 1.minutes)
    ShadowLooper.idleMainLooper(30, TimeUnit.SECONDS)
    controller.startAlarm(alarmPreset, 1.minutes)
    controller.stopAlarm()
    assertEquals(0.3F, volumes.last())
  }

  @Test
  fun controller_startAlarm_keepsRingingThroughTheSleepTimerAndUnpluggedHeadphones() {
    setUpAlarmTest()
    controller.scheduleStop(10_000)
    controller.startAlarm(alarmPreset, 1.minutes)
    assertEquals(0, controller.getStopScheduleRemainingMillis())
    service.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
    ShadowLooper.idleMainLooper(20, TimeUnit.SECONDS)
    verify(exactly = 0) { anyConstructed<SoundPlayerManager>().pause(any()) }
  }

  @Test
  fun controller_stopAlarm_leavesAMixAloneWhenNoAlarmRings() {
    setUpAlarmTest()
    controller.stopAlarm()
    verify(exactly = 0) { anyConstructed<SoundPlayerManager>().pause(any()) }
  }

  @Test
  fun controller_saveCurrentPreset() {
    val soundStates = sortedMapOf(
      "sound-1" to 1F,
      "sound-2" to 0.8F,
      "sound-3" to 0.5F,
    )

    every { anyConstructed<SoundPlayerManager>().getCurrentMix() } returns Mix(soundStates)
    setUpServiceAndController()
    controller.saveCurrentPreset("test-preset-name")
    coVerify(exactly = 1) {
      presetRepositoryMock.save(
        withArg { preset ->
          assertEquals(soundStates, preset.soundStates)
        },
      )
    }
  }

  @Test
  fun controller_getState() = runTest {
    setUpServiceAndController()
    listOf(
      SoundPlayerManager.State.PLAYING,
      SoundPlayerManager.State.PAUSING,
      SoundPlayerManager.State.PAUSED,
      SoundPlayerManager.State.STOPPING,
      SoundPlayerManager.State.STOPPED,
    ).forEach { state ->
      service.onSoundPlayerManagerStateChange(state)
      assertEquals(state, controller.getState().firstOrNull())
    }
  }

  @Test
  fun controller_getVolume() = runTest {
    setUpServiceAndController()
    listOf(0.2F, 0.4F, 0.6F, 0.8F, 1F).forEach { volume ->
      service.onSoundPlayerManagerVolumeChange(volume)
      assertEquals(volume, controller.getVolume().firstOrNull())
    }
  }

  @Test
  fun controller_getSoundStates() = runTest {
    val states = mapOf(
      "sound-1" to SoundPlayer.State.BUFFERING,
      "sound-2" to SoundPlayer.State.PLAYING,
      "sound-3" to SoundPlayer.State.PAUSING,
      "sound-4" to SoundPlayer.State.PAUSED,
      "sound-5" to SoundPlayer.State.STOPPING,
      "sound-6" to SoundPlayer.State.STOPPED,
    )

    setUpServiceAndController()
    states.forEach { (soundId, state) ->
      service.onSoundStateChange(soundId, state)
    }

    states.forEach { (soundId, expectedState) ->
      assertEquals(expectedState, controller.getSoundStates().firstOrNull()?.get(soundId))
    }
  }

  @Test
  fun controller_getSoundVolumes() = runTest {
    val volumes = mapOf(
      "sound-1" to 1F,
      "sound-2" to 0.8F,
      "sound-3" to 0.6F,
      "sound-4" to 0.4F,
      "sound-5" to 0.2F,
      "sound-6" to 0F,
    )

    setUpServiceAndController()
    volumes.forEach { (soundId, volume) ->
      service.onSoundVolumeChange(soundId, volume)
    }

    volumes.forEach { (soundId, expectedVolume) ->
      assertEquals(expectedVolume, controller.getSoundVolumes().firstOrNull()?.get(soundId))
    }
  }

  @Test
  fun controller_getCurrentPreset() = runTest {
    setUpServiceAndController()
    listOf(
      Pair(Preset("test-preset-1", sortedMapOf("sound-1" to 1F, "sound-2" to 0.8F)), false),
      Pair(Preset("test-preset-2", sortedMapOf("sound-3" to 0.6F, "sound-4" to 0.4F)), true),
      Pair(Preset("test-preset-3", sortedMapOf("sound-5" to 0.2F, "sound-6" to 0F)), true),
    ).forEach { (preset, isSaved) ->
      every { anyConstructed<SoundPlayerManager>().getCurrentMix() } returns preset.mix
      every {
        presetRepositoryMock.getByMixFlow(preset.mix)
      } returns flowOf(if (isSaved) preset else null)

      service.onCurrentPresetChange()
      ShadowLooper.idleMainLooper()
      assertEquals(if (isSaved) preset else null, controller.getCurrentPreset().firstOrNull())
    }
  }

  @Test
  fun controller_getCurrentPreset_followsThePlayedPreset() = runTest {
    val preset = Preset("preset", sortedMapOf("noise.pink" to 0.5F))
    setUpPlayedPreset(preset, match = null)

    playMix(preset.soundStates)
    assertEquals(preset, controller.getCurrentPreset().firstOrNull())
    assertFalse(controller.isPresetChanged().first())

    playMix(sortedMapOf("noise.pink" to 0.3F, "noise.white" to 1F))
    assertEquals(preset, controller.getCurrentPreset().firstOrNull())
    assertTrue(controller.isPresetChanged().first())
  }

  @Test
  fun controller_getCurrentPreset_marksASpeedChange() = runTest {
    val preset = Preset("preset", sortedMapOf("noise.pink" to 0.5F), sortedMapOf("noise.pink" to 75))
    setUpPlayedPreset(preset, match = null)

    playMix(preset.mix)
    assertEquals(preset, controller.getCurrentPreset().firstOrNull())
    assertFalse(controller.isPresetChanged().first())

    playMix(Mix(preset.soundStates))
    assertEquals(preset, controller.getCurrentPreset().firstOrNull())
    assertTrue(controller.isPresetChanged().first())
  }

  @Test
  fun controller_getCurrentPreset_keepsAPlayedDuplicate() = runTest {
    val original = Preset("original", sortedMapOf("noise.pink" to 0.5F))
    val copy = Preset("copy", original.soundStates)
    setUpPlayedPreset(copy, match = original)

    playMix(copy.soundStates)
    assertEquals(copy, controller.getCurrentPreset().firstOrNull())
    assertFalse(controller.isPresetChanged().first())
  }

  @Test
  fun controller_getCurrentPreset_prefersAnExactMatchOverAChangedPreset() = runTest {
    val played = Preset("played", sortedMapOf("noise.pink" to 0.5F))
    val other = Preset("other", sortedMapOf("noise.white" to 0.5F))
    setUpPlayedPreset(played, match = null)
    every { presetRepositoryMock.getByMixFlow(other.mix) } returns flowOf(other)

    playMix(other.soundStates)
    assertEquals(other, controller.getCurrentPreset().firstOrNull())
    assertFalse(controller.isPresetChanged().first())

    playMix(sortedMapOf("noise.white" to 0.4F))
    assertEquals(played, controller.getCurrentPreset().firstOrNull())
    assertTrue(controller.isPresetChanged().first())
  }

  @Test
  fun controller_getCurrentPreset_forgetsThePlayedPresetOnStop() = runTest {
    val preset = Preset("preset", sortedMapOf("noise.pink" to 0.5F))
    setUpPlayedPreset(preset, match = null)
    service.onSoundPlayerManagerStateChange(SoundPlayerManager.State.PLAYING)
    playMix(sortedMapOf("noise.pink" to 0.3F))

    service.onSoundPlayerManagerStateChange(SoundPlayerManager.State.STOPPED)
    ShadowLooper.idleMainLooper()
    assertNull(controller.getCurrentPreset().firstOrNull())
    assertFalse(controller.isPresetChanged().first())
  }

  @Test
  fun controller_playSound_forgetsThePlayedPresetOnlyWhileStopping() = runTest {
    every { anyConstructed<SoundPlayerManager>().playSound(any()) } returns Unit
    val preset = Preset("preset", sortedMapOf("noise.pink" to 0.5F))
    setUpPlayedPreset(preset, match = null)
    service.onSoundPlayerManagerStateChange(SoundPlayerManager.State.PLAYING)

    controller.playSound("noise.white")
    playMix(sortedMapOf("noise.pink" to 0.5F, "noise.white" to 1F))
    assertEquals(preset, controller.getCurrentPreset().firstOrNull())

    service.onSoundPlayerManagerStateChange(SoundPlayerManager.State.STOPPING)
    controller.playSound("noise.white")
    playMix(sortedMapOf("noise.white" to 1F))
    assertNull(controller.getCurrentPreset().firstOrNull())
  }

  @Test
  fun service_skipFromAChangedPreset() {
    every { settingsRepositoryMock.isMediaButtonsEnabledAsFlow() } returns flowOf(true)
    var sessionCallback: SoundPlaybackMediaSession.Callback? = null
    every { anyConstructed<SoundPlaybackMediaSession>().setCallback(any()) } answers { sessionCallback = firstArg() }
    val preset = Preset("preset", sortedMapOf("noise.pink" to 0.5F))
    val next = Preset("next", sortedMapOf("noise.white" to 1F))
    coEvery { presetRepositoryMock.getNextPreset(preset) } returns next
    setUpPlayedPreset(preset, match = null)
    playMix(sortedMapOf("noise.pink" to 0.3F))

    sessionCallback?.onSkipToNext()
    verify(exactly = 1) { anyConstructed<SoundPlayerManager>().playPreset(next.mix) }
  }

  private val alarmPreset = Preset("alarm", sortedMapOf("noise.pink" to 0.5F))

  /**
   * @return the main volumes that the service sets, in their order.
   */
  private fun setUpAlarmTest(): List<Float> {
    val volumes = mutableListOf<Float>()
    every { anyConstructed<SoundPlayerManager>().playPreset(any()) } returns Unit
    every { anyConstructed<SoundPlayerManager>().pause(any()) } returns Unit
    every { anyConstructed<SoundPlayerManager>().setAudioAttributes(any()) } returns Unit
    every { anyConstructed<SoundPlaybackMediaSession>().setAudioAttributes(any()) } returns Unit
    setUpServiceAndController()
    every { anyConstructed<SoundPlayerManager>().setVolume(any()) } answers {
      volumes += firstArg<Float>()
      service.onSoundPlayerManagerVolumeChange(firstArg())
    }
    return volumes
  }

  /**
   * Plays [preset] through the controller, with [match] as the saved preset that has exactly its sounds.
   */
  private fun setUpPlayedPreset(preset: Preset, match: Preset?) {
    every { anyConstructed<SoundPlayerManager>().playPreset(any()) } returns Unit
    every { presetRepositoryMock.getByIdFlow(preset.id) } returns flowOf(preset)
    every { presetRepositoryMock.getByMixFlow(any()) } returns flowOf(null)
    every { presetRepositoryMock.getByMixFlow(preset.mix) } returns flowOf(match)
    setUpServiceAndController()
    controller.playPreset(preset)
  }

  private fun playMix(soundStates: SortedMap<String, Float>) = playMix(Mix(soundStates))

  private fun playMix(mix: Mix) {
    every { anyConstructed<SoundPlayerManager>().getCurrentMix() } returns mix
    service.onCurrentPresetChange()
    ShadowLooper.idleMainLooper()
  }

  private fun setUpServiceAndController() {
    val serviceName = SoundPlaybackService::class.qualifiedName
    robolectricServiceController = Robolectric.buildService(SoundPlaybackService::class.java)
    service = robolectricServiceController.create().bind().get()
    controller = SoundPlaybackService.Controller(
      spyk(service) {
        every { startService(match { it.component?.className == serviceName }) } answers {
          service.onStartCommand(firstArg(), 0, 0)
          firstArg<Intent>().component
        }

        every { startForegroundService(match { it.component?.className == serviceName }) } answers {
          service.onStartCommand(firstArg(), 0, 0)
          firstArg<Intent>().component
        }

        every {
          bindService(match { it.component?.className == serviceName }, any(), any<Int>())
        } answers {
          val intent = firstArg<Intent>()
          secondArg<ServiceConnection>().onServiceConnected(intent.component, onBind(intent))
          true
        }
      },
      service.soundLibrary,
    )
  }
}
