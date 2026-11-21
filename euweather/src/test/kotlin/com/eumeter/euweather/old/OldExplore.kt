package com.eumeter.euweather.old

// A FROZEN COPY of Explore's plot as it was before the redesign of 2026-11-21
// (core/Explorer.kt's shapePlot and core/Plot.kt's PlotCanvas, at 3719d30), kept
// only so ExploreBench can time the old against the new on the same machine.
// Not used by the app.

import com.eumeter.euweather.core.*
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import kotlin.math.sqrt
// ── The plot ──

/** What is drawn. */
enum class Chart(val title: String) {
    TIME("Over time"), YEAR("Through the year"), BOX("Spread"), SCATTER("Against each other"), BARS("Bars"),
}

/** What a spread ([Chart.BOX]) is split by. */
enum class GroupBy(val title: String) { MONTH("Month"), SEASON("Season"), YEAR("Year"), PLACE("Place") }

/** Everything that makes one plot — kept, so the explorer opens as it was left. */
data class PlotSpec(
    val chart: Chart = Chart.YEAR,
    val measures: List<Measure> = listOf(Measure.HIGH),
    /** The scatter's across-axis. */
    val xMeasure: Measure = Measure.HIGH,
    val step: Step = Step.DAY,
    val group: GroupBy = GroupBy.MONTH,
    /** Years drawn as their own lines over a "through the year" spread. */
    val highlight: Set<Int> = emptySet(),
)

/** The x of a plot: what its numbers are. */
enum class XKind { DATE, SLOT, MONTH, VALUE, GROUP }

/** One line, set of points or band. [band] (when there) is the five [QUANTILES] per x, aligned with [xs]. */
class PlotSeries(
    val label: String,
    val place: Int,
    val measure: Measure,
    val xs: FloatArray,
    val ys: FloatArray,
    val band: Array<FloatArray>? = null,
    /** How many values each x rests on. */
    val n: IntArray? = null,
    /** A year laid over a spread: drawn thin. */
    val year: Int? = null,
)

/** One box of a spread: its group, whose ([place], [measure]), and the distribution. */
class PlotBox(val group: String, val groupIndex: Int, val place: Int, val measure: Measure, val dist: Dist)

/** One panel of a plot (one per KIND of quantity: degrees and millimetres never share a scale). */
class PlotPanel(
    val kind: Kind,
    val xKind: XKind,
    val series: List<PlotSeries> = emptyList(),
    val boxes: List<PlotBox> = emptyList(),
    /** The names of the groups along x, for a spread. */
    val groups: List<String> = emptyList(),
    /** The scatter's across-quantity. */
    val xMeasure: Measure? = null,
)

/** A scatter's fit: how many points, Pearson's r, and the least-squares slope (y per x). */
class Fit(val n: Int, val r: Float, val slope: Float, val intercept: Float)

fun fit(xs: FloatArray, ys: FloatArray): Fit? {
    var n = 0; var sx = 0.0; var sy = 0.0
    for (i in xs.indices) if (!xs[i].isNaN() && !ys[i].isNaN()) { n++; sx += xs[i]; sy += ys[i] }
    if (n < 3) return null
    val mx = sx / n; val my = sy / n
    var sxx = 0.0; var syy = 0.0; var sxy = 0.0
    for (i in xs.indices) if (!xs[i].isNaN() && !ys[i].isNaN()) { val dx = xs[i] - mx; val dy = ys[i] - my; sxx += dx * dx; syy += dy * dy; sxy += dx * dy }
    if (sxx == 0.0) return null
    val slope = sxy / sxx
    val r = if (syy == 0.0) 0.0 else sxy / sqrt(sxx * syy)
    return Fit(n, r.toFloat(), slope.toFloat(), (my - slope * mx).toFloat())
}

/** What a plot was made from, to be said under it: per place, how many days, which dates, how many steps left out as incomplete. */
class PlotBasis(val place: String, val days: Int, val first: LocalDate?, val last: LocalDate?, val leftOut: Int)

class PlotData(val panels: List<PlotPanel>, val basis: List<PlotBasis>, val missing: List<String>)

/** One place's daily rows, named. */
class PlaceDays(val name: String, val table: DayTable)

private fun seasonOf(month: Int): Int = when (month) { 12, 1, 2 -> 0; 3, 4, 5 -> 1; 6, 7, 8 -> 2; else -> 3 }

/**
 * THE PLOT, shaped: [spec] over [places] in [period]. Pure — the drawing
 * only lays out what this returns, and the figures table is made from the
 * same. Each chart:
 *  - TIME: each step's value along the dates, a line per place × quantity;
 *  - BARS: the same, as bars (side by side per place);
 *  - YEAR: x = day of the year (step Day) or month (step Month/Year); per x the
 *    spread ACROSS THE YEARS (five quantiles) — for totals at step Day, the
 *    running total since 1 January — plus [PlotSpec.highlight] years as lines;
 *  - BOX: the values at [PlotSpec.step], split by [PlotSpec.group], as boxes;
 *  - SCATTER: each step's [PlotSpec.xMeasure] against each chosen quantity.
 */
