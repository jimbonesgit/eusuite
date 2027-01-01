package com.eumeter.euweather.core

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import java.time.LocalDate
import java.util.Locale
import kotlin.math.max

/**
 * PAST YEARS — what is usual at a place, and how now compares. The past is
 * a reanalysis (a weather model run backwards over the observations, on a
 * grid), read from Open-Meteo's archive: one request for the last thirty
 * whole years — the span a climate "normal" is conventionally taken over —
 * kept for good, since the past doesn't change.
 */
class DailySeries(
    val dates: List<LocalDate>,
    val max: FloatArray,
    val min: FloatArray,
    val rain: FloatArray,
    /** The archive's grid point this is the weather OF, and its height (see Forecast.gridLat). */
    val gridLat: Double = Double.NaN,
    val gridLon: Double = Double.NaN,
    val elevation: Float = Float.NaN,
    /** Fresh snow (cm); unknown where the answer kept is from before snow was asked for with the rest. */
    val snow: FloatArray = FloatArray(dates.size) { Float.NaN },
) {
    val size: Int get() = dates.size
    val hasSnow: Boolean by lazy { snow.any { !it.isNaN() } }

    /** These days and [later]'s after them, to the last day with a figure. */
    fun then(later: DailySeries?): DailySeries {
        val b = later ?: DailySeries(emptyList(), FloatArray(0), FloatArray(0), FloatArray(0))
        val n = size + b.size
        fun of(x: FloatArray, y: FloatArray) = FloatArray(n) { if (it < size) x[it] else y[it - size] }
        val hi = of(max, b.max); val keep = (n - 1 downTo 0).firstOrNull { !hi[it].isNaN() }?.plus(1) ?: 0
        return DailySeries((dates + b.dates).take(keep), hi.copyOf(keep), of(min, b.min).copyOf(keep), of(rain, b.rain).copyOf(keep), gridLat, gridLon, elevation, of(snow, b.snow).copyOf(keep))
    }

    /** The same days with [other]'s snowfall, where it has it. */
    fun withSnow(other: DailySeries): DailySeries {
        val at = HashMap<LocalDate, Float>(other.size * 2).also { m -> for (i in 0 until other.size) m[other.dates[i]] = other.snow[i] }
        return DailySeries(dates, max, min, rain, gridLat, gridLon, elevation, FloatArray(size) { at[dates[it]] ?: snow[it] })
    }
}

/** The archive asked for [start]..[end], every daily quantity euweather shows in the one request ([ALL_DAILY]). */
fun archiveUrl(place: Place, start: LocalDate, end: LocalDate): String = archiveUrlWith(place, start, end, ALL_DAILY)

fun parseDaily(json: String): DailySeries {
    val root = JSONObject(json)
    if (root.optBoolean("error")) throw IllegalStateException(root.optString("reason", "The archive refused the request"))
    val d = root.optJSONObject("daily") ?: return DailySeries(emptyList(), FloatArray(0), FloatArray(0), FloatArray(0))
    val t = d.getJSONArray("time")
    val n = t.length()
    fun floats(key: String): FloatArray {
        val a = d.optJSONArray(key)
        return FloatArray(n) { i -> if (a == null || i >= a.length() || a.isNull(i)) Float.NaN else a.getDouble(i).toFloat() }
    }
    return DailySeries(
        List(n) { LocalDate.parse(t.getString(it)) }, floats("temperature_2m_max"), floats("temperature_2m_min"), floats("precipitation_sum"),
        root.optDouble("latitude", Double.NaN), root.optDouble("longitude", Double.NaN), root.optDouble("elevation", Double.NaN).toFloat(),
        floats("snowfall_sum"),
    )
}

/** A date's place in the year, 0..365, on a leap calendar — so 1 March is the same slot every year. */
fun slot(d: LocalDate): Int = LocalDate.of(2024, d.monthValue, d.dayOfMonth).dayOfYear - 1

const val SLOTS = 366

/** What is usual on each day of the year: the average over [firstYear]..[lastYear], smoothed. */
class Normals(
    val max: FloatArray,
    val min: FloatArray,
    val rain: FloatArray,
    val firstYear: Int,
    val lastYear: Int,
    /** How many days each slot's "usual" is the average of — the claim's weight, shown with it. */
    val samples: IntArray,
    /** The days either side that are averaged in. */
    val halfWindow: Int,
    /**
     * The SPREAD of each slot's highs and lows, not just their middle: five
     * arrays each — the 10th, 25th, 50th (median), 75th and 90th percentile
     * of the same days the average is over. "Usual" is drawn and worded
     * from these: the middle half of days, and nine days in ten.
     */
    val highQ: Array<FloatArray>,
    val lowQ: Array<FloatArray>,
)

