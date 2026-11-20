package com.eumeter.euweather.core

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import kotlin.math.sqrt

/**
 * THE DATA EXPLORER's workings (Jim, 2026-11-20: "still not interactive …
 * sort by x or y, expand search by years or different areas or compare
 * places … custom plots given available data"). Platform-neutral: the past
 * of one or more places as DAILY ROWS from Open-Meteo's archive, cut to a
 * period the person chooses, gathered into steps (days, months, years) and
 * shaped for a plot the person builds. Nothing here touches the network.
 */

/** What a quantity is measured in — decides its units, its axis, and how it adds up. */
enum class Kind { TEMP, TEMP_DIFF, RAIN, SNOW, HOURS, WIND }

/**
 * A DAILY QUANTITY the archive offers. [archive] is its column; [additive]
 * ones are totals (a month's rain is the sum of its days), the rest are
 * averaged. [extra] ones are not in the climate file kept for Climate and
 * come with a second request, made when one is first chosen.
 */
enum class Measure(val id: String, val title: String, val short: String, val kind: Kind, val archive: String?, val additive: Boolean, val extra: Boolean) {
    HIGH("high", "Daily high", "High", Kind.TEMP, "temperature_2m_max", false, false),
    LOW("low", "Daily low", "Low", Kind.TEMP, "temperature_2m_min", false, false),
    MEAN("mean", "Daily mean", "Mean", Kind.TEMP, "temperature_2m_mean", false, true),
    RANGE("range", "Day's range (high − low)", "Range", Kind.TEMP_DIFF, null, false, false),
    RAIN("rain", "Precipitation", "Precip", Kind.RAIN, "precipitation_sum", true, false),
    SNOW("snow", "Snowfall", "Snow", Kind.SNOW, "snowfall_sum", true, true),
    WET("wet", "Hours with precipitation", "Wet h", Kind.HOURS, "precipitation_hours", true, true),
    SUN("sun", "Sunshine", "Sun h", Kind.HOURS, "sunshine_duration", true, true),
    WIND("wind", "Strongest wind", "Wind", Kind.WIND, "wind_speed_10m_max", false, true),
    GUST("gust", "Strongest gust", "Gust", Kind.WIND, "wind_gusts_10m_max", false, true);

    companion object { fun of(id: String): Measure? = entries.firstOrNull { it.id == id } }
}

/** A value in the person's units, from what the archive keeps (°C, mm, cm, hours, km/h). */
fun Units.show(kind: Kind, v: Float): Float = when (kind) {
    Kind.TEMP -> tempValue(v)
    Kind.TEMP_DIFF -> if (temp == TempUnit.F) v * 9f / 5f else v
    Kind.RAIN -> rainValue(v)
    Kind.SNOW -> if (rain == RainUnit.IN) v / 2.54f else v
    Kind.HOURS -> v
    Kind.WIND -> windValue(v)
}

fun Units.unitOf(kind: Kind): String = when (kind) {
    Kind.TEMP, Kind.TEMP_DIFF -> temp.label
    Kind.RAIN -> rain.label
    Kind.SNOW -> if (rain == RainUnit.IN) "in" else "cm"
    Kind.HOURS -> "h"
    Kind.WIND -> wind.label
}

/** A value as read in a table: one decimal for temperatures and short amounts, whole numbers for big totals. */
fun Units.say(kind: Kind, v: Float): String {
    if (v.isNaN()) return "–"
    val s = show(kind, v)
    return if (kotlin.math.abs(s) >= 100f) "${kotlin.math.round(s).toInt()}" else String.format(Locale.ROOT, "%.1f", s)
}

/** The columns of the archive's EXTRA request (the climate file kept for Climate already has high, low and precipitation). */
val EXTRA_DAILY: String = Measure.entries.filter { it.extra }.joinToString(",") { it.archive!! }

/** Every column, for a request that has nothing kept yet (the years before the thirty). */
val ALL_DAILY: String = Measure.entries.mapNotNull { it.archive }.joinToString(",")

/** The archive asked for [daily] columns (same endpoint and manners as [archiveUrl]). */
fun archiveUrlWith(place: Place, start: LocalDate, end: LocalDate, daily: String): String = String.format(
    Locale.ROOT,
    "https://archive-api.open-meteo.com/v1/archive?latitude=%.2f&longitude=%.2f&start_date=%s&end_date=%s&daily=%s&timezone=auto",
    place.lat, place.lon, start, end, daily,
)

