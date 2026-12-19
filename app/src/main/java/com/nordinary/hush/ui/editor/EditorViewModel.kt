package com.nordinary.hush.ui.editor

import android.content.Context
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.core.net.toUri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.nordinary.hush.R
import com.nordinary.hush.data.models.UserSoundDto
import com.nordinary.hush.engine.source.recorded.CLIP_SAMPLE_RATE
import com.nordinary.hush.repository.UserSoundRepository
import com.nordinary.hush.ui.nav.EditorRoute
import com.nordinary.hush.useraudio.AudioScan
import com.nordinary.hush.useraudio.AudioScanner
import com.nordinary.hush.useraudio.DecodedSeamAligner
import com.nordinary.hush.useraudio.LoopEdge
import com.nordinary.hush.useraudio.LoopFinder
import com.nordinary.hush.useraudio.LoopPreview
import com.nordinary.hush.useraudio.LoopRange
import com.nordinary.hush.useraudio.LoopSearch
import com.nordinary.hush.useraudio.OpusFileWriter
import com.nordinary.hush.useraudio.OriginalAudio
import com.nordinary.hush.useraudio.RangeDecoder
import com.nordinary.hush.useraudio.SeamQuality
import com.nordinary.hush.useraudio.TransientAudioFocus
import com.nordinary.hush.useraudio.userSoundSource
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.text.DateFormat
import java.util.*
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

