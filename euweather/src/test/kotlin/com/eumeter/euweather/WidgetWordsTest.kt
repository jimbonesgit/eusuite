package com.eumeter.euweather

import com.eumeter.euweather.core.Forecast
import com.eumeter.euweather.core.Hourly
import com.eumeter.euweather.core.Sky
import com.eumeter.euweather.core.SkyInk
import com.eumeter.euweather.core.SkyPart
import com.eumeter.euweather.core.skyParts
import com.eumeter.euweather.core.Units
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** What the widgets say, from a forecast written by hand — nothing here touches a network. */
class WidgetWordsTest {
    private fun day(rain: (Int) -> Float, code: (Int) -> Int = { 0 }): Forecast {
        val nan = FloatArray(24) { Float.NaN }
        val hourly = Hourly(
            time = List(24) { LocalDateTime.of(2026, 11, 13, it, 0) }, temp = nan, feels = nan, rain = FloatArray(24) { rain(it) }, rainChance = nan,
            code = IntArray(24) { code(it) }, wind = nan, gusts = nan, windDir = nan, cloud = nan, pressure = nan, humidity = nan, dew = nan, uv = nan,
            isDay = BooleanArray(24) { it in 8..16 },
        )
        return Forecast(ZoneId.of("Europe/Berlin"), hourly, emptyList(), 0L)
    }

    @Test fun rainAheadSumsTheNextSixHoursOnly() {
        val f = day(rain = { if (it in 11..13) 0.4f else if (it == 20) 9f else 0f })
        assertEquals(1.2f, rainAhead(f, 10), 0.001f)          // hours ending 11…16
        assertEquals("Next 6 h: 1.2 mm", rainAheadText(f, 10, Units()))
        assertEquals("Next 6 h: dry", rainAheadText(f, 0, Units()))
    }

    @Test fun unknownIsNotDry() {
        val f = day(rain = { Float.NaN })
        assertTrue(rainAhead(f, 3).isNaN())
        assertEquals("", rainAheadText(f, 3, Units()))
        // Past the end of what is kept: nothing known either.
        assertEquals("", rainAheadText(day(rain = { 0f }), 23, Units()))
    }

    @Test fun skyAndNightAtAnHour() {
        val f = day(rain = { 0f }, code = { if (it < 12) 0 else 63 })
        assertEquals(Sky.CLEAR to true, skyAt(f, 3))
        assertEquals(Sky.CLEAR to false, skyAt(f, 9))
        assertEquals(Sky.RAIN to true, skyAt(f, 20))
        assertEquals(Sky.UNKNOWN to false, skyAt(f, 99))
    }

    // ── The widget's sky is the app's sky: both draw these parts (core/Glyph.kt). ──

    @Test fun aSkyMarkIsTheSamePartsWhoeverDrawsIt() {
        // Clear by day: the dial and its eight dots. By night: one crescent, no rays.
        val sun = skyParts(Sky.CLEAR)
        assertEquals(9, sun.size); assertTrue(sun.all { it is SkyPart.Disc })
        assertEquals(1, sun.count { (it as SkyPart.Disc).ink == SkyInk.WARM })
        val moon = skyParts(Sky.CLEAR, night = true)
        assertEquals(1, moon.size); assertTrue(moon.single() is SkyPart.Crescent)
        // Rain: the three-bump cloud on its base, three drops in the cool colour; drizzle has two.
        fun drops(sky: Sky) = skyParts(sky).filterIsInstance<SkyPart.Disc>().filter { it.ink == SkyInk.COOL }
        assertEquals(3, drops(Sky.RAIN).size); assertEquals(2, drops(Sky.DRIZZLE).size)
        assertEquals(1, skyParts(Sky.RAIN).count { it is SkyPart.Block })
        // Snow's flakes are rings, not drops; thunder is the cloud and one bolt.
        assertTrue(drops(Sky.SNOW).all { it.stroke > 0f })
        assertEquals(1, skyParts(Sky.THUNDER).count { it is SkyPart.Shape })
        // A partly cloudy night keeps its moon (it used to become a plain cloud on the widget).
        assertTrue(skyParts(Sky.PARTLY, night = true).any { it is SkyPart.Crescent })
        // A day with a trace of rain: the sky it mostly is, and ONE drop.
        assertEquals(1, skyParts(Sky.PARTLY, trace = Sky.RAIN).filterIsInstance<SkyPart.Disc>().count { it.ink == SkyInk.COOL })
        // Every sky has a mark, and every disc of it lies on the square it is drawn in.
        for (sky in Sky.entries) for (night in listOf(false, true)) {
            val parts = skyParts(sky, night)
            assertTrue("$sky", parts.isNotEmpty())
            for (d in parts.filterIsInstance<SkyPart.Disc>()) assertTrue("$sky $night", d.cx - d.r > -0.02f && d.cx + d.r < 1.02f && d.cy - d.r > -0.02f && d.cy + d.r < 1.02f)
        }
    }

    // ── What a widget has room to say (never a sliced line, never a stub of a sentence). ──

    @Test fun aNarrowWidgetSaysItsSentenceUnderTheValue() {
        val s = "Clear, rain from 21:00"; val r = "Next 6 h: dry"
        // A launcher's 2×1: no room beside "21°" for a sentence — it goes under, when there is the height.
        widgetLines(160, 90, false, s, r).let { assertEquals(null, it.side); assertEquals(s, it.under) }
        widgetLines(160, 72, false, s, r).let { assertEquals(null, it.side); assertEquals(null, it.under) }
        // Wide: the sentence beside the value, the rain line under it.
        widgetLines(320, 90, false, s, r).let { assertEquals(s, it.side); assertEquals(r, it.under) }
        widgetLines(320, 70, false, s, r).let { assertEquals(s, it.side); assertEquals(null, it.under) }
        // The graph widget keeps its height for the graph until it is tall.
        widgetLines(320, 120, true, s, r).let { assertEquals(s, it.side); assertEquals(null, it.under) }
        widgetLines(320, 160, true, s, r).let { assertEquals(r, it.under) }
        // Nothing known about the rain: no empty line.
        assertEquals(null, widgetLines(320, 160, false, s, "").under)
    }
}
