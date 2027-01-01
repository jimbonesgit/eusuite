package com.eumeter.euweather

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.eumeter.common.EuDate
import com.eumeter.euweather.core.daysSaid
import com.eumeter.euweather.core.ARCHIVE_FIRST
import com.eumeter.euweather.core.ByHour
import com.eumeter.euweather.core.DayTable
import com.eumeter.euweather.core.Dist
import com.eumeter.euweather.core.GraphColors
import com.eumeter.euweather.core.HEAVY_DAY_MM
import com.eumeter.euweather.core.HEAVY_SNOW_CM
import com.eumeter.euweather.core.season
import com.eumeter.euweather.core.Kind
import com.eumeter.euweather.core.Measure
import com.eumeter.euweather.core.OpenMeteo
import com.eumeter.euweather.core.POOL
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.RAIN_DAY_MM
import com.eumeter.euweather.core.RainUnit
import com.eumeter.euweather.core.Recent
import com.eumeter.euweather.core.Season
import com.eumeter.euweather.core.TREND_MIN_YEARS
import com.eumeter.euweather.core.TableCell
import com.eumeter.euweather.core.TableCol
import com.eumeter.euweather.core.Units
import com.eumeter.euweather.core.VISIT_BASE
import com.eumeter.euweather.core.VISIT_EXTRA
import com.eumeter.euweather.core.VISIT_HOURS
import com.eumeter.euweather.core.VisitStats
import com.eumeter.euweather.core.WET_HOUR_MM
import com.eumeter.euweather.core.Window
import com.eumeter.euweather.core.WindowTrend
import com.eumeter.euweather.core.WindowYear
import com.eumeter.euweather.core.YearCurve
import com.eumeter.euweather.core.byHour
import com.eumeter.euweather.core.daylightHours
import com.eumeter.euweather.core.label
import com.eumeter.euweather.core.lacking
import com.eumeter.euweather.core.lackingWords
import com.eumeter.euweather.core.niceTicks
import com.eumeter.euweather.core.parseDayTable
import com.eumeter.euweather.core.recent
import com.eumeter.euweather.core.say
import com.eumeter.euweather.core.seasonWord
import com.eumeter.euweather.core.show
import com.eumeter.euweather.core.unitOf
import com.eumeter.euweather.core.visitStats
import com.eumeter.euweather.core.windowTrend
import com.eumeter.euweather.core.yAxis
import com.eumeter.euweather.core.yearCurve
import com.eumeter.look.EuLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * EXPLORE, BUILT ROUND A VISIT (Jim, 2026-12-23; the workings are core/Visit.kt). Under Explore's places stands
 * WHEN ([WhenChooser]): the whole year, as Explore always was, or a window of it: a visit's own dates, the next
 * two weeks, a season, a month. With a window chosen the page is [VisitPanel]: what those days were in each past
 * year the archive holds, the plain answer first (by day and by night, rain, sun and wind, how the last two weeks
 * were against the usual), then each year, the chance of a dry day or of snow date by date, where the window sits in
 * the year, then the depth in folds. Rain has as much room as temperature, and snow as much as rain. Every figure is
 * DRAWN (shared/FigurePlots.kt), its numbers a touch away (Jim, 2027-01-01). A SEASON begins with its years, each
 * winter one thing across New Year, and is never shown as months lit up in a year.
 *
 * WHAT IS ASKED OF THE NETWORK, and no more: the place's thirty years by the day, every daily column (the file Climate
 * keeps anyway: one request, kept for good, so a second window costs nothing; a file kept from before 2027-01-01 lacks
 * sunshine, wind and snowfall, and is filled up by one request more); the last fourteen days from the forecast service, kept three
 * hours. Only on a press: the years back to 1940, and ten years by the hour (rain by the time of day, humidity,
 * cloud). Every figure says how many days or years it rests on; the Source fold has each request and when it was made.
 */

/** "12 Jul". */
internal fun monthDay(month: Int, day: Int, locale: Locale): String = "$day ${Month.of(month).getDisplayName(TextStyle.SHORT_STANDALONE, locale)}"

/** A window in words: a month by its name, a season by its months (and its word at this latitude), else its two dates. */
internal fun windowWords(w: Window, lat: Double, locale: Locale): String {
    for (m in 1..12) if (w == Window.month(m)) return Month.of(m).getDisplayName(TextStyle.FULL_STANDALONE, locale)
    for (s in Season.entries) if (w == Window.season(s)) return seasonChip(s, lat, locale)
    return "${monthDay(w.fromMonth, w.fromDay, locale)} to ${monthDay(w.toMonth, w.toDay, locale)}"
}

/** "Summer, Jun to Aug" in the north; "Winter, Jun to Aug" in the south; "Jun to Aug" near the equator. */
internal fun seasonChip(s: Season, lat: Double, locale: Locale): String {
    val w = Window.season(s)
    fun mon(m: Int) = Month.of(m).getDisplayName(TextStyle.SHORT_STANDALONE, locale)
    val months = "${mon(w.fromMonth)} to ${mon(w.toMonth)}"
    return seasonWord(s, lat)?.let { "$it, $months" } ?: months
}

/**
 * A date as a person types it for a visit: 2027/07/12 (the family's way), 2027-07-12, or without the year, 07/12,
 * month first as in the full date: then the next such day from [today] on. Null when it is no date.
 */
internal fun visitDate(text: String, today: LocalDate): LocalDate? {
    val p = text.trim().split('/', '-', '.', ' ').filter { it.isNotBlank() }.map { it.toIntOrNull() ?: return null }
    return runCatching {
        when (p.size) {
            3 -> LocalDate.of(p[0], p[1], p[2])
            2 -> LocalDate.of(today.year, p[0], p[1]).let { if (it < today) LocalDate.of(today.year + 1, p[0], p[1]) else it }
            else -> null
        }
    }.getOrNull()
}


