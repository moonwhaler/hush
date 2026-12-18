package com.nordinary.hush.testing

import android.content.Context
import android.os.ParcelFileDescriptor
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.core.content.edit
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.nordinary.hush.activity.MainActivity
import com.nordinary.hush.ext.defaultPreferences
import com.nordinary.hush.repository.SettingsRepository.HomeTab

private val context: Context get() = ApplicationProvider.getApplicationContext()

fun string(@StringRes resId: Int, vararg args: Any): String = context.getString(resId, *args)

fun launchHome(tab: HomeTab): ActivityScenario<MainActivity> {
  return ActivityScenario.launch(MainActivity.intent(context, tab))
}

fun clearSettings() {
  context.defaultPreferences().edit(commit = true) { clear() }
}

/**
 * Runs [block] with the device's animations turned on, and restores their setting.
 */
fun withAnimations(block: () -> Unit) {
  val scale = animatorScale()
  setAnimatorScale(1F)
  try {
    block()
  } finally {
    setAnimatorScale(scale)
  }
}

private fun animatorScale(): Float =
  Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1F)

private fun setAnimatorScale(scale: Float) {
  val command = "settings put global ${Settings.Global.ANIMATOR_DURATION_SCALE} $scale"
  val output = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
  ParcelFileDescriptor.AutoCloseInputStream(output).use { it.readBytes() }
}