/** The first day the archive's reanalysis (ERA5) reaches back to. */
val ARCHIVE_FIRST: LocalDate = LocalDate.of(1940, 1, 1)

/**
 * A place's past as DAILY ROWS: one date per row, a column per [Measure]
 * that is known. A column absent from every part merged in is simply not
 * there ([has]); a day without a figure is NaN.
 */
class DayTable(
    val dates: List<LocalDate>,
    private val cols: Map<Measure, FloatArray>,
    val gridLat: Double = Double.NaN,
    val gridLon: Double = Double.NaN,
    val elevation: Float = Float.NaN,
) {
    val size: Int get() = dates.size
    fun has(m: Measure): Boolean = when (m) {
        Measure.RANGE -> Measure.HIGH in cols && Measure.LOW in cols
        // The mean is the archive's own (the 24 hours averaged) where asked for; else the midpoint of high and low, said so.
        Measure.MEAN -> Measure.MEAN in cols || (Measure.HIGH in cols && Measure.LOW in cols)
        else -> m in cols
    }
    /** True when [Measure.MEAN] is the midpoint of high and low, not the archive's 24-hour mean. */
    val meanIsMidpoint: Boolean get() = Measure.MEAN !in cols

    private val derived = HashMap<Measure, FloatArray>()
    /** The column of [m]; all NaN when it is not had. */
    fun col(m: Measure): FloatArray = cols[m] ?: derived.getOrPut(m) {
        val hi = cols[Measure.HIGH]; val lo = cols[Measure.LOW]
        when {
            m == Measure.RANGE && hi != null && lo != null -> FloatArray(size) { hi[it] - lo[it] }
            m == Measure.MEAN && hi != null && lo != null -> FloatArray(size) { (hi[it] + lo[it]) / 2f }
            else -> FloatArray(size) { Float.NaN }
        }
    }
    val measures: Set<Measure> get() = Measure.entries.filter { has(it) }.toSet()
    val firstDate: LocalDate? get() = dates.firstOrNull()
    val lastDate: LocalDate? get() = dates.lastOrNull()
}

/** The archive's answer as a [DayTable]: every known column it holds; sunshine comes in seconds and is kept in hours. */
fun parseDayTable(json: String): DayTable {
    val root = JSONObject(json)
    if (root.optBoolean("error")) throw IllegalStateException(root.optString("reason", "The archive refused the request"))
    val d = root.optJSONObject("daily") ?: return DayTable(emptyList(), emptyMap())
    val t = d.getJSONArray("time")
    val n = t.length()
    val cols = LinkedHashMap<Measure, FloatArray>()
    for (m in Measure.entries) {
        val a: JSONArray = m.archive?.let { d.optJSONArray(it) } ?: continue
        val scale = if (m == Measure.SUN) 1f / 3600f else 1f
        cols[m] = FloatArray(n) { i -> if (i >= a.length() || a.isNull(i)) Float.NaN else a.getDouble(i).toFloat() * scale }
    }
    return DayTable(
        List(n) { LocalDate.parse(t.getString(it)) }, cols,
        root.optDouble("latitude", Double.NaN), root.optDouble("longitude", Double.NaN), root.optDouble("elevation", Double.NaN).toFloat(),
    )
}

/**
 * Several answers for ONE place as one table: the dates of all of them, in
 * order; for each day and column the first part that has a figure for it.
 * (The kept thirty years, this year so far, the extra columns, the years
 * before — each a separate file, one place's past.) The grid point is the
 * first part's that names one.
 */
fun mergeDays(parts: List<DayTable>): DayTable {
    val live = parts.filter { it.size > 0 }
    if (live.isEmpty()) return DayTable(emptyList(), emptyMap())
    val dates = live.flatMap { it.dates }.toSortedSet().toList()
    val at = HashMap<LocalDate, Int>(dates.size * 2).also { m -> dates.forEachIndexed { i, d -> m[d] = i } }
    val cols = LinkedHashMap<Measure, FloatArray>()
    for (p in live) for (m in Measure.entries) {
        if (m == Measure.RANGE) continue
        val src = p.rawOrNull(m) ?: continue
        val dst = cols.getOrPut(m) { FloatArray(dates.size) { Float.NaN } }
        for (i in 0 until p.size) { val j = at[p.dates[i]]!!; if (dst[j].isNaN()) dst[j] = src[i] }
    }
    val g = live.firstOrNull { !it.gridLat.isNaN() } ?: live.first()
    return DayTable(dates, cols, g.gridLat, g.gridLon, g.elevation)
}

