package com.eumeter.ui.capture

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The hue picker as a wheel — the desktop form of the phone's arc.
 *
 * On a phone the picker is an ARC swept around the thumb resting at the
 * screen's corner: it is that shape because of where the hand is, not
 * because a quarter-circle is the idea. The idea is hue by angle,
 * saturation and value by distance from the centre — and with a cursor,
 * which can reach anywhere, the honest form of that is the full wheel.
 *
 * The colour mapping is deliberately IDENTICAL to [hueArcColorAt]: hue runs
 * the same 270°→0° sweep, white fades out over [WHITE_BAND_FRAC] of the
 * radius and black fades in over [BLACK_BAND_FRAC]. A colour picked here and
 * one picked on the phone at the same relative position are the same colour.
 */
@Composable
fun HueWheel(
    onPick: (Color) -> Unit,
    modifier: Modifier = Modifier,
    diameter: Dp = 260.dp,
    /** The current selection, drawn as a ring so the choice is visible. */
    selected: Color? = null,
) {
    var selectedAt by remember { mutableStateOf<Offset?>(null) }

    Box(modifier.size(diameter)) {
        Canvas(
            Modifier
                .size(diameter)
                .pointerInput(Unit) {
                    detectTapGestures { pos ->
                        wheelColorAt(pos, size.width.toFloat(), size.height.toFloat())?.let {
                            selectedAt = pos
                            onPick(it)
                        }
                    }
                }
                .pointerInput(Unit) {
                    // Dragging sweeps through colours the way the phone's
                    // arc does under a thumb — the cursor just gets to start
                    // anywhere rather than at one corner.
                    detectDragGestures { change, _ ->
                        wheelColorAt(change.position, size.width.toFloat(), size.height.toFloat())
                            ?.let {
                                selectedAt = change.position
                                onPick(it)
                            }
                    }
                },
        ) {
            drawHueWheel()
            selectedAt?.let { at -> drawSelectionRing(at, selected) }
        }
    }
}

/** Hue by angle, saturation/value by radius — the arc's mapping, on a disc. */
fun wheelColorAt(pos: Offset, width: Float, height: Float): Color? {
    val cx = width / 2f
    val cy = height / 2f
    val outerR = minOf(cx, cy)
    val dx = pos.x - cx
    val dy = pos.y - cy
    val radius = sqrt(dx * dx + dy * dy)
    if (radius > outerR) return null          // outside the disc

    val a = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
    val angleDeg = if (a < 0f) a + 360f else a
    // Same 270 -> 0 sweep as the phone's arc, so the two agree.
    val hue = 270f * (1f - angleDeg / 360f)

    // Centre is white, mid-ring is the pure hue, rim goes to black — the
    // arc's white and black bands, expressed radially.
    val frac = (radius / outerR).coerceIn(0f, 1f)
    val sat = (frac / WHITE_BAND_FRAC).coerceIn(0f, 1f)
    val value = ((1f - frac) / BLACK_BAND_FRAC).coerceIn(0f, 1f)
    return hsvColor(hue, sat, value)
}

private fun DrawScope.drawHueWheel() {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val outerR = minOf(cx, cy)

    // Hue around the circumference.
    val stops = 48
    drawCircle(
        brush = Brush.sweepGradient(
            colorStops = Array(stops + 1) { i ->
                val f = i.toFloat() / stops
                f to hsvColor(270f * (1f - f), 1f, 1f)
            },
            center = Offset(cx, cy),
        ),
        radius = outerR,
        center = Offset(cx, cy),
    )
    // White at the centre fading out, then black fading in at the rim —
    // drawn as overlays so saturation and value read exactly as the
    // wheelColorAt maths computes them.
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color.White, Color.White.copy(alpha = 0f)),
            center = Offset(cx, cy),
            radius = outerR * WHITE_BAND_FRAC,
        ),
        radius = outerR,
        center = Offset(cx, cy),
    )
    drawCircle(
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                (1f - BLACK_BAND_FRAC) to Color.Black.copy(alpha = 0f),
                1f to Color.Black,
            ),
            center = Offset(cx, cy),
            radius = outerR,
        ),
        radius = outerR,
        center = Offset(cx, cy),
    )
}

private fun DrawScope.drawSelectionRing(at: Offset, selected: Color?) {
    drawCircle(color = Color.White, radius = 9f, center = at, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2f))
    drawCircle(color = Color.Black, radius = 11f, center = at, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1f))
}
