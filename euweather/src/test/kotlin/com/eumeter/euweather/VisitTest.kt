package com.eumeter.euweather

import com.eumeter.euweather.core.DayTable
import com.eumeter.euweather.core.HourTable
import com.eumeter.euweather.core.Kind
import com.eumeter.euweather.core.Measure
import com.eumeter.euweather.core.OpenMeteo
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.RainUnit
import com.eumeter.euweather.core.Season
import com.eumeter.euweather.core.TempUnit
import com.eumeter.euweather.core.Units
import com.eumeter.euweather.core.VISIT_BASE
import com.eumeter.euweather.core.VISIT_EXTRA
import com.eumeter.euweather.core.VISIT_HOURS
import com.eumeter.euweather.core.Window
import com.eumeter.euweather.core.byHour
import com.eumeter.euweather.core.archiveHourlyUrl
import com.eumeter.euweather.core.archiveUrl
import com.eumeter.euweather.core.archiveUrlWith
import com.eumeter.euweather.core.EXTRA_DAILY
import com.eumeter.euweather.core.daylightHours
import com.eumeter.euweather.core.lacking
import com.eumeter.euweather.core.lackingWords
import com.eumeter.euweather.core.parseHourTable
import com.eumeter.euweather.core.parseDayTable
import com.eumeter.euweather.core.rankAbove
import com.eumeter.euweather.core.recent
import com.eumeter.euweather.core.seasonWord
import com.eumeter.euweather.core.show
import com.eumeter.euweather.core.supported
import com.eumeter.euweather.core.visitStats
import com.eumeter.euweather.core.windowTrend
import com.eumeter.euweather.core.windowYear
import com.eumeter.euweather.core.yearCurve
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos

/**
 * A VISIT'S WINDOW AND ITS FIGURES (core/Visit.kt), on made-up histories: every day here is invented and written
 * so that the right answer can be counted by hand. Nothing is read from anyone's record and nothing is fetched.
 */
class VisitTest {
    /** Every day from [from] to [to]: (high, low, rain) by [day]; a null is a day the archive has no figures for. */
    private fun table(from: LocalDate, to: LocalDate, extra: Map<Measure, (LocalDate) -> Float> = emptyMap(), day: (LocalDate) -> Triple<Float, Float, Float>?): DayTable {
        val dates = generateSequence(from) { it.plusDays(1) }.takeWhile { it <= to }.toList()
        val got = dates.map(day)
        val cols = linkedMapOf(
            Measure.HIGH to FloatArray(dates.size) { got[it]?.first ?: Float.NaN },
            Measure.LOW to FloatArray(dates.size) { got[it]?.second ?: Float.NaN },
            Measure.RAIN to FloatArray(dates.size) { got[it]?.third ?: Float.NaN },
        )
        for ((m, f) in extra) cols[m] = FloatArray(dates.size) { f(dates[it]) }
        return DayTable(dates, cols)
    }

    private val d0 = LocalDate.of(1996, 1, 1); private val d1 = LocalDate.of(2025, 12, 31)

    // ── The window itself ──

    @Test fun aWindowIsTheSameDaysEveryYear() {
        val w = Window.of(LocalDate.of(2027, 7, 12), LocalDate.of(2027, 7, 26))!!
        assertEquals(Window(7, 12, 7, 26), w)
        assertEquals(15, w.length(2001))
        assertFalse(w.acrossNewYear)
        assertTrue(w.holds(LocalDate.of(1999, 7, 12))); assertTrue(w.holds(LocalDate.of(1999, 7, 26))); assertFalse(w.holds(LocalDate.of(1999, 7, 27)))
        assertEquals(w, Window.parse(w.code))
        assertNull("the last day before the first is no window", Window.of(LocalDate.of(2027, 7, 26), LocalDate.of(2027, 7, 12)))
        assertEquals("a year or more is the whole year", Window.YEAR, Window.of(LocalDate.of(2027, 3, 1), LocalDate.of(2028, 2, 29)))
        assertTrue(Window.YEAR.wholeYear)
        assertEquals("a few days short of a year stays a window", Window(3, 1, 2, 20), Window.of(LocalDate.of(2027, 3, 1), LocalDate.of(2028, 2, 20)))
        assertNull(Window.parse("13-01_02-01")); assertNull(Window.parse("02-30_03-01")); assertNull(Window.parse(null)); assertNull(Window.parse("nonsense"))
    }

