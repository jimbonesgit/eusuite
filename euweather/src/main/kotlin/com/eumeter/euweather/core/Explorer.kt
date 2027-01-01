package com.eumeter.euweather.core

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

/**
 * THE DATA EXPLORER's workings (Jim, 2026-11-20: "still not interactive …
 * sort by x or y, expand search by years or different areas or compare
 * places … custom plots given available data"). Platform-neutral: the past
 * of one or more places as DAILY ROWS from Open-Meteo's archive, cut to a
 * period the person chooses, gathered into steps (days, months, years) and
 * shaped for a plot the person builds. Nothing here touches the network.
 */

/** What a quantity is measured in — decides its units, its axis, and how it adds up. */
enum class Kind {
    TEMP, TEMP_DIFF, RAIN, SNOW, HOURS, WIND, PERCENT, PRESSURE,
    /** A count of days (or hours) meeting a threshold. */
    COUNT,
    /** A date within a season-year, as days from its start (first frost, last hot day): drawn as dates. */
    DOY,
}

/**
 * A DAILY QUANTITY the archive offers. [archive] is its column; [additive]
 * ones are totals (a month's rain is the sum of its days), the rest are
 * averaged. [extra] ones are not in the climate file kept for Climate and
 * come with a second request, made when one is first chosen.
 */
enum class Measure(
    val id: String, val title: String, val short: String, val kind: Kind, val archive: String?, val additive: Boolean, val extra: Boolean,
    /** The archive's HOURLY column, for the quantities only kept by the hour (the last ten whole years, one request when first chosen). */
    val hourly: String? = null,
) {
    HIGH("high", "Daily high", "High", Kind.TEMP, "temperature_2m_max", false, false),
    LOW("low", "Daily low", "Low", Kind.TEMP, "temperature_2m_min", false, false),
    MEAN("mean", "Daily mean temperature", "Mean temp", Kind.TEMP, "temperature_2m_mean", false, true),
    RANGE("range", "Day's range (high − low)", "Range", Kind.TEMP_DIFF, null, false, false),
    RAIN("rain", "Precipitation", "Precip", Kind.RAIN, "precipitation_sum", true, false),
    SNOW("snow", "Snowfall", "Snow", Kind.SNOW, "snowfall_sum", true, true),
    WET("wet", "Hours with precipitation", "Wet h", Kind.HOURS, "precipitation_hours", true, true),
    SUN("sun", "Sunshine", "Sun h", Kind.HOURS, "sunshine_duration", true, true),
    WIND("wind", "Strongest wind", "Wind", Kind.WIND, "wind_speed_10m_max", false, true),
    GUST("gust", "Strongest gust", "Gust", Kind.WIND, "wind_gusts_10m_max", false, true),

    // ── By the hour (Open-Meteo's archive, hourly columns; the forecast's own names) ──
    TEMP_H("temp_h", "Temperature, hourly", "Temp (h)", Kind.TEMP, null, false, false, "temperature_2m"),
    HUMID("humid", "Relative humidity, hourly", "Humidity", Kind.PERCENT, null, false, false, "relative_humidity_2m"),
    DEW("dew", "Dew point, hourly", "Dew point", Kind.TEMP, null, false, false, "dew_point_2m"),
    CLOUD("cloud", "Cloud cover, hourly", "Cloud", Kind.PERCENT, null, false, false, "cloud_cover"),
    PRESS("press", "Pressure at sea level, hourly", "Pressure", Kind.PRESSURE, null, false, false, "pressure_msl"),
    WIND_H("wind_h", "Wind, hourly", "Wind (h)", Kind.WIND, null, false, false, "wind_speed_10m"),
    RAIN_H("rain_h", "Precipitation, hourly", "Precip (h)", Kind.RAIN, null, true, false, "precipitation"),
    SNOW_H("snow_h", "Snowfall, hourly", "Snow (h)", Kind.SNOW, null, true, false, "snowfall");

    /** Kept by the hour (else by the day). */
    val isHourly: Boolean get() = hourly != null
    val isSnow: Boolean get() = kind == Kind.SNOW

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
    Kind.PERCENT, Kind.PRESSURE, Kind.COUNT, Kind.DOY -> v
}

/** So many days: "1 day", "2 days". */
fun daysSaid(n: Int): String = if (n == 1) "1 day" else "$n days"

/** The unit as it is said after the figure [said]: one day is "day". */
fun Units.unitAfter(kind: Kind, said: String): String = unitOf(kind).let { if (kind == Kind.COUNT && said == "1") it.removeSuffix("s") else it }

fun Units.unitOf(kind: Kind): String = when (kind) {
    Kind.TEMP, Kind.TEMP_DIFF -> temp.label
    Kind.RAIN -> rain.label
    Kind.SNOW -> if (rain == RainUnit.IN) "in" else "cm"
    Kind.HOURS -> "h"
    Kind.WIND -> wind.label
    Kind.PERCENT -> "%"
    Kind.PRESSURE -> "hPa"
    Kind.COUNT -> "days"
    Kind.DOY -> ""
}

/** A value as read in a table: one decimal for temperatures and short amounts, whole numbers for big totals. */
fun Units.say(kind: Kind, v: Float): String {
    if (v.isNaN()) return "–"
    if (kind == Kind.DOY) return doyText(v, 1)
    val s = show(kind, v)
    return if (kotlin.math.abs(s) >= 100f || kind == Kind.COUNT && s == kotlin.math.round(s)) "${kotlin.math.round(s).toInt()}" else String.format(Locale.ROOT, "%.1f", s)
}

/**
 * The columns a climate file kept BEFORE 2027-01-01 lacks (it held high, low and precipitation only): asked for it once.
 * Since then the thirty years are asked for with every column at once ([archiveUrl]), so snow costs no request of its own.
 */
val EXTRA_DAILY: String = Measure.entries.filter { it.extra }.joinToString(",") { it.archive!! }

/** Every daily column: nine, in one request. */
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
fun DailySeries.asTable(): DayTable = DayTable(dates, linkedMapOf(Measure.HIGH to max, Measure.LOW to min, Measure.RAIN to rain).also { if (hasSnow) it[Measure.SNOW] = snow }, gridLat, gridLon, elevation)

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

// ── Places in an exploration ──

/** A place in an exploration: a saved one by its key, or a spot held on the map or found by name (kept with its coordinates). */
fun placeJson(p: Place): JSONObject = JSONObject().put("name", p.name).put("detail", p.detail).put("lat", p.lat).put("lon", p.lon)
fun placeOf(o: JSONObject): Place? = if (!o.has("lat") || !o.has("lon")) null else Place(o.optString("name", "Spot"), o.optString("detail"), o.getDouble("lat"), o.getDouble("lon"))
