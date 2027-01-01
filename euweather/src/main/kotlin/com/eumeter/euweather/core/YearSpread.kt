package com.eumeter.euweather.core

import java.time.YearMonth
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sqrt

/**
 * THE SPREAD BEHIND A FIGURE (Jim, 2026-12-21: "tap them again for details and get ranges sds more spread info than
 * point estimates"). Explore's pictures each say one figure, a mean over thirty years. Here is what that mean stands
 * on: one figure for every year, and from those the range, the middle half, the standard deviation, the years that
 * stand apart, and how many years there were. Platform-neutral, nothing fetched: the days are the ones Explore has.
 *
 * Honest about short records: one year is no spread ([spreadOf] gives null); the middle half and the standard
 * deviation are said only from [MIN_FOR_QUARTILES] years on, the unusual years only from [MIN_FOR_UNUSUAL].
 */

/** One year's figure. */
class YearValue(val year: Int, val value: Float)

/** Fewest years for a range to be said at all. */
const val MIN_FOR_RANGE = 2
/** Fewest years for the middle half and the standard deviation: below this the quartiles are just the values themselves. */
const val MIN_FOR_QUARTILES = 5
/** Fewest years for a year to be called unusual against the others. */
const val MIN_FOR_UNUSUAL = 8

/**
 * What the years' figures spread over. [q1], [q3], [sd] are NaN and [unusual] empty where there are too few years to
 * say them; [leftOut] are the years that had too few days known to count.
 */
class YearSpread(
    val n: Int,
    val min: YearValue, val max: YearValue,
    val median: Float, val mean: Float,
    val q1: Float, val q3: Float,
    /** The sample standard deviation (n − 1). */
    val sd: Float,
    /** The years beyond one and a half times the middle half's width from it (Tukey's fences), lowest first. */
    val unusual: List<YearValue>,
    val leftOut: List<Int>,
    val firstYear: Int, val lastYear: Int,
) {
    val hasQuartiles: Boolean get() = !q1.isNaN()
}

/** The spread of [values] (unknown ones are dropped); null from fewer than [MIN_FOR_RANGE] years. */
fun spreadOf(values: List<YearValue>, leftOut: List<Int> = emptyList()): YearSpread? {
    val known = values.filter { !it.value.isNaN() }
    val n = known.size
    if (n < MIN_FOR_RANGE) return null
    val sorted = known.sortedBy { it.value }
    val v = FloatArray(n) { sorted[it].value }
    val mean = v.sumOf { it.toDouble() } / n
    val quart = n >= MIN_FOR_QUARTILES
    val q1 = if (quart) quantile(v, 0.25f) else Float.NaN
    val q3 = if (quart) quantile(v, 0.75f) else Float.NaN
    val sd = if (quart) sqrt(v.sumOf { (it - mean) * (it - mean) } / (n - 1)).toFloat() else Float.NaN
    val unusual = if (n >= MIN_FOR_UNUSUAL && q3 > q1) { val reach = 1.5f * (q3 - q1); sorted.filter { it.value < q1 - reach || it.value > q3 + reach } } else emptyList()
    return YearSpread(n, sorted.first(), sorted.last(), quantile(v, 0.5f), mean.toFloat(), q1, q3, sd, unusual, leftOut.sorted(), known.minOf { it.year }, known.maxOf { it.year })
}

/** Where [value] stands among [s]'s years: how many were lower. */
fun rankIn(value: Float, values: List<YearValue>): Int = values.count { !it.value.isNaN() && it.value < value }

/** How a month's (or a year's) days become its one figure. */
enum class Gather { MEAN, TOTAL, COUNT, HIGHEST, LOWEST }

/**
 * A FIGURE THAT CAN BE DUG INTO: one number for a month of one year, made from that month's days. The first ones are in
 * the thirty years Explore keeps anyway; snow, sunshine and wind only where their columns have been fetched.
 */
