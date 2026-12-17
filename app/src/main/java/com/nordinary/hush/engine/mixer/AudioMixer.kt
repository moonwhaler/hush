package com.nordinary.hush.engine.mixer

import android.util.Log
import androidx.media3.common.AudioAttributes
import com.nordinary.hush.engine.SoundPlayerManager
import com.nordinary.hush.engine.source.SoundSource
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executor
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * A [Mixer] that renders on its own thread and streams to sinks from [sinkFactory].
 *
 * The render thread starts with the first command, opens a sink when a voice becomes audible,
 * and releases the sink and exits after [idleTimeout] without audible voices. Commands reach it
 * through a lock-free queue; its events run on [callbackExecutor].
 */
class AudioMixer(
  private val sinkFactory: AudioSink.Factory,
  private val callbackExecutor: Executor,
  private val idleTimeout: Duration = 3.seconds,
) : Mixer {

  override val sampleRate: Int get() = sinkFactory.sampleRate

  private val commands = ConcurrentLinkedQueue<RenderCommand>()
  private val lock = Any()
  private var renderThread: Thread? = null
  private var released = false

  // Render thread state; kept here because the render thread exits when idle.
  private val engine by lazy(LazyThreadSafetyMode.NONE) {
    MixerEngine(sampleRate) { voiceId, seq, removed ->
      callbackExecutor.execute { onFadeDone(voiceId, seq, removed) }
    }
  }

  private var outputAttrs = SoundPlayerManager.DEFAULT_AUDIO_ATTRIBUTES

  @Volatile
  private var openSink: AudioSink? = null

  // Caller thread state.
  private var nextVoiceId = 1
  private var nextSeq = 1
  private var audioAttrs = SoundPlayerManager.DEFAULT_AUDIO_ATTRIBUTES
  private val pendingFades = HashMap<Int, PendingFade>()
  private val failureCallbacks = HashMap<Int, () -> Unit>()

  /**
   * Number of rendered frames that have not reached the listener yet, or 0 while no output is open.
   */
  fun pendingFrames(): Int = openSink?.pendingFrames() ?: 0

  override fun addVoice(source: SoundSource, gain: Float, onFailure: () -> Unit): Int {
    val voiceId = nextVoiceId++
    failureCallbacks[voiceId] = onFailure
    send(Engine(MixerEngine.Command.Add(voiceId, source, gain)))
    return voiceId
  }

  override fun setGain(voiceId: Int, gain: Float) {
    send(Engine(MixerEngine.Command.SetGain(voiceId, gain, frames(GAIN_RAMP))))
  }

  override fun setSpeed(voiceId: Int, speed: Float) {
    send(Engine(MixerEngine.Command.SetSpeed(voiceId, speed)))
  }

  override fun fade(voiceId: Int, target: Float, duration: Duration, end: FadeEnd, onDone: () -> Unit) {
    val seq = nextSeq++
    pendingFades[voiceId] = PendingFade(seq, onDone)
    val immediate = duration <= DECLICK
    send(
      Engine(
        MixerEngine.Command.Fade(
          voiceId = voiceId,
          target = target,
          frames = frames(if (immediate) DECLICK else duration),
          end = end,
          seq = seq,
          immediate = immediate,
        ),
      ),
    )
  }

  override fun setAudioAttributes(attrs: AudioAttributes) {
    if (attrs == audioAttrs) return
    audioAttrs = attrs
    send(SetAttributes(attrs))
  }

  override fun release() {
    send(Release)
  }

  private fun send(command: RenderCommand) {
    commands.add(command)
    synchronized(lock) {
      if (renderThread == null && !released) {
        renderThread = Thread(::render, THREAD_NAME).apply { start() }
      }
    }
  }

  private fun onFadeDone(voiceId: Int, seq: Int, removed: Boolean) {
    val pending = pendingFades[voiceId]
    if (pending?.seq == seq) {
      pendingFades.remove(voiceId)
      pending.onDone()
    }

    if (removed) {
      pendingFades.remove(voiceId)
      val onFailure = failureCallbacks.remove(voiceId)
      // A newer fade reached the engine after the voice was gone, so the caller lost the voice.
      if (pending != null && pending.seq != seq) onFailure?.invoke()
    }
  }

  private fun onVoicesFailed(voiceIds: IntArray) {
    voiceIds.forEach { voiceId ->
      pendingFades.remove(voiceId)
      failureCallbacks.remove(voiceId)?.invoke()
    }
  }

  private fun render() {
    sinkFactory.onRenderThreadStart()
    val buffer = FloatArray(BLOCK_FRAMES * 2)
    val idleFrames = frames(idleTimeout)
    var sink: AudioSink? = null
    var silentFrames = 0
    var failures = 0

    while (true) {
      while (true) {
        when (val command = commands.poll() ?: break) {
          is Engine -> engine.apply(command.command)

          is SetAttributes -> if (command.attrs != outputAttrs) {
            outputAttrs = command.attrs
            sink?.let { closeSmoothly(it, buffer) }
            sink = null
          }

          Release -> {
            sink?.let { closeSmoothly(it, buffer) }
            engine.removeAll()
            synchronized(lock) {
              released = true
              renderThread = null
            }
            return
          }
        }
      }

      if (engine.isSilent) {
        if (sink == null || silentFrames >= idleFrames) {
          sink?.let { close(it) }
          sink = null
          synchronized(lock) {
            if (commands.isEmpty()) {
              renderThread = null
              return
            }
          }
          continue
        }
      } else {
        silentFrames = 0
      }

      val output = sink ?: openOrNull(outputAttrs)
      if (output == null) {
        failures = onOutputFailure(failures)
        continue
      }

      sink = output
      openSink = output
      engine.render(buffer, BLOCK_FRAMES)
      if (!output.write(buffer, BLOCK_FRAMES)) {
        Log.w(LOG_TAG, "render: audio output failed")
        close(output)
        sink = null
        failures = onOutputFailure(failures)
        continue
      }

      failures = 0
      if (engine.isSilent) silentFrames += BLOCK_FRAMES
      if (engine.consumeFlush()) output.flush()
    }
  }

  /**
   * Waits before the next attempt to open the output, or drops all voices after too many failed
   * attempts.
   *
   * @return the updated number of consecutive failures.
   */
  private fun onOutputFailure(failures: Int): Int {
    if (failures < RETRY_DELAYS.size) {
      Thread.sleep(RETRY_DELAYS[failures].inWholeMilliseconds)
      return failures + 1
    }

    Log.e(LOG_TAG, "onOutputFailure: giving up on the audio output")
    val voiceIds = engine.removeAll()
    callbackExecutor.execute { onVoicesFailed(voiceIds) }
    return 0
  }

  private fun openOrNull(attrs: AudioAttributes): AudioSink? = try {
    sinkFactory.open(attrs)
  } catch (e: Exception) {
    Log.w(LOG_TAG, "openOrNull: failed to open the audio output", e)
    null
  }

  /**
   * Fades the master bus out, lets the queued audio play out and releases [sink]. The bus fades
   * back in on the next sink.
   */
  private fun closeSmoothly(sink: AudioSink, buffer: FloatArray) {
    if (!engine.isSilent) {
      engine.fadeBus(0F, frames(BUS_FADE))
      var writable = true
      while (writable && engine.isBusFading) {
        engine.render(buffer, BLOCK_FRAMES)
        writable = sink.write(buffer, BLOCK_FRAMES)
      }

      buffer.fill(0F)
      var drainBlocks = sink.bufferFrames / BLOCK_FRAMES + 1
      while (writable && drainBlocks-- > 0) writable = sink.write(buffer, BLOCK_FRAMES)
      engine.fadeBus(1F, frames(BUS_FADE))
    }

    close(sink)
  }

  private fun close(sink: AudioSink) {
    openSink = null
    val underruns = sink.underrunCount
    if (underruns > 0) Log.i(LOG_TAG, "close: audio output had $underruns underruns")
    sink.release()
  }

  private fun frames(duration: Duration): Int = (duration.inWholeMicroseconds * sampleRate / 1_000_000).toInt()

  private class PendingFade(val seq: Int, val onDone: () -> Unit)

  private sealed interface RenderCommand

  private class Engine(val command: MixerEngine.Command) : RenderCommand

  private class SetAttributes(val attrs: AudioAttributes) : RenderCommand

  private object Release : RenderCommand

  companion object {
    private const val LOG_TAG = "AudioMixer"
    private const val THREAD_NAME = "HushMixer"
    private const val BLOCK_FRAMES = 1024
    private val GAIN_RAMP = 300.milliseconds
    private val DECLICK = 15.milliseconds
    private val BUS_FADE = 30.milliseconds
    private val RETRY_DELAYS = listOf(100.milliseconds, 400.milliseconds, 1000.milliseconds)
  }
}
