package com.nordinary.hush.backup

import com.nordinary.hush.data.AppDatabase
import com.nordinary.hush.data.models.AlarmDto
import com.nordinary.hush.data.models.UserSoundDto
import com.nordinary.hush.engine.source.recorded.PcmClip
import com.nordinary.hush.models.Preset
import com.nordinary.hush.repository.PresetRepository
import com.nordinary.hush.repository.UserSoundRepository
import com.nordinary.hush.testing.FakePlayback
import com.nordinary.hush.testing.clearSettings
import com.nordinary.hush.useraudio.OpusFileWriter
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.inject.Inject
import kotlin.math.PI
import kotlin.math.sin

@HiltAndroidTest
class BackupRestoreTest {

  @get:Rule
  val hiltRule = HiltAndroidRule(this)

  @BindValue
  @JvmField
  val controller = FakePlayback().controller

  @Inject
  lateinit var writer: BackupWriter

  @Inject
  lateinit var restorer: BackupRestorer

  @Inject
  lateinit var userSounds: UserSoundRepository

  @Inject
  lateinit var presets: PresetRepository

  @Inject
  lateinit var appDb: AppDatabase

  @Before
  fun setUp() {
    clearSettings()
    hiltRule.inject()
  }

  @Test
  fun restore_bringsBackAnEmptiedLibrary() = runBlocking {
    val soundId = addSound("Waves")
    presets.save(Preset("mix", "Mix", sortedMapOf(soundId to 0.5F)))
    appDb.alarms().save(AlarmDto(0, "Wake", false, 420, 0, "mix", false))
    val backup = backup()

    userSounds.delete(soundId)
    appDb.alarms().list().forEach { appDb.alarms().deleteById(it.id) }
    val result = restore(backup, RestoreMode.MERGE)

    assertEquals(1, result.sounds)
    val sound = requireNotNull(userSounds.get(soundId))
    assertTrue(userSounds.file(sound).exists())
    assertTrue(requireNotNull(userSounds.originalFile(sound)).exists())
    assertEquals(1.0, requireNotNull(sound.loopStartSeconds), 0.0)
    assertEquals(sortedMapOf(soundId to 0.5F), presets.get("mix")?.soundStates)
    assertEquals(listOf("Wake"), appDb.alarms().list().map { it.label })
  }

  @Test
  fun merge_keepsWhatTheBackupLacks() = runBlocking {
    presets.save(Preset("old", "Old", sortedMapOf("rain" to 0.5F)))
    val backup = backup()
    presets.save(Preset("new", "New", sortedMapOf("wind" to 0.5F)))
    val soundId = addSound("Later")

    restore(backup, RestoreMode.MERGE)
    assertEquals(listOf("old", "new"), appDb.presets().list().map { it.id })
    assertTrue(userSounds.get(soundId) != null)
  }

  @Test
  fun replace_deletesWhatTheBackupLacks() = runBlocking {
    presets.save(Preset("old", "Old", sortedMapOf("rain" to 0.5F)))
    val backup = backup()
    presets.save(Preset("new", "New", sortedMapOf("wind" to 0.5F)))
    val soundId = addSound("Later")
    val file = userSounds.file(requireNotNull(userSounds.get(soundId)))

    restore(backup, RestoreMode.REPLACE)
    assertEquals(listOf("old"), appDb.presets().list().map { it.id })
    assertNull(userSounds.get(soundId))
    assertFalse(file.exists())
  }

  @Test
  fun restore_readsExportedMixFiles() = runBlocking {
    val soundId = addSound("Kept")
    val json = """{"version":"v1","exportedAt":"-",""" +
      """"presets":[{"id":"x","name":"Exported","soundStates":{"rain":0.5}}]}"""

    val result = restore(json.toByteArray(), RestoreMode.REPLACE)
    assertEquals(1, result.presets)
    assertEquals("Exported", presets.get("x")?.name)
    assertTrue(userSounds.get(soundId) != null)
  }

  @Test(expected = InvalidBackupException::class)
  fun restore_rejectsOtherFiles(): Unit = runBlocking {
    restore("not a backup".toByteArray(), RestoreMode.MERGE)
  }

  @Test(expected = InvalidBackupException::class)
  fun restore_rejectsLargeOtherFiles(): Unit = runBlocking {
    restore(ByteArray(9 * 1024 * 1024), RestoreMode.MERGE)
  }

  @Test(expected = InvalidBackupException::class)
  fun restore_rejectsMixFilesWithoutMixes(): Unit = runBlocking {
    restore("""{"version":"v1"}""".toByteArray(), RestoreMode.MERGE)
  }

  private suspend fun backup(): ByteArray {
    return ByteArrayOutputStream().also { writer.write(it, includeOriginals = true) }.toByteArray()
  }

  private suspend fun restore(bytes: ByteArray, mode: RestoreMode): RestoreResult {
    return restorer.restore({ ByteArrayInputStream(bytes) }, mode, restoreSettings = false)
  }

  private suspend fun addSound(name: String): String {
    val sine = PcmClip(ShortArray(FRAMES * 2) { (sin(2 * PI * 220 * (it / 2) / 48_000) * 8_000).toInt().toShort() })
    return userSounds.add(
      name = name,
      kind = UserSoundDto.Kind.RECORDING,
      sourceName = null,
      crossfadeFrames = 4_800,
      original = UserSoundRepository.Original(1.0) { OpusFileWriter.write(sine, 2, it) },
    ) { file ->
      OpusFileWriter.write(sine, 2, file)
      FRAMES
    }
  }

  private companion object {
    const val FRAMES = 96_000
  }
}
