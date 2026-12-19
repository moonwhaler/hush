package com.nordinary.hush.ui.packs

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nordinary.hush.R
import com.nordinary.hush.models.Preset
import com.nordinary.hush.models.Text
import com.nordinary.hush.packs.IndexPack
import com.nordinary.hush.packs.InstalledPack
import com.nordinary.hush.packs.InvalidPackException
import com.nordinary.hush.packs.InvalidRepoUrlException
import com.nordinary.hush.packs.NoPackInReleaseException
import com.nordinary.hush.packs.NotEnoughSpaceException
import com.nordinary.hush.packs.PackCatalog
import com.nordinary.hush.packs.PackDownload
import com.nordinary.hush.packs.PackInstaller
import com.nordinary.hush.packs.PackRepository
import com.nordinary.hush.packs.PackSource
import com.nordinary.hush.packs.RepoPack
import com.nordinary.hush.packs.descriptionText
import com.nordinary.hush.packs.nameText
import com.nordinary.hush.repository.PresetSoundRemover
import com.nordinary.hush.ui.onlineErrorText
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class PacksViewModel @Inject constructor(
  private val catalog: PackCatalog,
  packRepository: PackRepository,
  private val installer: PackInstaller,
  private val presetSoundRemover: PresetSoundRemover,
) : ViewModel() {

  private val indexStateFlow = MutableStateFlow(IndexState.LOADING)
  val indexState: StateFlow<IndexState> = indexStateFlow

  private val indexPacks = MutableStateFlow<List<IndexPack>>(emptyList())
  private val repoPacks = MutableStateFlow<Map<String, RepoPack>>(emptyMap())
  private val installed = packRepository.installed
  private var indexJob: Job? = null

  val items: StateFlow<List<PackItem>> = combine(
    indexPacks,
    repoPacks,
    installed,
    installer.downloads,
  ) { index, repos, installed, downloads -> buildItems(index, repos, installed, downloads) }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

  init {
    loadIndex()
  }

  fun loadIndex() {
    indexJob?.cancel()
    indexStateFlow.value = IndexState.LOADING
    indexJob = viewModelScope.launch {
      try {
        indexPacks.value = catalog.index()
        indexStateFlow.value = IndexState.LOADED
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        Log.w(LOG_TAG, "loadIndex: failed", e)
        indexStateFlow.value = IndexState.FAILED
      }

      checkRepoUpdates()
    }
  }

  suspend fun lookUp(url: String): RepoPack {
    return catalog.latestRelease(url).also { pack -> repoPacks.value += pack.repoUrl to pack }
  }

  fun install(download: PackDownload) = installer.install(download)

  fun confirm(key: String) = installer.confirm(key)

  fun cancel(key: String) = installer.cancel(key)

  suspend fun remove(pack: InstalledPack) = installer.remove(pack)

  suspend fun presetsUsing(pack: InstalledPack): List<Preset> = presetSoundRemover.presetsUsing(pack.pack.soundIds)

  private suspend fun checkRepoUpdates() = coroutineScope {
    installed.first().mapNotNull { it.source.repoUrl }.map { url ->
      async {
        try {
          lookUp(url)
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          Log.w(LOG_TAG, "checkRepoUpdates: $url", e)
        }
      }
    }.awaitAll()
  }

  private fun buildItems(
    index: List<IndexPack>,
    repos: Map<String, RepoPack>,
    installed: List<InstalledPack>,
    downloads: Map<String, PackInstaller.Download>,
  ): List<PackItem> {
    val installedItems = installed.map { pack ->
      val repoUrl = pack.source.repoUrl
      val update = if (repoUrl == null) {
        index.firstOrNull { it.id == pack.pack.id && it.version > pack.pack.version }?.let(PackDownload::of)
      } else {
        repos[repoUrl]?.takeIf { it.assetId != pack.source.assetId }?.let(PackDownload::of)
      }

      val key = repoUrl ?: pack.pack.id
      PackItem(
        key = key,
        name = pack.pack.nameText,
        author = pack.pack.author,
        description = pack.pack.descriptionText,
        sounds = pack.pack.sounds.size,
        size = null,
        licenses = pack.pack.sounds.flatMap { it.credits }.map { it.license }.distinct(),
        installed = pack,
        download = update,
        installState = downloads[key]?.state,
      )
    }

    val installedIds = installed.mapTo(HashSet()) { it.pack.id }
    val available = index.filter { it.id !in installedIds }.map { pack ->
      PackItem(
        key = pack.id,
        name = pack.nameText,
        author = pack.author,
        description = pack.descriptionText,
        sounds = pack.sounds.takeIf { it > 0 },
        size = pack.size.takeIf { it > 0 },
        licenses = pack.licenses,
        installed = null,
        download = PackDownload.of(pack),
        installState = downloads[pack.id]?.state,
      )
    }

    val shownKeys = (installedItems + available).mapTo(HashSet()) { it.key }
    val others = downloads.values.filter { it.request.key !in shownKeys }.map { download ->
      val request = download.request
      PackItem(
        key = request.key,
        name = Text.Plain(request.name),
        author = request.source.repoUrl?.removePrefix("https://github.com/").orEmpty(),
        description = Text.Plain(""),
        sounds = null,
        size = request.size.takeIf { it > 0 },
        licenses = emptyList(),
        installed = null,
        download = request,
        installState = download.state,
        id = "download:${request.key}",
      )
    }

    return installedItems + others + available
  }

  enum class IndexState { LOADING, LOADED, FAILED }

  private companion object {
    const val LOG_TAG = "PacksViewModel"
  }
}

/**
 * A pack on the packs screen: installed, available in the index, or any other that is being installed. [download]
 * installs or updates it. [id] identifies the item in the list, as several installed packs can share a [key] when they
 * come from one repository, and a download can replace an installed pack with another key.
 */
data class PackItem(
  val key: String,
  val name: Text,
  val author: String,
  val description: Text,
  val sounds: Int?,
  val size: Long?,
  val licenses: List<String>,
  val installed: InstalledPack?,
  val download: PackDownload?,
  val installState: PackInstaller.State?,
  val id: String = installed?.pack?.id ?: key,
)

fun packErrorText(context: Context, error: Throwable): String = when (error) {
  is NoPackInReleaseException -> context.getString(R.string.packs_error_no_pack)
  is NotEnoughSpaceException -> context.getString(R.string.packs_error_space)
  is InvalidPackException -> context.getString(R.string.packs_error_invalid)
  is InvalidRepoUrlException -> context.getString(R.string.packs_invalid_url)
  else -> onlineErrorText(context, error)
}
