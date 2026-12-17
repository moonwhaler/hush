package com.nordinary.hush.engine

import androidx.media3.common.AudioAttributes
import com.nordinary.hush.engine.mixer.FadeEnd
import com.nordinary.hush.engine.mixer.Mixer
import com.nordinary.hush.engine.source.SoundSource
import kotlin.time.Duration

class FakeMixer : Mixer {

  override val sampleRate = 48_000

  val voices = mutableMapOf<Int, Voice>()
  val fades = mutableListOf<Fade>()
  var audioAttributes: AudioAttributes? = null
    private set
  var released = false
    private set

  private var nextVoiceId = 1

  override fun addVoice(source: SoundSource, gain: Float, onFailure: () -> Unit): Int {
    val voiceId = nextVoiceId++
    voices[voiceId] = Voice(source, gain, onFailure)
    return voiceId
  }

  override fun setGain(voiceId: Int, gain: Float) {
    voices.getValue(voiceId).gain = gain
  }

  override fun setSpeed(voiceId: Int, speed: Float) {
    voices.getValue(voiceId).speed = speed
  }

  override fun fade(voiceId: Int, target: Float, duration: Duration, end: FadeEnd, onDone: () -> Unit) {
    fades += Fade(voiceId, target, duration, end, onDone)
  }

  override fun setAudioAttributes(attrs: AudioAttributes) {
    audioAttributes = attrs
  }

  override fun release() {
    released = true
  }

  class Voice(val source: SoundSource, var gain: Float, val onFailure: () -> Unit) {
    var speed = 1F
  }

  class Fade(
    val voiceId: Int,
    val target: Float,
    val duration: Duration,
    val end: FadeEnd,
    val onDone: () -> Unit,
  )
}
