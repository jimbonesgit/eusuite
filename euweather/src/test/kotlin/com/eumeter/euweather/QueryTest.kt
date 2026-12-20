package com.eumeter.euweather

import com.eumeter.euweather.core.Across
import com.eumeter.euweather.core.DayTable
import com.eumeter.euweather.core.Exploration
import com.eumeter.euweather.core.Form
import com.eumeter.euweather.core.Grain
import com.eumeter.euweather.core.HourTable
import com.eumeter.euweather.core.Kind
import com.eumeter.euweather.core.Measure
import com.eumeter.euweather.core.PRESETS
import com.eumeter.euweather.core.Period
import com.eumeter.euweather.core.PlaceDays
import com.eumeter.euweather.core.Query
import com.eumeter.euweather.core.Stat
import com.eumeter.euweather.core.XKind
import com.eumeter.euweather.core.decimate
import com.eumeter.euweather.core.doyText
import com.eumeter.euweather.core.eventOrigin
import com.eumeter.euweather.core.grainKey
import com.eumeter.euweather.core.grainSpan
import com.eumeter.euweather.core.hourOf
import com.eumeter.euweather.core.parseHourTable
import com.eumeter.euweather.core.runQuery
import com.eumeter.euweather.core.settled
import com.eumeter.euweather.core.yRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin

/**
 * EXPLORE'S ENGINE (2026-11-21): every question it can be asked, on made-up
 * days whose answers are known — years on x and their trend, counts past a
 * threshold, the date of the first frost, every step from hour to decade,
 * through the year, the day's hours, against another quantity, how often.
 * Where a figure is checked, it is checked against a plain day-by-day loop
 * written here, not against the engine's own arithmetic.
 */
class QueryTest {
    private val years = 1950..2009

    /** Highs: a seasonal wave, +0.02° a year; each July begins with (year − 1950) % 4 days at 32°. Lows 8° under. Rain 2 mm every third day. */
    private fun high(d: LocalDate): Float {
        val k = (d.year - 1950) % 4
        if (d.monthValue == 7 && d.dayOfMonth <= k) return 32f
        return (15 + 10 * sin(2 * PI * (d.dayOfYear - 110) / 365.25) + 0.02 * (d.year - 1950)).toFloat()
    }
    private fun rain(d: LocalDate): Float = if (d.toEpochDay() % 3 == 0L) 2f else 0f

    private val dates: List<LocalDate> = generateSequence(LocalDate.of(years.first, 1, 1)) { it.plusDays(1) }.takeWhile { it.year <= years.last }.toList()
    private val table = DayTable(dates, linkedMapOf(
        Measure.HIGH to FloatArray(dates.size) { high(dates[it]) },
        Measure.LOW to FloatArray(dates.size) { high(dates[it]) - 8f },
        Measure.RAIN to FloatArray(dates.size) { rain(dates[it]) },
    ))

    /** Ten years of hours: temperature peaking at 15:00 every day, humidity its mirror. */
    private val hours: HourTable = run {
        val start = LocalDate.of(2000, 1, 1).toEpochDay().toInt() * 24
        val end = LocalDate.of(2010, 1, 1).toEpochDay().toInt() * 24
        val hs = IntArray(end - start) { start + it }
        HourTable(hs, mapOf(
            Measure.TEMP_H to FloatArray(hs.size) { (10 + 5 * sin(2 * PI * (Math.floorMod(hs[it], 24) - 9) / 24.0)).toFloat() },
            Measure.HUMID to FloatArray(hs.size) { (70 - 20 * sin(2 * PI * (Math.floorMod(hs[it], 24) - 9) / 24.0)).toFloat() },
        ))
    }
    private val here = PlaceDays("Here", table, hours, lat = 52.0)
    private val all = Period(years.first, years.last)

    // ── Every question answers ──

    @Test fun everyAxisTimesEveryFigureAnswersOrSaysWhyNot() {
        var answered = 0
        for (across in Across.entries) for (stat in Stat.entries) for (y in listOf(Measure.HIGH, Measure.RAIN, Measure.TEMP_H)) for (form in Form.entries) {
            val q = Query(y = y, stat = stat, threshold = if (y == Measure.RAIN) 1f else 20f, across = across, form = form, x = Measure.LOW, periodB = 1950..1959, highlight = setOf(2005)).settled()
            // A settled question is one the engine accepts: its figure, step and form suit it.
            assertTrue("$q", q.stat != Stat.SUM || q.y.additive)
            val a = runQuery(q, listOf(here), Period(2000, 2009))
            if (a.panel == null) { assertTrue("$q says why", a.missing.isNotEmpty() || a.basis.all { it.days == 0 }); continue }
            answered++
            val p = a.panel!!
            assertNotNull("$q has a y range", yRange(p))
            for (s in p.series) assertEquals(s.xs.size, s.ys.size)
        }
        assertTrue(answered > 200)
    }

