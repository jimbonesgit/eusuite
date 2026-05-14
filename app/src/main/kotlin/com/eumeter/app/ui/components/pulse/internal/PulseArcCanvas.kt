package com.eumeter.app.ui.components.pulse.internal

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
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
import kotlin.math.min

@Composable
fun PulseArcCanvas(
    value: Int,
    buttonCenter: Offset,
    modifier: Modifier = Modifier,
) {
    val textMeasurer = rememberTextMeasurer()
    val arcColor = arcColorForValue(value)

    Canvas(modifier = modifier.fillMaxSize()) {
        val arcRadius = min(buttonCenter.x, buttonCenter.y) * 0.82f
        val strokeWidth = 28.dp.toPx()

        // Arc starts at bottom-left (-135°) and sweeps 270° clockwise.
        // The filled portion reflects the current value (1–100 → 0–270°).
        val totalSweep = 270f
        val valueSweep = ((value - 1) / 99f) * totalSweep

        val topLeft = Offset(
            x = buttonCenter.x - arcRadius,
            y = buttonCenter.y - arcRadius,
        )

        // Background arc track
        drawArc(
            color      = Color.White.copy(alpha = 0.08f),
            startAngle = 135f,
            sweepAngle = totalSweep,
            useCenter  = false,
            topLeft    = topLeft,
            size       = Size(arcRadius * 2, arcRadius * 2),
            style      = Stroke(width = strokeWidth, cap = StrokeCap.Round),
        )

        // Filled arc — warm color gradient via sweep
        if (valueSweep > 0f) {
            drawArc(
                brush      = Brush.sweepGradient(
                    colorStops = arrayOf(
                        0f    to ArcLow,
                        0.5f  to ArcMid,
                        1f    to ArcHigh,
                    ),
                    center = buttonCenter,
                ),
                startAngle = 135f,
                sweepAngle = valueSweep,
                useCenter  = false,
                topLeft    = topLeft,
                size       = Size(arcRadius * 2, arcRadius * 2),
                style      = Stroke(width = strokeWidth, cap = StrokeCap.Round),
            )
        }

        // Value number — large, above the button center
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

private fun arcColorForValue(value: Int): Color {
    val t = (value - 1) / 99f
    return when {
        t < 0.5f -> lerp(ArcLow, ArcMid, t * 2f)
        else     -> lerp(ArcMid, ArcHigh, (t - 0.5f) * 2f)
    }
}
