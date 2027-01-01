package com.eumeter.euweather.core

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * EXPLORE'S QUESTION (Jim, 2026-11-21: "incredibly narrow in assuming every
 * single interest in anything ever has months on the x axis … you literally
 * cannot do anything with even year on x axis"). A [Query] is what the person
 * asks, in five parts, each its own choice:
 *
 *  - UP ([Query.y]): any quantity the archive has, by the day or by the hour;
 *  - THE FIGURE ([Query.stat]): mean, median, lowest, highest, total, how many
 *    days above or below a threshold, or the DATE of the first or last such
 *    day in a season (first frost);
 *  - ACROSS ([Query.across]): time at any step ([Query.grain]: hour to
 *    decade), the day of the year, the month of the year, the hour of the
 *    day, another quantity (a scatter), or the values themselves (how often:
 *    a histogram);
 *  - WHICH DAYS: the [Period] (years, months or a season, exact dates);
 *  - BESIDE IT: other places (the places chosen), another period
 *    ([Query.periodB]), years laid over ([Query.highlight]);
 *
 * and drawn as a [Form] (line, bars, points, boxes). [runQuery] answers it,
 * pure and off the main thread: the plot's numbers, what they rest on, what
 * was left out and why, and a fitted trend where the x is time.
 *
 * Speed: every calendar question is answered from integer arrays made once
 * per table ([Cal]); nothing builds a LocalDate per row per question.
 */

enum class Grain(val title: String) {
    HOUR("Hour"), DAY("Day"), WEEK("Week"), MONTH("Month"), SEASON("Season"), YEAR("Year"), DECADE("Decade"),
}

enum class Across(val title: String, val short: String) {
    TIME("Over the years (time)", "Time"),
    DAY_OF_YEAR("Through the year, by day", "Day of year"),
    MONTH_OF_YEAR("Through the year, by month", "Month"),
    HOUR_OF_DAY("Through the day, by hour", "Hour of day"),
    VARIABLE("Against another quantity", "Another quantity"),
    VALUES("How often each value (histogram)", "How often"),
}

enum class Stat(val title: String, val short: String) {
    MEAN("Mean", "Mean"),
    MEDIAN("Median", "Median"),
    MIN("Lowest", "Lowest"),
    MAX("Highest", "Highest"),
    SUM("Total", "Total"),
    ABOVE("Days above a threshold", "Days above"),
    BELOW("Days below a threshold", "Days below"),
    FIRST_BELOW("First day below, after midsummer", "First below"),
    LAST_BELOW("Last day below, before midsummer", "Last below"),
    FIRST_ABOVE("First day above in the warm year", "First above"),
    LAST_ABOVE("Last day above in the warm year", "Last above");

    val isCount: Boolean get() = this == ABOVE || this == BELOW
    val isEvent: Boolean get() = this == FIRST_BELOW || this == LAST_BELOW || this == FIRST_ABOVE || this == LAST_ABOVE
    val needsThreshold: Boolean get() = isCount || isEvent
    val below: Boolean get() = this == BELOW || this == FIRST_BELOW || this == LAST_BELOW
}

enum class Form(val title: String) { LINE("Line"), BARS("Bars"), POINTS("Points"), BOXES("Boxes") }

/** Everything asked — kept, so Explore opens as it was left. Thresholds are in the kept units (°C, mm, km/h…). */
data class Query(
    val y: Measure = Measure.HIGH,
    val stat: Stat = Stat.MEAN,
    val threshold: Float = 0f,
    val across: Across = Across.DAY_OF_YEAR,
    val grain: Grain = Grain.YEAR,
    /** The across-quantity of a scatter; its natural figure (total if it adds up, else mean) at [grain]. */
    val x: Measure = Measure.HIGH,
    val form: Form = Form.LINE,
    /** A second period, years only (the same months as the first), drawn beside the first. */
    val periodB: IntRange? = null,
    /** Years laid over a "through the year" spread. */
    val highlight: Set<Int> = emptySet(),
    /** Over time: the straight line that fits best, and its slope per decade. */
    val trend: Boolean = true,
)

/** Which forms suit the question (the others are shown, faint, and do nothing). */
fun Query.forms(): Set<Form> = when (across) {
    Across.TIME -> if (stat.isCount || stat.isEvent || stat == Stat.SUM) setOf(Form.LINE, Form.BARS, Form.POINTS) else Form.entries.toSet()
    Across.DAY_OF_YEAR -> setOf(Form.LINE)
    Across.MONTH_OF_YEAR -> setOf(Form.LINE, Form.BARS, Form.BOXES)
    Across.HOUR_OF_DAY -> setOf(Form.LINE, Form.BOXES)
    Across.VARIABLE -> setOf(Form.POINTS)
    Across.VALUES -> setOf(Form.BARS, Form.LINE)
}

/** Which steps suit the question. */
fun Query.grains(): List<Grain> = when (across) {
    Across.TIME -> if (stat.isEvent) listOf(Grain.YEAR) else Grain.entries.filter { it != Grain.HOUR || y.isHourly }
    Across.VARIABLE, Across.VALUES -> if (stat.isEvent) listOf(Grain.YEAR) else Grain.entries.filter { it != Grain.HOUR || (y.isHourly && (across == Across.VALUES || x.isHourly)) }
    else -> emptyList()
}

/** Which figures suit the question. */
fun Query.stats(): List<Stat> = Stat.entries.filter { s ->
    when {
        s == Stat.SUM -> y.additive
        s.isEvent -> !y.isHourly && (across == Across.TIME || across == Across.VARIABLE || across == Across.VALUES)
        else -> true
    }
}

/** The question made whole: a figure, step and form that suit it (a choice that no longer fits falls back to one that does). */
fun Query.settled(): Query {
    var q = this
    if (q.stat !in q.stats()) q = q.copy(stat = if (q.y.additive) Stat.SUM else Stat.MEAN)
    val gs = q.grains()
    if (gs.isNotEmpty() && q.grain !in gs) q = q.copy(grain = if (Grain.YEAR in gs) Grain.YEAR else gs.first())
    if (q.form !in q.forms()) q = q.copy(form = q.forms().let { f -> if (Form.LINE in f) Form.LINE else f.first() })
    return q
}

// ── The calendar of a table, once ──

/** Per row: its epoch day, year, month (1–12) and day-of-year slot (0–365, as [slot]). Made once per table. */
class Cal(val epochDay: IntArray, val year: IntArray, val month: IntArray, val slot: IntArray) {
    val size: Int get() = epochDay.size

    companion object {
        fun of(dates: List<LocalDate>): Cal {
            val n = dates.size
            val e = IntArray(n); val y = IntArray(n); val m = IntArray(n); val s = IntArray(n)
            for (i in 0 until n) { val d = dates[i]; e[i] = d.toEpochDay().toInt(); y[i] = d.year; m[i] = d.monthValue; s[i] = slotOf(d.monthValue, d.dayOfMonth) }
            return Cal(e, y, m, s)
        }
    }
}

private val MONTH_START_SLOT = IntArray(13).also { a -> for (m in 1..12) a[m] = LocalDate.of(2024, m, 1).dayOfYear - 1 }

/** A month and day as a slot of the 366-day year (29 February has its own). */
fun slotOf(month: Int, day: Int): Int = MONTH_START_SLOT[month] + day - 1

private val calCache = java.util.Collections.synchronizedMap(java.util.WeakHashMap<Any, Cal>())

/** The table's calendar (kept beside it). */
fun DayTable.cal(): Cal = calCache.getOrPut(this) { Cal.of(dates) }

// ── By the hour ──

/** A place's past HOUR BY HOUR: [hours] are local hours since 1970-01-01T00:00 (the archive's own local clock). */
class HourTable(
    val hours: IntArray,
    private val cols: Map<Measure, FloatArray>,
    val gridLat: Double = Double.NaN,
    val gridLon: Double = Double.NaN,
    val elevation: Float = Float.NaN,
) {
    val size: Int get() = hours.size
    fun has(m: Measure): Boolean = m in cols
    fun col(m: Measure): FloatArray = cols[m] ?: FloatArray(size) { Float.NaN }
    val measures: Set<Measure> get() = cols.keys
    val firstDate: LocalDate? get() = hours.firstOrNull()?.let { LocalDate.ofEpochDay(Math.floorDiv(it, 24).toLong()) }
    val lastDate: LocalDate? get() = hours.lastOrNull()?.let { LocalDate.ofEpochDay(Math.floorDiv(it, 24).toLong()) }
}

