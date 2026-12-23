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
import com.eumeter.euweather.core.ARCHIVE_FIRST
import com.eumeter.euweather.core.ByHour
import com.eumeter.euweather.core.DayTable
import com.eumeter.euweather.core.Dist
import com.eumeter.euweather.core.GraphColors
import com.eumeter.euweather.core.HEAVY_DAY_MM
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
 * were against the usual), then three drawings (each year, the chance of a dry day date by date, where the window
 * sits in the year), then the depth in folds. Rain has as much room as temperature.
 *
 * WHAT IS ASKED OF THE NETWORK, and no more: the place's thirty years of daily highs, lows and precipitation (the
 * file Climate keeps anyway: one request, kept for good, so a second window costs nothing); one request more for
 * sunshine, wind and snowfall, kept for good as well; the last fourteen days from the forecast service, kept three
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
internal class VisitPreview(val lately: DayTable?, val latelyAt: Long = 0L, val older: Boolean = false, val hours: Boolean = false, val pickYear: Int? = null)

private fun Units.rainText(mm: Float): String = when {
    mm.isNaN() -> "–"
    rain == RainUnit.IN -> String.format(Locale.ROOT, "%.2f in", mm / 25.4f)
    mm < 9.95f -> String.format(Locale.ROOT, "%.1f mm", mm)
    else -> "${mm.roundToInt()} mm"
}

/** A limit, as a rule states it: "1 mm", "10 mm" (an amount measured reads "1.0 mm"). */
private fun Units.limitText(mm: Float): String = if (rain == RainUnit.IN) String.format(Locale.ROOT, "%.2f in", mm / 25.4f) else if (mm == mm.roundToInt().toFloat()) "${mm.roundToInt()} mm" else "$mm mm"

private fun whole(v: Float): String = if (v.isNaN()) "–" else "${v.roundToInt()}"
private fun percent(share: Float): String = if (share.isNaN()) "–" else "${(share * 100).roundToInt()}%"
private fun hoursText(v: Float): String = if (v.isNaN()) "–" else String.format(Locale.ROOT, "%.1f h", v)
private fun signed(v: Float, say: (Float) -> String): String = (if (abs(v) < 0.05f) "" else if (v < 0) "−" else "+") + say(abs(v))

