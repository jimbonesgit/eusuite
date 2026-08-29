package com.eumeter.ui.capture

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.eumeter.ui.theme.ArcHigh
import com.eumeter.ui.theme.ArcLow
import com.eumeter.ui.theme.ArcMid

/**
 * The pulse scale: 1–100 picked along a warm gradient.
 *
 * This is the phone's own precise-entry control, not a desktop invention —
 * the arc under the thumb is for a one-handed sweep, but when the phone
 * needs an exact score it shows this same ArcLow→ArcMid→ArcHigh bar and
 * maps x-position to 1..100. Clicking anywhere jumps there; dragging
 * sweeps. Identical arithmetic on both platforms, so a 63 means the same
 * thing everywhere.
 */
@Composable
fun PulseScale(
    value: Int,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 56.dp,
) {
    var widthPx by remember { mutableIntStateOf(0) }

    fun scoreAt(x: Float): Int {
        if (widthPx <= 0) return value
        val t = (x / widthPx).coerceIn(0f, 1f)
        return ((t * 99f).toInt() + 1).coerceIn(1, 100)
    }

    Box(
        // Width is the CALLER's to decide — a row that puts a button beside
        // the bar needs to hand it a weight, and fillMaxWidth here would
        // overrule that.
        modifier = modifier
            .height(height)
            .clip(RoundedCornerShape(10.dp))
            .background(Brush.horizontalGradient(listOf(ArcLow, ArcMid, ArcHigh)))
            .onSizeChanged { widthPx = it.width }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    onValueChange(scoreAt(down.position.x))
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        change.consume()
                        if (!change.pressed) break
                        if (event.type == PointerEventType.Move) {
                            onValueChange(scoreAt(change.position.x))
                        }
                    }
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        if (widthPx > 0) {
            val density = LocalDensity.current
            // The marker sits where the score is, so the number and the
            // position always agree.
            val xDp = with(density) { (widthPx * (value - 1) / 99f).toDp() }
            Box(
                Modifier
                    .offset(x = xDp - 7.dp)
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(Color.White),
            )
        }
    }
}
