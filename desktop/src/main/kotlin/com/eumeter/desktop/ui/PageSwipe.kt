package com.eumeter.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.abs

/**
 * Sideways scrolling flips home pages — the desktop's answer to a swipe.
 *
 * On the phone the pages live in a HorizontalPager and you swipe between
 * them. A desktop has no swipe, but it has the same gesture in two everyday
 * forms: a two-finger sideways push on a trackpad, and shift+wheel on a
 * mouse. Both arrive as horizontal scroll deltas.
 *
 * THE PASS IS THE WHOLE FIX. The grid sits inside a verticalScroll, and a
 * scroll container consumes wheel events on the MAIN pass — including the
 * horizontal ones it has no use for. Listening on Main (the default) meant
 * this modifier saw nothing at all, which is why sideways scrolling did
 * nothing. The INITIAL pass runs outside-in, before any child can consume,
 * so the page flip is decided before the scroll container sees the event.
 *
 * Only horizontal deltas are claimed; vertical scrolling passes straight
 * through, so the grid still scrolls as it should.
 *
 * [THRESHOLD] exists because trackpads emit a continuous stream of small
 * deltas rather than one discrete event: without accumulating, a single
 * push would race through every page at once. The accumulator resets on
 * direction change so a flick back the other way responds immediately
 * instead of first paying off the previous direction's debt. A mouse wheel
 * reports whole notches and is acted on at once — spinning a wheel to reach
 * a trackpad-sized threshold would feel broken.
 */
private const val THRESHOLD = 120f

/** Mouse wheels report whole notches; trackpads report small fractions. */
private const val WHEEL_NOTCH = 1f

/** Accumulated horizontal travel between flips. */
private class SwipeTravel {
    private var travel = 0f

    /** The page step this delta completes: -1, 0 or +1. */
    fun feed(dx: Float): Int {
        if (abs(dx) >= WHEEL_NOTCH) {
            travel = 0f
            return if (dx > 0f) 1 else -1
        }
        if (travel != 0f && (dx > 0f) != (travel > 0f)) travel = 0f
        travel += dx
        if (abs(travel) < THRESHOLD) return 0
        val step = if (travel > 0f) 1 else -1
        travel = 0f
        return step
    }
}

fun Modifier.pageSwipe(
    enabled: Boolean,
    /** -1 = previous page, +1 = next page. */
    onFlip: (Int) -> Unit,
): Modifier = composed {
    if (!enabled) return@composed this

    val flip by rememberUpdatedState(onFlip)
    // Survives recomposition: a per-lambda accumulator would reset mid-push
    // and never reach the threshold on a trackpad.
    val travel = remember { SwipeTravel() }

    // A plain awaitPointerEventScope loop, NOT awaitEachGesture: a scroll
    // never produces a pointer-down, so gating on awaitFirstDown would sit
    // there forever and no wheel or trackpad push would ever be seen.
    this.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.type != PointerEventType.Scroll) continue
                val dx = event.changes.fold(0f) { sum, c -> sum + c.scrollDelta.x }
                if (dx == 0f) continue   // vertical scroll belongs to the grid

                val step = travel.feed(dx)
                if (step != 0) {
                    flip(step)
                    // Claim it, so the scroll container underneath does not
                    // also act on the same push.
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