/** These hours with [m] taken from [other], hour by hour. */
fun HourTable.with(other: HourTable, m: Measure): HourTable {
    val src = other.col(m)
    val a = if (other.hours.contentEquals(hours)) src else { val at = HashMap<Int, Float>(other.size * 2); for (i in 0 until other.size) at[other.hours[i]] = src[i]; FloatArray(size) { at[hours[it]] ?: Float.NaN } }
    return HourTable(hours, measures.associateWith { col(it) } + (m to a), gridLat, gridLon, elevation)
}

/** The hourly columns asked of the archive. */
val HOURLY_COLUMNS: String = Measure.entries.mapNotNull { it.hourly }.joinToString(",")

/** The archive asked for every hourly column, [start] to [end] (same endpoint and manners as [archiveUrl]). */
fun archiveHourlyUrl(place: Place, start: LocalDate, end: LocalDate, columns: String = HOURLY_COLUMNS): String = String.format(
    Locale.ROOT,
    "https://archive-api.open-meteo.com/v1/archive?latitude=%.2f&longitude=%.2f&start_date=%s&end_date=%s&hourly=%s&timezone=auto",
    place.lat, place.lon, start, end, columns,
)

/** "2016-03-04T05:00" as local hours since the epoch, read by hand (a LocalDateTime per row is the slow part of ninety thousand). */
fun hourOf(s: String): Int {
    fun n(a: Int, b: Int): Int { var v = 0; for (i in a until b) v = v * 10 + (s[i] - '0'); return v }
    val day = LocalDate.of(n(0, 4), n(5, 7), n(8, 10)).toEpochDay().toInt()
    return day * 24 + (if (s.length >= 13) n(11, 13) else 0)
}

fun parseHourTable(json: String): HourTable {
    val root = JSONObject(json)
    if (root.optBoolean("error")) throw IllegalStateException(root.optString("reason", "The archive refused the request"))
    val h = root.optJSONObject("hourly") ?: return HourTable(IntArray(0), emptyMap())
    val t = h.getJSONArray("time")
    val n = t.length()
    // Days repeat 24 times: a date is worked out once per day, not per hour.
    var lastDay = ""; var lastBase = 0
    val hours = IntArray(n) { i ->
        val s = t.getString(i)
        val d = s.substring(0, 10)
        if (d != lastDay) { lastDay = d; lastBase = hourOf("${d}T00:00") }
        lastBase + if (s.length >= 13) (s[11] - '0') * 10 + (s[12] - '0') else 0
    }
    val cols = LinkedHashMap<Measure, FloatArray>()
    for (m in Measure.entries) {
        val a: JSONArray = m.hourly?.let { h.optJSONArray(it) } ?: continue
        cols[m] = FloatArray(n) { i -> if (i >= a.length() || a.isNull(i)) Float.NaN else a.getDouble(i).toFloat() }
    }
    return HourTable(hours, cols, root.optDouble("latitude", Double.NaN), root.optDouble("longitude", Double.NaN), root.optDouble("elevation", Double.NaN).toFloat())
}

// ── One place's values of one quantity, at its own resolution ──

/**
 * The values of a quantity at one place: [t] is the epoch DAY of each (also
 * for hourly ones), [hour] the hour of the day (−1 for daily values), [v]
 * the figure. [perDay] is how many values a whole day has (1 or 24).
 */
class Base(val t: IntArray, val hour: IntArray?, val v: FloatArray, val year: IntArray, val month: IntArray, val slot: IntArray, val perDay: Int) {
    val size: Int get() = v.size
}

/** A place's daily rows, and its hourly ones once fetched. [lat] decides which half of the year is summer. */
class PlaceDays(val name: String, val table: DayTable, val hours: HourTable? = null, val lat: Double = Double.NaN) {
    /** Its latitude, or its grid point's. */
    val at: Double get() = if (lat.isNaN()) table.gridLat else lat
    val south: Boolean get() = !lat.isNaN() && lat < 0 || lat.isNaN() && !table.gridLat.isNaN() && table.gridLat < 0

    fun has(m: Measure): Boolean = if (m.isHourly) hours?.has(m) == true else table.has(m)

    /** [m]'s values (null when not had). Hourly ones are laid on calendar arrays made once per table. */
    fun base(m: Measure): Base? {
        if (!has(m)) return null
        if (!m.isHourly) { val c = table.cal(); return Base(c.epochDay, null, table.col(m), c.year, c.month, c.slot, 1) }
        val h = hours!!
        val c = hourCal(h)
        return Base(c.epochDay, c.hourOfDay, h.col(m), c.year, c.month, c.slot, 24)
    }
}

private class HourCal(val epochDay: IntArray, val hourOfDay: IntArray, val year: IntArray, val month: IntArray, val slot: IntArray)

private val hourCalCache = java.util.Collections.synchronizedMap(java.util.WeakHashMap<HourTable, HourCal>())

private fun hourCal(h: HourTable): HourCal = hourCalCache.getOrPut(h) {
    val n = h.size
    val e = IntArray(n); val hd = IntArray(n); val y = IntArray(n); val m = IntArray(n); val s = IntArray(n)
    var lastDay = Int.MIN_VALUE; var ly = 0; var lm = 0; var ls = 0
    for (i in 0 until n) {
        val day = Math.floorDiv(h.hours[i], 24)
        if (day != lastDay) { lastDay = day; val d = LocalDate.ofEpochDay(day.toLong()); ly = d.year; lm = d.monthValue; ls = slotOf(lm, d.dayOfMonth) }
        e[i] = day; hd[i] = Math.floorMod(h.hours[i], 24); y[i] = ly; m[i] = lm; s[i] = ls
    }
    HourCal(e, hd, y, m, s)
}

// ── Steps ──

/** The key a day falls under at [g] (HOUR is handled by the caller). Seasons are meteorological: December belongs to the next year's winter. */
fun grainKey(epochDay: Int, year: Int, month: Int, g: Grain, turn: Int = NO_TURN): Int = when (g) {
    Grain.HOUR, Grain.DAY -> epochDay
    Grain.WEEK -> Math.floorDiv(epochDay + 3, 7)        // weeks from Monday (1970-01-01 was a Thursday)
    Grain.MONTH -> year * 12 + month - 1
    Grain.SEASON -> if (month == 12) (year + 1) * 4 else year * 4 + (month / 3)
    Grain.YEAR -> if (month >= turn) year + 1 else year
    Grain.DECADE -> Math.floorDiv(if (month >= turn) year + 1 else year, 10) * 10
}

// ── A year that does not begin in January ──

/** No turn: the calendar year. */
const val NO_TURN = 13

/**
 * THE MONTH A YEAR BEGINS IN, for what is asked (Jim, 2027-01-01: a season is that season, year by year). A winter
 * is ONE thing though it crosses New Year: where the chosen months hold December and January together, the year begins
 * with the first month of that run, and December belongs with the January after it. Snow asked about all year round
 * begins at midsummer for the same reason ([cold]). The year is then named by its January and read "2019/20".
 */
fun turnOf(months: Set<Int>, cold: Boolean = false, south: Boolean = false): Int {
    if (months.isEmpty() || months.size == 12) return if (cold && !south) 7 else NO_TURN
    if (12 !in months || 1 !in months) return NO_TURN
    var m = 12
    while (m - 1 in months) m--
    return m
}

/** The chosen months in the order they are lived: December, January, February. */
fun monthOrder(months: Set<Int>, turn: Int): List<Int> {
    val all = if (months.isEmpty()) (1..12).toList() else months.sorted()
    return all.filter { it >= turn } + all.filter { it < turn }
}

/** The days from the first of [order]'s first month to the end of its last (366 for a whole year). */
fun orderDays(order: List<Int>): Int = (slotOf(order.last(), YearMonth.of(2024, order.last()).lengthOfMonth()) - slotOf(order.first(), 1) + SLOTS) % SLOTS + 1

/** A year named: "2020", or "2019/20" where it begins before its January. */
fun yearName(key: Int, turn: Int): String = if (turn == NO_TURN) "$key" else String.format(Locale.ROOT, "%d/%02d", key - 1, Math.floorMod(key, 100))

