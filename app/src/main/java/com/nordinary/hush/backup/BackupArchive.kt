package com.nordinary.hush.backup

import kotlinx.coroutines.ensureActive
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.coroutines.coroutineContext

/**
 * Writes and reads backup archives: zip files that hold [MANIFEST] as their first entry, followed by the loop of
 * every sound at [soundEntry] and the originals the manifest lists at [originalEntry].
 */
object BackupArchive {

  const val MANIFEST = "backup.json"

  fun soundEntry(id: String) = "sounds/$id.ogg"

  fun originalEntry(id: String) = "originals/$id.original"

  /**
   * The entries [manifest] promises, with their byte sizes.
   */
  fun audioEntries(manifest: BackupManifest): Map<String, Long> = buildMap {
    manifest.sounds.forEach { sound ->
      put(soundEntry(sound.id), sound.size)
      sound.originalSize?.let { put(originalEntry(sound.id), it) }
    }
  }

  /**
   * Writes [manifest] and then the contents of [files], by entry name, to [output]. The audio is stored without compression, as
   * Opus files don't compress.
   */
  suspend fun write(output: OutputStream, manifest: BackupManifest, files: Map<String, InputStream>) {
    val zip = ZipOutputStream(output.buffered())
    zip.putNextEntry(ZipEntry(MANIFEST))
    zip.write(BackupManifest.JSON.encodeToString(BackupManifest.serializer(), manifest).toByteArray())
    zip.closeEntry()
    zip.setLevel(Deflater.NO_COMPRESSION)
    val buffer = ByteArray(BUFFER_SIZE)
    files.forEach { (name, input) ->
      zip.putNextEntry(ZipEntry(name))
      while (true) {
        coroutineContext.ensureActive()
        val count = input.read(buffer)
        if (count < 0) break
        zip.write(buffer, 0, count)
      }

      zip.closeEntry()
    }

    zip.finish()
    zip.flush()
  }

  /**
   * Reads the manifest, which must be the first entry of [zip].
   *
   * @throws InvalidBackupException if it isn't, or is not a valid manifest.
   */
  fun readManifest(zip: ZipInputStream): BackupManifest {
    val entry = zip.nextEntry ?: throw InvalidBackupException("empty archive")
    if (entry.name != MANIFEST) throw InvalidBackupException("first entry is ${entry.name}")
    return BackupManifest.parse(readText(zip))
  }

  /**
   * Extracts the audio of [manifest] from [zip], which [readManifest] has read up to the audio, into the empty
   * directory [target].
   *
   * @return the extracted files by entry name.
   * @throws InvalidBackupException if an entry is unknown, repeated, missing or not of the size the manifest gives.
   */
  suspend fun extractAudio(zip: ZipInputStream, manifest: BackupManifest, target: File): Map<String, File> {
    val expected = audioEntries(manifest)
    val files = mutableMapOf<String, File>()
    val buffer = ByteArray(BUFFER_SIZE)
    while (true) {
      val entry = zip.nextEntry ?: break
      val name = entry.name
      val size = expected[name] ?: throw InvalidBackupException("unexpected entry $name")
      if (name in files) throw InvalidBackupException("duplicate entry $name")
      val file = File(target, files.size.toString())
      files[name] = file
      var written = 0L
      file.outputStream().use { output ->
        while (true) {
          coroutineContext.ensureActive()
          val count = zip.read(buffer)
          if (count < 0) break
          written += count
          if (written > size) throw InvalidBackupException("$name is larger than $size bytes")
          output.write(buffer, 0, count)
        }
      }

      if (written != size) throw InvalidBackupException("$name has $written bytes, expected $size")
    }

    (expected.keys - files.keys).firstOrNull()?.let { throw InvalidBackupException("$it missing") }
    return files
  }

  /**
   * Reads the text of a manifest from [input].
   *
   * @throws InvalidBackupException if it is too large for one.
   */
  fun readText(input: InputStream): String = readLimited(input, MAX_MANIFEST_BYTES).decodeToString()

  private fun readLimited(input: InputStream, maxBytes: Int): ByteArray {
    val bytes = input.readAtMost(maxBytes + 1)
    if (bytes.size > maxBytes) throw InvalidBackupException("manifest exceeds $maxBytes bytes")
    return bytes
  }

  private const val BUFFER_SIZE = 64 * 1024
  private const val MAX_MANIFEST_BYTES = 8 * 1024 * 1024
}

/**
 * Reads up to [count] bytes, fewer only at the end of the stream.
 */
internal fun InputStream.readAtMost(count: Int): ByteArray {
  val output = ByteArrayOutputStream()
  val buffer = ByteArray(minOf(count, 64 * 1024))
  while (output.size() < count) {
    val read = read(buffer, 0, minOf(buffer.size, count - output.size()))
    if (read < 0) break
    output.write(buffer, 0, read)
  }

  return output.toByteArray()
}
