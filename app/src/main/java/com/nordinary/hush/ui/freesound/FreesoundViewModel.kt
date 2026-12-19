package com.nordinary.hush.ui.freesound

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nordinary.hush.R
import com.nordinary.hush.net.HttpStatusException
import com.nordinary.hush.online.FreesoundProvider
import com.nordinary.hush.online.MissingApiKeyException
import com.nordinary.hush.online.RemoteSound
import com.nordinary.hush.ui.nav.EditorRoute
import com.nordinary.hush.ui.onlineErrorText
import com.nordinary.hush.useraudio.TransientAudioFocus
import com.nordinary.hush.useraudio.userSoundSource
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.UUID
import javax.inject.Inject

@HiltViewModel
class FreesoundViewModel @Inject constructor(
  @ApplicationContext private val context: Context,
  private val provider: FreesoundProvider,
) : ViewModel() {

  private val stateFlow = MutableStateFlow(State(status = initialStatus()))
  val state: StateFlow<State> = stateFlow

  private val _events = Channel<Event>(Channel.BUFFERED)
  val events = _events.receiveAsFlow()

  private var searchJob: Job? = null
  private var query = ""
  private var page = 0
  private var player: MediaPlayer? = null
  private val audioFocus = TransientAudioFocus(context, onLost = ::stopPreview)

  fun refreshKey() {
    val hasKey = initialStatus() == Status.IDLE
    val status = stateFlow.value.status
    if (!hasKey) {
      stateFlow.value = State(status = Status.MISSING_KEY)
    } else if (status == Status.MISSING_KEY) {
      stateFlow.value = State(status = Status.IDLE)
    }
  }

  fun search(query: String) {
    if (query.isBlank() || stateFlow.value.status == Status.MISSING_KEY) return
    this.query = query.trim()
    stopPreview()
    stateFlow.value = State(status = Status.LOADING)
    load(1)
  }

  fun loadMore() = load(page + 1)

  fun retry() = load(if (stateFlow.value.sounds.isEmpty()) 1 else page + 1)

  fun togglePreview(sound: RemoteSound) {
    if (stateFlow.value.previewing == sound.id) {
      stopPreview()
      return
    }

    player?.release()
    audioFocus.request()
    stateFlow.value = stateFlow.value.copy(previewing = sound.id)
    val player = MediaPlayer().also { player = it }
    player.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
    player.setOnPreparedListener { it.start() }
    player.setOnCompletionListener { stopPreview() }
    player.setOnErrorListener { _, what, extra ->
      onPreviewFailed("$what, $extra")
      true
    }

    try {
      player.setDataSource(sound.previewUrl)
      player.prepareAsync()
    } catch (e: IOException) {
      onPreviewFailed(e.toString())
    }
  }

  private fun onPreviewFailed(reason: String) {
    Log.w(LOG_TAG, "preview failed: $reason")
    stopPreview()
    _events.trySend(Event.Error(context.getString(R.string.freesound_preview_failed)))
  }

  fun stopPreview() {
    player?.release()
    player = null
    audioFocus.abandon()
    if (stateFlow.value.previewing != null) stateFlow.value = stateFlow.value.copy(previewing = null)
  }

  fun use(sound: RemoteSound) {
    if (stateFlow.value.downloading != null) return
    stopPreview()
    stateFlow.value = stateFlow.value.copy(downloading = sound.id)
    viewModelScope.launch {
      val sessionId = UUID.randomUUID().toString()
      try {
        provider.download(sound, userSoundSource(context, sessionId))
        _events.send(Event.OpenEditor(EditorRoute.forDownload(sessionId, sound.credit)))
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        Log.w(LOG_TAG, "use: download failed", e)
        _events.send(Event.Error(errorText(e)))
      } finally {
        stateFlow.value = stateFlow.value.copy(downloading = null)
      }
    }
  }

  override fun onCleared() = stopPreview()

  private fun load(page: Int) {
    searchJob?.cancel()
    stateFlow.value = stateFlow.value.copy(status = Status.LOADING, error = null)
    searchJob = viewModelScope.launch {
      try {
        val result = provider.search(query, page)
        this@FreesoundViewModel.page = page
        val sounds = if (page == 1) result.sounds else (stateFlow.value.sounds + result.sounds).distinctBy { it.id }
        stateFlow.value = stateFlow.value.copy(status = Status.DONE, sounds = sounds, hasMore = result.hasMore)
      } catch (e: CancellationException) {
        throw e
      } catch (e: MissingApiKeyException) {
        stateFlow.value = State(status = Status.MISSING_KEY)
      } catch (e: Exception) {
        Log.w(LOG_TAG, "load: search failed", e)
        stateFlow.value = stateFlow.value.copy(status = Status.FAILED, error = errorText(e))
      }
    }
  }

  private fun initialStatus(): Status {
    return if (provider.hasApiKey()) Status.IDLE else Status.MISSING_KEY
  }

  private fun errorText(error: Exception): String {
    if (error is HttpStatusException && error.status == 401) return context.getString(R.string.freesound_key_rejected)
    return onlineErrorText(context, error)
  }

  data class State(
    val status: Status,
    val sounds: List<RemoteSound> = emptyList(),
    val hasMore: Boolean = false,
    val error: String? = null,
    val previewing: String? = null,
    val downloading: String? = null,
  )

  enum class Status { MISSING_KEY, IDLE, LOADING, DONE, FAILED }

  sealed interface Event {
    data class OpenEditor(val route: EditorRoute) : Event
    data class Error(val message: String) : Event
  }

  private companion object {
    const val LOG_TAG = "FreesoundSearch"
  }
}
