package com.eumeter.app.ui.components.pulse.internal

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eumeter.app.ui.theme.ArcHigh
import com.eumeter.app.ui.theme.ArcLow
import com.eumeter.app.ui.theme.ArcMid
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

@Composable
fun PulseArcCanvas(
    value: Int,
    buttonCenter: Offset,
    gestureAlpha: Float,
    modifier: Modifier = Modifier,
    showIndicator: Boolean = true,
) {
    val textMeasurer = rememberTextMeasurer()

    Canvas(modifier = modifier.fillMaxSize().alpha(gestureAlpha)) {
        val arcRadius = min(buttonCenter.x, buttonCenter.y) * 0.82f
        val strokeWidth = 28.dp.toPx()

        // Arc: starts at bottom-left (135°) and sweeps 270° clockwise.
        val totalSweep = 270f
        // Angle along the arc where the indicator dot sits (degrees, canvas convention).
        val indicatorAngleDeg = 135f + ((value - 1) / 99f) * totalSweep
        val indicatorAngleRad = Math.toRadians(indicatorAngleDeg.toDouble()).toFloat()

        val topLeft = Offset(
            x = buttonCenter.x - arcRadius,
            y = buttonCenter.y - arcRadius,
        )

        // Background arc track
        drawArc(
            color      = Color.White.copy(alpha = 0.10f),
            startAngle = 135f,
            sweepAngle = totalSweep,
            useCenter  = false,
            topLeft    = topLeft,
            size       = Size(arcRadius * 2, arcRadius * 2),
            style      = Stroke(width = strokeWidth, cap = StrokeCap.Round),
        )

        // Gradient arc: 60 segments so color smoothly follows the arc geometry
        val segmentCount = 60
        val segmentSweep = totalSweep / segmentCount
        for (i in 0 until segmentCount) {
            val t = i.toFloat() / (segmentCount - 1).coerceAtLeast(1)
            drawArc(
                color      = arcColorForT(t),
                startAngle = 135f + i * segmentSweep,
                sweepAngle = segmentSweep + 0.5f,  // tiny overlap prevents gaps
                useCenter  = false,
                topLeft    = topLeft,
                size       = Size(arcRadius * 2, arcRadius * 2),
                style      = Stroke(width = strokeWidth, cap = StrokeCap.Butt),
            )
        }

        if (showIndicator && gestureAlpha >= 0.05f) {
            // Indicator dot and number — only when meaningfully outside cancel zone
            val dotX = buttonCenter.x + arcRadius * cos(indicatorAngleRad)
            val dotY = buttonCenter.y + arcRadius * sin(indicatorAngleRad)
            drawCircle(
                color  = Color.White,
                radius = strokeWidth * 0.65f,
                center = Offset(dotX, dotY),
            )

            // Value number
            val arcColor = arcColorForT((value - 1) / 99f)
            val labelText = value.toString()
            val measured  = textMeasurer.measure(
                text  = labelText,
                style = TextStyle(fontSize = 64.sp, color = arcColor),
            )
            drawText(
                textLayoutResult = measured,
                topLeft = Offset(
                    x = buttonCenter.x - measured.size.width / 2f,
                    y = buttonCenter.y - arcRadius * 0.55f - measured.size.height / 2f,
                ),
            )
        }
    }
}

private fun arcColorForT(t: Float): Color = when {
    t < 0.5f -> lerp(ArcLow, ArcMid, t * 2f)
    else     -> lerp(ArcMid, ArcHigh, (t - 0.5f) * 2f)
}
