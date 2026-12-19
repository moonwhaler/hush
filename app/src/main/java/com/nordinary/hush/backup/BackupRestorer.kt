package com.nordinary.hush.backup

import android.content.Context
import android.util.Log
import androidx.room.withTransaction
import com.google.gson.Gson
import com.nordinary.hush.data.AppDatabase
import com.nordinary.hush.engine.source.recorded.ClipLoader
import com.nordinary.hush.engine.source.recorded.ClipRef
import com.nordinary.hush.engine.source.recorded.ClipSource
import com.nordinary.hush.models.toDomainEntity
import com.nordinary.hush.models.toRoomDto
import com.nordinary.hush.packs.NotEnoughSpaceException
import com.nordinary.hush.packs.PackCatalog
import com.nordinary.hush.packs.PackDownload
import com.nordinary.hush.packs.PackInstaller
import com.nordinary.hush.packs.PackRepository
import com.nordinary.hush.repository.AlarmRepository
import com.nordinary.hush.repository.PresetShortcuts
import com.nordinary.hush.repository.SettingsRepository
import com.nordinary.hush.repository.UserSoundRepository
import com.nordinary.hush.service.SoundPlaybackService
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipInputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Restores backups written by [BackupWriter], and the mix files that earlier versions of the app exported.
 */