    @Test fun acrossTheNewYear() {
        val w = Window.of(LocalDate.of(2026, 12, 28), LocalDate.of(2027, 1, 3))!!
        assertTrue(w.acrossNewYear)
        assertEquals(LocalDate.of(2010, 12, 28), w.start(2010)); assertEquals(LocalDate.of(2011, 1, 3), w.end(2010))
        assertEquals(7, w.length(2010))
        assertTrue(w.holds(LocalDate.of(2000, 12, 31))); assertTrue(w.holds(LocalDate.of(2000, 1, 2))); assertFalse(w.holds(LocalDate.of(2000, 1, 4))); assertFalse(w.holds(LocalDate.of(2000, 12, 27)))
        // rain only on every 1 January, 5 mm: each window has exactly one rain day; the table ends 2025/12/31
        val t = table(d0, d1) { d -> Triple(5f, -1f, if (d.dayOfYear == 1) 5f else 0f) }
        val s = visitStats(t, w, 1996, 2025)
        // 1996/97 … 2024/25: the window begun in 2025 runs past the last day kept, so it is not there (and not "left out")
        assertEquals(29, s.years.size); assertEquals(0, s.leftOut)
        assertEquals(1996, s.firstYear); assertEquals(2024, s.lastYear)
        assertEquals("1996/97", s.years.first().label)
        assertTrue(s.years.all { it.rainDays == 1 && it.rain == 5f && it.days == 7 && it.halfDays == 1 })
        assertEquals(LocalDate.of(1997, 1, 1), s.years.first().heaviestOn)
        // date by date: 1 January is never dry, the 28th of December always
        val jan1 = s.byDate.first { it.month == 1 && it.day == 1 }; val dec28 = s.byDate.first { it.month == 12 && it.day == 28 }
        assertEquals(29, jan1.years); assertEquals(0, jan1.dry)
        assertEquals(29, dec28.years); assertEquals(29, dec28.dry)
        assertEquals(7, s.byDate.size)
        // pooled over the three days either side: 29 Dec to 4 Jan, one wet day in the seven
        assertEquals(29 * 7, jan1.pooledDays); assertEquals(29 * 6, jan1.pooledDry)
    }

    @Test fun aLeapDay() {
        // a visit on 29 February alone: that day in a leap year, the 28th in the others
        val w = Window.of(LocalDate.of(2028, 2, 29), LocalDate.of(2028, 2, 29))!!
        assertEquals(LocalDate.of(2024, 2, 29), w.start(2024)); assertEquals(LocalDate.of(2023, 2, 28), w.start(2023))
        val t = table(d0, d1) { d -> Triple(if (d.monthValue == 2 && d.dayOfMonth == 29) 20f else 10f, 0f, 0f) }
        val s = visitStats(t, w, 1996, 2025)
        assertEquals(30, s.years.size)
        // leap years 1996 … 2024: eight of them
        assertEquals(8, s.years.count { it.high == 20f }); assertEquals(22, s.years.count { it.high == 10f })
        // the date itself rests on the leap years only, and says so
        assertEquals(1, s.byDate.size); assertEquals(8, s.byDate.single().years)
        // a window round it is a day longer in a leap year
        val round = Window.of(LocalDate.of(2027, 2, 27), LocalDate.of(2027, 3, 2))!!
        assertEquals(4, round.length(2023)); assertEquals(5, round.length(2024))
        val r = visitStats(t, round, 1996, 2025)
        assertEquals(5, r.byDate.size)
        assertEquals("the usual length is the commoner one", 4, r.length)
        assertEquals(22 * 4 + 8 * 5, r.days)
        // winter's months end on the last of February, whichever it is
        assertEquals(LocalDate.of(2024, 2, 29), Window.season(Season.WINTER).end(2023)); assertEquals(LocalDate.of(2023, 2, 28), Window.season(Season.WINTER).end(2022))
    }