/** The first and last epoch day of the step [key] at [g]. */
fun grainSpan(key: Int, g: Grain, turn: Int = NO_TURN): IntRange = when (g) {
    Grain.HOUR, Grain.DAY -> key..key
    Grain.WEEK -> (key * 7 - 3).let { it..it + 6 }
    Grain.MONTH -> LocalDate.of(Math.floorDiv(key, 12), Math.floorMod(key, 12) + 1, 1).let { d -> d.toEpochDay().toInt()..d.plusMonths(1).minusDays(1).toEpochDay().toInt() }
    Grain.SEASON -> {
        val y = Math.floorDiv(key, 4); val s = Math.floorMod(key, 4)
        val start = if (s == 0) LocalDate.of(y - 1, 12, 1) else LocalDate.of(y, s * 3, 1)
        start.toEpochDay().toInt()..start.plusMonths(3).minusDays(1).toEpochDay().toInt()
    }
    Grain.YEAR -> yearStart(key, turn)..yearStart(key + 1, turn) - 1
    Grain.DECADE -> yearStart(key, turn)..yearStart(key + 10, turn) - 1
}

private fun yearStart(key: Int, turn: Int): Int = (if (turn == NO_TURN) LocalDate.of(key, 1, 1) else LocalDate.of(key - 1, turn, 1)).toEpochDay().toInt()

/** How a step is named in a table and a readout. A season is called what it is at [lat]: December is summer in the south, and only its months near the equator. */
fun grainLabel(key: Int, g: Grain, locale: Locale = Locale.getDefault(), turn: Int = NO_TURN, lat: Double = Double.NaN): String = when (g) {
    Grain.HOUR -> LocalDate.ofEpochDay(Math.floorDiv(key, 24).toLong()).toString() + String.format(Locale.ROOT, " %02d:00", Math.floorMod(key, 24))
    Grain.DAY -> LocalDate.ofEpochDay(key.toLong()).toString()
    Grain.WEEK -> "Week of " + LocalDate.ofEpochDay((key * 7 - 3).toLong())
    Grain.MONTH -> Month.of(Math.floorMod(key, 12) + 1).getDisplayName(TextStyle.SHORT, locale) + " " + Math.floorDiv(key, 12)
    Grain.SEASON -> seasonName(Season.entries[Math.floorMod(key, 4)], lat, locale) + " " + Math.floorDiv(key, 4).let { y -> if (Math.floorMod(key, 4) == 0) "${y - 1}–${y % 100}" else "$y" }
    Grain.YEAR -> yearName(key, turn)
    Grain.DECADE -> "${key}s"
}

/** "Winter" ("Summer" in the south), or "Dec–Feb" near the equator, where the year has no such seasons. An unknown latitude reads as the north, where the archive's own convention is from. */
fun seasonName(s: Season, lat: Double, locale: Locale = Locale.getDefault()): String =
    if (lat.isNaN()) s.title.substringBefore(" (") else seasonWord(s, lat) ?: seasonMonths(s, locale)

/** "Dec–Feb". */
fun seasonMonths(s: Season, locale: Locale = Locale.getDefault()): String = Window.season(s).let { w ->
    "${Month.of(w.fromMonth).getDisplayName(TextStyle.SHORT, locale)}–${Month.of(w.toMonth).getDisplayName(TextStyle.SHORT, locale)}"
}

/** Does a day pass the period? (Months and years, or exact dates.) Integer-only. */
private fun Period.passes(epochDay: Int, year: Int, month: Int, fromE: Int, toE: Int): Boolean {
    if (from != null && to != null) { if (epochDay < fromE || epochDay > toE) return false }
    else if (year < fromYear || year > toYear) return false
    return months.isEmpty() || month in months
}

private fun Period.edges(): Pair<Int, Int> = (from?.toEpochDay()?.toInt() ?: Int.MIN_VALUE) to (to?.toEpochDay()?.toInt() ?: Int.MAX_VALUE)

/**
 * How many calendar days of [span] a WHOLE step has here: the days that pass
 * the period's months — and none at all (so the step is left out, not shown
 * as if whole) when the step reaches past the period's ends: a winter cut in
 * two by 1 January, a year still under way.
 */
private fun Period.daysIn(span: IntRange): Int {
    val lo = from?.takeIf { to != null }?.toEpochDay()?.toInt() ?: LocalDate.of(fromYear, 1, 1).toEpochDay().toInt()
    val hi = to?.takeIf { from != null }?.toEpochDay()?.toInt() ?: LocalDate.of(toYear, 12, 31).toEpochDay().toInt()
    if (span.first < lo || span.last > hi) return Int.MAX_VALUE
    return monthDays(span)
}

/** The days of [span] in the period's months. */
private fun Period.monthDays(span: IntRange): Int {
    if (months.isEmpty()) return span.last - span.first + 1
    var n = 0
    var d = LocalDate.ofEpochDay(span.first.toLong())
    var e = span.first
    while (e <= span.last) {
        if (d.monthValue in months) n++
        e++; d = d.plusDays(1)
    }
    return n
}

/** The rows of [b] in [p]. */
fun rowsIn(b: Base, p: Period): IntArray {
    val (fe, te) = p.edges()
    var n = 0
    val out = IntArray(b.size)
    for (i in 0 until b.size) if (p.passes(b.t[i], b.year[i], b.month[i], fe, te)) out[n++] = i
    return out.copyOf(n)
}

// ── Figures ──

/** [s] of the [n] known values in [buf] ([buf] may be reordered). Counts are of values passing [th]. */
fun figure(s: Stat, buf: FloatArray, n: Int, th: Float): Float {
    if (n == 0) return Float.NaN
    return when (s) {
        Stat.MEAN -> { var t = 0.0; for (i in 0 until n) t += buf[i]; (t / n).toFloat() }
        Stat.SUM -> { var t = 0.0; for (i in 0 until n) t += buf[i]; t.toFloat() }
        Stat.MIN -> { var m = Float.MAX_VALUE; for (i in 0 until n) m = min(m, buf[i]); m }
        Stat.MAX -> { var m = -Float.MAX_VALUE; for (i in 0 until n) m = max(m, buf[i]); m }
        Stat.MEDIAN -> { java.util.Arrays.sort(buf, 0, n); quantile(buf.copyOf(n), 0.5f) }
        Stat.ABOVE -> { var c = 0; for (i in 0 until n) if (buf[i] > th) c++; c.toFloat() }
        Stat.BELOW -> { var c = 0; for (i in 0 until n) if (buf[i] < th) c++; c.toFloat() }
        else -> Float.NaN
    }
}

/** One step's figure: its key, the figure, how many values it rests on, how many a whole step has. */
class Step2(val key: Int, val value: Float, val known: Int, val expected: Int)

/**
 * [b]'s rows [rows] gathered at [g], [s] taken over each step's known
 * values. Steps short of [COVER] of their values are kept with NaN (and
 * counted as left out). For an hourly quantity at a step of a day or more,
 * the hours are the values (24 a day).
 */
fun steps(b: Base, rows: IntArray, g: Grain, s: Stat, th: Float, p: Period, turn: Int = NO_TURN): List<Step2> {
    if (rows.isEmpty()) return emptyList()
    val out = ArrayList<Step2>()
    val buf = FloatArray(if (g == Grain.HOUR) 1 else max(32, rows.size.coerceAtMost(24 * 3700)))
    var i = 0
    while (i < rows.size) {
        val r0 = rows[i]
        val key = if (g == Grain.HOUR) b.t[r0] * 24 + (b.hour?.get(r0) ?: 0) else grainKey(b.t[r0], b.year[r0], b.month[r0], g, turn)
        var j = i; var n = 0
        while (j < rows.size) {
            val r = rows[j]
            val k = if (g == Grain.HOUR) b.t[r] * 24 + (b.hour?.get(r) ?: 0) else grainKey(b.t[r], b.year[r], b.month[r], g, turn)
            if (k != key) break
            val v = b.v[r]
            if (!v.isNaN()) { if (n == buf.size) break; buf[n++] = v }
            j++
        }
        val days = if (g == Grain.HOUR) 1 else p.daysIn(grainSpan(key, g, turn))
        val expected = if (days == Int.MAX_VALUE) Int.MAX_VALUE else days * (if (g == Grain.HOUR) 1 else b.perDay)
        val whole = expected in 1 until Int.MAX_VALUE && n >= COVER * expected
        out += Step2(key, if (whole) figure(s, buf, n, th) else Float.NaN, n, expected)
        i = max(j, i + 1)
    }
    return out
}

/** The x of a step on a time axis: the year (years and decades) or the epoch day its middle falls on. */
private fun stepX(key: Int, g: Grain): Float = when (g) {
    Grain.HOUR -> key / 24f
    Grain.YEAR -> key.toFloat()
    Grain.DECADE -> key + 4.5f
    else -> grainSpan(key, g).let { (it.first + it.last) / 2f }
}

