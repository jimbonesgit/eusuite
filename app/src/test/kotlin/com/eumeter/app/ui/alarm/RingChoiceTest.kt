package com.eumeter.app.ui.alarm

import com.eumeter.app.ui.alarm.RingChoice.Gesture
import com.eumeter.app.ui.alarm.RingChoice.Shape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

/**
 * A ringing alarm ends only when the bell is let go inside a hole
 * (Jim, 2026-11-17). The geometry that keeps every hole a real drag
 * away, and the one rule for what a gesture did.
 */
class RingChoiceTest {
    /** Fields a phone really gives: (width, height, what it is). */
    private val fields = listOf(
        Triple(328f, 380f, "small phone, upright"),
        Triple(328f, 470f, "tall phone, upright"),
        Triple(288f, 380f, "320 dp phone, upright"),
        Triple(379f, 470f, "Pixel 8, upright"),
        Triple(420f, 300f, "small phone, on its side"),
        Triple(520f, 340f, "Pixel 8, on its side"),
    )
    private val offers = listOf(emptyList(), listOf(10), listOf(5, 10), listOf(5, 10, 20))

    private fun drop(l: RingChoice.Layout, x: Float, y: Float) =
        RingChoice.settle(l, Gesture(startedOnPiece = true, dragged = true, x = x, y = y))

    @Test fun `one hole for Off and one for each snooze, three at most, none for a timer`() {
        assertEquals(listOf(RingChoice.OFF), RingChoice.layout(328f, 400f, emptyList()).targets.map { it.choice })
        assertEquals(listOf(RingChoice.OFF, 5, 10), RingChoice.layout(328f, 400f, listOf(5, 10)).targets.map { it.choice })
        assertEquals(listOf(RingChoice.OFF, 5, 10, 15), RingChoice.layout(328f, 400f, listOf(5, 10, 15, 30)).targets.map { it.choice })
    }

    @Test fun `every hole is at least 120 dp from the seat, on every phone and every font size`() {
        for ((w, h0, what) in fields) for (s in offers) for (scale in listOf(1f, 1.3f, 1.5f)) {
            // The screen gives the field the extra its larger words need.
            val h = h0 + 44f * (scale - 1f)
            val l = RingChoice.layout(w, h, s, scale)
            for (t in l.targets) assertTrue(
                "$what, ${s.size} snoozes, ×$scale: ${RingChoice.words(t.choice)} is ${l.travel(t)} dp away",
                l.travel(t) >= RingChoice.MIN_TRAVEL_DP,
            )
        }
    }

    @Test fun `the piece is at least 72 dp and fits its holes`() {
        for ((w, h, _) in fields) for (s in offers) {
            val l = RingChoice.layout(w, h, s)
            assertTrue(l.pieceRadius * 2 >= RingChoice.MIN_PIECE_DP)
            assertTrue(l.holeRadius > l.pieceRadius)
        }
    }

    @Test fun `holes stand apart and nothing leaves the field`() {
        for ((w, h0, what) in fields) for (s in offers) for (scale in listOf(1f, 1.3f, 1.5f)) {
            val h = h0 + 44f * (scale - 1f)
            val l = RingChoice.layout(w, h, s, scale)
            val spots = l.targets.map { it.x to it.y } + (l.seatX to l.seatY)
            for ((x, y) in spots) {
                assertTrue("$what ×$scale x=$x", x - l.holeRadius >= 0f && x + l.holeRadius <= w)
                assertTrue("$what ×$scale y=$y", y - l.holeRadius >= 0f && y + l.holeRadius <= h)
            }
            for (a in l.targets) for (b in l.targets) if (a !== b) assertTrue(
                "$what: ${a.choice} and ${b.choice} overlap",
                hypot(a.x - b.x, a.y - b.y) >= 2 * l.holeRadius + 6f,
            )
        }
    }

    @Test fun `Off is never among the snoozes`() {
        for ((w, h, what) in fields) for (s in offers.filter { it.isNotEmpty() }) {
            val l = RingChoice.layout(w, h, s)
            val off = l.targets.first { it.choice == RingChoice.OFF }
            val snoozes = l.targets.filter { it.choice != RingChoice.OFF }
            // Off top centre, every snooze below it (Jim, 2026-11-18).
            assertEquals(what, w / 2f, off.x, 0.01f)
            assertTrue(what, snoozes.all { it.y - off.y >= 2 * l.holeRadius })
            when (l.shape) {
                // Off above the seat, the snoozes below it: never the same way.
                Shape.UP_AND_DOWN -> {
                    assertTrue(what, off.y < l.seatY)
                    assertTrue(what, snoozes.all { it.y > l.seatY })
                }
                // On its side the snoozes share the seat's row, beside it.
                Shape.LEFT_AND_RIGHT -> {
                    assertTrue(what, off.y < l.seatY)
                    assertTrue(what, snoozes.all { kotlin.math.abs(it.x - l.seatX) >= RingChoice.MIN_TRAVEL_DP })
                }
            }
        }
    }

