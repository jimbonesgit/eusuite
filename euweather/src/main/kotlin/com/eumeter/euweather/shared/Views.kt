package com.eumeter.euweather

import com.eumeter.euweather.core.daysSaid
import com.eumeter.euweather.core.Glyph
import com.eumeter.euweather.core.GlyphIcon
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.eumeter.euweather.core.AROUND_KM
import com.eumeter.euweather.core.AROUND_NAMES
import com.eumeter.euweather.core.Around
import com.eumeter.euweather.core.DailySeries
import com.eumeter.euweather.core.Forecast
import com.eumeter.euweather.core.GraphColors
import com.eumeter.euweather.core.MonthBars
import com.eumeter.euweather.core.OpenMeteo
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.SLOTS
import com.eumeter.euweather.core.SkyGlyph
import com.eumeter.euweather.core.Units
import com.eumeter.euweather.core.WET_MM
import com.eumeter.euweather.core.YearChart
import com.eumeter.euweather.core.YearLine
import com.eumeter.euweather.core.BoxStrip
import com.eumeter.euweather.core.Dist
import com.eumeter.euweather.core.MonthBoxes
import com.eumeter.euweather.core.YearsChart
import com.eumeter.euweather.core.WindArrow
import com.eumeter.euweather.core.countBelow
import com.eumeter.euweather.core.Kind
import com.eumeter.euweather.core.Measure
import com.eumeter.euweather.core.cumulative
import com.eumeter.euweather.core.cumulativeQuantiles
import com.eumeter.euweather.core.dayAt
import com.eumeter.euweather.core.slotFrom
import com.eumeter.euweather.core.snowYearStart
import com.eumeter.euweather.core.unitOf
import com.eumeter.euweather.core.say
import com.eumeter.euweather.core.show
import com.eumeter.euweather.core.yearName
import com.eumeter.euweather.core.yearsTrend
import androidx.compose.runtime.saveable.rememberSaveable
import com.eumeter.euweather.core.cumulativeRain
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.eumeter.euweather.core.Normals
import com.eumeter.euweather.core.archiveUrl
import com.eumeter.euweather.core.TableCell
import com.eumeter.euweather.core.TableCol
import com.eumeter.euweather.core.aroundDate
import com.eumeter.euweather.core.dist
import com.eumeter.euweather.core.monthDist
import com.eumeter.euweather.core.aroundUrl
import com.eumeter.euweather.core.codeWord
import com.eumeter.euweather.core.compass
import com.eumeter.euweather.core.monthUsual
import com.eumeter.euweather.core.monthYears
import com.eumeter.euweather.core.monthly
import com.eumeter.euweather.core.normals
import com.eumeter.euweather.core.onThisDay
import com.eumeter.euweather.core.parseAround
import com.eumeter.euweather.core.parseDaily
import com.eumeter.euweather.core.records
import com.eumeter.euweather.core.skyOf
import com.eumeter.euweather.core.slot
import com.eumeter.euweather.core.soFar
import com.eumeter.euweather.core.trendPerDecade
import com.eumeter.euweather.core.yearOf
import com.eumeter.euweather.core.yearStats
import com.eumeter.look.EuLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Month
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as DateTextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import com.eumeter.look.EuShapes

/**
 * THE DATA COLOURS, one answer for every drawing in the app. Warm (the
 * temperature, the sun) runs from a soft orange to gold — its own pair,
 * neither the logo's red-orange nor the amber that means "tap me" — and
 * rain is the one cool colour, so the two never read as each other or as a
 * control. The accent (amber) marks "now" and the forecast set among the
 * past.
 */
@Composable
internal fun graphColors(): GraphColors {
    val scheme = MaterialTheme.colorScheme
    val dark = LocalDark.current
    return GraphColors(
        text = scheme.onSurface, muted = scheme.onSurfaceVariant,
        warmA = if (dark) Color(0xFFEC7A3C) else Color(0xFFC65A1E), warmB = if (dark) Color(0xFFF5C451) else Color(0xFFA06F06),
        accent = scheme.primary,
        rain = if (dark) Color(0xFF6FA8FF) else Color(0xFF2F5FB3),
        night = if (dark) Color.Black.copy(alpha = 0.28f) else Color.Black.copy(alpha = 0.05f),
        grid = scheme.onSurfaceVariant.copy(alpha = 0.22f),
        good = if (dark) Color(0xFF8FD46A) else Color(0xFF2E7D32),
    )
}

/** "51.34°N 12.37°E" */
internal fun coords(lat: Double, lon: Double): String =
    if (lat.isNaN() || lon.isNaN()) "–" else String.format(Locale.ROOT, "%.2f°%s %.2f°%s", abs(lat), if (lat >= 0) "N" else "S", abs(lon), if (lon >= 0) "E" else "W")

internal fun stamp(millis: Long): String =
    DateTimeFormatter.ofPattern(com.eumeter.look.EuClock.pattern(com.eumeter.common.EuDate.withTime(), com.eumeter.common.EuDate.PATTERN), Locale.getDefault()).format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

/**
 * WHERE SOMETHING COMES FROM, as plain label → value rows, all selectable.
 * Every data view ends in one of these: which model or dataset, served by
 * whom, for which grid point, fetched when, by exactly which request.
 */
