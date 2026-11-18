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
        /** Off at the top in the middle, the seat below it, the snoozes in a row below the seat:
         *  up or down, never the same way (Jim, 2026-11-18: "Alarm off should be top centre
         *  and snoozes below"). */
        UP_AND_DOWN,
        /** Too low for that (a phone on its side): Off still top centre, the seat at the bottom
         *  in the middle and the snoozes in the bottom row beside it — or all to one side of it
         *  when the width is short. */
        LEFT_AND_RIGHT,
    }

    /** Where a target's words go. */
    enum class Words { ABOVE, BELOW, BESIDE }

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
        // Two lines by a snooze hole ("Snooze" / "10 min"); Off's one
        // larger line needs no less.
        val band = 44f * scale + 6f

        // ── Up and down ────────────────────────────────────────────────
        // Narrow enough that three holes still stand apart.
        var r = HOLE_R
        if (n > 0) r = min(r, (width - 2 * EDGE - 6f * (n - 1)) / (2f * n))
        r = max(r, HOLE_R_MIN)
        // Off at the top (its words beside it), the seat, then the snoozes
        // with their words under them.
        fun upDownTravel(rr: Float): Float {
            val top = rr + EDGE
            val bottom = if (n > 0) height - band - rr else height - rr - EDGE
            return if (n > 0) (bottom - top) / 2f else bottom - top
        }
        if (upDownTravel(r) < MIN_TRAVEL_DP) r = HOLE_R_MIN
        // On its side: Off top centre, the seat bottom centre, the snoozes in
        // the bottom row, each at least the least travel from the seat.
        // Split either side of the seat when the width allows, else all to
        // its right. A field too low for up-and-down and too narrow for this
        // (no phone gives one; a split screen might) stays up-and-down with
        // what travel there is.
        val sideR = HOLE_R_MIN
        val pitchMin = 2 * sideR + 6f
        val left = n / 2
        val right = n - left
        val splitFits = n > 0 &&
            width / 2f >= MIN_TRAVEL_DP + (max(left, right) - 1) * pitchMin + sideR + EDGE
        val oneSideFits = n > 0 &&
            2 * (sideR + EDGE) + MIN_TRAVEL_DP + (n - 1) * pitchMin <= width
        // The snoozes' words above their holes must stay clear of Off's beside it.
        val sideTallEnough = height >= 4 * sideR + 2 * EDGE + band &&
            height - 2 * sideR - 2 * EDGE >= MIN_TRAVEL_DP
        val rowFits = (splitFits || oneSideFits) && sideTallEnough
        if (upDownTravel(r) >= MIN_TRAVEL_DP || !rowFits) {
            val travel = min(upDownTravel(r), 168f)
            val block = (if (n > 0) EDGE + 2 * r + 2 * travel + band else 2 * r + travel + 2 * EDGE)
            val top = (height - block) / 2f
            val offY = top + EDGE + r
            val seatY = offY + travel
            val rowY = seatY + travel
            val pitch = if (n > 1) min((width - 2 * r - 2 * EDGE) / (n - 1), 2 * r + 32f) else 0f
            val first = width / 2f - pitch * (n - 1) / 2f
            val targets = buildList {
                add(Target(OFF, width / 2f, offY, Words.BESIDE))
                mins.forEachIndexed { i, m -> add(Target(m, first + i * pitch, rowY, Words.BELOW)) }
            }
            return Layout(
                Shape.UP_AND_DOWN, width, height, width / 2f, seatY, r, r - FIT, band,
                wordsWidth = if (n > 1) pitch - 4f else width - 2 * EDGE, targets = targets,
            )
        }

        // ── Left and right ─────────────────────────────────────────────
        r = sideR
        val offY = r + EDGE
        val rowY = height - r - EDGE
        val targets = mutableListOf(Target(OFF, width / 2f, offY, Words.BESIDE))
        val seatX: Float
        val pitch: Float
        if (splitFits) {
            seatX = width / 2f
            val far = max(left, right) - 1
            pitch = if (far > 0) ((seatX - MIN_TRAVEL_DP - r - EDGE) / far).coerceIn(pitchMin, 2 * r + 28f) else 2 * r + 28f
            // In the order given, left to right: the first ones left of the seat.
            mins.forEachIndexed { i, m ->
                val x = if (i < left) seatX - MIN_TRAVEL_DP - (left - 1 - i) * pitch
                else seatX + MIN_TRAVEL_DP + (i - left) * pitch
                targets += Target(m, x, rowY, Words.ABOVE)
            }
        } else {
            val spare = width - 2 * (r + EDGE) - MIN_TRAVEL_DP
            pitch = if (n > 1) (spare / (n - 1)).coerceIn(pitchMin, 2 * r + 28f) else 2 * r + 28f
            val span = MIN_TRAVEL_DP + (n - 1) * pitch
            seatX = max(r + EDGE, (width - span) / 2f)
            mins.forEachIndexed { i, m -> targets += Target(m, seatX + MIN_TRAVEL_DP + i * pitch, rowY, Words.ABOVE) }
        }
        return Layout(
            Shape.LEFT_AND_RIGHT, width, height, seatX, rowY, r, r - FIT, band,
            wordsWidth = pitch - 4f, targets = targets,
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
