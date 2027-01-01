package com.eumeter.euweather

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.eumeter.euweather.core.withYearEnd
import com.eumeter.euweather.core.yearEndGap
import com.eumeter.euweather.core.yearEndDue
import com.eumeter.euweather.core.unitAfter
import com.eumeter.euweather.core.ARCHIVE_FIRST
import com.eumeter.euweather.core.ALL_DAILY
import com.eumeter.euweather.core.Across
import com.eumeter.euweather.core.Answer
import com.eumeter.euweather.core.DayTable
import com.eumeter.euweather.core.EXTRA_DAILY
import com.eumeter.euweather.core.Exploration
import com.eumeter.euweather.core.Form
import com.eumeter.euweather.core.GraphColors
import com.eumeter.euweather.core.Grain
import com.eumeter.euweather.core.HourTable
import com.eumeter.euweather.core.Kind
import com.eumeter.euweather.core.Measure
import com.eumeter.euweather.core.OpenMeteo
import com.eumeter.euweather.core.PRESETS
import com.eumeter.euweather.core.Period
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.PlaceDays
import com.eumeter.euweather.core.PlotCanvas
import com.eumeter.euweather.core.PlotPanel
import com.eumeter.euweather.core.PlotSeries
import com.eumeter.euweather.core.Preset
import com.eumeter.euweather.core.QUANTILES
import com.eumeter.euweather.core.Query
import com.eumeter.euweather.core.RainUnit
import com.eumeter.euweather.core.Season
import com.eumeter.euweather.core.Stat
import com.eumeter.euweather.core.TableCell
import com.eumeter.euweather.core.TableCol
import com.eumeter.euweather.core.TempUnit
import com.eumeter.euweather.core.Units
import com.eumeter.euweather.core.VisitStats
import com.eumeter.euweather.core.Window
import com.eumeter.euweather.core.XKind
import com.eumeter.euweather.core.visitStats
import com.eumeter.euweather.core.NO_TURN
import com.eumeter.euweather.core.monthOrder
import com.eumeter.euweather.core.seasonMonths
import com.eumeter.euweather.core.seasonName
import com.eumeter.euweather.core.turnOf
import com.eumeter.euweather.core.with
import com.eumeter.euweather.core.yearName
import com.eumeter.euweather.core.archiveHourlyUrl
import com.eumeter.euweather.core.archiveUrl
import com.eumeter.euweather.core.archiveUrlWith
import com.eumeter.euweather.core.daysIn
import com.eumeter.euweather.core.doyText
import com.eumeter.euweather.core.fit
import com.eumeter.euweather.core.forms
import com.eumeter.euweather.core.grains
import com.eumeter.euweather.core.mergeDays
import com.eumeter.euweather.core.nearestIndex
import com.eumeter.euweather.core.nearestPoint
import com.eumeter.euweather.core.parseDayTable
import com.eumeter.euweather.core.parseHourTable
import com.eumeter.euweather.core.runQuery
import com.eumeter.euweather.core.say
import com.eumeter.euweather.core.settled
import com.eumeter.euweather.core.show
import com.eumeter.euweather.core.stats
import com.eumeter.euweather.core.unitOf
import androidx.compose.material.icons.outlined.Close
import com.eumeter.look.EuLabel
import com.eumeter.look.EuNavRow
import com.eumeter.look.EuSwitchRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.Month
import java.time.ZoneId
import java.time.format.TextStyle as DateTextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * EXPLORE — the past of any places, asked any way (redesigned 2026-11-21;
 * Jim: "please, try to imagine a user who's interested in exploring").
 *
 * It begins at [ExploreStart]: where, and what, by subject (since
 * 2026-12-20). A question asked is drawn here, in words, with every figure
 * under it, the subject's other questions a tap away and "All questions"
 * (and Back) the way back to the start. Depth is in folds: ASK IT DIFFERENTLY
 * (what is up, which figure, what is across — time at any step, the day of
 * the year, the month, the hour of the day, another quantity, how often —
 * and how it is drawn), WHICH DAYS, BESIDE IT (another period, years laid
 * over; other places are the chips at the top), then the FIGURES and EVERY
 * DAY as tables and the SOURCE. The engine is core/Query.kt.
 *
 * Data: Open-Meteo's archive (ERA5 reanalysis) — the endpoint Climate uses,
 * its kept thirty years reused. More columns, older years, and the hours of
 * the last ten years are each ONE more request per place, made when first
 * needed, then kept: the past does not change. Nothing is fetched on a peek;
 * every answer is worked out off the main thread.
 */

/** A place's past as loaded: its rows (and hours, once asked for), and the requests they came from. */
internal class Loaded(val table: DayTable, val sources: List<Triple<String, String, Long>>, val problems: List<String>, val hours: HourTable? = null)

/** What is loaded for each place this session (thirty years are not parsed again on every return). */
private val loadedDays = HashMap<String, Loaded>()

/** How many whole years of hours are asked for (one request per place, ~90,000 rows). */
internal const val HOUR_YEARS = 10

/** The places whose last days of a year were asked for, by the day: an ask that failed is not made again the same day. */
private val yearEndsTried: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

/**
 * Thirty years of [place] kept in the first week of January lack the end of December (core/YearEnd.kt): asked for once
 * more, those days alone, and written into the kept file (into the two of a place kept from before snow came with the
 * rest, by the one request). Nothing is said when it fails: the years stand as they were. True when the days are still
 * to be asked for, because this look may not [fetch].
 */
internal suspend fun askForYearEnd(store: Store, place: Place, today: LocalDate, fetch: Boolean): Boolean {
    if (!yearEndDue(today)) return false
    val last = today.year - 1; val tried = "${place.key}|$today"
    if (tried in yearEndsTried) return false
    val gaps = listOf("climate", "climx").map { "${it}_${today.year - CLIMATE_YEARS}_$last" }.mapNotNull { kind ->
        val json = withContext(Dispatchers.IO) { store.readKept(place, kind) }?.first ?: return@mapNotNull null
        withContext(Dispatchers.Default) { yearEndGap(json, last) }?.let { Triple(kind, json, it) }
    }
    if (gaps.isEmpty()) return false
    if (!fetch) return true
    if (!yearEndsTried.add(tried)) return false
    try {
        val later = withContext(Dispatchers.IO) { OpenMeteo.get(archiveUrl(place, gaps.minOf { it.third }, LocalDate.of(last, 12, 31))) }
        val whole = withContext(Dispatchers.Default) { gaps.map { (kind, json, _) -> kind to withYearEnd(json, later) } }
        withContext(Dispatchers.IO) { for ((kind, json) in whole) store.keepAs(place, kind, json) }
    } catch (e: CancellationException) { yearEndsTried.remove(tried); throw e } catch (e: Exception) { /* another day, when the place is opened */ }
    return false
}

/**
 * One place's rows: the kept thirty years (Climate's file), this year so
 * far (Climate's too), and — when [older] / [hourly] — the years from 1940, the
 * last ten years by the hour. Every daily column comes in the one request; only a file kept from before that
 * (high, low and precipitation) lacks some, and [extras] asks for those, once. A part not
 * kept is fetched only when [fetch]; each kept for good, this year's renewed
 * after three days, and the last days of the year before asked for once more
 * where the archive did not have them yet ([askForYearEnd]).
 */