enum class Deep(val id: String, val title: String, val measure: Measure, val gather: Gather, val kind: Kind, val about: String) {
    HIGH("high", "Daytime high", Measure.HIGH, Gather.MEAN, Kind.TEMP, "the mean of the month's daily highs"),
    LOW("low", "Night's low", Measure.LOW, Gather.MEAN, Kind.TEMP, "the mean of the month's daily lows"),
    RAIN("rain", "Precipitation", Measure.RAIN, Gather.TOTAL, Kind.RAIN, "rain and melted snow, added up over the month"),
    WET_DAYS("wetdays", "Wet days", Measure.RAIN, Gather.COUNT, Kind.COUNT, "days with 1 mm or more"),
    SNOW("snow", "Snowfall", Measure.SNOW, Gather.TOTAL, Kind.SNOW, "fresh snow, added up over the month"),
    SNOW_DAYS("snowdays", "Snow days", Measure.SNOW, Gather.COUNT, Kind.COUNT, "days with any fresh snow"),
    FROST_DAYS("frostdays", "Frost days", Measure.LOW, Gather.COUNT, Kind.COUNT, "days whose low was below freezing"),
    HOTTEST("hottest", "Hottest day", Measure.HIGH, Gather.HIGHEST, Kind.TEMP, "the highest daily high of the month"),
    COLDEST("coldest", "Coldest night", Measure.LOW, Gather.LOWEST, Kind.TEMP, "the lowest daily low of the month"),
    MEAN("mean", "Mean temperature", Measure.MEAN, Gather.MEAN, Kind.TEMP, "the mean of the days' mean temperatures"),
    SUN("sun", "Sunshine", Measure.SUN, Gather.TOTAL, Kind.HOURS, "hours of direct sun, added up over the month"),
    WIND("wind", "Strongest wind", Measure.WIND, Gather.MEAN, Kind.WIND, "the mean of each day's strongest wind");

    /** Does this day count ([Gather.COUNT])? */
    fun counts(x: Float): Boolean = when (this) { FROST_DAYS -> x < 0f; SNOW_DAYS -> x > 0f; else -> x >= 1f }

    /** A difference between two of its figures is read in this kind (a temperature's difference is not a temperature). */
    val diffKind: Kind get() = if (kind == Kind.TEMP) Kind.TEMP_DIFF else kind

    /** A standard deviation says something: not for a count of a few days, which is lopsided and whole. */
    val sdMeans: Boolean get() = gather != Gather.COUNT

    companion object { fun of(id: String): Deep? = entries.firstOrNull { it.id == id } }
}

/** The figures [t] can give. */
fun deepsOf(t: DayTable): List<Deep> = Deep.entries.filter { t.has(it.measure) }

/** A figure for each year, and the years left out for having under 90% of their days known. */
class ByYear(val values: List<YearValue>, val leftOut: List<Int>) {
    val spread: YearSpread? get() = spreadOf(values, leftOut)
    fun of(year: Int): Float = values.firstOrNull { it.year == year }?.value ?: Float.NaN
}

/**
 * [d] for [month] (1–12; 0 = the whole year) in each of the years [from]..[to]. A total or a count is the mean day
 * times the days there are, so a few unknown days make a month no drier (as the climate table has it); a month with
 * under 90% of its days known is left out and named, never guessed.
 */
fun byYear(t: DayTable, d: Deep, month: Int, from: Int, to: Int): ByYear {
    if (to < from) return ByYear(emptyList(), emptyList())
    val cal = t.cal(); val v = t.col(d.measure)
    val span = to - from + 1
    val n = IntArray(span); val sum = DoubleArray(span); val top = FloatArray(span) { Float.NaN }
    for (i in 0 until t.size) {
        val k = cal.year[i] - from
        if (k !in 0 until span || (month != 0 && cal.month[i] != month)) continue
        val x = v[i]; if (x.isNaN()) continue
        n[k]++
        when (d.gather) {
            Gather.COUNT -> if (d.counts(x)) sum[k] += 1.0
            Gather.HIGHEST -> if (top[k].isNaN() || x > top[k]) top[k] = x
            Gather.LOWEST -> if (top[k].isNaN() || x < top[k]) top[k] = x
            else -> sum[k] += x
        }
    }
    val values = ArrayList<YearValue>(); val out = ArrayList<Int>()
    for (k in 0 until span) {
        val y = from + k
        val want = if (month == 0) (if (java.time.Year.isLeap(y.toLong())) 366 else 365) else YearMonth.of(y, month).lengthOfMonth()
        if (n[k] == 0 || n[k] < want * COVER) { out += y; continue }
        values += YearValue(y, when (d.gather) {
            Gather.MEAN -> (sum[k] / n[k]).toFloat()
            Gather.TOTAL, Gather.COUNT -> (sum[k] / n[k] * want).toFloat()
            else -> top[k]
        })
    }
    return ByYear(values, out)
}

