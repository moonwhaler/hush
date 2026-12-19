package com.nordinary.hush.useraudio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import androidx.core.content.getSystemService

/**
 * Holds the audio focus for a preview or a recording, so that the playing mix and other apps pause until [abandon].
 * [onLost] runs when another app takes the focus. Must be used on the main thread.
 */
class TransientAudioFocus(context: Context, private val onLost: () -> Unit) {

  private val audioManager = requireNotNull(context.getSystemService<AudioManager>())
  private var held = false

  private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
    .setOnAudioFocusChangeListener { change ->
      if (held && (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)) onLost()
    }
    .build()

  fun request() {
    if (held) return
    held = true
    audioManager.requestAudioFocus(focusRequest)
  }

  fun abandon() {
    if (!held) return
    held = false
    audioManager.abandonAudioFocusRequest(focusRequest)
  }
}