    @Test fun missingYearsAreLeftOutAndCounted() {
        val w = Window(7, 1, 7, 10)
        // 2005 has no figures at all; 2010 has two of the ten days missing (80% < 90%); 2011 has one missing (90%: kept)
        val t = table(d0, d1) { d ->
            when {
                d.year == 2005 -> null
                d.year == 2010 && d.monthValue == 7 && d.dayOfMonth <= 2 -> null
                d.year == 2011 && d.monthValue == 7 && d.dayOfMonth == 5 -> null
                else -> Triple(25f, 15f, 2f)
            }
        }
        val s = visitStats(t, w, 1996, 2025)
        assertEquals(28, s.years.size); assertEquals(2, s.leftOut)
        assertFalse(s.years.any { it.year == 2005 || it.year == 2010 })
        val y11 = s.years.first { it.year == 2011 }
        assertEquals(9, y11.known); assertEquals(10, y11.days); assertEquals(18f, y11.rain, 1e-4f)
        // years the table does not reach are simply not there
        assertEquals(0, visitStats(t, w, 1950, 1960).let { it.years.size + it.leftOut })
        // a table that begins in mid-window: that year is not there either
        val late = table(LocalDate.of(2000, 7, 5), d1) { Triple(25f, 15f, 0f) }
        assertEquals(2001, visitStats(late, w, 1996, 2025).firstYear)
    }

    @Test fun theSouthernHemisphere() {
        // warm in January, cold in July, as south of the equator
        val t = table(d0, d1) { d -> val c = (20 + 10 * cos((d.dayOfYear - 15) / 365.0 * 2 * PI)).toFloat(); Triple(c, c - 8f, 0f) }
        val decFeb = visitStats(t, Window.season(Season.WINTER), 1996, 2025); val junAug = visitStats(t, Window.season(Season.SUMMER), 1996, 2025)
        assertTrue(decFeb.highs!!.p50 > junAug.highs!!.p50 + 10f)
        // the months keep their place; only the word turns
        assertEquals("Summer", seasonWord(Season.WINTER, -33.9)); assertEquals("Winter", seasonWord(Season.SUMMER, -33.9))
        assertEquals("Winter", seasonWord(Season.WINTER, 52.5)); assertEquals("Autumn", seasonWord(Season.SPRING, -33.9))
        assertNull("near the equator the four words mean little", seasonWord(Season.SUMMER, 1.3))
        assertEquals("Summer, Dec to Feb", seasonChip(Season.WINTER, -33.9, Locale.UK)); assertEquals("Winter, Dec to Feb", seasonChip(Season.WINTER, 52.5, Locale.UK))
        assertEquals("Jun to Aug", seasonChip(Season.SUMMER, 1.3, Locale.UK))
        assertEquals("July", windowWords(Window.month(7), 52.5, Locale.UK)); assertEquals("12 Jul to 26 Jul", windowWords(Window(7, 12, 7, 26), 52.5, Locale.UK))
        // daylight turns with the hemisphere too
        assertTrue(daylightHours(-33.9, LocalDate.of(2023, 12, 21)) > 14f); assertTrue(daylightHours(-33.9, LocalDate.of(2023, 6, 21)) < 10.2f)
        assertEquals(daylightHours(40.0, LocalDate.of(2023, 6, 21)), daylightHours(-40.0, LocalDate.of(2023, 12, 21)), 0.1f)
    }

    @Test fun aPlaceWithNoRainAtAll() {
        val t = table(d0, d1) { Triple(38f, 22f, 0f) }
        val s = visitStats(t, Window(7, 1, 7, 14), 1996, 2025)
        assertEquals(30, s.years.size)
        assertTrue(s.years.all { it.rain == 0f && it.rainDays == 0 && it.heavyDays == 0 && it.halfDays == 0 && it.dryRun == 14 && it.wetRun == 0 && it.heaviestOn == null })
        assertNull("no rain day, so no spread of what one brings", s.rainDayAmounts)
        assertEquals(s.days, s.dryDays); assertEquals(30 * 14, s.days)
        assertTrue(s.byDate.all { it.share == 1f })
        assertEquals(0f, s.spread { it.rain }!!.max, 0f)
        // nothing to fit a line through that moves: no trend is claimed
        assertFalse(windowTrend(s.years) { it.rain }?.holds ?: false)
    }