internal suspend fun loadDays(store: Store, place: Place, today: LocalDate, extras: Boolean, older: Boolean, fetch: Boolean, hourly: Boolean = false, why: ((String) -> Unit)? = null): Loaded? {
    val memo = "${place.key}|$extras|$older|$hourly|$today"
    loadedDays[memo]?.let { return it }
    val year = today.year
    val first = year - CLIMATE_YEARS
    val sources = ArrayList<Triple<String, String, Long>>()
    val problems = ArrayList<String>()
    suspend fun <T> part(what: String, kind: String, url: String, staleMs: Long?, parse: (String) -> T): T? {
        val kept = withContext(Dispatchers.IO) { store.readKept(place, kind) }
        val had = kept?.let { k -> withContext(Dispatchers.Default) { runCatching { parse(k.first) }.getOrNull() } }
        val fresh = had != null && (staleMs == null || System.currentTimeMillis() - kept.second < staleMs)
        if (fresh || !fetch) { if (had != null) sources += Triple(what, url, kept.second); return had }
        return try {
            val json = withContext(Dispatchers.IO) { OpenMeteo.get(url) }
            val got = withContext(Dispatchers.Default) { parse(json) }
            withContext(Dispatchers.IO) { store.keepAs(place, kind, json) }
            sources += Triple(what, url, System.currentTimeMillis())
            got
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            problems += "$what couldn't be fetched (${OpenMeteo.whyFailed(e)})"
            if (had != null) sources += Triple(what, url, kept.second)
            had
        }
    }
    val end = today.minusDays(6)
    val thisYear = end.year == year
    // What a kept file lacks is asked for (once, when it is wanted) or read from where it was kept.
    suspend fun rest(t: DayTable?, what: String, kind: String, from: LocalDate, to: LocalDate, staleMs: Long?): DayTable? = when {
        t == null || t.has(Measure.SNOW) -> null
        extras -> part(what, kind, archiveUrlWith(place, from, to, EXTRA_DAILY), staleMs, ::parseDayTable)
        else -> withContext(Dispatchers.IO) { store.readKept(place, kind) }?.let { k -> withContext(Dispatchers.Default) { runCatching { parseDayTable(k.first) }.getOrNull() }?.also { sources += Triple(what, archiveUrlWith(place, from, to, EXTRA_DAILY), k.second) } }
    }
    // the map only looks: what it finds without the year's last days is not remembered, or the page would never ask
    val yearEndOpen = askForYearEnd(store, place, today, fetch)
    val base = part("$first–${year - 1}: every daily column", "climate_${first}_${year - 1}", archiveUrl(place, LocalDate.of(first, 1, 1), LocalDate.of(year - 1, 12, 31)), null, ::parseDayTable)
            // (nothing kept and nothing fetched: the caller is told why, in the words of OpenMeteo.whyFailed)
            ?: run { why?.invoke(problems.lastOrNull()?.substringAfterLast('(')?.removeSuffix(")") ?: "nothing is kept"); return null }
    val now = if (thisYear) part("$year so far: every daily column", "climate_$year", archiveUrl(place, LocalDate.of(year, 1, 1), end), 3 * 86_400_000L, ::parseDayTable) else null
    val parts = listOfNotNull(
        base, now,
        rest(base, "$first–${year - 1}: mean, snow, wet hours, sunshine, wind, gusts", "climx_${first}_${year - 1}", LocalDate.of(first, 1, 1), LocalDate.of(year - 1, 12, 31), null),
        rest(now, "$year so far: the same", "climx_$year", LocalDate.of(year, 1, 1), end, 3 * 86_400_000L),
        if (older) part("${ARCHIVE_FIRST.year}–${first - 1}: every column", "climold_${ARCHIVE_FIRST.year}_${first - 1}", archiveUrlWith(place, ARCHIVE_FIRST, LocalDate.of(first - 1, 12, 31), ALL_DAILY), null, ::parseDayTable) else null,
    )
    val h0 = year - HOUR_YEARS
    val h1 = LocalDate.of(h0, 1, 1); val h2 = LocalDate.of(year - 1, 12, 31)
    val hours = if (!hourly) null else part("$h0–${year - 1} by the hour: temperature, humidity, dew point, cloud, pressure, wind, precipitation, snowfall", "climh_${h0}_${year - 1}",
        archiveHourlyUrl(place, h1, h2), null, ::parseHourTable)?.let { h ->
        // Hours kept from before snowfall was asked with them: that one column, once.
        if (h.has(Measure.SNOW_H)) h else part("$h0–${year - 1} by the hour: snowfall", "climhs_${h0}_${year - 1}", archiveHourlyUrl(place, h1, h2, Measure.SNOW_H.hourly!!), null, ::parseHourTable)?.let { s -> h.with(s, Measure.SNOW_H) } ?: h
    }
    val merged = withContext(Dispatchers.Default) { mergeDays(parts) }
    return Loaded(merged, sources, problems, hours).also { if (problems.isEmpty() && !yearEndOpen) loadedDays[memo] = it }
}

/** A colour per series source (place, or period), in the order chosen — clear of each other and of a spread's grey. */
private fun sourceColor(i: Int, colors: GraphColors): Color = listOf(colors.warmA, Color(0xFF3CCFC0), Color(0xFFB48CFF), Color(0xFFFF6B9A), Color(0xFFD6E05A), Color(0xFFCFC6BA), Color(0xFF8FB8FF))[i % 7]

/** A colour per quantity, alone: warm for heat, blue for water, and so on. */
internal fun measureColor(m: Measure, colors: GraphColors): Color = if (colors.text.luminance() < 0.5f) lightInk(m, colors) else when (m) {
    Measure.HIGH, Measure.TEMP_H -> colors.warmA
    Measure.LOW -> Color(0xFF8FB8FF)
    Measure.MEAN -> colors.warmB
    Measure.RANGE -> Color(0xFFB48CFF)
    Measure.RAIN, Measure.RAIN_H -> colors.rain
    Measure.SNOW, Measure.SNOW_H -> Color(0xFFB8E4F0)
    Measure.WET, Measure.HUMID -> Color(0xFF3CCFC0)
    Measure.SUN -> Color(0xFFD6E05A)
    Measure.WIND, Measure.WIND_H, Measure.CLOUD -> Color(0xFFCFC6BA)
    Measure.GUST -> Color(0xFFFF6B9A)
    Measure.DEW -> Color(0xFF7FD1E8)
    Measure.PRESS -> Color(0xFFB48CFF)
}

/** The same on a light ground, where the pale ones would be lost: deeper, each in its own hue. */
private fun lightInk(m: Measure, colors: GraphColors): Color = when (m) {
    Measure.HIGH, Measure.TEMP_H -> colors.warmA
    Measure.LOW -> Color(0xFF4A6FC4)
    Measure.MEAN -> colors.warmB
    Measure.RANGE, Measure.PRESS -> Color(0xFF7A4FD0)
    Measure.RAIN, Measure.RAIN_H -> colors.rain
    Measure.SNOW, Measure.SNOW_H -> Color(0xFF4F9DB8)
    Measure.WET, Measure.HUMID -> Color(0xFF13867C)
    Measure.SUN -> Color(0xFF8A8F14)
    Measure.WIND, Measure.WIND_H, Measure.CLOUD -> Color(0xFF857B6C)
    Measure.GUST -> Color(0xFFC93A68)
    Measure.DEW -> Color(0xFF2A8AA6)
}

private val YEAR_TINTS = listOf(Color(0xFFB48CFF), Color(0xFF3CCFC0), Color(0xFFFF6B9A), Color(0xFFD6E05A), Color(0xFFCFC6BA))

internal const val MAX_PLACES = 6

/** A threshold as the person reads it, and back. */
private fun Units.thresholdShown(kind: Kind, v: Float): Float = show(kind, v)
private fun Units.thresholdKept(kind: Kind, v: Float): Float = when (kind) {
    Kind.TEMP -> tempFromShown(v)
    Kind.TEMP_DIFF -> if (temp == TempUnit.F) v * 5f / 9f else v
    Kind.RAIN -> rainFromShown(v)
    Kind.SNOW -> if (rain == RainUnit.IN) v * 2.54f else v
    Kind.WIND -> windFromShown(v)
    else -> v
}

/** The threshold said: "30 °C". */
private fun thresholdText(q: Query, units: Units): String =
    String.format(Locale.ROOT, "%s %s", com.eumeter.euweather.core.axisNumber(units.thresholdShown(q.y.kind, q.threshold)), units.unitOf(q.y.kind)).trim()

