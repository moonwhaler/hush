package com.nordinary.hush.data

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppDatabaseMigrationTest {

  @get:Rule
  val helper = MigrationTestHelper(
    InstrumentationRegistry.getInstrumentation(),
    AppDatabase::class.java,
    listOf(AppDatabase.DropSoundLibrary(), AppDatabase.RankPresets()),
    FrameworkSQLiteOpenHelperFactory(),
  )

  @Test
  fun migrate1To2_keepsPresetsAndAlarmsAndDropsSoundLibrary() {
    helper.createDatabase(DB_NAME, 1).use { db ->
      db.execSQL("INSERT INTO preset (id, name, soundStatesJson) VALUES ('p1', 'Rain', '{\"rain\":1.0}')")
      db.execSQL(
        "INSERT INTO alarm (label, isEnabled, minuteOfDay, weeklySchedule, presetId, vibrate) " +
          "VALUES ('Wake up', 1, 420, 31, 'p1', 1)",
      )
      db.execSQL("INSERT INTO sound_group (id, name) VALUES ('nature', 'Nature')")
    }

    helper.runMigrationsAndValidate(DB_NAME, 2, true).use { db ->
      db.query("SELECT name, soundStatesJson FROM preset").use {
        it.moveToFirst()
        assertEquals("Rain", it.getString(0))
        assertEquals("{\"rain\":1.0}", it.getString(1))
      }

      db.query("SELECT presetId FROM alarm").use {
        it.moveToFirst()
        assertEquals("p1", it.getString(0))
      }

      db.query("SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name LIKE 'sound%'").use {
        it.moveToFirst()
        assertEquals(0, it.getInt(0))
      }
    }
  }

  @Test
  fun migrate2To3_keepsPresetsAndAddsUserSounds() {
    helper.createDatabase(DB_NAME, 2).use { db ->
      db.execSQL("INSERT INTO preset (id, name, soundStatesJson) VALUES ('p1', 'Rain', '{\"texture.rain\":1.0}')")
    }

    helper.runMigrationsAndValidate(DB_NAME, 3, true).use { db ->
      db.query("SELECT name FROM preset").use {
        it.moveToFirst()
        assertEquals("Rain", it.getString(0))
      }

      db.query("SELECT COUNT(*) FROM user_sound").use {
        it.moveToFirst()
        assertEquals(0, it.getInt(0))
      }
    }
  }

  @Test
  fun migrate3To4_keepsUserSoundsWithoutCredit() {
    helper.createDatabase(DB_NAME, 3).use { db ->
      db.execSQL(
        "INSERT INTO user_sound (id, name, kind, sourceName, fileName, frames, crossfadeFrames, createdAt) " +
          "VALUES ('user.a', 'Rain', 'IMPORT', 'rain.mp3', 'a.ogg', 96000, 4800, 1)",
      )
    }

    helper.runMigrationsAndValidate(DB_NAME, 4, true).use { db ->
      db.query("SELECT name, credit_title FROM user_sound").use {
        it.moveToFirst()
        assertEquals("Rain", it.getString(0))
        assertTrue(it.isNull(1))
      }
    }
  }

  @Test
  fun migrate4To5_ordersPresetsByName() {
    helper.createDatabase(DB_NAME, 4).use { db ->
      listOf("p1" to "Rain", "p2" to "Fire", "p3" to "Ocean", "p4" to "Fire").forEach { (id, name) ->
        db.execSQL("INSERT INTO preset (id, name, soundStatesJson) VALUES ('$id', '$name', '{}')")
      }
    }

    helper.runMigrationsAndValidate(DB_NAME, 5, true).use { db ->
      db.query("SELECT id FROM preset ORDER BY sort_order").use {
        val ids = buildList { while (it.moveToNext()) add(it.getString(0)) }
        assertEquals(listOf("p2", "p4", "p3", "p1"), ids)
      }
    }
  }

  @Test
  fun migrate5To6_keepsUserSoundsWithoutOriginal() {
    helper.createDatabase(DB_NAME, 5).use { db ->
      db.execSQL(
        "INSERT INTO user_sound (id, name, kind, sourceName, fileName, frames, crossfadeFrames, createdAt) " +
          "VALUES ('user.a', 'Rain', 'IMPORT', 'rain.mp3', 'a.ogg', 96000, 4800, 1)",
      )
    }

    helper.runMigrationsAndValidate(DB_NAME, 6, true).use { db ->
      db.query("SELECT name, sourceFileName, loopStartSeconds FROM user_sound").use {
        it.moveToFirst()
        assertEquals("Rain", it.getString(0))
        assertTrue(it.isNull(1))
        assertTrue(it.isNull(2))
      }
    }
  }

  @Test
  fun migrate6To7_keepsPresetsAndAddsDeviceTriggers() {
    helper.createDatabase(DB_NAME, 6).use { db ->
      db.execSQL("INSERT INTO preset (id, name, soundStatesJson) VALUES ('p1', 'Rain', '{}')")
    }

    helper.runMigrationsAndValidate(DB_NAME, 7, true).use { db ->
      db.execSQL("INSERT INTO device_trigger (address, name, preset_id) VALUES ('AA:AA:AA:AA:AA:AA', 'Car', 'p1')")
      db.query("SELECT name FROM device_trigger WHERE preset_id = 'p1'").use {
        it.moveToFirst()
        assertEquals("Car", it.getString(0))
      }
    }
  }

  @Test
  fun migrate7To8_givesPresetsNoSpeeds() {
    helper.createDatabase(DB_NAME, 7).use { db ->
      db.execSQL("INSERT INTO preset (id, name, soundStatesJson, sort_order) VALUES ('p1', 'Rain', '{}', 0)")
    }

    helper.runMigrationsAndValidate(DB_NAME, 8, true).use { db ->
      db.query("SELECT sound_speeds_json FROM preset WHERE id = 'p1'").use {
        it.moveToFirst()
        assertEquals("{}", it.getString(0))
      }
    }
  }

  @Test
  fun migrate8To9_keepsAlarmsWithoutSnooze() {
    helper.createDatabase(DB_NAME, 8).use { db ->
      db.execSQL(
        "INSERT INTO alarm (label, isEnabled, minuteOfDay, weeklySchedule, presetId, vibrate) " +
          "VALUES ('Wake up', 1, 420, 31, 'p1', 1)",
      )
    }

    helper.runMigrationsAndValidate(DB_NAME, 9, true).use { db ->
      db.query("SELECT label, snoozedUntilMillis FROM alarm").use {
        it.moveToFirst()
        assertEquals("Wake up", it.getString(0))
        assertTrue(it.isNull(1))
      }
    }
  }

  private companion object {
    const val DB_NAME = "migration-test"
  }
}
