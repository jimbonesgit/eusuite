package com.eumeter.app.ui.alarm

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * ENDING A RINGING ALARM IS A DRAG, NEVER A TAP (Jim, 2026-11-17, after a
 * half-asleep stray tap ended his alarm 4 s into a snooze's ring: "for alarm
 * off and snooze, should drag an icon from where they are, shown very
 * clearly, to the like choice area, like putting a ball in a hole or a shape
 * in a mould. That forces any choice to be quite intentional.").
 *
 * One piece (the bell in its disc) rests in a seat; each choice is a hole
 * the piece fits. A choice is made only when the piece is LET GO INSIDE a
 * hole. Everything else — a tap anywhere, a drag let go short, a drag that
 * starts off the piece — does nothing to the alarm and brings the hint.
 *
 * This file is the geometry and the rules, in dp, with no Android in it;
 * the drawing and the finger are in RingChoiceField.kt.
 */
object RingChoice {
    /** The choice that ends the ring. A snooze's choice is its minutes (> 0). */
    const val OFF = 0

    /** No successful drag for this long and the hint shows itself. */
    const val IDLE_HINT_MS = 6_000L

    /** The least a piece has to travel from its seat to the middle of any hole. */
    const val MIN_TRAVEL_DP = 120f
    /** The piece is never smaller than this across. */
    const val MIN_PIECE_DP = 72f

    private const val HOLE_R = 48f
    private const val HOLE_R_MIN = 42f
    /** The hole is this much wider than the piece all round: it visibly fits. */
    private const val FIT = 6f
    private const val EDGE = 4f

    enum class Shape {
        /** Snoozes in a row above the seat, Off below it: up or down, never the same way. */
        UP_AND_DOWN,
        /** Too low for that (a phone on its side): seat at the bottom, snoozes top left, Off top right. */
        LEFT_AND_RIGHT,
    }

    /** Where a target's words go. */
    enum class Words { ABOVE, BESIDE }

    data class Target(val choice: Int, val x: Float, val y: Float, val words: Words)

    data class Layout(
        val shape: Shape,
        val width: Float,
        val height: Float,
        val seatX: Float,
        val seatY: Float,
        /** Radius of every hole and of the seat's ring. */
        val holeRadius: Float,
        val pieceRadius: Float,
        /** Height kept above a hole for its words. */
        val wordsBand: Float,
        /** Width a snooze's words may take without touching its neighbour's. */
        val wordsWidth: Float,
        /** Off first, then the snoozes in the order given. */
        val targets: List<Target>,
    ) {
        fun travel(t: Target): Float = hypot(t.x - seatX, t.y - seatY)
    }

    /** "Off" / "Snooze 10 min" — the words of a choice, in one line. */
    fun words(choice: Int): String = if (choice == OFF) "Off" else "Snooze $choice min"

    /** The same in the two lines a hole's label uses: never broken inside a word. */
    fun wordLines(choice: Int): List<String> = if (choice == OFF) listOf("Off") else listOf("Snooze", "$choice min")

    /** "Drag the bell onto Off or Snooze" — a timer's ring has only Off. */
    fun hintLine(snoozeCount: Int): String =
        if (snoozeCount > 0) "Drag the bell onto Off or Snooze" else "Drag the bell onto Off"

    /**
     * The field, [width] × [height] dp, for a ring that offers [snoozes]
     * (minutes; the first three count; none for a timer). [textScale] is
     * how much larger than standard the words are drawn (the phone's font
     * scale, as far as the field follows it).
     */
    fun layout(width: Float, height: Float, snoozes: List<Int>, textScale: Float = 1f): Layout {
        val mins = snoozes.filter { it > 0 }.distinct().take(3)
        val n = mins.size
        val scale = textScale.coerceIn(1f, 1.5f)
        // Two lines above a snooze hole ("Snooze" / "10 min"); Off's one
        // larger line needs no less.
        val band = 44f * scale + 6f

        // ── Up and down ────────────────────────────────────────────────
        // Narrow enough that three holes still stand apart.
        var r = HOLE_R
        if (n > 0) r = min(r, (width - 2 * EDGE - 6f * (n - 1)) / (2f * n))
        r = max(r, HOLE_R_MIN)
        fun upDownTravel(rr: Float): Float {
            val top = if (n > 0) band + rr else rr + EDGE
            val bottom = height - rr - EDGE
            return if (n > 0) (bottom - top) / 2f else bottom - top
        }
        if (upDownTravel(r) < MIN_TRAVEL_DP) r = HOLE_R_MIN
        // On its side there is the width for a row instead. A field too low
        // for up-and-down and too narrow for the row (no phone gives one;
        // a split screen might) stays up-and-down with what travel there is.
        val gapBeforeOff = 40f
        val rowFits = 2 * EDGE + 2 * HOLE_R_MIN +
            (if (n > 0) (n - 1) * (2 * HOLE_R_MIN + 6f) + 2 * HOLE_R_MIN + gapBeforeOff else 0f) <= width
        if (upDownTravel(r) >= MIN_TRAVEL_DP || !rowFits) {
            val travel = min(upDownTravel(r), 168f)
            val block = (if (n > 0) band + 2 * r + 2 * travel else 2 * r + travel) + EDGE
            val top = (height - block) / 2f
            val rowY = top + band + r
            val seatY = if (n > 0) rowY + travel else top + r
            val offY = seatY + travel
            val pitch = if (n > 1) min((width - 2 * r - 2 * EDGE) / (n - 1), 2 * r + 32f) else 0f
            val first = width / 2f - pitch * (n - 1) / 2f
            val targets = buildList {
                add(Target(OFF, width / 2f, offY, Words.BESIDE))
                mins.forEachIndexed { i, m -> add(Target(m, first + i * pitch, rowY, Words.ABOVE)) }
            }
            return Layout(
                Shape.UP_AND_DOWN, width, height, width / 2f, seatY, r, r - FIT, band,
                wordsWidth = if (n > 1) pitch - 4f else width - 2 * EDGE, targets = targets,
            )
        }

        // ── Left and right ─────────────────────────────────────────────
        // Seat bottom middle; everything else along the top, Off alone at
        // the far right with a clear gap before it.
        r = HOLE_R
        fun rowWidth(rr: Float, pitch: Float): Float =
            2 * EDGE + 2 * rr + (if (n > 0) (n - 1) * pitch + 2 * rr + gapBeforeOff else 0f)
        if (rowWidth(r, 2 * r + 12f) > width) r = HOLE_R_MIN
        val rowY = band + r
        // As far down as the field goes: the travel is whatever height is left.
        val seatY = max(height - r - EDGE, rowY + 2 * r)
        val offX = width - r - EDGE
        val pitch = if (n > 1) {
            val room = offX - (2 * r + gapBeforeOff) - (r + EDGE)
            (room / (n - 1)).coerceIn(2 * r + 6f, 2 * r + 28f)
        } else 0f
        val targets = buildList {
            add(Target(OFF, offX, rowY, Words.ABOVE))
            mins.forEachIndexed { i, m -> add(Target(m, r + EDGE + i * pitch, rowY, Words.ABOVE)) }
        }
        return Layout(
            Shape.LEFT_AND_RIGHT, width, height, width / 2f, seatY, r, r - FIT, band,
            wordsWidth = if (n > 1) pitch - 4f else 2 * r + 24f, targets = targets,
        )
    }

    /**
     * The hole the piece is in when its MIDDLE is at ([x], [y]) — inside
     * the hole's own outline, so more than half the piece is over it.
     * Generous (the piece need not be centred) but real: touching the rim
     * from outside is not in.
     */
    fun targetAt(layout: Layout, x: Float, y: Float): Target? =
        layout.targets.firstOrNull { hypot(x - it.x, y - it.y) <= layout.holeRadius }

    /** Did a finger put down at ([x], [y]) take hold of the piece in its seat? A little past its edge counts. */
    fun onPiece(layout: Layout, x: Float, y: Float): Boolean =
        hypot(x - layout.seatX, y - layout.seatY) <= layout.pieceRadius + 12f

    /** What one finger-down-to-finger-up did. */
    data class Gesture(
        /** It began on the piece. */
        val startedOnPiece: Boolean,
        /** It moved far enough to be a drag, not a tap. */
        val dragged: Boolean,
        /** The piece's middle when the finger lifted. */
        val x: Float,
        val y: Float,
    )

    data class Outcome(
        /** The choice made: [OFF], a snooze's minutes, or null — the alarm rings on. */
        val choice: Int?,
        /** Show the hint: the person tried something that is not the way. */
        val hint: Boolean,
    )

    /**
     * The one rule. A choice needs a drag that began on the piece and ended
     * with the piece in a hole. Anything else — a tap on the piece, on a
     * target, on nothing; a drag let go outside every hole; a swipe that
     * never held the piece — leaves the alarm ringing and asks for the hint.
     */
    fun settle(layout: Layout, g: Gesture): Outcome {
        if (!g.startedOnPiece || !g.dragged) return Outcome(null, hint = true)
        val t = targetAt(layout, g.x, g.y) ?: return Outcome(null, hint = true)
        return Outcome(t.choice, hint = false)
    }

    /** Is it time for the hint by itself? [sinceMs] = since the screen came up or the last try ended. */
    fun idleHint(sinceMs: Long, dragging: Boolean): Boolean = !dragging && sinceMs >= IDLE_HINT_MS
}