    @Test fun howTheRainComes() {
        // ten days: 30 mm on the 3rd, 12 on the 4th, 0.5 on the 5th (not a rain day), 2 on the 8th; the rest dry
        val fall = mapOf(3 to 30f, 4 to 12f, 5 to 0.5f, 8 to 2f)
        val t = table(d0, d1) { d -> Triple(20f + d.dayOfMonth, 10f, if (d.monthValue == 6) fall[d.dayOfMonth] ?: 0f else 0f) }
        val y = windowYear(t, LocalDate.of(2003, 6, 1), LocalDate.of(2003, 6, 10))!!
        assertEquals(44.5f, y.rain, 1e-4f)
        assertEquals("1 mm or more is a rain day", 3, y.rainDays); assertEquals("10 mm or more is a heavy one", 2, y.heavyDays)
        assertEquals(30f, y.heaviest); assertEquals(LocalDate.of(2003, 6, 3), y.heaviestOn)
        assertEquals("30 of 44.5 mm is over half, on one day", 1, y.halfDays)
        assertEquals("the 5th, 6th and 7th", 3, y.dryRun); assertEquals("the 3rd and 4th", 2, y.wetRun)
        assertEquals(25.5f, y.high, 1e-4f); assertEquals(30f, y.hottest); assertEquals(LocalDate.of(2003, 6, 10), y.hottestOn)
        val s = visitStats(t, Window(6, 1, 6, 10), 1996, 2025)
        assertEquals(90, s.rainDayAmounts!!.n); assertEquals(12f, s.rainDayAmounts!!.p50)
        assertEquals(300 - 90, s.dryDays)
        assertEquals(1f, s.spread { it.halfDays.toFloat() }!!.p50)
        // two equal days: half the rain takes one of them
        val two = table(d0, d1) { d -> Triple(20f, 10f, if (d.dayOfMonth == 2 || d.dayOfMonth == 9) 8f else 0f) }
        assertEquals(1, windowYear(two, LocalDate.of(2003, 6, 1), LocalDate.of(2003, 6, 10))!!.halfDays)
        // many light ones: ten days of 2 mm take five
        val light = table(d0, d1) { Triple(20f, 10f, 2f) }
        assertEquals(5, windowYear(light, LocalDate.of(2003, 6, 1), LocalDate.of(2003, 6, 10))!!.halfDays)
    }

    @Test fun sunWindAndSnowOnlyWhereTheyAreKept() {
        val bare = table(d0, d1) { Triple(1f, -4f, 3f) }
        val y = windowYear(bare, LocalDate.of(2003, 1, 1), LocalDate.of(2003, 1, 10))!!
        assertTrue(y.sun.isNaN()); assertTrue(y.wind.isNaN()); assertTrue(y.snow.isNaN()); assertEquals(-1, y.snowDays)
        assertNull(visitStats(bare, Window(1, 1, 1, 10), 1996, 2025).snowYears)
        val full = table(d0, d1, mapOf(
            Measure.SUN to { _ -> 2.5f }, Measure.WIND to { d -> 10f + d.dayOfMonth }, Measure.GUST to { d -> if (d.year == 2003 && d.dayOfMonth == 7) 95f else 40f },
            Measure.SNOW to { d -> if (d.year % 2 == 0 && d.dayOfMonth in 4..5) 3f else 0f },
        )) { Triple(1f, -4f, 3f) }
        val f = windowYear(full, LocalDate.of(2003, 1, 1), LocalDate.of(2003, 1, 10))!!
        assertEquals(2.5f, f.sun, 1e-4f); assertEquals(15.5f, f.wind, 1e-4f); assertEquals(95f, f.gust); assertEquals(0f, f.snow); assertEquals(0, f.snowDays)
        val s = visitStats(full, Window(1, 1, 1, 10), 1996, 2025)
        assertEquals("snow in the even years", 15, s.snowYears)
        assertEquals(6f, s.years.first { it.year == 2004 }.snow); assertEquals(2, s.years.first { it.year == 2004 }.snowDays)
        assertTrue(s.hasSun && s.hasWind)
    }

    // ── Lately, against the usual ──

    @Test fun theLastTwoWeeksBesideTheSameDatesBefore() {
        // the past: each year's 14 days had (year − 1995) mm in all, 1 mm a day from the start
        val past = table(d0, d1) { d -> Triple(10f + (d.year - 1996) * 0.1f, 2f, 0f) }.let { t ->
            val rain = t.col(Measure.RAIN)
            for (i in 0 until t.size) { val d = t.dates[i]; if (d.monthValue == 12 && d.dayOfMonth in 9..22 && d.dayOfMonth - 9 < d.year - 1995) rain[i] = 1f }
            t
        }
        val today = LocalDate.of(2026, 12, 23)
        // lately: 2 mm on each of ten days, by day 11.0°
        val lately = table(today.minusDays(14), today) { d -> Triple(11f, 3f, if (d.dayOfMonth in 9..18) 2f else 0f) }
        val r = recent(lately, past, today, 1996, 2025)!!
        assertEquals(LocalDate.of(2026, 12, 9), r.was.start); assertEquals(LocalDate.of(2026, 12, 22), r.was.end); assertEquals(14, r.was.days)
        assertEquals(20f, r.was.rain, 1e-4f); assertEquals(10, r.was.rainDays)
        assertEquals(30, r.of)
        // past totals are 1, 2, … 14, 14, … (capped by the fourteen days): 20 mm is more than every one of the thirty
        assertEquals(30, r.wetterThan)
        // by day 11.0° against 10.0 … 12.9: above the ten years under 11.0, level with one (a tie counts half, rounded down)
        assertEquals(10, r.warmerThan)
        // today itself and the days still to come are never part of "lately"
        assertFalse(r.was.end >= today)
        // with a day missing in the last two weeks beyond the tenth, nothing is said
        val holes = table(today.minusDays(14), today) { d -> if (d.dayOfMonth in 10..12) null else Triple(11f, 3f, 0f) }
        assertNull(recent(holes, past, today, 1996, 2025))
        assertEquals(3, rankAbove(5f, listOf(1f, 2f, 5f, 5f, 9f, Float.NaN)))
    }

