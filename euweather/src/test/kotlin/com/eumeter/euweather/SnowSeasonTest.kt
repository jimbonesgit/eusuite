package com.eumeter.euweather

import com.eumeter.euweather.core.Across
import com.eumeter.euweather.core.DailySeries
import com.eumeter.euweather.core.DayTable
import com.eumeter.euweather.core.Deep
import com.eumeter.euweather.core.Form
import com.eumeter.euweather.core.Grain
import com.eumeter.euweather.core.HourTable
import com.eumeter.euweather.core.Measure
import com.eumeter.euweather.core.NO_TURN
import com.eumeter.euweather.core.PRESETS
import com.eumeter.euweather.core.Period
import com.eumeter.euweather.core.PlaceDays
import com.eumeter.euweather.core.Query
import com.eumeter.euweather.core.Season
import com.eumeter.euweather.core.Stat
import com.eumeter.euweather.core.TOPICS
import com.eumeter.euweather.core.Window
import com.eumeter.euweather.core.byHour
import com.eumeter.euweather.core.byYear
import com.eumeter.euweather.core.cumulative
import com.eumeter.euweather.core.eventOrigin
import com.eumeter.euweather.core.grainKey
import com.eumeter.euweather.core.grainSpan
import com.eumeter.euweather.core.monthOrder
import com.eumeter.euweather.core.often
import com.eumeter.euweather.core.records
import com.eumeter.euweather.core.runQuery
import com.eumeter.euweather.core.season
import com.eumeter.euweather.core.seasonName
import com.eumeter.euweather.core.snowYearStart
import com.eumeter.euweather.core.turnOf
import com.eumeter.euweather.core.visitStats
import com.eumeter.euweather.core.windowYear
import com.eumeter.euweather.core.yearName
import com.eumeter.euweather.core.yearsTrend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

/**
 * SNOW AS RAIN HAS IT, AND A SEASON AS ONE THING (Jim, 2027-01-01), on made-up days that can be counted by hand:
 * 2 cm on the 10th and 3 cm on the 11th of every December and January, 12 cm on 2010/01/20; warmer by a
 * tenth of a degree each year. Nothing is fetched.
 */
class SnowSeasonTest {
    private val dates = generateSequence(LocalDate.of(2000, 1, 1)) { it.plusDays(1) }.takeWhile { it.year < 2020 }.toList()
    private fun snow(d: LocalDate) = when {
        d == LocalDate.of(2010, 1, 20) -> 12f
        d.monthValue !in listOf(12, 1) -> 0f
        d.dayOfMonth == 10 -> 2f
        d.dayOfMonth == 11 -> 3f
        else -> 0f
    }
    private fun col(f: (LocalDate) -> Float) = FloatArray(dates.size) { f(dates[it]) }
    private val table = DayTable(dates, linkedMapOf(
        Measure.HIGH to col { it.year * 0.1f - 195f }, Measure.LOW to col { it.year * 0.1f - 201f }, Measure.MEAN to col { it.year * 0.1f - 198f },
        Measure.RAIN to col { snow(it) }, Measure.SNOW to col { snow(it) }))
    private val north = PlaceDays("Here", table, lat = 50.0)
    private val south = PlaceDays("There", table, lat = -40.0)
    private val winter = Season.WINTER.months

    @Test fun aYearBeginsWhereTheSeasonDoes() {
        assertEquals(12, turnOf(winter)); assertEquals(11, turnOf(setOf(11, 12, 1, 2, 3)))
        assertEquals("a season inside one year needs no turn", NO_TURN, turnOf(Season.SUMMER.months))
        assertEquals(NO_TURN, turnOf(emptySet())); assertEquals("snow all year round begins at midsummer", 7, turnOf(emptySet(), cold = true))
        assertEquals("in the south midsummer is January already", NO_TURN, turnOf(emptySet(), cold = true, south = true))
        assertEquals(listOf(12, 1, 2), monthOrder(winter, 12)); assertEquals(listOf(7, 8, 9, 10, 11, 12, 1, 2, 3, 4, 5, 6), monthOrder(emptySet(), 7))
        val dec = LocalDate.of(2009, 12, 15)
        assertEquals(2010, grainKey(dec.toEpochDay().toInt(), 2009, 12, Grain.YEAR, 12))
        val span = grainSpan(2010, Grain.YEAR, 12)
        assertEquals(LocalDate.of(2009, 12, 1), LocalDate.ofEpochDay(span.first.toLong())); assertEquals(LocalDate.of(2010, 11, 30), LocalDate.ofEpochDay(span.last.toLong()))
        assertEquals("2009/10", yearName(2010, 12)); assertEquals("1999/00", yearName(2000, 12)); assertEquals("2010", yearName(2010, NO_TURN))
    }