/** The percentiles kept, in the order of [Normals.highQ]. */
val QUANTILES = floatArrayOf(0.10f, 0.25f, 0.50f, 0.75f, 0.90f)

/** A set of values summed up by where they lie: how many, the extremes, and the percentiles between. */
class Dist(val n: Int, val min: Float, val p10: Float, val p25: Float, val p50: Float, val p75: Float, val p90: Float, val max: Float)

/** The value below which the share [p] of [sorted] lies (straight-line between neighbours). */
fun quantile(sorted: FloatArray, p: Float): Float {
    if (sorted.isEmpty()) return Float.NaN
    val pos = (sorted.size - 1) * p
    val i = pos.toInt().coerceIn(0, sorted.size - 1); val j = (i + 1).coerceAtMost(sorted.size - 1)
    return sorted[i] + (sorted[j] - sorted[i]) * (pos - i)
}

fun dist(values: Collection<Float>): Dist? {
    val v = values.filter { !it.isNaN() }.toFloatArray().also { it.sort() }
    if (v.isEmpty()) return null
    return Dist(v.size, v.first(), quantile(v, 0.10f), quantile(v, 0.25f), quantile(v, 0.50f), quantile(v, 0.75f), quantile(v, 0.90f), v.last())
}

/** Every high, low and rain total within [half] days of slot [k], in every year of [s]: the days a date's "usual" rests on. */
fun aroundDate(s: DailySeries, k: Int, half: Int): Triple<List<Float>, List<Float>, List<Float>> {
    val highs = ArrayList<Float>(); val lows = ArrayList<Float>(); val rain = ArrayList<Float>()
    for (i in 0 until s.size) {
        val d = (slot(s.dates[i]) - k + SLOTS) % SLOTS
        if (d <= half || d >= SLOTS - half) { highs += s.max[i]; lows += s.min[i]; rain += s.rain[i] }
    }
    return Triple(highs, lows, rain)
}

/** The daily highs and lows of [month] across all of [s]. */
fun monthDist(s: DailySeries, month: Int): Pair<Dist?, Dist?> {
    val idx = s.dates.indices.filter { s.dates[it].monthValue == month }
    return dist(idx.map { s.max[it] }) to dist(idx.map { s.min[it] })
}

/**
 * The usual year from [s]. Each day's average over the years is then
 * smoothed across [window] days (wrapping the year's end): ten years of one
 * calendar day is ten samples — the neighbours make it a climate.
 */
fun normals(s: DailySeries, window: Int = 15): Normals? {
    if (s.size < 365) return null
    val half = window / 2
    val samples = IntArray(SLOTS)
    // Every day within the window counts once — a plain average of real days, so the count can be shown.
    fun usual(a: FloatArray, tally: Boolean = false): FloatArray {
        val sum = DoubleArray(SLOTS); val count = IntArray(SLOTS)
        for (i in 0 until s.size) if (!a[i].isNaN()) { val k = slot(s.dates[i]); sum[k] += a[i]; count[k]++ }
        return FloatArray(SLOTS) { k ->
            var t = 0.0; var c = 0
            for (o in -half..half) { val j = (k + o + SLOTS) % SLOTS; t += sum[j]; c += count[j] }
            if (tally) samples[k] = c
            if (c == 0) Float.NaN else (t / c).toFloat()
        }
    }
    // The same days again, kept apart per slot, for the percentiles.
    val bySlotHigh = Array(SLOTS) { ArrayList<Float>() }; val bySlotLow = Array(SLOTS) { ArrayList<Float>() }
    for (i in 0 until s.size) { val k = slot(s.dates[i]); if (!s.max[i].isNaN()) bySlotHigh[k] += s.max[i]; if (!s.min[i].isNaN()) bySlotLow[k] += s.min[i] }
    fun spread(by: Array<ArrayList<Float>>): Array<FloatArray> {
        val out = Array(QUANTILES.size) { FloatArray(SLOTS) { Float.NaN } }
        for (k in 0 until SLOTS) {
            val pool = ArrayList<Float>()
            for (o in -half..half) pool += by[(k + o + SLOTS) % SLOTS]
            if (pool.isEmpty()) continue
            val sorted = pool.toFloatArray().also { it.sort() }
            for (q in QUANTILES.indices) out[q][k] = quantile(sorted, QUANTILES[q])
        }
        return out
    }
    return Normals(
        usual(s.max, tally = true), usual(s.min), usual(s.rain), s.dates.first().year, s.dates.last().year, samples, half,
        spread(bySlotHigh), spread(bySlotLow),
    )
}

