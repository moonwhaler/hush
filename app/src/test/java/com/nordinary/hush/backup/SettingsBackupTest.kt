package com.nordinary.hush.backup

import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import com.nordinary.hush.R
import com.nordinary.hush.ext.defaultPreferences
import com.nordinary.hush.repository.SettingsRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SettingsBackupTest {

  private val context = ApplicationProvider.getApplicationContext<Context>()
  private val prefs = context.defaultPreferences()
  private val settings = SettingsRepository(context)

  @Before
  fun setUp() {
    prefs.edit(commit = true) { clear() }
  }

  @Test
  fun exportSettings_leavesOutTheApiKeyAndUiState() {
    prefs.edit(commit = true) {
      putInt(context.getString(R.string.sound_fade_in_duration_key), 7)
      putBoolean("pure_black", true)
      putString(context.getString(R.string.freesound_api_key_key), "secret")
      putString("last_tab", "ALARMS")
    }

    assertEquals(
      mapOf(
        context.getString(R.string.sound_fade_in_duration_key) to SettingValue(int = 7),
        "pure_black" to SettingValue(bool = true),
      ),
      settings.exportSettings(),
    )
  }

  @Test
  fun exportSettings_includesPlayOnConnect() {
    settings.setPlayOnConnect(false)
    assertEquals(mapOf("play_on_connect_enabled" to SettingValue(bool = false)), settings.exportSettings())
  }

  @Test
  fun importSettings_skipsUnknownKeysAndWrongTypes() {
    settings.importSettings(
      mapOf(
        context.getString(R.string.sound_fade_out_duration_key) to SettingValue(int = 9),
        "contrast" to SettingValue(string = "high"),
        context.getString(R.string.freesound_api_key_key) to SettingValue(string = "stolen"),
      ),
    )

    assertEquals(9, settings.getSoundFadeOutSeconds())
    assertFalse(prefs.contains("contrast"))
    assertFalse(prefs.contains(context.getString(R.string.freesound_api_key_key)))
  }

  @Test
  fun importSettings_skipsNumbersOutOfRange() {
    val snoozeKey = context.getString(R.string.alarm_snooze_length_key)
    settings.importSettings(
      mapOf(
        snoozeKey to SettingValue(int = -5),
        "contrast" to SettingValue(int = 99),
        "night_window_start" to SettingValue(int = 1440),
        "night_window_end" to SettingValue(int = 1439),
      ),
    )

    assertEquals(setOf("night_window_end"), prefs.all.keys)
  }
}
