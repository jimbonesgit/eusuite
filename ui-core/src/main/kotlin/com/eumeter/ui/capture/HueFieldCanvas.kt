package com.eumeter.ui.capture

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

internal const val WHITE_BAND_FRAC = 0.35f  // white fades out over this fraction of ring
internal const val BLACK_BAND_FRAC = 0.55f  // black fades in over this fraction of ring
internal const val WHITE_BUFF      = 0.03f  // thin visual-only pure-white ring at inner edge

fun computeArcAngles(
    anchorX: Float,
    screenWidthPx: Float,
    outerRadiusPx: Float,
    marginPx: Float,
): Pair<Float, Float> {
    val sinLeft   = ((anchorX - marginPx) / outerRadiusPx).coerceIn(-1f, 1f)
    val halfLeft  = Math.toDegrees(asin(sinLeft.toDouble())).toFloat().coerceIn(0f, 90f)
    val sinRight  = ((screenWidthPx - marginPx - anchorX) / outerRadiusPx).coerceIn(-1f, 1f)
    val halfRight = Math.toDegrees(asin(sinRight.toDouble())).toFloat().coerceIn(0f, 90f)
    return (270f - halfLeft) to (halfLeft + halfRight)
}

fun hueArcColorAt(
    pos: Offset,
    anchor: Offset,
    innerR: Float,
    outerR: Float,
    arcStartDeg: Float,
    arcSweepDeg: Float,
): Color {
    val dx     = pos.x - anchor.x
    val dy     = pos.y - anchor.y
    val radius = sqrt(dx * dx + dy * dy).coerceIn(innerR, outerR)
    val a        = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
    val angleDeg = if (a < 0f) a + 360f else a
    val hueFrac  = ((angleDeg - arcStartDeg + 360f) % 360f / arcSweepDeg).coerceIn(0f, 1f)
    val hue      = 270f * (1f - hueFrac)
    val bandPx = (outerR - innerR) * WHITE_BAND_FRAC
    val sat    = ((radius - innerR) / bandPx).coerceIn(0f, 1f)
    val value  = ((outerR - radius) / ((outerR - innerR) * BLACK_BAND_FRAC)).coerceIn(0f, 1f)
    return hsvColor(hue, sat, value)
}

fun hueArcContains(
    pos: Offset,
    anchor: Offset,
    innerR: Float,
    outerR: Float,
    arcStartDeg: Float,
    arcSweepDeg: Float,
): Boolean {
    val dx = pos.x - anchor.x
    val dy = pos.y - anchor.y
    val r  = sqrt(dx * dx + dy * dy)
    if (r < innerR || r > outerR) return false
    val a        = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
    val angleDeg = if (a < 0f) a + 360f else a
    return (angleDeg - arcStartDeg + 360f) % 360f <= arcSweepDeg
}