/** What the each-year drawing shows. */
private enum class YearFigure(val word: String, val kind: Kind, val bars: Boolean, val of: (WindowYear) -> Float) {
    RAIN("Rain", Kind.RAIN, true, { it.rain }), RAIN_DAYS("Rain days", Kind.COUNT, true, { it.rainDays.toFloat() }),
    DAY("By day", Kind.TEMP, false, { it.high }), NIGHT("By night", Kind.TEMP, false, { it.low }),
}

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
                    "${s.length} days, as they were in ${s.years.size} years, ${s.firstYear} to ${s.lastYear}" + (if (s.leftOut > 0) " (${s.leftOut} left out: under 90% of the days known)" else "") + ".",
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
        val extrasIn = got?.sources?.any { "wet hours" in it.first } == true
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

        // ── THE PLAIN ANSWER: by day and by night, rain, sun and wind, lately. ──
        val hi = s.highs; val lo = s.lows
        if (hi != null && lo != null) Answer(
            "Temperature",
            "By day ${units.temp(hi.p25)} to ${units.temp(hi.p75)}, by night ${units.temp(lo.p25)} to ${units.temp(lo.p75)}",
            "The middle half of ${hi.n} days (the day's high and its low). Nine days in ten: by day ${units.temp(hi.p10)} to ${units.temp(hi.p90)}, by night ${units.temp(lo.p10)} to ${units.temp(lo.p90)}.",
        )
        val totals = s.spread { it.rain }; val wetDays = s.spread { it.rainDays.toFloat() }
        if (totals != null && wetDays != null) {
            val wettest = s.wettest; val driest = s.driest
            Answer(
                "Rain",
                if (totals.max <= 0f) "None: not a day with rain in $n years"
                else "On ${whole(wetDays.p50)} of the ${s.length} days, ${units.rainText(totals.p50)} in all",
                if (totals.max <= 0f) "Not one of ${s.days} days had ${units.limitText(RAIN_DAY_MM)} or more, $span."
                else "The middle half of $n years: ${whole(wetDays.p25)} to ${whole(wetDays.p75)} rain days (${units.limitText(RAIN_DAY_MM)} or more), ${units.rainText(totals.p25)} to ${units.rainText(totals.p75)}. " +
                    "${percent(s.dryDays.toFloat() / s.days)} of the ${s.days} days stayed dry." +
                    (if (wettest != null && driest != null) " Wettest ${wettest.label} (${units.rainText(wettest.rain)}), driest ${driest.label} (${units.rainText(driest.rain)})." else ""),
            )
        }
        val sun = s.spread { it.sun }; val wind = s.spread { it.wind }
        val light0 = daylightHours(p.lat, window.start(2023)); val light1 = daylightHours(p.lat, window.end(2023))
        val lightSaid = if (abs(light0 - light1) < 0.25f) hoursText((light0 + light1) / 2) else "${hoursText(light0)} at the start, ${hoursText(light1)} at the end"
        if (sun != null || wind != null) Answer(
            "Sun and wind",
            listOfNotNull(sun?.let { "${hoursText(it.p50)} of sunshine a day" }, wind?.let { "the day's strongest wind ${units.wind(it.p50)}" }).joinToString(", ").replaceFirstChar { it.uppercase() },
            listOfNotNull(
                "The middle half of $n years:",
                sun?.let { "${hoursText(it.p25)} to ${hoursText(it.p75)} of sun (daylight: $lightSaid);" },
                wind?.let { "wind ${units.wind(it.p25)} to ${units.wind(it.p75)}." },
                s.snowYears?.takeIf { it > 0 }?.let { k -> "Snow fell on these days in $k of the $n years." },
            ).joinToString(" "),
        ) else Answer("Daylight", lightSaid, "Worked out from the latitude, not fetched. " + if (extrasIn) "Sunshine and wind were not in the archive's answer." else "Sunshine, wind and snowfall are one request more; they are shown once it has come.")
        LatelyAnswer(lately, latelyAt, latelyWhy, units, preloaded != null && preview?.lately == null, latelyLacks)

        // ── EACH YEAR: the spread itself, a bar or a dot a year; a tap reads the year. ──
        var figure by rememberSaveable { mutableStateOf(YearFigure.RAIN) }
        var picked by rememberSaveable(window.code, p.key) { mutableStateOf(preview?.pickYear) }
        Text("Each year", Modifier.padding(start = 8.dp, top = 14.dp), style = MaterialTheme.typography.titleSmall, color = scheme.onBackground)
        ChipRow { for (f in YearFigure.entries) FilterChip(selected = figure == f, onClick = { figure = f }, label = { EuLabel(f.word) }) }
        val d = s.spread(figure.of)
        val at = picked?.let { y -> s.years.indexOfFirst { it.year == y } }?.takeIf { it >= 0 }
        SlotChart(
            s.years.map { Slot(if (it.year % 5 == 0) "${it.year}" else "", figure.of(it)) }, at, { i -> picked = s.years[i].year.takeIf { it != picked } },
            figure.kind, units, if (figure.kind == Kind.TEMP) colors.warmA else colors.rain,
            "${figure.word} in ${windowWords(window, p.lat, locale)}, each year $span", bars = figure.bars,
            band = d?.let { Triple(it.p25, it.p50, it.p75) },
        )
        SelectionContainer {
            Text(
                at?.let { yearWords(s.years[it], units) } ?: "The band is the middle half of the years, the line across it the median. Tap a year for its figures.",
                Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
            )
        }

        // ── A DRY DAY, DATE BY DATE (windows up to four months; longer ones read by the month below). ──
        if (s.byDate.size in 2..124) {
            Text("The chance of a dry day, date by date", Modifier.padding(start = 8.dp, top = 14.dp), style = MaterialTheme.typography.titleSmall, color = scheme.onBackground)
            var day by rememberSaveable(window.code, p.key) { mutableStateOf<Int?>(null) }
            SlotChart(
                s.byDate.mapIndexed { i, c -> Slot(if (i == 0 || c.day == 1) monthDay(c.month, c.day, locale) else if (c.day % 5 == 0) "${c.day}" else "", c.share * 100f) },
                day, { i -> day = i.takeIf { it != day } }, Kind.PERCENT, units, colors.rain,
                "Share of days under ${units.limitText(RAIN_DAY_MM)}, each date of the window, in percent", bars = true, plain = true,
            )
            SelectionContainer {
                Text(
                    day?.let { s.byDate.getOrNull(it) }?.let { c ->
                        "${monthDay(c.month, c.day, locale)}: dry in ${c.dry} of ${c.years} years. With the $POOL days either side: ${c.pooledDry} of ${c.pooledDays} days, ${percent(c.share)} (the bar)."
                    } ?: "In percent. Each bar: the days under ${units.limitText(RAIN_DAY_MM)} among that date and the $POOL days either side, in $n years (about ${n * (2 * POOL + 1)} days a bar). Tap a date for its own count.",
                    Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                )
            }
        }

        // ── WHERE IT SITS IN THE YEAR. ──
        curve?.let { c ->
            Text("Where it sits in the year", Modifier.padding(start = 8.dp, top = 14.dp), style = MaterialTheme.typography.titleSmall, color = scheme.onBackground)
            YearStrip(c, window, units, colors, { m -> Month.of(m).getDisplayName(TextStyle.NARROW_STANDALONE, locale) }, Modifier.fillMaxWidth().height(230.dp).padding(top = 4.dp))
            Note("Above: each month's usual low to its usual high (the mean of the daily lows and highs). Below: its usual rain in all. ${c.firstYear} to ${c.lastYear}. The marked band is ${windowWords(window, p.lat, locale)}.")
        }

        // ── THE DEPTH, a fold each. ──
        Spacer(Modifier.height(8.dp))
        Fold("Rain, closer", rainSummary(s, units), key = "visit-rain", initiallyOpen = openFolds) {
            Lines(rainLines(s, units))
            val h = byHours
            if (h != null) {
                Text("By the time of day", Modifier.padding(start = 8.dp, top = 8.dp), style = MaterialTheme.typography.labelLarge, color = scheme.onSurface)
                var hour by rememberSaveable(window.code, p.key) { mutableStateOf<Int?>(null) }
                SlotChart(
                    (0..23).map { Slot(if (it % 3 == 0) clockText(it, 0, host.is24Hour) else "", h.wetShare[it] * 100f) }, hour, { i -> hour = i.takeIf { it != hour } },
                    Kind.PERCENT, units, colors.rain, "Share of hours with rain, by the hour of the day, in percent", bars = true, plain = true,
                )
                val wet = (0..23).filter { !h.wetShare[it].isNaN() }
                Lines(listOfNotNull(
                    hour?.let { "${clockText(it, 0, host.is24Hour)} to ${clockText((it + 1) % 24, 0, host.is24Hour)}: wet in ${percent(h.wetShare[it])} of those hours; ${percent(h.rainShare[it])} of all the rain fell in it." },
                    if (wet.isNotEmpty()) { val a = wet.maxBy { h.wetShare[it] }; val b = wet.minBy { h.wetShare[it] }
                        "Most often wet: the hour from ${clockText(a, 0, host.is24Hour)} (${percent(h.wetShare[a])} of them). Least often: from ${clockText(b, 0, host.is24Hour)} (${percent(h.wetShare[b])})." } else null,
                    "In percent: the hours with ${units.limitText(WET_HOUR_MM)} or more, among ${h.hours} hours of these days, ${h.firstYear} to ${h.lastYear}, on the place's own clock.",
                ))
            } else if (preloaded == null || preview != null) {
                FilledTonalButton(onClick = { hours = true }, enabled = !hours, modifier = Modifier.padding(start = 8.dp, top = 6.dp)) { EuLabel(if (hours) "Getting the hours…" else "Rain by the time of day") }
                Note("One larger request, once: ten years of this place by the hour (rain, humidity, cloud). Kept after that.")
            }
        }
        Fold("Temperature, closer", s.years.maxByOrNull { it.hottest }?.let { "Hottest day ${units.temp(it.hottest)}, coldest night ${units.temp(s.years.minOf { y -> y.coldest })}" }.orEmpty(), key = "visit-temp", initiallyOpen = openFolds) {
            val hot = s.years.maxByOrNull { it.hottest }; val cold = s.years.minByOrNull { it.coldest }
            val warmYear = s.years.maxByOrNull { it.high }; val coolYear = s.years.minByOrNull { it.high }
            Lines(listOfNotNull(
                hi?.let { "By day (the daily highs): lowest ${units.temp(it.min)}, middle half ${units.temp(it.p25)} to ${units.temp(it.p75)}, median ${units.temp(it.p50)}, highest ${units.temp(it.max)}. From ${it.n} days." },
                lo?.let { "By night (the daily lows): lowest ${units.temp(it.min)}, middle half ${units.temp(it.p25)} to ${units.temp(it.p75)}, median ${units.temp(it.p50)}, highest ${units.temp(it.max)}." },
                if (hot?.hottestOn != null && cold?.coldestOn != null) "The hottest day of these in $n years: ${units.temp(hot.hottest)} on ${EuDate.date(hot.hottestOn)}. The coldest night: ${units.temp(cold.coldest)} on ${EuDate.date(cold.coldestOn)}." else null,
                if (warmYear != null && coolYear != null) "The warmest year for these days was ${warmYear.label} (by day ${units.tempOne(warmYear.high)} on average), the coolest ${coolYear.label} (${units.tempOne(coolYear.high)})." else null,
            ))
        }
        Fold("Sun, wind, snow and the air", listOfNotNull(sun?.let { "${hoursText(it.p50)} of sun" }, wind?.let { "wind ${units.wind(it.p50)}" }, byHours?.let { h -> h.mean(h.humidity).takeIf { !it.isNaN() }?.let { "humidity ${it.roundToInt()}%" } }).joinToString(" · "), key = "visit-air", initiallyOpen = openFolds) {
            val snowTotals = s.years.filter { it.snowDays > 0 }
            val h = byHours
            Lines(listOfNotNull(
                sun?.let { "Sunshine a day: least ${hoursText(it.min)}, middle half ${hoursText(it.p25)} to ${hoursText(it.p75)}, most ${hoursText(it.max)} (each year's average over the window, ${it.n} years)." },
                "Daylight: $lightSaid, sunrise to sunset, worked out from the latitude (${String.format(Locale.ROOT, "%.1f", abs(p.lat))}°${if (p.lat >= 0) "N" else "S"}).",
                wind?.let { "The day's strongest wind (10 m above the ground), averaged over the window: ${units.wind(it.min)} in the calmest year, ${units.wind(it.p50)} in the median one, ${units.wind(it.max)} in the windiest." },
                s.years.filter { !it.gust.isNaN() }.maxByOrNull { it.gust }?.let { "The strongest gust of these days in $n years: ${units.wind(it.gust)}, in ${it.label}." },
                s.snowYears?.let { k -> if (k == 0) "Snowfall: none on these days in $n years." else "Snowfall: in $k of $n years; in those, on ${whole(snowTotals.map { it.snowDays.toFloat() }.average().toFloat())} days and ${units.snow(snowTotals.map { it.snow }.average().toFloat())} in all, on average. The most: ${snowTotals.maxBy { it.snow }.let { "${units.snow(it.snow)} in ${it.label}" }}." },
                h?.let { b -> b.mean(b.humidity).takeIf { !it.isNaN() }?.let { m ->
                    val low = (0..23).filter { !b.humidity[it].isNaN() }.minBy { b.humidity[it] }
                    "Humidity: ${m.roundToInt()}% on average, lowest about ${clockText(low, 0, host.is24Hour)} (${b.humidity[low].roundToInt()}%). From ${b.hours} hours, ${b.firstYear} to ${b.lastYear}."
                } },
                h?.let { b -> b.mean(b.cloud).takeIf { !it.isNaN() }?.let { "Cloud: ${it.roundToInt()}% of the sky covered on average over the same hours." } },
            ))
            if (h == null && (preloaded == null || preview != null)) {
                FilledTonalButton(onClick = { hours = true }, enabled = !hours, modifier = Modifier.padding(start = 8.dp, top = 6.dp)) { EuLabel(if (hours) "Getting the hours…" else "Humidity and cloud") }
                Note("They are kept by the hour only: one larger request, once (ten years of this place by the hour).")
            }
        }
        Fold("Across the years", trendSummary(windowTrend(s.years) { it.high }, windowTrend(s.years) { it.rain }), key = "visit-years", initiallyOpen = openFolds) {
            Lines(listOf(
                trendWords("By day", windowTrend(s.years) { it.high }) { units.tempDiff(it) },
                trendWords("By night", windowTrend(s.years) { it.low }) { units.tempDiff(it) },
                trendWords("Rain in all", windowTrend(s.years) { it.rain }) { units.rainText(it) },
                trendWords("Rain days", windowTrend(s.years) { it.rainDays.toFloat() }) { String.format(Locale.ROOT, "%.1f days", it) },
                "How a trend is claimed: a straight line by least squares through the years' figures; said to hold only with $TREND_MIN_YEARS years or more and a slope that chance alone would give in fewer than one set of years in twenty (the ordinary two-sided test, the years taken as independent). Otherwise the line is given with its figures and no claim.",
            ))
            if (!older && (preloaded == null || preview != null)) {
                FilledTonalButton(onClick = { older = true }, modifier = Modifier.padding(start = 8.dp, top = 6.dp)) { EuLabel("Look back to ${ARCHIVE_FIRST.year}") }
                Note("One request more, once: the years before ${today.year - CLIMATE_YEARS}. Everything on this page is then counted over all of them.")
            } else if (older) FilledTonalButton(onClick = { older = false }, modifier = Modifier.padding(start = 8.dp, top = 6.dp)) { EuLabel("Back to the last $CLIMATE_YEARS years") }
            val made = remember(s, units) { yearRows(s, units) }
            DataTable("visit-years-${window.code}", "${p.name}, ${windowWords(window, p.lat, locale)}, year by year", made.first, made.second, first = 64.dp,
                hiddenAtFirst = setOf("heavy", "most", "half", "dry", "wet", "hot", "cold", "sun", "wind", "gust", "snow", "snowdays"),
                about = listOf("euweather · ${p.name}, ${windowWords(window, p.lat, locale)}, $span · ERA5 reanalysis via the Open-Meteo archive (${OpenMeteo.ATTRIBUTION}, CC BY 4.0)"))
            Note("More columns under ⋯: heavy days, the wettest day, the days that held half the rain, the longest dry and wet runs, the hottest and coldest, sunshine, wind, snow.")
        }
        if (where.size > 1) Fold("Side by side", where.joinToString(" · ") { it.name }, key = "visit-beside", initiallyOpen = true) {
            Beside(store, where, window, today, firstYear, preloaded, got, units)
        }
        Fold("Source", "Open-Meteo archive · ERA5 reanalysis · $n years", key = "visit-source", initiallyOpen = false) {
            val t = got?.table
            Facts(
                listOfNotNull(
                    "What the figures are" to "For each year, the days of the window as the archive has them: the day's high (by day), its low (by night), all that fell (rain and melted snow together, in millimetres of water). A rain day has ${units.limitText(RAIN_DAY_MM)} or more, a heavy day ${units.limitText(HEAVY_DAY_MM)} or more. A year with under 90% of the window's days known is left out and counted. \"The middle half\" runs from the 25th to the 75th percentile; \"nine in ten\" from the 10th to the 90th.",
                    t?.let { p.name to "Asked for ${coords(p.lat, p.lon)}; the archive's grid point is ${coords(it.gridLat, it.gridLon)}" + (if (it.elevation.isNaN()) "" else ", ${it.elevation.roundToInt()} m above sea level") + " · ${it.size} days kept, ${it.firstDate?.let(EuDate::date)} to ${it.lastDate?.let(EuDate::date)}" },
                ) + got?.sources.orEmpty().map { (what, url, fetched) -> what to "$url\nfetched ${stamp(fetched)}; kept on this ${host.device} since, and not asked for again" } +
                    listOfNotNull(
                        if (lately != null) "The last 14 days" to "${OpenMeteo.recentUrl(p)}\nfetched ${stamp(latelyAt)}; kept three hours. The forecast models' own reading of the days just gone (Open-Meteo's best match), not a station's record and not the reanalysis, which arrives about a week late." else null,
                        "What it is" to "ERA5 reanalysis via the Open-Meteo archive (${OpenMeteo.ATTRIBUTION}, CC BY 4.0): the weather of the model's grid square, worked back from every observation there was. Not a station's readings: a shower a rain gauge caught can be missing or spread thin, and a hilltop or a shore inside the square differs from its average.",
                    ),
            )
        }
    }
}

