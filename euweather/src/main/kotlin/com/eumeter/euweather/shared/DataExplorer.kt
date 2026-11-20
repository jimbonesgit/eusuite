package com.eumeter.euweather

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.eumeter.euweather.core.ALL_DAILY
import com.eumeter.euweather.core.ARCHIVE_FIRST
import com.eumeter.euweather.core.Chart
import com.eumeter.euweather.core.DayTable
import com.eumeter.euweather.core.EXTRA_DAILY
import com.eumeter.euweather.core.Exploration
import com.eumeter.euweather.core.GraphColors
import com.eumeter.euweather.core.GroupBy
import com.eumeter.euweather.core.Kind
import com.eumeter.euweather.core.Measure
import com.eumeter.euweather.core.OpenMeteo
import com.eumeter.euweather.core.Period
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.PlaceDays
import com.eumeter.euweather.core.PlotBox
import com.eumeter.euweather.core.PlotCanvas
import com.eumeter.euweather.core.PlotData
import com.eumeter.euweather.core.PlotPanel
import com.eumeter.euweather.core.PlotSeries
import com.eumeter.euweather.core.PlotSpec
import com.eumeter.euweather.core.QUANTILES
import com.eumeter.euweather.core.Season
import com.eumeter.euweather.core.Step
import com.eumeter.euweather.core.TableCell
import com.eumeter.euweather.core.TableCol
import com.eumeter.euweather.core.Units
import com.eumeter.euweather.core.XKind
import com.eumeter.euweather.core.archiveUrl
import com.eumeter.euweather.core.archiveUrlWith
import com.eumeter.euweather.core.daysIn
import com.eumeter.euweather.core.fit
import com.eumeter.euweather.core.mergeDays
import com.eumeter.euweather.core.nearestIndex
import com.eumeter.euweather.core.nearestPoint
import com.eumeter.euweather.core.parseDayTable
import com.eumeter.euweather.core.say
import com.eumeter.euweather.core.shapePlot
import com.eumeter.euweather.core.show
import com.eumeter.euweather.core.unitOf
import com.eumeter.look.EuLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.Month
import java.time.ZoneId
import java.time.format.TextStyle as DateTextStyle
import java.util.Locale
import kotlin.math.roundToInt

/**
 * EXPLORE › DATA — the daily past of any places, cut and drawn the way the
 * person asks (Jim, 2026-11-20: "all data tables should be able to like
 * sort by x or y, expand search by years or different areas or compare
 * places. compare with custom plots given available data").
 *
 * Plain, it opens on what it was last left on (first time: the place shown,
 * its daily highs through the year — thirty years' spread with this year
 * over it). Every choice is a chip in view: WHICH PLACES (several, side by
 * side; any saved one, any town by name, any spot held on the map), WHAT
 * (up to four daily quantities), the DRAWING (over time, through the year,
 * spread, against each other, bars). Depth is in folds: which DAYS (years
 * 1940 on, months or seasons, or exact dates), HOW (days/months/years,
 * what a spread is split by, the across-axis, years laid over), then the
 * FIGURES behind the drawing and EVERY DAY as tables (sortable, filterable,
 * CSV), and the SOURCE of each place's numbers.
 *
 * Data: Open-Meteo's archive (ERA5 reanalysis) — the same endpoint Climate
 * uses, and its kept thirty years are reused as they are. More columns
 * (mean, snow, wet hours, sunshine, wind, gusts) are ONE more request per
 * place, made when one of them is first chosen; years before the thirty are
 * one more, made when they are first chosen. All kept: the past does not
 * change. Nothing is fetched on a peek; all work is off the main thread.
 */

/** A place's past as loaded: its rows, and the requests they came from. */
internal class Loaded(val table: DayTable, val sources: List<Triple<String, String, Long>>, val problems: List<String>)

/** What is loaded for each place this session (the parse of thirty years is not repeated on every return). */
private val loadedDays = HashMap<String, Loaded>()

/**
 * One place's daily rows: the kept thirty years (Climate's file), this year
 * so far (Climate's file too), and — when [extras] / [older] — the extra
 * columns and the years from 1940. A part not kept is fetched only when
 * [fetch]; each kept for good, this year's renewed after three days.
 */
