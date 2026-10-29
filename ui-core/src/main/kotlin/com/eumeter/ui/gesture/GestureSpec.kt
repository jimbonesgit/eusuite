package com.eumeter.ui.gesture

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The single source of truth for gesture thresholds — see docs/GESTURE_SPEC.md.
 *
 * These constants are the **only** knobs the gesture system reads. Per-metric
 * overrides are forbidden. The [init] block asserts the spec's §3 invariants
 * at startup so they can never silently drift apart.
 */
object GestureSpec {
    /** Down→up window for a tap. */
    val TAP_MAX_MS: Long = 300L

    /** After a qualifying tap-up, how long a second down may take to arrive to
     *  form a double tap. Single taps are delayed by this window — the price
     *  of double-tap-to-data-view, accepted deliberately.
     *  180ms matches the pulse button's window (PulseButton.kt), the reference
     *  feel for tap / double-tap / drag separation — keep the two in step. */
    val DOUBLE_TAP_MS: Long = 180L

    /** Max drift inside a tap. Must be < DRAG_ACTIVATE_DP. */
    val TAP_MAX_DRIFT_DP: Dp = 8.dp

    /** Time-still after which an overlay may appear under the finger. */
    val HOLD_OVERLAY_MS: Long = 200L

    /** Time-still after which edit-mode commits (must be > overlay). */
    val HOLD_EDIT_MS: Long = 800L

    /** Drift threshold to leave a press state into a drag state. */
    val DRAG_ACTIVATE_DP: Dp = 12.dp

    /** Drift required for an overlay drag to commit a value on release. */
    val DRAG_COMMIT_DP: Dp = 24.dp

    /** Dwell at a screen edge, panel in hand, before the home page flips under it. */
    val PAGE_FLIP_DWELL_MS: Long = 750L

    /** How long a drag rests over a DISPLACE landing before the bump
     *  preview slides the covered panels aside — a beat to see whether
     *  the drop is a join instead, so a drawer never "runs away" from the
     *  tile brought to it (Jim, 2026-10-29). */
    val DISPLACE_DWELL_MS: Long = 320L

    /** How close to the screen's side a held panel must be for the dwell
     *  to count — narrow, and the finger must be STILL there (Jim,
     *  2026-10-29: "snap jumping to next page over triggers far too
     *  easily"). */
    val PAGE_FLIP_EDGE_DP: Dp = 18.dp

    /** Cooldown before a continued edge-hold flips a further page. */
    val PAGE_FLIP_REPEAT_MS: Long = 700L

    init {
        // §3 invariants — taps can never become drags, overlay always opens
        // before edit-mode, drag must activate before it can commit.
        check(TAP_MAX_DRIFT_DP < DRAG_ACTIVATE_DP) {
            "TAP_MAX_DRIFT_DP ($TAP_MAX_DRIFT_DP) must be < DRAG_ACTIVATE_DP ($DRAG_ACTIVATE_DP)"
        }
        check(HOLD_OVERLAY_MS < HOLD_EDIT_MS) {
            "HOLD_OVERLAY_MS ($HOLD_OVERLAY_MS) must be < HOLD_EDIT_MS ($HOLD_EDIT_MS)"
        }
        check(DRAG_ACTIVATE_DP <= DRAG_COMMIT_DP) {
            "DRAG_ACTIVATE_DP ($DRAG_ACTIVATE_DP) must be <= DRAG_COMMIT_DP ($DRAG_COMMIT_DP)"
        }
    }
}

/**
 * Events emitted by the panel gesture state machine. A single pointer-down
 * produces an opening event (if any), zero or more progress events, and
 * exactly one terminal event.
 *
 * Terminal events: [Tap], [EditMode], [DragOutRelease], [OverlayCommit],
 * [OverlayCancel], [Cancel].
 */
sealed class PanelGestureEvent {
    /**
     * Primary pointer went DOWN — purely informational, for immediate press
     * feedback (the machine cannot say yet what the gesture will mean, but
     * the user's hand already knows something was touched). Not a §1 state:
     * it carries no semantics, is always followed by exactly one terminal
     * event, and consumers that ignore it lose nothing.
     */
    object Down : PanelGestureEvent()

    /** Overlay-open threshold reached (finger still, t = HOLD_OVERLAY_MS).
     *  [position] is the down-position of this gesture in surface-local coordinates. */
    data class OverlayOpen(val position: androidx.compose.ui.geometry.Offset) : PanelGestureEvent()

    /** Drift crossed DRAG_ACTIVATE_DP **before** the overlay opened. */
    data class DragOutStart(val position: androidx.compose.ui.geometry.Offset) : PanelGestureEvent()

    /** Drift crossed DRAG_ACTIVATE_DP **after** the overlay opened. */
    data class OverlayDragStart(val position: androidx.compose.ui.geometry.Offset) : PanelGestureEvent()

    /** Progress event during DragOut or OverlayDrag. [totalDrift] is from
     *  the down-position; [position] is the current pointer position in the
     *  gesture surface's local coordinates. */
    data class DragMove(
        val totalDrift: androidx.compose.ui.geometry.Offset,
        val position: androidx.compose.ui.geometry.Offset,
    ) : PanelGestureEvent()

    // ── Terminals ──────────────────────────────────────────────────────────

    /** Up inside TAP_MAX_MS with drift ≤ TAP_MAX_DRIFT_DP, and no second tap
     *  within DOUBLE_TAP_MS. */
    object Tap : PanelGestureEvent()

    /** Two qualifying taps within DOUBLE_TAP_MS — opens the metric's data view. */
    object DoubleTap : PanelGestureEvent()

    /** Stayed still through HOLD_EDIT_MS — fires immediately on threshold. */
    object EditMode : PanelGestureEvent()

    /**
     * MIDDLE BUTTON — "open this, but aside". A pointing device's universal
     * gesture for "in a new tab" (Jim: middle-click on the desktop opens
     * in a new tab). Terminal, consumed like the secondary button, and
     * never produced by touch, so the phone cannot see it.
     */
    object AltOpen : PanelGestureEvent()

    /** Up after a DragOut. Subscribers decide what (if anything) to commit. */
    data class DragOutRelease(
        val totalDrift: androidx.compose.ui.geometry.Offset,
        val position: androidx.compose.ui.geometry.Offset,
    ) : PanelGestureEvent()

    /** Up from OverlayDrag with total drift ≥ DRAG_COMMIT_DP. */
    data class OverlayCommit(
        val totalDrift: androidx.compose.ui.geometry.Offset,
        val position: androidx.compose.ui.geometry.Offset,
    ) : PanelGestureEvent()

    /**
     * Up from OverlayOpen or OverlayDrag without crossing DRAG_COMMIT_DP.
     * Spec §2.6: emits nothing — the overlay just closes, no value, no tap.
     */
    object OverlayCancel : PanelGestureEvent()

    /**
     * Parent claimed the pointer (pager / scroll), second pointer arrived,
     * or the system cancelled the gesture.
     */
    object Cancel : PanelGestureEvent()
}
