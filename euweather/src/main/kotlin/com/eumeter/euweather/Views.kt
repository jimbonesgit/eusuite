package com.eumeter.euweather

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.eumeter.euweather.core.DailySeries
import com.eumeter.euweather.core.Field
import com.eumeter.euweather.core.FieldMark
import com.eumeter.euweather.core.FieldView
import com.eumeter.euweather.core.Forecast
import com.eumeter.euweather.core.GraphColors
import com.eumeter.euweather.core.Layer
import com.eumeter.euweather.core.MonthBars
import com.eumeter.euweather.core.OpenMeteo
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.SLOTS
import com.eumeter.euweather.core.Span
import com.eumeter.euweather.core.YearChart
import com.eumeter.euweather.core.YearLine
import com.eumeter.euweather.core.archiveUrl
import com.eumeter.euweather.core.compass
import com.eumeter.euweather.core.fieldUrl
import com.eumeter.euweather.core.monthly
import com.eumeter.euweather.core.normals
import com.eumeter.euweather.core.parseDaily
import com.eumeter.euweather.core.parseField
import com.eumeter.euweather.core.percent
import com.eumeter.euweather.core.slot
import com.eumeter.euweather.core.soFar
import com.eumeter.euweather.core.whereIs
import com.eumeter.euweather.core.yearOf
import com.eumeter.euweather.core.yearStats
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Month
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.TextStyle as DateTextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun graphColors(): GraphColors {
    val scheme = MaterialTheme.colorScheme
    val dark = isSystemInDarkTheme()
    return GraphColors(
        text = scheme.onSurface, muted = scheme.onSurfaceVariant, warmA = scheme.primary, warmB = scheme.secondary,
        rain = if (dark) Color(0xFF6FA8FF) else Color(0xFF2F5FB3),
        night = if (dark) Color.Black.copy(alpha = 0.28f) else Color.Black.copy(alpha = 0.05f),
        grid = scheme.onSurfaceVariant.copy(alpha = 0.22f),
        good = if (dark) Color(0xFF8FD46A) else Color(0xFF2E7D32),
    )
}

/** The field is kept this long: the models behind it are renewed every few hours at best. */
private const val FIELD_FRESH_MS = 3 * 3_600_000L

