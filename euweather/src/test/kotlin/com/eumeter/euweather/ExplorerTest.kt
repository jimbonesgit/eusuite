package com.eumeter.euweather

import com.eumeter.common.Csv
import com.eumeter.euweather.core.Chart
import com.eumeter.euweather.core.DayTable
import com.eumeter.euweather.core.Exploration
import com.eumeter.euweather.core.GroupBy
import com.eumeter.euweather.core.Kind
import com.eumeter.euweather.core.Measure
import com.eumeter.euweather.core.Period
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.PlaceDays
import com.eumeter.euweather.core.PlotSpec
import com.eumeter.euweather.core.RowTest
import com.eumeter.euweather.core.Season
import com.eumeter.euweather.core.Step
import com.eumeter.euweather.core.TableCell
import com.eumeter.euweather.core.TableCol
import com.eumeter.euweather.core.TableView
import com.eumeter.euweather.core.TempUnit
import com.eumeter.euweather.core.Units
import com.eumeter.euweather.core.XKind
import com.eumeter.euweather.core.arrangeRows
import com.eumeter.euweather.core.buckets
import com.eumeter.euweather.core.csvNumber
import com.eumeter.euweather.core.daysIn
import com.eumeter.euweather.core.expectedDays
import com.eumeter.euweather.core.fit
import com.eumeter.euweather.core.mergeDays
import com.eumeter.euweather.core.nearestIndex
import com.eumeter.euweather.core.parseDayTable
import com.eumeter.euweather.core.parseFilter
import com.eumeter.euweather.core.shapePlot
import com.eumeter.euweather.core.show
import com.eumeter.euweather.core.slot
import com.eumeter.euweather.core.tableCsvRows
import com.eumeter.euweather.core.xRange
import com.eumeter.euweather.core.yRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * Explore › Data and the shared table (2026-11-20): sorting, filtering and
 * CSV of every table; the archive's daily rows read, merged, cut to a period,
 * gathered into months and years; and each drawing's numbers shaped. Made-up
 * figures and the kept Berlin answer; nothing touches the network.
 */
class ExplorerTest {

    // ── The shared table ──

    private val cols = listOf(TableCol("y", "Year", numeric = false), TableCol("high", "High", "°C"), TableCol("rain", "Rain", "mm"))
    private val rows = listOf(
        listOf(TableCell("2001", 2001.0), TableCell.num("21.0°", 21f), TableCell.num("3.0 mm", 3f)),
        listOf(TableCell("2002", 2002.0), TableCell.num("25.5°", 25.5f), TableCell.num("–", Float.NaN)),
        listOf(TableCell("2003", 2003.0), TableCell.num("30.2°", 30.2f), TableCell.num("0.0 mm", 0f)),
        listOf(TableCell("forecast", 2004.0), TableCell.num("18.0°", 18f), TableCell.num("1.0 mm", 1f)),
    )

    @Test fun aHeaderTapSortsLargestFirstThenSmallestThenAsItWas() {
        val high = cols[1]
        val v1 = TableView().tapped(high)
        assertEquals("high", v1.sortBy); assertTrue(v1.descending)
        assertEquals(listOf(2, 1, 0, 3), arrangeRows(cols, rows, v1))
        val v2 = v1.tapped(high)
        assertFalse(v2.descending)
        assertEquals(listOf(3, 0, 1, 2), arrangeRows(cols, rows, v2))
        val v3 = v2.tapped(high)
        assertNull(v3.sortBy)
        assertEquals(listOf(0, 1, 2, 3), arrangeRows(cols, rows, v3))
        // A label column starts A first.
        assertFalse(TableView().tapped(cols[0]).descending)
    }

    @Test fun unknownFiguresGoLastEitherWayAndPinnedRowsStayFirst() {
        val rain = cols[2]
        assertEquals(1, arrangeRows(cols, rows, TableView().tapped(rain)).last())
        assertEquals(1, arrangeRows(cols, rows, TableView().tapped(rain).tapped(rain)).last())
        // The forecast row pinned: first whatever the sort.
        assertEquals(3, arrangeRows(cols, rows, TableView().tapped(cols[1]), pinned = setOf(3)).first())
    }