    @Test fun aQuestionThatNoLongerFitsSettlesOnOneThatDoes() {
        // A total of temperatures means nothing: the mean instead.
        assertEquals(Stat.MEAN, Query(Measure.HIGH, Stat.SUM).settled().stat)
        // Dates of events only along years.
        assertEquals(Grain.YEAR, Query(Measure.LOW, Stat.FIRST_BELOW, across = Across.TIME, grain = Grain.MONTH).settled().grain)
        // Boxes don't suit a count over time; hours don't suit a daily quantity.
        assertEquals(Form.LINE, Query(Measure.HIGH, Stat.ABOVE, 30f, Across.TIME, form = Form.BOXES).settled().form)
        assertEquals(Grain.YEAR, Query(Measure.HIGH, across = Across.TIME, grain = Grain.HOUR).settled().grain)
        assertEquals(Grain.HOUR, Query(Measure.TEMP_H, across = Across.TIME, grain = Grain.HOUR).settled().grain)
        assertEquals(Form.POINTS, Query(across = Across.VARIABLE, form = Form.LINE).settled().form)
    }

    // ── Years along x ──

    @Test fun yearsAlongXAreEachYearsFigureWithItsTrend() {
        val a = runQuery(Query(Measure.HIGH, Stat.MEAN, across = Across.TIME, grain = Grain.YEAR, form = Form.POINTS), listOf(here), all)
        val p = a.panel!!
        assertEquals(XKind.YEAR, p.xKind)
        val s = p.series.single()
        assertEquals(60, s.xs.size)
        assertEquals(1950f, s.xs.first(), 0f); assertEquals(2009f, s.xs.last(), 0f)
        // Against a plain loop over the year's days.
        for (y in listOf(1950, 1977, 2009)) {
            val mean = dates.filter { it.year == y }.map { high(it).toDouble() }.average().toFloat()
            assertEquals(mean, s.ys[y - 1950], 1e-3f)
        }
        // The trend: +0.02° a year is +0.2° a decade (the July hot days wobble it a little).
        val t = a.trends.single()
        assertEquals(0.2f, t.perDecade, 0.03f)
        assertTrue(t.fit.r > 0.9f)
        assertEquals(60, t.fit.n)
    }

    @Test fun anIncompleteYearIsLeftOutAndCounted() {
        val holes = table.col(Measure.HIGH).copyOf().also { a -> for (i in dates.indices) if (dates[i].year == 1960 && dates[i].monthValue <= 2) a[i] = Float.NaN }
        val t = PlaceDays("H", DayTable(dates, mapOf(Measure.HIGH to holes)))
        val a = runQuery(Query(Measure.HIGH, across = Across.TIME, grain = Grain.YEAR), listOf(t), all)
        val s = a.panel!!.series.single()
        assertEquals(59, s.xs.size)
        assertTrue(1960f !in s.xs.toList())
        assertEquals(1, a.basis.single().leftOut)
    }

    @Test fun daysPastAThresholdAreCountedEachYear() {
        val a = runQuery(Query(Measure.HIGH, Stat.ABOVE, 30f, Across.TIME, Grain.YEAR, form = Form.BARS), listOf(here), all)
        val p = a.panel!!
        assertEquals(Kind.COUNT, p.kind); assertEquals("days", p.unit)
        val s = p.series.single()
        for ((i, y) in years.withIndex()) assertEquals("$y", ((y - 1950) % 4).toFloat(), s.ys[i], 0f)
        // Below: frost days per year, against a loop.
        val f = runQuery(Query(Measure.LOW, Stat.BELOW, 0f, Across.TIME, Grain.YEAR), listOf(here), all).panel!!.series.single()
        assertEquals(dates.count { it.year == 1990 && high(it) - 8f < 0f }.toFloat(), f.ys[1990 - 1950], 0f)
        // Per decade, at a decade's step.
        val d = runQuery(Query(Measure.HIGH, Stat.ABOVE, 30f, Across.TIME, Grain.DECADE), listOf(here), all).panel!!.series.single()
        assertEquals(6, d.xs.size)
        assertEquals((1950..1959).sumOf { (it - 1950) % 4 }.toFloat(), d.ys[0], 0f)
    }