    // ── Across the years ──

    @Test fun aTrendIsClaimedOnlyWhereTheYearsBearItOut() {
        val w = Window(7, 1, 7, 10)
        // a clean rise: 0.05° a year, and a wobble of a tenth
        val rising = table(d0, d1) { d -> Triple(25f + 0.05f * (d.year - 1996) + (if (d.year % 2 == 0) 0.1f else -0.1f), 15f, 0f) }
        val up = windowTrend(visitStats(rising, w, 1996, 2025).years) { it.high }!!
        assertTrue(up.holds); assertEquals(0.5f, up.perDecade, 0.05f); assertEquals(30, up.n); assertEquals(1996, up.firstYear); assertEquals(2025, up.lastYear)
        // scatter with nothing under it: a line can be fitted, but it is not claimed
        val noise = floatArrayOf(3f, -2f, 4f, -4f, 1f, -1f, 2f, -3f, 0f, 3f, -2f, 1f, -1f, 4f, -4f, 2f, -3f, 0f, 1f, -1f, 3f, -2f, 2f, -4f, 0f, 4f, -3f, 1f, -1f, 2f)
        val flat = table(d0, d1) { d -> Triple(25f + noise[d.year - 1996], 15f, 0f) }
        val none = windowTrend(visitStats(flat, w, 1996, 2025).years) { it.high }!!
        assertFalse(none.holds); assertEquals(30, none.n)
        // the same clean rise over twelve years is too few to claim
        val short = windowTrend(visitStats(rising, w, 2014, 2025).years) { it.high }!!
        assertEquals(12, short.n); assertFalse(short.holds)
        // the test itself, against the tables: for 30 years |r| must pass 0.361; for 86, 0.212
        assertTrue(supported(30, 0.37f)); assertFalse(supported(30, 0.35f)); assertTrue(supported(86, -0.22f)); assertFalse(supported(86, 0.20f))
        assertFalse(supported(19, 0.99f)); assertFalse(supported(30, Float.NaN))
        assertNull(windowTrend(emptyList()) { it.high })
    }

    @Test fun theYearByMonth() {
        // 31 mm every January (1 mm a day), nothing else; highs 5° in January and 25° in July
        val t = table(d0, d1) { d -> Triple(if (d.monthValue == 1) 5f else if (d.monthValue == 7) 25f else 15f, 0f, if (d.monthValue == 1) 1f else 0f) }
        val c = yearCurve(t, 1996, 2025)
        assertEquals(31f, c.rain[0], 1e-3f); assertEquals(0f, c.rain[6], 0f)
        assertEquals(5f, c.high[0], 1e-4f); assertEquals(25f, c.high[6], 1e-4f); assertEquals(0f, c.low[3], 0f)
        // a January with half its days missing in one year does not drag the usual total down
        val holes = table(d0, d1) { d -> if (d.year == 2000 && d.monthValue == 1 && d.dayOfMonth > 15) null else Triple(5f, 0f, if (d.monthValue == 1) 1f else 0f) }
        assertEquals(31f, yearCurve(holes, 1996, 2025).rain[0], 1e-3f)
    }

    // ── By the hour ──