@Composable
internal fun Facts(rows: List<Pair<String, String>>) {
    SelectionContainer {
        Column(Modifier.padding(horizontal = 8.dp)) {
            for ((label, value) in rows) if (value.isNotBlank()) Column(Modifier.padding(vertical = 5.dp)) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** One row of a table of numbers: the first cell reads left, the rest are right-aligned figures. */
@Composable
internal fun NumberRow(cells: List<String>, first: Int = 76, head: Boolean = false, strong: Boolean = false, tint: Color? = null) {
    val style = if (head) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodyMedium
    val color = when { head -> MaterialTheme.colorScheme.onSurfaceVariant; tint != null -> tint; else -> MaterialTheme.colorScheme.onSurface }
    Row(Modifier.fillMaxWidth().heightIn(min = if (head) 24.dp else 30.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        cells.forEachIndexed { i, c ->
            val m = if (i == 0) Modifier.width(first.dp) else Modifier.weight(1f)
            Text(c, m, style = style, color = color, fontWeight = if (strong) FontWeight.SemiBold else null, textAlign = if (i == 0) TextAlign.Start else TextAlign.End, maxLines = 1)
        }
    }
}

/** The nine points are kept this long: the models behind them are renewed every few hours at best. */
private const val AROUND_FRESH_MS = 3 * 3_600_000L

/**
 * AROUND HERE, the basic kind — the contents of its fold on the weather
 * screen: the place and the eight compass points 100 km off, hour by hour
 * (core/Field.kt). Nine points, one request, made only when the fold is
 * first opened, kept three hours.
 */
@Composable
fun AroundContent(store: Store, place: Place, zone: ZoneId?) {
    val h24 = LocalHost.current.is24Hour
    var around by remember(place.key) { mutableStateOf<Around?>(null) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember(place.key) { mutableStateOf<String?>(null) }
    var hour by remember { mutableIntStateOf(0) }

    LaunchedEffect(place.key) {
        val kept = withContext(Dispatchers.IO) { store.readKept(place, "around") }
        val had = kept?.let { (json, at) -> runCatching { parseAround(json, place, at) }.getOrNull() }
        around = had
        if (had != null && System.currentTimeMillis() - had.fetchedAt < AROUND_FRESH_MS) return@LaunchedEffect
        busy = true
        try {
            val json = withContext(Dispatchers.IO) { OpenMeteo.get(aroundUrl(place)) }
            val a = parseAround(json, place, System.currentTimeMillis())
            withContext(Dispatchers.IO) { store.keepAs(place, "around", json) }
            around = a
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            problem = if (had == null) "The forecast around ${place.name} couldn't be had." else "Couldn't update: this is from ${stamp(had.fetchedAt)}."
        } finally {
            busy = false
        }
    }
    LaunchedEffect(around?.fetchedAt) {
        val a = around ?: return@LaunchedEffect
        if (a.time.isNotEmpty()) hour = Duration.between(a.time.first(), LocalDateTime.now(ZoneOffset.UTC)).toHours().toInt().coerceIn(0, a.time.size - 1)
    }

    val units = store.units
    val colors = graphColors()
    val a = around
    if (a == null || a.time.isEmpty()) {
        Note(if (busy) "Getting the forecast around ${place.name}…" else problem.orEmpty())
        return
    }
    val hr = hour.coerceIn(0, a.time.size - 1)
    val local = a.time[hr].atOffset(ZoneOffset.UTC).atZoneSameInstant(zone ?: ZoneId.systemDefault()).toLocalDateTime()
    Text(
        local.dayOfWeek.getDisplayName(DateTextStyle.FULL, Locale.getDefault()) + com.eumeter.look.EuClock.phrase(" " + clockText(local.hour, local.minute, h24)),
        Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.titleSmall,
    )
    // North at the top, as on a map: three rows of three.
    SelectionContainer {
        Column(Modifier.padding(vertical = 6.dp)) {
            for (r in 0 until 3) Row(Modifier.fillMaxWidth()) {
                for (c in 0 until 3) {
                    val p = r * 3 + c
                    val wet = a.rain[p].getOrElse(hr + 1) { Float.NaN }      // the hour starting now
                    Column(
                        Modifier.weight(1f).padding(3.dp).clip(EuShapes.Card)
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (p == 4) 0.9f else 0.45f))
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(if (p == 4) place.name else AROUND_NAMES[p], style = MaterialTheme.typography.labelMedium, color = colors.muted, maxLines = 1)
                        SkyGlyph(skyOf(a.code[p][hr]), colors.warmA, colors.warmB, colors.rain, Modifier.padding(vertical = 3.dp).size(32.dp))
                        Text(units.temp(a.temp[p][hr]), style = MaterialTheme.typography.titleMedium)
                        Text(if (!wet.isNaN() && wet >= WET_MM) units.rain(wet) else codeWord(a.code[p][hr]), style = MaterialTheme.typography.bodySmall, color = if (!wet.isNaN() && wet >= WET_MM) colors.rain else colors.muted, maxLines = 1)
                        // The wind as an arrow that flies with it (the caption below says which way round).
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = "wind ${units.wind(a.wind[p][hr])} from ${compass(a.dir[p][hr])}" }) {
                            WindArrow(a.dir[p][hr], MaterialTheme.colorScheme.onSurface, Modifier.padding(end = 4.dp).size(15.dp))
                            Text(units.wind(a.wind[p][hr]), style = MaterialTheme.typography.bodySmall, color = colors.muted, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }
    }
    val nowHour = remember(a.fetchedAt, hr) { Duration.between(a.time.first(), LocalDateTime.now(ZoneOffset.UTC)).toHours().toInt().coerceIn(0, a.time.size - 1) }
    Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Slider(value = hr.toFloat(), onValueChange = { hour = it.roundToInt() }, valueRange = 0f..(a.time.size - 1).toFloat(), modifier = Modifier.weight(1f))
        // Back to the present — there only once dragged away from it.
        if (hr != nowHour) Pill("Now", onClick = { hour = nowHour }, glyph = Glyph.NOW, modifier = Modifier.padding(start = 8.dp))
    }
    // The nine at this hour as a table — sortable: which way is it warmest, wettest, windiest.
    Fold("As a table", "The nine points at this hour", boxed = false, key = "around-table") {
        DataTable(
            "around", "${place.name} around",
            listOf(
                TableCol("p", "Point", numeric = false), TableCol("temp", "Temp", units.temp.label), TableCol("rain", "Rain next h", units.rain.label),
                TableCol("wind", "Wind", units.wind.label), TableCol("from", "From", numeric = false),
            ),
            (0 until 9).map { p ->
                listOf(
                    TableCell.label(if (p == 4) place.name else AROUND_NAMES[p]), units.tempWholeCell(a.temp[p][hr]), units.rainCell(a.rain[p].getOrElse(hr + 1) { Float.NaN }),
                    units.windCell(a.wind[p][hr]), TableCell(compass(a.dir[p][hr]), a.dir[p][hr].toDouble()),
                )
            },
            first = 110.dp, about = listOf("euweather · around ${place.name} · Open-Meteo best match (${OpenMeteo.ATTRIBUTION}, CC BY 4.0) · fetched ${stamp(a.fetchedAt)}"),
        )
    }
    Note("The eight points are $AROUND_KM km from ${place.name}. Drag through the next two days. Each arrow flies with the wind (it points where the air is GOING), so weather lying behind an arrow that points at you is on its way.")
    problem?.let { Note(it) }
    Fold("Source", "Open-Meteo's best match at nine points · fetched ${stamp(a.fetchedAt)}", boxed = false, key = "around-source") {
        Facts(
            listOf(
                "What" to "The forecast at ${place.name} and at eight points $AROUND_KM km away: nine in all, in one request.",
                "Model" to "Open-Meteo's best match for each point (this does not follow Settings › Forecast from).",
                "Points asked (rounded like everything sent)" to (0 until 9).joinToString("\n") { "${AROUND_NAMES[it]}: ${coords(a.lats[it / 3], a.lons[it % 3])}" },
                "Kept for" to "Three hours, then asked again when this is next opened.",
                "Request" to aroundUrl(place),
                "Licence" to "${OpenMeteo.ATTRIBUTION}, CC BY 4.0.",
            ),
        )
    }
}

/**
 * ONE DATE'S SPREAD, drawn: where its highs and its lows have lain, with
 * the forecast set among them — shared by Climate's "This date" and the
 * "Usual" fold on the weather screen, so the two can never tell it
 * differently.
 */
@Composable
internal fun DateSpread(series: DailySeries, usual: Normals, date: LocalDate, forecastDay: com.eumeter.euweather.core.Day?, units: Units, colors: GraphColors) {
    val locale = remember { Locale.getDefault() }
    fun dayMonth(d: LocalDate) = "${d.dayOfMonth} ${d.month.getDisplayName(DateTextStyle.FULL_STANDALONE, locale)}"
    val k = slot(date)
    val rows = remember(series, date) { onThisDay(series, date.monthValue, date.dayOfMonth) }
    val near = remember(series, k) { aroundDate(series, k, usual.halfWindow) }
    val dh = remember(near) { dist(near.first) }; val dl = remember(near) { dist(near.second) }
    if (dh == null || dl == null) return
    for ((label, d, tint, ticks, mark) in listOf(
        Quint("Highs", dh, colors.warmA, rows.map { it.max }, forecastDay?.max),
        Quint("Lows", dl, colors.rain, rows.map { it.min }, forecastDay?.min),
    )) {
        SelectionContainer {
            Column(Modifier.padding(horizontal = 8.dp).padding(top = 8.dp)) {
                Text("$label: usually ${units.temp(d.p25)} to ${units.temp(d.p75)}", style = MaterialTheme.typography.titleSmall)
            }
        }
        BoxStrip(d, ticks, mark, if (mark != null && !mark.isNaN()) "forecast ${units.temp(mark)}" else "", tint, units, colors, Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(106.dp))
        Figures(listOfNotNull(
            Triple("Median", units.tempOne(d.p50), ""), Triple("Nine in ten", "${units.tempOne(d.p10)} to ${units.tempOne(d.p90)}", ""),
            mark?.takeIf { !it.isNaN() }?.let { m ->
                val below = (if (label == "Highs") near.first else near.second).count { !it.isNaN() && it < m }
                Triple("Forecast ${units.temp(m)}", "${if (label == "Highs") "warmer" else "milder"} than ${(below * 100f / d.n).roundToInt()}%", "of these days")
            },
        ))
    }
    val wetDays = near.third.count { !it.isNaN() && it >= 1f }; val rainKnown = near.third.count { !it.isNaN() }
    val from = date.minusDays(usual.halfWindow.toLong()); val to = date.plusDays(usual.halfWindow.toLong())
    if (rainKnown > 0) SharesBar("Rain on these days", listOf(Share("dry", rainKnown - wetDays, colors.muted.copy(alpha = 0.35f)), Share("rain, 1 mm or more", wetDays, colors.rain)))
    val snowNear = remember(series, k) { series.dates.indices.filter { i -> !series.snow[i].isNaN() && slot(series.dates[i]).let { s -> val d = abs(s - k); minOf(d, SLOTS - d) <= usual.halfWindow } }.map { series.snow[it] } }
    if (snowNear.any { it > 0f }) SharesBar("Snow on these days", listOf(Share("none", snowNear.count { it <= 0f }, colors.muted.copy(alpha = 0.35f)), Share("fresh snow", snowNear.count { it > 0f }, measureColor(com.eumeter.euweather.core.Measure.SNOW, colors))))
    Note("From ${dh.n} days: ${dayMonth(from)} to ${dayMonth(to)} in each year ${usual.firstYear}–${usual.lastYear}." + if (series.hasSnow && snowNear.none { it > 0f }) " No snow fell on any of them." else "")
    Fold("How to read this", boxed = false, key = "spread-how") {
        Note(
            "The box is the middle half of days; the line through it, nine in ten; the bar, the median (half were warmer, half colder); the dots, the most extreme. " +
                "Each tick is ${dayMonth(date)} itself in one year. The diamond is the forecast. The scale runs along the bottom.",
        )
    }
}

/** How many whole past years are read: the span a climate normal is conventionally taken over. */
internal const val CLIMATE_YEARS = 30

/**
 * The past years kept for [place] (and when they were fetched) — fetched
 * now only if [fetch]; the weather screen reads them with fetch = false, so
 * climate shows IN the weather once Climate has been opened for a place,
 * and costs nothing until then.
 */
internal suspend fun pastYears(store: Store, place: Place, year: Int, fetch: Boolean, today: LocalDate = LocalDate.now()): Pair<DailySeries, Long>? {
    val first = year - CLIMATE_YEARS
    val kind = "climate_${first}_${year - 1}"
    if (fetch) askForYearEnd(store, place, today, fetch = true)
    val kept = withContext(Dispatchers.IO) { store.readKept(place, kind) }
    // What is kept, if it can be read: a file that cannot is as good as none, and the next fetch replaces it
    // (kept as it came, an unreadable answer was found again by every later look and never asked for anew).
    val had = kept?.let { k -> withContext(Dispatchers.Default) { runCatching { parseDaily(k.first) }.getOrNull() }?.let { it to k.second } }
    if (had != null && !had.first.hasSnow) {
        // Kept before snowfall came with the rest: from where Explore keeps it, or asked for once.
        val xkind = "climx_${first}_${year - 1}"
        val x = withContext(Dispatchers.IO) { store.readKept(place, xkind) }?.first ?: if (!fetch) null else try {
            withContext(Dispatchers.IO) { OpenMeteo.get(com.eumeter.euweather.core.archiveUrlWith(place, LocalDate.of(first, 1, 1), LocalDate.of(year - 1, 12, 31), com.eumeter.euweather.core.EXTRA_DAILY)).also { store.keepAs(place, xkind, it) } }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
        return (x?.let { j -> withContext(Dispatchers.Default) { runCatching { had.first.withSnow(parseDaily(j)) }.getOrNull() } } ?: had.first) to had.second
    }
    if (had != null || !fetch) return had
    val json = withContext(Dispatchers.IO) { OpenMeteo.get(archiveUrl(place, LocalDate.of(first, 1, 1), LocalDate.of(year - 1, 12, 31))) }
    // Read BEFORE it is kept, for the same reason.
    val series = withContext(Dispatchers.Default) { parseDaily(json) }
    withContext(Dispatchers.IO) { store.keepAs(place, kind, json) }
    return series to System.currentTimeMillis()
}

/**
 * CLIMATE: what is usual at this place and what has actually happened —
 * to BROWSE. One column of folds, each headed by its own key figure, so the
 * closed column already reads as a summary; open any for the drawing and
 * the figures, and inside it again for the tables and the method. Each
 * claim says what it rests on; Source says which dataset, grid point and
 * request. See core/Climate.kt. Thirty past years, fetched once per place.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClimateScreen(store: Store, place: Place, forecast: Forecast?, startDate: LocalDate?, onDone: () -> Unit, header: Boolean = true, /** The previews: the day it is, and every fold open. */ now: LocalDate? = null, openFolds: Boolean = false) {
    val locale = remember { Locale.getDefault() }
    val today = remember(forecast, now) { now ?: LocalDate.now(forecast?.zone ?: ZoneId.systemDefault()) }
    val year = today.year
    val first = year - CLIMATE_YEARS
    var past by remember { mutableStateOf<DailySeries?>(null) }
    var pastAt by remember { mutableStateOf(0L) }
    var current by remember { mutableStateOf<DailySeries?>(null) }
    var busy by remember { mutableStateOf(true) }
    var problem by remember { mutableStateOf<String?>(null) }
    var shown by remember { mutableStateOf(setOf<Int>()) }
    var openMonth by remember { mutableStateOf<Int?>(null) }
    // The date looked at on "This date": the day chosen on the weather screen, else today.
    var date by remember { mutableStateOf(startDate ?: today) }
    var lowsNotHighs by remember { mutableStateOf(false) }
    // The day of the year under the finger on "The year"'s drawings (a slot); null = today.
    var pick by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(place.key) {
        busy = true; problem = null
        try {
            pastYears(store, place, year, fetch = true, today = today)?.let { (series, at) -> past = series; pastAt = at }
            // The archive runs about five days behind the present.
            val end = today.minusDays(6)
            if (end.year == year) {
                val now = withContext(Dispatchers.IO) { store.readKept(place, "climate_$year") }
                now?.let { current = runCatching { parseDaily(it.first) }.getOrNull() }
                if (now == null || System.currentTimeMillis() - now.second > 3 * 86_400_000L) {
                    val fresh = withContext(Dispatchers.IO) { OpenMeteo.get(archiveUrl(place, LocalDate.of(year, 1, 1), end)) }
                    withContext(Dispatchers.IO) { store.keepAs(place, "climate_$year", fresh) }
                    current = parseDaily(fresh)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            problem = if (past == null) "The archive couldn't be reached." else "This year so far couldn't be updated."
        } finally {
            busy = false
        }
    }

    val colors = graphColors()
    val units = store.units
    val longDate = remember { DateTimeFormatter.ofPattern(com.eumeter.common.EuDate.PATTERN, locale) }
    fun letter(m: Int) = Month.of(m).getDisplayName(DateTextStyle.NARROW, locale)
    fun monthName(m: Int) = Month.of(m).getDisplayName(DateTextStyle.FULL_STANDALONE, locale)
    fun dayMonth(d: LocalDate) = "${d.dayOfMonth} ${monthName(d.monthValue)}"

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp)) {
        // Inside Explore the page has the section chips above it in place of a bar.
        if (header) Header("Climate · ${place.name}", onDone)
        val series = past
        val usual = remember(series) { series?.let { normals(it) } }
        if (series == null || usual == null) {
            Note(if (busy) "Getting $CLIMATE_YEARS years of daily weather for ${place.name}, once; it is kept after this." else problem ?: "There is no past weather for this place.")
            return@Column
        }
        val span = "${usual.firstYear}–${usual.lastYear}"
        val cur = current
        val stats = remember(series) { yearStats(series) }
        // The figures the closed folds are headed by.
        val headK = slot(date)
        val stand = remember(cur, usual) { cur?.let { soFar(it, usual) } }
        val slope = remember(stats) { trendPerDecade(stats) }
        val all = remember(series) { records(series) }
        val thisMonth = remember(series, today.monthValue) { monthUsual(series, today.monthValue) }

        run {
            // ── This date: the spread of what it has brought; inside, every year's own figures. ──
            Fold(
                "This date", "${dayMonth(date)}: highs usually ${units.temp(usual.highQ[1][headK])} to ${units.temp(usual.highQ[3][headK])}, lows ${units.temp(usual.lowQ[1][headK])} to ${units.temp(usual.lowQ[3][headK])}",
                initiallyOpen = true, key = "climate-date",
            ) {
                val rows = remember(series, date) { onThisDay(series, date.monthValue, date.dayOfMonth) }
                val day = forecast?.days?.firstOrNull { it.date == date }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconBtn(Glyph.LEFT, "The day before", onClick = { date = date.minusDays(1) })
                    Text(dayMonth(date), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                    IconBtn(Glyph.RIGHT, "The day after", onClick = { date = date.plusDays(1) })
                }
                if (date != today) TextButton(onClick = { date = today }, modifier = Modifier.align(Alignment.CenterHorizontally)) { EuLabel("Back to today") }
                DateSpread(series, usual, date, day, units, colors)
                Fold("Year by year", "${dayMonth(date)} in each of ${rows.size} years", boxed = false, key = "climate-date-years") {
                    // The forecast's row first (pinned there whatever the sort), then every year — sortable: the hottest, the wettest.
                    val cells = buildList {
                        if (day != null) add(listOf(TableCell("${date.year} forecast", date.year + 0.5), units.tempCell(day.max), units.tempCell(day.min), units.rainCell(day.rain)) + if (series.hasSnow) listOf(TableCell("")) else emptyList())
                        for (r in rows) add(listOf(TableCell("${r.year}", r.year.toDouble()), units.tempCell(r.max), units.tempCell(r.min), units.rainCell(r.rain)) + snowCell(series, r.snow, units))
                    }
                    DataTable(
                        "climate-date-years", "${place.name} ${dayMonth(date)} by year", YEAR_COLS(units, series.hasSnow), cells, first = 110.dp,
                        look = { if (day != null && it == 0) RowLook(tint = colors.warmB) else RowLook() }, pinned = if (day != null) setOf(0) else emptySet(),
                        about = climateAbout(place, series),
                    )
                }
            }

            // ── The year, to EXPLORE (Jim, 2026-11-17): two drawings, each read by touch. ──
            Fold(
                "The year", if (stand != null) "$year so far: " + (if (abs(stand.first) < 0.05f) "as warm as usual" else "${units.tempDiff(stand.first)} ${if (stand.first > 0) "warmer" else "colder"} than usual") else "The usual year, and $year against it",
                initiallyOpen = true, key = "climate-year",
            ) {
                // The day the finger is on; today until it has been.
                val at = pick ?: slot(today)
                val atDate = LocalDate.ofYearDay(2024, at + 1)
                fun atName() = "${atDate.dayOfMonth} ${monthName(atDate.monthValue)}"
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !lowsNotHighs, onClick = { lowsNotHighs = false }, label = { Text("Daily highs", maxLines = 1, softWrap = false) })
                        FilterChip(selected = lowsNotHighs, onClick = { lowsNotHighs = true }, label = { Text("Daily lows", maxLines = 1, softWrap = false) })
                    }
                    if (pick != null && pick != slot(today)) Pill("Today", onClick = { pick = null }, glyph = Glyph.NOW, modifier = Modifier.padding(start = 8.dp))
                }
                val q = if (lowsNotHighs) usual.lowQ else usual.highQ
                val mine = remember(cur, lowsNotHighs) { cur?.let { c -> yearOf(c, year).let { if (lowsNotHighs) it.second else it.first } } }
                val ahead = remember(forecast, lowsNotHighs) {
                    forecast?.let { fc -> FloatArray(SLOTS) { Float.NaN }.also { v -> for (d in fc.days) if (d.date.year == year) v[slot(d.date)] = if (lowsNotHighs) d.min else d.max } }
                }
                val lines = remember(series, mine, ahead, shown, lowsNotHighs) {
                    fun side(p: Pair<FloatArray, FloatArray>) = if (lowsNotHighs) p.second else p.first
                    buildList {
                        for ((i, y) in shown.sorted().withIndex()) add(YearLine(YEAR_COLORS[i % YEAR_COLORS.size], side(yearOf(series, y)), width = 1f))
                        if (mine != null) add(YearLine(colors.warmA, mine))
                        if (ahead != null) add(YearLine(colors.accent, ahead, dashed = true, width = 2f))
                    }
                }
                // What the day under the finger says: the usual spread, this year, the forecast, the years laid over.
                SelectionContainer {
                    Column(Modifier.padding(horizontal = 8.dp).padding(top = 6.dp)) {
                        Text(atName() + if (pick == null) " (today)" else "", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Usual ${if (lowsNotHighs) "low" else "high"}: ${units.tempOne(q[1][at])} to ${units.tempOne(q[3][at])} (middle half), median ${units.tempOne(q[2][at])}; nine in ten ${units.tempOne(q[0][at])} to ${units.tempOne(q[4][at])}",
                            style = MaterialTheme.typography.bodySmall, color = colors.muted,
                        )
                        val said = listOfNotNull(
                            mine?.get(at)?.takeIf { !it.isNaN() }?.let { v -> "$year: ${units.tempOne(v)}" + (if (!q[2][at].isNaN()) ", ${units.tempDiff(v - q[2][at])} ${if (v >= q[2][at]) "above" else "below"} the median" else "") },
                            ahead?.get(at)?.takeIf { !it.isNaN() }?.let { "forecast ${units.tempOne(it)}" },
                        ) + shown.sorted().mapNotNull { y -> yearOf(series, y).let { if (lowsNotHighs) it.second else it.first }[at].takeIf { !it.isNaN() }?.let { "$y: ${units.tempOne(it)}" } }
                        if (said.isNotEmpty()) Text(said.joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                YearChart(q, lines, slot(today), units, colors, ::letter, Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 6.dp).height(240.dp), cursor = pick, onCursor = { pick = it })
                Note(
                    "Touch or drag for a day. Grey: where each day's ${if (lowsNotHighs) "low" else "high"} has lain in $span: the darker band the middle half of days, the paler nine in ten, the line the median " +
                        "(each day drawn from ${2 * usual.halfWindow + 1} calendar days × the years). Orange: $year. Dashed: the forecast. The upright line is today.",
                )
                Note("Lay a past year over it:")
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (y in usual.lastYear downTo usual.firstYear) {
                        val i = shown.sorted().indexOf(y)
                        FilterChip(
                            selected = y in shown, onClick = { shown = if (y in shown) shown - y else shown + y }, label = { Text("$y", maxLines = 1, softWrap = false) },
                            leadingIcon = if (i >= 0) ({ Box(Modifier.width(12.dp).height(3.dp).background(YEAR_COLORS[i % YEAR_COLORS.size])) }) else null,
                        )
                    }
                }

                // ── What has fallen since the year began: this year's running total against where past years stood on each day. Snow's year begins at midsummer, so a winter is whole. ──
                val joined = remember(series, cur) { series.then(cur) }
                val snowy = remember(series) { series.snow.any { it > 0f } }
                var ofSnow by rememberSaveable { mutableStateOf(false) }
                val snow = ofSnow && snowy
                val begins = if (snow) snowYearStart(place.lat) else 1
                val mineYear = if (today.monthValue >= begins) year else year - 1
                val byYear = remember(joined, snow) { cumulative(joined, if (snow) joined.snow else joined.rain, begins).filterKeys { it < mineYear } }
                val fallen = remember(joined, snow) { cumulative(joined, if (snow) joined.snow else joined.rain, begins)[mineYear] }
                val fallenQ = remember(byYear) { cumulativeQuantiles(byYear.values) }
                val ink = if (snow) measureColor(Measure.SNOW, colors) else colors.rain
                fun nameOf(y: Int) = if (begins == 1) "$y" else yearName(y + 1, begins)
                fun f(v: Float) = if (snow) units.snow(v) else units.rainTotal(v)
                val fallenLines = remember(byYear, fallen, shown, ink) {
                    buildList {
                        for ((i, y) in shown.sorted().withIndex()) byYear[y]?.let { add(YearLine(YEAR_COLORS[i % YEAR_COLORS.size], it, width = 1f)) }
                        if (fallen != null) add(YearLine(ink, fallen, width = 2f))
                    }
                }
                Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${if (snow) "Snow" else "Rain"} since 1 ${monthName(begins)}", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                    if (snowy) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !ofSnow, onClick = { ofSnow = false }, label = { EuLabel("Rain") })
                        FilterChip(selected = ofSnow, onClick = { ofSnow = true }, label = { EuLabel("Snow") })
                    }
                }
                // This year's total is known only up to the archive's last day: read it there when the finger is past it.
                val lastKnown = fallen?.indexOfLast { !it.isNaN() } ?: -1
                val k = if (pick == null && lastKnown >= 0) lastKnown else slotFrom(atDate, begins)
                val kDate = dayAt(k, begins)
                val before = byYear.values.filter { !it[SLOTS - 1].isNaN() }.map { it[k] }
                Figures(listOfNotNull(
                    Triple("By ${kDate.dayOfMonth} ${monthName(kDate.monthValue)}, usually", "${f(fallenQ[1][k])} to ${f(fallenQ[3][k])}", "median ${f(fallenQ[2][k])}, ${before.size} years"),
                    fallen?.get(k)?.takeIf { !it.isNaN() }?.let { v -> Triple(nameOf(mineYear), f(v), "more than ${countBelow(v, before)} of ${before.size} years") },
                ) + shown.sorted().mapNotNull { y -> byYear[y]?.get(k)?.takeIf { !it.isNaN() }?.let { Triple(nameOf(y), f(it), "") } })
                YearChart(fallenQ, fallenLines, slotFrom(today, begins), units, colors, ::letter, Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 6.dp).height(210.dp),
                    cursor = pick?.let { slotFrom(LocalDate.ofYearDay(2024, it + 1), begins) }, onCursor = { pick = slot(dayAt(it, begins)) }, rain = !snow, snow = snow, startMonth = begins)
                Note(
                    "Added up from 1 ${monthName(begins)}. Grey: where the whole years stood on each day, the middle half and nine in ten, the line the median. " +
                        "${if (snow) "Pale blue" else "Blue"}: ${nameOf(mineYear)}" + (joined.dates.lastOrNull()?.let { ", to ${dayMonth(it)} (the archive runs about five days behind)" } ?: "") + ". The same finger reads both drawings.",
                )

                if (cur != null && stand != null && cur.size > 0) {
                    val (diff, fell, usually) = stand
                    Text("$year so far", Modifier.padding(start = 8.dp, top = 14.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                    Figures(listOfNotNull(
                        Triple("Warmth", if (abs(diff) < 0.05f) "as usual" else "${units.tempDiff(diff)} ${if (diff > 0) "warmer" else "colder"}", "than usual, day by day"),
                        Triple("Rain", units.rainTotal(fell), "usually ${units.rainTotal(usually)}" + if (usually > 0f) ", ${(fell / usually * 100).roundToInt()}% of it" else ""),
                        cur.snow.filter { !it.isNaN() }.takeIf { it.isNotEmpty() && series.snow.any { v -> v > 0f } }?.let { fell ->
                            val by = cumulative(series, series.snow).values.mapNotNull { y -> y[slot(cur.dates.last())].takeIf { v -> !v.isNaN() } }
                            Triple("Snow", units.snow(fell.sum()), dist(by)?.let { "usually ${units.snow(it.p50)}" }.orEmpty())
                        },
                        Triple("Over", daysSaid(cur.size), "to ${dayMonth(cur.dates.last())}"),
                    ))
                    val perMonth = FloatArray(SLOTS) { Float.NaN }
                    for (i in 0 until cur.size) perMonth[slot(cur.dates[i])] = if (snow) cur.snow[i] else cur.rain[i]
                    MonthBars(if (snow) FloatArray(12) { monthUsual(series, it + 1)?.snow ?: Float.NaN } else monthly(usual.rain), monthly(perMonth), colors, ::letter, Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 8.dp, bottom = 8.dp).height(140.dp), units = units, snow = snow, ink = ink)
                    Note("${if (snow) "Snow" else "Rain"} by month: wide bars usual, ${if (snow) "pale blue" else "blue"} $year. The figures are under Months.")
                }
            }

            // ── Months: the usual and this year, as figures; a month opens into its years. ──
            Fold(
                "Months", thisMonth?.let { "${monthName(today.monthValue)}: highs ${units.tempOne(it.high)}, lows ${units.tempOne(it.low)}, ${units.rainTotal(it.rain)}" + if (it.snow >= 0.5f) ", ${units.snow(it.snow)} of snow" else "" } ?: "",
                key = "climate-months", initiallyOpen = openFolds,
            ) {
                var of by rememberSaveable { mutableStateOf("t") }
                val snowy = remember(series) { series.snow.any { it > 0f } }
                ChipRow { for ((id, word) in listOfNotNull("t" to "Temperature", "r" to "Rain", if (snowy) "s" to "Snow" else null)) FilterChip(selected = of == id, onClick = { of = id }, label = { EuLabel(word) }) }
                if (of == "t") {
                    val boxes = remember(series) { (1..12).map { monthDist(series, it) } }
                    MonthBoxes(boxes.map { it.first }, boxes.map { it.second }, units, colors, ::letter, Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 8.dp).height(200.dp))
                    Note("Every day of each month, $span: daily highs in orange, lows in blue. Box: the middle half of days; line: nine in ten; bar: the median.")
                } else {
                    val fell = remember(series, of) { (1..12).map { m -> dist(monthYears(series, m).map { if (of == "s") it.snow else it.rain }) } }
                    SlotChart(fell.mapIndexed { i, d -> Slot(letter(i + 1), lo = d?.min ?: Float.NaN, q1 = d?.p25 ?: Float.NaN, mid = d?.p50 ?: Float.NaN, q3 = d?.p75 ?: Float.NaN, hi = d?.max ?: Float.NaN) },
                        openMonth?.minus(1), { i -> openMonth = (i + 1).takeIf { it != openMonth } }, if (of == "s") Kind.SNOW else Kind.RAIN, units, if (of == "s") measureColor(Measure.SNOW, colors) else colors.rain, "${if (of == "s") "Snow" else "Rain"} in each month, its spread over the years. Tap a month.", Modifier.padding(top = 8.dp))
                    Note("Each month's ${if (of == "s") "snow" else "rain"} in all, $span. Line: the least to the most of the years; box: the middle half; bar: the median.")
                }
                Note("Below, each month's average daily high and low, its rain and its snow in all. Tap a month for every year.")
                val months = remember(series, cur, units) {
                    (1..12).mapNotNull { m ->
                        val u = monthUsual(series, m) ?: return@mapNotNull null
                        val mine = cur?.let { c -> c.dates.indices.filter { c.dates[it].monthValue == m && !c.max[it].isNaN() && !c.min[it].isNaN() } }.orEmpty()
                        // This year's month so far, as an average of high and low — shown with how many days it rests on.
                        val avg = if (cur != null && mine.isNotEmpty()) mine.map { (cur.max[it] + cur.min[it]) / 2 }.average().toFloat() else Float.NaN
                        m to listOf(TableCell(monthName(m), m.toDouble()), units.tempCell(u.high), units.tempCell(u.low), units.rainTotalCell(u.rain)) + snowCell(series, u.snow, units) + listOf(TableCell.num(if (avg.isNaN()) "" else "${units.tempOne(avg)} (${mine.size} d)", units.tempValue(avg)))
                    }
                }
                DataTable(
                    "climate-months", "${place.name} months", listOf(TableCol("m", "Month", numeric = false), TableCol("high", "High", units.temp.label), TableCol("low", "Low", units.temp.label), TableCol("rain", "Rain", units.rain.label)) + (if (series.hasSnow) listOf(TableCol("snow", "Snow", units.unitOf(Kind.SNOW))) else emptyList()) + listOf(TableCol("now", "$year", units.temp.label)),
                    months.map { it.second }, first = 96.dp, about = climateAbout(place, series),
                    look = { RowLook(strong = openMonth == months[it].first) }, onRow = { i -> val m = months[i].first; openMonth = if (openMonth == m) null else m },
                    under = { i ->
                        val m = months[i].first
                        if (openMonth == m) {
                            val ys = remember(series, m) { monthYears(series, m) }
                            DataTable(
                                "climate-month-$m", "${place.name} ${monthName(m)} by year", YEAR_COLS(units, series.hasSnow),
                                ys.map { y -> listOf(TableCell("${y.year}", y.year.toDouble()), units.tempCell(y.high), units.tempCell(y.low), units.rainTotalCell(y.rain)) + snowCell(series, y.snow, units) },
                                first = 96.dp, look = { RowLook(tint = colors.muted) }, about = climateAbout(place, series),
                            )
                        }
                    },
                )
                Note("The last column is $year's average of daily high and low for the month so far, and the days it is over.")
            }

            // ── Records: the extremes of the period, with their dates. ──
            Fold("Records", all.hottest?.let { "Hottest ${units.tempOne(it.value)} on ${longDate.format(it.date)}" } ?: "", key = "climate-records", initiallyOpen = openFolds) {
                Figures(listOfNotNull(
                    all.hottest?.let { Triple("Hottest day", units.tempOne(it.value), longDate.format(it.date)) },
                    all.coldest?.let { Triple("Coldest night", units.tempOne(it.value), longDate.format(it.date)) },
                    all.wettest?.let { Triple("Wettest day", units.rain(it.value), longDate.format(it.date)) },
                    all.snowiest?.let { Triple("Snowiest day", units.snow(it.value), longDate.format(it.date)) },
                    stats.maxByOrNull { it.meanTemp }?.let { Triple("Warmest year", "${it.year}", "averaging ${units.tempOne(it.meanTemp)}") },
                    stats.minByOrNull { it.meanTemp }?.let { Triple("Coldest year", "${it.year}", "averaging ${units.tempOne(it.meanTemp)}") },
                    stats.maxByOrNull { it.rain }?.let { Triple("Wettest year", "${it.year}", units.rainTotal(it.rain)) },
                    stats.minByOrNull { it.rain }?.let { Triple("Driest year", "${it.year}", units.rainTotal(it.rain)) },
                    stats.filter { it.snow > 0f }.maxByOrNull { it.snow }?.let { Triple("Snowiest year", "${it.year}", units.snow(it.snow)) },
                ))
                val byMonth = remember(series) { (1..12).map { records(series, it) } }
                var month by rememberSaveable { mutableStateOf<Int?>(null) }
                fun of(v: (com.eumeter.euweather.core.Records) -> com.eumeter.euweather.core.Extreme?) = FloatArray(12) { v(byMonth[it])?.value ?: Float.NaN }
                LanesPlot((1..12).map { letter(it) }, listOfNotNull(
                    Lane("The hottest and coldest each month has been", Kind.TEMP, colors.warmA, of { it.hottest }, false, of { it.coldest }),
                    Lane("Its wettest day", Kind.RAIN, colors.rain, of { it.wettest }),
                    if (all.snowiest != null) Lane("Its snowiest day", Kind.SNOW, measureColor(Measure.SNOW, colors), FloatArray(12) { byMonth[it].snowiest?.value ?: 0f }) else null,
                ), month, { i -> month = i.takeIf { it != month } }, units, "By month. Tap a month.", Modifier.padding(top = 6.dp), usual = "")
                month?.let { m -> val r = byMonth[m]
                    Text(monthName(m + 1), Modifier.padding(start = 8.dp, top = 6.dp), style = MaterialTheme.typography.titleSmall)
                    Figures(listOfNotNull(
                        r.hottest?.let { Triple("Highest", units.tempOne(it.value), longDate.format(it.date)) }, r.coldest?.let { Triple("Lowest", units.tempOne(it.value), longDate.format(it.date)) },
                        r.wettest?.let { Triple("Wettest day", units.rain(it.value), longDate.format(it.date)) }, r.snowiest?.let { Triple("Snowiest day", units.snow(it.value), longDate.format(it.date)) },
                    ))
                }
                Note("The extremes in $span, of this dataset's grid square, not of a weather station (see Source).")
                Fold("By month", "Each month's highest, lowest, wettest and snowiest day, as a table", boxed = false, key = "climate-records-months") {
                val recs = remember(series, units) {
                    (1..12).map { m ->
                        val r = records(series, m)
                        listOf(
                            TableCell(monthName(m), m.toDouble()),
                            TableCell.num(r.hottest?.let { "${units.tempOne(it.value)} ’${it.date.year % 100}" }.orEmpty(), r.hottest?.let { units.tempValue(it.value) } ?: Float.NaN),
                            TableCell.num(r.coldest?.let { "${units.tempOne(it.value)} ’${it.date.year % 100}" }.orEmpty(), r.coldest?.let { units.tempValue(it.value) } ?: Float.NaN),
                            TableCell.num(r.wettest?.let { "${units.rain(it.value)} ’${it.date.year % 100}" }.orEmpty(), r.wettest?.let { units.rainValue(it.value) } ?: Float.NaN),
                            TableCell.num(r.snowiest?.let { "${units.snow(it.value)} ’${it.date.year % 100}" }.orEmpty(), r.snowiest?.let { units.show(Kind.SNOW, it.value) } ?: Float.NaN),
                        )
                    }
                }
                DataTable(
                    "climate-records-months", "${place.name} records by month",
                    listOf(TableCol("m", "Month", numeric = false), TableCol("hi", "Highest", units.temp.label), TableCol("lo", "Lowest", units.temp.label), TableCol("wet", "Wettest day", units.rain.label), TableCol("snow", "Snowiest day", units.unitOf(Kind.SNOW))),
                    recs, first = 96.dp, about = climateAbout(place, series),
                )
                Note("’18 = in 2018.")
                }
            }

            // ── Years: each one's figures, and the trend with how it is worked out. ──
            Fold(
                "Years", when { slope == null -> "Each year's average and rain"; abs(slope) < 0.05f -> "No trend, $span"; else -> "${if (slope > 0) "Warming" else "Cooling"} ${units.tempDiff(slope)} per decade, $span" },
                key = "climate-years", initiallyOpen = openFolds,
            ) {
                var at by rememberSaveable { mutableStateOf<Int?>(null) }
                val ys = stats.map { it.year }
                fun lane(t: String, k: Kind, c: Color, bars: Boolean, of: (com.eumeter.euweather.core.YearStat) -> Float) = FloatArray(stats.size) { of(stats[it]) }.let { Lane(t, k, c, it, bars, trend = yearsTrend(ys, it)) }
                LanesPlot(ys.map { if (it % 5 == 0) "$it" else "" }, listOfNotNull(
                    lane("Average temperature", Kind.TEMP, colors.warmA, false) { it.meanTemp }, lane("Rain", Kind.RAIN, colors.rain, true) { it.rain },
                    if (stats.any { it.snow > 0f }) lane("Snow", Kind.SNOW, measureColor(Measure.SNOW, colors), true) { it.snow } else null,
                ), at, { i -> at = i.takeIf { it != at } }, units, "Each year, $span. Tap a year.")
                at?.let { stats.getOrNull(it) }?.let { y ->
                    Figures(listOfNotNull(Triple("${y.year}", units.tempOne(y.meanTemp), "on average"), Triple("Rain", units.rainTotal(y.rain), ""), if (y.snow.isNaN()) null else Triple("Snow", units.snow(y.snow), "")))
                }
                Note("A whole line: the trend through the years, where they bear it out; a faint broken one where they scatter too much. It describes this grid square in this dataset: one place, not the planet.")
                // Each year as a row — sortable: the warmest year first, the driest…
                DataTable(
                    "climate-years", "${place.name} years",
                    listOf(TableCol("y", "Year", numeric = false), TableCol("mean", "Average", units.temp.label), TableCol("rain", "Rain", units.rain.label)) + if (series.hasSnow) listOf(TableCol("snow", "Snow", units.unitOf(Kind.SNOW))) else emptyList(),
                    remember(stats, units) { stats.sortedByDescending { it.year }.map { listOf(TableCell("${it.year}", it.year.toDouble()), units.tempCell(it.meanTemp), units.rainTotalCell(it.rain)) + snowCell(series, it.snow, units) } },
                    first = 72.dp, about = climateAbout(place, series),
                )
                Note("Each year's average temperature (the mean of every day's high and low), its rain and its snow in all.")
            }

            // ── Source: which dataset, which grid point, which request. ──
            Fold(
                "Source", "Reanalysis for the grid square at ${coords(series.gridLat, series.gridLon)} · ${series.size} days",
                key = "climate-source",
            ) { Facts(
                listOf(
                    "Dataset" to "Reanalysis: a weather model run back over the observations of the time, giving a consistent record on a grid. " +
                        "Open-Meteo's archive serves ERA5 (ECMWF, for the EU's Copernicus Climate Change Service; about 25 km) refined with ERA5-Land (about 10 km) and, for recent years, ECMWF's higher-resolution analysis.",
                    "What it is not" to "A weather station's record. It is the weather of a grid square: sound for what is usual and for comparing years, weaker for one spot's extremes: a frost hollow or a city centre will differ.",
                    "Grid point" to "${coords(series.gridLat, series.gridLon)}${if (series.elevation.isNaN()) "" else ", ${series.elevation.roundToInt()} m above sea level"}",
                    "Place asked" to "${coords(place.lat, place.lon)} (${place.name}, rounded to two decimals before sending)",
                    "Period" to "1 January ${usual.firstYear} to 31 December ${usual.lastYear}: ${series.size} days. Fetched ${stamp(pastAt)} and kept: the past does not change.",
                    "$year so far" to (cur?.takeIf { it.size > 0 }?.let { "1 January to ${dayMonth(it.dates.last())}: ${daysSaid(it.size)}; renewed every three days. The archive runs about five days behind." } ?: ""),
                    "Quantities" to "Each day's highest and lowest temperature 2 m above ground, its total precipitation (rain and melted snow), and its fresh snow in centimetres.",
                    "“Usual”" to "For a date: the middle half (25th to 75th percentile) of the daily highs, or lows, on the ${2 * usual.halfWindow + 1} calendar days centred on it in every year of the period: about ${usual.samples[slot(today)]} days. " +
                        "The median is the value half of them lie below. For a month: the average of that month's whole-month figures.",
                    "Request (past years)" to archiveUrl(place, LocalDate.of(first, 1, 1), LocalDate.of(year - 1, 12, 31)),
                    "Licence" to "${OpenMeteo.ATTRIBUTION}, CC BY 4.0. Contains modified Copernicus Climate Change Service information.",
                ),
            ) }
        }
        problem?.let { Note(it) }
        Spacer(Modifier.height(24.dp))
    }
}

