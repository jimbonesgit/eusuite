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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.sqrt

private const val NOTE_DRAG_THRESHOLD_DP = 70f
private const val NOTE_FADE_FULL_DP = 60f

/**
 * Note / annotate button. Supports three directional drags and a tap:
 *
 *  - **Drag** (distance ≥ threshold) → [onDragMenuReveal] fires (options overlay appears),
 *    then on release → [onDragReleaseAt] fires with the absolute screen position so
 *    the caller can hit-test which option the thumb landed on. *    During drag (after reveal), [onDragUpdate] fires on every move with the current
 *    absolute position so the caller can highlight the nearest option live. *  - **Tap** (no threshold reached) → [onTap] (expand radial menu inline)
 *
 * [onDragProgress] emits 0..1 during a drag (proportional to distance) so the
 * caller can show visual feedback. Resets to 0 on gesture end.
 *
 * [onButtonPositioned] reports the button's centre in root-composable coordinates
 * so the caller can anchor the radial-menu overlay at the right position.
 */
@Composable
fun NoteButton(
    hasRecentPulse: Boolean,
    onTap: () -> Unit,
    onDragMenuReveal: () -> Unit,
    onDragUpdate: (screenPos: Offset) -> Unit = {},
    onDragReleaseAt: (screenPos: Offset, velPxPerMs: Float) -> Unit,
    onButtonPositioned: (Offset) -> Unit = {},
    onDragProgress: (Float) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val dragThresholdPx = with(LocalDensity.current) { NOTE_DRAG_THRESHOLD_DP.dp.toPx() }
    val fadeFullPx      = with(LocalDensity.current) { NOTE_FADE_FULL_DP.dp.toPx() }
    var buttonCenterInRoot by remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier = modifier
            .size(48.dp)
            .onGloballyPositioned { coords ->
                val p = coords.positionInRoot()
                val s = coords.size
                val center = Offset(p.x + s.width / 2f, p.y + s.height / 2f)
                buttonCenterInRoot = center
                onButtonPositioned(center)
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    var menuRevealed   = false
                    var revealTimeMs   = 0L
                    var revealLocalPos = Offset.Zero
                    while (true) {
                        val event  = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            if (menuRevealed) {
                                // Compute velocity from the reveal moment to release
                                val elapsed = System.currentTimeMillis() - revealTimeMs
                                val vdx     = change.position.x - revealLocalPos.x
                                val vdy     = change.position.y - revealLocalPos.y
                                val vdist   = sqrt(vdx * vdx + vdy * vdy)
                                val vel     = if (elapsed > 0L) vdist / elapsed else 0f
                                val dx = change.position.x - down.position.x
                                val dy = change.position.y - down.position.y
                                onDragReleaseAt(buttonCenterInRoot + Offset(dx, dy), vel)
                            } else {
                                onTap()
                            }
                            onDragProgress(0f)
                            change.consume()
                            break
                        }
                        if (event.type == PointerEventType.Move) {
                            val dx   = change.position.x - down.position.x
                            val dy   = change.position.y - down.position.y
                            val dist = sqrt(dx * dx + dy * dy)
                            if (!menuRevealed) {
                                onDragProgress((dist / fadeFullPx).coerceIn(0f, 1f))
                                if (dist >= dragThresholdPx) {
                                    menuRevealed   = true
                                    revealTimeMs   = System.currentTimeMillis()
                                    revealLocalPos = change.position
                                    onDragMenuReveal()
                                    onDragProgress(0f)
                                }
                            } else {
                                onDragUpdate(buttonCenterInRoot + Offset(dx, dy))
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
            contentDescription = "Add entry",
            tint               = MaterialTheme.colorScheme.onSurfaceVariant
                .copy(alpha = if (hasRecentPulse) 1f else 0.4f),
        )
    }
}

