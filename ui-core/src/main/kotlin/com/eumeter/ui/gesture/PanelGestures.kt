package com.eumeter.ui.gesture

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.withTimeout

/**
 * Implementation of the single-pointer state machine from docs/GESTURE_SPEC.md §1.
 *
 * Every transition is time × drift only. The machine emits [PanelGestureEvent]s
 * and is guaranteed to finish each pointer-down with exactly one terminal event.
 *
 * The machine itself is platform-neutral: every threshold it reads comes
 * from [dialect], so touch and mouse share one set of meanings and differ
 * only in timing and slop. [PointerDialect.Touch] is the mobile reference
 * feel, and is the default — passing nothing preserves it exactly.
 */
@Composable
fun Modifier.panelGestures(
    key: Any? = Unit,
    dialect: PointerDialect = LocalPointerDialect.current,
    handler: (PanelGestureEvent) -> Unit,
): Modifier {
    // ALWAYS THE CURRENT HANDLER. pointerInput restarts only when its keys
    // change, so capturing the handler parameter directly froze the FIRST
    // composition's lambda chain — which on desktop closed over the first
    // frame's latestEntries, so every boolean toggle after the first
    // re-computed "next" from stale state and logged the SAME value again:
    // dead clicks that only revived when the panel left and re-entered
    // composition. The machine must dispatch into whatever the panel wired
    // LAST, never what it wired first.
    val onEvent by rememberUpdatedState(handler)
    // WHERE THE PANEL IS ON SCREEN, kept current without recomposing. A
    // finger resting on a panel that a list scrolls (or a pager swipes)
    // moves WITH it, so its drift in the panel's own coordinates stays near
    // zero — and a slow scroll, stopped while still held, used to become a
    // hold and open edit mode (Jim, 2026-10-31: "once a scroll has
    // started … it will never be a hold in the same press").
    val rootPos = androidx.compose.runtime.remember { floatArrayOf(0f, 0f) }
    return this.onGloballyPositioned { c ->
        val p = c.positionInRoot(); rootPos[0] = p.x; rootPos[1] = p.y
    }.pointerInput(key, dialect) {
    val density: Density = this
    val tapMaxDriftPx   = with(density) { dialect.tapMaxDriftDp.toPx() }
    val dragActivatePx  = with(density) { dialect.dragActivateDp.toPx() }
    val dragCommitPx    = with(density) { dialect.dragCommitDp.toPx() }

    awaitEachGesture {
        // ── DOWN ──────────────────────────────────────────────────────────
        val down = awaitPanelDown()
        // SECONDARY CLICK OPENS EDIT — the contract PointerDialect declares
        // (SECONDARY_CLICK_OPENS_EDIT) and the dialect test asserts, made
        // real here. On a pointing device the right button IS the direct
        // route to what a long-press means; and it must never fall through
        // the machine as an ordinary press — a right-click resolving as Tap
        // would LOG DATA, which is the worst possible reading of a button
        // whose universal meaning is "show me options". The press is
        // consumed to the end so nothing else can interpret it. Touch has
        // no secondary button, so the mobile feel is untouched by
        // construction.
        // The middle button is the same shape of thing: one meaning ("open
        // aside"), decided at the press, consumed to the end.
        val aside = currentEvent.buttons.isTertiaryPressed
        if (currentEvent.buttons.isSecondaryPressed || aside) {
            down.consume()
            onEvent(if (aside) PanelGestureEvent.AltOpen else PanelGestureEvent.EditMode)
            while (true) {
                val ev = awaitPointerEvent()
                val ch = ev.changes.firstOrNull { it.id == down.id } ?: continue
                ch.consume()
                if (!ch.pressed) break
            }
            return@awaitEachGesture
        }
        // Immediate press feedback: the panel may show a cue NOW, without
        // waiting for the tap/double-tap disambiguation window to settle.
        onEvent(PanelGestureEvent.Down)
        val downPos     = down.position
        val rootAtDown  = Offset(rootPos[0], rootPos[1])
        // Carried by a scroll/swipe past a tap's wobble: no longer a hold.
        fun carried() = (Offset(rootPos[0], rootPos[1]) - rootAtDown).getDistance() > tapMaxDriftPx
        val downTimeMs  = System.currentTimeMillis()
        var maxDriftPx  = 0f
        var state       = MachineState.PRESSING
        var editEmitted = false

        // Loop until terminal. Every iteration: compute the next timeout that
        // could drive a state transition, await one pointer event or timeout,
        // then advance the state machine.
        // Busy-spin guard (see below): once an expired deadline produces no
        // transition, its guard can never fire on time alone — park on real
        // pointer events instead of recomputing a 0ms timeout forever.
        var parkOnEvents = false
        while (true) {
            val elapsed = System.currentTimeMillis() - downTimeMs

            // What deadline could trigger a transition next?
            val nextDeadlineMs: Long = when {
                parkOnEvents -> Long.MAX_VALUE
                else -> when (state) {
                    MachineState.PRESSING       -> minOf(dialect.holdOverlayMs, dialect.tapMaxMs + 1)
                    MachineState.OVERLAY_OPEN   -> dialect.holdEditMs
                    else                        -> Long.MAX_VALUE
                }
            }
            val timeoutMs = (nextDeadlineMs - elapsed).coerceAtLeast(0L)

            val event: PointerEvent? = when {
                nextDeadlineMs == Long.MAX_VALUE -> awaitPointerEvent()
                timeoutMs == 0L                   -> null
                else -> try {
                    withTimeout(timeoutMs) { awaitPointerEvent() }
                } catch (_: PointerEventTimeoutCancellationException) { null }
            }

            val nowMs = System.currentTimeMillis() - downTimeMs

            // The panel moved under the finger: a scroll had it. Never a
            // hold, an overlay or edit mode in this press.
            if ((state == MachineState.PRESSING || state == MachineState.OVERLAY_OPEN) && carried()) {
                onEvent(if (state == MachineState.OVERLAY_OPEN) PanelGestureEvent.OverlayCancel else PanelGestureEvent.Cancel)
                // Sit out the rest of the press, interpreting nothing.
                while (true) {
                    val ev = awaitPointerEvent()
                    if (ev.changes.none { it.pressed }) break
                }
                return@awaitEachGesture
            }

            if (event == null) {
                // Timeout-driven transition.
                val stateBeforeTimeout = state
                when (state) {
                    MachineState.PRESSING -> {
                        if (nowMs >= dialect.holdOverlayMs) {
                            state = MachineState.OVERLAY_OPEN
                            onEvent(PanelGestureEvent.OverlayOpen(downPos))
                        }
                        // (TAP_MAX_MS passing while still down does nothing on
                        //  its own; the gesture is no longer a candidate tap,
                        //  but it can still become Overlay/Edit/Drag.)
                    }
                    MachineState.OVERLAY_OPEN -> {
                        if (nowMs >= dialect.holdEditMs && !editEmitted) {
                            editEmitted = true
                            state = MachineState.EDIT_PENDING
                            onEvent(PanelGestureEvent.EditMode)
                        }
                    }
                    else -> { /* no time-driven transitions */ }
                }
                // A timeout that moved nothing would loop with ZERO suspension
                // points — a permanent main-thread spin (the only way this app
                // can hard-freeze forever). Never allow it.
                parkOnEvents = state == stateBeforeTimeout
                continue
            }
            parkOnEvents = false

            val change = event.changes.firstOrNull { it.id == down.id }
            if (change == null) {
                // Second pointer arrived — §2.7: cancel the first.
                if (event.changes.any { it.id != down.id && it.pressed }) {
                    onEvent(PanelGestureEvent.Cancel)
                    return@awaitEachGesture
                }
                continue
            }

            // Parent stole (pager / scroll consumed the change) — §2.1 / §2.4.
            if (change.isConsumed) {
                onEvent(PanelGestureEvent.Cancel)
                return@awaitEachGesture
            }

            val drift = (change.position - downPos).getDistance()
            if (drift > maxDriftPx) maxDriftPx = drift
            val totalDrift = change.position - downPos

            // Once the machine has claimed the gesture (overlay drag or
            // edit-pending), consume changes so parent pager / scroll cannot
            // steal mid-interaction.
            if (state == MachineState.OVERLAY_DRAG || state == MachineState.EDIT_PENDING) {
                change.consume()
            }

            if (!change.pressed) {
                // ── UP — resolve to a terminal ──────────────────────────
                when (state) {
                    MachineState.PRESSING -> {
                        if (nowMs <= dialect.tapMaxMs && maxDriftPx <= tapMaxDriftPx) {
                            // Candidate tap. Hold it for the double-tap window:
                            // a second qualifying tap becomes DoubleTap; any
                            // other second gesture lets the single Tap stand.
                            val second = try {
                                withTimeout(dialect.doubleTapMs) { awaitFirstDownInternal() }
                            } catch (_: PointerEventTimeoutCancellationException) { null }
                            if (second == null) {
                                onEvent(PanelGestureEvent.Tap)
                                return@awaitEachGesture
                            }
                            val secondDownPos  = second.position
                            val secondDownTime = System.currentTimeMillis()
                            var secondDrift    = 0f
                            while (true) {
                                val remaining = dialect.tapMaxMs - (System.currentTimeMillis() - secondDownTime)
                                val ev2 = if (remaining <= 0L) null else try {
                                    withTimeout(remaining) { awaitPointerEvent() }
                                } catch (_: PointerEventTimeoutCancellationException) { null }
                                if (ev2 == null) {
                                    // Second press held past the tap window
                                    // (tap-then-hold): the first tap stands,
                                    // the held press is dropped.
                                    onEvent(PanelGestureEvent.Tap)
                                    return@awaitEachGesture
                                }
                                val ch2 = ev2.changes.firstOrNull { it.id == second.id } ?: continue
                                if (ch2.isConsumed) {
                                    onEvent(PanelGestureEvent.Tap)
                                    return@awaitEachGesture
                                }
                                val d2 = (ch2.position - secondDownPos).getDistance()
                                if (d2 > secondDrift) secondDrift = d2
                                if (!ch2.pressed) {
                                    if (secondDrift <= tapMaxDriftPx) onEvent(PanelGestureEvent.DoubleTap)
                                    else onEvent(PanelGestureEvent.Tap)
                                    return@awaitEachGesture
                                }
                                if (d2 > tapMaxDriftPx) {
                                    // Second press became a drag/scroll — the
                                    // single tap stands; pager keeps the drag.
                                    onEvent(PanelGestureEvent.Tap)
                                    return@awaitEachGesture
                                }
                            }
                            @Suppress("UNREACHABLE_CODE") Unit
                        } else {
                            // Held past tap window but no overlay yet (race
                            // where up arrived just as HOLD_OVERLAY_MS hit) —
                            // or moved past tap-drift without activating drag.
                            // Either way, nothing committable.
                            onEvent(PanelGestureEvent.Cancel)
                        }
                    }
                    MachineState.DRAG_OUT -> {
                        onEvent(PanelGestureEvent.DragOutRelease(totalDrift, change.position))
                    }
                    MachineState.OVERLAY_OPEN -> {
                        // Overlay was visible, finger never drifted — §2.6.
                        onEvent(PanelGestureEvent.OverlayCancel)
                    }
                    MachineState.OVERLAY_DRAG -> {
                        if (maxDriftPx >= dragCommitPx) {
                            onEvent(PanelGestureEvent.OverlayCommit(totalDrift, change.position))
                        } else {
                            onEvent(PanelGestureEvent.OverlayCancel)
                        }
                    }
                    MachineState.EDIT_PENDING -> {
                        // Edit-mode was already emitted on threshold.
                        // The up just terminates this gesture cleanly.
                    }
                }
                return@awaitEachGesture
            }

            // ── Still pressed — check drift-driven transitions ──────────
            when (state) {
                MachineState.PRESSING -> when {
                    drift > dragActivatePx && nowMs < dialect.holdOverlayMs -> {
                        state = MachineState.DRAG_OUT
                        onEvent(PanelGestureEvent.DragOutStart(downPos))
                        onEvent(PanelGestureEvent.DragMove(totalDrift, change.position))
                    }
                    nowMs >= dialect.holdOverlayMs -> {
                        // Time-driven, but the event arrived before the
                        // timeout fired. Promote now.
                        state = MachineState.OVERLAY_OPEN
                        onEvent(PanelGestureEvent.OverlayOpen(downPos))
                        // Re-evaluate this same change against OVERLAY_OPEN
                        // rules (drift may have crossed activate already).
                        if (drift > dragActivatePx) {
                            state = MachineState.OVERLAY_DRAG
                            onEvent(PanelGestureEvent.OverlayDragStart(downPos))
                            onEvent(PanelGestureEvent.DragMove(totalDrift, change.position))
                        }
                    }
                }
                MachineState.OVERLAY_OPEN -> when {
                    drift > dragActivatePx -> {
                        state = MachineState.OVERLAY_DRAG
                        onEvent(PanelGestureEvent.OverlayDragStart(downPos))
                        onEvent(PanelGestureEvent.DragMove(totalDrift, change.position))
                    }
                    nowMs >= dialect.holdEditMs && !editEmitted -> {
                        editEmitted = true
                        state = MachineState.EDIT_PENDING
                        onEvent(PanelGestureEvent.EditMode)
                    }
                }
                MachineState.DRAG_OUT, MachineState.OVERLAY_DRAG -> {
                    onEvent(PanelGestureEvent.DragMove(totalDrift, change.position))
                }
                MachineState.EDIT_PENDING -> {
                    // Edit mode already emitted — ignore further drift.
                }
            }

            // If we transitioned INTO a claiming state this iteration,
            // consume the current change so parents don't see the drift.
            if (state == MachineState.OVERLAY_DRAG || state == MachineState.EDIT_PENDING) {
                change.consume()
            }
        }
    }
    }
}