    // ── Dates of events ──

    @Test fun theFirstFrostIsADateInTheColdSeasonEachYear() {
        val a = runQuery(Query(Measure.LOW, Stat.FIRST_BELOW, 0f, Across.TIME, Grain.YEAR, form = Form.POINTS), listOf(here), all)
        val p = a.panel!!
        assertEquals(Kind.DOY, p.kind); assertEquals(7, p.origin)         // north: the cold season runs from 1 July
        val s = p.series.single()
        // 2009's cold season runs into 2010, which isn't there: left out. So 1950…2008.
        assertEquals(59, s.xs.size)
        for (y in listOf(1950, 1990, 2008)) {
            val start = LocalDate.of(y, 7, 1)
            val first = generateSequence(start) { it.plusDays(1) }.first { high(it) - 8f < 0f }
            assertEquals("$y", (first.toEpochDay() - start.toEpochDay()).toFloat(), s.ys[s.xs.toList().indexOf(y.toFloat())], 0f)
        }
        assertTrue(doyText(s.ys[0], 7, Locale.ROOT).matches(Regex("\\d+ \\w+")))
        // The last frost of the same seasons comes later in the season than the first.
        val last = runQuery(Query(Measure.LOW, Stat.LAST_BELOW, 0f, Across.TIME, Grain.YEAR), listOf(here), all).panel!!.series.single()
        assertTrue(last.ys[0] > s.ys[0])
        // Warming of 0.02° a year makes frosts come later, so the fitted line rises.
        assertTrue(a.trends.single().perDecade >= 0f)
    }

    @Test fun aYearWithNoSuchDayIsSaidApartAndTheSouthFlipsTheSeasons() {
        val none = runQuery(Query(Measure.HIGH, Stat.FIRST_ABOVE, 31f, Across.TIME, Grain.YEAR), listOf(here), all)
        // A quarter of the years have no day over 31° (k = 0).
        assertEquals(15, none.none.single().second)
        assertEquals(45, none.panel!!.series.single().xs.size)
        assertEquals(1, eventOrigin(Stat.FIRST_ABOVE, south = false))
        assertEquals(7, eventOrigin(Stat.FIRST_ABOVE, south = true))
        assertEquals(1, eventOrigin(Stat.FIRST_BELOW, south = true))
    }

    // ── Steps ──

    @Test fun everyStepGathersItsOwnDays() {
        val d = LocalDate.of(2001, 12, 15)
        val e = d.toEpochDay().toInt()
        // A December belongs to the next year's winter.
        assertEquals(2002 * 4, grainKey(e, 2001, 12, Grain.SEASON))
        assertEquals(LocalDate.of(2001, 12, 1).toEpochDay().toInt(), grainSpan(2002 * 4, Grain.SEASON).first)
        assertEquals(LocalDate.of(2002, 2, 28).toEpochDay().toInt(), grainSpan(2002 * 4, Grain.SEASON).last)
        // Weeks run Monday to Sunday.
        val wk = grainSpan(grainKey(e, 2001, 12, Grain.WEEK), Grain.WEEK)
        assertEquals(java.time.DayOfWeek.MONDAY, LocalDate.ofEpochDay(wk.first.toLong()).dayOfWeek)
        assertTrue(e in wk)
        assertEquals(2000, grainKey(e, 2001, 12, Grain.DECADE))
        for (g in listOf(Grain.DAY, Grain.WEEK, Grain.MONTH, Grain.SEASON, Grain.YEAR, Grain.DECADE)) {
            val a = runQuery(Query(Measure.RAIN, Stat.SUM, across = Across.TIME, grain = g), listOf(here), Period(1990, 1999))
            val s = a.panel!!.series.single()
            // The totals of the whole steps add up to no more than the period's rain; with every step whole, exactly it.
            val total = dates.filter { it.year in 1990..1999 }.sumOf { rain(it).toDouble() }
            val sum = s.ys.filter { !it.isNaN() }.sum()
            assertTrue("$g", sum <= total + 1e-3)
            if (g == Grain.DAY || g == Grain.MONTH || g == Grain.YEAR || g == Grain.DECADE) assertEquals("$g", total.toFloat(), sum, 0.01f)
        }
        // A step that only partly lies in the period (a season straddling it) is left out, not halved.
        val seasons = runQuery(Query(Measure.HIGH, across = Across.TIME, grain = Grain.SEASON), listOf(here), Period(1990, 1999)).panel!!.series.single()
        assertEquals(39, seasons.xs.size)   // 40 seasons, less the winter 1989–90 that is only two-thirds in
    }