// ── Events: the date of the first or last day past a threshold in a season-year ──

/**
 * The season-year an EVENT is looked for in, by its start month: the cold
 * season runs from midsummer to midsummer (north: July to June, named by the
 * year it starts in), the warm one is the calendar year — and the other way
 * round south of the equator. Snow belongs to the cold season whichever way it is asked ("the first day above 0 cm").
 */
fun eventOrigin(s: Stat, south: Boolean, y: Measure? = null): Int = if ((s.below || y?.isSnow == true) != south) 7 else 1

/** The season-year (named by the year it starts in) a day falls in, for a season starting in [origin]. */
fun seasonYear(year: Int, month: Int, origin: Int): Int = if (origin == 1 || month >= origin) year else year - 1

/**
 * Per season-year: the day (days from the season's start) of the first or
 * last day past [th]; NaN when none came (counted apart); a season with under
 * [COVER] of its days known is left out.
 */
fun events(b: Base, rows: IntArray, s: Stat, th: Float, south: Boolean, p: Period, y: Measure? = null): List<Step2> {
    val origin = eventOrigin(s, south, y)
    val first = s == Stat.FIRST_BELOW || s == Stat.FIRST_ABOVE
    val out = ArrayList<Step2>()
    var i = 0
    while (i < rows.size) {
        val sy = seasonYear(b.year[rows[i]], b.month[rows[i]], origin)
        val start = LocalDate.of(sy, origin, 1).toEpochDay().toInt()
        val end = LocalDate.of(sy, origin, 1).plusYears(1).minusDays(1).toEpochDay().toInt()
        var j = i; var n = 0; var hit = -1
        while (j < rows.size) {
            val r = rows[j]
            if (b.t[r] > end) break
            val v = b.v[r]
            if (!v.isNaN()) {
                n++
                val past = if (s.below) v < th else v > th
                if (past && (hit < 0 || !first)) hit = b.t[r] - start
            }
            j++
        }
        val expected = p.daysIn(start..end)
        val whole = expected in 1 until Int.MAX_VALUE && n >= COVER * expected
        // A whole season with no such day: −1 (said apart as "none"); a part season: NaN.
        out += Step2(sy, if (!whole) Float.NaN else if (hit < 0) -1f else hit.toFloat(), n, expected)
        i = max(j, i + 1)
    }
    return out
}

/** Days from the start of a season beginning in [originMonth], as a date: "12 Oct". */
fun doyText(days: Float, originMonth: Int, locale: Locale = Locale.getDefault()): String {
    if (days.isNaN()) return "–"
    // A year without 29 February, so a day number means the same date every year (the 29th reads as 1 March).
    val d = LocalDate.of(if (originMonth == 1) 2023 else 2022, originMonth, 1).plusDays(kotlin.math.round(days).toLong())
    return "${d.dayOfMonth} ${d.month.getDisplayName(TextStyle.SHORT, locale)}"
}

// ── The answer ──

/** A straight line fitted over time: its slope per decade in kept units, and what it rests on. */
class Trend(val label: String, val perDecade: Float, val fit: Fit, val from: Float, val to: Float)

/** What one series of the answer is, beside the others: which place, which period. */
class Source(val place: Int, val period: Period, val label: String)

class Answer(
    val panel: PlotPanel?,
    val basis: List<PlotBasis>,
    /** Why something isn't drawn: a quantity a place lacks, a question that needs an hourly quantity. */
    val missing: List<String>,
    val trends: List<Trend>,
    /** Seasons with no such day at all (events), per source. */
    val none: List<Pair<String, Int>> = emptyList(),
    /** For dates (events): the month the y's days count from. */
    val origin: Int = 1,
)

private fun natural(m: Measure): Stat = if (m.additive) Stat.SUM else Stat.MEAN

/** The unit a panel's figures are read in when it is not the quantity's own. */
fun countUnit(q: Query): String = if (q.y.isHourly && !(q.across == Across.DAY_OF_YEAR)) "hours" else "days"

/**
 * ANSWER [q] for [places] over [period]. Pure. Every series is a place
 * (and, with [Query.periodB], a period) — coloured apart by the caller.
 */