/** A chosen chip that lies off the side of its row (a season, a late month on a narrow phone) is brought into sight. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun Modifier.shownWhen(selected: Boolean): Modifier {
    val r = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    LaunchedEffect(selected) { if (selected) { androidx.compose.runtime.withFrameNanos { }; runCatching { r.bringIntoView() } } }
    return bringIntoViewRequester(r)
}

/** WHEN: the whole year, a visit's dates, the next two weeks, a season, a month. One tap each; the dates are typed. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WhenChooser(window: Window?, lat: Double, today: LocalDate, onWindow: (Window?) -> Unit, datesOpen: Boolean = false) {
    val locale = remember { Locale.getDefault() }
    val soon = remember(today) { Window.of(today, today.plusDays(13)) }
    val ready = remember(today) { listOfNotNull(soon) + Season.entries.map { Window.season(it) } + (1..12).map { Window.month(it) } }
    val own = window != null && window !in ready
    var dates by rememberSaveable { mutableStateOf(datesOpen) }
    Text("When", Modifier.padding(start = 16.dp, top = 6.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    ChipRow {
        FilterChip(selected = window == null, onClick = { dates = false; onWindow(null) }, label = { EuLabel("Whole year") })
        FilterChip(selected = own || dates, onClick = { dates = !dates }, label = { EuLabel(if (own && window != null) "A visit: ${windowWords(window, lat, locale)}" else "A visit: dates") })
        FilterChip(selected = window == soon, onClick = { dates = false; onWindow(soon) }, modifier = Modifier.shownWhen(window == soon), label = { EuLabel("Next 2 weeks") })
        for (s in Season.entries) FilterChip(selected = window == Window.season(s), onClick = { dates = false; onWindow(Window.season(s)) }, modifier = Modifier.shownWhen(window == Window.season(s)), label = { EuLabel(seasonChip(s, lat, locale)) })
    }
    ChipRow {
        for (m in 1..12) FilterChip(selected = window == Window.month(m), onClick = { dates = false; onWindow(Window.month(m)) }, modifier = Modifier.shownWhen(window == Window.month(m)), label = { EuLabel(Month.of(m).getDisplayName(TextStyle.SHORT_STANDALONE, locale)) })
    }
    if (dates) {
        // the dates as typed stay while the chooser is open; a window chosen before is offered as its next coming
        val begun = remember(window) { if (own && window != null) { val y = if (window.start(today.year) < today) today.year + 1 else today.year; window.start(y) to window.end(y) } else null }
        var from by rememberSaveable { mutableStateOf(begun?.first?.let { EuDate.date(it) }.orEmpty()) }
        var to by rememberSaveable { mutableStateOf(begun?.second?.let { EuDate.date(it) }.orEmpty()) }
        var wrong by remember { mutableStateOf<String?>(null) }
        fun commit(f: String, t: String) {
            val a = visitDate(f, today); val b = visitDate(t, a ?: today)
            wrong = when {
                f.isBlank() || t.isBlank() -> null
                a == null || b == null -> "A date reads like ${EuDate.date(today)}, or ${String.format(Locale.ROOT, "%02d/%02d", today.monthValue, today.dayOfMonth)} without its year."
                b < a -> "The last day is before the first."
                else -> null
            }
            if (a != null && b != null && b >= a) onWindow(Window.of(a, b))
        }
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            com.eumeter.look.EuOutlinedTextField(from, { from = it; commit(it, to) }, Modifier.weight(1f), singleLine = true, label = { Text("First day") }, placeholder = { Text(EuDate.date(today.plusDays(30))) })
            Spacer(Modifier.width(8.dp))
            com.eumeter.look.EuOutlinedTextField(to, { to = it; commit(from, it) }, Modifier.weight(1f), singleLine = true, label = { Text("Last day") }, placeholder = { Text(EuDate.date(today.plusDays(44))) })
        }
        wrong?.let { Text(it, Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        Note("Any length, a few days to months. The year typed only says which days of the year are meant: what is shown is how those days were in the past years.")
    }
}

/** The last fourteen days of [place] as the forecast service read them: kept three hours, then asked again; what is kept is used when it can't be. */
internal suspend fun loadRecent(store: Store, place: Place, fetch: Boolean): Triple<DayTable, Long, String?>? {
    val kept = withContext(Dispatchers.IO) { store.readKept(place, RECENT_KIND) }
    val had = kept?.let { k -> runCatching { parseDayTable(k.first) }.getOrNull() }
    if (had != null && kept != null && (System.currentTimeMillis() - kept.second < RECENT_STALE_MS || !fetch)) return Triple(had, kept.second, null)
    if (!fetch) return null
    return try {
        val json = withContext(Dispatchers.IO) { OpenMeteo.get(OpenMeteo.recentUrl(place)) }
        val got = parseDayTable(json)
        withContext(Dispatchers.IO) { store.keepAs(place, RECENT_KIND, json) }
        Triple(got, System.currentTimeMillis(), null)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        if (had != null && kept != null) Triple(had, kept.second, OpenMeteo.whyFailed(e)) else null
    }
}

private const val RECENT_KIND = "recent14"
private const val RECENT_STALE_MS = 3 * 3_600_000L

