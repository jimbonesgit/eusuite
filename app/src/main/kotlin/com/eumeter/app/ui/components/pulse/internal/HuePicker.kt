package com.eumeter.app.ui.components.pulse.internal

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * HSV color picker.
 *
 * Layout:
 *  - Saturation/Value square (2D pad) — top
 *  - Hue slider — below
 *  - Preview swatch
 *
 * [initialColor] seeds the picker; [onColorChange] fires continuously while
 * the user adjusts. The caller is responsible for "Save" semantics.
 */
@Composable
fun HuePicker(
    initialColor: Color,
    onColorChange: (Color) -> Unit,
    modifier: Modifier = Modifier,
) {
    val initHsv = remember(initialColor) {
        val argb = initialColor.toArgb()
        val out = FloatArray(3)
        android.graphics.Color.colorToHSV(argb, out)
        out
    }
    var hue by remember { mutableFloatStateOf(initHsv[0]) }
    var sat by remember { mutableFloatStateOf(initHsv[1]) }
    var value by remember { mutableFloatStateOf(initHsv[2]) }

    val current = remember(hue, sat, value) {
        Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, value)))
    }

    // Emit on every change.
    androidx.compose.runtime.LaunchedEffect(current) { onColorChange(current) }

    Column(
        modifier            = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Saturation/Value square
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.4f)
                .clip(RoundedCornerShape(12.dp))
                .pointerInput(Unit) {
                    detectTapGestures { pos ->
                        sat   = (pos.x / size.width).coerceIn(0f, 1f)
                        value = 1f - (pos.y / size.height).coerceIn(0f, 1f)
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        sat   = (change.position.x / size.width).coerceIn(0f, 1f)
                        value = 1f - (change.position.y / size.height).coerceIn(0f, 1f)
                    }
                },
        ) {
            val hueColor = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 1f, 1f)))
            // Saturation gradient (white → hue colour) left-to-right
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.dp)
                    .then(Modifier),
            )
            Canvas(modifier = Modifier.fillMaxWidth().aspectRatio(1.4f)) {
                drawRect(
                    brush = Brush.horizontalGradient(listOf(Color.White, hueColor)),
                )
                drawRect(
                    brush = Brush.verticalGradient(listOf(Color.Transparent, Color.Black)),
                )
                // Indicator crosshair
                val cx = sat * size.width
                val cy = (1f - value) * size.height
                drawCircle(
                    color  = Color.White,
                    radius = 10f,
                    center = Offset(cx, cy),
                    style  = androidx.compose.ui.graphics.drawscope.Stroke(width = 3f),
                )
                drawCircle(
                    color  = Color.Black,
                    radius = 10f,
                    center = Offset(cx, cy),
                    style  = androidx.compose.ui.graphics.drawscope.Stroke(width = 1f),
                )
            }
        }

        // Hue slider
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp)
                .clip(RoundedCornerShape(18.dp))
                .pointerInput(Unit) {
                    detectTapGestures { pos ->
                        hue = (pos.x / size.width).coerceIn(0f, 1f) * 360f
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        hue = (change.position.x / size.width).coerceIn(0f, 1f) * 360f
                    }
                },
        ) {
            Canvas(modifier = Modifier.fillMaxWidth().height(36.dp)) {
                val hueColors = listOf(0f, 60f, 120f, 180f, 240f, 300f, 360f).map {
                    Color(android.graphics.Color.HSVToColor(floatArrayOf(it, 1f, 1f)))
                }
                drawRect(brush = Brush.horizontalGradient(hueColors))
                // Indicator
                val x = (hue / 360f) * size.width
                drawLine(
                    color = Color.White,
                    start = Offset(x, 0f),
                    end   = Offset(x, size.height),
                    strokeWidth = 4f,
                )
                drawLine(
                    color = Color.Black,
                    start = Offset(x, 0f),
                    end   = Offset(x, size.height),
                    strokeWidth = 1.5f,
                )
            }
        }

        // Preview row: large swatch + hex label
        Row(
            verticalAlignment     = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier              = Modifier.fillMaxWidth(),
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(current),
            )
            androidx.compose.material3.Text(
                text  = "#%02X%02X%02X".format(
                    (current.red * 255).roundToInt(),
                    (current.green * 255).roundToInt(),
                    (current.blue * 255).roundToInt(),
                ),
                style = androidx.compose.material3.MaterialTheme.typography.bodyLarge,
                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurface,
            )
        }

        Box(modifier = Modifier.padding(0.dp))
    }
}
