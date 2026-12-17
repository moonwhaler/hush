package com.nordinary.hush.engine

import com.nordinary.hush.engine.mixer.AudioMixer
import com.nordinary.hush.engine.mixer.FakeAudioSink
import com.nordinary.hush.models.Mix
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.milliseconds

@RunWith(RobolectricTestRunner::class)
class EngineIntegrationTest {

  private val sinks = FakeAudioSink.Factory()
  private val mainQueue = LinkedBlockingQueue<Runnable>()
  private val mixer = AudioMixer(sinks, Executor { mainQueue.add(it) }, idleTimeout = 50.milliseconds)
  private val listener = mockk<SoundPlayerManager.Listener>(relaxed = true)
  private val scope = CoroutineScope(Job())
  private val manager = SoundPlayerManager(
    MixerSoundPlayer.Factory(mixer, scope, SoundLibrary(flowOf(emptyList()), flowOf(emptyList()), scope)) {
      error("no recorded sounds in this test")
    },
    mockk(relaxed = true) { every { hasFocus } returns true },
    listener,
  )

  @Test
  fun presetPlaysThroughTheMixerAndStops() {
    manager.playPreset(Mix(sortedMapOf("noise.pink" to 1F, "texture.rain" to 0.5F, "nonexistent" to 1F)))
    assertEquals(SoundPlayerManager.State.PLAYING, manager.state)
    assertEquals(sortedMapOf("noise.pink" to 1F, "texture.rain" to 0.5F), manager.getCurrentMix().volumes)
    awaitUntil { sinks.opened.size == 1 && sinks.opened[0].lastBlockPeak > 0.01F }

    manager.stop(false)
    assertEquals(SoundPlayerManager.State.STOPPING, manager.state)
    awaitUntil { manager.state == SoundPlayerManager.State.STOPPED }
    awaitUntil { sinks.opened[0].released }
  }

  private fun awaitUntil(condition: () -> Boolean) {
    val deadline = System.currentTimeMillis() + 2000
    while (true) {
      while (true) mainQueue.poll()?.run() ?: break
      if (condition()) return
      check(System.currentTimeMillis() < deadline) { "condition not met" }
      mainQueue.poll(10, TimeUnit.MILLISECONDS)?.run()
    }
  }
}