    @Test fun aFilterReadsColumnsAndWords() {
        val tests = parseFilter("High > 22, 200", cols)
        assertEquals(RowTest.Compare(1, ">", 22.0), tests[0])
        assertEquals(RowTest.Words("200"), tests[1])
        assertEquals(listOf(1, 2), arrangeRows(cols, rows, TableView(filter = "high > 22")))
        assertEquals(listOf(2), arrangeRows(cols, rows, TableView(filter = "hi>=30, rain <= 0")))
        // A column named by the start of its title; ≥ typed as one sign.
        assertEquals(listOf(1, 2), arrangeRows(cols, rows, TableView(filter = "Hi ≥ 25.5")))
        // An unknown figure meets no comparison.
        assertEquals(listOf(0, 2, 3), arrangeRows(cols, rows, TableView(filter = "rain >= 0")))
        // Words: anywhere in the row, any case.
        assertEquals(listOf(3), arrangeRows(cols, rows, TableView(filter = "FORE")))
        // A name that is no column is a word.
        assertEquals(emptyList<Int>(), arrangeRows(cols, rows, TableView(filter = "wind > 3")))
    }

    @Test fun theCsvIsTheTableAsShownWithPlainNumbers() {
        val view = TableView(hidden = setOf("rain"), filter = "high > 20").tapped(cols[1])
        val order = arrangeRows(cols, rows, view)
        val csv = tableCsvRows(cols, rows, order, view, about = listOf("Berlin, ERA5"))
        assertEquals(listOf("# Berlin, ERA5"), csv[0])
        assertEquals(listOf("Year", "High (°C)"), csv[1])
        assertEquals(listOf(listOf("2003", "30.2"), listOf("2002", "25.5"), listOf("2001", "21")), csv.drop(2))
        // And it is real CSV: a comma in a field is quoted.
        assertTrue(Csv.write(listOf(listOf("a,b", "1"))).startsWith("\"a,b\",1"))
        assertEquals("0", csvNumber(-0.0001)); assertEquals("", csvNumber(Double.NaN)); assertEquals("2.125", csvNumber(2.125))
    }

    // ── Daily rows ──

    /** [years] whole years of made-up days: highs follow the season and warm 0.1° a year; it rains 2 mm every third day. */
    private fun synth(years: IntRange, extras: Boolean = false, offset: Float = 0f): DayTable {
        val dates = ArrayList<LocalDate>()
        var d = LocalDate.of(years.first, 1, 1)
        while (d.year <= years.last) { dates += d; d = d.plusDays(1) }
        val hi = FloatArray(dates.size) { i -> val x = dates[i]; 10f + offset + 10f * kotlin.math.sin((slot(x) - 100) / 366.0 * 2 * Math.PI).toFloat() + 0.1f * (x.year - years.first) }
        val lo = FloatArray(dates.size) { hi[it] - 8f }
        val rain = FloatArray(dates.size) { if (it % 3 == 0) 2f else 0f }
        val cols = linkedMapOf(Measure.HIGH to hi, Measure.LOW to lo, Measure.RAIN to rain)
        if (extras) cols[Measure.SUN] = FloatArray(dates.size) { 5f }
        return DayTable(dates, cols, 52.5, 13.4, 38f)
    }

    @Test fun theArchiveAnswerIsReadIntoRows() {
        val json = javaClass.getResource("/live/arch.json")!!.readText()
        val t = parseDayTable(json)
        assertEquals(3, t.size)
        assertEquals(7.5f, t.col(Measure.HIGH)[0], 1e-4f)
        assertTrue(t.has(Measure.RANGE)); assertEquals(7.5f - 3.4f, t.col(Measure.RANGE)[0], 1e-4f)
        // No 24-hour mean in this answer: the mean is the midpoint, and says so.
        assertTrue(t.meanIsMidpoint); assertEquals((7.5f + 3.4f) / 2, t.col(Measure.MEAN)[0], 1e-4f)
        assertFalse(t.has(Measure.SUN))
        assertEquals(38f, t.elevation, 0.01f)
        // Sunshine comes in seconds and is kept in hours.
        val sun = parseDayTable("""{"daily":{"time":["2024-06-01"],"sunshine_duration":[36000],"temperature_2m_mean":[17.25]}}""")
        assertEquals(10f, sun.col(Measure.SUN)[0], 1e-4f)
        assertFalse(sun.meanIsMidpoint)
    }

    @Test fun partsOfOnePlaceMergeByDate() {
        val base = synth(2000..2001)
        val extra = DayTable(listOf(LocalDate.of(2001, 6, 1), LocalDate.of(2002, 1, 1)), mapOf(Measure.SUN to floatArrayOf(9f, 1f)))
        val m = mergeDays(listOf(base, extra))
        assertEquals(base.size + 1, m.size)
        val june = m.dates.indexOf(LocalDate.of(2001, 6, 1))
        assertEquals(9f, m.col(Measure.SUN)[june], 0f)
        assertTrue(m.col(Measure.SUN)[0].isNaN())
        assertTrue(m.col(Measure.HIGH)[m.size - 1].isNaN())     // the extra's own day has no high
        assertEquals(52.5, m.gridLat, 0.0)
    }

