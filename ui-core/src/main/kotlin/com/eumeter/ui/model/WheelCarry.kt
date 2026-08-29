package com.eumeter.ui.model

/**
 * A TIME WHEEL THAT CARRIES.
 *
 * Scrolling a minute column past :59 should reach the next hour, the way a
 * real clock does and the way Google Maps' picker does — not stop dead at the
 * end of the list and leave the user to go and fix the hour by hand. The
 * common edit is nudging a few minutes across an hour boundary, which is
 * exactly the case a hard stop makes worst.
 *
 * The wheel renders three laps of its values (one below, the real range, one
 * above), so scrolling off either end is physically possible. Where the
 * scroll lands is then translated here into either a plain new value or a
 * signed number of STEPS to add — and adding is what makes it correct, since
 * Calendar already knows that a minute past 23:59 is tomorrow.
 *
 * Kept out of the composable and away from Android so it can be tested:
 * off-by-one here is a picker that silently records the wrong time.
 */
object WheelCarry {

    /** What a settled scroll means. */
    sealed interface Result {
        /** The scroll stayed inside the real range: just this value. */
        data class Value(val index: Int) : Result
        /** The scroll went past an end: add this many steps to the unit. */
        data class Carry(val steps: Int) : Result
        /** Nothing moved. */
        data object None : Result
    }

    /**
     * Read a settled wheel position.
     *
     * @param rawIndex where the scroll came to rest, in the padded list
     * @param size how many real values the column has (24, 60, …)
     * @param selected the value the column showed before this scroll
     * @param carry false for columns that must not roll (day, month, year)
     */
    fun settle(rawIndex: Int, size: Int, selected: Int, carry: Boolean): Result {
        if (size <= 0) return Result.None
        if (!carry) {
            val idx = rawIndex.coerceIn(0, size - 1)
            return if (idx == selected) Result.None else Result.Value(idx)
        }
        // The real range sits one lap in, so subtracting the pad gives a
        // position relative to it: negative below, >= size above.
        val rel = rawIndex - size
        val laps = Math.floorDiv(rel, size)
        val value = Math.floorMod(rel, size)
        return when {
            // Past an end: the distance travelled IS the carry. Going from
            // :58 to a landing of :01 one lap up is +3 minutes, not -57.
            laps != 0 -> Result.Carry((value - selected) + laps * size)
            value != selected -> Result.Value(value)
            else -> Result.None
        }
    }

    /** Where a value sits in the padded list — the middle lap. */
    fun indexOf(value: Int, size: Int, carry: Boolean): Int =
        if (carry) value + size else value
}
