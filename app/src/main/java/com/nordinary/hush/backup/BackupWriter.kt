package com.nordinary.hush.backup

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.google.gson.Gson
import com.nordinary.hush.BuildConfig
import com.nordinary.hush.data.AppDatabase
import com.nordinary.hush.models.toDomainEntity
import com.nordinary.hush.packs.PackRepository
import com.nordinary.hush.repository.SettingsRepository
import com.nordinary.hush.repository.UserSoundRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Writes backups of the saved mixes, alarms, user sounds, favourites, settings, the list of installed packs and the
 * devices that play mixes.
 */
@Singleton
class BackupWriter @Inject constructor(
  @ApplicationContext private val context: Context,
  private val appDb: AppDatabase,
  private val gson: Gson,
  private val settings: SettingsRepository,
  private val userSounds: UserSoundRepository,
  private val packRepository: PackRepository,
) {

  /**
   * What a backup holds.
   */
  suspend fun estimate(): BackupEstimate = locked { dir ->
    val manifest = snapshot(dir, includeOriginals = true).manifest
    BackupEstimate(
      presets = manifest.presets.size,
      sounds = manifest.sounds.size,
      alarms = manifest.alarms.size,
      soundBytes = manifest.sounds.sumOf { it.size },
      originalBytes = manifest.sounds.sumOf { it.originalSize ?: 0 },
    )
  }

  /**
   * Writes a backup to [output], with the originals of the user sounds if [includeOriginals] is set. The sound files
   * are opened while they are locked and read after, so changes to the sounds don't wait for the backup.
   */
  suspend fun write(output: OutputStream, includeOriginals: Boolean) {
    val (manifest, inputs) = locked { dir ->
      val snapshot = snapshot(dir, includeOriginals)
      snapshot.manifest to openAll(snapshot.files)
    }

    withContext(Dispatchers.IO) {
      try {
        BackupArchive.write(output, manifest, inputs)
      } finally {
        inputs.values.forEach(InputStream::close)
      }
    }
  }

  /**
   * Writes a backup into [document], which is deleted again when that fails.
   */
  suspend fun writeDocument(document: Uri, includeOriginals: Boolean) = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    try {
      val output = resolver.openOutputStream(document, "wt") ?: throw FileNotFoundException("$document")
      output.use { write(it, includeOriginals) }
    } catch (e: Throwable) {
      try {
        DocumentsContract.deleteDocument(resolver, document)
      } catch (deleteError: Exception) {
        e.addSuppressed(deleteError)
      }

      throw e
    }
  }

  /**
   * A hash of what a backup written now would hold, apart from its creation time. It changes when the saved data
   * changes.
   */
  suspend fun fingerprint(includeOriginals: Boolean): String = locked { dir ->
    fingerprint(snapshot(dir, includeOriginals).manifest)
  }

  private suspend fun <T> locked(block: suspend (dir: File) -> T): T = withContext(Dispatchers.IO) {
    userSounds.withFilesLocked(block)
  }

  private fun openAll(files: Map<String, File>): Map<String, InputStream> {
    val inputs = mutableMapOf<String, InputStream>()
    try {
      files.forEach { (name, file) -> inputs[name] = file.inputStream() }
    } catch (e: Throwable) {
      inputs.values.forEach(InputStream::close)
      throw e
    }

    return inputs
  }

  private fun fingerprint(manifest: BackupManifest): String {
    val json = BackupManifest.JSON.encodeToString(BackupManifest.serializer(), manifest.copy(createdAt = 0))
    return MessageDigest.getInstance("SHA-256").digest(json.toByteArray()).joinToString("") { "%02x".format(it) }
  }

  private suspend fun snapshot(dir: File, includeOriginals: Boolean): Snapshot {
    val files = mutableMapOf<String, File>()
    val sounds = appDb.userSounds().list().map { sound ->
      val loop = File(dir, sound.fileName).also { files[BackupArchive.soundEntry(sound.id)] = it }
      val original = sound.sourceFileName
        ?.takeIf { includeOriginals }
        ?.let { File(dir, it) }
        ?.also { files[BackupArchive.originalEntry(sound.id)] = it }

      BackupSound(
        id = sound.id,
        name = sound.name,
        kind = sound.kind,
        sourceName = sound.sourceName,
        frames = sound.frames,
        crossfadeFrames = sound.crossfadeFrames,
        createdAt = sound.createdAt,
        credit = sound.credit,
        loopStartSeconds = sound.loopStartSeconds,
        size = loop.length(),
        originalSize = original?.length(),
      )
    }

    val presets = appDb.presets().list().map { it.toDomainEntity(gson) }
    val presetIds = presets.mapTo(HashSet()) { it.id }
    val manifest = BackupManifest(
      format = BackupManifest.FORMAT,
      appVersion = BuildConfig.VERSION_NAME,
      createdAt = System.currentTimeMillis(),
      presets = presets.map { BackupPreset(it.id, it.name, it.soundStates, it.soundSpeeds) },
      alarms = appDb.alarms().list().map {
        BackupAlarm(it.label, it.isEnabled, it.minuteOfDay, it.weeklySchedule, it.presetId, it.vibrate)
      },
      sounds = sounds,
      favourites = settings.favourites(),
      settings = settings.exportSettings(),
      packs = packRepository.installed.first().map {
        BackupPack(it.pack.id, it.pack.version, it.pack.name, it.source.repoUrl)
      },
      devices = appDb.deviceTriggers().list()
        .filter { it.presetId in presetIds }
        .map { BackupDevice(it.address, it.name, it.presetId) },
    )

    return Snapshot(manifest, files)
  }

  private class Snapshot(val manifest: BackupManifest, val files: Map<String, File>)
}

/**
 * The counts of what a backup holds, and the byte sizes of the sound loops and of their originals.
 */
data class BackupEstimate(
  val presets: Int,
  val sounds: Int,
  val alarms: Int,
  val soundBytes: Long,
  val originalBytes: Long,
)
