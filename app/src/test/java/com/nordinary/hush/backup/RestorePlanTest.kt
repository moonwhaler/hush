package com.nordinary.hush.backup

import com.nordinary.hush.backup.BackupManifestTest.Companion.SOUND_ID
import com.nordinary.hush.backup.BackupManifestTest.Companion.manifest
import com.nordinary.hush.backup.BackupManifestTest.Companion.sound
import com.nordinary.hush.data.models.AlarmDto
import com.nordinary.hush.data.models.DeviceTriggerDto
import com.nordinary.hush.data.models.UserSoundDto
import com.nordinary.hush.models.Preset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RestorePlanTest {

  private val alpha = Preset("a", "Alpha", sortedMapOf("rain" to 0.5F))
  private val beta = Preset("b", "Beta", sortedMapOf("wind" to 0.5F))
  private val localSound = UserSoundDto(
    id = "user.11111111-2222-4333-8444-555555555555",
    name = "Local",
    kind = UserSoundDto.Kind.IMPORT,
    sourceName = null,
    fileName = "local.ogg",
    frames = 480_000,
    crossfadeFrames = 96_000,
    createdAt = 1,
  )

  private val savedSound = localSound.copy(
    id = SOUND_ID,
    fileName = "saved.ogg",
    sourceFileName = "saved.original",
    loopStartSeconds = 4.0,
  )

  private val wake =
    AlarmDto(7, "Wake", isEnabled = false, minuteOfDay = 420, weeklySchedule = 0, presetId = "a", vibrate = false)
  private val headphones = DeviceTriggerDto("AA:AA:AA:AA:AA:AA", "Headphones", "a")
  private val car = DeviceTriggerDto("CC:CC:CC:CC:CC:CC", "Car", "b")
  private val current = LibraryState(
    presets = listOf(alpha, beta),
    sounds = listOf(localSound, savedSound),
    alarms = listOf(wake),
    favourites = setOf("rain"),
    installedPacks = mapOf("forest" to 2, "sea" to 1),
    devices = listOf(headphones, car),
  )

  private val backup = manifest(listOf(sound())).copy(
    presets = listOf(
      BackupPreset("c", "Gamma", mapOf("fire" to 1F)),
      BackupPreset("a", "Alpha 2", mapOf("rain" to 1F)),
    ),
    alarms = listOf(
      BackupAlarm("Wake", enabled = true, minuteOfDay = 420, weeklySchedule = 0, presetId = "a", vibrate = true),
      BackupAlarm(null, enabled = false, minuteOfDay = 60, weeklySchedule = 1, presetId = "gone", vibrate = false),
    ),
    favourites = setOf("fire"),
    packs = listOf(BackupPack("forest", 2, "Forest"), BackupPack("sea", 2, "Sea"), BackupPack("hills", 1, "Hills")),
    devices = listOf(
      BackupDevice(headphones.address, "Phones", "c"),
      BackupDevice("DD:DD:DD:DD:DD:DD", "Speaker", "gone"),
    ),
  )

  @Test
  fun merge_keepsTheSpeedsOfBackupPresets() {
    val withSpeeds = backup.copy(presets = listOf(BackupPreset("c", "Gamma", mapOf("fire" to 1F), mapOf("fire" to 70))))
    val plan = RestorePlan.of(current, withSpeeds, RestoreMode.MERGE, mixesOnly = false)
    assertEquals(sortedMapOf("fire" to 70), plan.presets.single { it.id == "c" }.soundSpeeds)
  }

  @Test
  fun merge_keepsLocalDataAndTakesTheBackupsVersion() {
    val plan = RestorePlan.of(current, backup, RestoreMode.MERGE, mixesOnly = false)
    assertEquals(listOf("a", "b", "c"), plan.presets.map { it.id })
    assertEquals("Alpha 2", plan.presets[0].name)
    assertEquals(listOf("a"), plan.renamedPresets.map { it.id })
    assertTrue(plan.deletedPresetIds.isEmpty())
    assertTrue(plan.deletedSounds.isEmpty())
    assertEquals(setOf("rain", "fire"), plan.favourites)
  }

  @Test
  fun merge_updatesMatchingAlarmsAndAddsTheRest() {
    val plan = RestorePlan.of(current, backup, RestoreMode.MERGE, mixesOnly = false)
    assertEquals(7, plan.alarms[0].id)
    assertTrue(plan.alarms[0].isEnabled)
    assertTrue(plan.alarms[0].vibrate)
    assertEquals(0, plan.alarms[1].id)
    assertNull(plan.alarms[1].presetId)
    assertTrue(plan.deletedAlarmIds.isEmpty())
  }

  @Test
  fun merge_matchesChangedAlarmsByTimeAfterTheUnchangedOnes() {
    val pills = wake.copy(id = 8, label = "Pills", presetId = "b")
    val withAlarms = backup.copy(
      alarms = listOf(
        BackupAlarm("Medicine", enabled = true, minuteOfDay = 420, weeklySchedule = 0, presetId = "a", vibrate = true),
        BackupAlarm("Wake", enabled = true, minuteOfDay = 420, weeklySchedule = 0, presetId = "a", vibrate = true),
      ),
    )
    val state = LibraryState(current.presets, current.sounds, listOf(wake, pills), emptySet(), emptyMap())
    val plan = RestorePlan.of(state, withAlarms, RestoreMode.MERGE, mixesOnly = false)
    assertEquals(listOf(8 to "Medicine", 7 to "Wake"), plan.alarms.map { it.id to it.label })
    assertEquals("a", plan.alarms[0].presetId)
  }

  @Test
  fun replace_deletesWhatTheBackupLacks() {
    val plan = RestorePlan.of(current, backup, RestoreMode.REPLACE, mixesOnly = false)
    assertEquals(listOf("c", "a"), plan.presets.map { it.id })
    assertEquals(setOf("b"), plan.deletedPresetIds)
    assertEquals(listOf(localSound), plan.deletedSounds)
    assertEquals(setOf(7), plan.deletedAlarmIds)
    assertTrue(plan.alarms.all { it.id == 0 })
    assertEquals(setOf("fire"), plan.favourites)
  }

  @Test
  fun mixFile_leavesSoundsAlarmsAndFavouritesAlone() {
    val plan = RestorePlan.of(current, backup, RestoreMode.REPLACE, mixesOnly = true)
    assertEquals(setOf("b"), plan.deletedPresetIds)
    assertTrue(plan.sounds.isEmpty() && plan.deletedSounds.isEmpty())
    assertTrue(plan.alarms.isEmpty() && plan.deletedAlarmIds.isEmpty())
    assertEquals(current.favourites, plan.favourites)
  }

  @Test
  fun merge_takesTheBackupsDevicesAndDropsThoseWithoutMix() {
    val plan = RestorePlan.of(current, backup, RestoreMode.MERGE, mixesOnly = false)
    assertEquals(
      setOf(DeviceTriggerDto(headphones.address, "Phones", "c"), car),
      plan.devices.toSet(),
    )
  }

  @Test
  fun replace_keepsOnlyTheBackupsDevices() {
    val plan = RestorePlan.of(current, backup, RestoreMode.REPLACE, mixesOnly = false)
    assertEquals(listOf(DeviceTriggerDto(headphones.address, "Phones", "c")), plan.devices)
  }

  @Test
  fun mixFile_keepsTheDevicesOfTheRemainingMixes() {
    val plan = RestorePlan.of(current, backup, RestoreMode.REPLACE, mixesOnly = true)
    assertEquals(listOf(headphones), plan.devices)
  }

  @Test
  fun missingPacks_areAbsentOrOlder() {
    val plan = RestorePlan.of(current, backup, RestoreMode.MERGE, mixesOnly = false)
    assertEquals(listOf("sea", "hills"), plan.missingPacks.map { it.id })
  }

  @Test
  fun restoredSound_keepsTheSavedOriginalWhenTheBackupHasNone() {
    val restored = RestoredSound(sound(originalSize = null), savedSound)
    val dto = restored.toDto("new.ogg", originalFileName = null)
    assertEquals("saved.original", dto.sourceFileName)
    assertEquals(1.5, requireNotNull(dto.loopStartSeconds), 0.0)
    assertEquals(listOf("saved.ogg"), restored.replacedFileNames)
  }

  @Test
  fun restoredSound_takesTheBackupsOriginal() {
    val restored = RestoredSound(sound(originalSize = 3), savedSound)
    val dto = restored.toDto("new.ogg", "new.original")
    assertEquals("new.original", dto.sourceFileName)
    assertEquals(listOf("saved.ogg", "saved.original"), restored.replacedFileNames)
  }

  @Test
  fun restoredSound_withoutAnyOriginalHasNoLoopStart() {
    val dto = RestoredSound(sound(originalSize = null), current = null).toDto("new.ogg", null)
    assertNull(dto.sourceFileName)
    assertNull(dto.loopStartSeconds)
  }

  @Test
  fun staleAutoBackups_keepsTheNewestThreeAndLeavesOtherFiles() {
    val names = listOf(
      "hush-auto-2026-12-01-100000.zip",
      "hush-auto-2026-12-03-100000.zip",
      "hush-auto-2026-12-02-100000.zip",
      "hush-auto-2026-12-04-100000.zip",
      "hush-auto-2026-11-30-100000.zip",
      "hush-backup-2026-01-01.zip",
      "notes.txt",
    )

    assertEquals(
      listOf("hush-auto-2026-12-01-100000.zip", "hush-auto-2026-11-30-100000.zip"),
      AutoBackup.staleAutoBackups(names),
    )
  }
}