/** The question, in words: what the drawing shows, for whom, over which days. */
internal fun questionText(q0: Query, period: Period, places: List<String>, units: Units, monthName: (Int) -> String, lat: Double = Double.NaN): String {
    val q = q0.settled()
    val what = q.y.title.lowercase().let { if (q.y.isHourly) it.removeSuffix(", hourly") else it }
    val th = thresholdText(q, units)
    val days = periodText(period, monthName, lat)
    val turn = if (q.stat.isEvent) NO_TURN else turnOf(period.months, q.y.isSnow || (q.across == Across.VARIABLE && q.x.isSnow), lat < 0)
    // a year that runs across New Year is a season's, or a winter's
    val season = Season.entries.firstOrNull { it.months == period.months }?.let { s -> seasonName(s, lat).let { if (it == seasonMonths(s)) it else it.lowercase() } }
    val step = if (q.grain == Grain.YEAR && (season != null || turn != NO_TURN)) season ?: "winter" else q.grain.title.lowercase()
    val head = when {
        q.stat == Stat.ABOVE -> "${if (q.y.isHourly) "Hours" else "Days"} with $what above $th"
        q.stat == Stat.BELOW -> "${if (q.y.isHourly) "Hours" else "Days"} with $what below $th"
        q.stat == Stat.FIRST_BELOW -> "The date of the first day with $what below $th after midsummer"
        q.stat == Stat.LAST_BELOW -> "The date of the last day with $what below $th before midsummer"
        q.stat == Stat.FIRST_ABOVE -> "The date of the first day with $what above $th" + if (q.y.isSnow) " after midsummer" else ""
        q.stat == Stat.LAST_ABOVE -> "The date of the last day with $what above $th" + if (q.y.isSnow) " before midsummer" else ""
        else -> "${q.stat.title} of the $what"
    }
    val beside = q.periodB?.let { " beside ${it.first}–${it.last}" }.orEmpty()
    val where = if (places.size > 1) " at ${places.joinToString(", ")}" else " at ${places.firstOrNull().orEmpty()}"
    val body = when (q.across) {
        Across.TIME -> if (q.form == Form.BOXES) "${q.y.title}: each $step's days as a box" else "$head, each ${if (q.stat.isEvent) "year" else step}"
        Across.DAY_OF_YEAR -> when {
            q.stat.isCount -> "The share of days with $what ${if (q.stat == Stat.ABOVE) "above" else "below"} $th, for each date"
            q.stat == Stat.SUM -> "${q.y.title} added up from 1 ${monthName(monthOrder(period.months, turn).first())}: the spread over the years, for each date"
            q.stat == Stat.MIN || q.stat == Stat.MAX -> "The ${if (q.stat == Stat.MIN) "lowest" else "highest"} $what on record for each date (a week either side)"
            else -> "${q.y.title} through the year: each date's spread over the years (a week either side)"
        }
        Across.MONTH_OF_YEAR -> "$head, each month, across the years"
        Across.HOUR_OF_DAY -> if (q.stat.isCount) "The share of hours with $what ${if (q.stat == Stat.ABOVE) "above" else "below"} $th, by the hour of the day" else "${q.y.title.removeSuffix(", hourly")} by the hour of the day"
        Across.VARIABLE -> "$head against the ${if (q.x.additive) "total" else "mean"} ${q.x.title.lowercase()}, each ${if (q.stat.isEvent) "year" else step}"
        Across.VALUES -> "How often each ${if (q.grain == Grain.DAY && !q.y.isHourly && !q.stat.isEvent) what else "${if (q.stat.isEvent) "year" else step}'s figure"} came"
    }
    return "$body$where, $days$beside."
}

/** A season as chosen from: "Winter (Dec–Feb)"; turned round south of the equator; only its months near it. */
internal fun seasonTitle(s: Season, lat: Double): String = seasonMonths(s).let { m -> seasonName(s, lat).let { if (it == m) m else "$it ($m)" } }

/** Months said as runs: "Nov–Mar", "Jan, Jun–Aug". */
private fun monthsText(months: Set<Int>, monthName: (Int) -> String): String {
    val order = monthOrder(months, turnOf(months))
    val runs = ArrayList<MutableList<Int>>()
    for (m in order) if (runs.isNotEmpty() && runs.last().last() % 12 + 1 == m) runs.last() += m else runs += mutableListOf(m)
    return runs.joinToString(", ") { r -> if (r.size == 1) monthName(r[0]) else "${monthName(r.first())}–${monthName(r.last())}" }
}

/** "1940–2025, summer (Jun–Aug)". */
internal fun periodText(p: Period, monthName: (Int) -> String, lat: Double = Double.NaN): String {
    val years = if (p.from != null && p.to != null) "${p.from} to ${p.to}" else "${p.fromYear}–${p.toYear}"
    val months = when {
        p.months.isEmpty() -> ""
        else -> Season.entries.firstOrNull { it.months == p.months }?.let { s -> ", " + seasonTitle(s, lat).let { if (it == seasonMonths(s)) it else it.replaceFirstChar { c -> c.lowercase() } } } ?: (", " + monthsText(p.months, monthName))
    }
    return years + months
}

/** This question asked about [places]; a "through the year" one with [year] laid over the usual. */
internal fun Preset.exploration(places: List<Place>, year: Int): Exploration {
    val over = if (query.across == Across.DAY_OF_YEAR || query.across == Across.MONTH_OF_YEAR) setOf(year) else emptySet()
    return Exploration(places, period(ARCHIVE_FIRST.year, year - 1, (places.firstOrNull()?.lat ?: 0.0) < 0), query.copy(highlight = over))
}

/** Is the exploration the preset as it was set (its question and its days)? */
private fun Preset.isOn(e: Exploration, first: Int, last: Int, south: Boolean): Boolean =
    e.query.copy(highlight = emptySet()) == query.copy(highlight = emptySet()) && e.period == period(first, last, south)