    @Test fun aWinterIsOneThing_acrossNewYear() {
        val p = runQuery(Query(Measure.SNOW, Stat.SUM, across = Across.TIME, grain = Grain.YEAR, form = Form.BARS), listOf(north), Period(2000, 2019, winter)).panel!!
        val s = p.series.single()
        assertEquals("twenty Januaries, but the first and last winters are not whole", 19, s.ys.size)
        assertEquals("December 2009 (5 cm) with January 2010 (17 cm)", 22f, s.ys.max(), 1e-3f)
        assertEquals(18, s.ys.count { it == 10f })
        assertEquals(12, p.turn)
        val t = runQuery(Query(Measure.SNOW, Stat.SUM, across = Across.MONTH_OF_YEAR, form = Form.BOXES), listOf(north), Period(2000, 2019, winter)).panel!!
        assertEquals("drawn as it is lived", listOf("Dec", "Jan", "Feb"), t.boxes.map { it.group }); assertEquals(listOf(12, 1, 2), t.months)
        val days = runQuery(Query(Measure.SNOW, Stat.ABOVE, 0f, Across.DAY_OF_YEAR, form = Form.LINE), listOf(north), Period(2000, 2019, winter)).panel!!.series.first()
        assertEquals("the season's own days and no others", 91, days.xs.size)
    }

    @Test fun firstSnowIsTheColdSeasons_whicheverWayItIsAsked() {
        assertEquals(7, eventOrigin(Stat.FIRST_ABOVE, false, Measure.SNOW)); assertEquals(1, eventOrigin(Stat.FIRST_ABOVE, true, Measure.SNOW))
        assertEquals("and the first hot day stays the year's", 1, eventOrigin(Stat.FIRST_ABOVE, false, Measure.HIGH))
        assertEquals("turned round for the frost of the south", 1, eventOrigin(Stat.FIRST_BELOW, true, Measure.LOW))
    }

    @Test fun aSeasonIsCalledWhatItIsThere() {
        assertEquals("Winter", seasonName(Season.WINTER, 50.0, Locale.UK)); assertEquals("Summer", seasonName(Season.WINTER, -40.0, Locale.UK))
        assertEquals("Dec–Feb", seasonName(Season.WINTER, 1.0, Locale.UK))
        for (s in Season.entries) assertEquals(s, Window.season(s).season())
        assertEquals(null, Window(12, 2, 2, 28).season())
    }

    @Test fun aWindowKnowsItsSnowAsItsRain() {
        val y = windowYear(table, LocalDate.of(2009, 12, 1), LocalDate.of(2010, 2, 28))!!
        assertEquals(22f, y.snow, 1e-3f); assertEquals(5, y.snowDays); assertEquals(12f, y.snowiest, 0f); assertEquals(LocalDate.of(2010, 1, 20), y.snowiestOn)
        assertEquals(1, y.heavySnowDays); assertEquals(2, y.snowRun)
        val s = visitStats(table, Window.season(Season.WINTER), 2000, 2019)
        assertTrue(s.hasSnow); assertEquals(2009, s.snowiest!!.year)
        assertEquals(s.snowed, s.snowDayAmounts!!.n)
        val tenth = s.byDate.single { it.month == 12 && it.day == 10 }
        assertEquals("snow on this date every winter", tenth.snowKnown, tenth.snowed); assertTrue(tenth.snowShare in 0.01f..1f)
        assertEquals(0, s.byDate.single { it.month == 2 && it.day == 15 }.pooledSnowed)
        val bare = visitStats(DayTable(dates, linkedMapOf(Measure.HIGH to table.col(Measure.HIGH), Measure.LOW to table.col(Measure.LOW), Measure.RAIN to table.col(Measure.RAIN))), Window(1, 1, 1, 15), 2001, 2010)
        assertTrue("no snowfall kept: not said to be none", !bare.hasSnow && bare.byDate.all { it.snowShare.isNaN() })
    }