@Singleton
class BackupRestorer @Inject constructor(
  @ApplicationContext private val context: Context,
  private val appDb: AppDatabase,
  private val gson: Gson,
  private val settings: SettingsRepository,
  private val userSounds: UserSoundRepository,
  private val packRepository: PackRepository,
  private val packCatalog: PackCatalog,
  private val packInstaller: PackInstaller,
  private val alarmRepository: AlarmRepository,
  private val shortcuts: PresetShortcuts,
  private val clipLoader: ClipLoader,
  private val playbackController: SoundPlaybackService.Controller,
) {

  /**
   * Reads what the backup that [open] returns holds, without extracting its audio.
   *
   * @throws InvalidBackupException if it is not a backup.
   * @throws IOException if it can't be read.
   */
  suspend fun inspect(open: () -> InputStream): BackupSummary = withContext(Dispatchers.IO) {
    val contents = open().use { readContents(it, staging = null) }
    val current = libraryState()
    with(contents.manifest) {
      BackupSummary(
        createdAt = createdAt.takeIf { it > 0 },
        presets = presets.size,
        sounds = sounds.size,
        alarms = alarms.size,
        withOriginals = sounds.any { it.originalSize != null },
        mixesOnly = contents.mixesOnly,
        missingPacks = RestorePlan.of(current, this, RestoreMode.MERGE, contents.mixesOnly).missingPacks.size,
      )
    }
  }

  /**
   * Restores the backup that [open] returns. Playback stops first. The alarms are scheduled again afterwards, or
   * disabled when exact alarms aren't allowed.
   *
   * @throws InvalidBackupException if it is not a valid backup.
   * @throws NotEnoughSpaceException if its audio doesn't fit.
   * @throws IOException if it can't be read.
   */
  suspend fun restore(open: () -> InputStream, mode: RestoreMode, restoreSettings: Boolean): RestoreResult {
    return withContext(Dispatchers.IO) {
      val staging = File(context.filesDir, STAGING_DIRECTORY).apply {
        deleteRecursively()
        mkdirs()
      }
      try {
        val contents = open().use { readContents(it, staging) }
        contents.manifest.sounds.forEach { sound ->
          val file = contents.files.getValue(BackupArchive.soundEntry(sound.id))
          try {
            clipLoader.load(ClipRef(ClipSource.File(file.path), sound.frames))
          } catch (e: IOException) {
            throw InvalidBackupException("${sound.id} doesn't decode: ${e.message}")
          } catch (e: IllegalStateException) {
            throw InvalidBackupException("${sound.id} doesn't decode: ${e.message}")
          }
        }

        playbackController.stop()
        withContext(NonCancellable) { apply(contents, mode, restoreSettings && !contents.mixesOnly) }
      } finally {
        staging.deleteRecursively()
      }
    }
  }

  /**
   * Starts the download of [packs] from the pack index or their repositories, and returns how many started.
   *
   * @throws IOException if the pack index or a repository can't be reached.
   */
  suspend fun downloadPacks(packs: List<BackupPack>) {
    val index = if (packs.any { it.repoUrl == null }) packCatalog.index().associateBy { it.id } else emptyMap()
    val downloads = packs.mapNotNull { pack ->
      val repoUrl = pack.repoUrl ?: return@mapNotNull index[pack.id]?.let(PackDownload::of)
      try {
        PackDownload.of(packCatalog.latestRelease(repoUrl))
      } catch (e: IOException) {
        Log.w(LOG_TAG, "downloadPacks: no release for $repoUrl", e)
        null
      }
    }

    if (downloads.isEmpty()) throw IOException("none of ${packs.size} packs can be downloaded")
    withContext(Dispatchers.Main) { downloads.forEach(packInstaller::install) }
  }

  private suspend fun apply(contents: BackupContents, mode: RestoreMode, restoreSettings: Boolean): RestoreResult {
    val manifest = contents.manifest
    return userSounds.withFilesLocked { dir ->
      val plan = RestorePlan.of(libraryState(), manifest, mode, contents.mixesOnly)
      alarmRepository.cancelAll()
      try {
        val moved = mutableListOf<File>()
        try {
          val sounds = plan.sounds.map { sound ->
            val loop = moveInto(dir, contents.files.getValue(BackupArchive.soundEntry(sound.backup.id)), ".ogg")
            moved += loop
            val original = contents.files[BackupArchive.originalEntry(sound.backup.id)]
              ?.let { moveInto(dir, it, ".original") }
              ?.also(moved::add)

            sound.toDto(loop.name, original?.name)
          }

          appDb.withTransaction {
            plan.deletedPresetIds.forEach { appDb.presets().deleteById(it) }
            plan.presets.forEachIndexed { index, preset -> appDb.presets().save(preset.toRoomDto(gson, index)) }
            plan.deletedSounds.forEach { appDb.userSounds().deleteById(it.id) }
            sounds.forEach { appDb.userSounds().upsert(it) }
            plan.deletedAlarmIds.forEach { appDb.alarms().deleteById(it) }
            plan.alarms.forEach { appDb.alarms().save(it) }
            appDb.deviceTriggers().deleteAll()
            plan.devices.forEach { appDb.deviceTriggers().save(it) }
          }
        } catch (e: Throwable) {
          moved.forEach(File::delete)
          throw e
        }

        val unused = plan.deletedSounds.flatMap { listOfNotNull(it.fileName, it.sourceFileName) } +
          plan.sounds.flatMap { it.replacedFileNames }
        unused.forEach { File(dir, it).delete() }
      } finally {
        if (alarmRepository.canScheduleAlarms()) alarmRepository.rescheduleAll() else alarmRepository.disableAll()
      }

      settings.setFavourites(plan.favourites)
      if (restoreSettings) settings.importSettings(manifest.settings)
      shortcuts.remove(plan.deletedPresetIds)
      plan.renamedPresets.forEach { shortcuts.rename(it) }
      RestoreResult(
        presets = manifest.presets.size,
        sounds = manifest.sounds.size,
        alarms = manifest.alarms.size,
        activeAlarms = manifest.alarms.count { it.enabled },
        settings = restoreSettings,
        missingPacks = plan.missingPacks,
      )
    }
  }

  /**
   * Reads a backup archive or an exported mix file from [input]. The audio of an archive is extracted to [staging],
   * or skipped when it is `null`.
   */
  private suspend fun readContents(input: InputStream, staging: File?): BackupContents {
    val buffered = BufferedInputStream(input)
    if (!startsWithZip(buffered)) return BackupContents(readMixFile(buffered), emptyMap(), mixesOnly = true)
    val zip = ZipInputStream(buffered)
    val manifest = BackupArchive.readManifest(zip)
    if (staging == null) return BackupContents(manifest, emptyMap(), mixesOnly = false)
    val needed = BackupArchive.audioEntries(manifest).values.sum() + SPARE_BYTES
    if (staging.usableSpace < needed) throw NotEnoughSpaceException()
    return BackupContents(manifest, BackupArchive.extractAudio(zip, manifest, staging), mixesOnly = false)
  }

  private fun startsWithZip(input: BufferedInputStream): Boolean {
    input.mark(ZIP_MAGIC.size)
    val head = input.readAtMost(ZIP_MAGIC.size)
    input.reset()
    return head.contentEquals(ZIP_MAGIC)
  }

  private fun readMixFile(input: InputStream): BackupManifest {
    val mixFile = try {
      BackupManifest.JSON.decodeFromString(MixFile.serializer(), BackupArchive.readText(input))
    } catch (e: SerializationException) {
      throw InvalidBackupException(e.message ?: "invalid mix file")
    }

    if (mixFile.version != MixFile.VERSION) throw InvalidBackupException("not a backup or mix file")
    return BackupManifest(
      format = BackupManifest.FORMAT,
      appVersion = "",
      createdAt = 0,
      presets = mixFile.presets.map { BackupPreset(it.id, it.name, it.soundStates) },
    ).validate()
  }

  private fun moveInto(dir: File, file: File, suffix: String): File {
    val target = File(dir, "${UUID.randomUUID()}$suffix")
    if (!file.renameTo(target)) throw IOException("can't move ${file.name} to $target")
    return target
  }

  private suspend fun libraryState() = LibraryState(
    presets = appDb.presets().list().map { it.toDomainEntity(gson) },
    sounds = appDb.userSounds().list(),
    alarms = appDb.alarms().list(),
    favourites = settings.favourites(),
    installedPacks = packRepository.installed.first().associate { it.pack.id to it.pack.version },
    devices = appDb.deviceTriggers().list(),
  )

  /**
   * An exported mix file, which restores as mixes only.
   */
  @Serializable
  private class MixFile(val version: String, val presets: List<MixFilePreset>) {
    companion object {
      const val VERSION = "v1"
    }
  }

  @Serializable
  private class MixFilePreset(val id: String, val name: String, val soundStates: Map<String, Float>)

  private class BackupContents(val manifest: BackupManifest, val files: Map<String, File>, val mixesOnly: Boolean)

  companion object {
    private const val STAGING_DIRECTORY = "backup_staging"
    private const val LOG_TAG = "BackupRestorer"
    private const val SPARE_BYTES = 16L * 1024 * 1024
    private val ZIP_MAGIC = byteArrayOf(0x50, 0x4B, 0x03, 0x04)

    /**
     * Deletes what a restore left behind when the app ended during it.
     */
    fun deleteStaging(context: Context) {
      File(context.filesDir, STAGING_DIRECTORY).deleteRecursively()
    }
  }
}

/**
 * What a backup holds. [createdAt] is `null` for an exported mix file, which holds only mixes ([mixesOnly]).
 * [missingPacks] counts the packs it lists that are not installed in their version.
 */
data class BackupSummary(
  val createdAt: Long?,
  val presets: Int,
  val sounds: Int,
  val alarms: Int,
  val withOriginals: Boolean,
  val mixesOnly: Boolean,
  val missingPacks: Int,
)

data class RestoreResult(
  val presets: Int,
  val sounds: Int,
  val alarms: Int,
  val activeAlarms: Int,
  val settings: Boolean,
  val missingPacks: List<BackupPack>,
)