/**
 * EXPLORE, the page. [where] are the places it begins with (an [ask] from
 * somewhere else, its number one higher, begins it again there). [preloaded] (the previews) skips the loading: nothing is read or
 * fetched. [onClimate] / [onModels] open the ready-made views of [shown].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExploreScreen(
    store: Store, where: List<Place>, zone: ZoneId?,
    onClimate: ((Place) -> Unit)? = null, onModels: ((Place) -> Unit)? = null,
    preloaded: Map<String, Loaded>? = null, today: LocalDate = LocalDate.now(zone ?: ZoneId.systemDefault()),
    /** The previews: the chooser's folds drawn open. */
    openFolds: Boolean = false,
    ask: Int = 0,
    /** On the page being looked at: Back is this page's while it is. */
    live: Boolean = true,
    /** A question is asked already (the previews); else the start. */
    begun: Boolean = false,
) {
    val year = today.year
    val first = year - CLIMATE_YEARS
    val locale = remember { Locale.getDefault() }
    fun letter(m: Int) = Month.of(m).getDisplayName(DateTextStyle.NARROW, locale)
    fun monthShort(m: Int) = Month.of(m).getDisplayName(DateTextStyle.SHORT, locale)
    val colors = graphColors()
    val units = store.units
    val scheme = MaterialTheme.colorScheme

    val kept = store.exploration
    var asked by androidx.compose.runtime.saveable.rememberSaveable(ask) { mutableStateOf(begun) }
    // the choosers drawn open, for a question of the person's own
    var own by androidx.compose.runtime.saveable.rememberSaveable(ask) { mutableStateOf(false) }
    // the places to ask about: the ones it was opened with, then as the person sets them
    val opened = where.joinToString("|") { it.key }
    var places by remember(ask, opened) { mutableStateOf(if (asked && kept.places.isNotEmpty()) kept.places else where) }
    val shown = places.firstOrNull() ?: where.firstOrNull() ?: return
    // several places side by side, or a tap goes to one; the subject whose questions are being looked through
    var compare by androidx.compose.runtime.saveable.rememberSaveable(ask) { mutableStateOf(where.size > 1) }
    var topic by androidx.compose.runtime.saveable.rememberSaveable(ask) { mutableStateOf<String?>(null) }
    fun start() { places = kept.places.ifEmpty { places }; asked = false; own = false }
    BackHandler(enabled = asked && live) { start() }
    BackHandler(enabled = !asked && topic != null && live) { topic = null }
    if (!asked) {
        val last = kept.takeIf { it.places.isNotEmpty() }
        ExploreStart(
            store, places, onWhere = { places = it }, left = last,
            leftSaid = last?.let { questionText(it.query.settled(), it.period ?: Period(first, year - 1), it.places.map { p -> p.name }, units, ::monthShort, it.places.first().lat) }.orEmpty(),
            onLeft = { asked = true }, onAsk = { pr -> store.useExploration(pr.exploration(places, year)); asked = true },
            onOwn = { store.useExploration(Exploration(places, Period(first, year - 1), Query(highlight = setOf(year)))); own = true; asked = true },
            onClimate = { onClimate?.invoke(shown) }, onModels = { onModels?.invoke(shown) }, today = today, preloaded = preloaded, openFolds = openFolds,
            compare = compare, onCompare = { compare = it }, topic = topic, onTopic = { topic = it }, live = live,
        )
        return
    }
    // The exploration asked, or as left.
    val ex = remember(kept, opened) { if (kept.places.isEmpty()) kept.copy(places = places) else kept }
    fun use(e: Exploration) = store.useExploration(e.copy(query = e.query.settled()))
    val q = ex.query.settled()
    val period = ex.period ?: Period(first, year - 1)
    val lat = ex.places.firstOrNull()?.lat ?: Double.NaN
    val south = lat < 0
    val wantExtras = q.y.extra || (q.across == Across.VARIABLE && q.x.extra)
    val wantOlder = (period.from?.year ?: period.fromYear) < first || (q.periodB?.first ?: Int.MAX_VALUE) < first
    val wantHours = q.y.isHourly || (q.across == Across.VARIABLE && q.x.isHourly)

    // ── Loading: each place's rows, off the main thread; fetching only what the question needs. ──
    var loaded by remember { mutableStateOf(preloaded ?: emptyMap()) }
    var busy by remember { mutableStateOf<String?>(null) }
    var problems by remember { mutableStateOf<List<String>>(emptyList()) }
    if (preloaded == null) LaunchedEffect(ex.places.map { it.key }, wantExtras, wantOlder, wantHours) {
        val out = LinkedHashMap<String, Loaded>()
        val probs = ArrayList<String>()
        for (p in ex.places) {
            busy = if (wantHours && loaded[p.key]?.hours == null) "Getting ten years of hours for ${p.name}: one larger request, once…" else "Getting the past of ${p.name}…"
            val got = try { loadDays(store, p, today, wantExtras, wantOlder, fetch = true, hourly = wantHours) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
            if (got == null) probs += "${p.name}: the archive couldn't be reached." else { out[p.key] = got; probs += got.problems.map { "${p.name}: $it" } }
            loaded = LinkedHashMap(loaded).apply { putAll(out) }
        }
        busy = null; problems = probs
    }
    val placeDays = remember(loaded, ex.places) { ex.places.mapNotNull { p -> loaded[p.key]?.let { PlaceDays(p.name, it.table, it.hours, p.lat) } } }
    // ── The answer, worked out off the main thread; the last one stays on screen meanwhile (no flicker). ──
    var working by remember { mutableStateOf(false) }
    val answer by produceState<Answer?>(null, placeDays, period, q) {
        if (placeDays.isEmpty()) { value = null; return@produceState }
        working = true
        value = withContext(Dispatchers.Default) { runCatching { runQuery(q, placeDays, period, locale) }.getOrNull() }
        working = false
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp)) {
        // ── WHICH PLACES: side by side; the first is where it opened. ──
        var adding by remember { mutableStateOf(false) }
        PlaceChips(store, ex.places, compare || ex.places.size > 1, { compare = it }, adding, { adding = it }, { use(ex.copy(places = it)) },
            dot = { i -> if (i < 0) null else if (ex.places.size > 1) sourceColor(i * (if (q.periodB != null) 2 else 1), colors) else null })
        if (adding) PlacePicker(store, ex.places, onPick = { p -> adding = false; if (ex.places.none { it.key == p.key }) use(ex.copy(places = if (compare) (ex.places + p).takeLast(MAX_PLACES) else listOf(p))) }, onClose = { adding = false })

        // ── The way back to every question, and this subject's others, one tap each. ──
        val on = PRESETS.firstOrNull { it.isOn(ex, ARCHIVE_FIRST.year, year - 1, south) }
        ChipRow(Modifier.padding(top = 2.dp)) {
            TextButton(onClick = { start() }) { EuLabel("All questions") }
            for (pr in on?.let { com.eumeter.euweather.core.topicOf(it) }?.presets.orEmpty()) FilterChip(
                selected = pr === on, onClick = { use(pr.exploration(ex.places, year)) }, label = { EuLabel(pr.title) },
            )
        }

        // ── The question, in words. ──
        SelectionContainer {
            Text(
                on?.title ?: questionText(q, period, ex.places.map { it.name }, units, ::monthShort, lat),
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), style = if (on != null) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleSmall,
            )
        }
        on?.let { Note(it.about) }
        busy?.let { Note(it) }
        for (p in problems) Note(p)

        // ── THE DRAWING and its figures. ──
        val a = answer
        if (a == null) {
            if (busy == null && placeDays.isEmpty()) Note(if (working) "Working it out…" else "No past to draw yet.")
        } else {
            for (m in a.missing) Note("$m isn't in what is kept: it is fetched once chosen; if it stays missing, the archive has no figures for it here.")
            val panel = a.panel
            if (panel != null) {
                var cursor by remember(panel) { mutableStateOf<Float?>(null) }
                var cursorY by remember(panel) { mutableStateOf<Float?>(null) }
                val seriesColors = remember(panel, colors, ex.places.size, q.periodB) { panel.series.map { seriesColor(it, ex, q, colors) } }
                val boxColors = remember(panel, colors, ex.places.size, q.periodB) { panel.boxes.map { if (ex.places.size > 1 || q.periodB != null) sourceColor(it.place, colors) else measureColor(it.measure, colors) } }
                PlotCanvas(
                    panel, seriesColors, boxColors, units, colors, ::letter,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(if (q.across == Across.VARIABLE) 280.dp else 240.dp),
                    trends = a.trends, cursor = cursor, cursorY = cursorY,
                    onCursor = { x, y -> cursor = x; cursorY = y },
                )
                Legend(panel, seriesColors, boxColors, colors)
                Readout(panel, q, cursor, cursorY, units, ::monthShort, a)
                if (cursor != null) TextButton(onClick = { cursor = null; cursorY = null }, modifier = Modifier.padding(start = 4.dp)) { EuLabel("Clear the cursor") }
            }
            SelectionContainer {
                Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                    for (t in a.trends) Text(trendText(t, q, panel, units), style = MaterialTheme.typography.bodyMedium)
                    for ((who, n) in a.none) Text("$who: no such day at all in $n ${if (n == 1) "season" else "seasons"} (not drawn).", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }
            // A season chosen: the whole of it, winter by winter, under the one quantity asked about.
            val season = Season.entries.firstOrNull { it.months == period.months }
            val whole by produceState<VisitStats?>(null, placeDays, period, season) { value = season?.let { s -> placeDays.firstOrNull()?.let { d -> withContext(Dispatchers.Default) { visitStats(d.table, Window.season(s), period.from?.year ?: (period.fromYear - if (Window.season(s).acrossNewYear) 1 else 0), period.to?.year ?: period.toYear) } } } }
            if (season != null && panel != null) whole?.takeIf { it.years.isNotEmpty() }?.let { s ->
                var picked by androidx.compose.runtime.saveable.rememberSaveable(season) { mutableStateOf<Int?>(null) }
                val word = seasonName(season, lat).lowercase().let { if (it == seasonMonths(season).lowercase()) seasonMonths(season) else it }
                Text("The whole of every $word at ${placeDays.first().name}", Modifier.padding(start = 8.dp, top = 14.dp), style = MaterialTheme.typography.titleSmall)
                WindowYears(s, units, picked, { picked = it }, "Every $word")
            }
            // What it rests on, one tap down: the question in full, the days, the dates, the steps left out, how it is drawn.
            Fold("What this rests on", a.basis.joinToString(" · ") { "${it.place}: ${"%,d".format(it.days)} days" }, key = "explore-basis", initiallyOpen = openFolds) {
                SelectionContainer {
                    Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                        Text(questionText(q, period, ex.places.map { it.name }, units, ::monthShort, lat), style = MaterialTheme.typography.bodyMedium)
                        for (b in a.basis) Text(
                            "${b.place}: ${"%,d".format(b.days)} days" + (if (b.first != null) ", ${b.first} to ${b.last}" else "") +
                                (if (b.leftOut > 0) " · ${b.leftOut} ${if (q.stat.isEvent) "seasons" else q.grain.title.lowercase() + "s"} left out (under 90% of their days known, or cut by the period's ends)" else ""),
                            style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                        )
                        if (panel != null) Text(drawingNote(q, panel, units), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    }
                }
            }
        }

        // ── ASK IT DIFFERENTLY ──
        Fold("Ask it differently", "${q.y.short} · ${q.stat.short} · across: ${q.across.short.lowercase()}" + (if (q.grains().isNotEmpty()) " · ${q.grain.title.lowercase()}" else "") + " · ${q.form.title.lowercase()}", key = if (own) "explore-ask-own" else "explore-ask", initiallyOpen = openFolds || own) {
            Asker(q, units, onChange = { use(ex.copy(query = it)) })
        }
        // ── WHICH DAYS ──
        Fold("Which days", periodText(period, ::monthShort, lat), key = if (own) "explore-days-own" else "explore-days", initiallyOpen = openFolds || own) {
            PeriodEditor(period, first, year, lat, ::monthShort, onChange = { use(ex.copy(period = it)) },
                // A season asked for is its years, one after another: "which months are winter" is never the question (Jim, 2027-01-01).
                onSeason = { p -> use(ex.copy(period = p, query = if (q.across == Across.DAY_OF_YEAR || q.across == Across.MONTH_OF_YEAR) q.copy(across = Across.TIME, grain = Grain.YEAR, form = if (q.y.additive || q.stat.isCount) Form.BARS else Form.POINTS, trend = true) else q)) })
        }
        // ── BESIDE IT ──
        Fold(
            "Beside it",
            listOfNotNull(
                "${ex.places.size} place${if (ex.places.size == 1) "" else "s"}",
                q.periodB?.let { "beside ${it.first}–${it.last}" },
                q.highlight.takeIf { it.isNotEmpty() && (q.across == Across.DAY_OF_YEAR || q.across == Across.MONTH_OF_YEAR) }?.let { "${it.sorted().joinToString(", ")} laid over" },
            ).joinToString(" · "),
            key = "explore-beside", initiallyOpen = openFolds,
        ) {
            Beside(q, period, year, onChange = { use(ex.copy(query = it)) })
        }

        // ── The figures behind the drawing, as a table ──
        val panel = answer?.panel
        if (panel != null) Fold("Figures", "The numbers drawn above, as a table", key = "explore-figures") {
            val (cols, rows) = remember(panel, units) { figuresOf(panel, q, units, ::monthShort) }
            DataTable(
                "explore-figures-${q.across}", "Explore figures", cols, rows, first = 110.dp,
                about = sourceLines(ex.places, loaded) + listOf(questionText(q, period, ex.places.map { it.name }, units, ::monthShort, lat)),
            )
        }
        // ── Every day, as it was ──
        if (placeDays.isNotEmpty()) Fold("Every day", "Each day of the period as it was · every daily quantity kept", key = "explore-daily") {
            val daily by produceState<Pair<List<TableCol>, List<List<TableCell>>>?>(null, placeDays, period, units) {
                value = withContext(Dispatchers.Default) { dailyRows(placeDays, period, units) }
            }
            val d = daily
            if (d == null) Note("Laying out the days…") else DataTable(
                "explore-daily", "Explore daily", d.first, d.second, first = 96.dp, page = 50,
                about = sourceLines(ex.places, loaded) + listOf("Period: ${periodText(period, ::monthShort, lat)}"),
            )
            Note("Tap a column's name to sort by it (the hottest day, the wettest…); ⋯ for the columns, a filter and the CSV.")
        }
        // ── Where each place's numbers come from ──
        if (loaded.isNotEmpty()) Fold("Source", "Open-Meteo archive · ERA5 reanalysis · ${ex.places.count { loaded[it.key] != null }} place${if (ex.places.size == 1) "" else "s"}", key = "explore-source") {
            for (p in ex.places) {
                val l = loaded[p.key] ?: continue
                val t = l.table
                Facts(
                    listOf(
                        p.name to "Asked for ${coords(p.lat, p.lon)}; the archive's grid point is ${coords(t.gridLat, t.gridLon)}" + (if (t.elevation.isNaN()) "" else ", ${t.elevation.roundToInt()} m above sea level") +
                            " · ${t.size} days, ${t.firstDate} to ${t.lastDate}" + (l.hours?.let { h -> " · ${"%,d".format(h.size)} hours, ${h.firstDate} to ${h.lastDate}" } ?: ""),
                    ) + l.sources.map { (what, url, at) -> what to "$url\nfetched ${stamp(at)}" },
                )
                if (q.y == Measure.MEAN && t.meanIsMidpoint) Note("${p.name}: “Daily mean” is the midpoint of high and low here: the archive's 24-hour mean isn't kept for these days.")
            }
            Facts(
                listOf(
                    "Dataset" to "Reanalysis: a weather model run back over the observations of the time, on a grid. Open-Meteo's archive serves ERA5 (ECMWF / Copernicus; about 25 km) refined with ERA5-Land (about 10 km). It is a grid square's weather, not a weather station's.",
                    "Reach" to "By the day: 1940 to about five days ago. By the hour (temperature, humidity, dew point, cloud, pressure, wind, precipitation, snowfall): the last $HOUR_YEARS whole years, one request per place when first asked for.",
                    "Quantities" to "High and low: the day's extremes of the hourly temperature 2 m up. Precipitation: rain plus melted snow. Snowfall in cm of snow. Wet hours: hours with any precipitation. Sunshine: hours of direct sun. Wind and gusts: the day's strongest, 10 m up.",
                    "Steps" to "A week, month, season, year or decade is the figure asked for over its days (or hours). One with under 90% of its days known, or cut by the period's ends, is left out and counted, never guessed. Seasons are whole months; a winter is one, named by both its years.",
                    "Dates" to "First and last days are looked for in a season-year: the cold one runs midsummer to midsummer (July–June in the north), the warm one is the calendar year (July–June in the south); snow belongs to the cold one, and its years run from midsummer too; a date is drawn as days from its start.",
                    "Fitted line" to "Least squares through the points drawn, with its slope per decade, how many points and Pearson's r. It describes these points; it is not a forecast, and r says how closely they follow it.",
                    "Spreads" to "Bands and boxes: the middle half (25th–75th percentile), nine in ten (10th–90th), the median; boxes also show the extremes as dots.",
                    "Licence" to "${OpenMeteo.ATTRIBUTION}, CC BY 4.0. Contains modified Copernicus Climate Change Service information.",
                ),
            )
        }
        // ── Ready-made views of the place it opened on ──
        if (onClimate != null) EuNavRow("Climate of ${shown.name}", onClick = { onClimate(shown) }, modifier = Modifier.padding(horizontal = 8.dp), about = "Thirty years at a glance: this date, the year, months, records")
        if (onModels != null) EuNavRow("How the models have done at ${shown.name}", onClick = { onModels(shown) }, modifier = Modifier.padding(horizontal = 8.dp), about = "Each model's last 30 days of forecasts, measured")
        Spacer(Modifier.height(24.dp))
    }
}