fun shapePlot(spec: PlotSpec, places: List<PlaceDays>, period: Period, halfWindow: Int = 7): PlotData {
    val missing = ArrayList<String>()
    val basis = ArrayList<PlotBasis>()
    val idxOf = places.map { daysIn(it.table, period) }
    for ((pi, pd) in places.withIndex()) {
        val idx = idxOf[pi]
        val left = if (spec.step == Step.DAY) 0 else spec.measures.filter { pd.table.has(it) }.maxOfOrNull { m -> buckets(pd.table, idx, m, spec.step, period).count { it.value.isNaN() && it.days > 0 } } ?: 0
        basis += PlotBasis(pd.name, idx.size, idx.firstOrNull()?.let { pd.table.dates[it] }, idx.lastOrNull()?.let { pd.table.dates[it] }, left)
        for (m in spec.measures + listOfNotNull(spec.xMeasure.takeIf { spec.chart == Chart.SCATTER })) if (!pd.table.has(m)) missing += "${m.title} at ${pd.name}"
    }
    val byKind = spec.measures.distinct().groupBy { it.kind }
    val panels = byKind.map { (kind, ms) ->
        when (spec.chart) {
            Chart.TIME, Chart.BARS -> PlotPanel(kind, XKind.DATE, series = places.indices.flatMap { pi ->
                ms.filter { places[pi].table.has(it) }.map { m ->
                    val b = buckets(places[pi].table, idxOf[pi], m, spec.step, period)
                    PlotSeries(seriesName(places, pi, ms, m), pi, m, FloatArray(b.size) { b[it].start.toEpochDay().toFloat() }, FloatArray(b.size) { b[it].value }, n = IntArray(b.size) { b[it].days })
                }
            })
            Chart.YEAR -> PlotPanel(kind, if (spec.step == Step.DAY) XKind.SLOT else XKind.MONTH, series = places.indices.flatMap { pi ->
                val t = places[pi].table
                // The years laid over the spread are drawn whether or not they are among its years ("this year against the usual").
                val lit = t.dates.indices.filter { t.dates[it].year in spec.highlight && (period.months.isEmpty() || t.dates[it].monthValue in period.months) }
                ms.filter { t.has(it) }.flatMap { m -> throughYear(t, idxOf[pi], lit, m, spec, period, halfWindow, seriesName(places, pi, ms, m), pi) }
            })
            Chart.BOX -> boxPanel(kind, ms, places, idxOf, spec, period)
            Chart.SCATTER -> PlotPanel(kind, XKind.VALUE, xMeasure = spec.xMeasure, series = places.indices.flatMap { pi ->
                val t = places[pi].table
                if (!t.has(spec.xMeasure)) emptyList() else ms.filter { t.has(it) }.map { m ->
                    val bx = buckets(t, idxOf[pi], spec.xMeasure, spec.step, period).associateBy { it.key }
                    val by = buckets(t, idxOf[pi], m, spec.step, period)
                    val pts = by.mapNotNull { b -> bx[b.key]?.let { x -> if (x.value.isNaN() || b.value.isNaN()) null else x.value to b.value } }
                    PlotSeries(seriesName(places, pi, ms, m), pi, m, FloatArray(pts.size) { pts[it].first }, FloatArray(pts.size) { pts[it].second })
                }
            })
        }
    }
    return PlotData(panels, basis, missing.distinct())
}

private fun seriesName(places: List<PlaceDays>, pi: Int, ms: List<Measure>, m: Measure): String =
    listOfNotNull(places[pi].name.takeIf { places.size > 1 }, m.short.takeIf { ms.size > 1 || places.size == 1 }).joinToString(" · ")

