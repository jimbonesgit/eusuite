package com.eumeter.ui.gesture

import com.eumeter.ui.gesture.PointerDialect.Companion.clickAlwaysResolves
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The dialects carry the gesture design across devices. The invariants below
 * are what make the two feel like the same instrument rather than two apps:
 * break one and taps start becoming drags, or edit-mode starts firing before
 * the overlay the user was reaching for.
 */
class PointerDialectTest {

    private val dialects = mapOf(
        "Touch" to PointerDialect.Touch,
        "Mouse" to PointerDialect.Mouse,
    )

    @Test fun `touch dialect is the gesture spec verbatim`() {
        // Mobile's hard-won feel must not shift by porting. If GestureSpec
        // changes, this fails until Touch is brought back in step.
        val t = PointerDialect.Touch
        assertEquals(GestureSpec.TAP_MAX_MS, t.tapMaxMs)
        assertEquals(GestureSpec.DOUBLE_TAP_MS, t.doubleTapMs)
        assertEquals(GestureSpec.TAP_MAX_DRIFT_DP, t.tapMaxDriftDp)
        assertEquals(GestureSpec.HOLD_OVERLAY_MS, t.holdOverlayMs)
        assertEquals(GestureSpec.HOLD_EDIT_MS, t.holdEditMs)
        assertEquals(GestureSpec.DRAG_ACTIVATE_DP, t.dragActivateDp)
        assertEquals(GestureSpec.DRAG_COMMIT_DP, t.dragCommitDp)
        assertEquals(GestureSpec.PAGE_FLIP_DWELL_MS, t.pageFlipDwellMs)
        assertEquals(GestureSpec.PAGE_FLIP_REPEAT_MS, t.pageFlipRepeatMs)
    }

    @Test fun `every dialect keeps taps from becoming drags`() {
        dialects.forEach { (name, d) ->
            assertTrue("$name: tap drift must stay under drag activation",
                d.tapMaxDriftDp < d.dragActivateDp)
        }
    }

    @Test fun `every dialect opens the overlay before edit mode`() {
        dialects.forEach { (name, d) ->
            assertTrue("$name: overlay must precede edit-mode",
                d.holdOverlayMs < d.holdEditMs)
        }
    }

    @Test fun `every dialect activates a drag before it can commit`() {
        dialects.forEach { (name, d) ->
            assertTrue("$name: drag must activate before committing",
                d.dragActivateDp <= d.dragCommitDp)
        }
    }

    @Test fun `a dialect violating the invariants cannot be constructed`() {
        val bad = runCatching {
            PointerDialect.Touch.copy(tapMaxDriftDp = PointerDialect.Touch.dragActivateDp)
        }
        assertTrue("invariant violation must be rejected at construction", bad.isFailure)
    }

    @Test fun `mouse is more precise than touch`() {
        val m = PointerDialect.Mouse
        val t = PointerDialect.Touch
        assertTrue("a mouse does not wobble like a thumb", m.tapMaxDriftDp < t.tapMaxDriftDp)
        assertTrue("a mouse drags deliberately", m.dragActivateDp < t.dragActivateDp)
    }

    @Test fun `a plain mouse click always lands as a tap`() {
        // THE regression that swallowed every click on the desktop grid.
        // Once the machine leaves PRESSING, the release resolves as
        // OverlayCancel — which emits nothing — so the overlay hold must not
        // fire before the click's own tap window has closed.
        assertTrue(
            "mouse: holdOverlayMs must sit above tapMaxMs or clicks are eaten",
            PointerDialect.Mouse.clickAlwaysResolves(),
        )
    }

    @Test fun `a mouse click is given longer than a thumb tap, not shorter`() {
        // The original mistake was assuming a mouse is quicker. Press,
        // register, release with a finger on a button outlasts a thumb tap.
        assertTrue(
            "a deliberate click needs a wider window than a tap",
            PointerDialect.Mouse.tapMaxMs > PointerDialect.Touch.tapMaxMs,
        )
        assertTrue(
            "and the overlay must wait longer still",
            PointerDialect.Mouse.holdOverlayMs > PointerDialect.Touch.holdOverlayMs,
        )
    }

    @Test fun `right click is offered as the desktop route to edit`() {
        // The hold path still works; this is an addition, so a user who holds
        // the way they did on the phone is never stranded.
        assertTrue(PointerDialect.SECONDARY_CLICK_OPENS_EDIT)
    }
}