/** The days of [month] in [year], by day of the month (index 0 = the 1st); NaN where unknown. */
fun monthDays(t: DayTable, m: Measure, month: Int, year: Int): FloatArray {
    val cal = t.cal(); val v = t.col(m)
    val out = FloatArray(YearMonth.of(year, month).lengthOfMonth()) { Float.NaN }
    for (i in 0 until t.size) if (cal.year[i] == year && cal.month[i] == month) { val d = t.dates[i].dayOfMonth - 1; if (d in out.indices) out[d] = v[i] }
    return out
}

/** For each day of [month] (index 0 = the 1st; 29 February included, from the leap years only): how that date's days spread over [from]..[to]. Null where under two years know it. */
fun dayBand(t: DayTable, m: Measure, month: Int, from: Int, to: Int): List<Dist?> {
    val cal = t.cal(); val v = t.col(m)
    val days = YearMonth.of(2024, month).lengthOfMonth()
    val all = List(days) { ArrayList<Float>() }
    for (i in 0 until t.size) if (cal.month[i] == month && cal.year[i] in from..to && !v[i].isNaN()) all[t.dates[i].dayOfMonth - 1] += v[i]
    return all.map { if (it.size < MIN_FOR_RANGE) null else dist(it) }
}

/** One month of a year's course: that year's figure and what the month spreads over in all the years. */
class CourseMonth(val month: Int, val value: Float, val spread: YearSpread?)

/** [year] month by month in [d], each month beside its spread over [from]..[to]. */
fun yearCourse(t: DayTable, d: Deep, year: Int, from: Int, to: Int): List<CourseMonth> = (1..12).map { m ->
    val all = byYear(t, d, m, from, to)
    // a year outside the thirty (this year so far) is worked out on its own
    val own = if (year in from..to) all.of(year) else byYear(t, d, m, year, year).of(year)
    CourseMonth(m, own, all.spread)
}

/** One bar of a histogram: values from [from] (included) up to [to]. */
class Bin(val from: Float, val to: Float, val count: Int, val years: Int)

/** How often each value came: every day of [month] (0 = all) in [from]..[to]. [dry] are the days under 1 mm (for snow: with none), kept apart for a total (most days are dry, and would be the only bar seen). */
class Often(val bins: List<Bin>, val days: Int, val dry: Int, val step: Float)

/** A round step that cuts [span] into about [want] bars. */
fun roundStep(span: Float, want: Int = 12): Float {
    if (!(span > 0f)) return 1f
    val raw = span / want
    val mag = Math.pow(10.0, floor(Math.log10(raw.toDouble()))).toFloat()
    for (k in floatArrayOf(1f, 2f, 5f, 10f)) if (raw <= k * mag) return k * mag
    return 10f * mag
}

/** [m]'s daily values in [month] over the years as a histogram; null when no day is known. */
fun often(t: DayTable, m: Measure, month: Int, from: Int, to: Int): Often? {
    val cal = t.cal(); val v = t.col(m)
    val idx = (0 until t.size).filter { cal.year[it] in from..to && (month == 0 || cal.month[it] == month) && !v[it].isNaN() }
    if (idx.isEmpty()) return null
    val apart = m.additive
    // (snow comes in centimetres: a day with any is a day with snow)
    val drawn = if (m.isSnow) idx.filter { v[it] > 0f } else if (apart) idx.filter { v[it] >= 1f } else idx
    val dry = idx.size - drawn.size
    if (drawn.isEmpty()) return Often(emptyList(), idx.size, dry, 1f)
    val lo = drawn.minOf { v[it] }; val hi = drawn.maxOf { v[it] }
    val step = roundStep(hi - lo)
    val base = floor(lo / step) * step
    val start = if (apart && !m.isSnow && base < 1f) 1f else base
    val count = maxOf(1, ceil((hi - start) / step + 1e-4f).toInt().let { if (start + it * step <= hi) it + 1 else it })
    val c = IntArray(count); val years = Array(count) { HashSet<Int>() }
    for (i in drawn) { val k = ((v[i] - start) / step).toInt().coerceIn(0, count - 1); c[k]++; years[k] += cal.year[i] }
    return Often(List(count) { Bin(start + it * step, start + (it + 1) * step, c[it], years[it].size) }, idx.size, dry, step)
}
