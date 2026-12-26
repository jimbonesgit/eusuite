// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.words

import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sign
import kotlin.math.sqrt

/**
 * HOW FAR OFF THE MIDDLE OF THE KEYS A HAND LANDS: one average, across and down, in parts of a key. Nothing else is kept:
 * no single touch, no letter, no order, no time. Part of a [Habits], and of its file.
 *
 * HeliBoard's engine weighs every letter by how near the finger came to its key. A hand that always lands low, or to the
 * right, is misread by it in the same direction every time; so, before the engine is asked, each touch is moved back by
 * what this hand is off ([off]). A slip then looks to the engine like the near miss it was.
 *
 * It says nothing until it is sure: after [ENOUGH] touches, and only by as much as is left of the average once twice its
 * own uncertainty and [SLACK] are taken off. A hand that lands in the middle is never moved. The average forgets: old
 * touches count less and less. (An average for each letter was tried: the bench found no gain in it, and more names
 * changed. One key hit for another is what [Habits] counts.)
 */
class Lean {
    private var n = 0.0
    private var x = 0.0
    private var y = 0.0

    /** The finger came down ([dx], [dy]) off the middle of the key that was meant, in key widths and row heights. */
    fun touched(dx: Double, dy: Double) {
        if (!(abs(dx) <= FAR && abs(dy) <= FAR)) return
        n = n * (1 - 1 / WINDOW) + 1; x += (dx - x) / n; y += (dy - y) / n
    }

    private fun sure(mean: Double): Double = if (n < ENOUGH) 0.0 else sign(mean) * maxOf(0.0, abs(mean) - 2 * SPREAD / sqrt(n) - SLACK)
    /** How far this hand is off: across in key widths, down in row heights; 0 where it is not sure. */
    val off: Pair<Double, Double> get() = sure(x) to sure(y)
    /** The same as one distance, in parts of a key; 0: nothing is moved. */
    val away: Double get() = off.let { hypot(it.first, it.second) }

    /** Its two lines of the file: the average, and how many touches it is the average of. */
    internal fun text(): String = if (n <= 0) "" else
        String.format(Locale.ROOT, "across,%c,%.4f,%.3f,\ndown,%c,%.4f,%.3f,\n", Habits.ANY, x, n, Habits.ANY, y, n)
    internal fun read(what: String, mean: Double, n: Double) {
        if (!(abs(mean) <= FAR) || !(n >= 0)) return
        this.n = minOf(n, WINDOW); if (what == "across") x = mean else y = mean
    }

    companion object {
        /** In touches: how long the average lasts. */
        const val WINDOW = 3200.0
        const val ENOUGH = 150.0
        /** How widely a finger's touches spread around where it aims, in parts of a key. */
        const val SPREAD = 0.22
        const val SLACK = 0.08
        /** Further off than this is another key, not a lean. */
        const val FAR = 1.0
    }
}