/** A series' colour: a place's (or period's) own when several are drawn; else the quantity's; a year laid over in its tint. */
private fun seriesColor(s: PlotSeries, ex: Exploration, q: Query, colors: GraphColors): Color {
    val several = ex.places.size > 1 || q.periodB != null
    if (s.year != null) return if (several) sourceColor(s.place, colors) else YEAR_TINTS[q.highlight.sorted().indexOf(s.year).coerceAtLeast(0) % YEAR_TINTS.size]
    return if (several) sourceColor(s.place, colors) else measureColor(s.measure, colors)
}

/** "Fitted line: +0.31 °C a decade (1940–2025, 86 points, r = 0.78)". */
private fun trendText(t: com.eumeter.euweather.core.Trend, q: Query, panel: PlotPanel?, units: Units): String {
    val k = panel?.kind ?: q.y.kind
    val per = when (k) {
        Kind.DOY -> "${if (t.perDecade >= 0) "+" else "−"}${String.format(Locale.ROOT, "%.1f", abs(t.perDecade))} days"
        Kind.TEMP -> (if (t.perDecade >= 0) "+" else "−") + units.tempDiff(t.perDecade).trimEnd('°') + " " + units.temp.label
        else -> (if (t.perDecade >= 0) "+" else "−") + String.format(Locale.ROOT, "%.2f", abs(units.show(k, t.perDecade) - units.show(k, 0f))) + " " + (panel?.unit ?: units.unitOf(k))
    }
    val span = if (panel?.xKind == XKind.YEAR) "${t.from.roundToInt()}–${t.to.roundToInt()}" else "${com.eumeter.common.EuDate.date(LocalDate.ofEpochDay(t.from.toLong()))} to ${com.eumeter.common.EuDate.date(LocalDate.ofEpochDay(t.to.toLong()))}"
    return "${if (t.label.isNotEmpty() && t.label != q.y.short) "${t.label}: " else ""}Fitted line $per a decade ($span, ${t.fit.n} points, r = ${String.format(Locale.ROOT, "%.2f", t.fit.r)})"
}

