package com.eumeter.euweather

import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import com.eumeter.euweather.core.Air
import com.eumeter.euweather.core.DailySeries
import com.eumeter.euweather.core.Forecast
import com.eumeter.euweather.core.Line
import com.eumeter.euweather.core.ModelScore
import com.eumeter.euweather.core.Spread
import com.eumeter.euweather.core.airUrl
import com.eumeter.euweather.core.aqiWord
import com.eumeter.euweather.core.ensembleUrl
import com.eumeter.euweather.core.parseAir
import com.eumeter.euweather.core.parseEnsemble
import com.eumeter.euweather.core.parseMetar
import com.eumeter.euweather.core.parseStations
import com.eumeter.euweather.core.parseTruth
import com.eumeter.euweather.core.zoneOf
import com.eumeter.euweather.core.scoreModels
import com.eumeter.euweather.core.Model
import com.eumeter.euweather.core.Normals
import com.eumeter.euweather.core.normals
import com.eumeter.euweather.core.slot
import com.eumeter.euweather.core.ModelLine
import com.eumeter.euweather.core.ModelRun
import com.eumeter.euweather.core.modelsUrl
import com.eumeter.euweather.core.parseModels
import com.eumeter.euweather.core.GraphColors
import com.eumeter.euweather.core.Meteogram
import com.eumeter.euweather.core.OpenMeteo
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.SkyGlyph
import com.eumeter.euweather.core.daySky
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

private enum class Overlay { NONE, PLACES, MORE, PAST, SOURCE, MAP, ACCURACY }

/**
 * What the weather screen can show BESIDE the forecast, each only once it
 * exists: the place's climate (kept after Climate is first got), the
 * ensemble's spread and the air (while their lines are on), and the models'
 * scores here (kept after they are first measured). The screen never
 * fetches the costly ones on its own; it offers them.
 */
class Extras(
    val series: DailySeries? = null,
    val usual: Normals? = null,
    val spread: Spread? = null,
    val air: Air? = null,
    val scores: List<ModelScore> = emptyList(),
    /** The weather station [scores] were measured against, when it was one; null = the reanalysis. */
    val scoredBy: String? = null,
)

/** A kept answer of [kind] if it is at least as new as [freshAfter], else fetched from [url] and kept; the old one stands if that fails. */
private suspend fun <T> keptOrFetched(store: Store, p: Place, kind: String, freshAfter: Long, url: String, parse: (String) -> T?): T? {
    val kept = withContext(Dispatchers.IO) { store.readKept(p, kind) }
    val had = kept?.let { k -> withContext(Dispatchers.Default) { runCatching { parse(k.first) }.getOrNull() } }
    if (had != null && kept.second >= freshAfter) return had
    return try {
        val json = withContext(Dispatchers.IO) { OpenMeteo.get(url) }
        val got = withContext(Dispatchers.Default) { parse(json) }
        if (got != null) withContext(Dispatchers.IO) { store.keepAs(p, kind, json) }
        got ?: had
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        had
    }
}

