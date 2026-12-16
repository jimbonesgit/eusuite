package com.eumeter.look

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * THE TIDE: the family's grounds follow the day and the year (Jim,
 * 2026-11-18: "day/night and seasonal variation in tones … keeping the core
 * palette the same, and still prioritizing user freedom of customization …
 * not needing internet, just by datetime simple recipes").
 *
 * A pure recipe from the local clock and the day of the year:
 *
 *  - DAY: a cosine through the day, highest at 13:00, lowest at 01:00. At
 *    midday the grounds are a touch brighter and cooler; at night a touch
 *    dimmer and warmer.
 *  - SEASON: a cosine through the year, highest at the June solstice. In
 *    summer a touch brighter and warmer, in winter a touch dimmer and
 *    cooler. No latitude is known (nothing is asked, nothing is fetched), so
 *    the year is the northern one; in the south the season tint runs the
 *    other way, which at this size is a matter of taste, not a fault.
 *
 * Both are continuous — through midnight, and from 31 December to 1 January
 * — so the change is never a jump. Only the GROUNDS move (background and
 * every surface step); never the accent, never the text, never a tile's,
 * room's or person's chosen colour, never a picture. "Cooler" only takes
 * some warmth away: a warm ground stays warm (never blue-grey). And it never
 * costs legibility: a ground is moved only as far as keeps the text on it
 * at least as readable as the family asks (4.5 : 1, or the plain palette's
 * own contrast where that was already lower).
 *
 * On by default in every family app; each app's own settings turn it off
 * for that app on that device ([EuTones], [EuTonesRow]), and eumeter's
 * Settings › Appearance can set every family app's switch at once.
 */
object EuTide {
    /** Grounds follow the day and the seasons. Set from the device's setting at start-up. */
    var enabled by mutableStateOf(true)

    /** Where the day and the year stand: each −1 … +1. */
    data class Tide(
        /** +1 at 13:00, −1 at 01:00. */
        val day: Float,
        /** +1 at the June solstice, −1 at the December one. */
        val season: Float,
    )

    /** The text contrast the family asks for on any ground. */
    const val MIN_CONTRAST = 4.5

    /** The steps a recompute moves in: a change of the scheme no more often than these allow (no full redraw every few minutes for an invisible change). */
    private const val STEPS = 32f

    /**
     * The tide at [hour] (local, 0 ≤ hour < 24, with fractions) on [dayOfYear]
     * (1-based) of a year of [daysInYear] days.
     */
    fun at(hour: Double, dayOfYear: Int, daysInYear: Int = 365): Tide {
        val day = cos(2 * PI * (hour - 13.0) / 24.0)
        // The year as a fraction that runs on through midnight: 31 Dec 24:00 = 1 Jan 00:00.
        val f = ((dayOfYear - 1) + hour / 24.0) / daysInYear
        val season = cos(2 * PI * (f - SOLSTICE))
        return Tide(day.toFloat(), season.toFloat())
    }

    /** The June solstice as a fraction of the year (21 June). */
    private const val SOLSTICE = 171.5 / 365.0

    /** The tide now, on this device's clock and zone, in [STEPS]. */
    fun now(millis: Long = System.currentTimeMillis()): Tide {
        val c = java.util.Calendar.getInstance().apply { timeInMillis = millis }
        val hour = c.get(java.util.Calendar.HOUR_OF_DAY) + c.get(java.util.Calendar.MINUTE) / 60.0
        val t = at(hour, c.get(java.util.Calendar.DAY_OF_YEAR), c.getActualMaximum(java.util.Calendar.DAY_OF_YEAR))
        return Tide((t.day * STEPS).roundToInt() / STEPS, (t.season * STEPS).roundToInt() / STEPS)
    }

