package net.thunderbird.components.ui.bolt.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/**
 * eumail (layer file, laid by eumail/android/apply.py into Thunderbird's theme library): THE TIDE, the eu family's
 * grounds following the day and the year (Jim, 2026-11-18: "day/night and seasonal variation in tones … keeping
 * the core palette the same, and still prioritizing user freedom of customization … not needing internet, just by
 * datetime simple recipes").
 *
 * A FAITHFUL COPY of the family's recipe, eu-look's `EuTide.kt` (the measure repo,
 * eu-look/kotlin/com/eumeter/look/EuTide.kt): the same cosines, steps, amounts and contrast floor, number for number.
 * Only two things differ, both forced by where it lives: the clock is read through kotlinx-datetime (this library is
 * Kotlin Multiplatform, so java.util.Calendar is out of reach), and [scheme] moves Thunderbird's own colour scheme
 * ([ThemeColorScheme], whose background is its surface and whose surfaceVariant is its surfaceContainerHighest).
 * eumail/android/tests/tide_test.sh compiles this file beside EuTide.kt and fails if they ever answer differently.
 *
 * Only the GROUNDS move (surface and every surface step); never the accent, the text, the outline, an error or a
 * mail's own colours. On by default; Settings › Display › "Tones follow the day and seasons" turns it off for
 * eumail on this phone (com.fsck.k9.ui.base.EumailTones keeps the choice and sets [enabled]), and eumeter's
 * "Apply to all family apps" reaches the same switch through eumail's family door.
 */
object EumailTide {
    /** Grounds follow the day and the seasons. Set from the device's setting at start-up (EumailTones). */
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

    /** The steps a recompute moves in: a change of the scheme no more often than these allow. */
    private const val STEPS = 32f

    /** The tide at [hour] (local, 0 ≤ hour < 24, with fractions) on [dayOfYear] (1-based) of a year of [daysInYear] days. */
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
    @OptIn(ExperimentalTime::class)
    fun now(millis: Long = Clock.System.now().toEpochMilliseconds()): Tide {
        val c = Instant.fromEpochMilliseconds(millis).toLocalDateTime(TimeZone.currentSystemDefault())
        val hour = c.hour + c.minute / 60.0
        val y = c.year
        val daysInYear = if (y % 4 == 0 && (y % 100 != 0 || y % 400 == 0)) 366 else 365
        val t = at(hour, c.date.dayOfYear, daysInYear)
        return Tide((t.day * STEPS).roundToInt() / STEPS, (t.season * STEPS).roundToInt() / STEPS)
    }

    /** One ground moved by the tide. [amount] scales it (0 = as it is). The amounts are EuTide's (see there). */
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

    /** [ground] moved as far as the tide asks while every one of [texts] stays readable on it (EuTide.shadeReadable). */
    fun shadeReadable(ground: Color, texts: List<Color>, t: Tide, dark: Boolean): Color {
        val floors = texts.map { min(contrast(it, ground), MIN_CONTRAST) }
        for (k in listOf(1f, 0.75f, 0.5f, 0.25f)) {
            val g = shade(ground, t, dark, k)
            if (texts.indices.all { contrast(texts[it], g) >= floors[it] - 1e-9 }) return g
        }
        return ground
    }

    /**
     * [base] with its grounds moved by [t]; everything else as it was. The roles are EuTide.scheme's: Thunderbird's
     * background is its surface and its surfaceVariant its surfaceContainerHighest (ThemeColorScheme's mapping), so
     * moving these moves those; its onBackground is its onSurface.
     */
    fun scheme(base: ThemeColorScheme, t: Tide, dark: Boolean): ThemeColorScheme {
        val texts = listOf(base.onSurface, base.onSurface, base.onSurfaceVariant)
        fun m(c: Color) = shadeReadable(c, texts, t, dark)
        return base.copy(
            surface = m(base.surface),
            surfaceDim = m(base.surfaceDim),
            surfaceBright = m(base.surfaceBright),
            surfaceContainerLowest = m(base.surfaceContainerLowest),
            surfaceContainerLow = m(base.surfaceContainerLow),
            surfaceContainer = m(base.surfaceContainer),
            surfaceContainerHigh = m(base.surfaceContainerHigh),
            surfaceContainerHighest = m(base.surfaceContainerHighest),
        )
    }

    /** The last scheme worked out, per base: every list row has a theme of its own, and they all ask the same. */
    private var last: Triple<ThemeColorScheme, Tide, ThemeColorScheme>? = null
    private var lastOther: Triple<ThemeColorScheme, Tide, ThemeColorScheme>? = null

    private fun cached(base: ThemeColorScheme, t: Tide, dark: Boolean): ThemeColorScheme {
        last?.let { if (it.first === base && it.second == t) return it.third }
        lastOther?.let { if (it.first === base && it.second == t) return it.third }
        val made = scheme(base, t, dark)
        lastOther = last
        last = Triple(base, t, made)
        return made
    }

    /** [base] with today's tide, when [enabled]; re-read every few minutes (a new scheme only when a step is crossed). */
    @Composable
    fun follow(base: ThemeColorScheme, dark: Boolean): ThemeColorScheme {
        if (!enabled) return base
        val t by produceState(now()) {
            while (true) {
                kotlinx.coroutines.delay(RECHECK_MS)
                value = now()
            }
        }
        return remember(base, t, dark) { cached(base, t, dark) }
    }

    /** How often the clock is read again. A step of the tide is far below what an eye sees. */
    const val RECHECK_MS = 5 * 60_000L
}