@HiltViewModel
class EditorViewModel @Inject constructor(
  @ApplicationContext private val context: Context,
  private val userSoundRepository: UserSoundRepository,
  private val savedStateHandle: SavedStateHandle,
) : ViewModel() {

  private val args = savedStateHandle.toRoute<EditorRoute>()
  private val source = userSoundSource(context, args.sessionId)
  private val preview = LoopPreview(context)
  private val audioFocus = TransientAudioFocus(context, onLost = ::stopPreview)
  private val aligner = DecodedSeamAligner(source)
  private var scan: AudioScan? = null
  private var search: LoopSearch? = null
  private var previewJob: Job? = null
  private var findJob: Job? = null
  private var snapJob: Job? = null

  /**
   * The loops the finder found, best first, and the one the user is on.
   */
  private var candidates = emptyList<LoopRange>()
  private var candidateIndex = 0

  /**
   * The loop of the sound being edited as it was saved, or null for a new sound.
   */
  private var loadedRange: LoopRange? = null

  /**
   * The crossfade the user chose, which a short loop may shorten for as long as it is short.
   */
  private var crossfade = LoopRange.DEFAULT_CROSSFADE

  private val stateFlow = MutableStateFlow<State>(READING)
  val state: StateFlow<State> = stateFlow

  private val rangeFlow = MutableStateFlow<LoopRange?>(null)
  val range: StateFlow<LoopRange?> = rangeFlow

  private val isPreviewingFlow = MutableStateFlow(false)
  val isPreviewing: StateFlow<Boolean> = isPreviewingFlow

  private val isFindingFlow = MutableStateFlow(false)
  val isFinding: StateFlow<Boolean> = isFindingFlow

  private val appliedFlow = MutableStateFlow<LoopRange?>(null)

  /**
   * Whether the loop is one the finder picked, so the next search offers another.
   */
  val isFoundLoop: StateFlow<Boolean> = combine(rangeFlow, appliedFlow, ::isFound)
    .stateIn(viewModelScope, SharingStarted.Eagerly, false)

  val quality: StateFlow<SeamQuality?> = rangeFlow.map { range -> range?.let { search?.quality(it) } }
    .stateIn(viewModelScope, SharingStarted.Eagerly, null)

  private val _messages = Channel<Int>(Channel.BUFFERED)
  val messages = _messages.receiveAsFlow()

  val isEditing: Boolean = args.soundId != null

  val defaultName: String = args.soundName ?: when (args.kind) {
    UserSoundDto.Kind.IMPORT -> args.sourceName?.substringBeforeLast('.') ?: ""

    UserSoundDto.Kind.RECORDING -> context.getString(
      R.string.user_sound_recording_name,
      DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date()),
    )
  }.take(context.resources.getInteger(R.integer.user_sound_name_max_length))

  init {
    viewModelScope.launch { load() }
  }

  /**
   * Whether the editor holds a new recording in [state] that leaving deletes.
   */
  fun holdsRecording(state: State): Boolean =
    args.kind == UserSoundDto.Kind.RECORDING && !isEditing && (state == READING || state is State.Ready)

  /**
   * Whether the editor saves the sound in [state]. It stays open until then, so that a failed save can be repeated.
   */
  fun isSaving(state: State): Boolean = state == SAVING

  /**
   * The share of the loop the preview has played, from 0 to 1, or null while no preview plays.
   */
  fun previewProgress(): Float? = preview.progress()

  fun setLoop(start: Double, end: Double) {
    stopSearches()
    updateRange { LoopRange(start, end, crossfade) }
  }

  fun setCrossfade(seconds: Double) {
    stopSearches()
    crossfade = seconds
    updateRange { it.copy(crossfade = seconds) }
  }

  /**
   * Moves the loop [edge] the user let go of to where the seam sounds most alike nearby.
   */
  fun snapEdge(edge: LoopEdge) {
    val search = search ?: return
    val before = rangeFlow.value ?: return
    snapJob?.cancel()
    snapJob = viewModelScope.launch {
      try {
        val snapped = withContext(Dispatchers.Default) { search.snap(before, edge, aligner) }
        if (rangeFlow.value == before && snapped != before) {
          stopPreview()
          changeRange(snapped)
        }
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        Log.w(LOG_TAG, "snapEdge: failed to read the audio", e)
      }
    }
  }

  /**
   * Applies the best loop the finder found, or the next one while a found loop is applied, and plays its seam.
   */
  fun findLoop() {
    if (candidates.isEmpty()) {
      find(playSeam = true)
      return
    }

    val onFoundLoop = isFound(rangeFlow.value, appliedFlow.value)
    candidateIndex = if (onFoundLoop) (candidateIndex + 1) % candidates.size else 0
    applyCandidate(playSeam = true)
  }

  /**
   * Tells the user why the seam may be audible.
   */
  fun explainQuality() {
    when (quality.value) {
      SeamQuality.VOLUME_CHANGES -> _messages.trySend(R.string.user_sound_seam_volume_hint)
      SeamQuality.SOUND_CHANGES -> _messages.trySend(R.string.user_sound_seam_sound_hint)
      else -> Unit
    }
  }

  fun togglePreview() {
    if (isPreviewingFlow.value) {
      stopPreview()
    } else {
      startPreview(stopAfter = null)
    }
  }

  /**
   * Plays the loop from [PREVIEW_LEAD_IN] before its seam, until the user stops it or for [stopAfter].
   */
  private fun startPreview(stopAfter: Duration?) {
    val range = rangeFlow.value ?: return
    previewJob?.cancel()
    audioFocus.request()
    isPreviewingFlow.value = true
    previewJob = viewModelScope.launch {
      try {
        preview.play(decode(range), frames(range.crossfade), PREVIEW_LEAD_IN, onFailure = ::stopPreview)
        if (stopAfter != null) {
          delay(stopAfter)
          stopPreview()
        }
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        Log.w(LOG_TAG, "startPreview: failed to decode the loop", e)
        stopPreview()
        _messages.trySend(R.string.user_sound_preview_failed)
      }
    }
  }

  /**
   * Saves the sound under [name]. A save that has started also finishes when the app is closed from the recent apps.
   */
  fun save(name: String) {
    val range = rangeFlow.value ?: return
    val scan = scan ?: return
    stopPreview()
    stateFlow.value = SAVING
    viewModelScope.launch {
      withContext(NonCancellable) { store(name, range, scan) }
    }
  }

  private suspend fun store(name: String, range: LoopRange, scan: AudioScan) {
    try {
      val write: suspend (File) -> Int = { file ->
        val clip = decode(range)
        OpusFileWriter.write(clip, scan.channels.coerceAtMost(2), file)
        clip.frames
      }

      val original = UserSoundRepository.Original(range.start) { OriginalAudio.write(source, it) }
      when {
        args.soundId == null -> userSoundRepository.add(
          name,
          args.kind,
          args.sourceName,
          frames(range.crossfade),
          args.credit,
          original,
          write,
        )

        range == loadedRange -> userSoundRepository.rename(args.soundId, name)

        else -> userSoundRepository.replace(args.soundId, name, frames(range.crossfade), original, write)
      }

      source.delete()
      stateFlow.value = State.Saved
    } catch (e: Exception) {
      Log.w(LOG_TAG, "store: failed to save the sound", e)
      stateFlow.value = State.Ready(scan)
      if (viewModelScope.isActive) {
        _messages.trySend(R.string.user_sound_save_failed)
      } else {
        source.delete()
        Toast.makeText(context, R.string.user_sound_save_failed, Toast.LENGTH_LONG).show()
      }
    }
  }

  private fun find(playSeam: Boolean) {
    val search = search ?: return
    val scan = scan ?: return
    findJob = viewModelScope.launch {
      isFindingFlow.value = true
      try {
        val started = SystemClock.elapsedRealtime()
        val bounds = LoopFinder.searchBounds(scan, recording = args.kind == UserSoundDto.Kind.RECORDING)
        val found = withContext(Dispatchers.Default) { search.find(bounds, aligner) }
        Log.i(LOG_TAG, "find: ${found.size} loops in ${SystemClock.elapsedRealtime() - started} ms")
        candidates = found
        candidateIndex = 0
        if (found.isNotEmpty()) {
          applyCandidate(playSeam)
        } else if (playSeam) {
          _messages.trySend(R.string.user_sound_find_loop_none)
        }
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        Log.w(LOG_TAG, "find: failed to read the audio", e)
        if (playSeam) _messages.trySend(R.string.user_sound_find_loop_failed)
      } finally {
        isFindingFlow.value = false
      }
    }
  }

  private fun applyCandidate(playSeam: Boolean) {
    val range = candidates[candidateIndex]
    crossfade = range.crossfade
    appliedFlow.value = range
    changeRange(range)
    if (playSeam) startPreview(stopAfter = PREVIEW_LEAD_IN + SEAM_TAIL) else stopPreview()
  }

  private fun isFound(range: LoopRange?, applied: LoopRange?): Boolean = range != null && range == applied

  private fun stopSearches() {
    findJob?.cancel()
    snapJob?.cancel()
  }

  override fun onCleared() {
    stopPreview()
    preview.release()
    if (!isSaving(stateFlow.value)) source.delete()
  }

  private suspend fun load() {
    val scan = try {
      if (!source.exists()) copySource()
      AudioScanner.scan(source)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Log.w(LOG_TAG, "load: failed to read the audio", e)
      stateFlow.value = State.Failed(R.string.user_sound_unreadable)
      return
    }

    if (scan.durationSeconds < LoopRange.MIN_DURATION) {
      stateFlow.value = State.Failed(R.string.user_sound_too_short)
      return
    }

    this.scan = scan
    search = LoopSearch(scan.features, scan.durationSeconds)
    loadedRange = args.loop?.constrainedTo(scan.durationSeconds)
    val keptRange = savedStateHandle.get<DoubleArray>(KEY_RANGE)
      ?.let { (start, end, crossfade) -> LoopRange(start, end, crossfade).constrainedTo(scan.durationSeconds) }
      ?: loadedRange
    val range = keptRange ?: LoopFinder.initialRange(scan, recording = args.kind == UserSoundDto.Kind.RECORDING)
    crossfade = range.crossfade
    rangeFlow.value = range
    stateFlow.value = State.Ready(scan)
    if (keptRange == null) find(playSeam = false)
  }

  private suspend fun copySource() = withContext(Dispatchers.IO) {
    val uri = (args.sourceUri ?: throw IOException("no source for session ${args.sessionId}")).toUri()
    val partial = File("${source.path}.part")
    val input = context.contentResolver.openInputStream(uri) ?: throw IOException("cannot open $uri")
    input.use { partial.outputStream().use { output -> it.copyTo(output) } }
    if (!partial.renameTo(source)) throw IOException("cannot move $partial")
  }

  private fun updateRange(change: (LoopRange) -> LoopRange) {
    val duration = scan?.durationSeconds ?: return
    val current = rangeFlow.value ?: return
    val next = change(current).constrainedTo(duration)
    if (next == current) return
    stopPreview()
    changeRange(next)
  }

  /**
   * Sets the loop and keeps it for when the system ends the app in the background.
   */
  private fun changeRange(range: LoopRange) {
    rangeFlow.value = range
    savedStateHandle[KEY_RANGE] = doubleArrayOf(range.start, range.end, range.crossfade)
  }

  fun stopPreview() {
    previewJob?.cancel()
    preview.stop()
    audioFocus.abandon()
    isPreviewingFlow.value = false
  }

  private suspend fun decode(range: LoopRange) = RangeDecoder.decode(
    source,
    range.start,
    range.loopSeconds + range.crossfade,
  )

  private fun frames(seconds: Double): Int = (seconds * CLIP_SAMPLE_RATE).roundToInt()

  sealed interface State {
    data class Loading(@StringRes val textRes: Int) : State
    data class Failed(@StringRes val messageRes: Int) : State
    data class Ready(val scan: AudioScan) : State
    data object Saved : State
  }

  private companion object {
    const val LOG_TAG = "UserSoundEditor"
    const val KEY_RANGE = "range"
    val READING = State.Loading(R.string.user_sound_reading)
    val SAVING = State.Loading(R.string.user_sound_saving)
    val PREVIEW_LEAD_IN = 3.seconds
    val SEAM_TAIL = 3.seconds
  }
}