/** [s] laid on the year's slots for [year]: (max, min), unknown where it has no day. */
fun yearOf(s: DailySeries, year: Int): Pair<FloatArray, FloatArray> {
    val mx = FloatArray(SLOTS) { Float.NaN }; val mn = FloatArray(SLOTS) { Float.NaN }
    for (i in 0 until s.size) if (s.dates[i].year == year) { val k = slot(s.dates[i]); mx[k] = s.max[i]; mn[k] = s.min[i] }
    return mx to mn
}

class YearStat(val year: Int, val meanTemp: Float, val rain: Float, val snow: Float = Float.NaN)

/** What [idx]'s days of [a] add up to; unknown where under [least] of them are known. */
private fun totalOf(a: FloatArray, idx: List<Int>, least: Int): Float {
    val known = idx.filter { !a[it].isNaN() }
    return if (known.size < least) Float.NaN else known.sumOf { a[it].toDouble() }.toFloat()
}

/** Each whole-enough year's mean temperature and total rain — the plainest trend there is. */
fun yearStats(s: DailySeries): List<YearStat> = s.dates.indices.groupBy { s.dates[it].year }.mapNotNull { (year, idx) ->
    val temps = idx.filter { !s.max[it].isNaN() && !s.min[it].isNaN() }.map { (s.max[it] + s.min[it]) / 2 }
    if (temps.size < 330) null else YearStat(year, temps.average().toFloat(), idx.sumOf { if (s.rain[it].isNaN()) 0.0 else s.rain[it].toDouble() }.toFloat(), totalOf(s.snow, idx, 330))
}.sortedBy { it.year }

/**
 * How [s] (this year so far) stands against what is usual on the same days:
 * (degrees warmer, rain fallen, rain usual by now). Null when there is nothing to compare.
 */
fun soFar(s: DailySeries, n: Normals): Triple<Float, Float, Float>? {
    var diff = 0f; var days = 0; var fell = 0f; var usual = 0f
    for (i in 0 until s.size) {
        val k = slot(s.dates[i])
        if (!s.max[i].isNaN() && !s.min[i].isNaN() && !n.max[k].isNaN() && !n.min[k].isNaN()) { diff += (s.max[i] + s.min[i]) / 2 - (n.max[k] + n.min[k]) / 2; days++ }
        if (!s.rain[i].isNaN() && !n.rain[k].isNaN()) { fell += s.rain[i]; usual += n.rain[k] }
    }
    return if (days < 7) null else Triple(diff / days, fell, usual)
}

/** One date in one year, as it was. */
class DayRow(val year: Int, val max: Float, val min: Float, val rain: Float, val snow: Float = Float.NaN)

/** What [month]/[day] was like in each year of [s], newest first. */
fun onThisDay(s: DailySeries, month: Int, day: Int): List<DayRow> =
    s.dates.indices.filter { s.dates[it].monthValue == month && s.dates[it].dayOfMonth == day }
        .map { DayRow(s.dates[it].year, s.max[it], s.min[it], s.rain[it], s.snow[it]) }.sortedByDescending { it.year }

/** A most-extreme day: what it reached, and when. */
class Extreme(val value: Float, val date: LocalDate)

class Records(val hottest: Extreme?, val coldest: Extreme?, val wettest: Extreme?, val snowiest: Extreme? = null)

/** The hottest high, coldest low, wettest and snowiest day in [s] — of the whole period, or of one [month] across it. */
fun records(s: DailySeries, month: Int? = null): Records {
    val idx = s.dates.indices.filter { month == null || s.dates[it].monthValue == month }
    fun best(a: FloatArray, highest: Boolean): Extreme? {
        val known = idx.filter { !a[it].isNaN() }
        val i = (if (highest) known.maxByOrNull { a[it] } else known.minByOrNull { a[it] }) ?: return null
        return Extreme(a[i], s.dates[i])
    }
    return Records(best(s.max, true), best(s.min, false), best(s.rain, true)?.takeIf { it.value > 0f }, best(s.snow, true)?.takeIf { it.value > 0f })
}

/** One month of one year: its average high and low, and its rain and its snow in all. */
class MonthYear(val year: Int, val high: Float, val low: Float, val rain: Float, val snow: Float = Float.NaN)

/** [month] in each year of [s] that has (nearly) the whole of it, newest first. */
fun monthYears(s: DailySeries, month: Int): List<MonthYear> =
    s.dates.indices.filter { s.dates[it].monthValue == month }.groupBy { s.dates[it].year }.mapNotNull { (year, idx) ->
        val hi = idx.filter { !s.max[it].isNaN() }; val lo = idx.filter { !s.min[it].isNaN() }
        if (hi.size < 27 || lo.size < 27) null
        else MonthYear(year, hi.map { s.max[it] }.average().toFloat(), lo.map { s.min[it] }.average().toFloat(), idx.sumOf { if (s.rain[it].isNaN()) 0.0 else s.rain[it].toDouble() }.toFloat(), totalOf(s.snow, idx, 27))
    }.sortedByDescending { it.year }

