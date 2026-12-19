package com.nordinary.hush.ui.recorder

import android.content.Context
import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nordinary.hush.useraudio.MicRecorder
import com.nordinary.hush.useraudio.TransientAudioFocus
import com.nordinary.hush.useraudio.WavFormat
import com.nordinary.hush.useraudio.userSoundSource
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.*
import javax.inject.Inject

@HiltViewModel
class RecorderViewModel @Inject constructor(
  @ApplicationContext private val context: Context,
  savedStateHandle: SavedStateHandle,
) : ViewModel() {

  val sessionId: String = savedStateHandle[KEY_SESSION_ID] ?: UUID.randomUUID().toString()
    .also { savedStateHandle[KEY_SESSION_ID] = it }

  private val file = userSoundSource(context, sessionId)
  private val recorder = MicRecorder(context)
  private val audioFocus = TransientAudioFocus(context, onLost = {})
  private var job: Job? = null

  /**
   * Starts finished when the session's recording is already complete, after the system ended the app in the background.
   */
  private val stateFlow = MutableStateFlow(if (hasRecording()) State.FINISHED else State.IDLE)
  val state: StateFlow<State> = stateFlow

  private val levelFlow = MutableStateFlow(0F)
  val level: StateFlow<Float> = levelFlow

  private val recordedSecondsFlow = MutableStateFlow(0)
  val recordedSeconds: StateFlow<Int> = recordedSecondsFlow

  fun onPermissionResult(granted: Boolean) {
    if (granted) start()
  }

  fun start() {
    if (job != null) return
    stateFlow.value = State.RECORDING
    audioFocus.request()
    job = viewModelScope.launch {
      try {
        recorder.record(file, MAX_SECONDS * MicRecorder.SAMPLE_RATE) { level, frames ->
          levelFlow.value = level
          recordedSecondsFlow.value = frames / MicRecorder.SAMPLE_RATE
        }

        stateFlow.value = State.FINISHED
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        Log.w(LOG_TAG, "start: recording failed", e)
        file.delete()
        stateFlow.value = State.FAILED
      } finally {
        job = null
        audioFocus.abandon()
        levelFlow.value = 0F
      }
    }
  }

  fun stop() {
    val job = job ?: return
    viewModelScope.launch {
      job.cancel()
      job.join()
      if (stateFlow.value == State.RECORDING) stateFlow.value = State.FINISHED
    }
  }

  private fun hasRecording(): Boolean = file.exists() && WavFormat.read(file) != null

  override fun onCleared() {
    if (stateFlow.value != State.FINISHED) file.delete()
  }

  enum class State { IDLE, RECORDING, FINISHED, FAILED }

  private companion object {
    const val LOG_TAG = "RecorderViewModel"
    const val KEY_SESSION_ID = "sessionId"
    const val MAX_SECONDS = 600
  }
}
