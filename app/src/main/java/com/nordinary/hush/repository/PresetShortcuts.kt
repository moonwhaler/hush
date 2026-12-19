package com.nordinary.hush.repository

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.nordinary.hush.AppDispatchers
import com.nordinary.hush.R
import com.nordinary.hush.activity.PresetShortcutHandlerActivity
import com.nordinary.hush.models.Preset
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Puts presets in the launcher: as app shortcuts, which share the preset's id, and as pinned home screen shortcuts.
 */
@Singleton
class PresetShortcuts @Inject constructor(
  @ApplicationContext private val context: Context,
  private val appDispatchers: AppDispatchers,
) {

  private val _appShortcutIds = MutableStateFlow(emptySet<String>())

  /**
   * The ids of the presets in the app shortcuts, as of the last change or [refresh].
   */
  val appShortcutIds: StateFlow<Set<String>> = _appShortcutIds.asStateFlow()

  suspend fun refresh() {
    _appShortcutIds.value = withContext(appDispatchers.io) {
      ShortcutManagerCompat.getDynamicShortcuts(context).mapTo(mutableSetOf()) { it.id }
    }
  }

  /**
   * Adds [preset] to the app shortcuts. The launcher drops the lowest ranked shortcut when the app has too many.
   */
  suspend fun addAppShortcut(preset: Preset) {
    withContext(appDispatchers.io) { ShortcutManagerCompat.pushDynamicShortcut(context, build(preset.id, preset)) }
    refresh()
  }

  suspend fun removeAppShortcut(presetId: String) {
    withContext(appDispatchers.io) { ShortcutManagerCompat.removeDynamicShortcuts(context, listOf(presetId)) }
    refresh()
  }

  suspend fun removeAllAppShortcuts() {
    withContext(appDispatchers.io) { ShortcutManagerCompat.removeAllDynamicShortcuts(context) }
    refresh()
  }

  /**
   * Asks the launcher to pin a shortcut to [preset] to the home screen.
   *
   * @return `false` if the launcher doesn't support pinned shortcuts or refused the request.
   */
  fun pin(preset: Preset): Boolean {
    return ShortcutManagerCompat.isRequestPinShortcutSupported(context) &&
      ShortcutManagerCompat.requestPinShortcut(context, build(UUID.randomUUID().toString(), preset), null)
  }

  /**
   * Gives the shortcuts to [preset] its current name.
   */
  suspend fun rename(preset: Preset): Unit = withContext(appDispatchers.io) {
    val updated = shortcutsTo(listOf(preset.id)).map { build(it.id, preset) }
    if (updated.isNotEmpty()) ShortcutManagerCompat.updateShortcuts(context, updated)
  }

  /**
   * Removes the app shortcuts to the deleted presets with [presetIds] and disables their pinned shortcuts.
   */
  suspend fun remove(presetIds: Collection<String>) {
    if (presetIds.isEmpty()) return
    withContext(appDispatchers.io) {
      ShortcutManagerCompat.removeDynamicShortcuts(context, presetIds.toList())
      val pinned = shortcutsTo(presetIds).map { it.id }
      if (pinned.isNotEmpty()) {
        ShortcutManagerCompat.disableShortcuts(context, pinned, context.getString(R.string.preset_does_not_exist))
      }
    }

    refresh()
  }

  /**
   * Whether an app or home screen shortcut leads to the preset with [presetId].
   */
  suspend fun hasShortcuts(presetId: String): Boolean = withContext(appDispatchers.io) {
    shortcutsTo(listOf(presetId)).isNotEmpty()
  }

  private fun shortcutsTo(presetIds: Collection<String>): List<ShortcutInfoCompat> {
    return ShortcutManagerCompat
      .getShortcuts(context, ShortcutManagerCompat.FLAG_MATCH_DYNAMIC or ShortcutManagerCompat.FLAG_MATCH_PINNED)
      .filter { it.intent.getStringExtra(PresetShortcutHandlerActivity.EXTRA_PRESET_ID) in presetIds }
  }

  private fun build(id: String, preset: Preset): ShortcutInfoCompat {
    return ShortcutInfoCompat.Builder(context, id)
      .setShortLabel(preset.name)
      .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_preset_shortcut))
      .setIntent(
        Intent(context, PresetShortcutHandlerActivity::class.java)
          .setAction(Intent.ACTION_VIEW)
          .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
          .putExtra(PresetShortcutHandlerActivity.EXTRA_SHORTCUT_ID, id)
          .putExtra(PresetShortcutHandlerActivity.EXTRA_PRESET_ID, preset.id),
      )
      .build()
  }
}
