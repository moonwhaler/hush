package com.nordinary.hush.data

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.DeleteTable
import androidx.room.RoomDatabase
import androidx.room.migration.AutoMigrationSpec
import androidx.sqlite.db.SupportSQLiteDatabase
import com.nordinary.hush.data.models.AlarmDto
import com.nordinary.hush.data.models.DeviceTriggerDto
import com.nordinary.hush.data.models.PresetDto
import com.nordinary.hush.data.models.UserSoundDto

@Database(
  entities = [
    AlarmDto::class,
    DeviceTriggerDto::class,
    PresetDto::class,
    UserSoundDto::class,
  ],
  version = 9,
  autoMigrations = [
    AutoMigration(from = 1, to = 2, spec = AppDatabase.DropSoundLibrary::class),
    AutoMigration(from = 2, to = 3),
    AutoMigration(from = 3, to = 4),
    AutoMigration(from = 4, to = 5, spec = AppDatabase.RankPresets::class),
    AutoMigration(from = 5, to = 6),
    AutoMigration(from = 6, to = 7),
    AutoMigration(from = 7, to = 8),
    AutoMigration(from = 8, to = 9),
  ],
)
abstract class AppDatabase : RoomDatabase() {

  abstract fun alarms(): AlarmDao

  abstract fun deviceTriggers(): DeviceTriggerDao

  abstract fun presets(): PresetDao

  abstract fun userSounds(): UserSoundDao

  @DeleteTable(tableName = "sound_group")
  @DeleteTable(tableName = "sound_metadata")
  @DeleteTable(tableName = "sound_segment")
  @DeleteTable(tableName = "sound_source")
  @DeleteTable(tableName = "sounds_tags")
  @DeleteTable(tableName = "sound_tag")
  class DropSoundLibrary : AutoMigrationSpec

  /**
   * Orders the presets by name in the new sort order column.
   */
  class RankPresets : AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) {
      db.execSQL(
        "UPDATE preset SET sort_order = (SELECT COUNT(*) FROM preset AS other " +
          "WHERE other.name < preset.name OR (other.name = preset.name AND other.id < preset.id))",
      )
    }
  }
}