/** What [month] is usually like: the average of [monthYears]; [MonthYear.year] here is how many years that is. */
fun monthUsual(s: DailySeries, month: Int): MonthYear? {
    val ys = monthYears(s, month)
    if (ys.isEmpty()) return null
    return MonthYear(ys.size, ys.map { it.high }.average().toFloat(), ys.map { it.low }.average().toFloat(), ys.map { it.rain }.average().toFloat(), ys.map { it.snow }.filter { !it.isNaN() }.let { if (it.isEmpty()) Float.NaN else it.average().toFloat() })
}

/**
 * The straight line that best fits the yearly averages (least squares), as
 * degrees per DECADE. Null under ten years: fewer is weather, not a trend.
 */
fun trendPerDecade(stats: List<YearStat>): Float? {
    if (stats.size < 10) return null
    val mx = stats.map { it.year.toDouble() }.average(); val my = stats.map { it.meanTemp.toDouble() }.average()
    val sxx = stats.sumOf { (it.year - mx) * (it.year - mx) }
    if (sxx == 0.0) return null
    return (stats.sumOf { (it.year - mx) * (it.meanTemp - my) } / sxx * 10).toFloat()
}

/** Monthly totals of a per-slot daily column (12 values). */
fun monthly(daily: FloatArray): FloatArray {
    val out = FloatArray(12); val any = BooleanArray(12)
    for (k in 0 until SLOTS) if (!daily[k].isNaN()) { val m = LocalDate.ofYearDay(2024, k + 1).monthValue - 1; out[m] += daily[k]; any[m] = true }
    return FloatArray(12) { if (any[it]) out[it] else Float.NaN }
}

/** Where [d] stands in a year that begins on the first of [startMonth]: 0 on that day, 365 the day before it (29 February has its own). */
fun slotFrom(d: LocalDate, startMonth: Int): Int = (slot(d) - slotOf(startMonth, 1) + SLOTS) % SLOTS

/** The day [k] of a year that begins in [startMonth], as a date of no year in particular. */
fun dayAt(k: Int, startMonth: Int): LocalDate = LocalDate.ofYearDay(2024, (k + slotOf(startMonth, 1)) % SLOTS + 1)

/**
 * WHAT HAS FALLEN SINCE THE YEAR BEGAN, year by year: the running total of [a] (rain, or snow) on every day of a year
 * beginning in [startMonth]: January for rain, midsummer for snow, so that a winter is whole ([snowYearStart]). Each
 * is named by the year it begins in. 29 February carries the day before in a common year. A year that stops early
 * (this one) is unknown after its last day; days without a figure add nothing; one whose beginning is not in [s] is
 * left out.
 */
fun cumulative(s: DailySeries, a: FloatArray, startMonth: Int = 1): Map<Int, FloatArray> {
    val out = LinkedHashMap<Int, FloatArray>()
    val last = HashMap<Int, Int>()
    val cut = HashSet<Int>()
    for (i in 0 until s.size) {
        val y = if (s.dates[i].monthValue >= startMonth) s.dates[i].year else s.dates[i].year - 1
        val k = slotFrom(s.dates[i], startMonth)
        if (y !in out && k > 0) cut += y
        val row = out.getOrPut(y) { FloatArray(SLOTS) { Float.NaN } }
        val before = last[y]?.let { row[it] } ?: 0f
        // Fill any slot skipped since the last day (29 February in a common year).
        for (j in (last[y] ?: -1) + 1 until k) row[j] = before
        row[k] = before + (if (a[i].isNaN()) 0f else a[i])
        last[y] = k
    }
    return out.filterKeys { it !in cut }
}

fun cumulativeRain(s: DailySeries): Map<Int, FloatArray> = cumulative(s, s.rain)

/** The month a year of SNOW begins in: midsummer, July in the north and January in the south. */
fun snowYearStart(lat: Double): Int = if (lat < 0) 1 else 7

/**
 * Where the running totals of WHOLE years have stood on each day of the
 * year: the five [QUANTILES] per slot, in the shape of [Normals.highQ]. A
 * year counts only if it runs to the end of December.
 */
fun cumulativeQuantiles(byYear: Collection<FloatArray>): Array<FloatArray> {
    val whole = byYear.filter { !it[SLOTS - 1].isNaN() }
    val out = Array(QUANTILES.size) { FloatArray(SLOTS) { Float.NaN } }
    if (whole.isEmpty()) return out
    for (k in 0 until SLOTS) {
        val v = whole.map { it[k] }.filter { !it.isNaN() }.toFloatArray().also { it.sort() }
        if (v.isEmpty()) continue
        for (q in QUANTILES.indices) out[q][k] = quantile(v, QUANTILES[q])
    }
    return out
}