internal suspend fun loadDays(store: Store, place: Place, today: LocalDate, extras: Boolean, older: Boolean, fetch: Boolean): Loaded? {
    val memo = "${place.key}|$extras|$older|$today"
    loadedDays[memo]?.let { return it }
    val year = today.year
    val first = year - CLIMATE_YEARS
    val sources = ArrayList<Triple<String, String, Long>>()
    val problems = ArrayList<String>()
    suspend fun part(what: String, kind: String, url: String, staleMs: Long?): DayTable? {
        val kept = withContext(Dispatchers.IO) { store.readKept(place, kind) }
        val had = kept?.let { k -> withContext(Dispatchers.Default) { runCatching { parseDayTable(k.first) }.getOrNull() } }
        val fresh = had != null && (staleMs == null || System.currentTimeMillis() - kept.second < staleMs)
        if (fresh || !fetch) { if (had != null) sources += Triple(what, url, kept.second); return had }
        return try {
            val json = withContext(Dispatchers.IO) { OpenMeteo.get(url) }
            val got = withContext(Dispatchers.Default) { parseDayTable(json) }
            withContext(Dispatchers.IO) { store.keepAs(place, kind, json) }
            sources += Triple(what, url, System.currentTimeMillis())
            got
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            problems += "$what couldn't be fetched (${e.message ?: "no connection"})"
            if (had != null) sources += Triple(what, url, kept.second)
            had
        }
    }
    val end = today.minusDays(6)
    val thisYear = end.year == year
    val parts = listOfNotNull(
        part("$first–${year - 1}: high, low, precipitation", "climate_${first}_${year - 1}", archiveUrl(place, LocalDate.of(first, 1, 1), LocalDate.of(year - 1, 12, 31)), null) ?: return null,
        if (thisYear) part("$year so far: high, low, precipitation", "climate_$year", archiveUrl(place, LocalDate.of(year, 1, 1), end), 3 * 86_400_000L) else null,
        if (extras) part("$first–${year - 1}: mean, snow, wet hours, sunshine, wind, gusts", "climx_${first}_${year - 1}", archiveUrlWith(place, LocalDate.of(first, 1, 1), LocalDate.of(year - 1, 12, 31), EXTRA_DAILY), null) else null,
        if (extras && thisYear) part("$year so far: the same", "climx_$year", archiveUrlWith(place, LocalDate.of(year, 1, 1), end, EXTRA_DAILY), 3 * 86_400_000L) else null,
        if (older) part("${ARCHIVE_FIRST.year}–${first - 1}: every column", "climold_${ARCHIVE_FIRST.year}_${first - 1}", archiveUrlWith(place, ARCHIVE_FIRST, LocalDate.of(first - 1, 12, 31), ALL_DAILY), null) else null,
    )
    val merged = withContext(Dispatchers.Default) { mergeDays(parts) }
    return Loaded(merged, sources, problems).also { if (problems.isEmpty()) loadedDays[memo] = it }
}

/** A colour per place, in the order chosen — clear of each other and of the grey of a spread. */
private fun placeColor(i: Int, colors: GraphColors): Color = listOf(colors.warmA, Color(0xFF3CCFC0), Color(0xFFB48CFF), Color(0xFFFF6B9A), Color(0xFFD6E05A), Color(0xFFCFC6BA))[i % 6]

/** A colour per quantity, for one place: warm for heat, blue for water, and so on. */
private fun measureColor(m: Measure, colors: GraphColors): Color = when (m) {
    Measure.HIGH -> colors.warmA
    Measure.LOW -> Color(0xFF8FB8FF)
    Measure.MEAN -> colors.warmB
    Measure.RANGE -> Color(0xFFB48CFF)
    Measure.RAIN -> colors.rain
    Measure.SNOW -> Color(0xFFB8E4F0)
    Measure.WET -> Color(0xFF3CCFC0)
    Measure.SUN -> Color(0xFFD6E05A)
    Measure.WIND -> Color(0xFFCFC6BA)
    Measure.GUST -> Color(0xFFFF6B9A)
}

private val YEAR_TINTS = listOf(Color(0xFFB48CFF), Color(0xFF3CCFC0), Color(0xFFFF6B9A), Color(0xFFD6E05A), Color(0xFFCFC6BA))

private const val MAX_PLACES = 6
private const val MAX_MEASURES = 4