/** One part of the plain answer: what it is about, the answer, and what it rests on. All of it can be selected. */
@Composable
private fun Answer(label: String, main: String, small: String) {
    SelectionContainer {
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp).semantics(mergeDescendants = true) {}) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(main, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)
            if (small.isNotBlank()) Text(small, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Lines(lines: List<String>) {
    SelectionContainer {
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
            for (l in lines) if (l.isNotBlank()) Text(l, Modifier.padding(vertical = 3.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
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
    val rainUsual = u.spread { it.rain }; val highUsual = u.spread { it.high }
    val wetWord = when { r.of < 10 -> ""; r.wetterThan >= r.of * 0.8f -> "Wetter than usual"; r.wetterThan <= r.of * 0.2f -> "Drier than usual"; else -> "About as wet as usual" }
    Answer(
        "Lately: ${EuDate.date(w.start)} to ${EuDate.date(w.end)}",
        listOf("By day ${units.temp(w.high)}, by night ${units.temp(w.low)}", "${units.rainText(w.rain)} on ${w.rainDays} of ${w.days} days").joinToString(", ") + (if (wetWord.isNotEmpty()) ". $wetWord" else ""),
        "The same dates in ${r.of} past years, the middle half: " +
            (rainUsual?.let { "${units.rainText(it.p25)} to ${units.rainText(it.p75)} (lately: more than ${r.wetterThan} of the ${r.of})" } ?: "") +
            (highUsual?.let { "; by day ${units.tempOne(it.p25)} to ${units.tempOne(it.p75)} (warmer than ${r.warmerThan})" } ?: "") + ". " +
            "Lately is the forecast models' reading of the days just gone, the past years the reanalysis: two sources, a degree or a few millimetres apart by themselves." +
            (if (why != null && fetchedAt > 0) " Kept from ${stamp(fetchedAt)}; a newer one couldn't be had ($why)." else ""),
    )
}

private fun yearWords(y: WindowYear, units: Units): String =
    "${y.label}: ${units.rainText(y.rain)} on ${y.rainDays} of ${y.days} days" + (y.heaviestOn?.let { "; the wettest day ${units.rainText(y.heaviest)} (${EuDate.date(it)})" } ?: "") +
        "; by day ${units.tempOne(y.high)}, by night ${units.tempOne(y.low)} on average" + (if (y.known < y.days) "; ${y.known} of its ${y.days} days known" else "") + "."

private fun rainSummary(s: VisitStats, units: Units): String {
    val a = s.rainDayAmounts ?: return "No rain day in ${s.years.size} years"
    return "A rain day brings ${units.rainText(a.p50)} (the median of ${a.n})"
}

private fun rainLines(s: VisitStats, units: Units): List<String> {
    val n = s.years.size
    val a = s.rainDayAmounts
    val heavy = s.spread { it.heavyDays.toFloat() }; val dry = s.spread { it.dryRun.toFloat() }; val wet = s.spread { it.wetRun.toFloat() }
    val half = s.spread { it.halfDays.toFloat() }
    val top = s.years.filter { it.heaviestOn != null }.maxByOrNull { it.heaviest }
    val heavyYears = s.years.count { it.heavyDays > 0 }
    return listOfNotNull(
        a?.let { "How much a rain day brings: ${units.rainText(it.p50)} in the median, ${units.rainText(it.p25)} to ${units.rainText(it.p75)} in the middle half, ${units.rainText(it.p90)} or more on one rain day in ten. From ${it.n} rain days (${units.limitText(RAIN_DAY_MM)} or more) among ${s.days} days." },
        half?.takeIf { it.max >= 1f }?.let { "How it comes: in the median year half of all that fell came on ${whole(it.p50)} of the ${s.length} days (${whole(it.p25)} to ${whole(it.p75)} in the middle half of the years). The fewer, the more it comes in bursts." },
        heavy?.let { "Heavy days (${units.limitText(HEAVY_DAY_MM)} or more): in $heavyYears of $n years; ${whole(it.p50)} in the median year, ${whole(it.max)} at the most." },
        top?.let { "The wettest single day of these in $n years: ${units.rainText(it.heaviest)} on ${EuDate.date(it.heaviestOn!!)}." },
        dry?.let { "The longest run of dry days in a row: ${whole(it.p50)} in the median year (${whole(it.p25)} to ${whole(it.p75)} in the middle half)." },
        wet?.takeIf { it.max >= 1f }?.let { "The longest run of rain days in a row: ${whole(it.p50)} in the median year, ${whole(it.max)} at the most." },
    )
}

private fun trendSummary(temp: WindowTrend?, rain: WindowTrend?): String = listOfNotNull(
    temp?.let { if (it.holds) "By day: ${if (it.perDecade > 0) "warming" else "cooling"}" else "By day: no trend to claim" },
    rain?.let { if (it.holds) "rain: ${if (it.perDecade > 0) "rising" else "falling"}" else "rain: none to claim" },
).joinToString(" · ")

private fun trendWords(what: String, t: WindowTrend?, say: (Float) -> String): String = when {
    t == null -> "$what: too few years to fit a line."
    t.n < TREND_MIN_YEARS -> "$what: ${t.n} years are too few to claim a trend (it takes $TREND_MIN_YEARS). The line through them: ${signed(t.perDecade, say)} a decade."
    t.holds -> "$what: ${if (t.perDecade > 0) "up" else "down"} ${say(abs(t.perDecade))} a decade, ${t.firstYear} to ${t.lastYear} (${t.n} years, r = ${String.format(Locale.ROOT, "%.2f", t.r)})."
    else -> "$what: no trend can be claimed. The line through the years is ${signed(t.perDecade, say)} a decade, and the years scatter far more than that (${t.n} years, ${t.firstYear} to ${t.lastYear}, r = ${String.format(Locale.ROOT, "%.2f", t.r)})."
}

/** Every year of the window as a table: the figures the sentences are read from. */
private fun yearRows(s: VisitStats, units: Units): Pair<List<TableCol>, List<List<TableCell>>> {
    fun num(kind: Kind, v: Float) = TableCell.num(units.say(kind, v), if (v.isNaN()) Float.NaN else units.show(kind, v))
    fun count(v: Int) = if (v < 0) TableCell("–") else TableCell.num("$v", v.toFloat())
    val t = units.unitOf(Kind.TEMP); val r = units.unitOf(Kind.RAIN); val w = units.unitOf(Kind.WIND); val sn = units.unitOf(Kind.SNOW)
    val cols = listOf(
        TableCol("year", "Year", numeric = false), TableCol("day", "By day", t), TableCol("night", "By night", t), TableCol("rain", "Rain", r), TableCol("days", "Rain days"),
        TableCol("heavy", "Heavy days"), TableCol("most", "Wettest day", r), TableCol("half", "Days for half"), TableCol("dry", "Dry run"), TableCol("wet", "Wet run"),
        TableCol("hot", "Hottest", t), TableCol("cold", "Coldest", t), TableCol("sun", "Sun a day", "h"), TableCol("wind", "Wind", w), TableCol("gust", "Gust", w),
        TableCol("snow", "Snow", sn), TableCol("snowdays", "Snow days"),
    )
    val rows = s.years.reversed().map { y ->
        listOf(
            TableCell.label(y.label), num(Kind.TEMP, y.high), num(Kind.TEMP, y.low), num(Kind.RAIN, y.rain), count(y.rainDays),
            count(y.heavyDays), num(Kind.RAIN, y.heaviest), count(y.halfDays), count(y.dryRun), count(y.wetRun),
            num(Kind.TEMP, y.hottest), num(Kind.TEMP, y.coldest), num(Kind.HOURS, y.sun), num(Kind.WIND, y.wind), num(Kind.WIND, y.gust),
            num(Kind.SNOW, y.snow), count(y.snowDays),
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
            val l = if (i == 0) first else preloaded?.get(q.key) ?: if (preloaded != null) null else try { loadDays(store, q, today, extras = false, older = false, fetch = true) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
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
    DataTable(
        "visit-beside-${window.code}", "Side by side", listOf(
            TableCol("place", "Place", numeric = false), TableCol("day", "Day", t), TableCol("night", "Night", t), TableCol("days", "Wet", "days"), TableCol("rain", "Rain", r),
            TableCol("dry", "Dry", "% of days"), TableCol("years", "Years"),
        ),
        rows.map { (q, s) ->
            listOf(
                TableCell.label(q.name), num(Kind.TEMP, s.highs?.p50), num(Kind.TEMP, s.lows?.p50), s.spread { it.rainDays.toFloat() }?.let { TableCell.num(whole(it.p50), it.p50) } ?: TableCell("–"),
                num(Kind.RAIN, s.spread { it.rain }?.p50), if (s.days == 0) TableCell("–") else TableCell.num("${(100f * s.dryDays / s.days).roundToInt()}", 100f * s.dryDays / s.days), TableCell.num("${s.years.size}", s.years.size.toFloat()),
            )
        }, first = 110.dp,
        about = listOf("euweather · side by side · medians over the years · ERA5 reanalysis via the Open-Meteo archive (${OpenMeteo.ATTRIBUTION}, CC BY 4.0)"),
    )
    Note("Medians: the middle day's high and low; Wet and Rain, the middle year's rain days and what fell in all; Dry, the share of days under ${units.limitText(RAIN_DAY_MM)}, in percent. The first place's detail is above; tap another place's chip to read it in full.")
    for (q in missing) Note("${q.name}: its years couldn't be fetched, and none are kept.")
}

/**
 * WHERE THE WINDOW SITS IN THE YEAR: twelve months, each a bar from its usual low to its usual high above and its
 * usual rain below, the window marked across both (in two parts when it crosses the New Year). Each half has its
 * own scale down the left, the unit named once, as on every graph here.
 */
@Composable
internal fun YearStrip(c: YearCurve, w: Window, units: Units, colors: GraphColors, letter: (Int) -> String, modifier: Modifier = Modifier) {
    val tm = rememberTextMeasurer(64)
    val small = MaterialTheme.typography.labelSmall.copy(color = colors.muted)
    val said = "The year by month: usual lows, highs and rain, with the chosen days marked"
    Canvas(modifier.semantics { contentDescription = said }) {
        val temps = (c.high.toList() + c.low.toList()).filter { !it.isNaN() }.map { units.show(Kind.TEMP, it) }
        val rains = c.rain.filter { !it.isNaN() }.map { units.show(Kind.RAIN, it) }
        if (temps.isEmpty()) return@Canvas
        val textH = tm.measure("0", small).size.height.toFloat()
        val x0 = tm.measure("−888", small).size.width + 8.dp.toPx(); val x1 = size.width
        val foot = size.height - textH - 4.dp.toPx()
        val split = textH * 1.4f + (foot - textH * 1.4f) * 0.5f
        val top = textH * 1.4f; val rainTop = split + textH * 1.5f
        var lo = temps.min(); var hi = temps.max(); if (hi - lo < 1f) { hi += 1f; lo -= 1f }
        val pad = (hi - lo) * 0.08f; lo -= pad; hi += pad
        fun yT(v: Float) = split - textH * 0.4f - (v - lo) / (hi - lo) * (split - textH * 0.4f - top)
        val rMax = (rains.maxOrNull() ?: 0f).coerceAtLeast(if (units.rain == RainUnit.IN) 0.2f else 5f) * 1.1f
        fun yR(v: Float) = foot - v / rMax * (foot - rainTop)
        // the window: the days of a year without a 29 February, as shares of its width
        fun at(d: LocalDate, end: Boolean) = x0 + (x1 - x0) * ((d.dayOfYear - (if (end) 0 else 1)) / 365f)
        val a = at(w.start(2023), false); val b = at(LocalDate.of(2023, w.toMonth, minOf(w.toDay, java.time.YearMonth.of(2023, w.toMonth).lengthOfMonth())), true)
        val bands = if (w.acrossNewYear) listOf(a to x1, x0 to b) else listOf(a to b)
        for ((from, to) in bands) {
            drawRect(colors.accent.copy(alpha = 0.16f), Offset(from, top - textH * 0.2f), Size((to - from).coerceAtLeast(2.dp.toPx()), foot - top + textH * 0.2f))
        }
        yAxis(tm, niceTicks(lo, hi, 4, doubleArrayOf(1.0, 2.0, 5.0)), ::yT, small, x0, x1, colors.grid, "°" + units.unitOf(Kind.TEMP).removePrefix("°"), unitY = 0f)
        yAxis(tm, niceTicks(0f, rMax, 3), ::yR, small, x0, x1, colors.grid, units.unitOf(Kind.RAIN), unitY = split)
        val mw = (x1 - x0) / 12f
        for (m in 0 until 12) {
            val cx = x0 + (m + 0.5f) * mw; val bw = (mw * 0.56f).coerceAtMost(22.dp.toPx())
            if (!c.high[m].isNaN() && !c.low[m].isNaN()) {
                val yh = yT(units.show(Kind.TEMP, c.high[m])); val yl = yT(units.show(Kind.TEMP, c.low[m]))
                drawRoundRect(colors.warmA.copy(alpha = 0.85f), Offset(cx - bw / 2, yh), Size(bw, (yl - yh).coerceAtLeast(2f)), CornerRadius(3.dp.toPx()))
            }
            if (!c.rain[m].isNaN()) {
                val y = yR(units.show(Kind.RAIN, c.rain[m]))
                drawRoundRect(colors.rain.copy(alpha = 0.85f), Offset(cx - bw / 2, y), Size(bw, (foot - y).coerceAtLeast(1f)), CornerRadius(2.dp.toPx()))
            }
            label(tm, letter(m + 1), cx, foot + 3.dp.toPx(), small, 0.5f)
        }
    }
}
