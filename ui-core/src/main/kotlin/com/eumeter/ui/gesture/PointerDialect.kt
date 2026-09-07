package com.eumeter.ui.gesture

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * How a pointing device speaks the gesture language.
 *
 * The gesture SEMANTICS — tap, double-tap, hold-to-overlay, hold-to-edit,
 * drag-to-commit — are the design and are identical on every platform. What
 * differs is the device: a finger is imprecise, slow to travel, and has no
 * second button; a mouse is precise, fast, and has one. Encoding that
 * difference here (rather than forking the state machine, or making desktop
 * users press and hold for 800ms because a phone had to) keeps one machine
 * and one set of meanings.
 *
 * [Touch] reproduces docs/GESTURE_SPEC.md exactly — the mobile feel is
 * unchanged, by construction.
 */
data class PointerDialect(
    /** Down→up window for a tap. */
    val tapMaxMs: Long,
    /** Window for a second down to form a double tap. */
    val doubleTapMs: Long,
    /** Max drift inside a tap. Must be < [dragActivateDp]. */
    val tapMaxDriftDp: Dp,
    /** Time-still after which an overlay may appear under the pointer. */
    val holdOverlayMs: Long,
    /** Time-still after which edit-mode commits. Must be > [holdOverlayMs]. */
    val holdEditMs: Long,
    /** Drift threshold to leave a press state into a drag state. */
    val dragActivateDp: Dp,
    /** Drift required for an overlay drag to commit a value on release. */
    val dragCommitDp: Dp,
    /** Dwell at a surface edge, panel in hand, before the page flips under it. */
    val pageFlipDwellMs: Long,
    /** Cooldown before a continued edge-hold flips a further page. */
    val pageFlipRepeatMs: Long,
) {
    init {
        // The §3 invariants hold for EVERY dialect, not just touch: taps can
        // never become drags, the overlay always opens before edit-mode, and
        // a drag must activate before it can commit.
        check(tapMaxDriftDp < dragActivateDp) {
            "tapMaxDriftDp ($tapMaxDriftDp) must be < dragActivateDp ($dragActivateDp)"
        }
        check(holdOverlayMs < holdEditMs) {
            "holdOverlayMs ($holdOverlayMs) must be < holdEditMs ($holdEditMs)"
        }
        check(dragActivateDp <= dragCommitDp) {
            "dragActivateDp ($dragActivateDp) must be <= dragCommitDp ($dragCommitDp)"
        }
    }

    companion object {
        /** Touch — the reference feel. Values are [GestureSpec] verbatim. */
        val Touch = PointerDialect(
            tapMaxMs         = GestureSpec.TAP_MAX_MS,
            doubleTapMs      = GestureSpec.DOUBLE_TAP_MS,
            tapMaxDriftDp    = GestureSpec.TAP_MAX_DRIFT_DP,
            holdOverlayMs    = GestureSpec.HOLD_OVERLAY_MS,
            holdEditMs       = GestureSpec.HOLD_EDIT_MS,
            dragActivateDp   = GestureSpec.DRAG_ACTIVATE_DP,
            dragCommitDp     = GestureSpec.DRAG_COMMIT_DP,
            pageFlipDwellMs  = GestureSpec.PAGE_FLIP_DWELL_MS,
            pageFlipRepeatMs = GestureSpec.PAGE_FLIP_REPEAT_MS,
        )

        /**
         * Mouse — the same meanings, fitted to a precise but SLOWER click.
         *
         * The precision half is real: a mouse does not wobble, so tap-drift
         * and drag thresholds come down, because 12dp of slop that saves a
         * thumb from registering a stray drag just makes a mouse feel mushy.
         *
         * The TIMING half runs the other way, and getting this backwards
         * swallowed every click on the desktop grid. A deliberate mouse click
         * — press, register, release — comfortably outlasts a thumb tap, so
         * holdOverlayMs must sit ABOVE a normal click, not below it. Set it
         * under and the machine leaves PRESSING before the button comes up;
         * the release then resolves as OverlayCancel, which by spec "emits
         * nothing" — so the panel silently ignores you. Hold-to-overlay is
         * deliberately unhurried here: on desktop the same intent is one
         * right-click away (see [SECONDARY_CLICK_OPENS_EDIT]), so the hold
         * path can afford to wait rather than race the click.
         */
        val Mouse = PointerDialect(
            tapMaxMs         = 500L,
            // 180ms, matching Touch exactly. 250 made every single click
            // wait a visible beat before landing (the machine holds a
            // candidate tap for this window to rule out a double-click),
            // which read as lag-then-snap on the desktop grid (Jim).
            // The phone's feel is the spec — and a mouse double-clicks
            // FASTER than a thumb double-taps, so the wait can be shorter
            // still: 140ms keeps real double-clicks intact while single
            // clicks land noticeably sooner (Jim: 180 still felt slow).
            doubleTapMs      = 140L,
            tapMaxDriftDp    = 3.dp,
            // Must exceed tapMaxMs: a click resolves as a click first.
            holdOverlayMs    = 550L,
            holdEditMs       = 900L,
            dragActivateDp   = 4.dp,
            dragCommitDp     = 16.dp,
            pageFlipDwellMs  = 400L,
            pageFlipRepeatMs = 550L,
        )

        /**
         * On desktop, a secondary (right) click is the direct route to what a
         * long-press means on touch: open this panel's edit affordances. The
         * hold path still works — this is an addition, not a replacement, so
         * a user who drags a mouse the way they held a thumb is never stuck.
         */
        const val SECONDARY_CLICK_OPENS_EDIT = true

        /**
         * Can an ordinary press-and-release still land as a tap?
         *
         * Once the machine leaves PRESSING the release resolves as
         * OverlayCancel, which by spec emits NOTHING — so if a dialect's
         * overlay hold fires before its own tap window closes, a normal
         * click is silently swallowed. That is exactly what happened to the
         * desktop grid.
         *
         * Touch deliberately overlaps (300ms tap window, 200ms overlay
         * hold): under a slow thumb the overlay appearing IS the intended
         * feedback, and the phone has no second button to fall back on. A
         * pointing device with a secondary click has no such excuse, so the
         * property is asserted where it belongs rather than as a universal
         * invariant that would outlaw the mobile feel.
         */
        fun PointerDialect.clickAlwaysResolves(): Boolean = tapMaxMs < holdOverlayMs
    }
}

/**
 * The dialect in force for this part of the UI.
 *
 * Ambient rather than threaded through every panel: which pointing device
 * the user has is a property of the platform, not of any one panel, and a
 * parameter on ~10 call sites would be forgotten on the eleventh. :app
 * leaves the default; :desktop provides [PointerDialect.Mouse] once at the
 * root and every panel beneath it speaks mouse.
 */
val LocalPointerDialect: ProvidableCompositionLocal<PointerDialect> =
    compositionLocalOf { PointerDialect.Touch }
