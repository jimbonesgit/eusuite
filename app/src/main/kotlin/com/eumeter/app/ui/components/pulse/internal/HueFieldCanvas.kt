package com.eumeter.app.ui.components.pulse.internal

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath

/**
 * Rounded-square 2D HSV panel that fades in via [alpha] while the user drags
 * from the palette button. X axis sweeps hue 0..360; Y axis goes white → pure
 * hue → black.
 *
 * [panelRect] is in root coordinates and matches the area the user pulls into.
 */
@Composable
fun HueFieldCanvas(
    alpha: Float,
    panelRect: Rect,
    thumbScreenPos: Offset,
    thumbColor: Color,
    modifier: Modifier = Modifier,
) {
    if (alpha <= 0f || panelRect.isEmpty) return
    val cornerPx = 32f * (panelRect.width / 280f).coerceIn(0.6f, 1.4f)
    Canvas(modifier = modifier.fillMaxSize()) {
        val rect = panelRect
        val rounded = RoundRect(rect, CornerRadius(cornerPx, cornerPx))
        val path = Path().apply { addRoundRect(rounded) }

        clipPath(path) {
            val hueColors = listOf(0f, 60f, 120f, 180f, 240f, 300f, 360f).map { h ->
                Color(android.graphics.Color.HSVToColor(floatArrayOf(h, 1f, 1f)))
            }
            drawRect(
                brush   = Brush.horizontalGradient(
                    colors = hueColors,
                    startX = rect.left,
                    endX   = rect.right,
                ),
                topLeft = Offset(rect.left, rect.top),
                size    = Size(rect.width, rect.height),
                alpha   = alpha,
            )
            drawRect(
                brush   = Brush.verticalGradient(
                    colorStops = arrayOf(
                        0f   to Color.White,
                        0.5f to Color.Transparent,
                        1f   to Color.Black,
                    ),
                    startY = rect.top,
                    endY   = rect.bottom,
                ),
                topLeft = Offset(rect.left, rect.top),
                size    = Size(rect.width, rect.height),
                alpha   = alpha,
            )
        }

        // Outline so the panel reads as a discrete surface
        drawRoundRect(
            color        = Color.White.copy(alpha = alpha * 0.35f),
            topLeft      = Offset(rect.left, rect.top),
            size         = Size(rect.width, rect.height),
            cornerRadius = CornerRadius(cornerPx, cornerPx),
            style        = Stroke(width = 2f),
        )

        // Thumb indicator (only when inside the panel)
        if (rect.contains(thumbScreenPos)) {
            drawCircle(color = thumbColor, radius = 24f, center = thumbScreenPos, alpha = alpha)
            drawCircle(
                color = Color.White, radius = 24f, center = thumbScreenPos,
                style = Stroke(width = 3f), alpha = alpha,
            )
            drawCircle(
                color = Color.Black, radius = 28f, center = thumbScreenPos,
                style = Stroke(width = 1.5f), alpha = alpha,
            )
        }
    }
}

/**
 * Maps a screen-space position within the hue panel to an HSV colour.
 * Y: top half = white→pure hue (sat rising); bottom half = pure hue→black.
 */
fun hueFieldColorAt(pos: Offset, panelRect: Rect): Color {
    val xFrac = ((pos.x - panelRect.left) / panelRect.width).coerceIn(0f, 1f)
    val yFrac = ((pos.y - panelRect.top) / panelRect.height).coerceIn(0f, 1f)
    val hue = xFrac * 360f
    return if (yFrac < 0.5f) {
        val sat = yFrac * 2f
        Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, 1f)))
    } else {
        val value = 1f - (yFrac - 0.5f) * 2f
        Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 1f, value)))
    }
}