/** How many of [others] lie below [value] — "more than in 21 of 30 years". Unknowns are not counted. */
fun countBelow(value: Float, others: Collection<Float>): Int = others.count { !it.isNaN() && it < value }

/** A line across the year: one value per slot, unknown where there is none. */
class YearLine(val color: Color, val values: FloatArray, val dashed: Boolean = false, val width: Float = 1.5f)

/**
 * THE YEAR, January to December, for ONE quantity — the daily highs, the
 * lows, or ([rain]) the rain fallen since 1 January: [q] is its five
 * percentile arrays ([Normals.highQ] / lowQ / [cumulativeQuantiles]). Nine
 * in ten fall in the pale band, the middle half in the darker one, the line
 * through it is the median. [lines] are laid over it (this year, the
 * forecast, a past year). [today] is a slot.
 *
 * The scale is at the left, in the person's units. With [onCursor], a touch
 * or a sideways drag picks a day ([cursor]) for whoever draws the figures
 * beside it. [snow]: the running total is of snow. [startMonth]: the month the year drawn begins in (7: July to June).
 */
@Composable
fun YearChart(
    q: Array<FloatArray>, lines: List<YearLine>, today: Int, units: Units, colors: GraphColors, monthLetter: (Int) -> String, modifier: Modifier = Modifier,
    cursor: Int? = null, onCursor: ((Int) -> Unit)? = null, rain: Boolean = false, snow: Boolean = false, startMonth: Int = 1,
) {
    val tm = rememberTextMeasurer(cacheSize = 64)
    val small = TextStyle(fontSize = 11.sp, color = colors.muted)
    val send by rememberUpdatedState(onCursor)
    val touch = if (onCursor == null) Modifier else Modifier
        .pointerInput(Unit) {
            fun slotAt(x: Float) = ((x - AXIS_GUTTER.toPx()) / (size.width - AXIS_GUTTER.toPx()) * SLOTS).toInt().coerceIn(0, SLOTS - 1)
            detectTapGestures(onTap = { send?.invoke(slotAt(it.x)) })
        }
        .pointerInput(Unit) {
            fun slotAt(x: Float) = ((x - AXIS_GUTTER.toPx()) / (size.width - AXIS_GUTTER.toPx()) * SLOTS).toInt().coerceIn(0, SLOTS - 1)
            detectHorizontalDragGestures { change, _ -> send?.invoke(slotAt(change.position.x)) }
        }
    Canvas(modifier.then(touch)) {
        val axis = 18.dp.toPx()
        val h = size.height - axis
        val padL = AXIS_GUTTER.toPx()
        val plotW = size.width - padL
        var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
        for (a in listOf(q[0], q[4]) + lines.map { it.values }) for (v in a) if (!v.isNaN()) { lo = minOf(lo, v); hi = maxOf(hi, v) }
        if (lo > hi) return@Canvas
        if (rain || snow) lo = 0f
        if (hi - lo < 4f) { hi += 2f; if (!rain && !snow) lo -= 2f }
        fun x(k: Int) = padL + (k + 0.5f) / SLOTS * plotW
        fun y(v: Float) = h - 6.dp.toPx() - (v - lo) / (hi - lo) * (h - 20.dp.toPx())
        fun path(a: FloatArray): Path {
            val p = Path(); var pen = false
            for (k in 0 until SLOTS) {
                if (a[k].isNaN()) { pen = false; continue }
                if (pen) p.lineTo(x(k), y(a[k])) else p.moveTo(x(k), y(a[k]))
                pen = true
            }
            return p
        }
        fun band(top: FloatArray, bottom: FloatArray): Path {
            val p = Path(); var started = false
            for (k in 0 until SLOTS) if (!top[k].isNaN()) { if (started) p.lineTo(x(k), y(top[k])) else p.moveTo(x(k), y(top[k])); started = true }
            for (k in SLOTS - 1 downTo 0) if (!bottom[k].isNaN()) p.lineTo(x(k), y(bottom[k]))
            p.close()
            return p
        }
        if (snow) yAxis(tm, niceTicks(units.show(Kind.SNOW, lo), units.show(Kind.SNOW, hi), 5), { y(it / units.show(Kind.SNOW, 1f)) }, small, padL, size.width, colors.grid, units.unitOf(Kind.SNOW))
        else if (rain) yAxis(tm, niceTicks(units.rainValue(lo), units.rainValue(hi), 5), { y(units.rainFromShown(it)) }, small, padL, size.width, colors.grid, units.rain.label)
        else yAxis(tm, niceTicks(units.tempValue(lo), units.tempValue(hi), 6, doubleArrayOf(1.0, 2.0, 5.0)), { y(units.tempFromShown(it)) }, small, padL, size.width, colors.grid, units.temp.label)
        for (i in 0 until 12) {
            val m = (startMonth - 1 + i) % 12 + 1
            val k = (slotOf(m, 1) - slotOf(startMonth, 1) + SLOTS) % SLOTS
            if (i > 0) drawLine(colors.grid, Offset(padL + k.toFloat() / SLOTS * plotW, 0f), Offset(padL + k.toFloat() / SLOTS * plotW, h), 1.dp.toPx())
            val l = tm.measure(monthLetter(m), small, maxLines = 1)
            drawText(l, topLeft = Offset(padL + (k + 15f) / SLOTS * plotW - l.size.width / 2f, h + 3.dp.toPx()))
        }
        drawPath(band(q[4], q[0]), colors.muted.copy(alpha = 0.16f))       // nine in ten
        drawPath(band(q[3], q[1]), colors.muted.copy(alpha = 0.26f))       // the middle half
        drawPath(path(q[2]), colors.muted.copy(alpha = 0.8f), style = Stroke(1.dp.toPx()))

        for (line in lines) drawPath(
            path(line.values), line.color,
            style = Stroke(line.width.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = if (line.dashed) PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())) else null),
        )
        // Today: the accent, through the plot.
        drawLine(colors.accent.copy(alpha = 0.85f), Offset(x(today), 0f), Offset(x(today), h), 1.5.dp.toPx())
        if (cursor != null && cursor in 0 until SLOTS) {
            drawLine(colors.text.copy(alpha = 0.6f), Offset(x(cursor), 0f), Offset(x(cursor), h), 1.dp.toPx())
            for (line in lines) line.values[cursor].takeIf { !it.isNaN() }?.let { drawCircle(line.color, 3.5.dp.toPx(), Offset(x(cursor), y(it))) }
            q[2][cursor].takeIf { !it.isNaN() }?.let { drawCircle(colors.muted, 3.dp.toPx(), Offset(x(cursor), y(it))) }
        }
        drawLine(colors.grid, Offset(padL, h), Offset(size.width, h), 1.dp.toPx())
    }
}