/** Year, high, low, rain and snow: the columns of every "by year" table in Climate. */
@Suppress("FunctionName")
internal fun YEAR_COLS(units: com.eumeter.euweather.core.Units, snow: Boolean = false) = listOfNotNull(
    TableCol("y", "Year", numeric = false), TableCol("high", "High", units.temp.label), TableCol("low", "Low", units.temp.label), TableCol("rain", "Rain", units.rain.label),
    if (snow) TableCol("snow", "Snow", units.unitOf(com.eumeter.euweather.core.Kind.SNOW)) else null,
)

/** Snowfall as a table's cell, where the days kept have it at all. */
private fun snowCell(s: DailySeries, v: Float, units: com.eumeter.euweather.core.Units): List<TableCell> = if (!s.hasSnow) emptyList() else
    listOf(com.eumeter.euweather.core.Kind.SNOW.let { k -> TableCell.num(units.say(k, v), if (v.isNaN()) Float.NaN else units.show(k, v)) })

/** The first lines of a Climate table's CSV: where its numbers are from. */
internal fun climateAbout(place: Place, s: DailySeries): List<String> = listOf(
    "euweather · ${place.name} · ERA5 reanalysis via the Open-Meteo archive (${OpenMeteo.ATTRIBUTION}, CC BY 4.0)",
    "Grid point ${coords(s.gridLat, s.gridLon)}" + (if (s.elevation.isNaN()) "" else ", ${s.elevation.roundToInt()} m") + " · ${s.dates.firstOrNull()} to ${s.dates.lastOrNull()}",
)

/** One distribution to draw on "This date": its name, the spread, its colour, the date's own values, and the forecast to set among them. */
private data class Quint(val label: String, val d: Dist, val tint: Color, val ticks: List<Float>, val mark: Float?)

/** Colours for past years laid on the chart — clear of the band, this year's orange and the rain's blue. */
private val YEAR_COLORS = listOf(Color(0xFFB48CFF), Color(0xFF3CCFC0), Color(0xFFFF6B9A), Color(0xFFD6E05A), Color(0xFFCFC6BA))