/** Only the columns the archive gave (never a derived one). */
private fun DayTable.rawOrNull(m: Measure): FloatArray? = if (m == Measure.RANGE || (m == Measure.MEAN && meanIsMidpoint) || !has(m)) null else col(m)

/** [DailySeries] (what Climate keeps) as a [DayTable]. */
fun DailySeries.asTable(): DayTable = DayTable(dates, linkedMapOf(Measure.HIGH to max, Measure.LOW to min, Measure.RAIN to rain), gridLat, gridLon, elevation)

// ── The period ──

/** Seasons as months (the meteorological ones: whole months, winter across the year's end). */
enum class Season(val title: String, val months: Set<Int>) {
    WINTER("Winter (Dec–Feb)", setOf(12, 1, 2)), SPRING("Spring (Mar–May)", setOf(3, 4, 5)),
    SUMMER("Summer (Jun–Aug)", setOf(6, 7, 8)), AUTUMN("Autumn (Sep–Nov)", setOf(9, 10, 11)),
}

/**
 * WHICH DAYS: the years [fromYear]..[toYear], only [months] (empty = all),
 * and — when [from] and [to] are set — only those exact dates (they win over
 * the years). A day passes when every part of it does.
 */
data class Period(
    val fromYear: Int,
    val toYear: Int,
    val months: Set<Int> = emptySet(),
    val from: LocalDate? = null,
    val to: LocalDate? = null,
) {
    fun holds(d: LocalDate): Boolean {
        if (from != null && to != null) { if (d < from || d > to) return false }
        else if (d.year < fromYear || d.year > toYear) return false
        return months.isEmpty() || d.monthValue in months
    }
    /** The years it spans. */
    val years: IntRange get() = if (from != null && to != null) from.year..to.year else fromYear..toYear
}

/** The rows of [t] in [p], in date order. */
fun daysIn(t: DayTable, p: Period): List<Int> = t.dates.indices.filter { p.holds(t.dates[it]) }

// ── Steps: days gathered into months or years ──

enum class Step(val title: String) { DAY("Days"), MONTH("Months"), YEAR("Years") }

/**
 * One step's figure: a day as it was, or a month or a year — its total
 * (rain, snow, hours) or its average (temperatures, wind). [days] is how
 * many days the figure rests on; [expected] how many there should be in the
 * period. A step with under [COVER] of its days is left out — a total over
 * half a month is not a month's total.
 */
class Bucket(val key: Int, val label: String, val start: LocalDate, val value: Float, val days: Int, val expected: Int)

const val COVER = 0.9f

/** The key a date gathers under at [step]: its epoch day, its month (year × 12 + month − 1), or its year. */
fun stepKey(d: LocalDate, step: Step): Int = when (step) {
    Step.DAY -> d.toEpochDay().toInt()
    Step.MONTH -> d.year * 12 + d.monthValue - 1
    Step.YEAR -> d.year
}

private fun stepStart(key: Int, step: Step): LocalDate = when (step) {
    Step.DAY -> LocalDate.ofEpochDay(key.toLong())
    Step.MONTH -> LocalDate.of(key / 12, key % 12 + 1, 1)
    Step.YEAR -> LocalDate.of(key, 1, 1)
}

fun stepLabel(key: Int, step: Step): String = when (step) {
    Step.DAY -> LocalDate.ofEpochDay(key.toLong()).toString()
    Step.MONTH -> String.format(Locale.ROOT, "%04d-%02d", key / 12, key % 12 + 1)
    Step.YEAR -> "$key"
}

/** How many calendar days of the step [key] lie in [p] — what a whole step would have. */
fun expectedDays(key: Int, step: Step, p: Period): Int {
    val start = stepStart(key, step)
    val end = when (step) { Step.DAY -> start; Step.MONTH -> YearMonth.from(start).atEndOfMonth(); Step.YEAR -> LocalDate.of(start.year, 12, 31) }
    var n = 0; var d = start
    while (d <= end) { if (p.holds(d)) n++; d = d.plusDays(1) }
    return n
}

