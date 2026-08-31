package com.eumeter.ui.model

/**
 * A TIME WHEEL IS A GEAR (Jim: "it just is a gear with 60 rotation reset").
 *
 * The previous design rendered three laps of the values with a "home"
 * position in the middle, guessed how a settled scroll related to the value
 * the column used to show, and snapped the wheel back home after every
 * carry. Three real bugs lived in that: the guess compared against a STALE
 * previous value (so a scroll from :01 could "carry" some arbitrary
 * distance), the snap-home was an instant visible jump, and the whole
 * settle/laps arithmetic existed only to serve the home position nobody
 * needed.
 *
 * A gear has none of those parts. The strip is effectively endless — many
 * laps of the values — and:
 *
 *  - the VALUE is the physical position, mod the tooth count. Nothing to
 *    reconcile, nothing to guess: what the centre row shows IS the value;
 *  - a settled scroll reports HOW FAR THE GEAR TURNED since it last rested
 *    (plain index difference). Turning +3 from :58 lands on :01 with the
 *    hour up one — Calendar.add() already knows that, all the way through
 *    days, months and DST;
 *  - the gear NEVER snaps home, because there is no home. It rests where
 *    the finger left it, exactly like the picker in every modern app.
 *
 * Pure arithmetic, kept out of the composable so it stays under test: an
 * off-by-one here silently records the wrong time.
 */
object WheelGear {

    /**
     * How many laps an endless column renders. Odd, so a middle lap exists
     * to start in; large enough that no human scrolls to an edge (at 60
     * values a lap, reaching an end takes tens of thousands of flicks), and
     * far below anything LazyColumn would notice — items are virtual.
     */
    const val LAPS = 2001

    /** Total rendered rows for a column of [size] values. */
    fun itemCount(size: Int, endless: Boolean): Int =
        if (endless) size * LAPS else size

    /** Where value [value] sits at first composition — the middle lap. */
    fun startIndex(value: Int, size: Int, endless: Boolean): Int =
        if (endless) size * (LAPS / 2) + value.coerceIn(0, size - 1)
        else value.coerceIn(0, size - 1)

    /** The value a rendered row shows: position mod the tooth count. */
    fun valueAt(index: Int, size: Int, endless: Boolean): Int =
        if (endless) Math.floorMod(index, size) else index.coerceIn(0, size - 1)

    /**
     * The shortest rotation that turns a gear resting at [restIndex] until
     * it shows [targetValue] — for when ANOTHER wheel changed this one's
     * value (seconds carrying into minutes, minutes into hours). Signed
     * steps in (-size/2, size/2]: the gear visibly ticks over the few teeth
     * it actually moved, instead of teleporting.
     */
    fun align(restIndex: Int, size: Int, targetValue: Int): Int {
        var d = targetValue.coerceIn(0, size - 1) - Math.floorMod(restIndex, size)
        if (d > size / 2) d -= size
        if (d < -size / 2) d += size
        return restIndex + d
    }
}