fun runQuery(q0: Query, places: List<PlaceDays>, period: Period, locale: Locale = Locale.getDefault()): Answer {
    val q = q0.settled()
    val missing = ArrayList<String>()
    val basis = ArrayList<PlotBasis>()
    val trends = ArrayList<Trend>()
    val none = ArrayList<Pair<String, Int>>()
    val periods = listOfNotNull(period, q.periodB?.let { Period(it.first, it.last, period.months) })
    val sources = ArrayList<Source>()
    for (pi in places.indices) for ((k, p) in periods.withIndex()) {
        val label = listOfNotNull(
            places[pi].name.takeIf { places.size > 1 },
            if (periods.size > 1) (if (p.from != null && p.to != null && k == 0) "${p.from}–${p.to}" else "${p.fromYear}–${p.toYear}") else null,
        ).joinToString(" · ").ifEmpty { places[pi].name }
        sources += Source(pi, p, label)
    }
    if (q.across == Across.HOUR_OF_DAY && !q.y.isHourly) missing += "Through the day needs a quantity kept by the hour (the ones marked hourly)"
    if (q.across == Across.VARIABLE && q.x.isHourly != q.y.isHourly && q.grain == Grain.HOUR) missing += "A daily quantity has no hours to pair with"

    val origin = if (q.stat.isEvent) eventOrigin(q.stat, places.firstOrNull()?.south == true, q.y) else 1
    // the month a year begins in: a winter is whole, across New Year
    val turn = if (q.stat.isEvent) NO_TURN else turnOf(period.months, q.y.isSnow || (q.across == Across.VARIABLE && q.x.isSnow), places.firstOrNull()?.south == true)
    val order = monthOrder(period.months, turn)
    val yKind = when {
        q.stat.isEvent -> Kind.DOY
        q.stat.isCount && (q.across == Across.DAY_OF_YEAR || q.across == Across.HOUR_OF_DAY) -> Kind.PERCENT
        q.stat.isCount -> Kind.COUNT
        else -> q.y.kind
    }
    val series = ArrayList<PlotSeries>()
    val boxes = ArrayList<PlotBox>()
    var groups: List<String> = emptyList()
    var xKind = XKind.DATE
    var xValueKind: Kind? = null
    var xTitle = ""
    var binWidth = Float.NaN

    // Per source, the values the question is about.
    class Got(val src: Int, val b: Base, val rows: IntArray)
    val got = ArrayList<Got>()
    for ((si, s) in sources.withIndex()) {
        val pd = places[s.place]
        val b = pd.base(q.y)
        if (b == null) { missing += "${q.y.title} at ${pd.name}" + if (q.y.isHourly) " (hourly figures are fetched once chosen)" else ""; continue }
        val rows = rowsIn(b, s.period)
        got += Got(si, b, rows)
        val first = rows.firstOrNull()?.let { LocalDate.ofEpochDay(b.t[it].toLong()) }
        val last = rows.lastOrNull()?.let { LocalDate.ofEpochDay(b.t[it].toLong()) }
        basis += PlotBasis(s.label, rows.size / b.perDay, first, last, 0)
    }
    if (missing.isNotEmpty() && q.across == Across.HOUR_OF_DAY && !q.y.isHourly) return Answer(null, basis, missing, trends)

    fun leftOut(si: Int, n: Int) { val i = basis.indexOfFirst { it.place == sources[si].label }; if (i >= 0) basis[i] = basis[i].let { PlotBasis(it.place, it.days, it.first, it.last, it.leftOut + n) } }

    when (q.across) {
        Across.TIME -> {
            xKind = if (q.grain == Grain.YEAR || q.grain == Grain.DECADE) XKind.YEAR else XKind.DATE
            if (q.form == Form.BOXES) {
                // Each step as a box of its values (each summer's days, each year's).
                xKind = XKind.GROUP
                val keys = java.util.TreeSet<Int>()
                val per = got.map { g ->
                    val m = HashMap<Int, ArrayList<Float>>()
                    for (r in g.rows) { val v = g.b.v[r]; if (v.isNaN()) continue; val k = grainKey(g.b.t[r], g.b.year[r], g.b.month[r], q.grain, turn); m.getOrPut(k) { ArrayList() } += v }
                    m
                }
                for (m in per) keys += m.keys
                val ks = keys.toList()
                groups = ks.map { grainLabel(it, q.grain, locale, turn, places.first().at) }
                for ((gi, g) in got.withIndex()) for ((xi, k) in ks.withIndex()) {
                    val vs = per[gi][k] ?: continue
                    val days = sources[g.src].period.daysIn(grainSpan(k, q.grain, turn))
                    if (days == Int.MAX_VALUE || vs.size < COVER * days * g.b.perDay) { leftOut(g.src, 1); continue }
                    dist(vs)?.let { boxes += PlotBox(groups[xi], xi, g.src, q.y, it) }
                }
            } else for (g in got) {
                val st = if (q.stat.isEvent) events(g.b, g.rows, q.stat, q.threshold, places[sources[g.src].place].south, sources[g.src].period, q.y)
                else steps(g.b, g.rows, q.grain, q.stat, q.threshold, sources[g.src].period, turn)
                val kept = st.filter { !it.value.isNaN() && it.value >= 0f || !q.stat.isEvent && !it.value.isNaN() }
                leftOut(g.src, st.count { it.value.isNaN() && it.known > 0 })
                if (q.stat.isEvent) st.count { it.value == -1f }.takeIf { it > 0 }?.let { none += sources[g.src].label to it }
                val xs = FloatArray(kept.size) { stepX(kept[it].key, if (q.stat.isEvent) Grain.YEAR else q.grain) }
                val ys = FloatArray(kept.size) { kept[it].value }
                series += PlotSeries(sources[g.src].label, g.src, q.y, xs, ys, n = IntArray(kept.size) { kept[it].known })
                if (q.trend) fit(xs, ys)?.let { f ->
                    // Per decade: years on the axis ×10, days ×3652.5.
                    val perDecade = f.slope * if (xKind == XKind.YEAR) 10f else 3652.5f
                    trends += Trend(sources[g.src].label, perDecade, f, xs.minOrNull() ?: Float.NaN, xs.maxOrNull() ?: Float.NaN)
                }
            }
        }

        Across.DAY_OF_YEAR -> {
            xKind = XKind.SLOT
            for (g in got) series += throughYearByDay(g.b, g.rows, q, sources[g.src].label, g.src, order, turn)
            // Years laid over: the place's own values those years, whether or not inside the period.
            for (g in got.filter { sources[it.src].period == period }) for (y in q.highlight.sorted()) {
                val yr = rowsOfYear(g.b, y, period.months, turn)
                if (yr.isEmpty()) continue
                val line = dayValuesOfYear(g.b, yr, q, order, turn)
                series += PlotSeries(listOfNotNull(yearName(y, turn), sources[g.src].label.takeIf { places.size > 1 }).joinToString(" · "), g.src, q.y, FloatArray(line.size) { it.toFloat() }, line, year = y)
            }
        }

        Across.MONTH_OF_YEAR -> {
            xKind = if (q.form == Form.BOXES) XKind.GROUP else XKind.MONTH
            val nm = order.size
            groups = order.map { Month.of(it).getDisplayName(TextStyle.SHORT, locale) }
            val stat = if (q.stat.isEvent) natural(q.y) else q.stat
            for (g in got) {
                val st = steps(g.b, g.rows, Grain.MONTH, stat, q.threshold, sources[g.src].period)
                leftOut(g.src, st.count { it.value.isNaN() && it.known > 0 })
                val per = Array(12) { ArrayList<Float>() }
                for (x in st) if (!x.value.isNaN()) per[Math.floorMod(x.key, 12)] += x.value
                fun of(i: Int) = per[order[i] - 1]
                if (q.form == Form.BOXES) for (mo in 0 until nm) dist(of(mo))?.let { boxes += PlotBox(groups[mo], mo, g.src, q.y, it) }
                else {
                    val band = Array(QUANTILES.size) { FloatArray(nm) { Float.NaN } }
                    for (mo in 0 until nm) if (of(mo).isNotEmpty()) { val s = of(mo).toFloatArray().also { it.sort() }; for (k in QUANTILES.indices) band[k][mo] = quantile(s, QUANTILES[k]) }
                    series += PlotSeries(sources[g.src].label, g.src, q.y, FloatArray(nm) { (it + 1).toFloat() }, band[2], band = band.takeIf { q.form == Form.LINE }, n = IntArray(nm) { of(it).size })
                }
                // Years laid over: their own months.
                if (sources[g.src].period == period) for (y in q.highlight.sorted()) {
                    val yr = rowsOfYear(g.b, y, period.months, turn)
                    val ys = FloatArray(nm) { Float.NaN }
                    for (x in steps(g.b, yr, Grain.MONTH, stat, q.threshold, Period(y - 1, y, period.months))) order.indexOf(Math.floorMod(x.key, 12) + 1).let { if (it >= 0) ys[it] = x.value }
                    if (ys.any { !it.isNaN() }) series += PlotSeries(listOfNotNull(yearName(y, turn), sources[g.src].label.takeIf { places.size > 1 }).joinToString(" · "), g.src, q.y, FloatArray(nm) { (it + 1).toFloat() }, ys, year = y)
                }
            }
        }

        Across.HOUR_OF_DAY -> {
            xKind = if (q.form == Form.BOXES) XKind.GROUP else XKind.HOUR
            groups = (0 until 24).map { String.format(Locale.ROOT, "%02d", it) }
            for (g in got) {
                val per = Array(24) { ArrayList<Float>() }
                val hr = g.b.hour ?: continue
                for (r in g.rows) { val v = g.b.v[r]; if (!v.isNaN()) per[hr[r]] += v }
                if (q.form == Form.BOXES) { for (h in 0 until 24) dist(per[h])?.let { boxes += PlotBox(groups[h], h, g.src, q.y, it) } }
                else if (q.stat.isCount) {
                    val ys = FloatArray(24) { h -> if (per[h].isEmpty()) Float.NaN else 100f * per[h].count { if (q.stat == Stat.ABOVE) it > q.threshold else it < q.threshold } / per[h].size }
                    series += PlotSeries(sources[g.src].label, g.src, q.y, FloatArray(24) { it.toFloat() }, ys, n = IntArray(24) { per[it].size })
                } else {
                    val band = Array(QUANTILES.size) { FloatArray(24) { Float.NaN } }
                    val line = FloatArray(24) { Float.NaN }
                    for (h in 0 until 24) if (per[h].isNotEmpty()) {
                        val s = per[h].toFloatArray().also { it.sort() }
                        for (k in QUANTILES.indices) band[k][h] = quantile(s, QUANTILES[k])
                        line[h] = when (q.stat) { Stat.MEAN, Stat.SUM -> s.average().toFloat(); Stat.MIN -> s.first(); Stat.MAX -> s.last(); else -> band[2][h] }
                    }
                    series += PlotSeries(sources[g.src].label, g.src, q.y, FloatArray(24) { it.toFloat() }, line, band = band.takeIf { q.stat == Stat.MEAN || q.stat == Stat.MEDIAN || q.stat == Stat.SUM }, n = IntArray(24) { per[it].size })
                }
            }
        }

        Across.VARIABLE -> {
            xKind = XKind.VALUE
            xValueKind = q.x.kind
            xTitle = if (q.x == Measure.MEAN) q.x.short else "${natural(q.x).short} ${q.x.short.lowercase()}"
            for (g in got) {
                val pd = places[sources[g.src].place]
                val bx = pd.base(q.x)
                if (bx == null) { missing += "${q.x.title} at ${pd.name}"; continue }
                val p = sources[g.src].period
                val grain = if (q.stat.isEvent) Grain.YEAR else q.grain
                val xs = steps(bx, rowsIn(bx, p), grain, natural(q.x), 0f, p, turn).associateBy { it.key }
                val ys = if (q.stat.isEvent) events(g.b, g.rows, q.stat, q.threshold, pd.south, p, q.y) else steps(g.b, g.rows, grain, q.stat, q.threshold, p, turn)
                val pts = ys.mapNotNull { s -> xs[s.key]?.let { x -> if (x.value.isNaN() || s.value.isNaN() || (q.stat.isEvent && s.value < 0f)) null else x.value to s.value } }
                series += PlotSeries(sources[g.src].label, g.src, q.y, FloatArray(pts.size) { pts[it].first }, FloatArray(pts.size) { pts[it].second })
            }
        }

        Across.VALUES -> {
            xKind = XKind.VALUE
            xValueKind = yKind
            xTitle = q.y.short
            val vals = got.map { g ->
                val p = sources[g.src].period
                val st = if (q.stat.isEvent) events(g.b, g.rows, q.stat, q.threshold, places[sources[g.src].place].south, p, q.y).filter { it.value >= 0f }
                else if (q.grain == Grain.DAY && !q.y.isHourly) null else steps(g.b, g.rows, q.grain, q.stat, q.threshold, p, turn)
                if (st != null) st.mapNotNull { it.value.takeIf { v -> !v.isNaN() } }.toFloatArray()
                else FloatArray(g.rows.size) { g.b.v[g.rows[it]] }.filter { !it.isNaN() }.toFloatArray()
            }
            var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
            for (a in vals) for (v in a) { lo = min(lo, v); hi = max(hi, v) }
            if (lo <= hi) {
                binWidth = binWidthFor(lo, hi, yKind)
                val b0 = floor(lo / binWidth) * binWidth
                val nb = max(1, ceil((hi - b0) / binWidth + 1e-4f).toInt())
                val share = got.size > 1
                for ((gi, g) in got.withIndex()) {
                    val counts = IntArray(nb)
                    for (v in vals[gi]) counts[((v - b0) / binWidth).toInt().coerceIn(0, nb - 1)]++
                    val total = vals[gi].size.coerceAtLeast(1)
                    series += PlotSeries(sources[g.src].label, g.src, q.y, FloatArray(nb) { b0 + (it + 0.5f) * binWidth },
                        FloatArray(nb) { if (share) 100f * counts[it] / total else counts[it].toFloat() }, n = counts)
                }
            }
        }
    }
    val panelKind = when (q.across) {
        Across.VALUES -> if (got.size > 1) Kind.PERCENT else Kind.COUNT
        else -> yKind
    }
    val panel = if (series.isEmpty() && boxes.isEmpty()) null else PlotPanel(
        panelKind, xKind, series, boxes, groups, xValueKind = xValueKind, xTitle = xTitle, form = q.form, binWidth = binWidth,
        origin = origin, unit = when {
            q.across == Across.VALUES -> if (got.size > 1) "% of ${valuesNoun(q)}" else valuesNoun(q)
            panelKind == Kind.COUNT -> countUnit(q)
            panelKind == Kind.PERCENT && q.stat.isCount -> "% of ${if (q.y.isHourly && q.across == Across.HOUR_OF_DAY) "hours" else "days"}"
            else -> null
        },
        boxLabels = sources.map { it.label }, months = order, turn = turn, lat = places.firstOrNull()?.at ?: Double.NaN,
    )
    return Answer(panel, basis, missing.distinct(), trends, none, origin)
}