/** What the marks mean, under the drawing. */
private fun drawingNote(q: Query, p: PlotPanel, units: Units): String = when {
    p.xKind == XKind.GROUP -> "Box: the middle half; whiskers: nine in ten; bar: the median; dots: the lowest and highest."
    !p.binWidth.isNaN() -> "Bars: how many ${if (p.kind == Kind.PERCENT) "(as a share)" else ""} fell in each band ${com.eumeter.euweather.core.axisNumber(p.binWidth)}${p.xValueKind?.let { k -> if (k == Kind.DOY) " days" else if (k == Kind.COUNT) "" else " " + units.unitOf(k) } ?: ""} wide." + if (q.periodB != null || p.series.size > 1) " Shares, so periods or places of different lengths can be set side by side." else ""
    p.series.any { it.band != null } -> "Band: where the values have lain, darker the middle half, paler nine in ten; the line " + (if (q.stat == Stat.MEAN) "the mean" else "the median") + ". Thin dashed lines: the years laid over."
    p.xKind == XKind.VALUE -> "Dashed: the straight line that fits best (least squares). r near ±1 is a tight relation, near 0 none, and a relation is not a cause."
    q.across == Across.TIME && q.trend -> "Dashed: the straight line that fits best. Gaps are steps left out."
    else -> "Gaps are steps left out."
}

@Composable
private fun Legend(panel: PlotPanel, seriesColors: List<Color>, boxColors: List<Color>, colors: GraphColors) {
    val items = if (panel.xKind == XKind.GROUP) panel.boxes.indices.distinctBy { panel.boxes[it].place }.map { i -> sourceLabel(panel, panel.boxes[i].place) to boxColors[i] }
        else panel.series.mapIndexed { i, s -> s.label to seriesColors[i] }
    if (items.size < 2) return
    ChipRow(Modifier.padding(top = 2.dp)) {
        for ((label, c) in items.distinct()) Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(14.dp).height(4.dp).background(c))
            Text(" $label", style = MaterialTheme.typography.bodySmall, color = colors.muted, maxLines = 1, softWrap = false)
        }
    }
}

/** A box's source named, from the boxes' own series names (kept beside the boxes as their groups' legend). */
private fun sourceLabel(panel: PlotPanel, src: Int): String = panel.boxLabels.getOrElse(src) { "" }

