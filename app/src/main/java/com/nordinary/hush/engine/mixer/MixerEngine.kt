package com.nordinary.hush.engine.mixer

import com.nordinary.hush.engine.source.SoundSource

/**
 * The single-threaded core of the mixer: applies commands, renders voices, fades the master bus
 * and limits the result. Apart from commands and events, it does not allocate.
 */
internal class MixerEngine(sampleRate: Int, private val events: Events) {

  private val voices = ArrayList<Voice>()
  private val limiter = Limiter(sampleRate)
  private val bus = Ramp(1F)
  private var scratch = FloatArray(0)
  private var flushPending = false

  /**
   * Whether no voice is rendering.
   */
  val isSilent: Boolean
    get() {
      for (v in voices.indices) if (voices[v].active) return false
      return true
    }

  val isBusFading: Boolean get() = bus.isRunning

  fun apply(command: Command) {
    when (command) {
      is Command.Add -> voices += Voice(command.voiceId, command.source, command.gain)

      is Command.SetGain -> voice(command.voiceId)?.run {
        volume.start(command.gain, if (active) command.frames else 0)
      }

      is Command.SetSpeed -> voice(command.voiceId)?.source?.setSpeed(command.speed)

      is Command.Fade -> voice(command.voiceId)?.let { fadeVoice(it, command) }
    }
  }

  private fun fadeVoice(voice: Voice, command: Command.Fade) {
    if (!voice.active && command.target == 0F) {
      val removed = command.end == FadeEnd.REMOVE
      if (removed) {
        voice.source.release()
        voices.remove(voice)
      }

      events.onFadeDone(voice.id, command.seq, removed)
      return
    }

    voice.active = true
    voice.fade.start(command.target, command.frames)
    voice.end = command.end
    voice.seq = command.seq
    voice.fadePending = true
    flushPending = command.end != FadeEnd.NONE && command.immediate
  }

  fun fadeBus(to: Float, frames: Int) = bus.start(to, frames)

  /**
   * Returns whether all voices were silenced by immediate fades since the last call, which makes
   * the audio already queued in the output worth discarding.
   */
  fun consumeFlush(): Boolean {
    if (!flushPending || !isSilent) return false
    flushPending = false
    return true
  }

  fun render(out: FloatArray, frames: Int) {
    val samples = frames * 2
    if (scratch.size < samples) scratch = FloatArray(samples)
    out.fill(0F, 0, samples)

    for (v in voices.indices) {
      val voice = voices[v]
      if (!voice.active) continue
      voice.source.render(scratch, frames)
      var i = 0
      repeat(frames) {
        val f = voice.fade.next()
        val g = voice.volume.next() * f * f
        out[i] += scratch[i] * g
        out[i + 1] += scratch[i + 1] * g
        i += 2
      }
    }

    var v = voices.size - 1
    while (v >= 0) {
      val voice = voices[v]
      if (voice.fadePending && !voice.fade.isRunning) {
        voice.fadePending = false
        val removed = voice.end == FadeEnd.REMOVE
        when (voice.end) {
          FadeEnd.NONE -> Unit

          FadeEnd.PAUSE -> voice.active = false

          FadeEnd.REMOVE -> {
            voice.source.release()
            voices[v] = voices[voices.size - 1]
            voices.removeAt(voices.size - 1)
          }
        }

        events.onFadeDone(voice.id, voice.seq, removed)
      }

      v--
    }

    if (bus.isRunning || bus.value != 1F) {
      var i = 0
      repeat(frames) {
        val g = bus.next()
        out[i] *= g
        out[i + 1] *= g
        i += 2
      }
    }

    limiter.process(out, frames)
  }

  /**
   * Removes every voice and releases its source.
   *
   * @return ids of the removed voices.
   */
  fun removeAll(): IntArray {
    val ids = IntArray(voices.size) { voices[it].id }
    voices.forEach { it.source.release() }
    voices.clear()
    flushPending = false
    return ids
  }

  private fun voice(id: Int): Voice? = voices.firstOrNull { it.id == id }

  private class Voice(val id: Int, val source: SoundSource, gain: Float) {
    val volume = Ramp(gain)
    val fade = Ramp(0F)
    var active = false
    var end = FadeEnd.NONE
    var seq = 0
    var fadePending = false
  }

  sealed interface Command {
    class Add(val voiceId: Int, val source: SoundSource, val gain: Float) : Command
    class SetGain(val voiceId: Int, val gain: Float, val frames: Int) : Command
    class SetSpeed(val voiceId: Int, val speed: Float) : Command
    class Fade(
      val voiceId: Int,
      val target: Float,
      val frames: Int,
      val end: FadeEnd,
      val seq: Int,
      val immediate: Boolean,
    ) : Command
  }

  fun interface Events {
    fun onFadeDone(voiceId: Int, seq: Int, removed: Boolean)
  }
}
