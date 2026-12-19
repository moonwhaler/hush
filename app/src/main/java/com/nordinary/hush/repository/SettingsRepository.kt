package com.nordinary.hush.repository

import android.content.Context
import androidx.annotation.StringRes
import androidx.core.content.edit
import com.nordinary.hush.R
import com.nordinary.hush.backup.SettingValue
import com.nordinary.hush.ext.defaultPreferences
import com.nordinary.hush.ext.keyFlow
import com.nordinary.hush.ext.keysFlow
import com.nordinary.hush.ui.theme.Appearance
import com.nordinary.hush.ui.theme.ColorSource
import com.nordinary.hush.ui.theme.Contrast
import com.nordinary.hush.ui.theme.HushPalette
import com.nordinary.hush.ui.theme.NightWindow
import com.nordinary.hush.ui.theme.ThemeMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration
import kotlin.time.DurationUnit
import kotlin.time.toDuration

/**
 * [SettingsRepository] implements the data access layer for storing various user preferences.
 */
@Singleton
class SettingsRepository @Inject constructor(
  @ApplicationContext private val context: Context,
) {

  private val prefs = context.defaultPreferences()

  /**
   * Gets user setting for current app theme.
   * Returns one of [APP_THEME_LIGHT], [APP_THEME_DARK] or [APP_THEME_SYSTEM_DEFAULT]
   */
  fun getAppTheme(): Int {
    return prefs.getInt(context.getString(R.string.app_theme_key), APP_THEME_SYSTEM_DEFAULT)
  }

  /**
   * Sets user setting for current app theme.
   * @param newTheme should be one of [APP_THEME_LIGHT], [APP_THEME_DARK] or [APP_THEME_SYSTEM_DEFAULT]
   */
  fun setAppTheme(newTheme: Int) {
    prefs.edit { putInt(context.getString(R.string.app_theme_key), newTheme) }
  }

  /**
   * Returns the current value of switch preference with key [R.string.presets_as_home_screen_key].
   */
  fun shouldDisplayPresetsAsHomeScreen(): Boolean {
    return prefs.getBoolean(
      context.getString(R.string.presets_as_home_screen_key),
      context.resources.getBoolean(R.bool.presets_as_home_screen_default_value),
    )
  }

  private fun getSoundFadeInDuration(): Duration {
    return prefs.getInt(
      context.getString(R.string.sound_fade_in_duration_key),
      context.resources.getInteger(R.integer.default_fade_in_duration_seconds),
    ).toDuration(DurationUnit.SECONDS)
  }

  /**
   * Returns a [Flow] for key [R.string.sound_fade_in_duration_key] that listens for changes and
   * emits its latest value.
   */
  fun getSoundFadeInDurationAsFlow(): Flow<Duration> {
    return keyFlow(R.string.sound_fade_in_duration_key).map { getSoundFadeInDuration() }
  }

  private fun getSoundFadeOutDuration(): Duration {
    return prefs.getInt(
      context.getString(R.string.sound_fade_out_duration_key),
      context.resources.getInteger(R.integer.default_fade_out_duration_seconds),
    ).toDuration(DurationUnit.SECONDS)
  }

  /**
   * Returns a [Flow] for key [R.string.sound_fade_out_duration_key] that listens for changes and
   * emits its latest value.
   */
  fun getSoundFadeOutDurationAsFlow(): Flow<Duration> {
    return keyFlow(R.string.sound_fade_out_duration_key).map { getSoundFadeOutDuration() }
  }

  private fun shouldIgnoreAudioFocusChanges(): Boolean {
    return prefs.getBoolean(context.getString(R.string.ignore_audio_focus_changes_key), false)
  }

  /**
   * Returns a [Flow] for key [R.string.ignore_audio_focus_changes_key] that listens for changes and
   * emits its latest value.
   */
  fun shouldIgnoreAudioFocusChangesAsFlow(): Flow<Boolean> {
    return keyFlow(R.string.ignore_audio_focus_changes_key).map { shouldIgnoreAudioFocusChanges() }
  }

  private fun shouldDisplaySoundIcons(): Boolean {
    return prefs.getBoolean(
      context.getString(R.string.should_display_sound_icons_key),
      context.resources.getBoolean(R.bool.should_display_sound_icons_default_value),
    )
  }

  /**
   * Returns a [Flow] for key [R.string.should_display_sound_icons_key] that listens for changes and
   * emits its latest value.
   */
  fun shouldDisplaySoundIconsAsFlow(): Flow<Boolean> {
    return keyFlow(R.string.should_display_sound_icons_key).map { shouldDisplaySoundIcons() }
  }

  /**
   * Returns the value of switch preference with key [R.string.enable_media_buttons_key]
   */
  private fun isMediaButtonsEnabled(): Boolean {
    return prefs.getBoolean(
      context.getString(R.string.enable_media_buttons_key),
      context.resources.getBoolean(R.bool.enable_media_buttons_default_value),
    )
  }

  /**
   * Returns a [Flow] for key [R.string.enable_media_buttons_key] that listens for changes and emits
   * its latest value.
   */
  fun isMediaButtonsEnabledAsFlow(): Flow<Boolean> {
    return keyFlow(R.string.enable_media_buttons_key).map { isMediaButtonsEnabled() }
  }

  fun getAlarmRingerMaxDuration(): Duration {
    return prefs.getInt(
      context.getString(R.string.alarm_ringer_max_duration_key),
      context.resources.getInteger(R.integer.default_alarm_ringer_max_duration_minutes),
    ).toDuration(DurationUnit.MINUTES)
  }

  fun getAlarmSnoozeDuration(): Duration {
    return prefs.getInt(
      context.getString(R.string.alarm_snooze_length_key),
      context.resources.getInteger(R.integer.default_alarm_snooze_length_minutes),
    ).toDuration(DurationUnit.MINUTES)
  }

  fun getAlarmVolumeRampDuration(): Duration {
    return prefs.getInt(
      context.getString(R.string.alarm_gradually_increase_volume_key),
      context.resources.getInteger(R.integer.default_alarm_gradually_increase_volume_minutes),
    ).toDuration(DurationUnit.MINUTES)
  }

  fun getFreesoundApiKey(): String? {
    return prefs.getString(context.getString(R.string.freesound_api_key_key), null)?.trim()?.takeIf { it.isNotEmpty() }
  }

  fun setFreesoundApiKey(key: String) {
    prefs.edit { putString(context.getString(R.string.freesound_api_key_key), key.trim()) }
  }

  fun freesoundApiKeyFlow(): Flow<String?> {
    return keyFlow(R.string.freesound_api_key_key).map { getFreesoundApiKey() }
  }

  fun appearance(): Appearance {
    val default = Appearance()
    return Appearance(
      mode = when (getAppTheme()) {
        APP_THEME_LIGHT -> ThemeMode.LIGHT
        APP_THEME_DARK -> ThemeMode.DARK
        else -> ThemeMode.SYSTEM
      },
      colorSource = colorSource(),
      pureBlack = prefs.getBoolean(KEY_PURE_BLACK, false),
      contrast = Contrast.entries.getOrNull(prefs.getInt(KEY_CONTRAST, 0)) ?: Contrast.STANDARD,
      nightWindow = NightWindow(
        enabled = prefs.getBoolean(KEY_NIGHT_WINDOW, default.nightWindow.enabled),
        startMinute = prefs.getInt(KEY_NIGHT_START, default.nightWindow.startMinute),
        endMinute = prefs.getInt(KEY_NIGHT_END, default.nightWindow.endMinute),
      ),
      atmosphere = prefs.getBoolean(KEY_ATMOSPHERE, default.atmosphere),
      skyMotion = prefs.getBoolean(KEY_SKY_MOTION, default.skyMotion),
      skyFollowsTime = prefs.getBoolean(KEY_SKY_FOLLOWS_TIME, default.skyFollowsTime),
    )
  }

  fun appearanceFlow(): Flow<Appearance> {
    return prefs.keysFlow(APPEARANCE_KEYS + context.getString(R.string.app_theme_key)).map { appearance() }
  }

  fun setThemeMode(mode: ThemeMode) {
    val value = when (mode) {
      ThemeMode.LIGHT -> APP_THEME_LIGHT
      ThemeMode.DARK -> APP_THEME_DARK
      ThemeMode.SYSTEM -> APP_THEME_SYSTEM_DEFAULT
    }

    setAppTheme(value)
  }

  fun setColorSource(source: ColorSource) {
    prefs.edit {
      when (source) {
        ColorSource.Wallpaper -> putString(KEY_COLOR_SOURCE, COLOR_SOURCE_WALLPAPER)

        is ColorSource.Palette -> {
          putString(KEY_COLOR_SOURCE, COLOR_SOURCE_PALETTE)
          putString(KEY_PALETTE, source.palette.name)
        }

        is ColorSource.Custom -> {
          putString(KEY_COLOR_SOURCE, COLOR_SOURCE_CUSTOM)
          putInt(KEY_CUSTOM_PRIMARY, source.primary)
          putInt(KEY_CUSTOM_SECONDARY, source.secondary)
        }
      }
    }
  }

  fun setPureBlack(enabled: Boolean) {
    prefs.edit { putBoolean(KEY_PURE_BLACK, enabled) }
  }

  fun setContrast(contrast: Contrast) {
    prefs.edit { putInt(KEY_CONTRAST, contrast.ordinal) }
  }

  fun setNightWindow(window: NightWindow) {
    prefs.edit {
      putBoolean(KEY_NIGHT_WINDOW, window.enabled)
      putInt(KEY_NIGHT_START, window.startMinute)
      putInt(KEY_NIGHT_END, window.endMinute)
    }
  }

  fun setAtmosphere(enabled: Boolean) {
    prefs.edit { putBoolean(KEY_ATMOSPHERE, enabled) }
  }

  fun setSkyMotion(enabled: Boolean) {
    prefs.edit { putBoolean(KEY_SKY_MOTION, enabled) }
  }

  fun setSkyFollowsTime(enabled: Boolean) {
    prefs.edit { putBoolean(KEY_SKY_FOLLOWS_TIME, enabled) }
  }

  private fun colorSource(): ColorSource {
    val palette = prefs.getString(KEY_PALETTE, null)
      ?.let { name -> HushPalette.entries.find { it.name == name } }
      ?: HushPalette.NIGHT

    return when (prefs.getString(KEY_COLOR_SOURCE, null)) {
      COLOR_SOURCE_WALLPAPER -> ColorSource.Wallpaper

      COLOR_SOURCE_PALETTE -> ColorSource.Palette(palette)

      COLOR_SOURCE_CUSTOM -> ColorSource.Custom(
        primary = prefs.getInt(KEY_CUSTOM_PRIMARY, palette.seed),
        secondary = prefs.getInt(KEY_CUSTOM_SECONDARY, palette.seed),
      )

      else -> ColorSource.Palette(HushPalette.NIGHT)
    }
  }

  fun startTab(): StartTab {
    val stored = prefs.getString(KEY_START_TAB, null)?.let { name -> StartTab.entries.find { it.name == name } }
    return stored ?: if (shouldDisplayPresetsAsHomeScreen()) StartTab.PRESETS else StartTab.SOUNDS
  }

  fun startTabFlow(): Flow<StartTab> {
    return prefs.keyFlow(KEY_START_TAB).map { startTab() }
  }

  fun isIntroEnabled(): Boolean = prefs.getBoolean(KEY_INTRO, true)

  /**
   * Whether a connecting Bluetooth device plays the preset attached to it.
   */
  fun isPlayOnConnect(): Boolean = prefs.getBoolean(KEY_PLAY_ON_CONNECT, true)

  fun playOnConnectFlow(): Flow<Boolean> {
    return prefs.keyFlow(KEY_PLAY_ON_CONNECT).map { isPlayOnConnect() }
  }

  fun setPlayOnConnect(enabled: Boolean) {
    prefs.edit { putBoolean(KEY_PLAY_ON_CONNECT, enabled) }
  }

  fun introEnabledFlow(): Flow<Boolean> {
    return prefs.keyFlow(KEY_INTRO).map { isIntroEnabled() }
  }

  fun setIntroEnabled(enabled: Boolean) {
    prefs.edit { putBoolean(KEY_INTRO, enabled) }
  }

  fun setStartTab(tab: StartTab) {
    prefs.edit { putString(KEY_START_TAB, tab.name) }
  }

  /**
   * The tab to open on launch: the chosen start tab, or the tab last shown for [StartTab.LAST_USED].
   */
  fun launchTab(): HomeTab {
    return when (startTab()) {
      StartTab.SOUNDS -> HomeTab.SOUNDS

      StartTab.PRESETS -> HomeTab.PRESETS

      StartTab.LAST_USED -> prefs.getString(KEY_LAST_TAB, null)
        ?.let { name -> HomeTab.entries.find { it.name == name } }
        ?: HomeTab.SOUNDS
    }
  }

  fun setLastTab(tab: HomeTab) {
    prefs.edit { putString(KEY_LAST_TAB, tab.name) }
  }

  fun favouriteSoundsFlow(): Flow<Set<String>> {
    return prefs.keyFlow(KEY_FAVOURITE_SOUNDS).map { prefs.getStringSet(KEY_FAVOURITE_SOUNDS, null).orEmpty().toSet() }
  }

  fun setFavourite(soundId: String, favourite: Boolean) {
    val current = prefs.getStringSet(KEY_FAVOURITE_SOUNDS, null).orEmpty()
    prefs.edit { putStringSet(KEY_FAVOURITE_SOUNDS, if (favourite) current + soundId else current - soundId) }
  }

  fun favourites(): Set<String> = prefs.getStringSet(KEY_FAVOURITE_SOUNDS, null).orEmpty().toSet()

  fun setFavourites(soundIds: Set<String>) {
    prefs.edit { putStringSet(KEY_FAVOURITE_SOUNDS, soundIds) }
  }

  /**
   * The settings that a backup holds: appearance, start screen, intro, playback and alarms. Settings left at their
   * defaults are left out.
   */
  fun exportSettings(): Map<String, SettingValue> = backupKeys()
    .filterKeys(prefs::contains)
    .mapValues { (key, type) ->
      when (type) {
        is SettingType.Number -> SettingValue(int = prefs.getInt(key, 0))
        SettingType.Flag -> SettingValue(bool = prefs.getBoolean(key, false))
        SettingType.Text -> SettingValue(string = prefs.getString(key, null))
      }
    }

  /**
   * Applies settings from a backup. Keys that [exportSettings] doesn't write and values of the wrong type or
   * out of range are skipped.
   */
  fun importSettings(values: Map<String, SettingValue>) {
    val types = backupKeys()
    prefs.edit {
      values.forEach { (key, value) ->
        when (val type = types[key]) {
          is SettingType.Number -> value.int?.takeIf { it in type.range }?.let { putInt(key, it) }
          SettingType.Flag -> value.bool?.let { putBoolean(key, it) }
          SettingType.Text -> value.string?.let { putString(key, it) }
          null -> Unit
        }
      }
    }
  }

  private fun backupKeys(): Map<String, SettingType> {
    val resourceKeys = mapOf(
      R.string.app_theme_key to SettingType.Number(APP_THEME_LIGHT..APP_THEME_SYSTEM_DEFAULT),
      R.string.presets_as_home_screen_key to SettingType.Flag,
      R.string.sound_fade_in_duration_key to SettingType.Number(FADE_SECONDS),
      R.string.sound_fade_out_duration_key to SettingType.Number(FADE_SECONDS),
      R.string.ignore_audio_focus_changes_key to SettingType.Flag,
      R.string.should_display_sound_icons_key to SettingType.Flag,
      R.string.enable_media_buttons_key to SettingType.Flag,
      R.string.alarm_snooze_length_key to SettingType.Number(ALARM_MINUTES),
      R.string.alarm_ringer_max_duration_key to SettingType.Number(ALARM_MINUTES),
      R.string.alarm_gradually_increase_volume_key to SettingType.Number(ALARM_RAMP_MINUTES),
    )

    return resourceKeys.mapKeys { context.getString(it.key) } + BACKUP_KEYS
  }

  private sealed interface SettingType {
    class Number(val range: IntRange) : SettingType
    data object Flag : SettingType
    data object Text : SettingType
  }

  fun collapsedGroupsFlow(): Flow<Set<String>> {
    return prefs.keyFlow(KEY_COLLAPSED_GROUPS).map { prefs.getStringSet(KEY_COLLAPSED_GROUPS, null).orEmpty().toSet() }
  }

  fun setGroupsCollapsed(groups: Collection<String>, collapsed: Boolean) {
    val current = prefs.getStringSet(KEY_COLLAPSED_GROUPS, null).orEmpty()
    prefs.edit { putStringSet(KEY_COLLAPSED_GROUPS, if (collapsed) current + groups else current - groups.toSet()) }
  }

  fun isSoundsHintDismissedFlow(): Flow<Boolean> {
    return prefs.keyFlow(KEY_SOUNDS_HINT_DISMISSED).map { prefs.getBoolean(KEY_SOUNDS_HINT_DISMISSED, false) }
  }

  fun dismissSoundsHint() {
    prefs.edit { putBoolean(KEY_SOUNDS_HINT_DISMISSED, true) }
  }

  /**
   * Whether a sleep timer was ever set with the player's ring.
   */
  fun isTimerRingUsed(): Boolean = prefs.getBoolean(KEY_TIMER_RING_USED, false)

  fun timerRingUsedFlow(): Flow<Boolean> {
    return prefs.keyFlow(KEY_TIMER_RING_USED).map { isTimerRingUsed() }
  }

  fun setTimerRingUsed() {
    prefs.edit { putBoolean(KEY_TIMER_RING_USED, true) }
  }

  fun getSoundFadeInSeconds(): Int {
    return prefs.getInt(
      context.getString(R.string.sound_fade_in_duration_key),
      context.resources.getInteger(R.integer.default_fade_in_duration_seconds),
    )
  }

  fun getSoundFadeOutSeconds(): Int {
    return prefs.getInt(
      context.getString(R.string.sound_fade_out_duration_key),
      context.resources.getInteger(R.integer.default_fade_out_duration_seconds),
    )
  }

  fun playbackFlow(): Flow<PlaybackSettings> {
    val keys = listOf(
      R.string.sound_fade_in_duration_key,
      R.string.sound_fade_out_duration_key,
      R.string.ignore_audio_focus_changes_key,
      R.string.enable_media_buttons_key,
    ).map(context::getString)

    return prefs.keysFlow(keys).map {
      PlaybackSettings(
        fadeInSeconds = getSoundFadeInSeconds(),
        fadeOutSeconds = getSoundFadeOutSeconds(),
        ignoreAudioFocusChanges = shouldIgnoreAudioFocusChanges(),
        mediaButtons = isMediaButtonsEnabled(),
      )
    }
  }

  fun alarmsFlow(): Flow<AlarmSettings> {
    val keys = listOf(
      R.string.alarm_ringer_max_duration_key,
      R.string.alarm_snooze_length_key,
      R.string.alarm_gradually_increase_volume_key,
    ).map(context::getString)

    return prefs.keysFlow(keys).map {
      AlarmSettings(
        ringerMaxMinutes = getAlarmRingerMaxDuration().inWholeMinutes.toInt(),
        snoozeMinutes = getAlarmSnoozeDuration().inWholeMinutes.toInt(),
        volumeRampMinutes = getAlarmVolumeRampDuration().inWholeMinutes.toInt(),
      )
    }
  }

  fun setInt(@StringRes key: Int, value: Int) {
    prefs.edit { putInt(context.getString(key), value) }
  }

  fun setBoolean(@StringRes key: Int, value: Boolean) {
    prefs.edit { putBoolean(context.getString(key), value) }
  }

  private fun keyFlow(@StringRes keyStrRes: Int): Flow<String> {
    return prefs.keyFlow(context.getString(keyStrRes))
  }

  data class PlaybackSettings(
    val fadeInSeconds: Int,
    val fadeOutSeconds: Int,
    val ignoreAudioFocusChanges: Boolean,
    val mediaButtons: Boolean,
  )

  data class AlarmSettings(val ringerMaxMinutes: Int, val snoozeMinutes: Int, val volumeRampMinutes: Int)

  enum class StartTab { SOUNDS, PRESETS, LAST_USED }

  enum class HomeTab { SOUNDS, PRESETS, ALARMS }

  companion object {
    internal val FADE_SECONDS = 0..30
    internal val ALARM_MINUTES = 1..60
    internal val ALARM_RAMP_MINUTES = 0..30
    private const val MINUTES_PER_DAY = 24 * 60

    internal const val APP_THEME_LIGHT = 0
    internal const val APP_THEME_DARK = 1
    internal const val APP_THEME_SYSTEM_DEFAULT = 2

    private const val KEY_COLOR_SOURCE = "color_source"
    private const val KEY_PALETTE = "color_palette"
    private const val KEY_CUSTOM_PRIMARY = "custom_primary_color"
    private const val KEY_CUSTOM_SECONDARY = "custom_secondary_color"
    private const val KEY_PURE_BLACK = "pure_black"
    private const val KEY_CONTRAST = "contrast"
    private const val KEY_NIGHT_WINDOW = "night_window"
    private const val KEY_NIGHT_START = "night_window_start"
    private const val KEY_NIGHT_END = "night_window_end"
    private const val KEY_ATMOSPHERE = "atmosphere"
    private const val KEY_SKY_MOTION = "sky_motion"
    private const val KEY_SKY_FOLLOWS_TIME = "sky_time_of_day"
    private const val KEY_START_TAB = "start_tab"
    private const val KEY_INTRO = "intro"
    private const val KEY_PLAY_ON_CONNECT = "play_on_connect_enabled"
    private const val KEY_LAST_TAB = "last_tab"
    private const val KEY_FAVOURITE_SOUNDS = "favourite_sounds"
    private const val KEY_COLLAPSED_GROUPS = "collapsed_sound_groups"
    private const val KEY_SOUNDS_HINT_DISMISSED = "sounds_hint_dismissed"
    private const val KEY_TIMER_RING_USED = "timer_ring_used"

    private val BACKUP_KEYS = mapOf(
      KEY_COLOR_SOURCE to SettingType.Text,
      KEY_PALETTE to SettingType.Text,
      KEY_CUSTOM_PRIMARY to SettingType.Number(Int.MIN_VALUE..Int.MAX_VALUE),
      KEY_CUSTOM_SECONDARY to SettingType.Number(Int.MIN_VALUE..Int.MAX_VALUE),
      KEY_PURE_BLACK to SettingType.Flag,
      KEY_CONTRAST to SettingType.Number(Contrast.entries.indices),
      KEY_NIGHT_WINDOW to SettingType.Flag,
      KEY_NIGHT_START to SettingType.Number(0 until MINUTES_PER_DAY),
      KEY_NIGHT_END to SettingType.Number(0 until MINUTES_PER_DAY),
      KEY_ATMOSPHERE to SettingType.Flag,
      KEY_SKY_MOTION to SettingType.Flag,
      KEY_SKY_FOLLOWS_TIME to SettingType.Flag,
      KEY_START_TAB to SettingType.Text,
      KEY_INTRO to SettingType.Flag,
      KEY_PLAY_ON_CONNECT to SettingType.Flag,
    )

    private const val COLOR_SOURCE_WALLPAPER = "wallpaper"
    private const val COLOR_SOURCE_PALETTE = "palette"
    private const val COLOR_SOURCE_CUSTOM = "custom"

    private val APPEARANCE_KEYS = listOf(
      KEY_COLOR_SOURCE,
      KEY_PALETTE,
      KEY_CUSTOM_PRIMARY,
      KEY_CUSTOM_SECONDARY,
      KEY_PURE_BLACK,
      KEY_CONTRAST,
      KEY_NIGHT_WINDOW,
      KEY_NIGHT_START,
      KEY_NIGHT_END,
      KEY_ATMOSPHERE,
      KEY_SKY_MOTION,
      KEY_SKY_FOLLOWS_TIME,
    )
  }
}