    @Test fun aTrendIsOfTheYearsThatHaveAFigure() {
        val t = yearsTrend(listOf(2001, 2002, 2003, 2004), floatArrayOf(1f, Float.NaN, 3f, 4f))!!
        assertEquals(10f, t.perDecade, 1e-3f); assertEquals(3, t.n)
    }

    @Test fun theRunningTotalOfSnowIsAWinters() {
        assertEquals(7, snowYearStart(50.0)); assertEquals(1, snowYearStart(-40.0))
        val s = DailySeries(dates, table.col(Measure.HIGH), table.col(Measure.LOW), table.col(Measure.RAIN), snow = table.col(Measure.SNOW))
        val by = cumulative(s, s.snow, 7)
        assertTrue("2000's own beginning, in July 1999, is not here", 1999 !in by)
        assertEquals(22f, by.getValue(2009)[365], 1e-3f); assertEquals(10f, by.getValue(2010)[365], 1e-3f); assertEquals(0f, by.getValue(2009)[100], 0f)
        assertTrue("this winter stops where its days do", by.getValue(2019)[365].isNaN())
        assertEquals(12f, records(s).snowiest!!.value, 0f); assertEquals(3f, records(s, 12).snowiest!!.value, 0f)
        assertTrue(s.hasSnow); assertTrue(!DailySeries(dates, s.max, s.min, s.rain).hasSnow)
        assertTrue(DailySeries(dates, s.max, s.min, s.rain).withSnow(s).snow.contentEquals(s.snow))
        val cut = DailySeries(dates.take(100), s.max.copyOf(100), s.min.copyOf(100), s.rain.copyOf(100)).then(DailySeries(dates.drop(100), s.max.copyOfRange(100, s.size), s.min.copyOfRange(100, s.size), s.rain.copyOfRange(100, s.size)))
        assertEquals(s.size, cut.size); assertTrue(cut.max.contentEquals(s.max))
    }

    @Test fun theDaysDeepFiguresHaveSnowDaysToo() {
        assertEquals(3f, byYear(table, Deep.SNOW_DAYS, 1, 2000, 2019).of(2010), 0f); assertEquals(17f, byYear(table, Deep.SNOW, 1, 2000, 2019).of(2010), 1e-3f)
        assertNotNull(often(table, Measure.SNOW, 1, 2000, 2019))
    }

    @Test fun theTimeOfDayOfSnow() {
        val h0 = LocalDate.of(2016, 1, 1).toEpochDay().toInt() * 24
        val h = HourTable(IntArray(48) { h0 + it }, mapOf(Measure.RAIN_H to FloatArray(48) { 0f }, Measure.SNOW_H to FloatArray(48) { if (it % 24 == 6) 1f else if (it == 7) 2f else 0f }))
        val b = byHour(h, Window(1, 1, 1, 2))!!
        assertEquals(1f, b.snowingShare[6], 0f); assertEquals(0.5f, b.snowingShare[7], 0f); assertEquals(0.5f, b.snowShare[6], 1e-4f); assertEquals(0f, b.snowShare[12], 0f)
    }

    @Test fun snowIsATopicWithEveryKindOfQuestionRainHas() {
        val of = { id: String -> TOPICS.single { it.id == id }.presets.map { it.query } }
        val asks = { qs: List<Query> -> qs.map { it.across to it.stat.isEvent }.toSet() }
        assertTrue("${asks(of("rain")) - asks(of("snow"))}", asks(of("snow")).containsAll(asks(of("rain"))))
        for (pr in PRESETS.filter { it.query.y == Measure.SNOW }) for (here in listOf(north, south)) {
            val a = runQuery(pr.query, listOf(here), pr.period(2000, 2019, here === south))
            assertNotNull("${pr.id} ${here.name}", a.panel)
        }
    }
}