    @Test fun `upright is up and down, on its side is left and right`() {
        assertEquals(Shape.UP_AND_DOWN, RingChoice.layout(328f, 380f, listOf(5, 10, 20)).shape)
        // Too low and too narrow for either (a split screen): still up and down, nothing overlapping.
        val tight = RingChoice.layout(328f, 330f, listOf(5, 10, 20))
        assertEquals(Shape.UP_AND_DOWN, tight.shape)
        assertTrue(tight.targets.all { tight.travel(it) >= 90f })
        assertEquals(Shape.LEFT_AND_RIGHT, RingChoice.layout(520f, 340f, listOf(5, 10, 20)).shape)
        // A timer's one hole fits above the seat even on its side.
        assertEquals(Shape.UP_AND_DOWN, RingChoice.layout(520f, 340f, emptyList()).shape)
    }

    @Test fun `let go inside a hole is that choice`() {
        val l = RingChoice.layout(328f, 420f, listOf(5, 10))
        for (t in l.targets) {
            assertEquals(t.choice, drop(l, t.x, t.y).choice)
            // Not centred, but more than half in: still in.
            assertEquals(t.choice, drop(l, t.x + l.holeRadius * 0.7f, t.y - l.holeRadius * 0.6f).choice)
            assertFalse(drop(l, t.x, t.y).hint)
        }
    }

    @Test fun `let go anywhere else rings on and brings the hint`() {
        val l = RingChoice.layout(328f, 420f, listOf(5, 10))
        val off = l.targets.first()
        // Back on the seat, half way, and just outside a rim.
        for ((x, y) in listOf(l.seatX to l.seatY, l.seatX to (l.seatY + off.y) / 2f, off.x + l.holeRadius + 1f to off.y)) {
            val o = drop(l, x, y)
            assertNull(o.choice)
            assertTrue(o.hint)
        }
    }

    @Test fun `a short drag never reaches a hole`() {
        for ((w, h, _) in fields) for (s in offers) {
            val l = RingChoice.layout(w, h, s)
            for (t in l.targets) {
                // 70 dp toward the hole: a twitch, a slip.
                val f = 70f / l.travel(t)
                assertNull(drop(l, l.seatX + (t.x - l.seatX) * f, l.seatY + (t.y - l.seatY) * f).choice)
            }
        }
    }

    @Test fun `a tap is never a choice - on the piece, on a hole, on nothing`() {
        val l = RingChoice.layout(328f, 420f, listOf(10))
        val off = l.targets.first()
        // On the piece.
        assertEquals(RingChoice.Outcome(null, hint = true), RingChoice.settle(l, Gesture(true, false, l.seatX, l.seatY)))
        // On the Off hole itself: the finger was never on the piece.
        assertEquals(RingChoice.Outcome(null, hint = true), RingChoice.settle(l, Gesture(false, false, off.x, off.y)))
        // A swipe that ends in the hole without holding the piece.
        assertEquals(RingChoice.Outcome(null, hint = true), RingChoice.settle(l, Gesture(false, true, off.x, off.y)))
        // Empty space.
        assertEquals(RingChoice.Outcome(null, hint = true), RingChoice.settle(l, Gesture(false, false, 10f, 10f)))
    }

    @Test fun `only a finger on the piece takes hold of it`() {
        val l = RingChoice.layout(328f, 420f, listOf(10))
        assertTrue(RingChoice.onPiece(l, l.seatX, l.seatY))
        assertTrue(RingChoice.onPiece(l, l.seatX + l.pieceRadius + 10f, l.seatY))
        assertFalse(RingChoice.onPiece(l, l.seatX + l.pieceRadius + 20f, l.seatY))
        for (t in l.targets) assertFalse(RingChoice.onPiece(l, t.x, t.y))
    }

    @Test fun `the hint comes by itself after six seconds, never during a drag`() {
        assertFalse(RingChoice.idleHint(5_900L, dragging = false))
        assertTrue(RingChoice.idleHint(6_000L, dragging = false))
        assertFalse(RingChoice.idleHint(60_000L, dragging = true))
    }

    @Test fun `words - whole, and never broken inside one`() {
        assertEquals("Off", RingChoice.words(RingChoice.OFF))
        assertEquals("Snooze 10 min", RingChoice.words(10))
        assertEquals(listOf("Snooze", "10 min"), RingChoice.wordLines(10))
        assertEquals("Drag the bell onto Off or Snooze", RingChoice.hintLine(2))
        assertEquals("Drag the bell onto Off", RingChoice.hintLine(0))
        assertNotNull(RingChoice.layout(328f, 420f, listOf(10)).targets.firstOrNull { it.choice == 10 })
    }
}
