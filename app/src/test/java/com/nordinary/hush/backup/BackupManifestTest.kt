package com.nordinary.hush.backup

import com.nordinary.hush.data.models.UserSoundDto
import com.nordinary.hush.models.Credit
import org.junit.Assert.assertEquals
import org.junit.Test

class BackupManifestTest {

  @Test
  fun parse_readsWhatWasWritten() {
    val manifest = manifest(
      sounds = listOf(sound(credit = Credit("Rain", "someone", "CC0", "https://l", "https://u"))),
    ).copy(
      presets = listOf(BackupPreset("a", "Alpha", mapOf("rain" to 0.5F), mapOf("rain" to 75))),
      alarms = listOf(BackupAlarm("Wake", true, 420, 0b0111110, "a", vibrate = true)),
      favourites = setOf("rain"),
      settings = mapOf("contrast" to SettingValue(int = 1), "intro" to SettingValue(bool = false)),
      packs = listOf(BackupPack("forest", 2, "Forest", "https://github.com/a/b")),
      devices = listOf(BackupDevice("AA:BB:CC:DD:EE:FF", "Headphones", "a")),
    )

    val json = BackupManifest.JSON.encodeToString(BackupManifest.serializer(), manifest)
    assertEquals(manifest, BackupManifest.parse(json))
  }

  @Test
  fun parse_ignoresUnknownKeys() {
    val json = """{"format":1,"appVersion":"1.4.0","createdAt":5,"later":true}"""
    assertEquals(5L, BackupManifest.parse(json).createdAt)
  }

  @Test(expected = NewerBackupException::class)
  fun parse_rejectsNewerFormats() {
    BackupManifest.parse("""{"format":2,"appVersion":"9.0.0","createdAt":5}""")
  }

  @Test(expected = InvalidBackupException::class)
  fun parse_rejectsOtherJson() {
    BackupManifest.parse("""{"version":"v1","presets":[]}""")
  }

  @Test(expected = InvalidBackupException::class)
  fun validate_rejectsIdsThatAreNotUserSoundIds() {
    manifest(sounds = listOf(sound(id = "user.../../escape"))).validate()
  }

  @Test(expected = InvalidBackupException::class)
  fun validate_rejectsHugeFrameCounts() {
    manifest(sounds = listOf(sound(frames = Int.MAX_VALUE))).validate()
  }

  @Test(expected = InvalidBackupException::class)
  fun validate_rejectsRepeatedSounds() {
    manifest(sounds = listOf(sound(), sound())).validate()
  }

  @Test(expected = InvalidBackupException::class)
  fun validate_rejectsVolumesOutOfRange() {
    manifest().copy(presets = listOf(BackupPreset("a", "Alpha", mapOf("rain" to 2F)))).validate()
  }

  @Test(expected = InvalidBackupException::class)
  fun validate_rejectsSpeedsOutOfRange() {
    manifest().copy(presets = listOf(BackupPreset("a", "Alpha", mapOf("rain" to 1F), mapOf("rain" to 200)))).validate()
  }

  @Test(expected = InvalidBackupException::class)
  fun validate_rejectsSpeedsOfSoundsOutsideTheMix() {
    manifest().copy(presets = listOf(BackupPreset("a", "Alpha", mapOf("rain" to 1F), mapOf("wind" to 75)))).validate()
  }

  @Test(expected = InvalidBackupException::class)
  fun validate_rejectsCrossfadesLongerThanHalfTheSound() {
    manifest(listOf(sound(frames = 191_999))).validate()
  }

  @Test
  fun parse_readsPresetsWithoutSpeeds() {
    val json = """{"format":1,"appVersion":"1.4.0","createdAt":5,""" +
      """"presets":[{"id":"a","name":"A","sounds":{"rain":1.0}}]}"""
    assertEquals(emptyMap<String, Int>(), BackupManifest.parse(json).presets.single().speeds)
  }

  @Test
  fun parse_readsManifestsWithoutDevices() {
    val json = """{"format":1,"appVersion":"1.3.2","createdAt":5}"""
    assertEquals(emptyList<BackupDevice>(), BackupManifest.parse(json).devices)
  }

  @Test(expected = InvalidBackupException::class)
  fun validate_rejectsRepeatedDevices() {
    val device = BackupDevice("AA:BB:CC:DD:EE:FF", "Headphones", "a")
    manifest().copy(devices = listOf(device, device.copy(presetId = "b"))).validate()
  }

  @Test(expected = InvalidBackupException::class)
  fun validate_rejectsMalformedDeviceAddresses() {
    manifest().copy(devices = listOf(BackupDevice("not-an-address", "Headphones", "a"))).validate()
  }

  companion object {
    const val SOUND_ID = "user.0b5e7a52-6c1d-4f63-9a64-2f4e0c3f9b11"

    fun manifest(sounds: List<BackupSound> = emptyList()) = BackupManifest(
      format = BackupManifest.FORMAT,
      appVersion = "1.4.0",
      createdAt = 1_000,
      sounds = sounds,
    )

    fun sound(
      id: String = SOUND_ID,
      frames: Int = 480_000,
      originalSize: Long? = null,
      credit: Credit? = null,
    ) = BackupSound(
      id = id,
      name = "Rain",
      kind = UserSoundDto.Kind.RECORDING,
      frames = frames,
      crossfadeFrames = 96_000,
      createdAt = 2_000,
      credit = credit,
      loopStartSeconds = 1.5,
      size = 3,
      originalSize = originalSize,
    )
  }
}