/** "Through the year" for one place and quantity: the spread across years per x, then each highlighted year. */
private fun throughYear(t: DayTable, idx: List<Int>, lit: List<Int>, m: Measure, spec: PlotSpec, p: Period, half: Int, name: String, pi: Int): List<PlotSeries> {
    val a = t.col(m)
    val out = ArrayList<PlotSeries>()
    if (spec.step == Step.DAY) {
        // Per year, a value per day-of-year slot: the day itself, or for totals the running total since 1 January.
        fun rowsOf(ix: List<Int>): Map<Int, FloatArray> {
            val perYear = LinkedHashMap<Int, FloatArray>()
            val running = HashMap<Int, Double>()
            for (i in ix) {
                val d = t.dates[i]
                val row = perYear.getOrPut(d.year) { FloatArray(SLOTS) { Float.NaN } }
                val v = a[i]
                row[slot(d)] = if (m.additive) {
                    val s = running.getOrDefault(d.year, 0.0) + (if (v.isNaN()) 0.0 else v.toDouble())
                    running[d.year] = s; s.toFloat()
                } else v
            }
            return perYear
        }
        val perYear = rowsOf(idx)
        val litYears = rowsOf(lit)
        val band = Array(QUANTILES.size) { FloatArray(SLOTS) { Float.NaN } }
        val n = IntArray(SLOTS)
        // Totals: across the years whose run covers the slot; daily values: the window of days either side, every year.
        for (k in 0 until SLOTS) {
            val pool = ArrayList<Float>()
            if (m.additive) { for (row in perYear.values) if (!row[k].isNaN()) pool += row[k] }
            else for (row in perYear.values) for (o in -half..half) { val v = row[(k + o + SLOTS) % SLOTS]; if (!v.isNaN()) pool += v }
            n[k] = pool.size
            if (pool.isEmpty()) continue
            val s = pool.toFloatArray().also { it.sort() }
            for (q in QUANTILES.indices) band[q][k] = quantile(s, QUANTILES[q])
        }
        val xs = FloatArray(SLOTS) { it.toFloat() }
        out += PlotSeries(name, pi, m, xs, band[2], band = band, n = n)
        for (y in spec.highlight.sorted()) litYears[y]?.let { out += PlotSeries("$y" + if (name.isNotEmpty()) " · $name" else "", pi, m, xs, it, year = y) }
    } else {
        // Per month of the year: each year's month (total or average) — the spread is across the years.
        val b = buckets(t, idx, m, Step.MONTH, p)
        val perMonth = Array(12) { ArrayList<Float>() }
        for (x in b) if (!x.value.isNaN()) perMonth[x.key % 12] += x.value
        // A highlighted year's months: whole months only, like the spread's (this month so far is not this month).
        val years = HashMap<Int, FloatArray>()
        if (lit.isNotEmpty()) {
            val ys = lit.map { t.dates[it].year }
            for (x in buckets(t, lit, m, Step.MONTH, Period(ys.min(), ys.max(), p.months))) years.getOrPut(x.key / 12) { FloatArray(12) { Float.NaN } }[x.key % 12] = x.value
        }
        val band = Array(QUANTILES.size) { FloatArray(12) { Float.NaN } }
        for (mo in 0 until 12) if (perMonth[mo].isNotEmpty()) { val s = perMonth[mo].toFloatArray().also { it.sort() }; for (q in QUANTILES.indices) band[q][mo] = quantile(s, QUANTILES[q]) }
        val xs = FloatArray(12) { (it + 1).toFloat() }
        out += PlotSeries(name, pi, m, xs, band[2], band = band, n = IntArray(12) { perMonth[it].size })
        for (y in spec.highlight.sorted()) years[y]?.let { out += PlotSeries("$y" + if (name.isNotEmpty()) " · $name" else "", pi, m, xs, it, year = y) }
    }
    return out
}

private fun boxPanel(kind: Kind, ms: List<Measure>, places: List<PlaceDays>, idxOf: List<List<Int>>, spec: PlotSpec, p: Period): PlotPanel {
    // The groups along x, in their natural order (never A–Z): months, seasons, years, the places as chosen.
    val groupNames: List<String>
    val groupOf: (LocalDate, Int) -> Int
    when (spec.group) {
        GroupBy.MONTH -> { groupNames = (1..12).map { java.time.Month.of(it).getDisplayName(java.time.format.TextStyle.SHORT, Locale.getDefault()) }; groupOf = { d, _ -> d.monthValue - 1 } }
        GroupBy.SEASON -> { groupNames = Season.entries.map { it.title.substringBefore(' ') }; groupOf = { d, _ -> seasonOf(d.monthValue) } }
        GroupBy.YEAR -> { val ys = p.years.toList(); groupNames = ys.map { "$it" }; groupOf = { d, _ -> d.year - ys.first() } }
        GroupBy.PLACE -> { groupNames = places.map { it.name }; groupOf = { _, pi -> pi } }
    }
    val boxes = ArrayList<PlotBox>()
    for ((pi, pd) in places.withIndex()) for (m in ms) {
        if (!pd.table.has(m)) continue
        val pool = Array(groupNames.size) { ArrayList<Float>() }
        for (b in buckets(pd.table, idxOf[pi], m, spec.step, p)) {
            if (b.value.isNaN()) continue
            val g = groupOf(b.start, pi)
            if (g in pool.indices) pool[g] += b.value
        }
        for (g in pool.indices) dist(pool[g])?.let { boxes += PlotBox(groupNames[g], g, pi, m, it) }
    }
    return PlotPanel(kind, XKind.GROUP, boxes = boxes, groups = groupNames)
}