@Composable
fun HueFieldCanvas(
    alpha: Float,
    anchorScreen: Offset,
    innerRadiusPx: Float,
    outerRadiusPx: Float,
    arcStartDeg: Float,
    arcSweepDeg: Float,
    thumbScreenPos: Offset,
    thumbColor: Color,
    cancelCenter: Offset = Offset.Zero,
    cancelRadiusPx: Float = 0f,
    thumbInCancelZone: Boolean = false,
    modifier: Modifier = Modifier,
) {
    if (alpha <= 0f || anchorScreen == Offset.Zero || arcSweepDeg <= 0f) return

    // Track last thumb position that was inside the arc so the indicator
    // stays visible (at last valid position) while dragging outside.
    var lastThumbPos   by remember { mutableStateOf(Offset.Zero) }
    var lastThumbColor by remember { mutableStateOf(Color.White) }
    val thumbInside = thumbScreenPos != Offset.Zero &&
        hueArcContains(thumbScreenPos, anchorScreen, innerRadiusPx, outerRadiusPx, arcStartDeg, arcSweepDeg)
    if (thumbScreenPos == Offset.Zero) {
        lastThumbPos = Offset.Zero          // gesture ended — clear
    } else if (thumbInside) {
        lastThumbPos   = thumbScreenPos
        lastThumbColor = thumbColor
    }
    val showThumbAt    = lastThumbPos
    val showThumbColor = lastThumbColor

    Canvas(modifier = modifier.fillMaxSize()) {
        val cx        = anchorScreen.x
        val cy        = anchorScreen.y
        val arcEndDeg = arcStartDeg + arcSweepDeg
        val startRad  = Math.toRadians(arcStartDeg.toDouble()).toFloat()
        val endRad    = Math.toRadians(arcEndDeg.toDouble()).toFloat()

        val arcPath = Path().apply {
            moveTo(cx + outerRadiusPx * cos(startRad), cy + outerRadiusPx * sin(startRad))
            arcTo(
                rect              = Rect(cx - outerRadiusPx, cy - outerRadiusPx,
                                         cx + outerRadiusPx, cy + outerRadiusPx),
                startAngleDegrees = arcStartDeg,
                sweepAngleDegrees = arcSweepDeg,
                forceMoveTo       = false,
            )
            lineTo(cx + innerRadiusPx * cos(endRad), cy + innerRadiusPx * sin(endRad))
            arcTo(
                rect              = Rect(cx - innerRadiusPx, cy - innerRadiusPx,
                                         cx + innerRadiusPx, cy + innerRadiusPx),
                startAngleDegrees = arcEndDeg,
                sweepAngleDegrees = -arcSweepDeg,
                forceMoveTo       = false,
            )
            close()
        }

        clipPath(arcPath) {
            // Hue sweep — transparent sentinels at 0 and 1 prevent the SweepGradient
            // wrap-around from bleeding through clip anti-aliasing at the arc edges.
            val nInner       = 16
            val totalStops   = nInner + 2
            val huePositions = FloatArray(totalStops).also { a ->
                a[0] = 0f
                for (i in 0 until nInner)
                    a[i + 1] = (arcStartDeg + i.toFloat() * arcSweepDeg / (nInner - 1)) / 360f
                a[totalStops - 1] = 1f
            }
            val hueArgb = IntArray(totalStops).also { a ->
                a[0] = Color.Transparent.toArgb()
                for (i in 0 until nInner) {
                    val hue = 270f * (1f - i.toFloat() / (nInner - 1))
                    a[i + 1] = hsvColor(hue, 1f, 1f).toArgb()
                }
                a[totalStops - 1] = Color.Transparent.toArgb()
            }
            drawRect(
                brush = Brush.sweepGradient(
                    colorStops = Array(hueArgb.size) { i ->
                        huePositions[i] to Color(hueArgb[i])
                    },
                    center = Offset(cx, cy),
                ),
                alpha = alpha,
            )

            val ringWidth  = outerRadiusPx - innerRadiusPx
            val wBandPx   = ringWidth * WHITE_BAND_FRAC
            val bBandPx   = ringWidth * BLACK_BAND_FRAC
            val innerFrac = innerRadiusPx / outerRadiusPx
            val wBandFrac = wBandPx / outerRadiusPx
            val bBandFrac = bBandPx / outerRadiusPx
            // White band: solid plateau then fades out.
            drawRect(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0f                                                      to Color.White,
                        innerFrac                                               to Color.White,
                        (innerFrac + WHITE_BUFF).coerceAtMost(1f)              to Color.White,
                        (innerFrac + WHITE_BUFF + wBandFrac).coerceAtMost(1f)  to Color.White.copy(alpha = 0f),
                        1f                                                      to Color.White.copy(alpha = 0f),
                    ),
                    center = anchorScreen,
                    radius = outerRadiusPx,
                ),
                alpha = alpha,
            )
            // Black band: transparent at mid-ring, fades to solid at outer edge.
            drawRect(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0f                                        to Color.Black.copy(alpha = 0f),
                        (1f - bBandFrac).coerceAtLeast(0f)        to Color.Black.copy(alpha = 0f),
                        1f                                        to Color.Black,
                    ),
                    center = anchorScreen,
                    radius = outerRadiusPx,
                ),
                alpha = alpha,
            )
        }

        if (showThumbAt != Offset.Zero) {
            drawCircle(color = showThumbColor, radius = 20f, center = showThumbAt, alpha = alpha)
            drawCircle(color = Color.White,    radius = 20f, center = showThumbAt,
                style = Stroke(width = 3f), alpha = alpha)
            drawCircle(color = Color.Black,    radius = 23f, center = showThumbAt,
                style = Stroke(width = 1.5f), alpha = alpha)
        }

        // Cancel button: circle just above the arc — drag/tap here to discard hue.
        if (cancelCenter != Offset.Zero && cancelRadiusPx > 0f) {
            val bgAlpha   = if (thumbInCancelZone) 0.70f else 0.50f
            val rimAlpha  = if (thumbInCancelZone) 0.90f else 0.65f
            val lineAlpha = if (thumbInCancelZone) 1.00f else 0.85f
            // Dark background ensures the ✕ is visible against any hue tint.
            drawCircle(
                color  = Color.Black.copy(alpha = alpha * bgAlpha),
                radius = cancelRadiusPx,
                center = cancelCenter,
            )
            drawCircle(
                color  = Color.White.copy(alpha = alpha * rimAlpha),
                radius = cancelRadiusPx,
                center = cancelCenter,
                style  = Stroke(width = 2f),
            )
            val r2        = cancelRadiusPx * 0.35f
            val lineColor = Color.White.copy(alpha = alpha * lineAlpha)
            drawLine(lineColor,
                Offset(cancelCenter.x - r2, cancelCenter.y - r2),
                Offset(cancelCenter.x + r2, cancelCenter.y + r2),
                strokeWidth = 3.5f, cap = StrokeCap.Round)
            drawLine(lineColor,
                Offset(cancelCenter.x + r2, cancelCenter.y - r2),
                Offset(cancelCenter.x - r2, cancelCenter.y + r2),
                strokeWidth = 3.5f, cap = StrokeCap.Round)
        }
    }
}

/**
 * HSV → RGB, hue in degrees.
 *
 * Replaces android.graphics.Color.HSVToColor, which does not exist off
 * device. Same algorithm and the same output for every input, so the hue
 * field looks identical on both platforms.
 */
fun hsvColor(hueDeg: Float, sat: Float, value: Float): Color {
    val h = ((hueDeg % 360f) + 360f) % 360f
    val c = value * sat
    val x = c * (1f - kotlin.math.abs((h / 60f) % 2f - 1f))
    val m = value - c
    val (r, g, b) = when {
        h < 60f -> Triple(c, x, 0f)
        h < 120f -> Triple(x, c, 0f)
        h < 180f -> Triple(0f, c, x)
        h < 240f -> Triple(0f, x, c)
        h < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return Color(r + m, g + m, b + m)
}

/** A fully-saturated colour at [hueDeg] — the arc's own hues, for pickers
 *  that offer discrete swatches rather than a continuous sweep. */
fun hueColor(hueDeg: Float): Color = hsvColor(hueDeg, 1f, 1f)