/** What the previews hand in so that nothing is read or asked: the last days, and when they were "fetched". */
/** How often it is wet (or snowing) at each hour of the day, and how much of it falls then; a tap reads the hour. */
@Composable
private fun HourShares(title: String, often: FloatArray, much: FloatArray, color: androidx.compose.ui.graphics.Color, oftenSaid: String, muchSaid: String, b: ByHour, units: Units, clock: (Int) -> String, key: String) {
    Text(title, Modifier.padding(start = 8.dp, top = 12.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
    var hour by rememberSaveable(key) { mutableStateOf<Int?>(null) }
    SlotChart(
        (0..23).map { Slot(if (it % 3 == 0) clock(it) else "", often[it] * 100f) }, hour, { i -> hour = i.takeIf { it != hour } },
        Kind.PERCENT, units, color, "$title: the share of hours $oftenSaid, by the hour of the day, in percent", bars = true, plain = true,
    )
    val k = hour
    if (k != null) Figures(listOf(Triple("${clock(k)} to ${clock(k + 1)}", "${percent(often[k])} of these hours", oftenSaid), Triple("In this hour", percent(much[k]), muchSaid)))
    else Note("In percent: the hours $oftenSaid, among ${b.hours} hours of these days, ${b.firstYear} to ${b.lastYear}, on the place's own clock.")
}

internal class VisitPreview(val lately: DayTable?, val latelyAt: Long = 0L, val older: Boolean = false, val hours: Boolean = false, val pickYear: Int? = null, val snowByDate: Boolean = false)

private fun Units.rainText(mm: Float): String = when {
    mm.isNaN() -> "–"
    rain == RainUnit.IN -> String.format(Locale.ROOT, "%.2f in", mm / 25.4f)
    mm < 9.95f -> String.format(Locale.ROOT, "%.1f mm", mm)
    else -> "${mm.roundToInt()} mm"
}

/** The same for snow: "10 cm", "4 in". */
private fun Units.snowLimit(cm: Float): String = if (rain == RainUnit.IN) "${(cm / 2.54f).roundToInt()} in" else "${cm.roundToInt()} cm"

/** A limit, as a rule states it: "1 mm", "10 mm" (an amount measured reads "1.0 mm"). */
private fun Units.limitText(mm: Float): String = if (rain == RainUnit.IN) String.format(Locale.ROOT, "%.2f in", mm / 25.4f) else if (mm == mm.roundToInt().toFloat()) "${mm.roundToInt()} mm" else "$mm mm"

private fun whole(v: Float): String = if (v.isNaN()) "–" else "${v.roundToInt()}"
private fun percent(share: Float): String = if (share.isNaN()) "–" else "${(share * 100).roundToInt()}%"
private fun hoursText(v: Float): String = if (v.isNaN()) "–" else String.format(Locale.ROOT, "%.1f h", v)

/**
 * THE ANSWER for [window] at the first of [where] (the others beside it, in one table). [preloaded] and [preview]
 * (the previews, the tests) skip every read and every request.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VisitPanel(
    store: Store, where: List<Place>, window: Window, today: LocalDate, preloaded: Map<String, Loaded>? = null,
    preview: VisitPreview? = null, openFolds: Boolean = false,
) {
    val p = where.firstOrNull() ?: return
    val scheme = MaterialTheme.colorScheme
    val colors = graphColors()
    val units = store.units
    val locale = remember { Locale.getDefault() }
    val host = LocalHost.current
    var got by remember(p.key) { mutableStateOf(preloaded?.get(p.key)) }
    var failed by remember(p.key) { mutableStateOf<String?>(null) }
    var busy by remember(p.key) { mutableStateOf<String?>(null) }
    var older by rememberSaveable(p.key) { mutableStateOf(preview?.older ?: false) }
    var hours by rememberSaveable(p.key) { mutableStateOf(preview?.hours ?: false) }
    if (preloaded == null) LaunchedEffect(p.key, older, hours) {
        var why: String? = null
        try {
            // the thirty years first (kept by Climate too), so the answer stands while the rest is asked for
            busy = if (got == null) "Getting $CLIMATE_YEARS years of daily weather for ${p.name}, once; they are kept after this." else null
            val base = loadDays(store, p, today, extras = false, older = false, fetch = true, why = { why = it })
            if (base != null && (got == null || got?.table?.has(Measure.SUN) != true)) got = base
            if (base != null) {
                busy = when { hours && got?.hours == null -> "Getting ten years of hours for ${p.name}: one larger request, once…"; older -> "Getting the years back to ${ARCHIVE_FIRST.year}, once…"; else -> null }
                val full = loadDays(store, p, today, extras = true, older = older, fetch = true, hourly = hours)
                if (full != null) got = full
            }
            failed = if (got != null) null else "The past of ${p.name} couldn't be fetched (${why ?: "no connection"}), and nothing is kept for it on this ${host.device} yet. Places looked at before still open from what is kept."
        } catch (e: CancellationException) { throw e } catch (e: Exception) { if (got == null) failed = "The past of ${p.name} couldn't be read." }
        busy = null
    }
    val table = got?.table
    val firstYear = if (older) ARCHIVE_FIRST.year else today.year - CLIMATE_YEARS
    val stats by produceState<VisitStats?>(null, table, window, firstYear) { value = table?.let { t -> withContext(Dispatchers.Default) { visitStats(t, window, firstYear, today.year) } } }
    val curve by produceState<YearCurve?>(null, table) { value = table?.let { t -> withContext(Dispatchers.Default) { yearCurve(t, today.year - CLIMATE_YEARS, today.year - 1) } } }
    // the last two weeks, beside the same dates of the thirty years (never of the older ones: one yardstick)
    var latelyAt by remember(p.key) { mutableStateOf(preview?.latelyAt ?: 0L) }
    var latelyWhy by remember(p.key) { mutableStateOf<String?>(null) }
    var latelyLacks by remember(p.key) { mutableStateOf<String?>(null) }
    val lately by produceState<Recent?>(null, table, p.key) {
        val t = table ?: return@produceState
        val days = preview?.lately ?: if (preloaded != null) null else loadRecent(store, p, fetch = true)?.also { latelyAt = it.second; latelyWhy = it.third }?.first
        value = days?.let { d -> withContext(Dispatchers.Default) { recent(d, t, today, today.year - CLIMATE_YEARS, today.year - 1) } }
        if (days == null && preloaded == null) latelyWhy = "not had"
        // an answer that came without one of its columns: said, never a crash and never a nought in its place
        latelyLacks = days?.let { lackingWords("The forecast service's", it.lacking(VISIT_BASE)) }
    }
    val byHours by produceState<ByHour?>(null, got?.hours, window) { value = got?.hours?.let { h -> withContext(Dispatchers.Default) { byHour(h, window) } } }

    Column(Modifier.fillMaxWidth()) {
        SelectionContainer {
            Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)) {
                Text("${p.name}, ${windowWords(window, p.lat, locale)}", style = MaterialTheme.typography.titleLarge, color = scheme.onBackground)
                val s = stats
                if (s != null && s.years.isNotEmpty()) Text(
                    "${daysSaid(s.length)}, as ${if (s.length == 1) "it was" else "they were"} in ${s.years.size} years, ${s.firstYear} to ${s.lastYear}" + (if (s.leftOut > 0) " (${s.leftOut} left out: under 90% of the days known)" else "") + ".",
                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                )
            }
        }
        busy?.let { Note(it) }
        failed?.let { SelectionContainer { Text(it, Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyMedium, color = scheme.error) } }
        got?.problems?.takeIf { it.isNotEmpty() }?.let { pr ->
            val kept = got?.sources?.minOfOrNull { it.third }
            Note("Not everything could be fetched just now (${pr.joinToString("; ")}). What is shown is from what is kept on this ${host.device}" + (kept?.let { ", fetched ${stamp(it)}" } ?: "") + ".")
        }
        // A column asked for and not in the answer (a name the service changed): what rests on it is left out, and said.
        val extrasIn = got?.sources?.any { "wet hours" in it.first || "every daily column" in it.first } == true && table?.has(Measure.SNOW) == true
        val baseLacks = table?.lacking(VISIT_BASE).orEmpty()
        val extraLacks = if (extrasIn) table?.lacking(VISIT_EXTRA).orEmpty() else emptyList()
        val hourLacks = got?.hours?.lacking(VISIT_HOURS).orEmpty()
        lackingWords("The archive's", baseLacks)?.let { Note("$it. A visit is read from the day's high, its low and what fell, all three, so it can't be shown for ${p.name} until the answer holds them.") }
        if (baseLacks.isEmpty()) lackingWords("The archive's", extraLacks)?.let { Note("$it. What rests on ${if (extraLacks.size == 1) "it" else "them"} is left out below; the rest stands.") }
        lackingWords("The archive's hourly", hourLacks)?.let { Note("$it. What rests on ${if (hourLacks.size == 1) "it" else "them"} is left out of the time of day.") }
        val s = stats
        if (s == null) { if (table != null) Note("Reading the years…"); return@Column }
        if (baseLacks.isNotEmpty()) return@Column
        if (s.years.isEmpty()) { Note("No past year has these days whole in what is kept for ${p.name}" + (if (s.leftOut > 0) " (${s.leftOut} years have under 90% of them)" else "") + "."); return@Column }
        val n = s.years.size
        val span = "${s.firstYear} to ${s.lastYear}"

        val hi = s.highs; val lo = s.lows
        val season = window.season()
        val named = windowWords(window, p.lat, locale)
        var picked by rememberSaveable(window.code, p.key) { mutableStateOf(preview?.pickYear) }
        // ── A SEASON IS ITS YEARS: every winter as one thing, before anything else (Jim, 2027-01-01). ──
        if (season != null) {
            Text("Every ${seasonWord(season, p.lat)?.lowercase() ?: "year"}, ${s.years.first().label} to ${s.years.last().label}", Modifier.padding(start = 8.dp, top = 6.dp), style = MaterialTheme.typography.titleSmall, color = scheme.onBackground)
            WindowYears(s, units, picked, { picked = it }, "$named, each year")
        }

        // ── THE PLAIN ANSWER: by day and by night, rain, snow, sun and wind, lately; each drawn. ──
        fun ink(m: Measure) = measureColor(m, colors)
        if (hi != null && lo != null) {
            Answer("Temperature", "By day ${units.temp(hi.p25)} to ${units.temp(hi.p75)}, by night ${units.temp(lo.p25)} to ${units.temp(lo.p75)}")
            val hot = s.years.maxByOrNull { it.hottest }; val cold = s.years.minByOrNull { it.coldest }
            SpreadPlot(listOf(
                SpreadRow("By day", Kind.TEMP, ink(Measure.HIGH), hi, maxSaid = hot?.hottestOn?.let(EuDate::date).orEmpty()),
                SpreadRow("By night", Kind.TEMP, ink(Measure.LOW), lo, minSaid = cold?.coldestOn?.let(EuDate::date).orEmpty()),
            ), units)
            Note("$SPREAD_KEY Here: ${hi.n} days.")
        }
        val length = s.length.toFloat()
        s.spread { it.rain }?.let { totals ->
            val wetDays = s.spread { it.rainDays.toFloat() }!!
            if (totals.max <= 0f) Answer("Rain", "None: not a day with rain in $n years")
            else {
                Answer("Rain", "On ${whole(wetDays.p50)} of the ${daysSaid(s.length)}, ${units.rainText(totals.p50)} in all")
                SpreadPlot(listOfNotNull(s.row("In all", Kind.RAIN, ink(Measure.RAIN)) { it.rain }), units, zero = true)
                SpreadPlot(listOfNotNull(s.row("Rain days", Kind.COUNT, ink(Measure.RAIN)) { it.rainDays.toFloat() }), units, zero = true, top = length)
                val heavy = s.years.sumOf { it.heavyDays }
                SharesBar("Of all the days", listOf(
                    Share("dry", s.dryDays, colors.muted.copy(alpha = 0.35f)), Share("rain", s.days - s.dryDays - heavy, ink(Measure.RAIN).copy(alpha = 0.6f)), Share("heavy, ${units.limitText(HEAVY_DAY_MM)} or more", heavy, ink(Measure.RAIN)),
                ))
            }
        }
        // Snow is asked about as often as rain where there is any, and found as easily (Jim, 2027-01-01).
        s.snowYears?.let { k ->
            val any = s.spread { if (it.snowDays < 0) Float.NaN else it.snow }; val snowDays = s.spread { if (it.snowDays < 0) Float.NaN else it.snowDays.toFloat() }
            if (k == 0 || any == null || snowDays == null) Answer("Snow", "None on these days in $n years")
            else {
                Answer("Snow", (if (snowDays.p50 < 0.5f) "None in most years, some in $k of $n" else "On ${whole(snowDays.p50)} of the ${daysSaid(s.length)}, ${units.snow(any.p50)} in all") + (if (k < n && snowDays.p50 >= 0.5f) ". Some in $k of $n years" else ""))
                SpreadPlot(listOfNotNull(s.row("In all", Kind.SNOW, ink(Measure.SNOW)) { it.snow }), units, zero = true)
                SpreadPlot(listOfNotNull(s.row("Snow days", Kind.COUNT, ink(Measure.SNOW)) { it.snowDays.toFloat() }), units, zero = true, top = length)
                val heavy = s.years.sumOf { it.heavySnowDays.coerceAtLeast(0) }
                SharesBar("Of all the days", listOf(
                    Share("no snow", s.snowKnown - s.snowed, colors.muted.copy(alpha = 0.35f)), Share("snow", s.snowed - heavy, ink(Measure.SNOW).copy(alpha = 0.6f)), Share("${units.snowLimit(HEAVY_SNOW_CM)} or more", heavy, ink(Measure.SNOW)),
                ))
            }
        }
        val sun = s.spread { it.sun }; val wind = s.spread { it.wind }
        val light0 = daylightHours(p.lat, window.start(2023)); val light1 = daylightHours(p.lat, window.end(2023))
        // the longest or the shortest day may lie inside the window: daylight is drawn from its least to its most
        val light = generateSequence(window.start(2023)) { it.plusDays(1) }.takeWhile { it <= window.end(2023) }.map { daylightHours(p.lat, it) }.toList()
        val lightRow = SpreadRow("Daylight", Kind.HOURS, colors.warmB, range = light.min() to light.max(), minSaid = "least", maxSaid = "most", head = "${hoursText(light0)} › ${hoursText(light1)}")
        Answer("Sun and wind", if (sun != null || wind != null) listOfNotNull(sun?.let { "${hoursText(it.p50)} of sunshine a day" }, wind?.let { "the day's strongest wind ${units.wind(it.p50)}" }).joinToString(", ").replaceFirstChar { it.uppercase() } else "Daylight ${hoursText(light0)} at the start, ${hoursText(light1)} at the end")
        SpreadPlot(listOfNotNull(s.row("Sunshine a day", Kind.HOURS, ink(Measure.SUN)) { it.sun }, lightRow), units, zero = true)
        SpreadPlot(listOfNotNull(
            s.row("The day's strongest wind, on average", Kind.WIND, ink(Measure.WIND)) { it.wind },
            s.row(if (s.length == 1) "The strongest gust" else "The strongest gust of the ${s.length} days", Kind.WIND, ink(Measure.GUST)) { it.gust },
        ), units, zero = true)
        if (sun == null && wind == null) Note(if (table?.has(Measure.SUN) == true) "Sunshine and wind were not in the archive's answer." else "Sunshine, wind and snowfall are one request more; they are shown once it has come.")
        LatelyAnswer(lately, latelyAt, latelyWhy, units, preloaded != null && preview?.lately == null, latelyLacks)

        // ── EACH YEAR: every quantity in its lane on the same years; a tap reads one year down through them all. ──
        if (season == null) {
            Text("Each year", Modifier.padding(start = 8.dp, top = 14.dp), style = MaterialTheme.typography.titleSmall, color = scheme.onBackground)
            WindowYears(s, units, picked, { picked = it }, "$named, each year")
        }

        // ── DATE BY DATE: the chance of a dry day, and of snow (windows up to four months; longer ones read by the month below). ──
        if (s.byDate.size in 2..124) {
            Text("Date by date", Modifier.padding(start = 8.dp, top = 14.dp), style = MaterialTheme.typography.titleSmall, color = scheme.onBackground)
            var ofSnow by rememberSaveable(window.code, p.key) { mutableStateOf(preview?.snowByDate ?: false) }
            var day by rememberSaveable(window.code, p.key) { mutableStateOf<Int?>(null) }
            val snowing = s.snowed > 0
            if (snowing) ChipRow {
                FilterChip(selected = !ofSnow, onClick = { ofSnow = false }, label = { EuLabel("A dry day") })
                FilterChip(selected = ofSnow, onClick = { ofSnow = true }, label = { EuLabel("Snow") })
            } else Note("The chance of a dry day.")
            val snow = ofSnow && snowing
            SlotChart(
                s.byDate.mapIndexed { i, c -> Slot(if (i == 0 || c.day == 1) monthDay(c.month, c.day, locale) else if (c.day % 5 == 0) "${c.day}" else "", (if (snow) c.snowShare else c.share) * 100f) },
                day, { i -> day = i.takeIf { it != day } }, Kind.PERCENT, units, ink(if (snow) Measure.SNOW else Measure.RAIN),
                if (snow) "Share of days with fresh snow, each date of the window, in percent" else "Share of days under ${units.limitText(RAIN_DAY_MM)}, each date of the window, in percent", bars = true, plain = true,
            )
            val c = day?.let { s.byDate.getOrNull(it) }
            if (c != null) Figures(listOf(
                Triple(monthDay(c.month, c.day, locale), if (snow) "snow in ${c.snowed} of ${c.snowKnown} years" else "dry in ${c.dry} of ${c.years} years", ""),
                Triple("With the $POOL days either side", percent(if (snow) c.snowShare else c.share), if (snow) "${c.pooledSnowed} of ${c.pooledSnowKnown} days" else "${c.pooledDry} of ${c.pooledDays} days"),
            )) else Note("In percent of the days ${if (snow) "with any fresh snow" else "under ${units.limitText(RAIN_DAY_MM)}"}: each date with the $POOL days either side, in $n years. Tap a date for its count.")
        }

        // ── WHERE IT SITS IN THE YEAR: for a visit's dates or a month. Which months a season is, everyone knows. ──
        if (season == null) curve?.let { c ->
            Text("Where it sits in the year", Modifier.padding(start = 8.dp, top = 14.dp), style = MaterialTheme.typography.titleSmall, color = scheme.onBackground)
            val snowy = c.snow.any { !it.isNaN() && it >= 0.5f }
            YearStrip(c, window, units, colors, { m -> Month.of(m).getDisplayName(TextStyle.NARROW_STANDALONE, locale) }, Modifier.fillMaxWidth().height(if (snowy) 300.dp else 230.dp).padding(top = 4.dp))
            Note("Each month's usual low to its usual high, then its usual rain${if (snowy) " and its usual snow" else ""} in all, ${c.firstYear} to ${c.lastYear}. The marked band is $named.")
        }

        // ── THE DEPTH, a fold each. ──
        Spacer(Modifier.height(8.dp))
        val wantHours: @Composable (String, String) -> Unit = { word, what ->
            if (preloaded == null || preview != null) {
                FilledTonalButton(onClick = { hours = true }, enabled = !hours, modifier = Modifier.padding(start = 8.dp, top = 8.dp)) { EuLabel(if (hours) "Getting the hours…" else word) }
                Note("One larger request, once: ten years of this place by the hour ($what). Kept after that.")
            }
        }
        fun clock(h: Int) = clockText(h % 24, 0, host.is24Hour)
        val h = byHours
        Fold("Rain, closer", rainSummary(s, units), key = "visit-rain", initiallyOpen = openFolds) {
            val top = s.years.filter { it.heaviestOn != null && it.heaviest > 0f }.maxByOrNull { it.heaviest }
            s.rainDayAmounts?.let { am ->
                SpreadPlot(listOfNotNull(
                    SpreadRow("What a rain day brings", Kind.RAIN, ink(Measure.RAIN), am, maxSaid = top?.heaviestOn?.let(EuDate::date).orEmpty()),
                    s.row("The wettest day of each year", Kind.RAIN, ink(Measure.RAIN), on = { it.heaviestOn }) { it.heaviest },
                ), units, zero = true)
            }
            SpreadPlot(listOfNotNull(
                s.row("Days that brought half of it", Kind.COUNT, ink(Measure.RAIN)) { it.halfDays.toFloat() }?.takeIf { it.dist!!.max >= 1f },
                s.row("Heavy days, ${units.limitText(HEAVY_DAY_MM)} or more", Kind.COUNT, ink(Measure.RAIN)) { it.heavyDays.toFloat() },
                s.row("Longest run of rain days", Kind.COUNT, ink(Measure.RAIN)) { it.wetRun.toFloat() },
                s.row("Longest run of dry days", Kind.COUNT, colors.muted) { it.dryRun.toFloat() },
            ), units, zero = true)
            if (h != null) HourShares("Rain by the time of day", h.wetShare, h.rainShare, ink(Measure.RAIN), "with ${units.limitText(WET_HOUR_MM)} or more", "of all the rain", h, units, ::clock, window.code + p.key)
            else wantHours("Rain by the time of day", "rain, snow, humidity, cloud")
        }
        if (s.snowed > 0) Fold("Snow, closer", s.snowDayAmounts?.let { "A snow day brings ${units.snow(it.p50)} (the median of ${it.n})" }.orEmpty(), key = "visit-snow", initiallyOpen = openFolds) {
            val top = s.years.filter { it.snowiestOn != null }.maxByOrNull { it.snowiest }
            SpreadPlot(listOfNotNull(
                SpreadRow("What a snow day brings", Kind.SNOW, ink(Measure.SNOW), s.snowDayAmounts, maxSaid = top?.snowiestOn?.let(EuDate::date).orEmpty()),
                s.row("The snowiest day of each year", Kind.SNOW, ink(Measure.SNOW), on = { it.snowiestOn }) { it.snowiest },
            ), units, zero = true)
            SpreadPlot(listOfNotNull(
                s.row("Days with ${units.snowLimit(HEAVY_SNOW_CM)} or more", Kind.COUNT, ink(Measure.SNOW)) { it.heavySnowDays.toFloat() },
                s.row("Longest run of snow days", Kind.COUNT, ink(Measure.SNOW)) { it.snowRun.toFloat() },
            ), units, zero = true)
            if (h != null && h.snowingShare.any { it > 0f }) HourShares("Snow by the time of day", h.snowingShare, h.snowShare, ink(Measure.SNOW), "with fresh snow", "of all the snow", h, units, ::clock, "snow" + window.code + p.key)
            else if (h == null) wantHours("Snow by the time of day", "rain, snow, humidity, cloud")
        }
        Fold("Temperature, closer", s.years.maxByOrNull { it.hottest }?.let { "Hottest day ${units.temp(it.hottest)}, coldest night ${units.temp(s.years.minOf { y -> y.coldest })}" }.orEmpty(), key = "visit-temp", initiallyOpen = openFolds) {
            SpreadPlot(listOfNotNull(
                s.row("The hottest day of each year", Kind.TEMP, ink(Measure.HIGH), on = { it.hottestOn }) { it.hottest },
                s.row("By day, each year's average", Kind.TEMP, ink(Measure.HIGH)) { it.high },
                s.row("By night, each year's average", Kind.TEMP, ink(Measure.LOW)) { it.low },
                s.row("The coldest night of each year", Kind.TEMP, ink(Measure.LOW), on = { it.coldestOn }) { it.coldest },
            ), units)
        }
        if (h != null || preloaded == null || preview != null) Fold("Humidity and cloud", h?.let { b -> listOfNotNull(b.mean(b.humidity).takeIf { !it.isNaN() }?.let { "humidity ${it.roundToInt()}%" }, b.mean(b.cloud).takeIf { !it.isNaN() }?.let { "cloud ${it.roundToInt()}%" }).joinToString(" · ") }.orEmpty().ifEmpty { "Through the day" }, key = "visit-air", initiallyOpen = openFolds) {
            if (h == null) wantHours("Humidity and cloud", "rain, snow, humidity, cloud")
            else {
                var hour by rememberSaveable(window.code, p.key) { mutableStateOf<Int?>(null) }
                LanesPlot((0..23).map { if (it % 6 == 0) clock(it) else "" }, listOf(
                    Lane("Humidity", Kind.PERCENT, ink(Measure.HUMID), h.humidity, bars = false), Lane("Sky covered by cloud", Kind.PERCENT, ink(Measure.CLOUD), h.cloud, bars = false),
                ).filter { l -> l.value.any { !it.isNaN() } }, hour, { i -> hour = i.takeIf { it != hour } }, units, "By the hour of the day. Tap an hour.")
                hour?.let { k -> Figures(listOf(Triple(clock(k), "humidity ${whole(h.humidity[k])}%", ""), Triple("", "cloud ${whole(h.cloud[k])}%", ""))) }
                Note("Averages of ${h.hours} hours of these days, ${h.firstYear} to ${h.lastYear}, on the place's own clock.")
            }
        }
        Fold("Across the years", trendSummary(windowTrend(s.years) { it.high }, windowTrend(s.years) { it.rain }, if (s.snowed > 0) windowTrend(s.years) { it.snow } else null), key = "visit-years", initiallyOpen = openFolds) {
            val at = s.years.indexOfFirst { it.year == picked }.takeIf { it >= 0 }
            LanesPlot(s.years.map { if (it.year % (if (n > 50) 10 else 5) == 0) it.label else "" }, windowLanes(s, more = true), at, { i -> picked = s.years[i].year.takeIf { it != picked } }, units, "$named, each year. Tap a year.")
            at?.let { Text(s.years[it].label, Modifier.padding(start = 8.dp, top = 8.dp), style = MaterialTheme.typography.titleSmall, color = scheme.onSurface); Figures(yearFigures(s.years[it], units)) }
            Note("A whole line: a trend the years bear out. A faint broken one: the years scatter too much to claim it (how that is judged is under Source).")
            if (!older && (preloaded == null || preview != null)) {
                FilledTonalButton(onClick = { older = true }, modifier = Modifier.padding(start = 8.dp, top = 6.dp)) { EuLabel("Look back to ${ARCHIVE_FIRST.year}") }
                Note("One request more, once: the years before ${today.year - CLIMATE_YEARS}. Everything on this page is then counted over all of them.")
            } else if (older) FilledTonalButton(onClick = { older = false }, modifier = Modifier.padding(start = 8.dp, top = 6.dp)) { EuLabel("Back to the last $CLIMATE_YEARS years") }
            val made = remember(s, units) { yearRows(s, units) }
            DataTable("visit-years-${window.code}", "${p.name}, ${windowWords(window, p.lat, locale)}, year by year", made.first, made.second, first = 64.dp,
                hiddenAtFirst = setOf("heavy", "most", "half", "dry", "wet", "hot", "cold", "sun", "wind", "gust", "snowmost") + if (s.snowed > 0) emptySet() else setOf("snow", "snowdays"),
                about = listOf("euweather · ${p.name}, ${windowWords(window, p.lat, locale)}, $span · ERA5 reanalysis via the Open-Meteo archive (${OpenMeteo.ATTRIBUTION}, CC BY 4.0)"))
            Note("More columns under ⋯: heavy days, the wettest day, the days that held half the rain, the longest dry and wet runs, the hottest and coldest, sunshine, wind, the snowiest day.")
        }
        if (where.size > 1) Fold("Side by side", where.joinToString(" · ") { it.name }, key = "visit-beside", initiallyOpen = true) {
            Beside(store, where, window, today, firstYear, preloaded, got, units)
        }
        Fold("Source", "Open-Meteo archive · ERA5 reanalysis · $n years", key = "visit-source", initiallyOpen = false) {
            val t = got?.table
            Facts(
                listOfNotNull(
                    "What the figures are" to "For each year, the days of the window as the archive has them: the day's high (by day), its low (by night), all that fell (rain and melted snow together, in millimetres of water). A rain day has ${units.limitText(RAIN_DAY_MM)} or more, a heavy day ${units.limitText(HEAVY_DAY_MM)} or more. A snow day has any fresh snow; snow is counted in centimetres as it lay, and its water is in the rain too. A year with under 90% of the window's days known is left out and counted. \"The middle half\" runs from the 25th to the 75th percentile; \"nine in ten\" from the 10th to the 90th.",
                    t?.let { p.name to "Asked for ${coords(p.lat, p.lon)}; the archive's grid point is ${coords(it.gridLat, it.gridLon)}" + (if (it.elevation.isNaN()) "" else ", ${it.elevation.roundToInt()} m above sea level") + " · ${it.size} days kept, ${it.firstDate?.let(EuDate::date)} to ${it.lastDate?.let(EuDate::date)}" },
                ) + got?.sources.orEmpty().map { (what, url, fetched) -> what to "$url\nfetched ${stamp(fetched)}; kept on this ${host.device} since, and not asked for again" } +
                    listOfNotNull(
                        if (lately != null) "The last 14 days" to "${OpenMeteo.recentUrl(p)}\nfetched ${stamp(latelyAt)}; kept three hours. The forecast models' own reading of the days just gone (Open-Meteo's best match), not a station's record and not the reanalysis, which arrives about a week late." else null,
                        "A trend" to "A straight line by least squares through the years' figures. It is said to hold only with $TREND_MIN_YEARS years or more and a slope that chance alone would give in fewer than one set of years in twenty (the ordinary two-sided test, the years taken as independent)." + listOfNotNull(
                            trendRead("By day", windowTrend(s.years) { it.high }), trendRead("By night", windowTrend(s.years) { it.low }), trendRead("Rain", windowTrend(s.years) { it.rain }), if (s.snowed > 0) trendRead("Snow", windowTrend(s.years) { it.snow }) else null,
                        ).joinToString(""),
                        "Daylight" to "Sunrise to sunset, worked out from the latitude (${String.format(Locale.ROOT, "%.1f", abs(p.lat))}°${if (p.lat >= 0) "N" else "S"}), not fetched.",
                        "What it is" to "ERA5 reanalysis via the Open-Meteo archive (${OpenMeteo.ATTRIBUTION}, CC BY 4.0): the weather of the model's grid square, worked back from every observation there was. Not a station's readings: a shower a rain gauge caught can be missing or spread thin, and a hilltop or a shore inside the square differs from its average.",
                    ),
            )
        }
    }
}

/** One part of the plain answer: what it is about, the answer, and what it rests on. All of it can be selected. */
@Composable
private fun Answer(label: String, main: String, small: String = "") {
    SelectionContainer {
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(top = 12.dp, bottom = 2.dp).semantics(mergeDescendants = true) {}) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(main, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)
            if (small.isNotBlank()) Text(small, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** THE LAST TWO WEEKS as they were, beside the same dates of the past years. */
@Composable
private fun LatelyAnswer(r: Recent?, fetchedAt: Long, why: String?, units: Units, silent: Boolean, lacks: String? = null) {
    if (r == null) {
        if (lacks != null) { Answer("Lately", "The last two weeks can't be shown", "$lacks. They are read from the day's high, its low and what fell, all three; the past years above stand without them."); return }
        if (!silent && why != null) Answer("Lately", "The last two weeks couldn't be fetched", "They come from the forecast service (one small request, kept three hours). With no connection and nothing kept, there is nothing to show here; the past years above are from what is kept.")
        return
    }
    val w = r.was; val u = r.usual
    val colors = graphColors()
    val wetWord = when { r.of < 10 -> ""; r.wetterThan >= r.of * 0.8f -> "Wetter than usual"; r.wetterThan <= r.of * 0.2f -> "Drier than usual"; else -> "About as wet as usual" }
    Answer(
        "Lately: ${EuDate.date(w.start)} to ${EuDate.date(w.end)}",
        listOf("By day ${units.temp(w.high)}, by night ${units.temp(w.low)}", "${units.rainText(w.rain)} on ${w.rainDays} of ${w.days} days").joinToString(", ") + (if (w.snowDays > 0) ", ${units.snow(w.snow)} of snow" else "") + (if (wetWord.isNotEmpty()) ". $wetWord" else ""),
    )
    // these two weeks as a dot among the same dates of the past years
    SpreadPlot(listOfNotNull(
        u.row("By day", Kind.TEMP, measureColor(Measure.HIGH, colors), w.high, "lately") { it.high },
        u.row("By night", Kind.TEMP, measureColor(Measure.LOW, colors), w.low, "lately") { it.low },
    ), units)
    SpreadPlot(listOfNotNull(u.row("Rain", Kind.RAIN, measureColor(Measure.RAIN, colors), w.rain, "lately") { it.rain }), units, zero = true)
    if (w.snowDays > 0 || u.snowed > 0) SpreadPlot(listOfNotNull(u.row("Snow", Kind.SNOW, measureColor(Measure.SNOW, colors), w.snow, "lately") { it.snow }), units, zero = true)
    Note("Warmer than ${r.warmerThan} and wetter than ${r.wetterThan} of the ${r.of} past years on the same dates. Two sources, a degree or a few millimetres apart by themselves: lately is the forecast models' reading, the past years the reanalysis." + (if (why != null && fetchedAt > 0) " Kept from ${stamp(fetchedAt)}; a newer one couldn't be had ($why)." else ""))
}

private fun rainSummary(s: VisitStats, units: Units): String {
    val a = s.rainDayAmounts ?: return "No rain day in ${s.years.size} years"
    return "A rain day brings ${units.rainText(a.p50)} (the median of ${a.n})"
}

private fun trendSummary(temp: WindowTrend?, rain: WindowTrend?, snow: WindowTrend?): String = listOfNotNull(
    temp?.let { if (it.holds) "By day: ${if (it.perDecade > 0) "warming" else "cooling"}" else "By day: no trend to claim" },
    rain?.let { if (it.holds) "rain: ${if (it.perDecade > 0) "rising" else "falling"}" else "rain: none to claim" },
    snow?.let { if (it.holds) "snow: ${if (it.perDecade > 0) "rising" else "falling"}" else "snow: none to claim" },
).joinToString(" · ")

/** A trend's own numbers, for the Source: " By day: r = 0.42 over 30 years." */
private fun trendRead(what: String, t: WindowTrend?): String? = t?.let { " $what: r = ${String.format(Locale.ROOT, "%.2f", it.r)} over ${it.n} years, ${it.firstYear} to ${it.lastYear}." }

/** Every year of the window as a table: the figures the sentences are read from. */
private fun yearRows(s: VisitStats, units: Units): Pair<List<TableCol>, List<List<TableCell>>> {
    fun num(kind: Kind, v: Float) = TableCell.num(units.say(kind, v), if (v.isNaN()) Float.NaN else units.show(kind, v))
    fun count(v: Int) = if (v < 0) TableCell("–") else TableCell.num("$v", v.toFloat())
    val t = units.unitOf(Kind.TEMP); val r = units.unitOf(Kind.RAIN); val w = units.unitOf(Kind.WIND); val sn = units.unitOf(Kind.SNOW)
    val cols = listOf(
        TableCol("year", "Year", numeric = false), TableCol("day", "By day", t), TableCol("night", "By night", t), TableCol("rain", "Rain", r), TableCol("days", "Rain days"),
        TableCol("heavy", "Heavy days"), TableCol("most", "Wettest day", r), TableCol("half", "Days for half"), TableCol("dry", "Dry run"), TableCol("wet", "Wet run"),
        TableCol("hot", "Hottest", t), TableCol("cold", "Coldest", t), TableCol("sun", "Sun a day", "h"), TableCol("wind", "Wind", w), TableCol("gust", "Gust", w),
        TableCol("snow", "Snow", sn), TableCol("snowdays", "Snow days"), TableCol("snowmost", "Snowiest day", sn),
    )
    val rows = s.years.reversed().map { y ->
        listOf(
            TableCell.label(y.label), num(Kind.TEMP, y.high), num(Kind.TEMP, y.low), num(Kind.RAIN, y.rain), count(y.rainDays),
            count(y.heavyDays), num(Kind.RAIN, y.heaviest), count(y.halfDays), count(y.dryRun), count(y.wetRun),
            num(Kind.TEMP, y.hottest), num(Kind.TEMP, y.coldest), num(Kind.HOURS, y.sun), num(Kind.WIND, y.wind), num(Kind.WIND, y.gust),
            num(Kind.SNOW, y.snow), count(y.snowDays), num(Kind.SNOW, y.snowiest),
        )
    }
    return cols to rows
}

/** The places compared, one row each: the same window, the same years, the same figures. */
@Composable
private fun Beside(store: Store, where: List<Place>, window: Window, today: LocalDate, firstYear: Int, preloaded: Map<String, Loaded>?, first: Loaded?, units: Units) {
    val all by produceState<List<Pair<Place, VisitStats>>?>(null, where.map { it.key }, window, firstYear, first) {
        val out = ArrayList<Pair<Place, VisitStats>>()
        for ((i, q) in where.withIndex()) {
            val l = if (i == 0) first else preloaded?.get(q.key) ?: if (preloaded != null) null else try { loadDays(store, q, today, extras = true, older = false, fetch = true) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
            val t = l?.table ?: continue
            out += q to withContext(Dispatchers.Default) { visitStats(t, window, firstYear, today.year) }
            value = out.toList()
        }
        value = out.toList()
    }
    val rows = all
    if (rows == null) { Note("Getting the other places' years, once each…"); return }
    val missing = where.filter { q -> rows.none { it.first.key == q.key } }
    val t = units.unitOf(Kind.TEMP); val r = units.unitOf(Kind.RAIN)
    fun num(kind: Kind, v: Float?) = if (v == null) TableCell("–") else TableCell.num(units.say(kind, v), units.show(kind, v))
    // each place a line, the quantities one under the other, every place on the same scale
    val colors = graphColors()
    @Composable fun part(title: String, zero: Boolean, of: (Place, VisitStats) -> SpreadRow?) {
        val made = rows.mapNotNull { (q, s) -> of(q, s) }
        if (made.isEmpty()) return
        Text(title, Modifier.padding(start = 8.dp, top = 12.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
        SpreadPlot(made, units, zero = zero)
    }
    fun ink(m: Measure) = measureColor(m, colors)
    part("By day", false) { q, s -> s.highs?.let { SpreadRow(q.name, Kind.TEMP, ink(Measure.HIGH), it) } }
    part("By night", false) { q, s -> s.lows?.let { SpreadRow(q.name, Kind.TEMP, ink(Measure.LOW), it) } }
    part("Rain in all", true) { q, s -> s.row(q.name, Kind.RAIN, ink(Measure.RAIN)) { it.rain } }
    if (rows.any { it.second.snowed > 0 }) part("Snow in all", true) { q, s -> s.row(q.name, Kind.SNOW, ink(Measure.SNOW)) { it.snow } }
    part("Sunshine a day", true) { q, s -> s.row(q.name, Kind.HOURS, ink(Measure.SUN)) { it.sun } }
    DataTable(
        "visit-beside-${window.code}", "Side by side", listOf(
            TableCol("place", "Place", numeric = false), TableCol("day", "Day", t), TableCol("night", "Night", t), TableCol("days", "Wet", "days"), TableCol("rain", "Rain", r),
            TableCol("snow", "Snow", units.unitOf(Kind.SNOW)), TableCol("snowdays", "Snow days"), TableCol("dry", "Dry", "% of days"), TableCol("years", "Years"),
        ),
        rows.map { (q, s) ->
            listOf(
                TableCell.label(q.name), num(Kind.TEMP, s.highs?.p50), num(Kind.TEMP, s.lows?.p50), s.spread { it.rainDays.toFloat() }?.let { TableCell.num(whole(it.p50), it.p50) } ?: TableCell("–"),
                num(Kind.RAIN, s.spread { it.rain }?.p50), num(Kind.SNOW, s.spread { it.snow }?.p50), (if (s.hasSnow) s.spread { it.snowDays.toFloat() } else null)?.let { TableCell.num(whole(it.p50), it.p50) } ?: TableCell("–"),
                if (s.days == 0) TableCell("–") else TableCell.num("${(100f * s.dryDays / s.days).roundToInt()}", 100f * s.dryDays / s.days), TableCell.num("${s.years.size}", s.years.size.toFloat()),
            )
        }, first = 110.dp,
        about = listOf("euweather · side by side · medians over the years · ERA5 reanalysis via the Open-Meteo archive (${OpenMeteo.ATTRIBUTION}, CC BY 4.0)"),
    )
    Note("Medians: the middle day's high and low; Wet and Rain, the middle year's rain days and what fell in all; Dry, the share of days under ${units.limitText(RAIN_DAY_MM)}, in percent. The first place's detail is above; tap another place's chip to read it in full.")
    for (q in missing) Note("${q.name}: its years couldn't be fetched, and none are kept.")
}

/**
 * WHERE THE WINDOW SITS IN THE YEAR: twelve months, each a bar from its usual low to its usual high above, its
 * usual rain below and, where any falls, its usual snow under that, the window marked across both (in two parts when it crosses the New Year). Each half has its
 * own scale down the left, the unit named once, as on every graph here.
 */
@Composable
internal fun YearStrip(c: YearCurve, w: Window, units: Units, colors: GraphColors, letter: (Int) -> String, modifier: Modifier = Modifier) {
    val tm = rememberTextMeasurer(64)
    val small = MaterialTheme.typography.labelSmall.copy(color = colors.muted)
    val said = "The year by month: usual lows, highs, rain and snow, with the chosen days marked"
    Canvas(modifier.semantics { contentDescription = said }) {
        val temps = (c.high.toList() + c.low.toList()).filter { !it.isNaN() }.map { units.show(Kind.TEMP, it) }
        val rains = c.rain.filter { !it.isNaN() }.map { units.show(Kind.RAIN, it) }
        if (temps.isEmpty()) return@Canvas
        val textH = tm.measure("0", small).size.height.toFloat()
        val x0 = tm.measure("−888", small).size.width + 8.dp.toPx(); val x1 = size.width
        val foot = size.height - textH - 4.dp.toPx()
        val snows = c.snow.filter { !it.isNaN() }.map { units.show(Kind.SNOW, it) }
        val snowy = c.snow.any { !it.isNaN() && it >= 0.5f }
        val top = textH * 1.4f
        // the temperatures have as much room as the rest together
        val split = top + (foot - top) * (if (snowy) 0.4f else 0.5f)
        val rainFoot = if (snowy) split + (foot - split) * 0.5f - textH * 0.2f else foot
        val rainTop = split + textH * 1.5f
        val snowTop = rainFoot + textH * 1.5f
        var lo = temps.min(); var hi = temps.max(); if (hi - lo < 1f) { hi += 1f; lo -= 1f }
        val pad = (hi - lo) * 0.08f; lo -= pad; hi += pad
        fun yT(v: Float) = split - textH * 0.4f - (v - lo) / (hi - lo) * (split - textH * 0.4f - top)
        val rMax = (rains.maxOrNull() ?: 0f).coerceAtLeast(if (units.rain == RainUnit.IN) 0.2f else 5f) * 1.1f
        fun yR(v: Float) = rainFoot - v / rMax * (rainFoot - rainTop)
        val sMax = (snows.maxOrNull() ?: 0f).coerceAtLeast(1f) * 1.1f
        fun yS(v: Float) = foot - v / sMax * (foot - snowTop)
        // the window: the days of a year without a 29 February, as shares of its width
        fun at(d: LocalDate, end: Boolean) = x0 + (x1 - x0) * ((d.dayOfYear - (if (end) 0 else 1)) / 365f)
        val a = at(w.start(2023), false); val b = at(LocalDate.of(2023, w.toMonth, minOf(w.toDay, java.time.YearMonth.of(2023, w.toMonth).lengthOfMonth())), true)
        val bands = if (w.acrossNewYear) listOf(a to x1, x0 to b) else listOf(a to b)
        for ((from, to) in bands) {
            drawRect(colors.accent.copy(alpha = 0.16f), Offset(from, top - textH * 0.2f), Size((to - from).coerceAtLeast(2.dp.toPx()), foot - top + textH * 0.2f))
        }
        yAxis(tm, niceTicks(lo, hi, 4, doubleArrayOf(1.0, 2.0, 5.0)), ::yT, small, x0, x1, colors.grid, "°" + units.unitOf(Kind.TEMP).removePrefix("°"), unitY = 0f)
        yAxis(tm, niceTicks(0f, rMax, 3), ::yR, small, x0, x1, colors.grid, units.unitOf(Kind.RAIN), unitY = split)
        if (snowy) yAxis(tm, niceTicks(0f, sMax, 3), ::yS, small, x0, x1, colors.grid, units.unitOf(Kind.SNOW), unitY = rainFoot + textH * 0.3f)
        val mw = (x1 - x0) / 12f
        for (m in 0 until 12) {
            val cx = x0 + (m + 0.5f) * mw; val bw = (mw * 0.56f).coerceAtMost(22.dp.toPx())
            if (!c.high[m].isNaN() && !c.low[m].isNaN()) {
                val yh = yT(units.show(Kind.TEMP, c.high[m])); val yl = yT(units.show(Kind.TEMP, c.low[m]))
                drawRoundRect(colors.warmA.copy(alpha = 0.85f), Offset(cx - bw / 2, yh), Size(bw, (yl - yh).coerceAtLeast(2f)), CornerRadius(3.dp.toPx()))
            }
            if (!c.rain[m].isNaN()) {
                val y = yR(units.show(Kind.RAIN, c.rain[m]))
                drawRoundRect(colors.rain.copy(alpha = 0.85f), Offset(cx - bw / 2, y), Size(bw, (rainFoot - y).coerceAtLeast(1f)), CornerRadius(2.dp.toPx()))
            }
            if (snowy && !c.snow[m].isNaN()) {
                val y = yS(units.show(Kind.SNOW, c.snow[m]))
                drawRoundRect(measureColor(Measure.SNOW, colors).copy(alpha = 0.85f), Offset(cx - bw / 2, y), Size(bw, (foot - y).coerceAtLeast(1f)), CornerRadius(2.dp.toPx()))
            }
            label(tm, letter(m + 1), cx, foot + 3.dp.toPx(), small, 0.5f)
        }
    }
}
