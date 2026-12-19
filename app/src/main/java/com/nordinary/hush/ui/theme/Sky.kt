package com.nordinary.hush.ui.theme

import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.TopAppBarColors
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

/**
 * The colours of the sky behind the screens and of the surfaces on it. [look] is what the sky shows at this time of
 * day; [top] and [bottom] are its gradient. [star] is [Color.Unspecified] for a sky without stars. [glass] lets the
 * sky shine through cards; [pill] is opaque and covers what scrolls below the floating bars, which are milk glass
 * tinted in it when [frosted]. [dark] tells a dark sky from a light one; cards may take colours of their own on a
 * [tinted] sky. A sun stands in a [daylight] sky.
 */
data class SkyColors(
  val look: SkyLook,
  val star: Color,
  val glass: Color,
  val pill: Color,
  val frosted: Boolean,
  val dark: Boolean,
  val tinted: Boolean,
  val daylight: Boolean,
) {
  val top: Color get() = look.top
  val bottom: Color get() = look.bottom
}

/**
 * The sky of the current theme, or null when the atmosphere is off and screens are flat.
 */
val LocalSky = compositionLocalOf<SkyColors?> { null }

/**
 * The seconds the stars have moved for. Read it while drawing only.
 */
val LocalSkyTime = compositionLocalOf<FloatState> { mutableFloatStateOf(0F) }

/**
 * [LocalSky]'s glass, or [flat] when the atmosphere is off.
 */
@Composable
@ReadOnlyComposable
fun glassOr(flat: Color): Color = LocalSky.current?.glass ?: flat

/**
 * [LocalSky]'s pill colour, or [flat] when the atmosphere is off.
 */
@Composable
@ReadOnlyComposable
fun pillOr(flat: Color): Color = LocalSky.current?.pill ?: flat

/**
 * The top app bar colours of a screen on the sky: clear, also while content scrolls below it.
 */
@Composable
fun skyTopAppBarColors(): TopAppBarColors {
  if (LocalSky.current == null) return TopAppBarDefaults.topAppBarColors()
  return TopAppBarDefaults.topAppBarColors(
    containerColor = Color.Transparent,
    scrolledContainerColor = Color.Transparent,
  )
}

/**
 * The seconds the sky has moved for, advancing about [SKY_FRAMES_PER_SECOND] times a second while the screen is
 * resumed and the system plays animations.
 */
@Composable
internal fun rememberSkyTime(running: Boolean): FloatState {
  val time = remember { mutableFloatStateOf(0F) }
  val lifecycle = LocalLifecycleOwner.current.lifecycle
  LaunchedEffect(running, lifecycle) {
    if (!running || coroutineContext[MotionDurationScale]?.scaleFactor == 0F) return@LaunchedEffect
    lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
      val offset = time.floatValue
      val start = withInfiniteAnimationFrameMillis { it }
      while (true) {
        delay(1000L / SKY_FRAMES_PER_SECOND)
        time.floatValue = offset + (withInfiniteAnimationFrameMillis { it } - start) / 1000F
      }
    }
  }

  return time
}

private const val SKY_FRAMES_PER_SECOND = 15

/**
 * The sky of [scheme] at [moment], or today's night sky all day without one.
 */
internal fun skyColors(
  scheme: ColorScheme,
  dark: Boolean,
  pureBlack: Boolean,
  contrast: Contrast,
  moment: SkyMoment? = null,
): SkyColors {
  val glassAlpha = when (contrast) {
    Contrast.STANDARD -> 0.56F
    Contrast.MEDIUM -> 0.8F
    Contrast.HIGH -> 1F
  }

  return SkyColors(
    look = moment?.let { skyLook(it, scheme, dark, pureBlack) } ?: nightLook(scheme, dark, pureBlack),
    star = if (dark) Color.White else Color.Unspecified,
    glass = scheme.surfaceContainerHigh.copy(alpha = glassAlpha),
    pill = scheme.surfaceContainerHigh,
    frosted = contrast != Contrast.HIGH,
    dark = dark,
    tinted = contrast != Contrast.HIGH,
    daylight = moment?.daylight == true,
  )
}