    @Test fun hoursAreTheirOwnStep() {
        val a = runQuery(Query(Measure.TEMP_H, Stat.MEAN, across = Across.TIME, grain = Grain.HOUR), listOf(here), Period(2005, 2005))
        val s = a.panel!!.series.single()
        assertEquals(365 * 24, s.xs.size)
        // By the day, the hours average out to the wave's middle.
        val day = runQuery(Query(Measure.TEMP_H, Stat.MEAN, across = Across.TIME, grain = Grain.DAY), listOf(here), Period(2005, 2005)).panel!!.series.single()
        assertEquals(10f, day.ys[100], 1e-3f)
        val hi = runQuery(Query(Measure.TEMP_H, Stat.MAX, across = Across.TIME, grain = Grain.DAY), listOf(here), Period(2005, 2005)).panel!!.series.single()
        assertEquals(15f, hi.ys[100], 1e-3f)
    }

    // ── Through the year, through the day ──

    @Test fun throughTheYearIsTheSpreadPerDateWithYearsLaidOver() {
        val a = runQuery(Query(Measure.HIGH, Stat.MEAN, across = Across.DAY_OF_YEAR, highlight = setOf(2009)), listOf(here), Period(1980, 2009))
        val p = a.panel!!
        assertEquals(XKind.SLOT, p.xKind)
        val band = p.series.first { it.year == null }.band!!
        for (k in 0 until 366) assertTrue(band[0][k] <= band[2][k] && band[2][k] <= band[4][k])
        assertNotNull(p.series.single { it.year == 2009 })
        // Frost chance per date: a share of the days.
        val f = runQuery(Query(Measure.LOW, Stat.BELOW, 0f, Across.DAY_OF_YEAR), listOf(here), Period(1980, 2009)).panel!!
        assertEquals(Kind.PERCENT, f.kind)
        assertTrue(f.series.single().ys[15] > 50f && f.series.single().ys[200] == 0f)
        // Totals run from 1 January.
        val r = runQuery(Query(Measure.RAIN, Stat.SUM, across = Across.DAY_OF_YEAR), listOf(here), Period(1980, 2009)).panel!!.series.single()
        assertTrue(r.ys[364] > r.ys[100] && r.ys[100] > r.ys[0])
    }

    @Test fun byMonthIsEachMonthAcrossTheYears() {
        val a = runQuery(Query(Measure.RAIN, Stat.SUM, across = Across.MONTH_OF_YEAR, form = Form.BOXES), listOf(here), Period(1980, 2009)).panel!!
        assertEquals(XKind.GROUP, a.xKind); assertEquals(12, a.boxes.size)
        assertEquals(30, a.boxes[0].dist.n)
        val line = runQuery(Query(Measure.HIGH, across = Across.MONTH_OF_YEAR, form = Form.LINE), listOf(here), Period(1980, 2009)).panel!!
        assertEquals(XKind.MONTH, line.xKind)
        assertTrue(line.series.single().ys[6] > line.series.single().ys[0])
    }

    @Test fun theDaysHoursPeakWhereTheyDo() {
        val a = runQuery(Query(Measure.TEMP_H, Stat.MEAN, across = Across.HOUR_OF_DAY), listOf(here), Period(2000, 2009))
        val s = a.panel!!.series.single()
        assertEquals(XKind.HOUR, a.panel!!.xKind)
        assertEquals(15, s.ys.indices.maxByOrNull { s.ys[it] })
        // A daily quantity has no hours: said.
        val d = runQuery(Query(Measure.HIGH, across = Across.HOUR_OF_DAY), listOf(here), Period(2000, 2009))
        assertNull(d.panel); assertTrue(d.missing.isNotEmpty())
        // Not fetched yet at a place: said, with what would bring it.
        val bare = runQuery(Query(Measure.TEMP_H, across = Across.HOUR_OF_DAY), listOf(PlaceDays("Bare", table)), Period(2000, 2009))
        assertTrue(bare.missing.single().contains("hourly"))
    }

    // ── Against each other, how often, beside each other ──

    @Test fun aScatterPairsTheSameStepAndFitsALine() {
        val a = runQuery(Query(Measure.LOW, Stat.MEAN, across = Across.VARIABLE, grain = Grain.MONTH, x = Measure.HIGH), listOf(here), Period(2000, 2002))
        val s = a.panel!!.series.single()
        assertEquals(36, s.xs.size)
        val f = com.eumeter.euweather.core.fit(s.xs, s.ys)!!
        assertEquals(1f, f.r, 1e-4f); assertEquals(1f, f.slope, 1e-3f); assertEquals(-8f, f.intercept, 1e-2f)
    }