/** What the plot says at the cursor — every figure, with what it rests on. */
@Composable
private fun Readout(panel: PlotPanel, q: Query, cursor: Float?, cursorY: Float?, units: Units, monthShort: (Int) -> String, a: Answer) {
    val lines = ArrayList<String>()
    fun v(x: Float) = valueText(panel, units, x)
    when {
        panel.xKind == XKind.VALUE && panel.binWidth.isNaN() -> {
            val xk = panel.xValueKind ?: panel.kind
            for (s in panel.series) fit(s.xs, s.ys)?.let { f ->
                lines += "${s.label}: ${f.n} points, r = ${String.format(Locale.ROOT, "%.2f", f.r)}" +
                    if (panel.kind != Kind.DOY && xk != Kind.DOY) ", slope ${String.format(Locale.ROOT, "%.2f", f.slope * unitScale(panel.kind, units) / unitScale(xk, units))} ${panel.unit ?: units.unitOf(panel.kind)} per ${units.unitOf(xk)}" else ""
            }
            if (cursor != null && cursorY != null) nearestPoint(panel, cursor, cursorY)?.let { (si, i) ->
                val s = panel.series[si]
                lines.add(0, "Nearest point · ${s.label}: ${panel.xTitle} ${valueTextOf(xk, panel.origin, units, s.xs[i])}, up ${v(s.ys[i])}")
            }
        }
        panel.xKind == XKind.GROUP -> {
            val g = cursor?.roundToInt()
            if (g != null) for (b in panel.boxes.filter { it.groupIndex == g }) {
                val d = b.dist
                lines += "${b.group}${sourceLabel(panel, b.place).takeIf { it.isNotEmpty() && panel.boxLabels.size > 1 }?.let { " · $it" }.orEmpty()}: median ${v(d.p50)}; middle half ${v(d.p25)} to ${v(d.p75)}; nine in ten ${v(d.p10)} to ${v(d.p90)}; lowest ${v(d.min)}, highest ${v(d.max)} (${d.n} values)"
            }
        }
        cursor != null -> for (s in panel.series) {
            val i = nearestIndex(s, cursor)
            if (i < 0) continue
            val at = xText(panel, s.xs[i], q, monthShort, units)
            val b = s.band
            lines += if (b != null) "$at · ${s.label}: ${if (q.stat == Stat.MEAN) "mean" else "median"} ${v(s.ys[i])}; middle half ${v(b[1][i])} to ${v(b[3][i])}; nine in ten ${v(b[0][i])} to ${v(b[4][i])}" + (s.n?.let { " (${it[i]} values)" } ?: "")
            else "$at · ${s.label}: ${v(s.ys[i])}" + (s.n?.let { n -> if (!panel.binWidth.isNaN()) " (${n[i]})" else if (q.across == Across.TIME && q.grain != Grain.DAY && q.grain != Grain.HOUR) " (${n[i]} ${if (q.y.isHourly) "hours" else "days"} known)" else "" } ?: "")
        }
    }
    if (lines.isEmpty()) { Note("Tap or drag along the drawing for its figures."); return }
    SelectionContainer {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 2.dp)) {
            for (l in lines.take(12)) Text(l, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** A y figure with its unit: "12.3 °C", "14 days", "12 Oct". */
private fun valueText(p: PlotPanel, units: Units, v: Float): String = valueTextOf(p.kind, p.origin, units, v, p.unit)

private fun valueTextOf(k: Kind, origin: Int, units: Units, v: Float, unit: String? = null): String = when (k) {
    Kind.DOY -> doyText(v, origin)
    else -> units.say(k, v).let { it + " " + (unit ?: units.unitAfter(k, it)) }
}

/** How much one kept unit is in the shown unit (for a slope: °F per mm and the like). */
private fun unitScale(kind: Kind, units: Units): Float = (units.show(kind, 1f) - units.show(kind, 0f)).let { if (it == 0f) 1f else it }

/** The x of a point, said. */
private fun xText(p: PlotPanel, x: Float, q: Query, monthShort: (Int) -> String, units: Units): String = when (p.xKind) {
    XKind.YEAR -> if (q.grain == Grain.DECADE) "${(x - 4.5f).roundToInt()}s" else if (!q.stat.isEvent && p.turn != NO_TURN) yearName(x.roundToInt(), p.turn) else if (q.stat.isEvent) "${x.roundToInt()}–${(x.roundToInt() + 1) % 100}".let { if (p.origin == 1) "${x.roundToInt()}" else it } else "${x.roundToInt()}"
    XKind.DATE -> LocalDate.ofEpochDay(kotlin.math.floor(x).toLong()).let { d ->
        when (q.grain) {
            Grain.HOUR -> "$d ${String.format(Locale.ROOT, "%02d:00", ((x - kotlin.math.floor(x)) * 24).roundToInt().coerceIn(0, 23))}"
            Grain.DAY -> d.toString()
            Grain.WEEK -> "Week of ${d.minusDays(3)}"
            Grain.MONTH -> "${monthShort(d.monthValue)} ${d.year}"
            Grain.SEASON -> com.eumeter.euweather.core.grainLabel(com.eumeter.euweather.core.grainKey(d.toEpochDay().toInt(), d.year, d.monthValue, Grain.SEASON), Grain.SEASON, lat = p.lat)
            else -> "${d.year}"
        }
    }
    XKind.SLOT -> p.dateAt(x).let { "${it.dayOfMonth} ${monthShort(it.monthValue)}" }
    XKind.MONTH -> monthShort(p.monthAt(x))
    XKind.HOUR -> String.format(Locale.ROOT, "%02d:00", x.roundToInt().coerceIn(0, 23))
    XKind.VALUE -> if (!p.binWidth.isNaN()) "${valueTextOf(p.xValueKind ?: p.kind, p.origin, units, x - p.binWidth / 2)} to ${valueTextOf(p.xValueKind ?: p.kind, p.origin, units, x + p.binWidth / 2)}" else valueTextOf(p.xValueKind ?: p.kind, p.origin, units, x)
    XKind.GROUP -> p.groups.getOrElse(x.roundToInt()) { "" }
}

/** The drawing's numbers as a table (long form: one row per point, per series). */
private fun figuresOf(panel: PlotPanel, q: Query, units: Units, monthShort: (Int) -> String): Pair<List<TableCol>, List<List<TableCell>>> {
    val u = panel.unit ?: units.unitOf(panel.kind)
    fun num(v: Float) = if (panel.kind == Kind.DOY) TableCell(doyText(v, panel.origin), v.toDouble()) else TableCell.num(units.say(panel.kind, v), if (v.isNaN()) Float.NaN else units.show(panel.kind, v))
    val qs = QUANTILES.map { "P${(it * 100).roundToInt()}" }
    return when (panel.xKind) {
        XKind.GROUP -> listOf(TableCol("group", "Group", numeric = false), TableCol("series", "Of", numeric = false), TableCol("n", "Values"), TableCol("min", "Lowest", u)) +
            qs.map { TableCol(it.lowercase(), it, u) } + listOf(TableCol("max", "Highest", u)) to panel.boxes.map { b ->
            val d = b.dist
            listOf(TableCell(b.group, b.groupIndex.toDouble()), TableCell.label(sourceLabel(panel, b.place)), TableCell.num("${d.n}", d.n.toFloat()), num(d.min), num(d.p10), num(d.p25), num(d.p50), num(d.p75), num(d.p90), num(d.max))
        }
        else -> {
            val banded = panel.series.any { it.band != null }
            val xCol = when (panel.xKind) { XKind.VALUE -> if (!panel.binWidth.isNaN()) "Band" else panel.xTitle; else -> "When" }
            val cols = listOf(TableCol("at", xCol, numeric = false), TableCol("series", "Of", numeric = false), TableCol("v", if (banded) "Value / centre" else "Value", u)) +
                (if (banded) qs.map { TableCol(it.lowercase(), it, u) } else emptyList()) + listOf(TableCol("n", if (!panel.binWidth.isNaN()) "Count" else if (q.across == Across.TIME) "Known" else "Values"))
            cols to panel.series.flatMap { s ->
                s.xs.indices.filter { !s.ys[it].isNaN() || s.band != null }.map { i ->
                    listOf(TableCell(xText(panel, s.xs[i], q, monthShort, units), s.xs[i].toDouble()), TableCell.label(s.label), num(s.ys[i])) +
                        (if (banded) (0 until 5).map { k -> s.band?.let { num(it[k][i]) } ?: TableCell("") } else emptyList()) +
                        listOf(s.n?.let { TableCell.num("${it[i]}", it[i].toFloat()) } ?: TableCell(""))
                }
            }
        }
    }
}

/** A labelled row of choices: the label above, the chips in a row that scrolls sideways. */
@Composable
private fun Choices(label: String, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Text(label, Modifier.padding(start = 8.dp, top = 8.dp, bottom = 2.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    ChipRow(content = content)
}

/** ASK IT DIFFERENTLY: what is up, which figure, what is across, the step, how drawn. Choices that don't suit the question are shown faint and do nothing. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Asker(q: Query, units: Units, onChange: (Query) -> Unit) {
    Choices("Up: by the day (1940 on)") {
        for (m in Measure.entries.filter { !it.isHourly }) FilterChip(selected = m == q.y, onClick = { onChange(q.copy(y = m)) }, label = { EuLabel(m.title) })
    }
    Choices("Up: by the hour (the last $HOUR_YEARS years)") {
        for (m in Measure.entries.filter { it.isHourly }) FilterChip(selected = m == q.y, onClick = { onChange(q.copy(y = m)) }, label = { EuLabel(m.title.removeSuffix(", hourly")) })
    }
    val stats = q.stats()
    Choices("The figure") {
        for (s in Stat.entries) FilterChip(selected = s == q.stat, enabled = s in stats, onClick = { onChange(q.copy(stat = s)) }, label = { EuLabel(if (q.y.isSnow && s == Stat.FIRST_ABOVE) "First day above, after midsummer" else if (q.y.isSnow && s == Stat.LAST_ABOVE) "Last day above, before midsummer" else s.title) })
    }
    if (q.stat.needsThreshold) ThresholdField(q, units, onChange)
    Choices("Across") {
        for (x in Across.entries) FilterChip(selected = x == q.across, onClick = { onChange(q.copy(across = x)) }, label = { EuLabel(x.title) })
    }
    val grains = q.grains()
    if (grains.isNotEmpty()) Choices(if (q.across == Across.TIME) "Each point is a" else "Each value is a") {
        for (g in Grain.entries) FilterChip(selected = g == q.grain, enabled = g in grains, onClick = { onChange(q.copy(grain = g)) }, label = { EuLabel(g.title) })
    }
    if (q.across == Across.VARIABLE) Choices("Against (across)") {
        for (m in Measure.entries) FilterChip(selected = m == q.x, enabled = m.isHourly == q.y.isHourly || q.grain != Grain.HOUR, onClick = { onChange(q.copy(x = m)) }, label = { EuLabel(m.title) })
    }
    val forms = q.forms()
    Choices("Drawn as") {
        for (f in Form.entries) FilterChip(selected = f == q.form, enabled = f in forms, onClick = { onChange(q.copy(form = f)) }, label = { EuLabel(f.title) })
    }
    if (q.across == Across.TIME && q.form != Form.BOXES) EuSwitchRow("The fitted line and its slope per decade", q.trend, { onChange(q.copy(trend = it)) }, Modifier.padding(horizontal = 8.dp))
    Note(
        when (q.across) {
            Across.TIME -> "Along time: one point per step: its figure over that step's days (or hours)."
            Across.DAY_OF_YEAR -> "Through the year: for each date, what the years in the period gave: a spread, a record, the running total, or how often."
            Across.MONTH_OF_YEAR -> "By month: each month's figure in each year, gathered month by month."
            Across.HOUR_OF_DAY -> "By the hour: every hour of every day in the period, gathered by the hour of the day. Needs a quantity kept by the hour."
            Across.VARIABLE -> "Against another quantity: each step's figure against the other's (its total if it adds up, else its mean), one point a step."
            Across.VALUES -> "How often: the figures counted into bands of equal width."
        },
    )
}

/** The threshold of a count or a date: typed in the person's units, with a few common ones a tap away. */
@Composable
private fun ThresholdField(q: Query, units: Units, onChange: (Query) -> Unit) {
    val k = q.y.kind
    val unit = units.unitOf(k)
    var text by remember(q.y, q.threshold, units) { mutableStateOf(com.eumeter.euweather.core.axisNumber(units.thresholdShown(k, q.threshold)).replace('−', '-')) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        com.eumeter.look.EuOutlinedTextField(
            text, { t -> text = t; t.replace(',', '.').toFloatOrNull()?.let { onChange(q.copy(threshold = units.thresholdKept(k, it))) } },
            Modifier.width(140.dp), singleLine = true, label = { EuLabel("Threshold") }, suffix = { Text(unit) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        )
    }
    val common: List<Float> = when (k) {
        Kind.TEMP -> listOf(-10f, 0f, 20f, 25f, 30f, 35f)
        Kind.RAIN -> listOf(1f, 10f, 20f, 50f)
        Kind.SNOW -> listOf(0f, 1f, 10f, 20f)
        Kind.WIND -> listOf(50f, 75f, 100f)
        Kind.HOURS -> listOf(1f, 6f, 10f)
        Kind.PERCENT -> listOf(50f, 80f, 95f)
        Kind.PRESSURE -> listOf(990f, 1000f, 1030f)
        else -> emptyList()
    }
    if (common.isNotEmpty()) ChipRow {
        for (c in common) FilterChip(
            selected = abs(q.threshold - c) < 1e-3f, onClick = { onChange(q.copy(threshold = c)) },
            label = { EuLabel("${com.eumeter.euweather.core.axisNumber(units.thresholdShown(k, c))} $unit") },
        )
    }
}

/** BESIDE IT: another period (years only, the same months), and years laid over a through-the-year drawing. Other places are the chips at the top. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Beside(q: Query, period: Period, year: Int, onChange: (Query) -> Unit) {
    val lo = ARCHIVE_FIRST.year
    val timeAlong = q.across == Across.TIME
    Choices("Another period, drawn beside") {
        FilterChip(selected = q.periodB == null, onClick = { onChange(q.copy(periodB = null)) }, label = { EuLabel("None") })
        for (r in listOf(1951..1980, 1961..1990, 1991..2020, (year - 30)..(year - 1))) FilterChip(
            selected = q.periodB == r, enabled = !timeAlong, onClick = { onChange(q.copy(periodB = r)) }, label = { EuLabel("${r.first}–${r.last}") },
        )
    }
    if (timeAlong) Note("Along time a second period would only be more of the same line: choose the years under Which days instead, or another place at the top.")
    q.periodB?.let { b ->
        var range by remember(b) { mutableStateOf(b.first.toFloat()..b.last.toFloat()) }
        Text("${range.start.roundToInt()}–${range.endInclusive.roundToInt()}", Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.titleSmall)
        RangeSlider(
            value = range, onValueChange = { range = it },
            onValueChangeFinished = { onChange(q.copy(periodB = range.start.roundToInt()..range.endInclusive.roundToInt())) },
            valueRange = lo.toFloat()..(year - 1).toFloat(), steps = (year - 1 - lo - 1).coerceAtLeast(0), modifier = Modifier.padding(horizontal = 8.dp),
        )
    }
    if (q.across == Across.DAY_OF_YEAR || q.across == Across.MONTH_OF_YEAR) {
        Choices("Years laid over") {
            for (y in year downTo lo) FilterChip(
                selected = y in q.highlight,
                onClick = { onChange(q.copy(highlight = if (y in q.highlight) q.highlight - y else q.highlight + y)) },
                label = { EuLabel("$y") },
            )
        }
    }
    Note("Other places: add them with the chips at the top: each is drawn in its own colour, on the same scale.")
}

/** The places to compare: the saved ones not yet chosen, or any town by name (offered while typing: [PlaceSearch]). */
@Composable
internal fun PlacePicker(store: Store, chosen: List<Place>, onPick: (Place) -> Unit, onClose: () -> Unit) {
    val find = remember { FindState() }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        val saved = store.places.filter { p -> chosen.none { it.key == p.key } }
        if (saved.isNotEmpty()) ChipRow { for (p in saved) FilterChip(selected = false, onClick = { onPick(p) }, label = { EuLabel(p.name) }) }
        PlaceSearch(find, onPick = { p -> find.clear(); onPick(p) }, placeholder = "Any town or city")
        Note("Any spot on Earth: hold it on the Map, then “Compare its data”. A new place costs one request to the archive, once; it is kept.")
        TextButton(onClick = onClose, modifier = Modifier.padding(start = 4.dp)) { EuLabel("Done") }
    }
}

/** The days: the years (1940 on), the months or a season, or exact dates. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PeriodEditor(period: Period, first: Int, year: Int, lat: Double, monthShort: (Int) -> String, onChange: (Period) -> Unit, onSeason: (Period) -> Unit) {
    val lo = ARCHIVE_FIRST.year
    var range by remember(period.fromYear, period.toYear) { mutableStateOf(period.fromYear.toFloat()..period.toYear.toFloat()) }
    Text("${range.start.roundToInt()}–${range.endInclusive.roundToInt()}", Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.titleSmall)
    RangeSlider(
        value = range, onValueChange = { range = it },
        onValueChangeFinished = { onChange(period.copy(fromYear = range.start.roundToInt(), toYear = range.endInclusive.roundToInt())) },
        valueRange = lo.toFloat()..year.toFloat(), steps = (year - lo - 1).coerceAtLeast(0),
        modifier = Modifier.padding(horizontal = 8.dp),
    )
    ChipRow {
        FilterChip(selected = period.fromYear == first && period.toYear == year - 1, onClick = { onChange(period.copy(fromYear = first, toYear = year - 1)) }, label = { Text("Last 30 whole years") })
        FilterChip(selected = period.fromYear == 1991 && period.toYear == 2020, onClick = { onChange(period.copy(fromYear = 1991, toYear = 2020)) }, label = { Text("1991–2020 (the standard normal)") })
        FilterChip(selected = period.fromYear == lo && period.toYear == year, onClick = { onChange(period.copy(fromYear = lo, toYear = year)) }, label = { Text("All, $lo–$year") })
    }
    Note("The archive reaches back to $lo. Years before $first are one more request per place, made when first chosen, then kept. $year runs to about five days ago.")
    Note("Months:")
    ChipRow {
        FilterChip(selected = period.months.isEmpty(), onClick = { onChange(period.copy(months = emptySet())) }, label = { Text("All year") })
        for (s in Season.entries) FilterChip(selected = period.months == s.months, onClick = { onSeason(period.copy(months = s.months)) }, label = { Text(seasonTitle(s, lat)) })
    }
    ChipRow {
        for (m in 1..12) FilterChip(
            selected = m in period.months,
            onClick = { onChange(period.copy(months = if (m in period.months) period.months - m else period.months + m)) },
            label = { Text(monthShort(m), maxLines = 1, softWrap = false) },
        )
    }
    // Exact dates win over the years while both are filled in; ✕ puts the years back.
    var from by remember(period.from) { mutableStateOf(period.from?.toString().orEmpty()) }
    var to by remember(period.to) { mutableStateOf(period.to?.toString().orEmpty()) }
    fun commit(f: String, t: String) {
        val a = runCatching { LocalDate.parse(f.trim()) }.getOrNull(); val b = runCatching { LocalDate.parse(t.trim()) }.getOrNull()
        if (a != null && b != null && !b.isBefore(a)) onChange(period.copy(from = a, to = b))
        else if (f.isBlank() && t.isBlank()) onChange(period.copy(from = null, to = null))
    }
    Note("Or exact dates (yyyy-mm-dd), say a heatwave:")
    Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        com.eumeter.look.EuOutlinedTextField(from, { from = it; commit(it, to) }, Modifier.weight(1f), singleLine = true, label = { Text("From") }, placeholder = { Text("2003-08-01") })
        Spacer(Modifier.width(8.dp))
        com.eumeter.look.EuOutlinedTextField(to, { to = it; commit(from, it) }, Modifier.weight(1f), singleLine = true, label = { Text("To") }, placeholder = { Text("2003-08-20") })
        if (period.from != null) IconBtn(com.eumeter.euweather.core.Glyph.BACK, "Back to the years", onClick = { from = ""; to = ""; onChange(period.copy(from = null, to = null)) })
    }
}

/** Every kept day of every place in the period, every quantity had, as rows. */
private fun dailyRows(places: List<PlaceDays>, period: Period, units: Units): Pair<List<TableCol>, List<List<TableCell>>> {
    val ms = Measure.entries.filter { m -> places.any { it.table.has(m) } }
    val cols = listOf(TableCol("date", "Date", numeric = false)) + (if (places.size > 1) listOf(TableCol("place", "Place", numeric = false)) else emptyList()) +
        ms.map { TableCol(it.id, it.short, units.unitOf(it.kind)) }
    val rows = ArrayList<List<TableCell>>()
    for (p in places) {
        val cols2 = ms.map { p.table.col(it) }
        for (i in daysIn(p.table, period)) {
            val d = p.table.dates[i]
            rows += listOf(TableCell(d.toString(), d.toEpochDay().toDouble())) + (if (places.size > 1) listOf(TableCell.label(p.name)) else emptyList()) +
                ms.mapIndexed { k, m -> val v = cols2[k][i]; TableCell.num(units.say(m.kind, v), if (v.isNaN()) Float.NaN else units.show(m.kind, v)) }
        }
    }
    return cols to rows
}

private fun sourceLines(places: List<Place>, loaded: Map<String, Loaded>): List<String> =
    listOf("euweather · ${OpenMeteo.ATTRIBUTION} (CC BY 4.0) · ERA5 reanalysis via the Open-Meteo archive") +
        places.mapNotNull { p -> loaded[p.key]?.let { l -> "${p.name}: grid point ${coords(l.table.gridLat, l.table.gridLon)}" + (if (l.table.elevation.isNaN()) "" else ", ${l.table.elevation.roundToInt()} m") } }
