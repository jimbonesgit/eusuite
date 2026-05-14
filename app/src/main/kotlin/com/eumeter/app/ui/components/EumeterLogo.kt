package com.eumeter.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.eumeter.app.ui.theme.ArcHigh
import com.eumeter.app.ui.theme.ArcLow
import com.eumeter.app.ui.theme.ArcMid

/**
 * The eumeter logo: a lowercase "e" where the crossbar acts as a gauge needle.
 * The whole letterform is tilted so the needle points toward the gap in the arc,
 * reading as "pegged at maximum."
 *
 * @param tiltDegrees  Clockwise rotation of the whole glyph. Default (35°) places
 *                     the needle in the upper-right quadrant — tune to taste.
 */
@Composable
fun EumeterLogo(
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
    tiltDegrees: Float = 35f,
) {
    Canvas(modifier = modifier.size(size)) {
        val sw     = this.size.minDimension * 0.11f
        val r      = this.size.minDimension / 2f - sw
        val cx     = this.size.width  / 2f
        val cy     = this.size.height / 2f
        val pivot  = Offset(cx, cy)

        val gradient = Brush.sweepGradient(
            colorStops = arrayOf(
                0.00f to ArcLow,
                0.50f to ArcMid,
                1.00f to ArcHigh,
            ),
            center = pivot,
        )

        rotate(degrees = tiltDegrees, pivot = pivot) {
            // Body arc — 300° sweep, 60° gap at the right (opening of the "e")
            drawArc(
                brush      = gradient,
                startAngle = 30f,
                sweepAngle = 300f,
                useCenter  = false,
                topLeft    = Offset(cx - r, cy - r),
                size       = Size(r * 2f, r * 2f),
                style      = Stroke(width = sw, cap = StrokeCap.Round),
            )

            // Crossbar — the needle; runs from the left wall past centre
            drawLine(
                brush = Brush.horizontalGradient(
                    colors = listOf(ArcLow, ArcHigh),
                    startX = cx - r,
                    endX   = cx + r * 0.6f,
                ),
                start       = Offset(cx - r, cy),
                end         = Offset(cx + r * 0.6f, cy),
                strokeWidth = sw,
                cap         = StrokeCap.Round,
            )
        }
    }
}