/**
 * A DISTRIBUTION ON ONE LINE: every value as a tick ([ticks]), the middle
 * half as a box, nine in ten as the line through it, the median marked and
 * named, the extremes at the ends — and [marker] (say, the forecast) set
 * among them, so "warm for the date" is something you SEE the size of.
 * Its scale runs along the bottom, in the person's units.
 */
@Composable
fun BoxStrip(d: Dist, ticks: List<Float>, marker: Float?, markerLabel: String, color: Color, units: Units, colors: GraphColors, modifier: Modifier = Modifier) {
    val tm = rememberTextMeasurer(cacheSize = 64)
    val small = TextStyle(fontSize = 11.sp, color = colors.muted)
    val bright = TextStyle(fontSize = 12.sp, color = colors.text)
    Canvas(modifier) {
        var lo = d.min; var hi = d.max
        if (marker != null && !marker.isNaN()) { lo = minOf(lo, marker); hi = maxOf(hi, marker) }
        if (hi - lo < 1f) { hi += 0.5f; lo -= 0.5f }
        val pad = 18.dp.toPx()
        fun x(v: Float) = pad + (v - lo) / (hi - lo) * (size.width - 2 * pad)
        val scale = 15.dp.toPx()
        val mid = (size.height - scale) * 0.5f
        val boxH = 16.dp.toPx()
        // The scale: round values along the bottom, the unit after the last.
        val base = size.height - scale
        drawLine(colors.grid, Offset(pad, base), Offset(size.width - pad, base), 1.dp.toPx())
        val steps = niceTicks(units.tempValue(lo), units.tempValue(hi), 6, doubleArrayOf(1.0, 2.0, 5.0))
        steps.forEachIndexed { n, t ->
            val px = x(units.tempFromShown(t))
            drawLine(colors.muted.copy(alpha = 0.6f), Offset(px, base), Offset(px, base + 3.dp.toPx()), 1.dp.toPx())
            label(tm, axisNumber(t) + if (n == steps.lastIndex) " ${units.temp.label}" else "", px, base + 2.dp.toPx(), small, if (n == steps.lastIndex) 0.3f else 0.5f)
        }
        for (t in ticks) if (!t.isNaN()) drawLine(colors.muted.copy(alpha = 0.45f), Offset(x(t), mid - 5.dp.toPx()), Offset(x(t), mid + 5.dp.toPx()), 1.dp.toPx())
        drawLine(color.copy(alpha = 0.8f), Offset(x(d.p10), mid), Offset(x(d.p90), mid), 2.dp.toPx(), StrokeCap.Round)
        drawRoundRect(color.copy(alpha = 0.38f), Offset(x(d.p25), mid - boxH / 2), Size(maxOf(2f, x(d.p75) - x(d.p25)), boxH), androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()))
        drawLine(color, Offset(x(d.p50), mid - boxH / 2 - 2.dp.toPx()), Offset(x(d.p50), mid + boxH / 2 + 2.dp.toPx()), 2.5.dp.toPx(), StrokeCap.Round)
        drawCircle(colors.muted, 2.dp.toPx(), Offset(x(d.min), mid)); drawCircle(colors.muted, 2.dp.toPx(), Offset(x(d.max), mid))
        fun put(text: String, at: Float, y: Float, style: TextStyle) {
            val l = tm.measure(text, style, maxLines = 1)
            drawText(l, topLeft = Offset((at - l.size.width / 2f).coerceIn(0f, max(0f, size.width - l.size.width)), y))
        }
        // Below: the ends and the quartiles; the quartiles only when there is room between them.
        val under = mid + boxH / 2 + 3.dp.toPx()
        put(units.temp(d.min), x(d.min), under, small); put(units.temp(d.max), x(d.max), under, small)
        if (x(d.p75) - x(d.p25) > 44.dp.toPx() && x(d.p25) - x(d.min) > 26.dp.toPx() && x(d.max) - x(d.p75) > 26.dp.toPx()) {
            put(units.temp(d.p25), x(d.p25), under, bright); put(units.temp(d.p75), x(d.p75), under, bright)
        }
        if (marker != null && !marker.isNaN()) {
            val mx = x(marker)
            val p = Path().apply { moveTo(mx, mid - 7.dp.toPx()); lineTo(mx + 6.dp.toPx(), mid); lineTo(mx, mid + 7.dp.toPx()); lineTo(mx - 6.dp.toPx(), mid); close() }
            drawPath(p, colors.accent)
            put(markerLabel, mx, (mid - boxH / 2 - 22.dp.toPx()).coerceAtLeast(0f), bright.copy(color = colors.accent))
        }
    }
}