/** What a histogram counts. */
private fun valuesNoun(q: Query): String = when {
    q.stat.isEvent -> "years"
    q.grain == Grain.DAY && !q.y.isHourly -> "days"
    else -> q.grain.title.lowercase() + "s"
}

/** A round bin width giving about 24 bins over [lo]..[hi]; whole days for counts and dates. */
fun binWidthFor(lo: Float, hi: Float, kind: Kind): Float {
    val span = max(hi - lo, 1e-3f)
    val raw = span / 24f
    val p = Math.pow(10.0, floor(kotlin.math.log10(raw.toDouble()))).toFloat()
    val w = listOf(1f, 2f, 2.5f, 5f, 10f).map { it * p }.first { it >= raw }
    return if (kind == Kind.COUNT || kind == Kind.DOY) max(1f, kotlin.math.round(w)) else w
}

/** The rows of the year [y] (the one of its January, where the year begins before it), in [months]. */
private fun rowsOfYear(b: Base, y: Int, months: Set<Int>, turn: Int): IntArray =
    rowsIn(b, Period(y - 1, y, months)).filter { (if (b.month[it] >= turn) b.year[it] + 1 else b.year[it]) == y }.toIntArray()

/** Per year, a value per day from the slot [s0] the year begins at (hourly quantities first made daily: means, or totals). */
private fun dailyBySlot(b: Base, rows: IntArray, q: Query, s0: Int, turn: Int): Map<Int, FloatArray> {
    val perYear = LinkedHashMap<Int, FloatArray>()
    fun put(r: Int, v: Float) { perYear.getOrPut(if (b.month[r] >= turn) b.year[r] + 1 else b.year[r]) { FloatArray(SLOTS) { Float.NaN } }[(b.slot[r] - s0 + SLOTS) % SLOTS] = v }
    if (b.perDay == 1) {
        for (r in rows) put(r, b.v[r])
        return perYear
    }
    // Hours to days: at least 20 of the 24 known.
    var i = 0
    while (i < rows.size) {
        val day = b.t[rows[i]]
        var j = i; var n = 0; var sum = 0.0
        while (j < rows.size && b.t[rows[j]] == day) { val v = b.v[rows[j]]; if (!v.isNaN()) { n++; sum += v }; j++ }
        if (n >= 20) put(rows[i], if (q.y.additive) (sum * 24 / n).toFloat() else (sum / n).toFloat())
        i = j
    }
    return perYear
}

/** A year's own line through the year: its values, or for totals its running total since the first day drawn. */
private fun dayValuesOfYear(b: Base, rows: IntArray, q: Query, order: List<Int>, turn: Int): FloatArray {
    val len = orderDays(order)
    val row = dailyBySlot(b, rows, q, slotOf(order.first(), 1), turn).values.firstOrNull() ?: return FloatArray(len) { Float.NaN }
    if (q.stat != Stat.SUM) return row.copyOf(len)
    var run = 0.0
    return FloatArray(len) { k -> if (row[k].isNaN()) Float.NaN else { run += row[k]; run.toFloat() } }
}

/** "Through the year by day": per date, across the years — the spread (a week either side), the record, the running total, or the chance of a day past the threshold. */
private fun throughYearByDay(b: Base, rows: IntArray, q: Query, label: String, src: Int, order: List<Int>, turn: Int, half: Int = 7): List<PlotSeries> {
    val s0 = slotOf(order.first(), 1); val len = orderDays(order); val leap = (59 - s0 + SLOTS) % SLOTS
    val perYear = dailyBySlot(b, rows, q, s0, turn)
    fun cut(s: PlotSeries) = if (len == SLOTS) s else PlotSeries(s.label, s.place, s.measure, s.xs.copyOf(len), s.ys.copyOf(len), s.band?.let { b5 -> Array(b5.size) { b5[it].copyOf(len) } }, s.n?.copyOf(len), s.year)
    val xs = FloatArray(SLOTS) { it.toFloat() }
    val n = IntArray(SLOTS)
    if (q.stat == Stat.SUM) {
        // Running totals from the first day drawn, per year; their spread per date.
        val runs = perYear.values.map { row -> var run = 0.0; var gaps = 0; FloatArray(SLOTS) { k -> if (row[k].isNaN()) { if (k != leap) gaps++ ; Float.NaN } else { run += row[k]; if (gaps > 0) Float.NaN else run.toFloat() } } }
        val band = Array(QUANTILES.size) { FloatArray(SLOTS) { Float.NaN } }
        val pool = FloatArray(runs.size)
        for (k in 0 until SLOTS) {
            var c = 0
            for (r in runs) if (!r[k].isNaN()) pool[c++] = r[k]
            n[k] = c
            if (c == 0) continue
            val s = pool.copyOf(c).also { it.sort() }
            for (qi in QUANTILES.indices) band[qi][k] = quantile(s, QUANTILES[qi])
        }
        return listOf(cut(PlotSeries(label, src, q.y, xs, band[2], band = band, n = n)))
    }
    val rowsArr = perYear.values.toList()
    val pool = FloatArray(rowsArr.size * (2 * half + 1))
    val line = FloatArray(SLOTS) { Float.NaN }
    val band = Array(QUANTILES.size) { FloatArray(SLOTS) { Float.NaN } }
    for (k in 0 until SLOTS) {
        var c = 0
        for (row in rowsArr) for (o in -half..half) { val v = row[(k + o + SLOTS) % SLOTS]; if (!v.isNaN()) pool[c++] = v }
        n[k] = c
        if (c == 0) continue
        when {
            q.stat.isCount -> { var hit = 0; for (i in 0 until c) if (if (q.stat == Stat.ABOVE) pool[i] > q.threshold else pool[i] < q.threshold) hit++; line[k] = 100f * hit / c }
            q.stat == Stat.MIN -> { var m = Float.MAX_VALUE; for (i in 0 until c) m = min(m, pool[i]); line[k] = m }
            q.stat == Stat.MAX -> { var m = -Float.MAX_VALUE; for (i in 0 until c) m = max(m, pool[i]); line[k] = m }
            else -> {
                java.util.Arrays.sort(pool, 0, c)
                val s = pool.copyOf(c)
                for (qi in QUANTILES.indices) band[qi][k] = quantile(s, QUANTILES[qi])
                line[k] = if (q.stat == Stat.MEAN) s.average().toFloat() else band[2][k]
            }
        }
    }
    val banded = !(q.stat.isCount || q.stat == Stat.MIN || q.stat == Stat.MAX)
    return listOf(cut(PlotSeries(label, src, q.y, xs, line, band = band.takeIf { banded }, n = n)))
}