    @Test fun rainByTheTimeOfDay() {
        // two years of hours; in the window (July) it rains 4 mm at 15:00 every day and nothing else; outside it, all night
        val start = LocalDate.of(2020, 1, 1).toEpochDay().toInt() * 24; val end = LocalDate.of(2022, 1, 1).toEpochDay().toInt() * 24
        val hs = IntArray(end - start) { start + it }
        fun july(h: Int) = LocalDate.ofEpochDay(Math.floorDiv(h, 24).toLong()).monthValue == 7
        val rain = FloatArray(hs.size) { val k = Math.floorMod(hs[it], 24); if (july(hs[it])) (if (k == 15) 4f else 0f) else (if (k < 6) 1f else 0f) }
        val humid = FloatArray(hs.size) { if (Math.floorMod(hs[it], 24) == 14) 40f else 80f }
        val h = HourTable(hs, mapOf(Measure.RAIN_H to rain, Measure.HUMID to humid))
        val b = byHour(h, Window.month(7))!!
        assertEquals(2 * 31 * 24, b.hours); assertEquals(2020, b.firstYear); assertEquals(2021, b.lastYear)
        assertEquals(1f, b.wetShare[15]); assertEquals(0f, b.wetShare[3]); assertEquals(1f, b.rainShare[15]); assertEquals(0f, b.rainShare[14])
        assertEquals(40f, b.humidity[14]); assertEquals(80f, b.humidity[2]); assertTrue("cloud was not kept", b.cloud.all { it.isNaN() })
        assertEquals((23 * 80 + 40) / 24f, b.mean(b.humidity), 1e-3f)
        // across the New Year the window's hours are those of both ends
        val w = Window(12, 30, 1, 2)
        assertEquals("30 and 31 December twice, 1 and 2 January twice", 8 * 24, byHour(h, w)!!.hours)
        assertNull("no hours of rain kept, no answer", byHour(HourTable(hs, mapOf(Measure.HUMID to humid)), Window.month(7)))
    }

    // ── Daylight ──

    @Test fun daylightIsWorkedOutFromTheLatitude() {
        assertEquals("the equator: a little over twelve hours all year", 12.1f, daylightHours(0.0, LocalDate.of(2023, 3, 20)), 0.15f)
        assertEquals(12.1f, daylightHours(0.0, LocalDate.of(2023, 12, 21)), 0.15f)
        assertEquals("60°N at midsummer: about eighteen and a half hours", 18.8f, daylightHours(60.0, LocalDate.of(2023, 6, 21)), 0.4f)
        assertEquals("60°N at midwinter: under six", 5.9f, daylightHours(60.0, LocalDate.of(2023, 12, 21)), 0.4f)
        assertEquals("the polar night", 0f, daylightHours(78.2, LocalDate.of(2023, 12, 21))); assertEquals("the midnight sun", 24f, daylightHours(78.2, LocalDate.of(2023, 6, 21)))
        assertEquals(24f, daylightHours(-90.0, LocalDate.of(2023, 12, 21)))
    }

    // ── Units, and the dates a person types ──

    @Test fun figuresAreKeptMetricAndShownInThePersonsUnits() {
        val t = table(d0, d1) { Triple(25f, 15f, 25.4f) }
        val s = visitStats(t, Window(7, 1, 7, 2), 1996, 2025)
        val us = Units(temp = TempUnit.F, rain = RainUnit.IN)
        assertEquals(25f, s.highs!!.p50); assertEquals(50.8f, s.spread { it.rain }!!.p50, 1e-3f)
        assertEquals(77f, us.show(Kind.TEMP, s.highs!!.p50), 1e-3f); assertEquals(2f, us.show(Kind.RAIN, s.spread { it.rain }!!.p50), 1e-3f)
        assertEquals("77°", us.temp(s.highs!!.p50)); assertEquals("25°", Units().temp(s.highs!!.p50))
        // a rain day is counted in millimetres whatever is shown: 0.9 mm is none, 1.0 mm is one
        val edge = table(d0, d1) { d -> Triple(25f, 15f, if (d.dayOfMonth == 1) 0.9f else 1.0f) }
        assertEquals(1, windowYear(edge, LocalDate.of(2003, 7, 1), LocalDate.of(2003, 7, 2))!!.rainDays)
    }

    @Test fun datesAsTyped() {
        val today = LocalDate.of(2026, 12, 23)
        assertEquals(LocalDate.of(2027, 7, 12), visitDate("2027/07/12", today)); assertEquals(LocalDate.of(2027, 7, 12), visitDate(" 2027-7-12 ", today))
        assertEquals("without its year: the next such day", LocalDate.of(2027, 7, 12), visitDate("07/12", today))
        assertEquals(LocalDate.of(2026, 12, 28), visitDate("12/28", today)); assertEquals(today, visitDate("12/23", today))
        assertNull(visitDate("12 July", today)); assertNull(visitDate("2027/13/01", today)); assertNull(visitDate("2027/02/30", today)); assertNull(visitDate("", today)); assertNull(visitDate("7", today))
    }