// awaitFirstDown is a member of AwaitPointerEventScope, but its default
// requireUnconsumed=true matches what we want here. Exposed as a tiny helper
// so the machine reads cleanly. (Used for the double-tap's second press: a
// second click is a primary click.)
private suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.awaitFirstDownInternal(): PointerInputChange =
    awaitFirstDown(requireUnconsumed = true)

/**
 * THE PRESS THAT STARTS A GESTURE, whichever of the mouse's three buttons
 * made it. Compose's awaitFirstDown reports a mouse press only when the
 * PRIMARY button is down, so the machine's right-click (edit) and middle-click
 * (open aside) branches never saw their press on the desktop (2026-11-20,
 * PanelGesturesButtonsHarnessTest). Every other press is skipped as before:
 * a touch or stylus press is taken as awaitFirstDown takes it, and a mouse
 * press with none of the three buttons (AWT's 4/5, a sideways scroll step on
 * some touchpads: PageSwipe's) is never a click — a click logs data.
 */
private suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.awaitPanelDown(): PointerInputChange {
    while (true) {
        val event = awaitPointerEvent()
        if (event.changes.isEmpty() || !event.changes.all { it.changedToDown() }) continue
        val mouse = event.changes.all { it.type == androidx.compose.ui.input.pointer.PointerType.Mouse }
        val b = event.buttons
        if (!mouse || b.isPrimaryPressed || b.isSecondaryPressed || b.isTertiaryPressed) return event.changes[0]
    }
}

private enum class MachineState {
    PRESSING,        // still pre-overlay
    OVERLAY_OPEN,    // overlay visible, finger still
    DRAG_OUT,        // drift past activate before overlay opened
    OVERLAY_DRAG,    // drift past activate after overlay opened
    EDIT_PENDING,    // edit-mode emitted, waiting for up
}
