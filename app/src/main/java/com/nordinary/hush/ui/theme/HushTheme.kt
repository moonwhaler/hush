package com.nordinary.hush.ui.theme

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamicColorScheme
import com.nordinary.hush.R
import com.nordinary.hush.ui.components.rememberMinuteOfDay
import kotlinx.coroutines.delay
import java.time.LocalTime

@Composable
fun HushTheme(appearance: Appearance, content: @Composable () -> Unit) {
  val dark = isDarkTheme(appearance)
  val scheme = rememberColorScheme(appearance, dark)
  val followsTime = appearance.atmosphere && appearance.skyFollowsTime && appearance.contrast != Contrast.HIGH
  val minuteOfDay = rememberMinuteOfDay(running = followsTime)
  val moment = if (followsTime) skyMoment(minuteOfDay) else null
  val sky = remember(scheme, appearance.atmosphere, appearance.contrast, dark, moment) {
    if (appearance.atmosphere) skyColors(scheme, dark, appearance.pureBlack, appearance.contrast, moment) else null
  }

  MaterialExpressiveTheme(
    colorScheme = scheme,
    motionScheme = MotionScheme.standard(),
    typography = if (appearance.atmosphere) SkyTypography else Typography(),
  ) {
    CompositionLocalProvider(
      LocalSky provides sky,
      LocalSkyTime provides rememberSkyTime(running = sky != null && appearance.skyMotion),
      content = content,
    )
  }
}

/**
 * The serif of the night-sky look's headings and of the app's name in the intro.
 */
internal val Fraunces = FontFamily(
  listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold).map { weight ->
    Font(
      R.font.fraunces,
      weight = weight,
      variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
    )
  },
)

/**
 * The type scale with serif headings.
 */
private val SkyTypography = Typography().run {
  fun TextStyle.serif() = copy(fontFamily = Fraunces)
  copy(
    displayLarge = displayLarge.serif(),
    displayMedium = displayMedium.serif(),
    displaySmall = displaySmall.serif(),
    headlineLarge = headlineLarge.serif(),
    headlineMedium = headlineMedium.serif(),
    headlineSmall = headlineSmall.serif(),
    titleLarge = titleLarge.serif(),
    displayLargeEmphasized = displayLargeEmphasized.serif(),
    displayMediumEmphasized = displayMediumEmphasized.serif(),
    displaySmallEmphasized = displaySmallEmphasized.serif(),
    headlineLargeEmphasized = headlineLargeEmphasized.serif(),
    headlineMediumEmphasized = headlineMediumEmphasized.serif(),
    headlineSmallEmphasized = headlineSmallEmphasized.serif(),
    titleLargeEmphasized = titleLargeEmphasized.serif(),
  )
}

@Composable
fun isDarkTheme(appearance: Appearance): Boolean {
  val minuteOfDay = rememberMinuteOfDay(running = appearance.nightWindow.enabled)
  return appearance.isDark(isSystemInDarkTheme(), minuteOfDay)
}

@Composable
private fun rememberColorScheme(appearance: Appearance, dark: Boolean): ColorScheme {
  val context = LocalContext.current
  return remember(appearance.colorSource, appearance.contrast, appearance.pureBlack, dark) {
    colorScheme(context, appearance, dark)
  }
}

private fun colorScheme(context: Context, appearance: Appearance, dark: Boolean): ColorScheme {
  val scheme = when (val source = appearance.colorSource) {
    ColorSource.Wallpaper -> if (appearance.contrast == Contrast.STANDARD) {
      if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
      seedColorScheme(
        primary = context.getColor(android.R.color.system_accent1_500),
        secondary = context.getColor(android.R.color.system_accent2_500),
        dark = dark,
        contrast = appearance.contrast,
        style = PaletteStyle.TonalSpot,
      )
    }

    is ColorSource.Palette -> seedColorScheme(
      source.palette.seed,
      null,
      dark,
      appearance.contrast,
      PaletteStyle.TonalSpot,
    )

    is ColorSource.Custom -> seedColorScheme(
      source.primary,
      source.secondary,
      dark,
      appearance.contrast,
      PaletteStyle.Fidelity,
    )
  }

  return if (dark && appearance.pureBlack) scheme.toPureBlack() else scheme
}

internal fun seedColorScheme(
  primary: Int,
  secondary: Int?,
  dark: Boolean,
  contrast: Contrast,
  style: PaletteStyle,
): ColorScheme {
  return dynamicColorScheme(
    seedColor = Color(primary),
    isDark = dark,
    secondary = secondary?.let(::Color),
    style = style,
    contrastLevel = contrast.level,
  )
}

/**
 * Turns the background and lowest surfaces black and darkens the containers, so cards stay distinguishable.
 */
internal fun ColorScheme.toPureBlack(): ColorScheme {
  fun darker(color: Color) = lerp(color, Color.Black, 0.35F)
  return copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceDim = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = darker(surfaceContainerLow),
    surfaceContainer = darker(surfaceContainer),
    surfaceContainerHigh = darker(surfaceContainerHigh),
    surfaceContainerHighest = darker(surfaceContainerHighest),
  )
}