    // ── What is asked ──

    @Test fun theLastDaysAreAskedInColumnsTheForecastAlreadyUses() {
        val url = OpenMeteo.recentUrl(Place("Harbour", "On the coast", 50.1, -5.2))
        assertTrue(url.startsWith("https://api.open-meteo.com/v1/forecast?latitude=50.10&longitude=-5.20&daily="))
        assertTrue("past_days=14" in url && "forecast_days=1" in url && "timezone=auto" in url)
        val cols = url.substringAfter("daily=").substringBefore("&").split(",")
        assertEquals(listOf("temperature_2m_max", "temperature_2m_min", "precipitation_sum", "snowfall_sum", "wind_speed_10m_max"), cols)
        assertTrue("every one of them is a column the forecast request has", cols.all { it in OpenMeteo.forecastUrl(Place("Harbour", "", 50.1, -5.2)) })
        // and its answer reads as days
        val t = parseDayTable("""{"latitude":50.1,"longitude":-5.2,"daily":{"time":["2026-12-21","2026-12-22"],"temperature_2m_max":[9.5,10.1],"temperature_2m_min":[4.0,null],"precipitation_sum":[0.0,6.2],"snowfall_sum":[0,0],"wind_speed_10m_max":[22.0,31.5]}}""")
        assertEquals(2, t.size); assertEquals(6.2f, t.col(Measure.RAIN)[1]); assertTrue(t.col(Measure.LOW)[1].isNaN()); assertNotNull(t.lastDate)
    }

    // ── An answer that comes without a column it was asked for ──

    /** A made-up daily answer for 2020/07/01 to 2020/07/10 in the service's own shape, holding [cols]; [nulls] are named with no figure. */
    private fun dailyAnswer(cols: List<String>, nulls: Set<String> = emptySet()): String {
        val days = (1..10).map { "\"2020-07-%02d\"".format(it) }
        val body = cols.joinToString(",") { c -> "\"$c\":[" + (1..10).joinToString(",") { i -> if (c in nulls) "null" else if (c == "sunshine_duration") "${3600 * i}" else "${i % 4}.5" } + "]" }
        return """{"latitude":50.1,"longitude":-5.2,"elevation":12.0,"daily":{"time":[${days.joinToString(",")}],$body}}"""
    }

    @Test fun aDailyAnswerLackingAnyOneColumn_isReadWithoutIt_andTheColumnIsNamed() {
        val asked = VISIT_BASE + VISIT_EXTRA
        val names = asked.map { it.archive!! }
        assertEquals(listOf("temperature_2m_max", "temperature_2m_min", "precipitation_sum", "sunshine_duration", "wind_speed_10m_max", "wind_gusts_10m_max", "snowfall_sum"), names)
        val from = LocalDate.of(2020, 7, 1); val to = LocalDate.of(2020, 7, 10)
        assertTrue("whole, nothing lacks", parseDayTable(dailyAnswer(names)).lacking(asked).isEmpty())
        assertNull(lackingWords("The archive's", emptyList()))
        for (gone in asked) for (how in listOf("not named", "named with no figure")) {
            val json = if (how == "not named") dailyAnswer(names - gone.archive!!) else dailyAnswer(names, setOf(gone.archive!!))
            val t = parseDayTable(json)
            assertEquals("${gone.archive} $how", listOf(gone), t.lacking(asked))
            val said = lackingWords("The archive's", t.lacking(asked))!!
            assertTrue("the page names the column as the request writes it: $said", gone.archive!! in said && said.startsWith("The archive's answer held no "))
            // nothing throws; what rests on the column is left out and the rest stands
            val y = windowYear(t, from, to)
            val s = visitStats(t, Window(7, 1, 7, 10), 2020, 2020)
            yearCurve(t, 2020, 2020)
            if (gone in VISIT_BASE) {
                assertNull("${gone.archive}: a visit needs the high, the low and what fell, all three", y)
                assertTrue(s.years.isEmpty())
                assertNull("and so do the last days", recent(t, t, LocalDate.of(2020, 7, 11), 2019, 2019, span = 10))
            } else {
                assertNotNull(y); y!!
                assertEquals(10, y.known); assertFalse(y.high.isNaN()); assertFalse(y.rain.isNaN())
                assertEquals("${gone.archive}: its own figure is not a number, never a nought", gone == Measure.SUN, y.sun.isNaN())
                assertEquals(gone == Measure.WIND, y.wind.isNaN())
                assertEquals(gone == Measure.SNOW, y.snow.isNaN()); assertEquals(gone == Measure.SNOW, y.snowDays == -1)
                assertEquals(gone == Measure.GUST, y.gust.isNaN())
                assertEquals(1, s.years.size)
            }
        }
        assertEquals("two at once, in one sentence", "The archive's answer held no sunshine (sunshine_duration) and no snowfall (snowfall_sum)", lackingWords("The archive's", listOf(Measure.SUN, Measure.SNOW)))
        assertTrue("an answer with no days lacks nothing (that is another failure)", parseDayTable("""{"daily":{"time":[]}}""").lacking(asked).isEmpty())
    }