// ── Drawing many points: never more than the screen has columns ──

/**
 * A line of many points made fit for [columns] pixel columns between [x0]
 * and [x1]: per column the first, lowest, highest and last point, in order
 * — so every peak and trough still shows (an average would hide them) and a
 * thirty-year daily line is ~4 points a column, not 30 per pixel. NaN gaps
 * are kept as breaks. Returns (xs, ys).
 */
fun decimate(xs: FloatArray, ys: FloatArray, x0: Float, x1: Float, columns: Int): Pair<FloatArray, FloatArray> {
    if (xs.size <= columns * 4 || columns <= 0 || x1 <= x0) return xs to ys
    val ox = FloatArray(columns * 4 + 2 * columns); val oy = FloatArray(ox.size)
    var n = 0
    val w = (x1 - x0) / columns
    var i = 0
    while (i < xs.size) {
        if (ys[i].isNaN()) {
            if (n > 0 && !oy[n - 1].isNaN()) { ensure(ox, oy, n); ox[n] = xs[i]; oy[n] = Float.NaN; n++ }
            i++; continue
        }
        val col = ((xs[i] - x0) / w).toInt()
        var lo = i; var hi = i; var last = i
        var j = i + 1
        while (j < xs.size && !ys[j].isNaN() && ((xs[j] - x0) / w).toInt() == col) {
            if (ys[j] < ys[lo]) lo = j
            if (ys[j] > ys[hi]) hi = j
            last = j; j++
        }
        val picks = sortedSetOf(i, lo, hi, last)
        for (k in picks) { if (n >= ox.size) break; ox[n] = xs[k]; oy[n] = ys[k]; n++ }
        i = j
    }
    return ox.copyOf(n) to oy.copyOf(n)
}

private fun ensure(ox: FloatArray, oy: FloatArray, n: Int) { check(n < ox.size && n < oy.size) }

// ── Keeping the exploration ──

/** The whole exploration: which places, which days, what is asked. */
data class Exploration(
    val places: List<Place> = emptyList(),
    val period: Period? = null,
    val query: Query = Query(),
) {
    fun toJson(): String = JSONObject().apply {
        put("places", JSONArray().also { a -> places.forEach { a.put(placeJson(it)) } })
        period?.let { p ->
            put("period", JSONObject().put("fromYear", p.fromYear).put("toYear", p.toYear).put("months", JSONArray(p.months.sorted()))
                .put("from", p.from?.toString() ?: "").put("to", p.to?.toString() ?: ""))
        }
        put("v", 2)
        put("y", query.y.id); put("stat", query.stat.name); put("th", query.threshold.toDouble()); put("across", query.across.name)
        put("grain", query.grain.name); put("x", query.x.id); put("form", query.form.name); put("trend", query.trend)
        query.periodB?.let { put("bFrom", it.first); put("bTo", it.last) }
        put("highlight", JSONArray(query.highlight.sorted()))
    }.toString()

    companion object {
        /** Reads a kept exploration; anything unreadable falls back to the plain default, never a crash. An older (v1) one keeps its places and days. */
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
                val d = Query()
                val highlight = o.optJSONArray("highlight")?.let { a -> (0 until a.length()).map { a.getInt(it) }.toSet() }.orEmpty()
                val q = if (o.optInt("v", 1) < 2) d.copy(highlight = highlight) else Query(
                    Measure.of(o.optString("y")) ?: d.y, pick(Stat.entries.toTypedArray(), "stat", d.stat), o.optDouble("th", 0.0).toFloat(),
                    pick(Across.entries.toTypedArray(), "across", d.across), pick(Grain.entries.toTypedArray(), "grain", d.grain),
                    Measure.of(o.optString("x")) ?: d.x, pick(Form.entries.toTypedArray(), "form", d.form),
                    if (o.has("bFrom") && o.has("bTo")) o.getInt("bFrom")..o.getInt("bTo") else null, highlight, o.optBoolean("trend", true),
                )
                Exploration(ps, period, q)
            }.getOrDefault(Exploration())
        }
    }
}

// ── Starting questions ──

/** A starting question, one tap: what it asks, and the period it looks at. */
class Preset(val id: String, val title: String, val about: String, val query: Query, val period: (Int, Int, Boolean) -> Period)

/**
 * THE STARTING QUESTIONS (Jim: "try to imagine a user who's interested in
 * exploring"). [period] gets (first archive year, last whole year, south).
 */