/**
 * AROUND HERE (More › Around here): the forecast as a pattern across the
 * region — see core/Field.kt. One request per look at most, kept three
 * hours; nothing is asked until this screen is opened.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AroundScreen(store: Store, place: Place, zone: ZoneId?, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val h24 = remember { DateFormat.is24HourFormat(ctx) }
    var span by remember { mutableStateOf(Span.NEAR) }
    var layer by remember { mutableStateOf(Layer.RAIN) }
    var field by remember { mutableStateOf<Field?>(null) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var hour by remember { mutableIntStateOf(0) }
    var picked by remember { mutableStateOf(0.5f to 0.5f) }

    LaunchedEffect(place.key, span) {
        problem = null
        val kind = "field_${span.key}"
        val kept = withContext(Dispatchers.IO) { store.readKept(place, kind) }
        val had = kept?.let { (json, at) -> runCatching { withContext(Dispatchers.Default) { parseField(json, place, span, at) } }.getOrNull() }
        field = had
        if (had != null && System.currentTimeMillis() - had.fetchedAt < FIELD_FRESH_MS) return@LaunchedEffect
        busy = true
        try {
            val json = withContext(Dispatchers.IO) { OpenMeteo.get(fieldUrl(place, span)) }
            val f = withContext(Dispatchers.Default) { parseField(json, place, span, System.currentTimeMillis()) }
            withContext(Dispatchers.IO) { store.keepAs(place, kind, json) }
            field = f
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            problem = if (had == null) "The region's forecast couldn't be had." else "Couldn't update — this is from earlier."
        } finally {
            busy = false
        }
    }
    // Open on the present hour.
    LaunchedEffect(field?.fetchedAt, span) {
        val f = field ?: return@LaunchedEffect
        if (f.time.isEmpty()) return@LaunchedEffect
        hour = Duration.between(f.time.first(), LocalDateTime.now(ZoneOffset.UTC)).toHours().toInt().coerceIn(0, f.time.size - 1)
    }

    val colors = graphColors()
    val units = store.units
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Header("Around ${place.name}", onDone)
        FlowRow(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (l in Layer.entries) FilterChip(selected = layer == l, onClick = { layer = l }, label = { Text(l.title) })
        }
        val f = field
        if (f == null || f.time.isEmpty()) {
            Note(if (busy) "Getting the region's forecast…" else problem.orEmpty())
        } else {
            val hr = hour.coerceIn(0, f.time.size - 1)
            val marks = remember(f, store.places) {
                store.places.mapNotNull { p -> f.locate(p.lat, p.lon)?.let { (u, v) -> FieldMark(p.name, u, v, p.key == place.key) } }
            }
            FieldView(
                f, layer, hr, units, colors, marks, picked, onPick = { u, v -> picked = u to v },
                modifier = Modifier.fillMaxWidth().padding(8.dp).aspectRatio(1f).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surface),
            )
            // The hour, in the place's own clock.
            val local = f.time[hr].atOffset(ZoneOffset.UTC).atZoneSameInstant(zone ?: ZoneId.systemDefault()).toLocalDateTime()
            val (u, v) = picked
            val a = when (layer) { Layer.RAIN -> f.rain; Layer.WIND -> f.wind; Layer.TEMP -> f.temp; Layer.CLOUD -> f.cloud }
            val x = f.sample(a, hr, u, v)
            val said = when (layer) {
                Layer.RAIN -> units.rain(x)
                Layer.TEMP -> units.temp(x)
                Layer.CLOUD -> percent(x)
                Layer.WIND -> {
                    val node = (v * (f.n - 1)).roundToInt() * f.n + (u * (f.n - 1)).roundToInt()
                    "${units.wind(x)} from the ${compass(f.dir[node].getOrElse(hr) { Float.NaN })}"
                }
            }
            SelectionContainer {
                Column(Modifier.padding(horizontal = 8.dp)) {
                    Text(
                        "${local.dayOfWeek.getDisplayName(DateTextStyle.SHORT, Locale.getDefault())} ${clockText(local.hour, local.minute, h24)}",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text("${f.whereIs(u, v).replaceFirstChar { it.uppercase() }}: $said", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Slider(
                value = hr.toFloat(), onValueChange = { hour = it.roundToInt() },
                valueRange = 0f..(f.time.size - 1).toFloat(), modifier = Modifier.padding(horizontal = 8.dp),
            )
            problem?.let { Note(it) }
        }
        FlowRow(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (s in Span.entries) FilterChip(selected = span == s, onClick = { span = s }, label = { Text("${s.title} · ${s.km} km each way") })
        }
        Note(
            "A pattern, not a radar: the forecast at 49 points around ${place.name}, filled in between. " +
                "It shows what is coming and from where — not which street is wet. Drag the slider through the hours; touch the picture to ask about a spot.",
        )
        Spacer(Modifier.height(24.dp))
    }
}

/**
 * PAST YEARS (More › Past years): what is usual here, and how this year and
 * the forecast compare — see core/Climate.kt. The ten past years are fetched
 * once per place and kept; this year so far is renewed every few days.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PastScreen(store: Store, place: Place, forecast: Forecast?, onDone: () -> Unit) {
    val locale = remember { Locale.getDefault() }
    val today = remember(forecast) { LocalDate.now(forecast?.zone ?: ZoneId.systemDefault()) }
    val year = today.year
    var past by remember { mutableStateOf<DailySeries?>(null) }
    var current by remember { mutableStateOf<DailySeries?>(null) }
    var busy by remember { mutableStateOf(true) }
    var problem by remember { mutableStateOf<String?>(null) }
    var shown by remember { mutableStateOf(setOf<Int>()) }

    LaunchedEffect(place.key) {
        busy = true; problem = null
        try {
            val kind = "climate_${year - 10}_${year - 1}"
            var json = withContext(Dispatchers.IO) { store.readKept(place, kind)?.first }
            if (json == null) {
                json = withContext(Dispatchers.IO) { OpenMeteo.get(archiveUrl(place, LocalDate.of(year - 10, 1, 1), LocalDate.of(year - 1, 12, 31))) }
                withContext(Dispatchers.IO) { store.keepAs(place, kind, json) }
            }
            past = withContext(Dispatchers.Default) { parseDaily(json) }
            // The archive runs about five days behind the present.
            val end = today.minusDays(6)
            if (end.year == year) {
                val kept = withContext(Dispatchers.IO) { store.readKept(place, "climate_$year") }
                kept?.let { current = runCatching { parseDaily(it.first) }.getOrNull() }
                if (kept == null || System.currentTimeMillis() - kept.second > 3 * 86_400_000L) {
                    val now = withContext(Dispatchers.IO) { OpenMeteo.get(archiveUrl(place, LocalDate.of(year, 1, 1), end)) }
                    withContext(Dispatchers.IO) { store.keepAs(place, "climate_$year", now) }
                    current = parseDaily(now)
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
    fun letter(m: Int) = Month.of(m).getDisplayName(DateTextStyle.NARROW, locale)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Header("Past years", onDone)
        Note(place.name)
        val series = past
        val usual = remember(series) { series?.let { normals(it) } }
        if (series == null || usual == null) {
            Note(if (busy) "Getting ten years of weather for ${place.name} — once; it is kept after this." else problem ?: "There is no past weather for this place.")
            return@Column
        }

        // ── Today against what is usual. ──
        val k = slot(today)
        val day = forecast?.days?.firstOrNull { it.date == today }
        SelectionContainer {
            Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                Text("Today is usually ${units.temp(usual.min[k])} to ${units.temp(usual.max[k])} here.", style = MaterialTheme.typography.titleMedium)
                if (day != null && !day.min.isNaN() && !day.max.isNaN()) {
                    val diff = (day.max + day.min) / 2 - (usual.max[k] + usual.min[k]) / 2
                    val verdict = when { diff >= 2f -> "${units.tempDiff(diff)} warmer than usual"; diff <= -2f -> "${units.tempDiff(diff)} colder than usual"; else -> "about usual" }
                    Text("The forecast is ${units.temp(day.min)} to ${units.temp(day.max)} — $verdict.", style = MaterialTheme.typography.bodyLarge)
                }
            }
        }

        // ── The year. ──
        val cur = current
        val lines = remember(series, cur, forecast, shown) {
            buildList {
                // Past years asked for: their highs, thin, each its own colour.
                for ((i, y) in shown.sorted().withIndex()) add(YearLine(YEAR_COLORS[i % YEAR_COLORS.size], yearOf(series, y).first, width = 1f))
                if (cur != null) { val (mx, mn) = yearOf(cur, year); add(YearLine(colors.warmA, mx)); add(YearLine(colors.warmA.copy(alpha = 0.55f), mn)) }
                if (forecast != null) {
                    val mx = FloatArray(SLOTS) { Float.NaN }; val mn = FloatArray(SLOTS) { Float.NaN }
                    for (d in forecast.days) if (d.date.year == year) { mx[slot(d.date)] = d.max; mn[slot(d.date)] = d.min }
                    add(YearLine(colors.warmB, mx, dashed = true)); add(YearLine(colors.warmB.copy(alpha = 0.6f), mn, dashed = true))
                }
            }
        }
        YearChart(usual, lines, k, units, colors, ::letter, Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(220.dp))
        Note("The band is the usual daily low to high, ${usual.firstYear}–${usual.lastYear}. Orange is this year's highs and lows; dashed, the forecast.")
        FlowRow(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (y in usual.lastYear downTo usual.firstYear) FilterChip(selected = y in shown, onClick = { shown = if (y in shown) shown - y else shown + y }, label = { Text("$y") })
        }
        if (shown.isNotEmpty()) FlowRow(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            for ((i, y) in shown.sorted().withIndex()) Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(14.dp).height(2.dp).background(YEAR_COLORS[i % YEAR_COLORS.size]))
                Text("  $y highs", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        // ── This year so far. ──
        val stand = remember(cur, usual) { cur?.let { soFar(it, usual) } }
        if (cur != null && stand != null) {
            val (diff, fell, usually) = stand
            Section("$year so far")
            SelectionContainer {
                Text(
                    (if (abs(diff) < 0.3f) "About as warm as usual" else "${units.tempDiff(diff)} ${if (diff > 0) "warmer" else "colder"} than usual") +
                        "; ${units.rainTotal(fell)} of rain against a usual ${units.rainTotal(usually)}.",
                    Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.bodyLarge,
                )
            }
            val fallen = FloatArray(SLOTS) { Float.NaN }
            for (i in 0 until cur.size) fallen[slot(cur.dates[i])] = cur.rain[i]
            MonthBars(monthly(usual.rain), monthly(fallen), colors, ::letter, Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp).height(130.dp))
            Note("Rain by month: the wide bars are usual, the blue is this year.")
        }

        // ── Each year, plainly. ──
        val stats = remember(series) { yearStats(series) }
        if (stats.isNotEmpty()) {
            Section("Each year")
            val lo = stats.minOf { it.meanTemp }; val hi = stats.maxOf { it.meanTemp }
            SelectionContainer {
                Column(Modifier.padding(horizontal = 8.dp)) {
                    for (s in stats) Row(Modifier.fillMaxWidth().height(28.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${s.year}", Modifier.width(52.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(units.tempOne(s.meanTemp), Modifier.width(56.dp), textAlign = TextAlign.End)
                        Box(Modifier.weight(1f).padding(horizontal = 10.dp).height(6.dp)) {
                            Box(
                                Modifier.fillMaxWidth(if (hi - lo < 0.05f) 0.5f else 0.12f + 0.88f * (s.meanTemp - lo) / (hi - lo)).height(6.dp)
                                    .clip(RoundedCornerShape(3.dp)).background(Brush.horizontalGradient(listOf(colors.warmA, colors.warmB))),
                            )
                        }
                        Text(units.rainTotal(s.rain), Modifier.width(76.dp), style = MaterialTheme.typography.bodySmall, color = colors.rain, textAlign = TextAlign.End)
                    }
                }
            }
            Note("Each year's average temperature and total rain. Ten years show a spread, not a climate trend — that takes decades.")
        }
        problem?.let { Note(it) }

        Section("The data")
        Note(
            "Past weather here is a reanalysis: a weather model run back over the observations, on a grid of roughly 10–25 km " +
                "(ERA5 and its successors, by ECMWF for Copernicus), through Open-Meteo's archive. It is the weather of the grid square, " +
                "not of a station in it — good for what is usual, less so for one street's frost.",
        )
        Spacer(Modifier.height(24.dp))
    }
}

/** Colours for past years laid on the chart — clear of the band, this year's orange and the rain's blue. */
private val YEAR_COLORS = listOf(Color(0xFFB48CFF), Color(0xFF3CCFC0), Color(0xFFFF6B9A), Color(0xFFD6E05A), Color(0xFFCFC6BA))
