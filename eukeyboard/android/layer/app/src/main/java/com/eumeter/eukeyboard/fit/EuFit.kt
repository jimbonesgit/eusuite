// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.fit

import kotlin.math.min

/**
 * WHERE THE KEYS SIT WHEN THE KEYBOARD IS NEW: as Gboard has them (Jim, 2026-12-23: "key sizes and layout should
 * start matched to gboard, so users can really easily quickly keep using their muscle memory").
 *
 * Nothing here draws. It answers one question: which values of HeliBoard's own size settings (keyboard height,
 * bottom padding, key gap, side padding) put a key's centre where Gboard puts it on this screen. Those values
 * become the settings' DEFAULTS, so every one of them is still the person's to change, and a value the person
 * set is never touched (a default is only read where nothing was set).
 *
 * The figures are measured, not remembered: Gboard 17.0.9 at its factory settings on an emulator, 1080 px wide,
 * at seven densities (docs/EUKEYBOARD.md §15). What Gboard does there:
 *  - a row of keys is 59 dp from one row to the next on a screen at least 400 dp wide, 50.7 dp from 360 dp, and
 *    48.1 dp under that; lying down, 43 dp and 40.5 dp;
 *  - under the last row's keys there is one more gap and then the room Android keeps for the navigation bar,
 *    which inside a keyboard's window was 48 dp for a thin gesture line and for three buttons alike (HeliBoard's
 *    keyboard ends on the same line, so only the padding inside it had to change);
 *  - there are 2 dp at each side, and a letter is a tenth of what is left.
 *
 * HeliBoard's own arithmetic (KeyboardParams.readAttributes, ResourceUtils.getDefaultKeyboardHeight) is mirrored
 * so the answer is exact: the top padding, the gaps and the bottom padding are fractions of the keyboard's height
 * there. apply.py checks that those fractions are still what is written here.
 */
object EuFit {
    /** HeliBoard's size settings, as the factors they are kept as. */
    data class Scales(val height: Float, val bottom: Float, val gap: Float, val side: Float)

    // HeliBoard's fractions of the keyboard's height or width (res/values/config.xml, values-land/config.xml)
    const val TOP = 0.02335f; const val TOP_LAND = 0.02727f
    const val BOTTOM = 0.04669f; const val BOTTOM_LAND = 0.025f
    const val GAP = 0.03527f; const val GAP_LAND = 0.0485f
    const val SIDE = 0.08f
    /** The strip above the keys: HeliBoard's on a phone held upright, and Gboard's (measured: see docs/EUKEYBOARD.md §15). */
    const val STRIP_OWN_DP = 40f
    const val STRIP_DP = 47f

    // the ranges of HeliBoard's sliders (AppearanceScreen): a default outside one could not be set back by hand
    private val HEIGHT = 0.3f..1.5f
    private val BOTTOMS = 0f..5f
    private val GAPS = 0.5f..2.5f
    private val SIDES = 0f..3f

    /** Gboard's row pitch and the gap between two rows' keys, in dp, for a screen [sw] dp on its short side. */
    fun rows(sw: Float, landscape: Boolean): Pair<Float, Float> = when {
        landscape -> if (sw >= 400f) 43f to 3.8f else 40.5f to 5.7f
        sw >= 400f -> 59f to 11.8f
        sw >= 360f -> 50.7f to 10.3f
        else -> 48.1f to 10.2f
    }

    /**
     * The factors for a screen [width] by [height] px at [density] (px per dp), where HeliBoard's own keyboard
     * would be [ownHeight] px high at 100%.
     * Null for a tablet (600 dp and up on the short side): Gboard was not measured there, HeliBoard's own stand.
     */
    fun gboard(width: Int, height: Int, density: Float, landscape: Boolean, ownHeight: Int): Scales? =
        start(width, height, density, landscape, ownHeight, null, 4)

    /**
     * The same for a keyboard whose rows are [own] dp apart upright, with a gap of so many dp between their keys (null:
     * Gboard's), and [rows] rows of keys: five with a number row, which [ownHeight] is then the height with. Lying down
     * every start is Gboard's: of the others nobody here knows it.
     */
    fun start(width: Int, height: Int, density: Float, landscape: Boolean, ownHeight: Int, own: Pair<Float, Float>?, rows: Int): Scales? {
        if (width <= 0 || height <= 0 || density <= 0f || ownHeight <= 0) return null
        val sw = min(width, height) / density
        if (sw >= 600f) return null
        // a keyboard is as wide as its screen: the rows remembered at some 411 dp shrink on a narrower one as Gboard's do
        val (pitchDp, gapDp) = if (own == null || landscape) rows(sw, landscape) else (rows(sw, false).first / rows(411f, false).first).let { own.first * it to own.second * it }
        val pitch = pitchDp * density
        val gap = gapDp * density
        // under the last row: one gap, as between two rows (the navigation bar's room is outside the keyboard)
        val under = gap
        val top = if (landscape) TOP_LAND else TOP
        val bottomOf = if (landscape) BOTTOM_LAND else BOTTOM
        val gapOf = if (landscape) GAP_LAND else GAP
        // HeliBoard: height = top padding + its rows less one gap + bottom padding, the top a fraction of the height
        val wanted = (rows * pitch - gap + under) / (1f - top)
        val scale = (wanted / ownHeight).coerceIn(HEIGHT.start, HEIGHT.endInclusive)
        val high = ownHeight * scale
        return Scales(
            height = scale,
            bottom = (under / (bottomOf * high)).coerceIn(BOTTOMS.start, BOTTOMS.endInclusive),
            gap = (gap / (gapOf * high)).coerceIn(GAPS.start, GAPS.endInclusive),
            side = if (landscape) 0f else (2f * density / (SIDE * width)).coerceIn(SIDES.start, SIDES.endInclusive),
        )
    }

    /** Where HeliBoard then draws: the centre of each of the four rows, in px above the keyboard's bottom edge. */
    fun centres(s: Scales, ownHeight: Int, landscape: Boolean): List<Float> {
        val high = (ownHeight * s.height).toInt()
        val top = ((if (landscape) TOP_LAND else TOP) * high).toInt()
        val bottom = ((if (landscape) BOTTOM_LAND else BOTTOM) * high * s.bottom).toInt()
        val gap = ((if (landscape) GAP_LAND else GAP) * s.gap * high).toInt()
        val row = (high - top - bottom + gap) / 4
        return (0 until 4).map { i -> high - (top + i * row + (row - gap) / 2f) }
    }

    /**
     * The language the switch key goes to (Jim, 2026-12-23, of Gboard: it "has base as english and always goes
     * back to english after any typing in another one (not through full rotation every time) which I like").
     *
     * With a [base] (the person's first language): from another language, once something was typed in it, the
     * key goes back to the base; from the base, once something was typed, it goes to the other language typed in
     * before; pressed again without typing, it goes on to the next in the list, so every language is still
     * reached. Without a base (null): always the next in the list.
     * [list] is the enabled languages in their order, [current] the one in use, [last] the one in use before it
     * (or null), [used] whether anything was typed since the last switch.
     */
    fun <T> next(list: List<T>, current: T, last: T?, used: Boolean, base: T?): T? {
        if (list.isEmpty()) return null
        if (base != null && base in list && used) {
            if (current != base) return base
            if (last != null && last != current && last in list) return last
        }
        val at = list.indexOf(current)
        return list[(at + 1).mod(list.size)]
    }
}
