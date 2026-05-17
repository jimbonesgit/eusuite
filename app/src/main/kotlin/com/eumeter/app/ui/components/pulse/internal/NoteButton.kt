package com.eumeter.app.ui.components.pulse.internal

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.sqrt

private const val NOTE_DRAG_THRESHOLD_DP = 70f
private const val NOTE_FADE_FULL_DP = 60f

/**
 * Note/annotate button. Tap OR drag both open the note sheet — matching the
 * "swipe to act" philosophy used elsewhere on the bar.
 *
 * [onDragProgress] emits 0..1 during a drag (proportional to distance, up to
 * [NOTE_FADE_FULL_DP]) so the caller can fade the background for visual
 * feedback. Resets to 0 on gesture end.
 */
@Composable
fun NoteButton(
    hasRecentPulse: Boolean,
    onOpen: () -> Unit,
    onDragProgress: (Float) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val dragThresholdPx = with(LocalDensity.current) { NOTE_DRAG_THRESHOLD_DP.dp.toPx() }
    val fadeFullPx      = with(LocalDensity.current) { NOTE_FADE_FULL_DP.dp.toPx() }
    Box(
        modifier = modifier
            .size(48.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    var opened = false
                    while (true) {
                        val event  = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break

                        if (!change.pressed) {
                            if (!opened) onOpen() // tap
                            onDragProgress(0f)
                            change.consume()
                            break
                        }
                        if (event.type == PointerEventType.Move) {
                            val dx = change.position.x - down.position.x
                            val dy = change.position.y - down.position.y
                            val dist = sqrt(dx * dx + dy * dy)
                            if (!opened) {
                                onDragProgress((dist / fadeFullPx).coerceIn(0f, 1f))
                                if (dist >= dragThresholdPx) {
                                    opened = true
                                    onOpen()
                                    onDragProgress(0f) // hand off to sheet's own scrim
                                }
                            }
                            change.consume()
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector        = Icons.Outlined.Edit,
            contentDescription = "Add word",
            tint               = MaterialTheme.colorScheme.onSurfaceVariant
                .copy(alpha = if (hasRecentPulse) 1f else 0.4f),
        )
    }
}