val PRESETS: List<Preset> = listOf(
    Preset("warmer", "Getting warmer?", "Each year's mean temperature since 1940, with the straight line that fits best and its slope per decade.",
        Query(Measure.MEAN, Stat.MEAN, across = Across.TIME, grain = Grain.YEAR, form = Form.POINTS, trend = true)) { a, z, _ -> Period(a, z) },
    Preset("summers", "Every summer since 1940", "Each summer's daily highs as a box (middle half, nine in ten, median), this summer among all of them.",
        Query(Measure.HIGH, Stat.MEAN, across = Across.TIME, grain = Grain.YEAR, form = Form.BOXES, trend = false)) { a, z, south -> Period(a, z, if (south) setOf(12, 1, 2) else setOf(6, 7, 8)) },
    Preset("hot", "Days over 30°", "How many days each year reached over 30 °C, with the trend.",
        Query(Measure.HIGH, Stat.ABOVE, 30f, Across.TIME, Grain.YEAR, form = Form.BARS, trend = true)) { a, z, _ -> Period(a, z) },
    Preset("frost", "First frost", "The date of the first night below 0 °C after midsummer, each year, and whether it is coming later.",
        Query(Measure.LOW, Stat.FIRST_BELOW, 0f, Across.TIME, Grain.YEAR, form = Form.POINTS, trend = true)) { a, z, _ -> Period(a, z) },
    Preset("lastfrost", "Last frost", "The date of the last night below 0 °C before midsummer, each year.",
        Query(Measure.LOW, Stat.LAST_BELOW, 0f, Across.TIME, Grain.YEAR, form = Form.POINTS, trend = true)) { a, z, _ -> Period(a, z) },
    Preset("thenNow", "Hot days then and now", "How often each daily high came, 1951–1980 beside the last thirty years.",
        Query(Measure.HIGH, Stat.MEAN, across = Across.VALUES, grain = Grain.DAY, form = Form.BARS, periodB = 1951..1980)) { _, z, _ -> Period(z - 29, z) },
    Preset("rainTemp", "Rain against warmth", "Each month: its total precipitation against its mean temperature, with the fitted line and r.",
        Query(Measure.RAIN, Stat.SUM, across = Across.VARIABLE, grain = Grain.MONTH, x = Measure.MEAN, form = Form.POINTS)) { _, z, _ -> Period(z - 29, z) },
    Preset("year", "This year against the usual", "Each date's daily high over thirty years (the spread), this year drawn over it.",
        Query(Measure.HIGH, Stat.MEAN, across = Across.DAY_OF_YEAR, form = Form.LINE)) { _, z, _ -> Period(z - 29, z) },
    Preset("wet", "Wet months", "Each month's total precipitation over thirty years, as boxes.",
        Query(Measure.RAIN, Stat.SUM, across = Across.MONTH_OF_YEAR, form = Form.BOXES)) { _, z, _ -> Period(z - 29, z) },
    Preset("dayHours", "A day's hours", "Temperature by the hour of the day over the last ten years: the spread, hour by hour.",
        Query(Measure.TEMP_H, Stat.MEAN, across = Across.HOUR_OF_DAY, form = Form.LINE)) { _, z, _ -> Period(z - 9, z) },
    Preset("frostChance", "Chance of frost by date", "For each date, the share of days with a low under 0 °C over thirty years.",
        Query(Measure.LOW, Stat.BELOW, 0f, Across.DAY_OF_YEAR, form = Form.LINE)) { _, z, _ -> Period(z - 29, z) },
    // ── What a city's climate section is read for (Jim, 2026-12-20), beside the questions above ──
    Preset("hottest", "The hottest day of each year", "Each year's highest temperature since 1940, with the trend.",
        Query(Measure.HIGH, Stat.MAX, across = Across.TIME, grain = Grain.YEAR, form = Form.POINTS, trend = true)) { a, z, _ -> Period(a, z) },
    Preset("coldest", "The coldest night of each year", "Each year's lowest temperature since 1940, with the trend.",
        Query(Measure.LOW, Stat.MIN, across = Across.TIME, grain = Grain.YEAR, form = Form.POINTS, trend = true)) { a, z, _ -> Period(a, z) },
    Preset("monthsWarm", "How warm each month is", "Each month's daily highs over thirty years, as boxes: the middle half, nine in ten, the extremes.",
        Query(Measure.HIGH, Stat.MEAN, across = Across.MONTH_OF_YEAR, form = Form.BOXES)) { _, z, _ -> Period(z - 29, z) },
    Preset("tropical", "Nights that stay above 20°", "How many nights each year never fell to 20 °C, with the trend.",
        Query(Measure.LOW, Stat.ABOVE, 20f, Across.TIME, Grain.YEAR, form = Form.BARS, trend = true)) { a, z, _ -> Period(a, z) },
    Preset("frostDays", "Nights of frost", "How many nights each year fell below 0 °C, with the trend.",
        Query(Measure.LOW, Stat.BELOW, 0f, Across.TIME, Grain.YEAR, form = Form.BARS, trend = true)) { a, z, _ -> Period(a, z) },
    Preset("rainYears", "Wet years and dry years", "Each year's precipitation added up since 1940, with the trend.",
        Query(Measure.RAIN, Stat.SUM, across = Across.TIME, grain = Grain.YEAR, form = Form.BARS, trend = true)) { a, z, _ -> Period(a, z) },
    Preset("rainChance", "Chance of rain by date", "For each date, the share of days with over 1 mm over thirty years.",
        Query(Measure.RAIN, Stat.ABOVE, 1f, Across.DAY_OF_YEAR, form = Form.LINE)) { _, z, _ -> Period(z - 29, z) },
    Preset("wettest", "The wettest day of each year", "The most precipitation in one day, each year since 1940.",
        Query(Measure.RAIN, Stat.MAX, across = Across.TIME, grain = Grain.YEAR, form = Form.POINTS, trend = true)) { a, z, _ -> Period(a, z) },
    // ── Snow, asked every way rain is (Jim, 2027-01-01: "if I want same data for snow impossible"). Its year runs from midsummer, so a winter is one. ──
    Preset("snowMonths", "Snowy months", "Each month's snowfall over thirty years, as boxes.",
        Query(Measure.SNOW, Stat.SUM, across = Across.MONTH_OF_YEAR, form = Form.BOXES)) { _, z, _ -> Period(z - 29, z) },
    Preset("snowChance", "Chance of snow by date", "For each date, the share of days with any fresh snow over thirty years.",
        Query(Measure.SNOW, Stat.ABOVE, 0f, Across.DAY_OF_YEAR, form = Form.LINE)) { _, z, _ -> Period(z - 29, z) },
    Preset("snowDays", "Days with snow each winter", "How many days of each winter had fresh snow since 1940, with the trend.",
        Query(Measure.SNOW, Stat.ABOVE, 0f, Across.TIME, Grain.YEAR, form = Form.BARS, trend = true)) { a, z, _ -> Period(a, z) },
    Preset("snowiest", "The snowiest day of each winter", "The most fresh snow in one day, each winter since 1940.",
        Query(Measure.SNOW, Stat.MAX, across = Across.TIME, grain = Grain.YEAR, form = Form.POINTS, trend = true)) { a, z, _ -> Period(a, z) },
    Preset("firstSnow", "First snow", "The date of the first fresh snow after midsummer, each winter, and whether it is coming later.",
        Query(Measure.SNOW, Stat.FIRST_ABOVE, 0f, Across.TIME, Grain.YEAR, form = Form.POINTS, trend = true)) { a, z, _ -> Period(a, z) },
    Preset("lastSnow", "Last snow", "The date of the last fresh snow before midsummer, each winter.",
        Query(Measure.SNOW, Stat.LAST_ABOVE, 0f, Across.TIME, Grain.YEAR, form = Form.POINTS, trend = true)) { a, z, _ -> Period(a, z) },
    Preset("snowTemp", "Snow against cold", "Each cold month (November to March; May to September in the south): its snowfall against its mean temperature, with the fitted line and r.",
        Query(Measure.SNOW, Stat.SUM, across = Across.VARIABLE, grain = Grain.MONTH, x = Measure.MEAN, form = Form.POINTS)) { _, z, south -> Period(z - 29, z, if (south) setOf(5, 6, 7, 8, 9) else setOf(11, 12, 1, 2, 3)) },
    Preset("snowYears", "How much snow each winter", "Each winter's snowfall added up since 1940, with the trend.",
        Query(Measure.SNOW, Stat.SUM, across = Across.TIME, grain = Grain.YEAR, form = Form.BARS, trend = true)) { a, z, _ -> Period(a, z) },
    Preset("sunMonths", "Sunny months", "Each month's hours of sunshine over thirty years, as boxes.",
        Query(Measure.SUN, Stat.SUM, across = Across.MONTH_OF_YEAR, form = Form.BOXES)) { _, z, _ -> Period(z - 29, z) },
    Preset("cloudMonths", "Cloudy months", "Each month's cloud cover by the hour, over the last ten years.",
        Query(Measure.CLOUD, Stat.MEAN, across = Across.MONTH_OF_YEAR, form = Form.BOXES)) { _, z, _ -> Period(z - 9, z) },
    Preset("humidMonths", "How humid each month is", "Relative humidity by the hour over the last ten years, month by month.",
        Query(Measure.HUMID, Stat.MEAN, across = Across.MONTH_OF_YEAR, form = Form.BOXES)) { _, z, _ -> Period(z - 9, z) },
    Preset("muggy", "Muggy or dry", "The dew point month by month over the last ten years: from about 16 °C the air feels close.",
        Query(Measure.DEW, Stat.MEAN, across = Across.MONTH_OF_YEAR, form = Form.BOXES)) { _, z, _ -> Period(z - 9, z) },
    Preset("windMonths", "Windy months", "Each day's strongest gust over thirty years, month by month, as boxes.",
        Query(Measure.GUST, Stat.MEAN, across = Across.MONTH_OF_YEAR, form = Form.BOXES)) { _, z, _ -> Period(z - 29, z) },
    Preset("storms", "The strongest gust of each year", "Each year's highest gust since 1940, with the trend.",
        Query(Measure.GUST, Stat.MAX, across = Across.TIME, grain = Grain.YEAR, form = Form.POINTS, trend = true)) { a, z, _ -> Period(a, z) },
)

/** A subject of the start page: its questions, in the order shown. */
class Topic(val id: String, val title: String, val about: String, ids: List<String>) {
    val presets: List<Preset> = ids.map { i -> PRESETS.first { it.id == i } }
}

/**
 * WHAT PEOPLE WANT TO KNOW OF A PLACE'S CLIMATE, by subject, after the parts
 * of a Wikipedia climate section (temperature, precipitation, sunshine,
 * humidity, wind, frost and snow, change over time). Every preset is in one.
 */
val TOPICS: List<Topic> = listOf(
    Topic("warmth", "Warmth and cold", "How hot, how cold, and when", listOf("monthsWarm", "year", "hottest", "coldest", "hot", "tropical", "dayHours")),
    Topic("rain", "Rain", "How much, how often, which months", listOf("wet", "rainChance", "rainYears", "wettest", "rainTemp")),
    Topic("snow", "Snow", "How much, how often, which months", listOf("snowMonths", "snowChance", "snowYears", "snowDays", "snowiest", "firstSnow", "lastSnow", "snowTemp")),
    Topic("sky", "Sun, cloud and humidity", "Bright or grey, dry or close", listOf("sunMonths", "cloudMonths", "humidMonths", "muggy")),
    Topic("frost", "Frost", "First and last frost, how many nights", listOf("frost", "lastfrost", "frostChance", "frostDays")),
    Topic("wind", "Wind", "Windy months, the strongest gusts", listOf("windMonths", "storms")),
    Topic("change", "Is it changing?", "Since 1940, with the trend and how well it fits", listOf("warmer", "summers", "thenNow")),
)

/** The subject a question belongs to. */
fun topicOf(p: Preset): Topic? = TOPICS.firstOrNull { t -> t.presets.any { it.id == p.id } }
