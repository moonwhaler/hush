package com.nordinary.hush.backup

import com.nordinary.hush.data.models.UserSoundDto
import com.nordinary.hush.engine.SoundLibrary
import com.nordinary.hush.engine.source.recorded.CLIP_SAMPLE_RATE
import com.nordinary.hush.models.Credit
import com.nordinary.hush.models.SoundSpeed
import com.nordinary.hush.useraudio.LoopRange
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * The contents of `backup.json`, the first entry of a backup archive: the saved mixes in their order, the alarms,
 * the user sounds, the favourite sounds, the settings, the installed packs and the devices that play mixes.
 */
@Serializable
data class BackupManifest(
  val format: Int,
  val appVersion: String,
  val createdAt: Long,
  val presets: List<BackupPreset> = emptyList(),
  val alarms: List<BackupAlarm> = emptyList(),
  val sounds: List<BackupSound> = emptyList(),
  val favourites: Set<String> = emptySet(),
  val settings: Map<String, SettingValue> = emptyMap(),
  val packs: List<BackupPack> = emptyList(),
  val devices: List<BackupDevice> = emptyList(),
) {

  /**
   * @throws NewerBackupException if a newer version of the app wrote the backup.
   * @throws InvalidBackupException if a value is out of range or an id repeats or has the wrong form.
   */
  fun validate(): BackupManifest {
    if (format > FORMAT) throw NewerBackupException()
    check(format >= 1) { "format $format" }
    check(presets.distinctBy { it.id }.size == presets.size) { "repeated mix id" }
    presets.forEach { preset ->
      check(preset.id.isNotBlank()) { "blank mix id" }
      check(preset.sounds.values.all { it in 0F..1F }) { "volume out of range in ${preset.id}" }
      check(preset.speeds.values.all { it in SoundSpeed.MIN..SoundSpeed.MAX }) { "speed out of range in ${preset.id}" }
      check(preset.speeds.keys.all { it in preset.sounds }) { "speed of a missing sound in ${preset.id}" }
    }

    alarms.forEach { alarm ->
      check(alarm.minuteOfDay in 0 until MINUTES_PER_DAY) { "alarm minute ${alarm.minuteOfDay}" }
      check(alarm.weeklySchedule in 0..ALL_DAYS) { "alarm schedule ${alarm.weeklySchedule}" }
    }

    check(sounds.distinctBy { it.id }.size == sounds.size) { "repeated sound id" }
    sounds.forEach { sound ->
      check(USER_SOUND_ID.matches(sound.id)) { "sound id ${sound.id}" }
      check(sound.frames in 1..MAX_FRAMES) { "frames of ${sound.id}" }
      check(sound.crossfadeFrames in 0 until sound.frames) { "crossfade of ${sound.id}" }
      check(sound.size > 0 && (sound.originalSize ?: 1) > 0) { "file size of ${sound.id}" }
    }

    check(devices.distinctBy { it.address }.size == devices.size) { "repeated device address" }
    devices.forEach { check(DEVICE_ADDRESS.matches(it.address)) { "device address ${it.address}" } }

    return this
  }

  private fun check(value: Boolean, message: () -> String) {
    if (!value) throw InvalidBackupException(message())
  }

  companion object {
    const val FORMAT = 1

    val JSON = Json {
      ignoreUnknownKeys = true
      explicitNulls = false
    }

    /**
     * @throws InvalidBackupException if [text] is not a valid manifest.
     */
    fun parse(text: String): BackupManifest {
      val manifest = try {
        JSON.decodeFromString<BackupManifest>(text)
      } catch (e: SerializationException) {
        throw InvalidBackupException(e.message ?: "invalid manifest")
      } catch (e: IllegalArgumentException) {
        throw InvalidBackupException(e.message ?: "invalid manifest")
      }

      return manifest.validate()
    }

    private val DEVICE_ADDRESS = Regex("([0-9A-F]{2}:){5}[0-9A-F]{2}")
    private const val MINUTES_PER_DAY = 24 * 60
    private const val ALL_DAYS = 0b1111111
    private const val MAX_FRAMES = ((LoopRange.MAX_LOOP + LoopRange.MAX_CROSSFADE) * CLIP_SAMPLE_RATE).toInt() + 1
    private val USER_SOUND_ID = Regex(
      Regex.escape(SoundLibrary.USER_ID_PREFIX) + "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}",
    )
  }
}

/**
 * A saved mix with the volumes of its [sounds] and the [speeds] in percent of those that do not play at
 * [SoundSpeed.DEFAULT].
 */
@Serializable
data class BackupPreset(
  val id: String,
  val name: String,
  val sounds: Map<String, Float>,
  val speeds: Map<String, Int> = emptyMap(),
)

@Serializable
data class BackupAlarm(
  val label: String? = null,
  val enabled: Boolean,
  val minuteOfDay: Int,
  val weeklySchedule: Int,
  val presetId: String? = null,
  val vibrate: Boolean,
)

/**
 * A user sound. [size] is the byte size of its loop file, [originalSize] that of the audio the loop was cut from, or
 * `null` when the backup holds no original. [loopStartSeconds] is where the loop starts in the original.
 */
@Serializable
data class BackupSound(
  val id: String,
  val name: String,
  val kind: UserSoundDto.Kind,
  val sourceName: String? = null,
  val frames: Int,
  val crossfadeFrames: Int,
  val createdAt: Long,
  val credit: Credit? = null,
  val loopStartSeconds: Double? = null,
  val size: Long,
  val originalSize: Long? = null,
)

/**
 * A Bluetooth device, by its [address], that plays the mix with [presetId] when it connects.
 */
@Serializable
data class BackupDevice(val address: String, val name: String, val presetId: String)

/**
 * An installed sound pack, from the built-in index or, with [repoUrl], from a GitHub repository.
 */
@Serializable
data class BackupPack(val id: String, val version: Int, val name: String, val repoUrl: String? = null)

/**
 * A setting value; exactly one of the fields is set.
 */
@Serializable
data class SettingValue(val int: Int? = null, val bool: Boolean? = null, val string: String? = null)

open class InvalidBackupException(message: String) : Exception(message)

class NewerBackupException : InvalidBackupException("written by a newer version of the app")
