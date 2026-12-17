package com.nordinary.hush.backup

import com.nordinary.hush.data.models.AlarmDto
import com.nordinary.hush.data.models.DeviceTriggerDto
import com.nordinary.hush.data.models.UserSoundDto
import com.nordinary.hush.models.Preset

enum class RestoreMode { MERGE, REPLACE }

/**
 * The saved data before a restore. [installedPacks] maps the ids of installed packs to their versions.
 */
class LibraryState(
  val presets: List<Preset>,
  val sounds: List<UserSoundDto>,
  val alarms: List<AlarmDto>,
  val favourites: Set<String>,
  val installedPacks: Map<String, Int>,
  val devices: List<DeviceTriggerDto> = emptyList(),
)

/**
 * What restoring a backup changes. A merge keeps what the backup lacks and takes the backup's version of what both
 * hold; a replace keeps nothing. A backup of [mixesOnly] leaves the sounds, alarms, favourites and devices alone; devices of deleted mixes go
 * in every case.
 */
class RestorePlan private constructor(
  /** All mixes after the restore, in their order. */
  val presets: List<Preset>,
  val deletedPresetIds: Set<String>,
  /** Mixes that stay with a new name. */
  val renamedPresets: List<Preset>,
  val sounds: List<RestoredSound>,
  val deletedSounds: List<UserSoundDto>,
  /** Alarms to save; new ones have id 0. */
  val alarms: List<AlarmDto>,
  val deletedAlarmIds: Set<Int>,
  val favourites: Set<String>,
  /** Packs of the backup that are missing or installed in an older version. */
  val missingPacks: List<BackupPack>,
  /** All devices that play a mix after the restore. */
  val devices: List<DeviceTriggerDto>,
) {

  companion object {
    fun of(current: LibraryState, backup: BackupManifest, mode: RestoreMode, mixesOnly: Boolean): RestorePlan {
      val merge = mode == RestoreMode.MERGE
      val backupPresets = backup.presets.map {
        Preset(it.id, it.name, it.sounds.toSortedMap(), it.speeds.toSortedMap()).normalized()
      }
      val presets = if (merge) {
        val byId = backupPresets.associateBy { it.id }
        val currentIds = current.presets.mapTo(HashSet()) { it.id }
        current.presets.map { byId[it.id] ?: it } + backupPresets.filter { it.id !in currentIds }
      } else {
        backupPresets
      }

      val presetIds = presets.mapTo(HashSet()) { it.id }
      val currentNames = current.presets.associate { it.id to it.name }
      val renamed = presets.filter { preset -> currentNames[preset.id]?.let { it != preset.name } == true }
      val deletedPresetIds = currentNames.keys - presetIds
      val backupDevices = backup.devices.map { DeviceTriggerDto(it.address, it.name, it.presetId) }
      val devices = when {
        mixesOnly -> current.devices
        merge -> (current.devices.associateBy { it.address } + backupDevices.associateBy { it.address }).values
        else -> backupDevices
      }.filter { it.presetId in presetIds }

      if (mixesOnly) {
        return RestorePlan(
          presets, deletedPresetIds, renamed, emptyList(), emptyList(), emptyList(), emptySet(), current.favourites,
          emptyList(), devices,
        )
      }

      val currentSounds = current.sounds.associateBy { it.id }
      val backupSoundIds = backup.sounds.mapTo(HashSet()) { it.id }
      val alarms = backup.alarms.map { it.toDto(presetIds) }
      val savedAlarms: List<AlarmDto>
      val deletedAlarmIds: Set<Int>
      if (merge) {
        val unmatched = current.alarms.toMutableList()
        savedAlarms = alarms.map { alarm ->
          val match = unmatched.firstOrNull { it.sameTimeAs(alarm) }?.also(unmatched::remove)
          match?.copy(isEnabled = alarm.isEnabled, vibrate = alarm.vibrate) ?: alarm
        }

        deletedAlarmIds = emptySet()
      } else {
        savedAlarms = alarms
        deletedAlarmIds = current.alarms.mapTo(HashSet()) { it.id }
      }

      return RestorePlan(
        presets = presets,
        deletedPresetIds = deletedPresetIds,
        renamedPresets = renamed,
        sounds = backup.sounds.map { RestoredSound(it, currentSounds[it.id]) },
        deletedSounds = if (merge) emptyList() else current.sounds.filter { it.id !in backupSoundIds },
        alarms = savedAlarms,
        deletedAlarmIds = deletedAlarmIds,
        favourites = if (merge) current.favourites + backup.favourites else backup.favourites,
        missingPacks = backup.packs.filter { (current.installedPacks[it.id] ?: 0) < it.version },
        devices = devices,
      )
    }

    private fun BackupAlarm.toDto(presetIds: Set<String>) = AlarmDto(
      id = 0,
      label = label,
      isEnabled = enabled,
      minuteOfDay = minuteOfDay,
      weeklySchedule = weeklySchedule,
      presetId = presetId?.takeIf { it in presetIds },
      vibrate = vibrate,
    )

    private fun AlarmDto.sameTimeAs(other: AlarmDto): Boolean {
      return minuteOfDay == other.minuteOfDay && weeklySchedule == other.weeklySchedule && label == other.label &&
        presetId == other.presetId
    }
  }
}

/**
 * A sound of the backup and the saved sound with its id, if any. When the backup holds no original, the saved
 * sound's original stays.
 */
class RestoredSound(val backup: BackupSound, val current: UserSoundDto?) {

  private val keepsOriginal = backup.originalSize == null && current?.sourceFileName != null

  /**
   * The row for the restored sound, whose loop is in [fileName] and whose original from the backup, if any, is in
   * [originalFileName].
   */
  fun toDto(fileName: String, originalFileName: String?): UserSoundDto = UserSoundDto(
    id = backup.id,
    name = backup.name,
    kind = backup.kind,
    sourceName = backup.sourceName,
    fileName = fileName,
    frames = backup.frames,
    crossfadeFrames = backup.crossfadeFrames,
    createdAt = backup.createdAt,
    credit = backup.credit,
    sourceFileName = if (keepsOriginal) current?.sourceFileName else originalFileName,
    loopStartSeconds = when {
      keepsOriginal -> backup.loopStartSeconds ?: current?.loopStartSeconds
      originalFileName != null -> backup.loopStartSeconds
      else -> null
    },
  )

  /**
   * The files of the saved sound that the restored sound doesn't use.
   */
  val replacedFileNames: List<String>
    get() = listOfNotNull(current?.fileName, current?.sourceFileName?.takeUnless { keepsOriginal })
}