    @Test fun anHourlyAnswerLackingAColumn_isReadWithoutIt() {
        val asked = VISIT_HOURS
        val names = asked.map { it.hourly!! }
        assertEquals(listOf("precipitation", "snowfall", "relative_humidity_2m", "cloud_cover"), names)
        fun answer(cols: List<String>): String {
            val stamps = (0..47).map { "\"2020-07-%02dT%02d:00\"".format(1 + it / 24, it % 24) }
            return """{"hourly":{"time":[${stamps.joinToString(",")}],""" + cols.joinToString(",") { c -> "\"$c\":[" + (0..47).joinToString(",") { if (it % 5 == 0) "1.0" else "0.0" } + "]" } + "}}"
        }
        assertTrue(parseHourTable(answer(names)).lacking(asked).isEmpty())
        assertNotNull(byHour(parseHourTable(answer(names)), Window(7, 1, 7, 2)))
        for (gone in asked) {
            val h = parseHourTable(answer(names - gone.hourly!!))
            assertEquals(listOf(gone), h.lacking(asked))
            val b = byHour(h, Window(7, 1, 7, 2))
            if (gone == Measure.RAIN_H) assertNull("no hourly rain: no time of day at all", b)
            else { assertNotNull(b); assertTrue((if (gone == Measure.SNOW_H) b!!.snowingShare[0] else b!!.mean(if (gone == Measure.HUMID) b.humidity else b.cloud)).isNaN()); assertFalse(b.wetShare[0].isNaN()) }
        }
    }

    @Test fun whatAVisitAsks_toTheLetter() {
        val p = Place("Harbour", "On the coast", 50.1, -5.2)
        assertEquals(
            "https://archive-api.open-meteo.com/v1/archive?latitude=50.10&longitude=-5.20&start_date=1996-01-01&end_date=2025-12-31&daily=temperature_2m_max,temperature_2m_min,temperature_2m_mean,precipitation_sum,snowfall_sum,precipitation_hours,sunshine_duration,wind_speed_10m_max,wind_gusts_10m_max&timezone=auto",
            archiveUrl(p, LocalDate.of(1996, 1, 1), LocalDate.of(2025, 12, 31)))
        assertEquals(
            "https://archive-api.open-meteo.com/v1/archive?latitude=50.10&longitude=-5.20&start_date=1996-01-01&end_date=2025-12-31&daily=temperature_2m_mean,snowfall_sum,precipitation_hours,sunshine_duration,wind_speed_10m_max,wind_gusts_10m_max&timezone=auto",
            archiveUrlWith(p, LocalDate.of(1996, 1, 1), LocalDate.of(2025, 12, 31), EXTRA_DAILY))
        assertEquals(
            "https://archive-api.open-meteo.com/v1/archive?latitude=50.10&longitude=-5.20&start_date=2016-01-01&end_date=2025-12-31&hourly=temperature_2m,relative_humidity_2m,dew_point_2m,cloud_cover,pressure_msl,wind_speed_10m,precipitation,snowfall&timezone=auto",
            archiveHourlyUrl(p, LocalDate.of(2016, 1, 1), LocalDate.of(2025, 12, 31)))
        assertEquals(
            "https://api.open-meteo.com/v1/forecast?latitude=50.10&longitude=-5.20&daily=temperature_2m_max,temperature_2m_min,precipitation_sum,snowfall_sum,wind_speed_10m_max&timezone=auto&past_days=14&forecast_days=1",
            OpenMeteo.recentUrl(p))
        assertEquals("https://geocoding-api.open-meteo.com/v1/search?name=Millb&count=10&format=json&language=en", OpenMeteo.searchUrl("Millb", "en"))
    }
}