    @Test fun aPeriodIsYearsMonthsOrExactDates() {
        val t = synth(2000..2003)
        assertEquals(366 + 365, daysIn(t, Period(2000, 2001)).size)
        assertEquals(31 + 29 + 31 + 31 + 28 + 31, daysIn(t, Period(2000, 2001, Season.WINTER.months)).size)
        // Exact dates win over the years.
        assertEquals(20, daysIn(t, Period(2000, 2000, emptySet(), LocalDate.of(2003, 8, 1), LocalDate.of(2003, 8, 20))).size)
        assertEquals(2000..2001, Period(2000, 2001).years)
    }

    @Test fun monthsAndYearsAreTotalsOrAveragesAndIncompleteOnesAreLeftOut() {
        val t = synth(2000..2001)
        val p = Period(2000, 2001)
        val idx = daysIn(t, p)
        val rain = buckets(t, idx, Measure.RAIN, Step.MONTH, p)
        assertEquals(24, rain.size)
        val jan = rain.first()
        assertEquals("2000-01", jan.label)
        assertEquals(2f * (0 until 31).count { it % 3 == 0 }, jan.value, 1e-3f)     // a TOTAL
        assertEquals(31, jan.days); assertEquals(31, jan.expected)
        val high = buckets(t, idx, Measure.HIGH, Step.YEAR, p)
        assertEquals(2, high.size)
        assertEquals(t.col(Measure.HIGH).take(366).average().toFloat(), high[0].value, 1e-3f)     // an AVERAGE
        // A month with under 90% of its days is left out (NaN), not guessed — but still counted.
        val holes = t.col(Measure.HIGH).copyOf().also { for (i in 0 until 10) it[i] = Float.NaN }
        val t2 = DayTable(t.dates, mapOf(Measure.HIGH to holes))
        val b2 = buckets(t2, daysIn(t2, p), Measure.HIGH, Step.MONTH, p)
        assertTrue(b2[0].value.isNaN()); assertEquals(21, b2[0].days)
        assertFalse(b2[1].value.isNaN())
        // A season period: a year's expected days are only its winter months.
        assertEquals(31 + 29 + 31, expectedDays(2000, Step.YEAR, Period(2000, 2000, Season.WINTER.months)))
    }

    // ── Drawings ──

    @Test fun overTimeIsALinePerPlaceAndQuantity() {
        val a = PlaceDays("A", synth(2000..2002)); val b = PlaceDays("B", synth(2000..2002, offset = 5f))
        val d = shapePlot(PlotSpec(Chart.TIME, listOf(Measure.HIGH, Measure.RAIN), step = Step.YEAR), listOf(a, b), Period(2000, 2002))
        // Degrees and millimetres never share a scale: a panel each.
        assertEquals(listOf(Kind.TEMP, Kind.RAIN), d.panels.map { it.kind })
        val temp = d.panels[0]
        assertEquals(XKind.DATE, temp.xKind)
        assertEquals(listOf("A", "B"), temp.series.map { it.label })
        assertEquals(3, temp.series[0].ys.size)
        assertEquals(5f, temp.series[1].ys[0] - temp.series[0].ys[0], 1e-3f)
        assertEquals(LocalDate.of(2000, 1, 1).toEpochDay().toFloat(), temp.series[0].xs[0], 0f)
        assertEquals(2, d.basis.size); assertEquals(366 + 365 + 365, d.basis[0].days)
        val (lo, hi) = xRange(temp)!!
        assertTrue(hi > lo)
    }

    @Test fun throughTheYearIsTheSpreadAcrossYearsWithYearsLaidOver() {
        val t = synth(1995..2004)
        val d = shapePlot(PlotSpec(Chart.YEAR, listOf(Measure.HIGH), step = Step.MONTH, highlight = setOf(2004)), listOf(PlaceDays("A", t)), Period(1995, 2003))
        val p = d.panels.single()
        assertEquals(XKind.MONTH, p.xKind)
        val band = p.series[0]
        assertNotNull(band.band)
        assertEquals(9, band.n!![0])                       // nine Januaries, one per year
        val q = band.band!!
        for (m in 0 until 12) assertTrue(q[0][m] <= q[1][m] && q[1][m] <= q[2][m] && q[2][m] <= q[3][m] && q[3][m] <= q[4][m])
        // 2004 lies outside the spread's years but is drawn over it — warmer than its median, by the made-up warming.
        val y2004 = p.series.single { it.year == 2004 }
        assertTrue(y2004.ys[6] > q[2][6])
        // By day: totals become running totals since 1 January.
        val r = shapePlot(PlotSpec(Chart.YEAR, listOf(Measure.RAIN), step = Step.DAY), listOf(PlaceDays("A", t)), Period(1995, 2003)).panels.single()
        assertEquals(XKind.SLOT, r.xKind)
        val med = r.series[0].band!![2]
        assertTrue(med[364] > med[30] && med[30] > med[0])
        assertEquals(0, nearestIndex(r.series[0], -3f))
    }

