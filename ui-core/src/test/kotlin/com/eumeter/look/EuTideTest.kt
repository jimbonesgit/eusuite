package com.eumeter.look

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * The tide (Jim, 2026-11-18): grounds follow the day and the year by a
 * simple recipe — smooth through midnight and New Year, the accent and text
 * untouched, and text never less readable than the family asks.
 */
class EuTideTest {
    private val schemes = listOf(EuFamilyTheme.dark to true, EuFamilyTheme.light to false)

    private fun close(a: EuTide.Tide, b: EuTide.Tide, eps: Float) =
        abs(a.day - b.day) < eps && abs(a.season - b.season) < eps

    @Test fun `midday is the top of the day and one in the morning the bottom`() {
        assertEquals(1f, EuTide.at(13.0, 100).day, 1e-6f)
        assertEquals(-1f, EuTide.at(1.0, 100).day, 1e-6f)
        assertTrue(EuTide.at(172.0 / 1.0 * 0 + 12.0, 172).season > 0.99f)
        assertTrue(EuTide.at(12.0, 355).season < -0.99f)
    }

    @Test fun `continuous through midnight and from 31 December to 1 January`() {
        val beforeMidnight = EuTide.at(23.9999, 120)
        val afterMidnight = EuTide.at(0.0, 121)
        assertTrue(close(beforeMidnight, afterMidnight, 1e-3f))
        val newYearsEve = EuTide.at(23.9999, 365, 365)
        val newYear = EuTide.at(0.0, 1, 365)
        assertTrue(close(newYearsEve, newYear, 1e-3f))
        // A leap year closes the same way.
        assertTrue(close(EuTide.at(23.9999, 366, 366), EuTide.at(0.0, 1, 365), 1e-2f))
    }

    @Test fun `no jumps anywhere in the year - ten minutes never moves the grounds visibly`() {
        val (scheme, dark) = schemes.first()
        var prev = EuTide.scheme(scheme, EuTide.at(0.0, 1), dark).background
        for (step in 1..(365 * 24 * 6)) {
            val hours = step / 6.0
            val day = (hours / 24).toInt() % 365 + 1
            val c = EuTide.scheme(scheme, EuTide.at(hours % 24, day), dark).background
            val d = maxOf(abs(c.red - prev.red), abs(c.green - prev.green), abs(c.blue - prev.blue))
            assertTrue("jump of $d at hour $hours", d < 1.5f / 255f)
            prev = c
        }
    }

    @Test fun `only the grounds move - accent, text, outline and error stay`() {
        val t = EuTide.at(13.0, 172)
        for ((base, dark) in schemes) {
            val s = EuTide.scheme(base, t, dark)
            assertEquals(base.primary, s.primary)
            assertEquals(base.onPrimary, s.onPrimary)
            assertEquals(base.onSurface, s.onSurface)
            assertEquals(base.onSurfaceVariant, s.onSurfaceVariant)
            assertEquals(base.onBackground, s.onBackground)
            assertEquals(base.outline, s.outline)
            assertEquals(base.error, s.error)
        }
    }

    @Test fun `text never falls below the family's floor at any hour of any season`() {
        for ((base, dark) in schemes) for (day in listOf(1, 80, 172, 266, 355)) for (h in 0 until 24) {
            val s = EuTide.scheme(base, EuTide.at(h + 0.5, day), dark)
            val pairs = listOf(
                base.background to s.background, base.surface to s.surface, base.surfaceVariant to s.surfaceVariant,
                base.surfaceContainer to s.surfaceContainer, base.surfaceContainerHigh to s.surfaceContainerHigh,
                base.surfaceContainerHighest to s.surfaceContainerHighest, base.surfaceContainerLow to s.surfaceContainerLow,
            )
            for ((was, now) in pairs) for (text in listOf(base.onBackground, base.onSurface, base.onSurfaceVariant)) {
                val floor = minOf(EuTide.contrast(text, was), EuTide.MIN_CONTRAST)
                assertTrue("dark=$dark day=$day h=$h", EuTide.contrast(text, now) >= floor - 1e-9)
            }
        }
    }

    // (the floor is Jim's: until 2026-12-16 it moved by 3/255 and could not be seen)
    @Test fun `it is felt but subtle, and a warm ground stays warm`() {
        val (dark, _) = schemes.first()
        val noon = EuTide.scheme(dark, EuTide.at(13.0, 172), true).background
        val night = EuTide.scheme(dark, EuTide.at(1.0, 355), true).background
        val spread = maxOf(abs(noon.red - night.red), abs(noon.green - night.green), abs(noon.blue - night.blue))
        assertTrue("spread $spread", spread > 7f / 255f && spread < 18f / 255f)
        for (c in listOf(noon, night)) assertTrue("never blue-grey, never green: $c", c.red > c.blue && c.red >= c.green)
        // Night is warmer than midday.
        assertTrue((night.red - night.blue) > (noon.red - noon.blue))
    }

    @Test fun `off is off`() {
        val c = Color(0xFF14110E)
        assertEquals(c, EuTide.shade(c, EuTide.at(13.0, 172), dark = true, amount = 0f))
    }

    /** eumaps, eumail, eubrowser and euoffice draw their tide with eu-look/web/eu-tide.js: both give these figures. */
    @Test fun `the web apps' tide is this one`() {
        val file = listOf("../eu-look/web/tide-figures.txt", "eu-look/web/tide-figures.txt").map { java.io.File(it) }.first { it.isFile }
        val lines = file.readLines().filter { it.isNotBlank() }
        assertTrue(lines.size > 70)
        for (line in lines) {
            val (hour, day, kind, plain, moved) = line.split(" ")
            fun c(hex: String) = Color(0xFF000000 or hex.drop(1).toLong(16))
            val ours = EuTide.shade(c(plain), EuTide.at(hour.toDouble(), day.toInt()), kind == "dark"); val theirs = c(moved)
            for ((a, b) in listOf(ours.red to theirs.red, ours.green to theirs.green, ours.blue to theirs.blue)) assertTrue(line, abs(a - b) < 1.6f / 255f)
        }
    }
}