    @Test fun aHistogramCountsEveryDayAndComparesPeriodsAsShares() {
        val a = runQuery(Query(Measure.HIGH, across = Across.VALUES, grain = Grain.DAY, form = Form.BARS), listOf(here), Period(2000, 2009))
        val s = a.panel!!.series.single()
        assertEquals(dates.count { it.year in 2000..2009 }, s.n!!.sum())
        assertEquals(Kind.COUNT, a.panel!!.kind)
        val two = runQuery(Query(Measure.HIGH, across = Across.VALUES, grain = Grain.DAY, periodB = 1950..1959), listOf(here), Period(2000, 2009)).panel!!
        assertEquals(Kind.PERCENT, two.kind)
        assertEquals(listOf("2000–2009", "1950–1959"), two.series.map { it.label })
        for (x in two.series) assertEquals(100f, x.ys.sum(), 0.01f)
        // The same bins for both, so they can be read side by side.
        assertEquals(two.series[0].xs.toList(), two.series[1].xs.toList())
    }

    @Test fun placesSideBySideAreASeriesEach() {
        val b = PlaceDays("There", DayTable(dates, linkedMapOf(Measure.HIGH to FloatArray(dates.size) { high(dates[it]) + 3f })))
        val a = runQuery(Query(Measure.HIGH, across = Across.TIME, grain = Grain.YEAR), listOf(here, b), all).panel!!
        assertEquals(listOf("Here", "There"), a.series.map { it.label })
        assertEquals(3f, a.series[1].ys[10] - a.series[0].ys[10], 1e-3f)
        // What one place lacks is said, the other still drawn.
        val r = runQuery(Query(Measure.RAIN, Stat.SUM, across = Across.TIME, grain = Grain.YEAR), listOf(here, b), all)
        assertEquals(listOf("Precipitation at There"), r.missing)
        assertEquals(1, r.panel!!.series.size)
    }

    @Test fun everyPresetAnswers() {
        for (pr in PRESETS) {
            val q = pr.query.copy(highlight = setOf(2009))
            val a = runQuery(q, listOf(here), pr.period(1950, 2009, false))
            // (the made-up table has no hours, snow, sun or gusts: those are fetched when first asked for)
            assertTrue(pr.id, a.panel != null || pr.query.y.isHourly || !here.has(pr.query.y))
            assertEquals(pr.id, q, q.settled())
        }
        // Back and forth through the kept form.
        val e = Exploration(emptyList(), null, PRESETS.first().query)
        assertEquals(e, Exploration.parse(e.toJson()))
    }

    // ── Reading and drawing ──

    @Test fun hoursAreReadFromTheArchiveAnswer() {
        assertEquals(LocalDate.of(2016, 3, 4).toEpochDay().toInt() * 24 + 5, hourOf("2016-03-04T05:00"))
        val h = parseHourTable("""{"latitude":52.5,"longitude":13.4,"elevation":38,"hourly":{"time":["2016-03-04T00:00","2016-03-04T01:00","2016-03-05T00:00"],"temperature_2m":[1.5,null,3],"cloud_cover":[10,20,30]}}""")
        assertEquals(3, h.size)
        assertEquals(h.hours[0] + 24, h.hours[2])
        assertTrue(h.col(Measure.TEMP_H)[1].isNaN())
        assertTrue(h.has(Measure.CLOUD)); assertTrue(!h.has(Measure.HUMID))
        assertEquals(LocalDate.of(2016, 3, 5), h.lastDate)
    }

    @Test fun aLongLineIsThinnedToTheColumnsButKeepsItsPeaks() {
        val n = 30_000
        val xs = FloatArray(n) { it.toFloat() }
        val ys = FloatArray(n) { if (it == 12_345) 99f else if (it == 22_222) -99f else (it % 7).toFloat() }
        val (dx, dy) = decimate(xs, ys, 0f, n.toFloat(), 400)
        assertTrue(dx.size <= 400 * 4 + 10)
        assertTrue(99f in dy.toList()); assertTrue(-99f in dy.toList())
        // In order along x.
        for (i in 1 until dx.size) assertTrue(dx[i] >= dx[i - 1])
        // A short line is left as it is.
        assertEquals(10, decimate(FloatArray(10) { it.toFloat() }, FloatArray(10), 0f, 10f, 400).first.size)
    }
}