    @Test fun aSpreadIsBoxesByMonthYearOrPlace() {
        val a = PlaceDays("A", synth(2000..2001)); val b = PlaceDays("B", synth(2000..2001, offset = 3f))
        val byMonth = shapePlot(PlotSpec(Chart.BOX, listOf(Measure.HIGH), step = Step.DAY, group = GroupBy.MONTH), listOf(a), Period(2000, 2001)).panels.single()
        assertEquals(12, byMonth.groups.size); assertEquals(12, byMonth.boxes.size)
        assertEquals(31 + 31, byMonth.boxes[0].dist.n)
        val byPlace = shapePlot(PlotSpec(Chart.BOX, listOf(Measure.HIGH), step = Step.DAY, group = GroupBy.PLACE), listOf(a, b), Period(2000, 2001)).panels.single()
        assertEquals(listOf("A", "B"), byPlace.groups)
        assertEquals(3f, byPlace.boxes[1].dist.p50 - byPlace.boxes[0].dist.p50, 0.01f)
        val byYear = shapePlot(PlotSpec(Chart.BOX, listOf(Measure.RAIN), step = Step.MONTH, group = GroupBy.YEAR), listOf(a), Period(2000, 2001)).panels.single()
        assertEquals(listOf("2000", "2001"), byYear.groups)
        assertEquals(12, byYear.boxes[0].dist.n)            // twelve monthly totals in each year's box
        assertNotNull(yRange(byYear)); assertEquals(0f, yRange(byYear)!!.first, 0f)
    }

    @Test fun aScatterPairsTheSameStepAndFitsALine() {
        val t = synth(2000..2002)
        val d = shapePlot(PlotSpec(Chart.SCATTER, listOf(Measure.LOW), xMeasure = Measure.HIGH, step = Step.MONTH), listOf(PlaceDays("A", t)), Period(2000, 2002))
        val s = d.panels.single().series.single()
        assertEquals(36, s.xs.size)
        val f = fit(s.xs, s.ys)!!
        // Lows are highs less 8°, exactly: r = 1, slope 1, intercept −8.
        assertEquals(1f, f.r, 1e-4f); assertEquals(1f, f.slope, 1e-3f); assertEquals(-8f, f.intercept, 1e-2f)
        assertNull(fit(floatArrayOf(1f, 2f), floatArrayOf(1f, 2f)))
        // Asked for what a place doesn't have: said, not drawn.
        val miss = shapePlot(PlotSpec(Chart.SCATTER, listOf(Measure.SUN), xMeasure = Measure.HIGH), listOf(PlaceDays("A", t)), Period(2000, 2002))
        assertEquals(listOf("Sunshine at A"), miss.missing)
    }

    @Test fun unitsAreShownTheWayThePersonReadsThem() {
        val f = Units(temp = TempUnit.F)
        assertEquals(50f, f.show(Kind.TEMP, 10f), 1e-4f)
        assertEquals(18f, f.show(Kind.TEMP_DIFF, 10f), 1e-4f)
        assertEquals(10f, Units().show(Kind.HOURS, 10f), 0f)
    }

    // ── Kept ──

    @Test fun anExplorationIsKeptAndReadBack() {
        val e = Exploration(
            listOf(Place("Berlin", "DE", 52.52, 13.41), Place("Spot", "", -33.87, 151.21)),
            Period(1991, 2020, setOf(6, 7, 8), LocalDate.of(2003, 8, 1), LocalDate.of(2003, 8, 20)),
            PlotSpec(Chart.BOX, listOf(Measure.RAIN, Measure.SUN), Measure.LOW, Step.MONTH, GroupBy.SEASON, setOf(2003, 2018)),
        )
        assertEquals(e, Exploration.parse(e.toJson()))
        // Anything unreadable is the plain default, never a crash.
        assertEquals(Exploration(), Exploration.parse("{not json"))
        assertEquals(Exploration(), Exploration.parse(null))
        assertEquals(listOf(Measure.HIGH), Exploration.parse("""{"measures":["nope"]}""").spec.measures)
    }
}