/** The twelve months side by side: each month's daily highs ([high]) and lows ([low]) as a box and line, like [BoxStrip] stood up; the scale at the left. */
@Composable
fun MonthBoxes(high: List<Dist?>, low: List<Dist?>, units: Units, colors: GraphColors, monthLetter: (Int) -> String, modifier: Modifier = Modifier) {
    val tm = rememberTextMeasurer(cacheSize = 64)
    val small = TextStyle(fontSize = 11.sp, color = colors.muted)
    Canvas(modifier) {
        val axis = 18.dp.toPx()
        val h = size.height - axis
        val padL = AXIS_GUTTER.toPx()
        val all = (high + low).filterNotNull()
        if (all.isEmpty()) return@Canvas
        val lo = all.minOf { it.p10 }; val hi = all.maxOf { it.p90 }
        fun y(v: Float) = h - 6.dp.toPx() - (v - lo) / max(1f, hi - lo) * (h - 20.dp.toPx())
        val slotW = (size.width - padL) / 12
        yAxis(tm, niceTicks(units.tempValue(lo), units.tempValue(hi), 6, doubleArrayOf(1.0, 2.0, 5.0)), { y(units.tempFromShown(it)) }, small, padL, size.width, colors.grid, units.temp.label)
        for (m in 0 until 12) {
            fun box(d: Dist?, cx: Float, c: Color) {
                d ?: return
                drawLine(c.copy(alpha = 0.8f), Offset(cx, y(d.p10)), Offset(cx, y(d.p90)), 1.5.dp.toPx(), StrokeCap.Round)
                val w = slotW * 0.3f
                drawRect(c.copy(alpha = 0.4f), Offset(cx - w / 2, y(d.p75)), Size(w, max(2f, y(d.p25) - y(d.p75))))
                drawLine(c, Offset(cx - w / 2, y(d.p50)), Offset(cx + w / 2, y(d.p50)), 2.dp.toPx())
            }
            box(low[m], padL + m * slotW + slotW * 0.32f, colors.rain)
            box(high[m], padL + m * slotW + slotW * 0.68f, colors.warmA)
            val l = tm.measure(monthLetter(m + 1), small, maxLines = 1)
            drawText(l, topLeft = Offset(padL + m * slotW + slotW / 2 - l.size.width / 2f, h + 3.dp.toPx()))
        }
        drawLine(colors.grid, Offset(padL, h), Offset(size.width, h), 1.dp.toPx())
    }
}

