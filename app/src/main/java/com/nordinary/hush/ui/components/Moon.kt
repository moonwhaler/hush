package com.nordinary.hush.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/**
 * A moon of which the [lit] share (0 to 1) shows, as a waning moon: full at 1, a half moon lit on the left at 0.5, a
 * thin crescent near 0. The dark part keeps a faint earthshine, and the lit part darkens towards its edge and shows
 * dark seas once the moon is large enough to tell them apart.
 */
@Composable
fun Moon(lit: Float, color: Color, modifier: Modifier = Modifier) {
  Canvas(modifier) {
    val radius = size.minDimension / 2
    val shade = Color.Black.copy(alpha = color.alpha)
    drawCircle(color.copy(alpha = color.alpha * EARTHSHINE_ALPHA), radius)
    val litPath = moonPhasePath(center, radius, lit)
    drawPath(litPath, color)
    clipPath(litPath) {
      drawCircle(
        Brush.radialGradient(
          LIMB_START to Color.Transparent,
          1F to shade.copy(alpha = shade.alpha * LIMB_ALPHA),
          center = center,
          radius = radius,
        ),
        radius,
      )

      if (size.minDimension >= MARIA_MIN_SIZE.toPx()) {
        MARIA.forEach { sea ->
          drawOval(
            color = shade.copy(alpha = shade.alpha * MARIA_ALPHA),
            topLeft = Offset(center.x + sea.left * radius, center.y + sea.top * radius),
            size = Size(sea.width * radius, sea.height * radius),
          )
        }
      }
    }
  }
}

/**
 * The signed half width of the terminator's ellipse, in radii, for a moon whose [lit] share shows: bulging to the
 * right (positive) while more than half is lit, to the left while less is. The lit area, the left half disc plus or
 * minus that half ellipse, is then [lit] of the disc.
 */
internal fun moonTerminator(lit: Float): Float = 2 * lit.coerceIn(0F, 1F) - 1

/**
 * The lit part of a moon around [center] with [radius]: its left limb as a half circle, closed by the terminator of
 * [moonTerminator].
 */
internal fun moonPhasePath(center: Offset, radius: Float, lit: Float): Path {
  val terminator = moonTerminator(lit) * radius
  return Path().apply {
    moveTo(center.x, center.y - radius)
    arcTo(Rect(center, radius), -90F, -180F, false)
    val halfWidth = abs(terminator)
    if (halfWidth < MIN_TERMINATOR_PX) {
      lineTo(center.x, center.y - radius)
    } else {
      val ellipse = Rect(center.x - halfWidth, center.y - radius, center.x + halfWidth, center.y + radius)
      arcTo(ellipse, 90F, if (terminator > 0) -180F else 180F, false)
    }
    close()
  }
}

private const val EARTHSHINE_ALPHA = 0.14F
private const val LIMB_START = 0.55F
private const val LIMB_ALPHA = 0.16F
private const val MARIA_ALPHA = 0.08F
private const val MIN_TERMINATOR_PX = 0.5F
private val MARIA_MIN_SIZE = 24.dp

private val MARIA = listOf(
  Rect(-0.62F, -0.5F, -0.06F, -0.06F),
  Rect(-0.02F, -0.62F, 0.4F, -0.28F),
  Rect(0.08F, -0.12F, 0.6F, 0.3F),
  Rect(-0.42F, 0.2F, -0.04F, 0.52F),
)
