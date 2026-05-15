package com.eumeter.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.eumeter.app.ui.theme.LogoAmber
import com.eumeter.app.ui.theme.LogoOrange
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Eumeter brand logo: a rounded lowercase "e" letterform with an orange→amber
 * gradient, surrounded by a crown of graduated dots above the glyph.
 *
 * All geometry is proportional to [size], so the logo renders crisply at any scale.
 *
 * Tunable parameters
 * ------------------
 * @param alpha            Overall opacity of the rendered logo (0–1). Default 1.
 * @param arcRadiusScale   Arc centre-radius as a fraction of [size]. Default 0.36.
 * @param strokeScale      Stroke width as a fraction of [size]. Default 0.105.
 * @param arcGapDegrees    Width of the right-side opening of the "e". Default 62°.
 * @param crossbarReach    How far right the crossbar extends across the diameter (0–1).
 *                         0 = left wall, 1 = right wall. Default 0.70.
 * @param dotCount         Number of dots in the crown. Default 6.
 * @param dotOrbitScale    Crown orbit radius as a multiple of [arcRadiusScale] × [size].
 *                         Default 1.35.
 * @param dotMinScale      Smallest dot radius as a fraction of stroke width. Default 0.18.
 * @param dotMaxScale      Largest dot radius (end dots) as a fraction of stroke width. Default 0.38.
 * @param crownStartDeg    Angle of the leftmost dot in Compose canvas convention
 *                         (0° = right, clockwise-positive). Default 185°.
 * @param crownEndDeg      Angle of the rightmost dot. Default 345°.
 * @param innerRotationDeg Rotation of the e arc + crossbar relative to the dots,
 *                         in degrees counter-clockwise. Default 50°.
 */
@Composable
fun EumeterLogo(
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
    alpha: Float = 1f,
    arcRadiusScale: Float  = 0.36f,
    strokeScale: Float     = 0.105f,
    arcGapDegrees: Float   = 62f,
    crossbarReach: Float   = 0.70f,
    dotCount: Int          = 6,
    dotOrbitScale: Float   = 1.35f,
    dotMinScale: Float     = 0.18f,
    dotMaxScale: Float     = 0.38f,
    crownStartDeg: Float   = 185f,
    crownEndDeg: Float     = 345f,
    innerRotationDeg: Float = 50f,
) {
    Canvas(modifier = modifier.size(size).alpha(alpha)) {
        val d  = this.size.minDimension
        val cx = this.size.width  / 2f
        val cy = this.size.height / 2f
        val sw = d * strokeScale
        val r  = d * arcRadiusScale

        // Horizontal gradient anchors — shared by arc, crossbar, and dots
        val gradLeft  = Offset(cx - r, cy)
        val gradRight = Offset(cx + r, cy)

        fun horizontalGradient() = Brush.linearGradient(
            colors = listOf(LogoOrange, LogoAmber),
            start  = gradLeft,
            end    = gradRight,
        )

        // ── "e" body arc + crossbar (rotated independently of the crown dots) ──
        withTransform({ rotate(-innerRotationDeg, pivot = Offset(cx, cy)) }) {
            val halfGap = arcGapDegrees / 2f
            drawArc(
                brush      = horizontalGradient(),
                startAngle = halfGap,
                sweepAngle = 360f - arcGapDegrees,
                useCenter  = false,
                topLeft    = Offset(cx - r, cy - r),
                size       = Size(r * 2f, r * 2f),
                style      = Stroke(width = sw, cap = StrokeCap.Round),
            )

            val barLeft  = cx - r
            val barRight = barLeft + r * 2f * crossbarReach
            drawLine(
                brush       = horizontalGradient(),
                start       = Offset(barLeft,  cy),
                end         = Offset(barRight, cy),
                strokeWidth = sw,
                cap         = StrokeCap.Round,
            )
        }

        // ── crown dots ──────────────────────────────────────────────────────
        // Dots arc from crownStartDeg → crownEndDeg (clockwise, through 270° = top).
        // Size is largest at the ends (t=0, t=1) and smallest near the top (t=0.5).
        val orbitR    = r * dotOrbitScale
        val angleSpan = crownEndDeg - crownStartDeg

        repeat(dotCount) { i ->
            val t = if (dotCount > 1) i.toFloat() / (dotCount - 1) else 0.5f

            val angleDeg = crownStartDeg + t * angleSpan
            val angleRad = angleDeg * (PI / 180.0)

            val dotX = cx + orbitR * cos(angleRad).toFloat()
            val dotY = cy + orbitR * sin(angleRad).toFloat()

            // Cosine sizing: sizeT = 1 at ends, 0 at top (t = 0.5)
            val sizeT  = 1f - sin(t * PI.toFloat())
            val dotR   = sw * (dotMinScale + sizeT * (dotMaxScale - dotMinScale))

            // Sample the horizontal gradient at the dot's x position
            val colorT = ((dotX - (cx - r)) / (r * 2f)).coerceIn(0f, 1f)
            val dotColor = lerpColor(LogoOrange, LogoAmber, colorT)

            drawCircle(
                color  = dotColor,
                radius = dotR,
                center = Offset(dotX, dotY),
            )
        }
    }
}

private fun lerpColor(a: Color, b: Color, t: Float) = Color(
    red   = a.red   + (b.red   - a.red)   * t,
    green = a.green + (b.green - a.green) * t,
    blue  = a.blue  + (b.blue  - a.blue)  * t,
    alpha = 1f,
)

