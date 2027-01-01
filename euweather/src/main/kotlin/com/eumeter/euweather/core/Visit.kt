package com.eumeter.euweather.core

import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * EXPLORE, BUILT ROUND A VISIT (Jim, 2026-12-23: "explore is very year focused … a narrower time range or across
 * seasons … more rain focused … a potential holiday place exploring likely weather as in past week or two and yearly
 * and seasonal trends for the particular time of a potential visit").
 *
 * The question is "what is it likely to be like there, then?". THEN is a [Window]: the same days of every year, a
 * few days to the whole year. Its answer ([VisitStats]) is what those days were in each past year the kept days
 * hold: one [WindowYear] a year, and the spread across them. Nothing here is a mean alone: every figure is a
 * count, a middle half, or a year that can be named. Platform-neutral and pure: nothing here asks the network.
 */


/** A heavy day (mm): from here a day's rain is "heavy" in the counts. */
const val HEAVY_DAY_MM = 10f

/** A day of heavy snow (cm of fresh snow). A SNOW DAY is any day with fresh snow at all. */
const val HEAVY_SNOW_CM = 10f

/** An hour counts as wet from this much (mm): the least the archive's hours tell apart. */
const val WET_HOUR_MM = 0.1f

/**
 * THE SAME DAYS EVERY YEAR, both ends included: 12 July to 26 July, or 20 December to 5 January (across the New
 * Year: [acrossNewYear]). A 29 February at either end is the 28th in a year without one.
 */
data class Window(val fromMonth: Int, val fromDay: Int, val toMonth: Int, val toDay: Int) {
    private val a: Int get() = fromMonth * 100 + fromDay
    private val b: Int get() = toMonth * 100 + toDay
    val wholeYear: Boolean get() = a == 101 && b == 1231
    val acrossNewYear: Boolean get() = b < a

    /** Its first day in [year]. */
    fun start(year: Int): LocalDate = day(year, fromMonth, fromDay)

    /** Its last day for the window that BEGINS in [year] (in the next year when it crosses the New Year). */
    fun end(year: Int): LocalDate = day(if (acrossNewYear) year + 1 else year, toMonth, toDay)

    /** How many days it has, beginning in [year]. */
    fun length(year: Int): Int = (end(year).toEpochDay() - start(year).toEpochDay()).toInt() + 1

    /** Is [d] one of its days? (By the calendar: a window ending 28 February does not hold the 29th.) */
    fun holds(d: LocalDate): Boolean { val md = d.monthValue * 100 + d.dayOfMonth; return if (acrossNewYear) md >= a || md <= b else md in a..b }

    val code: String get() = String.format(Locale.ROOT, "%02d-%02d_%02d-%02d", fromMonth, fromDay, toMonth, toDay)

    companion object {
        val YEAR = Window(1, 1, 12, 31)
        private fun day(year: Int, m: Int, d: Int): LocalDate = LocalDate.of(year, m, minOf(d, YearMonth.of(year, m).lengthOfMonth()))

        /** The days [from]..[to] as a window of the year; a span of a year or more is the whole year; [to] before [from] is none. */
        fun of(from: LocalDate, to: LocalDate): Window? = when {
            to < from -> null
            to.toEpochDay() - from.toEpochDay() >= 364 -> YEAR
            else -> Window(from.monthValue, from.dayOfMonth, to.monthValue, to.dayOfMonth)
        }

        fun month(m: Int): Window = Window(m, 1, m, YearMonth.of(2024, m).lengthOfMonth())

        /** A season's whole months (the meteorological ones); winter runs across the New Year. */
        fun season(s: Season): Window = when (s) {
            Season.WINTER -> Window(12, 1, 2, 29); Season.SPRING -> Window(3, 1, 5, 31)
            Season.SUMMER -> Window(6, 1, 8, 31); Season.AUTUMN -> Window(9, 1, 11, 30)
        }

        fun parse(code: String?): Window? {
            val p = code?.split('_', '-')?.mapNotNull { it.toIntOrNull() } ?: return null
            if (p.size != 4 || p[0] !in 1..12 || p[2] !in 1..12) return null
            if (p[1] !in 1..YearMonth.of(2024, p[0]).lengthOfMonth() || p[3] !in 1..YearMonth.of(2024, p[2]).lengthOfMonth()) return null
            return Window(p[0], p[1], p[2], p[3])
        }
    }
}

/** The season this window is, whole; null when it is not one. */
fun Window.season(): Season? = Season.entries.firstOrNull { this == Window.season(it) }

/**
 * What a season's months are CALLED at a latitude: December to February is winter in the north and summer in the
 * south (the months are the same; only the word turns). Near the equator the four words mean little, so they are
 * left out and the months stand alone.
 */
fun seasonWord(s: Season, lat: Double): String? = when {
    abs(lat) < 15.0 -> null
    lat >= 0 -> when (s) { Season.WINTER -> "Winter"; Season.SPRING -> "Spring"; Season.SUMMER -> "Summer"; Season.AUTUMN -> "Autumn" }
    else -> when (s) { Season.WINTER -> "Summer"; Season.SPRING -> "Autumn"; Season.SUMMER -> "Winter"; Season.AUTUMN -> "Spring" }
}

/** One year's window as it was: what the visit would have met that year. Unknown is NaN (or -1 for a count). */
class WindowYear(
    /** The year the window BEGAN in. */
    val year: Int, val start: LocalDate, val end: LocalDate,
    /** Its days, and how many of them have a high, a low and rain. */
    val days: Int, val known: Int,
    /** The mean of its daily highs, of its lows; the hottest high and the coldest low, and their dates. */
    val high: Float, val low: Float, val hottest: Float, val hottestOn: LocalDate?, val coldest: Float, val coldestOn: LocalDate?,
    /** All that fell (mm); the days with [RAIN_DAY_MM] or more; with [HEAVY_DAY_MM] or more; the wettest day and its date. */
    val rain: Float, val rainDays: Int, val heavyDays: Int, val heaviest: Float, val heaviestOn: LocalDate?,
    /** The fewest days that held half of all that fell (0 when nothing fell): 1 = it came in one go. */
    val halfDays: Int,
    /** The longest run of days under [RAIN_DAY_MM], and of days at or over it. */
    val dryRun: Int, val wetRun: Int,
    /** Sunshine, hours a day on average; the day's strongest wind on average; the strongest gust; snowfall in all (cm) and its days. NaN / -1 where not kept. */
    val sun: Float, val wind: Float, val gust: Float, val snow: Float, val snowDays: Int,
    /** Snow as rain has it: the most in one day (cm) and its date, the days of [HEAVY_SNOW_CM] or more, the longest run of snow days. NaN / -1 where not kept. */
    val snowiest: Float, val snowiestOn: LocalDate?, val heavySnowDays: Int, val snowRun: Int,
) {
    /** The mean of its days' highs and lows together: how warm it was, in one figure. */
    val mean: Float get() = (high + low) / 2
    /** "2019", or "2019/20" for a window across the New Year. */
    val label: String get() = if (end.year != start.year) "$year/${String.format(Locale.ROOT, "%02d", end.year % 100)}" else "$year"
}

/** One date of the window across the years: in how many it was dry. */
class DateChance(
    val month: Int, val day: Int,
    /** Years that have this date with a figure, and those of them under [RAIN_DAY_MM]. */
    val years: Int, val dry: Int,
    /** The same counted over this date and the [POOL] days either side: the steadier figure, drawn. */
    val pooledDays: Int, val pooledDry: Int,
    /** The same for snow: years that know this date's snowfall, those with any; and over the days either side. */
    val snowKnown: Int, val snowed: Int, val pooledSnowKnown: Int, val pooledSnowed: Int,
) {
    val share: Float get() = if (pooledDays == 0) Float.NaN else pooledDry.toFloat() / pooledDays
    val snowShare: Float get() = if (pooledSnowKnown == 0) Float.NaN else pooledSnowed.toFloat() / pooledSnowKnown
}

/** Days either side pooled into a date's chance of staying dry (so thirty years of one date become some two hundred days). */
const val POOL = 3

/**
 * THE ANSWER for a window: every past year that has it whole enough ([years], oldest first), and the spreads the
 * plain sentences are read from. [leftOut] years had under [COVER] of the window's days; they are counted, never guessed.
 */
class VisitStats(
    val window: Window,
    val years: List<WindowYear>,
    val leftOut: Int,
    /** Every daily high and low of the window in the years used, as spreads; and how many days they are. */
    val highs: Dist?, val lows: Dist?,
    /** What fell on the days that were rain days (mm), as a spread. */
    val rainDayAmounts: Dist?,
    /** Days used in all, and how many of them were under [RAIN_DAY_MM]. */
    val days: Int, val dryDays: Int,
    val byDate: List<DateChance>,
    /** What fell on the days that had snow (cm), as a spread; the days whose snowfall is known, and those with any. */
    val snowDayAmounts: Dist?, val snowKnown: Int, val snowed: Int,
) {
    val hasSnow: Boolean get() = years.any { it.snowDays >= 0 }
    val snowiest: WindowYear? get() = years.filter { it.snowDays > 0 }.maxByOrNull { it.snow }
    val firstYear: Int? get() = years.firstOrNull()?.year
    val lastYear: Int? get() = years.lastOrNull()?.year
    /** The window's length in a usual year. */
    val length: Int get() = years.map { it.days }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: window.length(2023)
    fun spread(of: (WindowYear) -> Float): Dist? = dist(years.map(of))
    val wettest: WindowYear? get() = years.filter { !it.rain.isNaN() }.maxByOrNull { it.rain }
    val driest: WindowYear? get() = years.filter { !it.rain.isNaN() }.minByOrNull { it.rain }
    val hasSun: Boolean get() = years.any { !it.sun.isNaN() }
    val hasWind: Boolean get() = years.any { !it.wind.isNaN() }
    /** Years in which any snow fell, where snowfall is kept; null where it is not. */
    val snowYears: Int? get() = years.filter { it.snowDays >= 0 }.takeIf { it.isNotEmpty() }?.count { it.snowDays > 0 }
}

private class Days(t: DayTable) {
    val epoch = IntArray(t.size) { t.dates[it].toEpochDay().toInt() }
    fun at(d: LocalDate): Int { val i = epoch.binarySearch(d.toEpochDay().toInt()); return if (i >= 0) i else -1 }
}

private val daysCache = java.util.WeakHashMap<DayTable, Days>()
private fun DayTable.index(): Days = synchronized(daysCache) { daysCache.getOrPut(this) { Days(this) } }

/** The days [start]..[end] of [t] as one window's figures; null when under [COVER] of them have a high, a low and rain. */
fun windowYear(t: DayTable, start: LocalDate, end: LocalDate, year: Int = start.year): WindowYear? {
    val ix = t.index()
    val hi = t.col(Measure.HIGH); val lo = t.col(Measure.LOW); val rain = t.col(Measure.RAIN)
    val sun = if (t.has(Measure.SUN)) t.col(Measure.SUN) else null
    val wind = if (t.has(Measure.WIND)) t.col(Measure.WIND) else null
    val gust = if (t.has(Measure.GUST)) t.col(Measure.GUST) else null
    val snow = if (t.has(Measure.SNOW)) t.col(Measure.SNOW) else null
    val n = (end.toEpochDay() - start.toEpochDay()).toInt() + 1
    if (n <= 0) return null
    var known = 0
    var sHi = 0.0; var sLo = 0.0; var hot = Float.NaN; var hotOn: LocalDate? = null; var cold = Float.NaN; var coldOn: LocalDate? = null
    var fell = 0.0; var rainDays = 0; var heavy = 0; var most = Float.NaN; var mostOn: LocalDate? = null
    var dryRun = 0; var wetRun = 0; var runDry = 0; var runWet = 0
    var sSun = 0.0; var nSun = 0; var sWind = 0.0; var nWind = 0; var topGust = Float.NaN; var nGust = 0; var sSnow = 0.0; var nSnow = 0; var snowDays = 0
    var topSnow = Float.NaN; var topSnowOn: LocalDate? = null; var heavySnow = 0; var snowRun = 0; var runSnow = 0
    val amounts = ArrayList<Float>(n)
    var d = start
    while (d <= end) {
        val i = ix.at(d)
        val whole = i >= 0 && !hi[i].isNaN() && !lo[i].isNaN() && !rain[i].isNaN()
        if (whole) {
            known++
            sHi += hi[i]; sLo += lo[i]
            if (hot.isNaN() || hi[i] > hot) { hot = hi[i]; hotOn = d }
            if (cold.isNaN() || lo[i] < cold) { cold = lo[i]; coldOn = d }
            val r = rain[i]
            fell += r; amounts += r
            if (most.isNaN() || r > most) { most = r; mostOn = d }
            if (r >= RAIN_DAY_MM) { rainDays++; runWet++; runDry = 0 } else { runDry++; runWet = 0 }
            if (r >= HEAVY_DAY_MM) heavy++
            dryRun = maxOf(dryRun, runDry); wetRun = maxOf(wetRun, runWet)
        } else { runDry = 0; runWet = 0 }
        if (i >= 0) {
            sun?.get(i)?.takeIf { !it.isNaN() }?.let { sSun += it; nSun++ }
            wind?.get(i)?.takeIf { !it.isNaN() }?.let { sWind += it; nWind++ }
            gust?.get(i)?.takeIf { !it.isNaN() }?.let { nGust++; if (topGust.isNaN() || it > topGust) topGust = it }
            val sn = snow?.get(i) ?: Float.NaN
            if (!sn.isNaN()) { sSnow += sn; nSnow++; if (topSnow.isNaN() || sn > topSnow) { topSnow = sn; topSnowOn = d }; if (sn >= HEAVY_SNOW_CM) heavySnow++ }
            if (sn > 0f) { snowDays++; runSnow++ } else runSnow = 0
            snowRun = maxOf(snowRun, runSnow)
        }
        d = d.plusDays(1)
    }
    if (known < COVER * n) return null
    // the fewest days that hold half of what fell: the largest first
    amounts.sortDescending()
    var half = 0; var acc = 0.0
    if (fell > 0.0) for (a in amounts) { acc += a; half++; if (acc >= fell / 2) break }
    fun part(sum: Double, count: Int) = if (count >= COVER * n) (sum / count).toFloat() else Float.NaN
    val snowHad = nSnow >= COVER * n
    return WindowYear(
        year, start, end, n, known, (sHi / known).toFloat(), (sLo / known).toFloat(), hot, hotOn, cold, coldOn,
        fell.toFloat(), rainDays, heavy, most, mostOn?.takeIf { most > 0f }, half, dryRun, wetRun,
        part(sSun, nSun), part(sWind, nWind), if (nGust >= COVER * n) topGust else Float.NaN,
        if (snowHad) sSnow.toFloat() else Float.NaN, if (snowHad) snowDays else -1,
        if (snowHad) topSnow else Float.NaN, topSnowOn?.takeIf { snowHad && topSnow > 0f }, if (snowHad) heavySnow else -1, if (snowHad) snowRun else -1,
    )
}

/**
 * [w] in every year of [t] from [firstYear] to [lastYear] (the years the window BEGINS in). A year with under
 * [COVER] of the window's days is left out and counted; one the table does not reach at all is simply not there.
 */
fun visitStats(t: DayTable, w: Window, firstYear: Int, lastYear: Int): VisitStats {
    val ix = t.index()
    val hi = t.col(Measure.HIGH); val lo = t.col(Measure.LOW); val rain = t.col(Measure.RAIN)
    val snow = if (t.has(Measure.SNOW)) t.col(Measure.SNOW) else null
    val used = ArrayList<WindowYear>(); var out = 0
    val last = t.lastDate; val first = t.firstDate
    for (y in firstYear..lastYear) {
        val s = w.start(y); val e = w.end(y)
        // a year the days kept do not reach (before their first, or not over yet) is no year left out: it is not there
        if (last == null || first == null || e > last || s < first) continue
        val wy = windowYear(t, s, e, y)
        if (wy == null) out++ else used += wy
    }
    val highs = ArrayList<Float>(); val lows = ArrayList<Float>(); val wet = ArrayList<Float>(); val snows = ArrayList<Float>()
    var days = 0; var dry = 0; var snowKnown = 0
    for (wy in used) {
        var d = wy.start
        while (d <= wy.end) {
            val i = ix.at(d)
            if (i >= 0 && !hi[i].isNaN() && !lo[i].isNaN() && !rain[i].isNaN()) {
                highs += hi[i]; lows += lo[i]; days++
                if (rain[i] >= RAIN_DAY_MM) wet += rain[i] else dry++
            }
            if (i >= 0 && snow != null && !snow[i].isNaN()) { snowKnown++; if (snow[i] > 0f) snows += snow[i] }
            d = d.plusDays(1)
        }
    }
    // each date of the window, from a leap year so that 29 February has its place
    val dates = ArrayList<DateChance>()
    if (!w.wholeYear) {
        // (a window across the New Year begins the year before, so its February is the leap one)
        val base = if (w.acrossNewYear) 2023 else 2024
        var d = w.start(base); val end = w.end(base)
        val years = used.map { it.year }
        while (d <= end) {
            var n = 0; var nDry = 0; var pn = 0; var pDry = 0; var sn = 0; var nSnow = 0; var psn = 0; var pSnow = 0
            for (wy in used) {
                val y = if (d.year == base) wy.year else wy.year + 1
                if (!(d.monthValue == 2 && d.dayOfMonth == 29) || java.time.Year.isLeap(y.toLong())) {
                    val at = LocalDate.of(y, d.monthValue, d.dayOfMonth)
                    for (k in -POOL..POOL) {
                        val i = ix.at(at.plusDays(k.toLong()))
                        if (i >= 0 && snow != null && !snow[i].isNaN()) { val fell = snow[i] > 0f; psn++; if (fell) pSnow++; if (k == 0) { sn++; if (fell) nSnow++ } }
                        if (i < 0 || rain[i].isNaN()) continue
                        val isDry = rain[i] < RAIN_DAY_MM
                        pn++; if (isDry) pDry++
                        if (k == 0) { n++; if (isDry) nDry++ }
                    }
                }
            }
            if (years.isNotEmpty()) dates += DateChance(d.monthValue, d.dayOfMonth, n, nDry, pn, pDry, sn, nSnow, psn, pSnow)
            d = d.plusDays(1)
        }
    }
    return VisitStats(w, used, out, dist(highs), dist(lows), dist(wet), days, dry, dates, dist(snows), snowKnown, snows.size)
}

/** Where [value] stands among [among]: how many of them it is above (ties count half, rounded down). */
fun rankAbove(value: Float, among: List<Float>): Int {
    val known = among.filter { !it.isNaN() }
    return known.count { it < value } + known.count { it == value } / 2
}

// ── What an answer was asked for and does not hold ──

/** What a visit reads of the thirty years' daily answer, of the extra one, of the last days', and of the hours'. */
val VISIT_BASE: List<Measure> = listOf(Measure.HIGH, Measure.LOW, Measure.RAIN)
val VISIT_EXTRA: List<Measure> = listOf(Measure.SUN, Measure.WIND, Measure.GUST, Measure.SNOW)
val VISIT_HOURS: List<Measure> = listOf(Measure.RAIN_H, Measure.SNOW_H, Measure.HUMID, Measure.CLOUD)

/** The service's own name of the column, as the request writes it. */
val Measure.column: String get() = archive ?: hourly ?: id

/**
 * Of [asked], the columns this answer does not hold: not named in it at all, or named with no figure in any day
 * (a service that renames a column answers without it, and says nothing). An answer with no days lacks nothing:
 * that is another failure, said elsewhere.
 */
fun DayTable.lacking(asked: Collection<Measure>): List<Measure> =
    if (size == 0) emptyList() else asked.filter { m -> (if (m == Measure.MEAN) meanIsMidpoint else !has(m)) || col(m).all { it.isNaN() } }

fun HourTable.lacking(asked: Collection<Measure>): List<Measure> =
    if (size == 0) emptyList() else asked.filter { m -> !has(m) || col(m).all { it.isNaN() } }

/** "the archive's answer held no sunshine (sunshine_duration) and no snowfall (snowfall_sum)"; null when nothing lacks. */
fun lackingWords(whose: String, lacking: List<Measure>): String? {
    if (lacking.isEmpty()) return null
    fun word(m: Measure) = when (m) {
        Measure.HIGH -> "daily high"; Measure.LOW -> "daily low"; Measure.RAIN -> "precipitation"; Measure.SUN -> "sunshine"
        Measure.WIND -> "strongest wind"; Measure.GUST -> "strongest gust"; Measure.SNOW -> "snowfall"; Measure.RAIN_H -> "hourly precipitation"; Measure.SNOW_H -> "hourly snowfall"
        Measure.HUMID -> "humidity"; Measure.CLOUD -> "cloud cover"; else -> m.title.lowercase()
    }
    return "$whose answer held no " + lacking.joinToString(" and no ") { "${word(it)} (${it.column})" }
}

// ── The recent past, beside what is usual for the same dates ──

/**
 * THE LAST DAYS AS THEY WERE ([was], from the forecast service's own reading of the days just gone) beside the same
 * dates in the past years ([usual]). The two are different sources: said wherever this is shown.
 */
class Recent(val was: WindowYear, val usual: VisitStats) {
    /** Past years the same dates were drier than, and cooler by day than; out of how many. */
    val wetterThan: Int get() = rankAbove(was.rain, usual.years.map { it.rain })
    val warmerThan: Int get() = rankAbove(was.high, usual.years.map { it.high })
    val of: Int get() = usual.years.size
}

/**
 * The last [span] whole days before [today] in [lately] (the service's reading of the days just gone), set beside
 * the same dates of [firstYear]..[lastYear] in [past]. Null when those days are not all there.
 */
fun recent(lately: DayTable, past: DayTable, today: LocalDate, firstYear: Int, lastYear: Int, span: Int = 14): Recent? {
    val end = today.minusDays(1); val start = end.minusDays(span - 1L)
    val was = windowYear(lately, start, end) ?: return null
    val w = Window.of(start, end) ?: return null
    // the same dates in each past year: the window begins in the year its first day is in
    val usual = visitStats(past, w, firstYear, minOf(lastYear, start.year - 1))
    return if (usual.years.isEmpty()) null else Recent(was, usual)
}

// ── Across the years: a trend only where the years support one ──

/** A straight line through one figure of the window, year by year, and whether the years bear it out. */
class WindowTrend(
    val perDecade: Float, val n: Int, val r: Float, val firstYear: Int, val lastYear: Int,
    /** True when a line this steep would come up by chance in fewer than one set of years in twenty ([supported]). */
    val holds: Boolean,
)

/** The least years a trend is ever claimed from. */
const val TREND_MIN_YEARS = 20

/**
 * DOES THE LINE HOLD? The ordinary test of a fitted slope: t = r·√((n−2)/(1−r²)) against the two-sided 5% value
 * for n−2 (1.96 + 2.4/(n−2) is within 0.01 of the tables from n = 10 up). It takes the years as independent, which
 * weather's years nearly are for one window; said where a trend is shown.
 */
fun supported(n: Int, r: Float): Boolean {
    if (n < TREND_MIN_YEARS || r.isNaN()) return false
    val r2 = (r * r).toDouble()
    if (r2 >= 1.0) return true
    val t = abs(r) * sqrt((n - 2) / (1 - r2))
    return t >= 1.96 + 2.4 / (n - 2)
}

/** The same for any figure a year: [year] and [value] side by side, unknown ones left out. */
fun yearsTrend(year: List<Int>, value: FloatArray): WindowTrend? {
    val have = year.indices.filter { !value[it].isNaN() }
    val f = fit(FloatArray(have.size) { year[have[it]].toFloat() }, FloatArray(have.size) { value[have[it]] }) ?: return null
    return WindowTrend(f.slope * 10f, f.n, f.r, year[have.first()], year[have.last()], supported(f.n, f.r))
}

/** The trend of [of] over [years]; null with under three years that have it, or no change at all in the years. */
fun windowTrend(years: List<WindowYear>, of: (WindowYear) -> Float): WindowTrend? {
    return yearsTrend(years.map { it.year }, FloatArray(years.size) { of(years[it]) })
}

// ── The year's curve, for seeing where the window sits in it ──

/**
 * The usual year as twelve months from [firstYear]..[lastYear] of [t]: the mean daily high and low of each month,
 * and its mean total of rain and of snow (a month under [COVER] of its days in a year is left out of that year's count).
 */
class YearCurve(val high: FloatArray, val low: FloatArray, val rain: FloatArray, val firstYear: Int, val lastYear: Int, val snow: FloatArray)

fun yearCurve(t: DayTable, firstYear: Int, lastYear: Int): YearCurve {
    val hi = t.col(Measure.HIGH); val lo = t.col(Measure.LOW); val rain = t.col(Measure.RAIN)
    val sHi = DoubleArray(12); val nHi = IntArray(12); val sLo = DoubleArray(12); val nLo = IntArray(12)
    for (i in 0 until t.size) {
        val d = t.dates[i]; if (d.year < firstYear || d.year > lastYear) continue
        val m = d.monthValue - 1
        if (!hi[i].isNaN()) { sHi[m] += hi[i]; nHi[m]++ }
        if (!lo[i].isNaN()) { sLo[m] += lo[i]; nLo[m]++ }
    }
    // a month's total in each year, then the mean of those
    fun totals(a: FloatArray): FloatArray {
        val fell = HashMap<Int, Double>(); val had = HashMap<Int, Int>()
        for (i in 0 until t.size) { val d = t.dates[i]; if (d.year !in firstYear..lastYear || a[i].isNaN()) continue; val k = d.year * 12 + d.monthValue - 1; fell[k] = (fell[k] ?: 0.0) + a[i]; had[k] = (had[k] ?: 0) + 1 }
        val s = DoubleArray(12); val n = IntArray(12)
        for ((k, v) in fell) { val m = k % 12; if ((had[k] ?: 0) >= COVER * YearMonth.of(k / 12, m + 1).lengthOfMonth()) { s[m] += v; n[m]++ } }
        return FloatArray(12) { if (n[it] == 0) Float.NaN else (s[it] / n[it]).toFloat() }
    }
    return YearCurve(
        FloatArray(12) { if (nHi[it] == 0) Float.NaN else (sHi[it] / nHi[it]).toFloat() },
        FloatArray(12) { if (nLo[it] == 0) Float.NaN else (sLo[it] / nLo[it]).toFloat() },
        totals(rain), firstYear, lastYear, totals(t.col(Measure.SNOW)),
    )
}

// ── By the hour of the day (the archive's hours, where they have been fetched) ──

/**
 * The window's hours across the years of an [HourTable]: for each hour of the clock, the share of those hours that
 * were wet ([WET_HOUR_MM] or more) and the share of all the window's rain that fell in it; the mean humidity and
 * cloud by the hour where kept. [hours] is how many hours it all rests on, [years] the years they are from.
 */
class ByHour(
    val wetShare: FloatArray, val rainShare: FloatArray, val humidity: FloatArray, val cloud: FloatArray, val hours: Int, val firstYear: Int, val lastYear: Int,
    /** The share of hours with any fresh snow, and of all the window's snow that fell in each; NaN where the hours kept have no snowfall. */
    val snowingShare: FloatArray, val snowShare: FloatArray,
) {
    /** The mean over the whole day, of the hours that have it. */
    fun mean(a: FloatArray): Float = a.filter { !it.isNaN() }.let { if (it.isEmpty()) Float.NaN else it.average().toFloat() }
}

fun byHour(h: HourTable, w: Window): ByHour? {
    if (!h.has(Measure.RAIN_H) || h.size == 0) return null
    val rain = h.col(Measure.RAIN_H); val hum = h.col(Measure.HUMID); val cloud = h.col(Measure.CLOUD); val snow = h.col(Measure.SNOW_H)
    val nS = IntArray(24); val snowing = IntArray(24); val snowed = DoubleArray(24)
    val n = IntArray(24); val wet = IntArray(24); val fell = DoubleArray(24)
    val sHum = DoubleArray(24); val nHum = IntArray(24); val sCloud = DoubleArray(24); val nCloud = IntArray(24)
    var day = Int.MIN_VALUE; var inside = false; var y0 = Int.MAX_VALUE; var y1 = Int.MIN_VALUE
    for (i in 0 until h.size) {
        val e = Math.floorDiv(h.hours[i], 24)
        if (e != day) { day = e; val d = LocalDate.ofEpochDay(e.toLong()); inside = w.holds(d); if (inside) { y0 = minOf(y0, d.year); y1 = maxOf(y1, d.year) } }
        if (!inside) continue
        val k = Math.floorMod(h.hours[i], 24)
        if (!rain[i].isNaN()) { n[k]++; fell[k] += rain[i]; if (rain[i] >= WET_HOUR_MM) wet[k]++ }
        if (!snow[i].isNaN()) { nS[k]++; snowed[k] += snow[i]; if (snow[i] > 0f) snowing[k]++ }
        if (!hum[i].isNaN()) { sHum[k] += hum[i]; nHum[k]++ }
        if (!cloud[i].isNaN()) { sCloud[k] += cloud[i]; nCloud[k]++ }
    }
    val total = n.sum(); if (total == 0) return null
    val all = fell.sum()
    return ByHour(
        FloatArray(24) { if (n[it] == 0) Float.NaN else wet[it].toFloat() / n[it] },
        FloatArray(24) { if (all <= 0.0) 0f else (fell[it] / all).toFloat() },
        FloatArray(24) { if (nHum[it] == 0) Float.NaN else (sHum[it] / nHum[it]).toFloat() },
        FloatArray(24) { if (nCloud[it] == 0) Float.NaN else (sCloud[it] / nCloud[it]).toFloat() },
        total, y0, y1,
        FloatArray(24) { if (nS[it] == 0) Float.NaN else snowing[it].toFloat() / nS[it] },
        snowed.sum().let { s -> FloatArray(24) { if (nS[it] == 0) Float.NaN else if (s <= 0.0) 0f else (snowed[it] / s).toFloat() } },
    )
}

// ── Daylight: worked out, not fetched ──

/**
 * HOURS OF DAYLIGHT at latitude [lat] on [d], sunrise to sunset: worked out here from the sun's height through
 * the year (its declination, and the sun's upper edge with the air's bending, 0.833° under the horizon), not asked
 * of any service. Good to a few minutes; 0 in the polar night, 24 under the midnight sun.
 */
fun daylightHours(lat: Double, d: LocalDate): Float {
    val decl = Math.toRadians(-23.44) * cos(2 * PI * (d.dayOfYear + 10) / 365.25)
    val phi = Math.toRadians(lat.coerceIn(-89.9, 89.9))
    val c = (sin(Math.toRadians(-0.833)) - sin(phi) * sin(decl)) / (cos(phi) * cos(decl))
    return when { c >= 1 -> 0f; c <= -1 -> 24f; else -> (2 * Math.toDegrees(acos(c)) / 15.0).toFloat() }
}
