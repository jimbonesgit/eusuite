package com.eumeter.euweather

import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.euweather.core.Forecast
import com.eumeter.euweather.core.Model
import com.eumeter.euweather.core.ModelLine
import com.eumeter.euweather.core.ModelRun
import com.eumeter.euweather.core.modelsUrl
import com.eumeter.euweather.core.parseModels
import com.eumeter.euweather.core.GraphColors
import com.eumeter.euweather.core.Meteogram
import com.eumeter.euweather.core.OpenMeteo
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.SkyGlyph
import com.eumeter.euweather.core.WET_MM
import com.eumeter.euweather.core.at
import com.eumeter.euweather.core.codeWord
import com.eumeter.euweather.core.compass
import com.eumeter.euweather.core.parseForecast
import com.eumeter.euweather.core.phrase
import com.eumeter.euweather.core.skyOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.TextStyle as DateTextStyle
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/** A forecast this old is renewed when the app is opened or come back to. */
private const val STALE_MS = 30 * 60_000L

/** A hand refresh sooner than this after the last one is not sent: the models
 *  move hourly at best, and the service is a shared, free one. */
private const val MANNERS_MS = 60_000L

private enum class Overlay { NONE, PLACES, MORE, AROUND, PAST }

@Composable
fun App(store: Store, resumed: Int) {
    var overlay by remember { mutableStateOf(Overlay.NONE) }
    val place = store.selected

    var forecast by remember { mutableStateOf<Forecast?>(null) }
    var shownKey by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var asked by remember { mutableIntStateOf(0) }
    var force by remember { mutableStateOf(false) }
    // What is being looked at: an hour under the finger, a day chosen below.
    var cursor by remember { mutableStateOf<Int?>(null) }
    var day by remember { mutableStateOf<LocalDate?>(null) }
    var runs by remember { mutableStateOf<List<ModelRun>>(emptyList()) }
    val ctx = LocalContext.current.applicationContext
    // A first place chosen can be what makes the background refresh wanted.
    LaunchedEffect(place?.key) { Refresher.arm(ctx) }

    // What is wanted on screen: this place, from this source.
    val source = store.source
    val wantKey = place?.let { it.key + "|" + source?.id.orEmpty() }
    LaunchedEffect(wantKey, resumed, asked) {
        val p = place
        if (p == null) { forecast = null; shownKey = null; return@LaunchedEffect }
        if (shownKey != wantKey) {
            // Another place (or another model): what we kept for it first, at once.
            cursor = null; day = null; problem = null
            forecast = withContext(Dispatchers.IO) { store.cached(p, source) }
            shownKey = wantKey
        }
        val have = forecast
        val age = if (have == null) Long.MAX_VALUE else System.currentTimeMillis() - have.fetchedAt
        val wanted = force
        force = false
        if (age < MANNERS_MS || (!wanted && age < STALE_MS)) return@LaunchedEffect
        busy = true; problem = null
        try {
            val json = withContext(Dispatchers.IO) { OpenMeteo.get(OpenMeteo.forecastUrl(p, source)) }
            val f = withContext(Dispatchers.Default) { parseForecast(json, System.currentTimeMillis(), source) }
            withContext(Dispatchers.IO) { store.keep(p, json, source) }
            forecast = f
            withContext(Dispatchers.IO) { WeatherWidget.updateAll(ctx) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            problem = "Couldn't update"
        } finally {
            busy = false
        }
    }

    // The other models, when asked for (More › Compare models): one extra
    // request beside each fresh forecast, kept like it. It is an extra — a
    // failure here leaves the forecast exactly as it is.
    val wantModels = store.models
    LaunchedEffect(shownKey, forecast?.fetchedAt, wantModels) {
        val p = place; val f = forecast
        if (p == null || f == null || shownKey != wantKey || wantModels.isEmpty()) { runs = emptyList(); return@LaunchedEffect }
        val kept = withContext(Dispatchers.IO) { store.cachedModels(p, wantModels, f) }
        runs = kept?.first.orEmpty()
        if (kept != null && kept.second >= f.fetchedAt - MANNERS_MS && kept.first.all { it.known }) return@LaunchedEffect
        try {
            val json = withContext(Dispatchers.IO) { OpenMeteo.get(modelsUrl(p, wantModels)) }
            val parsed = withContext(Dispatchers.Default) { parseModels(json, wantModels, f) }
            withContext(Dispatchers.IO) { store.keepModels(p, json) }
            runs = parsed
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Keep whatever was kept; say nothing over the forecast.
        }
    }

    val nowMs by produceState(System.currentTimeMillis(), resumed) {
        while (true) { value = System.currentTimeMillis(); delay(30_000) }
    }

    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        val f = forecast
        when {
            place == null -> Column(
                Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            ) {
                Text("euweather", style = MaterialTheme.typography.headlineSmall)
                FilledTonalButton(onClick = { overlay = Overlay.PLACES }) { Text("Choose a place") }
            }
            f == null || f.hourly.size < 2 -> Column(
                Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            ) {
                PlaceName(place) { overlay = Overlay.PLACES }
                if (problem != null && !busy) {
                    Text("No forecast yet — the weather service couldn't be reached.", color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                    FilledTonalButton(onClick = { force = true; asked++ }) { Text("Try again") }
                } else if (busy) Text("Getting the forecast…", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> ForecastScreen(
                place, f, nowMs, store, runs, busy, problem, cursor, day,
                onCursor = { cursor = it },
                onDay = { day = it; cursor = null },
                onRefresh = { force = true; asked++ },
                onPlaces = { overlay = Overlay.PLACES },
                onMore = { overlay = Overlay.MORE },
            )
        }

        // Places and More lie OVER the forecast, so it is as it was on return.
        if (overlay != Overlay.NONE) Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            // Around and Past years are reached from More, and Back returns there.
            BackHandler { overlay = if (overlay == Overlay.AROUND || overlay == Overlay.PAST) Overlay.MORE else Overlay.NONE }
            when (overlay) {
                Overlay.PLACES -> PlacesScreen(store, onDone = { overlay = Overlay.NONE })
                Overlay.AROUND -> if (place != null) AroundScreen(store, place, forecast?.zone, onDone = { overlay = Overlay.MORE })
                Overlay.PAST -> if (place != null) PastScreen(store, place, forecast, onDone = { overlay = Overlay.MORE })
                else -> MoreScreen(store, onDone = { overlay = Overlay.NONE }, onAround = { overlay = Overlay.AROUND }, onPast = { overlay = Overlay.PAST })
            }
        }
    }
}

@Composable
private fun PlaceName(place: Place, onPlaces: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onPlaces).padding(horizontal = 8.dp, vertical = 6.dp)
            .semantics { contentDescription = "${place.name}. Choose a place" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(place.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        Text("  ▾", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A colour per model — none of them the forecast's orange, the rain's blue or the conditions' green. */
private fun modelColor(m: Model): Color = when (m) {
    Model.ECMWF -> Color(0xFFB48CFF)
    Model.ICON -> Color(0xFF3CCFC0)
    Model.GFS -> Color(0xFFFF6B9A)
    Model.METEOFRANCE -> Color(0xFFCFC6BA)
    Model.GEM -> Color(0xFFD6E05A)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ForecastScreen(
    place: Place,
    f: Forecast,
    nowMs: Long,
    store: Store,
    runs: List<ModelRun>,
    busy: Boolean,
    problem: String?,
    cursor: Int?,
    day: LocalDate?,
    onCursor: (Int?) -> Unit,
    onDay: (LocalDate?) -> Unit,
    onRefresh: () -> Unit,
    onPlaces: () -> Unit,
    onMore: () -> Unit,
) {
    val ctx = LocalContext.current
    val h24 = remember { DateFormat.is24HourFormat(ctx) }
    val locale = remember { Locale.getDefault() }
    fun clock(t: LocalDateTime): String = clockText(t.hour, t.minute, h24)
    fun weekday(d: LocalDate): String = d.dayOfWeek.getDisplayName(DateTextStyle.SHORT, locale)

    val h = f.hourly
    val units = store.units
    val scheme = MaterialTheme.colorScheme
    val dark = isSystemInDarkTheme()
    val cool = if (dark) Color(0xFF6FA8FF) else Color(0xFF2F5FB3)
    val colors = GraphColors(
        text = scheme.onSurface, muted = scheme.onSurfaceVariant, warmA = scheme.primary, warmB = scheme.secondary,
        rain = cool, night = if (dark) Color.Black.copy(alpha = 0.28f) else Color.Black.copy(alpha = 0.05f),
        grid = scheme.onSurfaceVariant.copy(alpha = 0.22f),
        good = if (dark) Color(0xFF8FD46A) else Color(0xFF2E7D32),
    )
    val conditions = store.conditions
    val shownRuns = runs.filter { it.known }

    val nowF = f.indexAt(nowMs)
    val nowIdx = if (nowF.isNaN()) -1 else nowF.toInt()
    val dayStart = day?.let { d -> f.indexOfDay(d).takeIf { it >= 0 } }
    val start = dayStart ?: max(0, nowIdx - 1)
    val count = min(48, h.size - start)
    val look = cursor?.takeIf { it in 0 until h.size }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp)) {
        PlaceName(place, onPlaces)

        // ── Now, or the hour under the finger. ──
        val at = look?.toFloat() ?: nowF
        val whole = look ?: nowIdx
        SelectionContainer {
            Column(Modifier.padding(horizontal = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        units.temp(h.temp.at(at)),
                        style = MaterialTheme.typography.displayLarge, fontWeight = FontWeight.Light,
                        modifier = Modifier.weight(1f),
                    )
                    if (whole >= 0) SkyGlyph(skyOf(h.code[whole]), scheme.primary, scheme.secondary, cool, Modifier.size(64.dp))
                }
                Row(Modifier.heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                    val line = when {
                        look != null -> listOf("${weekday(h.time[look].toLocalDate())} ${clock(h.time[look])}", codeWord(h.code[look]))
                            .filter { it.isNotBlank() }.joinToString(" · ")
                        nowIdx >= 0 -> phrase(f, nowIdx, ::clock)
                        else -> ""
                    }
                    Text(line, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                }
                if (whole >= 0) {
                    // Rain shown is the hour STARTING here — the bar to the cursor's right.
                    val wet = h.rain.getOrNull(whole + 1)?.takeIf { !it.isNaN() && it >= WET_MM }
                    val bits = listOfNotNull(
                        h.feels.at(at).takeIf { !it.isNaN() }?.let { "Feels ${units.temp(it)}" },
                        h.wind.at(at).takeIf { !it.isNaN() }?.let { "wind ${units.wind(it)} ${compass(h.windDir[whole])}".trim() },
                        wet?.let { units.rain(it) },
                    ) + conditions.filter { it.holds(h, whole) }.map { it.name }
                    Text(bits.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        if (count >= 2) Meteogram(
            f, start, count, nowF, look, onCursor = { onCursor(it) }, lines = store.lines, units = units,
            hourTick = { hourTickText(it, h24) }, dayLabel = { weekday(it.toLocalDate()) }, colors = colors,
            conditions = conditions, models = shownRuns.map { ModelLine(it.model.title, modelColor(it.model), it.temp) },
        )
        // Which line is which model, with each one's reading at the hour looked at.
        if (shownRuns.isNotEmpty()) FlowRow(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            for (r in shownRuns) Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(modelColor(r.model)))
                Text("  ${r.model.title} ${units.temp(r.temp.at(at))}", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
        }

        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            val fetched = java.time.Instant.ofEpochMilli(f.fetchedAt).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
            val stamp = (if (fetched.toLocalDate() == LocalDate.now()) "" else weekday(fetched.toLocalDate()) + " ") + clock(fetched)
            TextButton(onClick = onRefresh, enabled = !busy) {
                Text(
                    when { busy -> "Updating…"; problem != null -> "$problem · from $stamp"; else -> "Updated $stamp" },
                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.weight(1f))
            // Back to the present — there only while the finger has left it.
            if (look != null) TextButton(onClick = { onCursor(null) }) { Text("Now") }
            TextButton(onClick = onMore) { Text("More") }
        }

        // ── The days. Tapping one moves the graph there; today returns to now. ──
        val known = f.days.filter { !it.min.isNaN() && !it.max.isNaN() }
        val weekLo = known.minOfOrNull { it.min } ?: 0f
        val weekHi = known.maxOfOrNull { it.max } ?: 1f
        val today = if (nowIdx >= 0) h.time[nowIdx].toLocalDate() else null
        val windows = remember(f, conditions) { conditions.map { c -> c to c.windows(h) } }
        for (d in f.days) {
            if (f.indexOfDay(d.date) < 0) continue
            val isToday = d.date == today
            val chosen = if (day == null) isToday else day == d.date
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                    .background(if (chosen) scheme.surfaceVariant.copy(alpha = 0.6f) else Color.Transparent)
                    .clickable { onDay(if (isToday) null else d.date) }
                    .padding(horizontal = 8.dp),
            ) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (isToday) "Today" else weekday(d.date), Modifier.width(56.dp), style = MaterialTheme.typography.bodyLarge)
                SkyGlyph(skyOf(d.code), scheme.primary, scheme.secondary, cool, Modifier.size(28.dp).semantics { contentDescription = codeWord(d.code) })
                Text(
                    if (!d.rain.isNaN() && d.rain >= WET_MM) units.rain(d.rain) else "",
                    Modifier.width(72.dp), style = MaterialTheme.typography.bodySmall, color = cool, textAlign = TextAlign.End, maxLines = 1,
                )
                Text(units.temp(d.min), Modifier.width(44.dp), color = scheme.onSurfaceVariant, textAlign = TextAlign.End)
                Canvas(Modifier.weight(1f).padding(horizontal = 10.dp).height(6.dp)) {
                    val r = CornerRadius(size.height / 2)
                    drawRoundRect(scheme.surfaceVariant, size = size, cornerRadius = r)
                    if (!d.min.isNaN() && !d.max.isNaN() && weekHi > weekLo) {
                        val a = (d.min - weekLo) / (weekHi - weekLo) * size.width
                        val b = (d.max - weekLo) / (weekHi - weekLo) * size.width
                        drawRoundRect(
                            Brush.horizontalGradient(listOf(scheme.primary, scheme.secondary), 0f, size.width),
                            Offset(a, 0f), Size(max(b - a, size.height), size.height), r,
                        )
                    }
                }
                Text(units.temp(d.max), Modifier.width(44.dp), textAlign = TextAlign.Start)
            }
            // Your conditions' windows that open this day — said only when there are any.
            val open = windows.mapNotNull { (c, ws) ->
                ws.firstOrNull { h.time[it.first].toLocalDate() == d.date }?.let { w ->
                    "${c.name} ${clock(h.time[w.first])}–${if (w.last + 1 < h.size) clock(h.time[w.last + 1]) else ""}"
                }
            }
            if (open.isNotEmpty()) Text(
                open.joinToString(" · "), Modifier.padding(start = 56.dp, bottom = 8.dp),
                style = MaterialTheme.typography.bodySmall, color = colors.good,
            )
            }
        }

        Spacer(Modifier.height(16.dp))
        SelectionContainer {
            Text(
                "Forecast from ${store.source?.title ?: "the best model for this place"} · ${OpenMeteo.ATTRIBUTION}",
                Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** An hour as this device words time: "16:00" or "4 pm". */
internal fun clockText(hour: Int, minute: Int, h24: Boolean): String {
    if (h24) return String.format(Locale.ROOT, "%02d:%02d", hour, minute)
    val h12 = if (hour % 12 == 0) 12 else hour % 12
    val half = if (hour < 12) "am" else "pm"
    return if (minute == 0) "$h12 $half" else String.format(Locale.ROOT, "%d:%02d %s", h12, minute, half)
}

/** The graph's hour ticks: "06", or "6a". */
internal fun hourTickText(hour: Int, h24: Boolean): String =
    if (h24) String.format(Locale.ROOT, "%02d", hour) else "${if (hour % 12 == 0) 12 else hour % 12}${if (hour < 12) "a" else "p"}"