/**
 * [m] of [t] over the days [idx], gathered at [step]: one [Bucket] per step
 * that has any day, in order. Steps short of [COVER] of their days are kept
 * with a NaN value (so a table can say they were left out, and why).
 */
fun buckets(t: DayTable, idx: List<Int>, m: Measure, step: Step, p: Period): List<Bucket> {
    val a = t.col(m)
    val groups = LinkedHashMap<Int, MutableList<Int>>()
    for (i in idx) groups.getOrPut(stepKey(t.dates[i], step)) { ArrayList() } += i
    return groups.map { (key, rows) ->
        val known = rows.filter { !a[it].isNaN() }
        val expected = if (step == Step.DAY) 1 else expectedDays(key, step, p)
        val whole = expected > 0 && known.size >= COVER * expected
        val v = when {
            known.isEmpty() || !whole -> Float.NaN
            m.additive -> known.fold(0.0) { s, i -> s + a[i] }.toFloat()
            else -> (known.fold(0.0) { s, i -> s + a[i] } / known.size).toFloat()
        }
        Bucket(key, stepLabel(key, step), stepStart(key, step), v, known.size, expected)
    }
}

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

// ── Keeping the exploration ──

/** A place in an exploration: a saved one by its key, or a spot held on the map or found by name (kept with its coordinates). */
fun placeJson(p: Place): JSONObject = JSONObject().put("name", p.name).put("detail", p.detail).put("lat", p.lat).put("lon", p.lon)
fun placeOf(o: JSONObject): Place? = if (!o.has("lat") || !o.has("lon")) null else Place(o.optString("name", "Spot"), o.optString("detail"), o.getDouble("lat"), o.getDouble("lon"))

/** The whole exploration: which places, which days, which plot. */
data class Exploration(
    val places: List<Place> = emptyList(),
    val period: Period? = null,
    val spec: PlotSpec = PlotSpec(),
) {
    fun toJson(): String = JSONObject().apply {
        put("places", JSONArray().also { a -> places.forEach { a.put(placeJson(it)) } })
        period?.let { p ->
            put("period", JSONObject().put("fromYear", p.fromYear).put("toYear", p.toYear).put("months", JSONArray(p.months.sorted()))
                .put("from", p.from?.toString() ?: "").put("to", p.to?.toString() ?: ""))
        }
        put("chart", spec.chart.name); put("measures", JSONArray(spec.measures.map { it.id })); put("x", spec.xMeasure.id)
        put("step", spec.step.name); put("group", spec.group.name); put("highlight", JSONArray(spec.highlight.sorted()))
    }.toString()

    companion object {
        /** Reads a kept exploration; anything unreadable falls back to the plain default, never a crash. */
        fun parse(json: String?): Exploration {
            if (json.isNullOrBlank()) return Exploration()
            return runCatching {
                val o = JSONObject(json)
                val ps = o.optJSONArray("places")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(::placeOf) } }.orEmpty()
                val period = o.optJSONObject("period")?.let { p ->
                    fun date(k: String) = p.optString(k).takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                    Period(
                        p.getInt("fromYear"), p.getInt("toYear"),
                        p.optJSONArray("months")?.let { a -> (0 until a.length()).map { a.getInt(it) }.filter { it in 1..12 }.toSet() }.orEmpty(),
                        date("from"), date("to"),
                    )
                }
                fun <E : Enum<E>> pick(v: Array<E>, k: String, d: E) = v.firstOrNull { it.name == o.optString(k) } ?: d
                val d = PlotSpec()
                val measures = o.optJSONArray("measures")?.let { a -> (0 until a.length()).mapNotNull { Measure.of(a.getString(it)) } }.orEmpty().ifEmpty { d.measures }
                Exploration(
                    ps, period,
                    PlotSpec(
                        pick(Chart.entries.toTypedArray(), "chart", d.chart), measures, Measure.of(o.optString("x")) ?: d.xMeasure,
                        pick(Step.entries.toTypedArray(), "step", d.step), pick(GroupBy.entries.toTypedArray(), "group", d.group),
                        o.optJSONArray("highlight")?.let { a -> (0 until a.length()).map { a.getInt(it) }.toSet() }.orEmpty(),
                    ),
                )
            }.getOrDefault(Exploration())
        }
    }
}