/** Each year's average as a point, and the fitted line ([perDecade], from [trendPerDecade]) through them; the scale at the left. */
@Composable
fun YearsChart(stats: List<YearStat>, perDecade: Float?, units: Units, colors: GraphColors, modifier: Modifier = Modifier) {
    val tm = rememberTextMeasurer(cacheSize = 64)
    val small = TextStyle(fontSize = 11.sp, color = colors.muted)
    Canvas(modifier) {
        if (stats.size < 2) return@Canvas
        val axis = 18.dp.toPx()
        val h = size.height - axis
        val y0 = stats.first().year; val y1 = stats.last().year
        var lo = stats.minOf { it.meanTemp }; var hi = stats.maxOf { it.meanTemp }
        if (hi - lo < 1f) { hi += 0.5f; lo -= 0.5f }
        val padL = AXIS_GUTTER.toPx()
        val pad = 10.dp.toPx()
        fun x(year: Float) = padL + pad + (year - y0) / (y1 - y0) * (size.width - padL - 2 * pad)
        fun y(v: Float) = h - 8.dp.toPx() - (v - lo) / (hi - lo) * (h - 26.dp.toPx())
        yAxis(tm, niceTicks(units.tempValue(lo), units.tempValue(hi), 5), { y(units.tempFromShown(it)) }, small, padL, size.width, colors.grid, units.temp.label)
        val line = Path()
        stats.forEachIndexed { i, s -> if (i == 0) line.moveTo(x(s.year.toFloat()), y(s.meanTemp)) else line.lineTo(x(s.year.toFloat()), y(s.meanTemp)) }
        drawPath(line, colors.muted.copy(alpha = 0.5f), style = Stroke(1.dp.toPx()))
        if (perDecade != null) {
            val mx = stats.map { it.year }.average().toFloat(); val my = stats.map { it.meanTemp }.average().toFloat()
            fun fit(year: Float) = my + perDecade / 10f * (year - mx)
            drawLine(colors.accent, Offset(x(y0.toFloat()), y(fit(y0.toFloat()))), Offset(x(y1.toFloat()), y(fit(y1.toFloat()))), 2.dp.toPx(), StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())))
        }
        for (s in stats) drawCircle(colors.warmA, 3.dp.toPx(), Offset(x(s.year.toFloat()), y(s.meanTemp)))
        drawLine(colors.grid, Offset(padL, h), Offset(size.width, h), 1.dp.toPx())
        // The years along the bottom: the first, the last, and each round decade between.
        for (yr in y0..y1) if (yr == y0 || yr == y1 || (yr % 10 == 0 && yr - y0 >= 4 && y1 - yr >= 4)) label(tm, "$yr", x(yr.toFloat()), h + 3.dp.toPx(), small, 0.5f)
    }
}

/** Rain, or snow ([snow]), by month: what is usual (wide, faint) and what fell this year (narrow, in front); the scale at the left. */
@Composable
fun MonthBars(usual: FloatArray, now: FloatArray, colors: GraphColors, monthLetter: (Int) -> String, modifier: Modifier = Modifier, units: Units = Units(), snow: Boolean = false, ink: Color = colors.rain) {
    val tm = rememberTextMeasurer(cacheSize = 64)
    val small = TextStyle(fontSize = 11.sp, color = colors.muted)
    Canvas(modifier) {
        val axis = 18.dp.toPx()
        val h = size.height - axis
        val padL = AXIS_GUTTER.toPx()
        val top = max(1f, (usual.toList() + now.toList()).filter { !it.isNaN() }.maxOrNull() ?: 1f)
        val slotW = (size.width - padL) / 12
        fun y(v: Float) = h - v / top * (h - 16.dp.toPx())
        if (snow) yAxis(tm, niceTicks(0f, units.show(Kind.SNOW, top), 4), { y(it / units.show(Kind.SNOW, 1f)) }, small, padL, size.width, colors.grid, units.unitOf(Kind.SNOW))
        else yAxis(tm, niceTicks(0f, units.rainValue(top), 4), { y(units.rainFromShown(it)) }, small, padL, size.width, colors.grid, units.rain.label)
        for (m in 0 until 12) {
            val x0 = padL + m * slotW
            if (!usual[m].isNaN()) drawRect(colors.muted.copy(alpha = 0.3f), Offset(x0 + slotW * 0.12f, y(usual[m])), Size(slotW * 0.76f, h - y(usual[m])))
            if (!now[m].isNaN()) drawRect(ink.copy(alpha = 0.85f), Offset(x0 + slotW * 0.3f, y(now[m])), Size(slotW * 0.4f, h - y(now[m])))
            val l = tm.measure(monthLetter(m + 1), small, maxLines = 1)
            drawText(l, topLeft = Offset(x0 + slotW / 2 - l.size.width / 2f, h + 3.dp.toPx()))
        }
        drawLine(colors.grid, Offset(padL, h), Offset(size.width, h), 1.dp.toPx())
    }
}
