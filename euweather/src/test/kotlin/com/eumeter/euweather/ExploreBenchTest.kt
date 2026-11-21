package com.eumeter.euweather

import com.eumeter.euweather.core.Across
import com.eumeter.euweather.core.DayTable
import com.eumeter.euweather.core.Form
import com.eumeter.euweather.core.Grain
import com.eumeter.euweather.core.Measure
import com.eumeter.euweather.core.Period
import com.eumeter.euweather.core.PlaceDays
import com.eumeter.euweather.core.Query
import com.eumeter.euweather.core.Stat
import com.eumeter.euweather.core.decimate
import com.eumeter.euweather.core.runQuery
import com.eumeter.euweather.old.Chart
import com.eumeter.euweather.old.GroupBy
import com.eumeter.euweather.old.PlotSpec
import com.eumeter.euweather.old.shapePlot
import com.eumeter.euweather.core.Step
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * HOW LONG EXPLORE TAKES to answer, the old engine (frozen in `old/`) against
 * the new, on 1940–2025 made-up days (31,412 of them) — the archive's whole
 * reach. Printed as `BENCH …` lines; the assertions only guard against the
 * new engine becoming slower than the old by a wide margin.
 */
class ExploreBenchTest {
    private val dates = generateSequence(LocalDate.of(1940, 1, 1)) { it.plusDays(1) }.takeWhile { it.year <= 2025 }.toList()
    private val table = run {
        val n = dates.size
        val hi = FloatArray(n) { (14 - 10 * cos((dates[it].dayOfYear - 15) / 365.0 * 2 * PI) + 4 * sin(it / 5.3)).toFloat() }
        DayTable(dates, linkedMapOf(Measure.HIGH to hi, Measure.LOW to FloatArray(n) { hi[it] - 8f }, Measure.RAIN to FloatArray(n) { if (it % 3 == 0) 4.5f else 0f }))
    }

    private fun ms(reps: Int = 5, f: () -> Unit): Double {
        repeat(2) { f() }
        val t0 = System.nanoTime()
        repeat(reps) { f() }
        return (System.nanoTime() - t0) / 1e6 / reps
    }

    @Test fun oldAgainstNew() {
        val oldPlaces = listOf(com.eumeter.euweather.old.PlaceDays("A", table))
        val places = listOf(PlaceDays("A", table, lat = 52.0))
        val all = Period(1940, 2025); val p30 = Period(1996, 2025)
        val rows = listOf(
            Triple("through the year by day, 30 y", { shapePlot(PlotSpec(Chart.YEAR, listOf(Measure.HIGH), step = Step.DAY, highlight = setOf(2025)), oldPlaces, p30); Unit },
                { runQuery(Query(Measure.HIGH, across = Across.DAY_OF_YEAR, highlight = setOf(2025)), places, p30); Unit }),
            Triple("every day along time, 86 y", { shapePlot(PlotSpec(Chart.TIME, listOf(Measure.HIGH), step = Step.DAY), oldPlaces, all); Unit },
                { runQuery(Query(Measure.HIGH, across = Across.TIME, grain = Grain.DAY), places, all); Unit }),
            Triple("each year along time, 86 y", { shapePlot(PlotSpec(Chart.TIME, listOf(Measure.HIGH), step = Step.YEAR), oldPlaces, all); Unit },
                { runQuery(Query(Measure.HIGH, across = Across.TIME, grain = Grain.YEAR), places, all); Unit }),
            Triple("boxes per year, 86 y", { shapePlot(PlotSpec(Chart.BOX, listOf(Measure.HIGH), step = Step.DAY, group = GroupBy.YEAR), oldPlaces, all); Unit },
                { runQuery(Query(Measure.HIGH, across = Across.TIME, grain = Grain.YEAR, form = Form.BOXES), places, all); Unit }),
            Triple("scatter by month, 86 y", { shapePlot(PlotSpec(Chart.SCATTER, listOf(Measure.RAIN), xMeasure = Measure.HIGH, step = Step.MONTH), oldPlaces, all); Unit },
                { runQuery(Query(Measure.RAIN, Stat.SUM, across = Across.VARIABLE, grain = Grain.MONTH, x = Measure.HIGH), places, all); Unit }),
        )
        for ((what, old, new) in rows) {
            val a = ms(f = old); val b = ms(f = new)
            println("BENCH aggregate · $what: old ${"%.1f".format(a)} ms, new ${"%.1f".format(b)} ms")
            assertTrue(what, b < a * 3 + 20)
        }
        // Only possible now: the new questions, timed alone.
        for ((what, q) in listOf(
            "days over 30° per year, 86 y" to Query(Measure.HIGH, Stat.ABOVE, 30f, Across.TIME, Grain.YEAR),
            "first frost per year, 86 y" to Query(Measure.LOW, Stat.FIRST_BELOW, 0f, Across.TIME, Grain.YEAR),
            "histogram of days, 86 y" to Query(Measure.HIGH, across = Across.VALUES, grain = Grain.DAY),
            "by week along time, 86 y" to Query(Measure.HIGH, across = Across.TIME, grain = Grain.WEEK),
        )) println("BENCH aggregate · $what: new ${"%.1f".format(ms { runQuery(q, places, all) })} ms")
        // The line drawn: 31,412 points into a 360 dp plot's ~650 columns.
        val xs = FloatArray(dates.size) { it.toFloat() }; val ys = table.col(Measure.HIGH)
        var out = 0
        val t = ms(20) { out = decimate(xs, ys, 0f, xs.size.toFloat(), 2 * 325).first.size }
        println("BENCH draw list · 86 y of days: ${xs.size} points → $out drawn (${"%.2f".format(t)} ms to thin)")
    }
}
