package com.eumeter.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.abs

/**
 * Sideways scrolling flips home pages — the desktop's answer to a swipe.
 *
 * On the phone the pages live in a HorizontalPager and you swipe between
 * them. A desktop has no swipe, but it has the same gesture in two everyday
 * forms: a two-finger sideways push on a trackpad, and shift+wheel on a
 * mouse. Both arrive as horizontal scroll deltas, so both work here.
 *
 * [THRESHOLD] exists because trackpads emit a continuous stream of small
 * deltas rather than one discrete event: without accumulating, a single
 * push would race through every page at once. The accumulator resets on
 * direction change so a flick back the other way responds immediately
 * instead of first paying off the previous direction's debt.
 */
private const val THRESHOLD = 120f

fun Modifier.pageSwipe(
    enabled: Boolean,
    /** -1 = previous page, +1 = next page. */
    onFlip: (Int) -> Unit,
): Modifier = composed {
    if (!enabled) return@composed this

    val flip by rememberUpdatedState(onFlip)
    var accumulated by remember { mutableStateOf(0f) }

    // A plain awaitPointerEventScope loop, NOT awaitEachGesture: a scroll
    // never produces a pointer-down, so gating on awaitFirstDown would sit
    // there forever and no wheel or trackpad push would ever be seen.
    this.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                if (event.type != PointerEventType.Scroll) continue
                val dx = event.changes.fold(0f) { sum, c -> sum + c.scrollDelta.x }
                if (dx == 0f) continue   // vertical scroll belongs to the grid

                // A reversal starts a fresh count — don't make the user
                // undo the previous direction before the new one registers.
                if (accumulated != 0f && (dx > 0f) != (accumulated > 0f)) accumulated = 0f
                accumulated += dx

                if (abs(accumulated) >= THRESHOLD) {
                    flip(if (accumulated > 0f) 1 else -1)
                    accumulated = 0f
                    event.changes.forEach { it.consume() }
                }
            }
        }
    }
}

/**
 * Left/Right arrows flip home pages too.
 *
 * Scrolling is the direct analogue of a swipe, but a keyboard is how a lot
 * of desktop use actually happens, and arrows are what a launcher-like grid
 * is expected to answer to. Installed only while the home grid is showing
 * (the Hotkeys handler is global, so anything registered here must clean up
 * after itself) and deliberately UNMODIFIED: Ctrl+PageUp/Down already means
 * "switch tab", so page flipping must not shadow it.
 */
@Composable
fun PageArrowKeys(enabled: Boolean, onFlip: (Int) -> Unit) {
    val flip by rememberUpdatedState(onFlip)
    DisposableEffect(enabled) {
        if (!enabled) return@DisposableEffect onDispose { }
        val previous = Hotkeys.handler
        Hotkeys.handler = handler@{ e ->
            val handled = e.type == KeyEventType.KeyDown &&
                !e.isCtrlPressed && !e.isAltPressed && !e.isMetaPressed &&
                when (e.key) {
                    Key.DirectionLeft -> { flip(-1); true }
                    Key.DirectionRight -> { flip(1); true }
                    else -> false
                }
            // Anything we don't claim still reaches the app's own shortcuts.
            handled || previous?.invoke(e) ?: false
        }
        onDispose { Hotkeys.handler = previous }
    }
}