/** The drawing's natural step when it is first chosen (the person can change it under How). */
private fun Chart.defaultStep(measures: List<Measure>): Step = when (this) {
    Chart.TIME -> Step.MONTH
    Chart.YEAR -> Step.DAY
    Chart.BOX -> if (measures.all { it.additive }) Step.MONTH else Step.DAY
    Chart.SCATTER -> Step.MONTH
    Chart.BARS -> Step.YEAR
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun DataExplorer(store: Store, shown: Place, zone: ZoneId?) {
    val today = remember(zone) { LocalDate.now(zone ?: ZoneId.systemDefault()) }
    val year = today.year
    val first = year - CLIMATE_YEARS
    val locale = remember { Locale.getDefault() }
    fun letter(m: Int) = Month.of(m).getDisplayName(DateTextStyle.NARROW, locale)
    fun monthShort(m: Int) = Month.of(m).getDisplayName(DateTextStyle.SHORT, locale)
    val colors = graphColors()
    val units = store.units
    val scheme = MaterialTheme.colorScheme

    // The exploration as left; the first time, the place shown and this year over the usual.
    val kept = store.exploration
    val ex = remember(kept, shown.key) {
        if (kept.places.isEmpty()) kept.copy(places = listOf(shown), spec = kept.spec.copy(highlight = kept.spec.highlight.ifEmpty { setOf(year) }))
        else kept
    }
    fun use(e: Exploration) = store.useExploration(e)
    val spec = ex.spec
    val period = ex.period ?: Period(first, year - 1)
    val wantExtras = spec.measures.any { it.extra } || (spec.chart == Chart.SCATTER && spec.xMeasure.extra)
    val wantOlder = (period.from?.year ?: period.fromYear) < first

    // ── Loading: each place's rows, off the main thread; fetching only what the choices need. ──
    var loaded by remember { mutableStateOf<Map<String, Loaded>>(emptyMap()) }
    var busy by remember { mutableStateOf<String?>(null) }
    var problems by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(ex.places.map { it.key }, wantExtras, wantOlder) {
        val out = LinkedHashMap<String, Loaded>()
        val probs = ArrayList<String>()
        for (p in ex.places) {
            busy = "Getting the past of ${p.name}…"
            val got = try { loadDays(store, p, today, wantExtras, wantOlder, fetch = true) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
            if (got == null) probs += "${p.name}: the archive couldn't be reached." else { out[p.key] = got; probs += got.problems.map { "${p.name}: $it" } }
            loaded = LinkedHashMap(out)
        }
        busy = null; problems = probs
    }
    val placeDays = remember(loaded, ex.places) { ex.places.mapNotNull { p -> loaded[p.key]?.let { PlaceDays(p.name, it.table) } } }
    // ── The plot, shaped off the main thread. ──
    val plot by produceState<PlotData?>(null, placeDays, period, spec) {
        value = if (placeDays.isEmpty()) null else withContext(Dispatchers.Default) { runCatching { shapePlot(spec, placeDays, period) }.getOrNull() }
    }

    fun seriesColor(s: PlotSeries, panel: PlotPanel): Color {
        val ms = spec.measures.filter { it.kind == panel.kind }
        val base = if (ex.places.size > 1) placeColor(s.place, colors).let { c -> if (ms.indexOf(s.measure) > 0) lerp(c, Color.White, 0.35f * ms.indexOf(s.measure)) else c }
        else measureColor(s.measure, colors)
        return if (s.year != null) (if (ex.places.size > 1) base else YEAR_TINTS[spec.highlight.sorted().indexOf(s.year).coerceAtLeast(0) % YEAR_TINTS.size]) else base
    }
    fun boxColor(b: PlotBox): Color = if (ex.places.size > 1) placeColor(b.place, colors) else measureColor(b.measure, colors)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp)) {
        // ── WHICH PLACES ──
        var adding by remember { mutableStateOf(false) }
        ChipRow {
            for ((i, p) in ex.places.withIndex()) FilterChip(
                selected = true,
                onClick = { if (ex.places.size > 1) use(ex.copy(places = ex.places - p)) },
                label = { EuLabel(p.name + if (ex.places.size > 1) "  ✕" else "") },
                leadingIcon = { Box(Modifier.size(10.dp).clip(CircleShape).background(if (ex.places.size > 1) placeColor(i, colors) else scheme.primary)) },
            )
            if (ex.places.size < MAX_PLACES) FilterChip(selected = adding, onClick = { adding = !adding }, label = { EuLabel(if (ex.places.size == 1) "+ Compare a place" else "+ Place") })
        }
        if (adding) PlacePicker(store, ex.places, onPick = { p -> adding = false; if (ex.places.none { it.key == p.key }) use(ex.copy(places = ex.places + p)) }, onClose = { adding = false })

        // ── WHAT ──
        ChipRow {
            for (m in Measure.entries) FilterChip(
                selected = m in spec.measures,
                onClick = {
                    val ms = if (m in spec.measures) (spec.measures - m).ifEmpty { spec.measures } else (spec.measures + m).takeLast(MAX_MEASURES)
                    use(ex.copy(spec = spec.copy(measures = ms)))
                },
                label = { Text(m.title, maxLines = 1, softWrap = false) },
            )
        }
        // ── THE DRAWING ──
        ChipRow {
            for (c in Chart.entries) FilterChip(
                selected = c == spec.chart,
                onClick = { if (c != spec.chart) use(ex.copy(spec = spec.copy(chart = c, step = c.defaultStep(spec.measures)))) },
                label = { Text(c.title, maxLines = 1, softWrap = false) },
            )
        }

        // ── WHICH DAYS (a fold: its summary is the period) ──
        val monthsSaid = when {
            period.months.isEmpty() -> "all year"
            else -> Season.entries.firstOrNull { it.months == period.months }?.title ?: period.months.sortedBy { it }.joinToString(", ") { monthShort(it) }
        }
        Fold(
            "Days", (if (period.from != null && period.to != null) "${period.from} to ${period.to}" else "${period.fromYear}–${period.toYear}") + " · $monthsSaid",
            key = "data-days",
        ) {
            PeriodEditor(period, first, year, ::monthShort, onChange = { use(ex.copy(period = it)) })
        }
        // ── HOW (the step, what a spread is split by, the across-axis, years laid over) ──
        Fold("How", howSummary(spec), key = "data-how") {
            Note("Each point is a:")
            ChipRow {
                for (s in Step.entries) FilterChip(selected = s == spec.step, onClick = { use(ex.copy(spec = spec.copy(step = s))) }, label = { Text(s.title.dropLast(1).let { if (s == Step.DAY) "Day" else it }) })
            }
            Note(stepNote(spec))
            if (spec.chart == Chart.BOX) {
                Note("Split into boxes by:")
                ChipRow { for (g in GroupBy.entries) FilterChip(selected = g == spec.group, onClick = { use(ex.copy(spec = spec.copy(group = g))) }, label = { Text(g.title) }) }
            }
            if (spec.chart == Chart.SCATTER) {
                Note("Across (x):")
                ChipRow { for (m in Measure.entries) FilterChip(selected = m == spec.xMeasure, onClick = { use(ex.copy(spec = spec.copy(xMeasure = m))) }, label = { Text(m.title, maxLines = 1, softWrap = false) }) }
            }
            if (spec.chart == Chart.YEAR) {
                Note("Lay years over the spread:")
                val last = maxOf(year, period.toYear)
                ChipRow {
                    for (y in last downTo minOf(period.fromYear, first)) FilterChip(
                        selected = y in spec.highlight,
                        onClick = { use(ex.copy(spec = spec.copy(highlight = if (y in spec.highlight) spec.highlight - y else spec.highlight + y))) },
                        label = { Text("$y", maxLines = 1, softWrap = false) },
                    )
                }
            }
        }

        busy?.let { Note(it) }
        for (p in problems) Note(p)

        // ── THE DRAWING itself, a panel per kind of quantity ──
        val data = plot
        if (data == null) {
            if (busy == null && placeDays.isEmpty()) Note("No past to draw yet.")
        } else {
            for (m in data.missing) Note("$m isn't in what is kept — it is fetched once chosen; if it stays missing, the archive has no figures for it here.")
            for ((pi, panel) in data.panels.withIndex()) {
                if (panel.series.isEmpty() && panel.boxes.isEmpty()) continue
                var cursor by remember(panel) { mutableStateOf<Float?>(null) }
                var cursorY by remember(panel) { mutableStateOf<Float?>(null) }
                PlotCanvas(
                    panel, colorOf = { seriesColor(it, panel) }, boxColor = ::boxColor, units = units, colors = colors, monthLetter = ::letter,
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp).height(if (spec.chart == Chart.SCATTER) 280.dp else 230.dp),
                    bars = spec.chart == Chart.BARS, cursor = cursor, cursorY = cursorY,
                    onCursor = { x, y -> cursor = x; cursorY = y },
                )
                Legend(panel, spec, ::seriesColor, ::boxColor, ex.places, colors)
                Readout(panel, spec, cursor, cursorY, units, ::monthShort, ex.places.map { it.name })
                if (cursor != null) TextButton(onClick = { cursor = null; cursorY = null }, modifier = Modifier.padding(start = 4.dp)) { EuLabel("Clear the cursor") }
                if (pi == data.panels.lastIndex) Spacer(Modifier.height(4.dp))
            }
            // What it rests on: per place, the days, the dates, the steps left out.
            SelectionContainer {
                Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                    for (b in data.basis) Text(
                        "${b.place}: ${b.days} days" + (if (b.first != null) ", ${b.first} to ${b.last}" else "") +
                            (if (b.leftOut > 0) " · ${b.leftOut} ${spec.step.title.lowercase()} left out (under 90% of their days known)" else ""),
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                    )
                    Text(drawingNote(spec, placeDays), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }

            // ── The figures behind the drawing, as a table ──
            for (panel in data.panels) {
                if (panel.series.isEmpty() && panel.boxes.isEmpty()) continue
                Fold("Figures" + if (data.panels.size > 1) " · ${units.unitOf(panel.kind)}" else "", "The numbers drawn above, as a table", key = "data-figures-${panel.kind}") {
                    // Made only once the fold is open.
                    val (cols, rows) = remember(panel, units, ex.places) { figuresOf(panel, spec, units, ::monthShort, ex.places.map { it.name }) }
                    DataTable(
                        "data-figures-${panel.kind}-${spec.chart}", "Explore figures", cols, rows, first = 104.dp,
                        about = sourceLines(ex.places, loaded) + listOf(howSummary(spec), "Period: ${period.fromYear}–${period.toYear} $monthsSaid"),
                    )
                }
            }
        }

        // ── Every day, as it was ──
        if (placeDays.isNotEmpty()) {
            Fold("Every day", "Each day of the period as it was · every quantity kept", key = "data-daily") {
                // Laid out only once opened, off the main thread (thirty years of six places is a lot of cells).
                val daily by produceState<Pair<List<TableCol>, List<List<TableCell>>>?>(null, placeDays, period, units) {
                    value = withContext(Dispatchers.Default) { dailyRows(placeDays, period, units) }
                }
                val d = daily
                if (d == null) Note("Laying out the days…") else DataTable(
                    "data-daily", "Explore daily", d.first, d.second, first = 96.dp, page = 50,
                    about = sourceLines(ex.places, loaded) + listOf("Period: ${period.fromYear}–${period.toYear} $monthsSaid"),
                )
                Note("Tap a column's name to sort by it (the hottest day, the wettest…); ⋯ for the columns, a filter and the CSV.")
            }
        }

        // ── Where each place's numbers come from ──
        if (loaded.isNotEmpty()) Fold("Source", "Open-Meteo archive · ERA5 reanalysis · ${loaded.size} place${if (loaded.size == 1) "" else "s"}", key = "data-source") {
            for (p in ex.places) {
                val l = loaded[p.key] ?: continue
                val t = l.table
                Facts(
                    listOf(
                        p.name to "Asked for ${coords(p.lat, p.lon)}; the archive's grid point is ${coords(t.gridLat, t.gridLon)}" + (if (t.elevation.isNaN()) "" else ", ${t.elevation.roundToInt()} m above sea level") +
                            " · ${t.size} days, ${t.firstDate} to ${t.lastDate}",
                    ) + l.sources.map { (what, url, at) -> what to "$url\nfetched ${stamp(at)}" },
                )
                if (Measure.MEAN in spec.measures && t.meanIsMidpoint) Note("${p.name}: “Daily mean” is the midpoint of high and low here — the archive's 24-hour mean isn't kept for these days.")
            }
            Facts(
                listOf(
                    "Dataset" to "Reanalysis: a weather model run back over the observations of the time, on a grid. Open-Meteo's archive serves ERA5 (ECMWF / Copernicus; about 25 km) refined with ERA5-Land (about 10 km). It is a grid square's weather, not a weather station's.",
                    "Quantities" to "High and low: the day's extremes of the hourly temperature 2 m up. Precipitation: rain plus melted snow. Snowfall in cm of snow. Wet hours: hours with any precipitation. Sunshine: hours of direct sun. Wind and gusts: the day's strongest, 10 m up.",
                    "Steps" to "A month or a year is the TOTAL of its days for precipitation, snow, wet hours and sunshine, the AVERAGE for the rest; one with under 90% of its days known is left out, not guessed.",
                    "Spreads" to "Bands and boxes: the middle half (25th–75th percentile), nine in ten (10th–90th), the median; boxes also show the extremes as dots.",
                    "Licence" to "${OpenMeteo.ATTRIBUTION} — CC BY 4.0. Contains modified Copernicus Climate Change Service information.",
                ),
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** The places to compare: the saved ones not yet chosen, or any town by name (one search, sent when asked). */
@Composable
private fun PlacePicker(store: Store, chosen: List<Place>, onPick: (Place) -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Place>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    fun search() {
        val q = query.trim()
        if (q.length < 2 || searching) return
        searching = true; note = null
        scope.launch {
            try {
                val json = withContext(Dispatchers.IO) { OpenMeteo.get(OpenMeteo.searchUrl(q, Locale.getDefault().language.ifBlank { "en" })) }
                results = withContext(Dispatchers.Default) { OpenMeteo.parsePlaces(json) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                results = null; note = "The search couldn't be reached."
            } finally {
                searching = false
            }
        }
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        val saved = store.places.filter { p -> chosen.none { it.key == p.key } }
        if (saved.isNotEmpty()) ChipRow { for (p in saved) FilterChip(selected = false, onClick = { onPick(p) }, label = { EuLabel(p.name) }) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true, label = { Text("Any town or city") },
                modifier = Modifier.weight(1f).padding(start = 8.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { search() }),
            )
            TextButton(onClick = { search() }, enabled = query.trim().length >= 2 && !searching) { EuLabel(if (searching) "Searching…" else "Search") }
        }
        results?.let { found ->
            if (found.isEmpty()) Note("No place by that name.")
            for (p in found) Column(Modifier.fillMaxWidth().clickable { onPick(p) }.heightIn(min = 48.dp).padding(horizontal = 8.dp, vertical = 4.dp), verticalArrangement = Arrangement.Center) {
                Text(p.name, style = MaterialTheme.typography.bodyLarge)
                if (p.detail.isNotBlank()) Text(p.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        note?.let { Note(it) }
        Note("Any spot on Earth: hold it on the Map, then “Compare its data”. A new place costs one request to the archive, once; it is kept.")
        TextButton(onClick = onClose, modifier = Modifier.padding(start = 4.dp)) { EuLabel("Done") }
    }
}

/** The days: the years (1940 on), the months or a season, or exact dates. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PeriodEditor(period: Period, first: Int, year: Int, monthShort: (Int) -> String, onChange: (Period) -> Unit) {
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
        for (s in Season.entries) FilterChip(selected = period.months == s.months, onClick = { onChange(period.copy(months = s.months)) }, label = { Text(s.title) })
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
        OutlinedTextField(from, { from = it; commit(it, to) }, Modifier.weight(1f), singleLine = true, label = { Text("From") }, placeholder = { Text("2003-08-01") })
        Spacer(Modifier.width(8.dp))
        OutlinedTextField(to, { to = it; commit(from, it) }, Modifier.weight(1f), singleLine = true, label = { Text("To") }, placeholder = { Text("2003-08-20") })
        if (period.from != null) IconBtn(com.eumeter.euweather.core.Glyph.BACK, "Back to the years", onClick = { from = ""; to = ""; onChange(period.copy(from = null, to = null)) })
    }
}

private fun howSummary(spec: PlotSpec): String = when (spec.chart) {
    Chart.TIME, Chart.BARS -> "Each ${spec.step.title.lowercase().dropLast(1)} along the dates"
    Chart.YEAR -> if (spec.step == Step.DAY) "Each day of the year: the spread over the years" else "Each month: the spread over the years"
    Chart.BOX -> "${spec.step.title} split by ${spec.group.title.lowercase()}"
    Chart.SCATTER -> "${spec.step.title}: ${spec.xMeasure.short} across, the rest up"
} + if (spec.chart == Chart.YEAR && spec.highlight.isNotEmpty()) " · ${spec.highlight.sorted().joinToString(", ")} over it" else ""

private fun stepNote(spec: PlotSpec): String =
    "A month or a year is the total of its days for precipitation, snow, wet hours and sunshine, and the average of its days for the rest. " +
        when (spec.chart) {
            Chart.YEAR -> if (spec.step == Step.DAY) "Through the year by day: each day's spread is the days within a week either side, in every year; precipitation and the other totals are added up from 1 January." else "Through the year by month: each month's spread is that month in each year."
            Chart.BOX -> "Each box holds the values at this step that fall in its group."
            Chart.SCATTER -> "Each point is one step at one place, where both quantities are known."
            else -> ""
        }

private fun drawingNote(spec: PlotSpec, places: List<PlaceDays>): String = when (spec.chart) {
    Chart.YEAR -> "Band: where the values have lain — darker the middle half, paler nine in ten, the line the median. Thin dashed lines: the years laid over."
    Chart.BOX -> "Box: the middle half; whiskers: nine in ten; bar: the median; dots: the lowest and highest."
    Chart.SCATTER -> "Dashed: the straight line that fits best (least squares). r near ±1 is a tight relation, near 0 none — and a relation is not a cause."
    Chart.TIME -> "Gaps are steps with too few days known."
    Chart.BARS -> "Side by side: " + (if (places.size > 1) "one bar per place." else "one bar per quantity.")
}

@Composable
private fun Legend(panel: PlotPanel, spec: PlotSpec, seriesColor: (PlotSeries, PlotPanel) -> Color, boxColor: (PlotBox) -> Color, places: List<Place>, colors: GraphColors) {
    val items = if (panel.xKind == XKind.GROUP) panel.boxes.distinctBy { it.place to it.measure }.map { b -> "${if (places.size > 1) places.getOrNull(b.place)?.name.orEmpty() + " · " else ""}${b.measure.short}" to boxColor(b) }
    else panel.series.map { s -> s.label.ifEmpty { s.measure.short } to seriesColor(s, panel) }
    if (items.size < 2 && panel.xKind != XKind.VALUE) return
    ChipRow(Modifier.padding(top = 2.dp)) {
        for ((label, c) in items.distinct()) Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(14.dp).height(4.dp).background(c))
            Text(" $label", style = MaterialTheme.typography.bodySmall, color = colors.muted, maxLines = 1, softWrap = false)
        }
    }
}

/** What the plot says at the cursor — every figure, with what it rests on. */
@Composable
private fun Readout(panel: PlotPanel, spec: PlotSpec, cursor: Float?, cursorY: Float?, units: Units, monthShort: (Int) -> String, names: List<String>) {
    val lines = ArrayList<String>()
    fun v(x: Float) = units.say(panel.kind, x) + " " + units.unitOf(panel.kind)
    when (panel.xKind) {
        XKind.VALUE -> {
            val xm = panel.xMeasure!!
            // The fit, always: how many points, how tight (r), how steep — the slope in the units shown.
            for (s in panel.series) fit(s.xs, s.ys)?.let { f ->
                lines += "${s.label.ifEmpty { s.measure.short }}: ${f.n} points, r = ${String.format(Locale.ROOT, "%.2f", f.r)}, " +
                    "slope ${String.format(Locale.ROOT, "%.2f", f.slope * unitScale(panel.kind, units) / unitScale(xm.kind, units))} ${units.unitOf(panel.kind)} per ${units.unitOf(xm.kind)}"
            }
            if (cursor != null && cursorY != null) nearestPoint(panel, cursor, cursorY)?.let { (si, i) ->
                val s = panel.series[si]
                lines.add(0, "Nearest point · ${s.label.ifEmpty { s.measure.short }}: ${xm.short} ${units.say(xm.kind, s.xs[i])} ${units.unitOf(xm.kind)}, ${s.measure.short} ${v(s.ys[i])}")
            }
        }
        XKind.GROUP -> {
            val g = cursor?.roundToInt()
            if (g != null) for (b in panel.boxes.filter { it.groupIndex == g }) {
                val d = b.dist
                lines += "${b.group} · ${if (names.size > 1 && spec.group != GroupBy.PLACE) names.getOrElse(b.place) { "" } + " · " else ""}${b.measure.short}: median ${v(d.p50)}; middle half ${units.say(panel.kind, d.p25)}–${v(d.p75)}; nine in ten ${units.say(panel.kind, d.p10)}–${v(d.p90)}; lowest ${v(d.min)}, highest ${v(d.max)} (${d.n} values)"
            }
        }
        else -> if (cursor != null) {
            for (s in panel.series) {
                val i = nearestIndex(s, cursor)
                if (i < 0) continue
                val at = xLabel(panel.xKind, s.xs[i], spec.step, monthShort)
                val name = s.label.ifEmpty { s.measure.short }
                val b = s.band
                lines += if (b != null) "$at · $name: median ${v(b[2][i])}; middle half ${units.say(panel.kind, b[1][i])}–${v(b[3][i])}; nine in ten ${units.say(panel.kind, b[0][i])}–${v(b[4][i])}" + (s.n?.let { " (${it[i]} values)" } ?: "")
                else "$at · $name: ${v(s.ys[i])}" + (s.n?.takeIf { spec.step != Step.DAY && panel.xKind == XKind.DATE }?.let { " (${it[i]} days)" } ?: "")
            }
        }
    }
    if (lines.isEmpty()) { Note("Tap or drag along the drawing for its figures."); return }
    SelectionContainer {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 2.dp)) {
            for (l in lines.take(12)) Text(l, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** How much one kept unit is in the shown unit (for a slope: °F per mm and the like). */
private fun unitScale(kind: Kind, units: Units): Float = units.show(kind, 1f) - units.show(kind, 0f)

private fun xLabel(xKind: XKind, x: Float, step: Step, monthShort: (Int) -> String): String = when (xKind) {
    XKind.DATE -> LocalDate.ofEpochDay(x.toLong()).let { d -> when (step) { Step.DAY -> d.toString(); Step.MONTH -> "${monthShort(d.monthValue)} ${d.year}"; Step.YEAR -> "${d.year}" } }
    XKind.SLOT -> LocalDate.ofYearDay(2024, x.roundToInt().coerceIn(0, 365) + 1).let { "${it.dayOfMonth} ${monthShort(it.monthValue)}" }
    XKind.MONTH -> monthShort(x.roundToInt().coerceIn(1, 12))
    else -> String.format(Locale.ROOT, "%.1f", x)
}

/** The drawing's numbers as a table (long form: one row per point, per series). */
private fun figuresOf(panel: PlotPanel, spec: PlotSpec, units: Units, monthShort: (Int) -> String, names: List<String>): Pair<List<TableCol>, List<List<TableCell>>> {
    val u = units.unitOf(panel.kind)
    fun num(v: Float) = TableCell.num(units.say(panel.kind, v), if (v.isNaN()) Float.NaN else units.show(panel.kind, v))
    val q = QUANTILES.map { "P${(it * 100).roundToInt()}" }
    return when (panel.xKind) {
        XKind.GROUP -> listOf(TableCol("group", "Group", numeric = false), TableCol("series", "Of", numeric = false), TableCol("n", "Values"), TableCol("min", "Lowest", u)) +
            q.map { TableCol(it.lowercase(), it, u) } + listOf(TableCol("max", "Highest", u)) to panel.boxes.map { b ->
            val d = b.dist
            listOf(TableCell(b.group, b.groupIndex.toDouble()), TableCell.label(listOfNotNull(names.getOrNull(b.place)?.takeIf { names.size > 1 }, b.measure.short).joinToString(" · ")), TableCell.num("${d.n}", d.n.toFloat()), num(d.min), num(d.p10), num(d.p25), num(d.p50), num(d.p75), num(d.p90), num(d.max))
        }
        XKind.VALUE -> {
            val xm = panel.xMeasure!!
            listOf(TableCol("series", "Of", numeric = false), TableCol("x", xm.short, units.unitOf(xm.kind)), TableCol("y", "Value", u)) to panel.series.flatMap { s ->
                s.xs.indices.map { i -> listOf(TableCell.label(s.label.ifEmpty { s.measure.short }), TableCell.num(units.say(xm.kind, s.xs[i]), units.show(xm.kind, s.xs[i])), num(s.ys[i])) }
            }
        }
        else -> {
            val banded = panel.series.any { it.band != null }
            val cols = listOf(TableCol("at", "When", numeric = false), TableCol("series", "Of", numeric = false), TableCol("v", if (banded) "Value / median" else "Value", u)) +
                (if (banded) q.map { TableCol(it.lowercase(), it, u) } else emptyList()) + listOf(TableCol("n", if (panel.xKind == XKind.DATE) "Days" else "Values"))
            cols to panel.series.flatMap { s ->
                s.xs.indices.filter { !s.ys[it].isNaN() || s.band != null }.map { i ->
                    listOf(TableCell(xLabel(panel.xKind, s.xs[i], spec.step, monthShort), s.xs[i].toDouble()), TableCell.label(s.label.ifEmpty { s.measure.short }), num(s.ys[i])) +
                        (if (banded) (0 until 5).map { k -> s.band?.let { num(it[k][i]) } ?: TableCell("") } else emptyList()) +
                        listOf(s.n?.let { TableCell.num("${it[i]}", it[i].toFloat()) } ?: TableCell(""))
                }
            }
        }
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