    /**
     * One ground moved by the tide. [amount] scales it (0 = as it is).
     *
     * Enough to be seen side by side, never enough to notice it moving (until 2026-12-16 it was 3/255, which nobody
     * could see). The family's palette is where a dark ground stands at night and a light one at midday, so
     * neither is ever pushed past it into black or white: a dark ground lifts by up to 8/255 towards midday, a
     * light one dims by up to 14/255 towards the night; the season adds 2/255. Night and summer are warmer by up
     * to 6/255, midday and winter cooler by as much.
     */
    fun shade(c: Color, t: Tide, dark: Boolean, amount: Float = 1f): Color {
        if (amount <= 0f) return c
        val lift = ((if (dark) 0.032f * (1f + t.day) / 2f else -0.055f * (1f - t.day) / 2f) + 0.008f * t.season * (if (dark) (1f + t.day) / 2f else 1f)) * amount
        // Night and summer warmer; midday and winter cooler.
        val warmth = (0.7f * -t.day + 0.3f * t.season) * 0.024f * amount
        var r = c.red + lift + warmth
        var g = c.green + lift + warmth * 0.25f
        var b = c.blue + lift - warmth
        // A warm ground stays warm: cooling never brings blue, or green, up to red.
        if (c.red > c.blue) b = min(b, r - (c.red - c.blue) * 0.5f)
        if (c.red > c.green) g = min(g, r - (c.red - c.green) * 0.5f)
        r = r.coerceIn(0f, 1f)
        return Color(r, g.coerceIn(0f, 1f), b.coerceIn(0f, 1f), c.alpha)
    }

    /** WCAG contrast ratio of two opaque colours. */
    fun contrast(a: Color, b: Color): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    private fun luminance(c: Color): Double {
        fun ch(v: Float): Double = if (v <= 0.03928f) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        return 0.2126 * ch(c.red) + 0.7152 * ch(c.green) + 0.0722 * ch(c.blue)
    }

    /**
     * [ground] moved as far as the tide asks while every one of [texts]
     * stays readable on it: at least [MIN_CONTRAST], or where the plain
     * ground was already below that, no less than it was.
     */
    fun shadeReadable(ground: Color, texts: List<Color>, t: Tide, dark: Boolean): Color {
        val floors = texts.map { min(contrast(it, ground), MIN_CONTRAST) }
        for (k in listOf(1f, 0.75f, 0.5f, 0.25f)) {
            val g = shade(ground, t, dark, k)
            if (texts.indices.all { contrast(texts[it], g) >= floors[it] - 1e-9 }) return g
        }
        return ground
    }

    /** [base] with its grounds moved by [t]; everything else (accent, text, outline, error) as it was. */
    fun scheme(base: ColorScheme, t: Tide, dark: Boolean): ColorScheme {
        val texts = listOf(base.onBackground, base.onSurface, base.onSurfaceVariant)
        fun m(c: Color) = shadeReadable(c, texts, t, dark)
        return base.copy(
            background = m(base.background),
            surface = m(base.surface),
            surfaceVariant = m(base.surfaceVariant),
            surfaceDim = m(base.surfaceDim),
            surfaceBright = m(base.surfaceBright),
            surfaceContainerLowest = m(base.surfaceContainerLowest),
            surfaceContainerLow = m(base.surfaceContainerLow),
            surfaceContainer = m(base.surfaceContainer),
            surfaceContainerHigh = m(base.surfaceContainerHigh),
            surfaceContainerHighest = m(base.surfaceContainerHighest),
        )
    }

    /** [base] with today's tide, when [enabled]; re-read every few minutes. */
    @Composable
    fun follow(base: ColorScheme, dark: Boolean): ColorScheme {
        if (!enabled) return base
        val t by produceState(now()) {
            while (true) {
                kotlinx.coroutines.delay(RECHECK_MS)
                value = now()
            }
        }
        return androidx.compose.runtime.remember(base, t, dark) { scheme(base, t, dark) }
    }

    /** How often the clock is read again. A step of the tide is far below what an eye sees, so the change reads as continuous. */
    const val RECHECK_MS = 5 * 60_000L
}