@Composable
fun App(store: Store, resumed: Int) {
    var overlay by remember { mutableStateOf(Overlay.NONE) }
    // Where Back (and Done) return to from a view: More if it was opened there, else the forecast.
    var back by remember { mutableStateOf(Overlay.NONE) }
    fun open(view: Overlay, from: Overlay = Overlay.NONE) { back = from; overlay = view }
    // Climate, IN the weather: what is usual here, once Climate has been opened for this
    // place (the weather screen never fetches it itself), and the date Climate opens on.
    var series by remember { mutableStateOf<DailySeries?>(null) }
    var usual by remember { mutableStateOf<Normals?>(null) }
    var usualFor by remember { mutableStateOf<String?>(null) }
    var wantClimate by remember { mutableStateOf(false) }
    var climateBusy by remember { mutableStateOf(false) }
    var spread by remember { mutableStateOf<Spread?>(null) }
    var air by remember { mutableStateOf<Air?>(null) }
    var scores by remember { mutableStateOf<List<ModelScore>>(emptyList()) }
    var scoredBy by remember { mutableStateOf<String?>(null) }
    var climateDate by remember { mutableStateOf<LocalDate?>(null) }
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

    val settled = overlay == Overlay.NONE
    // The place's climate: read when it is kept; FETCHED only when asked for (the "Usual" fold's button, or Climate itself).
    LaunchedEffect(place?.key, settled, wantClimate) {
        val p = place
        if (p == null) { usual = null; series = null; usualFor = null; return@LaunchedEffect }
        if (usualFor != p.key) { usual = null; series = null; usualFor = p.key; wantClimate = false }
        if (usual != null || !settled) return@LaunchedEffect
        climateBusy = wantClimate
        try {
            pastYears(store, p, LocalDate.now().year, fetch = wantClimate)?.let { (got, _) ->
                usual = withContext(Dispatchers.Default) { normals(got) }
                series = got
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Not had; the fold still offers it.
        } finally {
            climateBusy = false; wantClimate = false
        }
    }
    // The models' scores here, if they have been measured before (kept; never fetched from this screen).
    LaunchedEffect(place?.key, settled) {
        val p = place
        if (p == null) { scores = emptyList(); return@LaunchedEffect }
        if (!settled) return@LaunchedEffect
        val runsKept = withContext(Dispatchers.IO) { store.readKept(p, "accuracy_runs") }
        val wasKept = withContext(Dispatchers.IO) { store.readKept(p, "accuracy_truth") }
        val metarKept = withContext(Dispatchers.IO) { store.readKept(p, "accuracy_metar") }
        val infoKept = withContext(Dispatchers.IO) { store.readKept(p, "accuracy_stations") }
        // A thermometer's verdict, where one has been asked for, over the reanalysis's (which tilts ECMWF's way).
        val byStation = if (runsKept == null || metarKept == null || infoKept == null) emptyList() else withContext(Dispatchers.Default) {
            runCatching { scoreModels(runsKept.first, parseMetar(metarKept.first, zoneOf(runsKept.first)), Model.entries) }.getOrDefault(emptyList())
        }
        scoredBy = if (byStation.isNotEmpty()) runCatching { parseStations(infoKept!!.first, p).firstOrNull()?.name }.getOrNull() else null
        scores = if (byStation.isNotEmpty()) byStation
        else if (runsKept == null || wasKept == null) emptyList()
        else withContext(Dispatchers.Default) { runCatching { scoreModels(runsKept.first, parseTruth(wasKept.first), Model.entries) }.getOrDefault(emptyList()) }
    }
    // The ensemble's spread and the air: one request each beside a fresh forecast, only while their lines are on.
    val wantSpread = Line.SPREAD in store.lines
    LaunchedEffect(shownKey, forecast?.fetchedAt, wantSpread) {
        val p = place; val f = forecast
        spread = if (p == null || f == null || shownKey != wantKey || !wantSpread) null
        else keptOrFetched(store, p, "ensemble", f.fetchedAt - MANNERS_MS, ensembleUrl(p)) { parseEnsemble(it, f) }
    }
    val wantAir = Line.AIR in store.lines
    LaunchedEffect(shownKey, forecast?.fetchedAt, wantAir) {
        val p = place; val f = forecast
        air = if (p == null || f == null || shownKey != wantKey || !wantAir) null
        else keptOrFetched(store, p, "air", f.fetchedAt - MANNERS_MS, airUrl(p)) { parseAir(it, f) }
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
                place, f, nowMs, store, runs, Extras(series, usual, spread, air, scores, scoredBy), climateBusy, busy, problem, cursor, day,
                onCursor = { cursor = it },
                onDay = { day = it; cursor = null },
                onRefresh = { force = true; asked++ },
                onPlaces = { overlay = Overlay.PLACES },
                onMore = { overlay = Overlay.MORE },
                onSource = { open(Overlay.SOURCE) },
                onMap = { open(Overlay.MAP) },
                onClimate = { d -> climateDate = d; open(Overlay.PAST) },
                onGetClimate = { wantClimate = true },
                onAccuracy = { open(Overlay.ACCURACY) },
            )
        }

        // Places and More lie OVER the forecast, so it is as it was on return.
        if (overlay != Overlay.NONE) Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            BackHandler { overlay = if (overlay == Overlay.PLACES || overlay == Overlay.MORE) Overlay.NONE else back }
            val done = { overlay = back }
            when (overlay) {
                Overlay.PLACES -> PlacesScreen(store, onDone = { overlay = Overlay.NONE })
                Overlay.PAST -> if (place != null) ClimateScreen(store, place, forecast, climateDate, done)
                Overlay.SOURCE -> forecast?.let { f -> if (place != null) SourceScreen(store, place, f, runs, done) }
                Overlay.MAP -> if (place != null) MapScreen(store, place, forecast, done)
                Overlay.ACCURACY -> if (place != null) AccuracyScreen(store, place, done)
                else -> MoreScreen(store, onDone = { overlay = Overlay.NONE })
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
    extras: Extras,
    climateBusy: Boolean,
    busy: Boolean,
    problem: String?,
    cursor: Int?,
    day: LocalDate?,
    onCursor: (Int?) -> Unit,
    onDay: (LocalDate?) -> Unit,
    onRefresh: () -> Unit,
    onPlaces: () -> Unit,
    onMore: () -> Unit,
    onSource: () -> Unit,
    onMap: () -> Unit,
    onClimate: (LocalDate) -> Unit,
    onGetClimate: () -> Unit,
    onAccuracy: () -> Unit,
) {
    val usual = extras.usual
    val ctx = LocalContext.current
    val h24 = remember { DateFormat.is24HourFormat(ctx) }
    val locale = remember { Locale.getDefault() }
    fun clock(t: LocalDateTime): String = clockText(t.hour, t.minute, h24)
    fun weekday(d: LocalDate): String = d.dayOfWeek.getDisplayName(DateTextStyle.SHORT, locale)

    val h = f.hourly
    val units = store.units
    val scheme = MaterialTheme.colorScheme
    val dark = LocalDark.current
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
    val today = if (nowIdx >= 0) h.time[nowIdx].toLocalDate() else null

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
                    if (whole >= 0) SkyGlyph(skyOf(h.code[whole]), scheme.primary, scheme.secondary, cool, Modifier.size(64.dp), night = !h.isDay[whole])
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
                    ) + listOfNotNull(
                        extras.spread?.takeIf { Line.SPREAD in store.lines && it.known[whole] }?.let { sp ->
                            (if (units.temp(sp.t10[whole]) == units.temp(sp.t90[whole])) "9 in 10 runs at ${units.temp(sp.t10[whole])}" else "9 in 10 runs ${units.temp(sp.t10[whole])} to ${units.temp(sp.t90[whole])}") +
                                (if (whole + 1 < h.size && sp.known[whole + 1]) ", rain in ${sp.wet[whole + 1]} of ${sp.members}" else "")
                        },
                        extras.air?.takeIf { Line.AIR in store.lines && !it.aqi[whole].isNaN() }?.let { "air ${it.aqi[whole].toInt()} (${aqiWord(it.aqi[whole])})" },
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
            usual = usual?.let { n -> { date: LocalDate -> slot(date).let { k -> n.lowQ[2][k] to n.highQ[2][k] } } },
            spread = extras.spread, air = extras.air?.aqi,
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
            TextButton(onClick = onMap) { Text("Map") }
            TextButton(onClick = onMore) { Text("More") }
        }

        // ── The days. Tapping one moves the graph there; today returns to now. ──
        val known = f.days.filter { !it.min.isNaN() && !it.max.isNaN() }
        // The bars share one scale: the week's own range, widened to hold what is usual for those dates.
        val usualLows = if (usual == null) emptyList() else f.days.map { usual.lowQ[2][slot(it.date)] }.filter { !it.isNaN() }
        val usualHighs = if (usual == null) emptyList() else f.days.map { usual.highQ[2][slot(it.date)] }.filter { !it.isNaN() }
        val weekLo = (known.map { it.min } + usualLows).minOrNull() ?: 0f
        val weekHi = (known.map { it.max } + usualHighs).maxOrNull() ?: 1f
        val windows = remember(f, conditions) { conditions.map { c -> c to c.windows(h) } }
        // Each day's mark, from its hours: what it is mostly like, not its worst hour.
        val skies = remember(f) { f.days.associate { it.date to daySky(f, it) } }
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
                val sky = skies.getValue(d.date)
                SkyGlyph(sky.sky, scheme.primary, scheme.secondary, cool, Modifier.size(28.dp).semantics { contentDescription = sky.word }, trace = sky.trace)
                Text(
                    if (!d.rain.isNaN() && d.rain >= WET_MM) units.rain(d.rain) else "",
                    Modifier.width(72.dp), style = MaterialTheme.typography.bodySmall, color = cool, textAlign = TextAlign.End, maxLines = 1,
                )
                Text(units.temp(d.min), Modifier.width(44.dp), color = scheme.onSurfaceVariant, textAlign = TextAlign.End)
                Canvas(Modifier.weight(1f).padding(horizontal = 10.dp).height(13.dp)) {
                    val bar = 6.dp.toPx()
                    val r = CornerRadius(bar / 2)
                    drawRoundRect(scheme.surfaceVariant, size = Size(size.width, bar), cornerRadius = r)
                    if (!d.min.isNaN() && !d.max.isNaN() && weekHi > weekLo) {
                        val a = (d.min - weekLo) / (weekHi - weekLo) * size.width
                        val b = (d.max - weekLo) / (weekHi - weekLo) * size.width
                        drawRoundRect(
                            Brush.horizontalGradient(listOf(scheme.primary, scheme.secondary), 0f, size.width),
                            Offset(a, 0f), Size(max(b - a, bar), bar), r,
                        )
                    }
                    // Under it, thin: the usual low to high for this date (the medians) — the forecast against the climate, at a glance.
                    if (usual != null && weekHi > weekLo) {
                        val k = slot(d.date)
                        val ul = usual.lowQ[2][k]; val uh = usual.highQ[2][k]
                        if (!ul.isNaN() && !uh.isNaN()) drawLine(
                            scheme.onSurfaceVariant.copy(alpha = 0.7f),
                            Offset((ul - weekLo) / (weekHi - weekLo) * size.width, size.height - 1.5.dp.toPx()),
                            Offset((uh - weekLo) / (weekHi - weekLo) * size.width, size.height - 1.5.dp.toPx()), 2.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round,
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

        // ── A level deeper, for whoever wants it. Closed, each fold is one line with its own key figure. ──
        Spacer(Modifier.height(12.dp))
        val seen = if (whole >= 0) h.time[whole].toLocalDate() else null          // the date being looked at
        fun dayMonth(d: LocalDate) = "${d.dayOfMonth} ${d.month.getDisplayName(DateTextStyle.FULL_STANDALONE, locale)}"

        // Climate, IN the weather: what this date usually brings, with the forecast set in it.
        if (seen != null) {
            val k = slot(seen)
            val on = f.days.firstOrNull { it.date == seen }
            val series = extras.series
            val have = usual != null && series != null
            val against = if (!have) "" else on?.max?.takeIf { !it.isNaN() && !usual!!.highQ[2][k].isNaN() }?.let { m ->
                val diff = m - usual!!.highQ[2][k]
                " · forecast high ${if (diff >= 0) "+" else "−"}${units.tempDiff(diff)} on the median"
            }.orEmpty()
            // ONE fold either way, so it stays as it was (open) when the thirty years arrive in it.
            Fold(
                "Usual for ${dayMonth(seen)}",
                if (have) "Highs ${units.temp(usual!!.highQ[1][k])} to ${units.temp(usual.highQ[3][k])}, lows ${units.temp(usual.lowQ[1][k])} to ${units.temp(usual.lowQ[3][k])}$against"
                else "What this date normally brings here, from 30 years",
                key = "main-usual",
            ) {
                if (have) {
                    DateSpread(series!!, usual!!, seen, on, units, colors)
                    TextButton(onClick = { onClimate(seen) }) { Text("All of the climate here ›") }
                } else {
                    Note(
                        "Thirty years of daily weather for ${place.name}, fetched once and kept: the forecast is then shown against what the date usually brings — " +
                            "here, behind the graph, and under each day's bar.",
                    )
                    TextButton(onClick = onGetClimate, enabled = !climateBusy) { Text(if (climateBusy) "Getting 30 years…" else "Get it (one large request)") }
                }
            }
        }

        // The sun, from the forecast's own figures.
        val sunDay = f.days.firstOrNull { it.date == seen && it.sunrise != null && it.sunset != null }
        if (sunDay != null) {
            fun length(a: LocalDateTime, b: LocalDateTime) = java.time.Duration.between(a, b).toMinutes().let { "${it / 60} h ${it % 60} min" }
            Fold("Sun", "Up ${clock(sunDay.sunrise!!)}, down ${clock(sunDay.sunset!!)} · ${length(sunDay.sunrise, sunDay.sunset)} of day", key = "main-sun") {
                SelectionContainer {
                    Column {
                        NumberRow(listOf("", "Rise", "Set", "Daylight"), first = 92, head = true)
                        for (d in f.days) if (d.sunrise != null && d.sunset != null) NumberRow(
                            listOf(if (d.date == today) "Today" else "${weekday(d.date)} ${d.date.dayOfMonth}", clock(d.sunrise), clock(d.sunset), length(d.sunrise, d.sunset)),
                            first = 92, tint = if (d.date == seen) scheme.primary else null,
                        )
                    }
                }
                Note("Sunrise and sunset as the forecast service computes them for the place, in its own time.")
            }
        }

        // Which model has been closest here — once measured; offered until then.
        val ahead = extras.scores.filter { it.lead == 1 }.sortedBy { it.mae }
        if (ahead.isNotEmpty()) {
            val best = ahead.first()
            Fold("Which model does best here", "${best.model.title} was closest a day ahead: ${units.tempDiff(best.mae)} off on average, over ${best.hours} hours" +
                    (extras.scoredBy?.let { " (against the thermometer at $it)" } ?: " (against the reanalysis)"), key = "main-models") {
                SelectionContainer {
                    Column {
                        NumberRow(listOf("1 day ahead", "Off by", "Leans"), first = 130, head = true)
                        for (sc in ahead) NumberRow(
                            listOf(sc.model.title, units.tempDiff(sc.mae), when { kotlin.math.abs(sc.bias) < 0.15f -> "neither"; sc.bias > 0 -> "${units.tempDiff(sc.bias)} warm"; else -> "${units.tempDiff(sc.bias)} cold" }),
                            first = 130, tint = if (sc.model == store.source) scheme.primary else null,
                        )
                    }
                }
                if (store.source != best.model) TextButton(onClick = { store.useSource(best.model) }) { Text("Take my forecast from ${best.model.title}") }
                TextButton(onClick = onAccuracy) { Text("Rain, two and three days ahead, and how this is measured ›") }
            }
        } else Fold("Which model does best here", "Each model's last 30 days of forecasts for ${place.name}, measured", key = "main-models") {
            Note("What each model said one to three days ahead, set against what then happened here. Two requests; kept a day.")
            TextButton(onClick = onAccuracy) { Text("Measure them ›") }
        }

        Fold("Around here", "The eight compass points 100 km away, hour by hour", key = "main-around") {
            AroundContent(store, place, f.zone)
        }

        // WHOSE forecast, for WHICH grid point, fetched WHEN.
        val fetchedLocal = java.time.Instant.ofEpochMilli(f.fetchedAt).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
        Fold(
            "Source",
            "${store.source?.title ?: "Best match of models"} via Open-Meteo" + (if (f.elevation.isNaN()) "" else " · grid point ${coords(f.gridLat, f.gridLon)}, ${f.elevation.toInt()} m") + " · fetched ${clock(fetchedLocal)}",
            key = "main-source",
        ) {
            ForecastFacts(store, place, f)
            TextButton(onClick = onSource) { Text("The sentence, the models, and every hour as numbers ›") }
        }
        Spacer(Modifier.height(20.dp))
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
