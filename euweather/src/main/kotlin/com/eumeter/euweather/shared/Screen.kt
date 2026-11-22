package com.eumeter.euweather

import com.eumeter.euweather.core.TableCell
import com.eumeter.euweather.core.TableCol
import com.eumeter.euweather.core.Glyph
import com.eumeter.euweather.core.GlyphIcon
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.euweather.core.Air
import com.eumeter.euweather.core.DailySeries
import com.eumeter.euweather.core.Forecast
import com.eumeter.euweather.core.GraphColors
import com.eumeter.euweather.core.Line
import com.eumeter.euweather.core.Meteogram
import com.eumeter.euweather.core.Model
import com.eumeter.euweather.core.ModelLine
import com.eumeter.euweather.core.ModelRun
import com.eumeter.euweather.core.ModelScore
import com.eumeter.euweather.core.Normals
import com.eumeter.euweather.core.OpenMeteo
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.RainUnit
import com.eumeter.euweather.core.TempUnit
import com.eumeter.euweather.core.WindUnit
import com.eumeter.euweather.core.SkyGlyph
import com.eumeter.euweather.core.Spread
import com.eumeter.euweather.core.WET_MM
import com.eumeter.euweather.core.airUrl
import com.eumeter.euweather.core.aqiWord
import com.eumeter.euweather.core.at
import com.eumeter.euweather.core.codeWord
import com.eumeter.euweather.core.dayLine
import com.eumeter.euweather.core.hourStrip
import com.eumeter.euweather.core.nowFigures
import com.eumeter.euweather.core.compass
import com.eumeter.euweather.core.ensembleUrl
import com.eumeter.euweather.core.hourSpread
import com.eumeter.euweather.core.modelsUrl
import com.eumeter.euweather.core.normals
import com.eumeter.euweather.core.parseAir
import com.eumeter.euweather.core.parseEnsemble
import com.eumeter.euweather.core.parseForecast
import com.eumeter.euweather.core.parseMetar
import com.eumeter.euweather.core.parseModels
import com.eumeter.euweather.core.parseStations
import com.eumeter.euweather.core.parseTruth
import com.eumeter.euweather.core.phrase
import com.eumeter.euweather.core.roundCoord
import com.eumeter.euweather.core.scoreModels
import com.eumeter.euweather.core.skyOf
import com.eumeter.euweather.core.slot
import com.eumeter.euweather.core.sunMark
import com.eumeter.euweather.core.zoneOf
import com.eumeter.euweather.core.forecastLineName
import com.eumeter.euweather.core.graphSpans
import com.eumeter.euweather.core.spanStep
import com.eumeter.euweather.core.spanWords
import kotlin.math.roundToInt
import com.eumeter.look.EuGearMenu
import com.eumeter.look.EuLabel
import com.eumeter.look.EuNavRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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

/** The phone's position is read again on coming back only after this long: weather does not move with a street. */
private const val LOCATE_MS = 10 * 60_000L

private enum class Overlay { NONE, PLACES, MORE, PAST, SOURCE, ACCURACY, EXPLORE }

/** The Map page's name among the pages (the places go by [Place.page]). */
private const val MAP = "map"

/** The page after the last place: add one. */
private const val ADD = "add"

/**
 * EVERYTHING ONE PLACE'S PAGE HOLDS, kept while the app is open so a page
 * swiped back to is as it was left: its forecast, the other models' hours,
 * and what can stand BESIDE the forecast once it exists — the place's
 * climate (kept after Climate is first got), the ensemble's spread and the
 * air (while their lines are on), the models' scores here (kept after they
 * are first measured). A page never fetches the costly ones on its own; it
 * offers them.
 */
class PlaceState {
    var forecast by mutableStateOf<Forecast?>(null)
    var shownKey by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
    var problem by mutableStateOf<String?>(null)
    var asked by mutableIntStateOf(0)
    var force by mutableStateOf(false)
    /** The one update in flight for this place (a pull, the bar's button, coming back to the app all ride on it). */
    var fetching: kotlinx.coroutines.Job? = null
    /** Which update may say it is over: an older one finishing late must not put out a newer one's spinner. */
    var fetchToken = 0
    /** A word for a moment, under the name: why a pull sent nothing ("updated 40 s ago"). */
    var note by mutableStateOf<String?>(null)
    /** The hour under the finger, on the forecast's columns; null = now. */
    var cursor by mutableStateOf<Int?>(null)
    /** The days opened into their detail. */
    var openDays by mutableStateOf(setOf<LocalDate>())
    var runs by mutableStateOf<List<ModelRun>>(emptyList())
    /** The one model picked out among the lines (the others drawn faint). */
    var focus by mutableStateOf<Model?>(null)
    var series by mutableStateOf<DailySeries?>(null)
    var usual by mutableStateOf<Normals?>(null)
    var wantClimate by mutableStateOf(false)
    var climateBusy by mutableStateOf(false)
    var spread by mutableStateOf<Spread?>(null)
    var air by mutableStateOf<Air?>(null)
    var scores by mutableStateOf<List<ModelScore>>(emptyList())
    /** Why the other models are not there, when "Compare models" asked for them and they could not be had. */
    var runsProblem by mutableStateOf<String?>(null)
    /** Why the thirty years could not be got, after "Get it" was tapped. */
    var climateProblem by mutableStateOf<String?>(null)
    /** Why a line that was switched on has nothing to draw (the likely range, the air), by the line's key. */
    var extraProblems by mutableStateOf(mapOf<String, String>())
    /** The weather station [scores] were measured against, when it was one; null = the reanalysis. */
    var scoredBy by mutableStateOf<String?>(null)
}

/** A kept answer of [kind] if it is at least as new as [freshAfter] (or nothing may be [fetch]ed), else fetched from [url] and kept; the old one stands if that fails. */
private suspend fun <T> keptOrFetched(store: Store, p: Place, kind: String, freshAfter: Long, url: String, fetch: Boolean, said: (String?) -> Unit = {}, parse: (String) -> T?): T? {
    val kept = withContext(Dispatchers.IO) { store.readKept(p, kind) }
    val had = kept?.let { k -> withContext(Dispatchers.Default) { runCatching { parse(k.first) }.getOrNull() } }
    if (!fetch || (had != null && kept.second >= freshAfter)) return had
    return try {
        val json = withContext(Dispatchers.IO) { OpenMeteo.get(url) }
        val got = withContext(Dispatchers.Default) { parse(json) }
        if (got != null) withContext(Dispatchers.IO) { store.keepAs(p, kind, json) }
        // An answer with nothing in it for this place is said too: the line was switched on and draws nothing.
        said(if (got == null && had == null) "the service has none for this place" else null)
        got ?: had
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // The person switched this line on: with nothing kept to draw, why not is said under the chips.
        said(if (had == null) OpenMeteo.whyFailed(e) else null)
        had
    }
}

/**
 * Keeps [st] supplied for [place]. What is KEPT on the phone is read
 * whenever the page is composed (so a neighbour peeked at mid-swipe shows
 * at once); the network is asked only while the page is the one settled on
 * ([active]) — a swipe past three places is not three requests.
 */
@Composable
private fun PlaceLoader(store: Store, place: Place, st: PlaceState, active: Boolean, resumed: Int, settled: Boolean) {
    val host = LocalHost.current
    val source = store.source
    val wantKey = place.key + "|" + source?.id.orEmpty()
    // The update runs in the PAGE's scope, not the effect's: the effect is re-run by
    // every key (a pull, coming back, the page settling), and re-running it must not
    // cancel an update halfway — which used to drop the answer, fetch it again, and
    // let the dropped one's late `finally` put out the spinner of the one after it.
    val scope = rememberCoroutineScope()
    LaunchedEffect(wantKey, resumed, st.asked, active) {
        if (st.shownKey != wantKey) {
            // Another model for this place: what we kept for it first, at once.
            st.cursor = null; st.problem = null
            st.forecast = withContext(Dispatchers.IO) { store.cached(place, source) }
            st.shownKey = wantKey
        }
        val wanted = st.force
        st.force = false
        if (!active) return@LaunchedEffect
        // One update at a time: a pull while one is on its way rides on it.
        if (st.fetching?.isActive == true) return@LaunchedEffect
        val have = st.forecast
        val age = if (have == null) Long.MAX_VALUE else System.currentTimeMillis() - have.fetchedAt
        if (age < MANNERS_MS) {
            // Asked by hand, and the forecast is under a minute old: nothing is sent — but it is SAID, not silently dropped.
            if (wanted) st.note = "Up to date — updated ${(age / 1000).coerceAtLeast(1)} s ago"
            return@LaunchedEffect
        }
        if (!wanted && age < STALE_MS) return@LaunchedEffect
        val token = ++st.fetchToken
        // Busy at once, in this frame: the pull's indicator holds instead of snapping back and reappearing.
        st.busy = true; st.problem = null; st.note = null
        st.fetching = scope.launch {
            try {
                val json = withContext(Dispatchers.IO) { OpenMeteo.get(OpenMeteo.forecastUrl(place, source)) }
                val f = withContext(Dispatchers.Default) { parseForecast(json, System.currentTimeMillis(), source) }
                withContext(Dispatchers.IO) { store.keep(place, json, source) }
                // Only onto the page it was asked for (the model may have been changed meanwhile).
                if (st.shownKey == wantKey) st.forecast = f
                withContext(Dispatchers.IO) { host.forecastKept(store, place, f) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (st.fetchToken == token) st.problem = "Couldn't update: " + OpenMeteo.whyFailed(e)
            } finally {
                if (st.fetchToken == token) st.busy = false
            }
        }
    }
    LaunchedEffect(st.note) { if (st.note != null) { delay(3_000); st.note = null } }

    // The other models — only while "Compare models" is on (off until asked
    // for, 2026-11-22): then one extra request beside each fresh forecast,
    // kept like it. It is an extra — a failure here leaves the forecast
    // exactly as it is, and is SAID where the models' chips would be.
    val compare = store.compareModels
    LaunchedEffect(st.shownKey, st.forecast?.fetchedAt, active, compare) {
        val f = st.forecast
        if (f == null || st.shownKey != wantKey || !compare) { st.runs = emptyList(); st.runsProblem = null; return@LaunchedEffect }
        val want = store.models
        val kept = withContext(Dispatchers.IO) { store.cachedModels(place, want, f) }
        st.runs = kept?.first.orEmpty()
        if (!active) return@LaunchedEffect
        val fresh = kept != null && kept.second >= f.fetchedAt - MANNERS_MS
        // A kept answer that lacks a model (kept before all were asked for) is asked again, but not more than every half hour.
        if (fresh && (kept!!.first.all { it.known } || System.currentTimeMillis() - kept.second < STALE_MS)) return@LaunchedEffect
        try {
            val json = withContext(Dispatchers.IO) { OpenMeteo.get(modelsUrl(place, want)) }
            val parsed = withContext(Dispatchers.Default) { parseModels(json, want, f) }
            withContext(Dispatchers.IO) { store.keepModels(place, json) }
            st.runs = parsed
            st.runsProblem = if (parsed.none { it.known }) "The other models have nothing for this place." else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Keep whatever was kept. With nothing kept the person asked for a comparison and got none: say why.
            if (st.runs.none { it.known }) st.runsProblem = "The other models couldn't be fetched: " + OpenMeteo.whyFailed(e) + "."
        }
    }

    // The place's climate: read when it is kept; FETCHED only when asked for (the "Usual" fold's button, or Climate itself).
    LaunchedEffect(settled, st.wantClimate, active) {
        if (st.usual != null || !settled || (st.wantClimate && !active)) return@LaunchedEffect
        val asked = st.wantClimate
        st.climateBusy = asked
        if (asked) st.climateProblem = null
        try {
            pastYears(store, place, LocalDate.now().year, fetch = st.wantClimate)?.let { (got, _) ->
                st.usual = withContext(Dispatchers.Default) { normals(got) }
                st.series = got
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Not had; the fold still offers it — and, when it was asked for by hand, says why it didn't come.
            if (asked) st.climateProblem = "The thirty years couldn't be fetched: " + OpenMeteo.whyFailed(e) + "."
        } finally {
            st.climateBusy = false; st.wantClimate = false
        }
    }
    // The models' scores here, if they have been measured before (kept; never fetched from this screen).
    LaunchedEffect(settled) {
        if (!settled) return@LaunchedEffect
        val runsKept = withContext(Dispatchers.IO) { store.readKept(place, "accuracy_runs") }
        val wasKept = withContext(Dispatchers.IO) { store.readKept(place, "accuracy_truth") }
        val metarKept = withContext(Dispatchers.IO) { store.readKept(place, "accuracy_metar") }
        val infoKept = withContext(Dispatchers.IO) { store.readKept(place, "accuracy_stations") }
        // A thermometer's verdict, where one has been asked for, over the reanalysis's (which tilts ECMWF's way).
        val byStation = if (runsKept == null || metarKept == null || infoKept == null) emptyList() else withContext(Dispatchers.Default) {
            runCatching { scoreModels(runsKept.first, parseMetar(metarKept.first, zoneOf(runsKept.first)), Model.entries) }.getOrDefault(emptyList())
        }
        st.scoredBy = if (byStation.isNotEmpty()) runCatching { parseStations(infoKept!!.first, place).firstOrNull()?.name }.getOrNull() else null
        st.scores = if (byStation.isNotEmpty()) byStation
        else if (runsKept == null || wasKept == null) emptyList()
        else withContext(Dispatchers.Default) { runCatching { scoreModels(runsKept.first, parseTruth(wasKept.first), Model.entries) }.getOrDefault(emptyList()) }
    }
    // The ensemble's spread and the air: one request each beside a fresh forecast, only while their lines are on.
    val wantSpread = Line.SPREAD in store.lines
    LaunchedEffect(st.shownKey, st.forecast?.fetchedAt, wantSpread, active) {
        val f = st.forecast
        st.spread = if (f == null || st.shownKey != wantKey || !wantSpread) null
        else keptOrFetched(store, place, "ensemble", f.fetchedAt - MANNERS_MS, ensembleUrl(place), active, said = { why -> st.extraProblems = if (why == null) st.extraProblems - Line.SPREAD.key else st.extraProblems + (Line.SPREAD.key to "The likely range couldn't be shown: $why.") }) { parseEnsemble(it, f) }
        if (!wantSpread) st.extraProblems = st.extraProblems - Line.SPREAD.key
    }
    val wantAir = Line.AIR in store.lines
    LaunchedEffect(st.shownKey, st.forecast?.fetchedAt, wantAir, active) {
        val f = st.forecast
        st.air = if (f == null || st.shownKey != wantKey || !wantAir) null
        else keptOrFetched(store, place, "air", f.fetchedAt - MANNERS_MS, airUrl(place), active, said = { why -> st.extraProblems = if (why == null) st.extraProblems - Line.AIR.key else st.extraProblems + (Line.AIR.key to "Air quality couldn't be shown: $why.") }) { parseAir(it, f) }
        if (!wantAir) st.extraProblems = st.extraProblems - Line.AIR.key
    }
}

/**
 * THE APP: pages side by side. The MAP (radar for any place) is the leftmost; then
 * HERE — the phone's own position, the page the app opens on once location
 * has been allowed; then the saved places, in the person's order. The bar
 * across the top names the page, shows where it stands among the others
 * (the dots), and opens the list of places — where a place is added,
 * removed or chosen.
 */
@OptIn(ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun App(store: Store, resumed: Int, wanted: String? = null, onWantedTaken: () -> Unit = {}, turn: PageTurn? = null) {
    // Which view lies over the pages — kept across the system ending the process too (rememberSaveable):
    // someone deep in Settings or Explore who answers a call comes back to where they were, not to the first page.
    var overlay by rememberSaveable { mutableStateOf(Overlay.NONE) }
    // Where Back (and Done) return to from a view: More if it was opened there, else the forecast.
    var back by rememberSaveable { mutableStateOf(Overlay.NONE) }
    fun open(view: Overlay, from: Overlay = Overlay.NONE) { back = from; overlay = view }
    // Back from a view: to where it was opened from (Explore, Settings) or the forecast; never round in a loop.
    fun goBack() { overlay = back; back = Overlay.NONE }
    var climateDate by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    val host = LocalHost.current
    val h24 = host.is24Hour
    val states = remember { HashMap<String, PlaceState>() }
    /** A page to bring into view: a place's [Place.page], or [MAP]. */
    var goTo by remember { mutableStateOf<String?>(null) }
    // a page asked for from outside: a family link (eu://euweather/place/<key>)
    LaunchedEffect(wanted) { if (wanted != null) { goTo = wanted; overlay = Overlay.NONE; onWantedTaken() } }
    var note by remember { mutableStateOf<String?>(null) }

    // THE GEAR (docs/FAMILY_UI.md §6): the few settings worth changing without leaving the weather —
    // each of them also on the settings page — and "Open settings" under them.
    val tell = rememberTelling()
    val gear: @Composable () -> Unit = {
        EuGearMenu(onOpenSettings = { overlay = Overlay.MORE }, tint = MaterialTheme.colorScheme.onSurfaceVariant) {
            val u = store.units
            Choice("Temperature", TempUnit.entries.map { it.label }, u.temp.ordinal) { store.useUnits(u.copy(temp = TempUnit.entries[it])) }
            Choice("Wind", WindUnit.entries.map { it.label }, u.wind.ordinal) { store.useUnits(u.copy(wind = WindUnit.entries[it])) }
            Choice("Rain", RainUnit.entries.map { it.label }, u.rain.ordinal) { store.useUnits(u.copy(rain = RainUnit.entries[it])) }
            Divider()
            // The other models' lines over the forecast: the same switch as the chip under the graph.
            Switch("Compare models", store.compareModels) { store.useCompareModels(it) }
            Divider()
            Switch("Notify me: rain", store.tellRain) { store.useTellRain(it); if (it) tell() else host.arm() }
            Switch("Notify me: frost", store.tellFrost) { store.useTellFrost(it); if (it) tell() else host.arm() }
        }
    }

    // HERE follows the phone: once "Use my location" has been allowed, the
    // position is read each time the app is opened or come back to (no more
    // often than every ten minutes) and the first page moves to it. Removing
    // "Here" from Places stops that until the location is asked for again.
    var located by remember { mutableStateOf(0L) }
    LaunchedEffect(resumed) {
        if (!store.hereFollows || !host.locationAllowed() || System.currentTimeMillis() - located < LOCATE_MS) return@LaunchedEffect
        located = System.currentTimeMillis()
        val had = store.places.any { it.here }
        host.locate(onFound = { lat, lon -> store.moveHere(roundCoord(lat), roundCoord(lon)); if (!had) goTo = "here" }, onFail = {})
    }
    // A first place chosen, or another home, can be what makes the background refresh wanted.
    LaunchedEffect(store.selected?.key, store.home?.page) { host.arm() }
    // THE HOME PLACE'S NOTICES where nothing refreshes while closed (the desktop): its forecast is kept
    // current while euweather is open — also while ANOTHER page is the one looked at, which renews only
    // itself — so rain at home is still told. At most once per coming-back, and only with something to tell.
    LaunchedEffect(resumed, store.home?.page, store.anyTelling) {
        val p = store.home ?: return@LaunchedEffect
        if (host.background || !store.anyTelling || p.page == store.selected?.page) return@LaunchedEffect
        val src = store.source
        val kept = withContext(Dispatchers.IO) { store.cached(p, src) }
        if (kept != null && System.currentTimeMillis() - kept.fetchedAt < STALE_MS) return@LaunchedEffect
        try {
            val json = withContext(Dispatchers.IO) { OpenMeteo.get(OpenMeteo.forecastUrl(p, src)) }
            val f = withContext(Dispatchers.Default) { parseForecast(json, System.currentTimeMillis(), src) }
            withContext(Dispatchers.IO) { store.keep(p, json, src); host.forecastKept(store, p, f) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Nobody asked for this one; the next coming-back looks again (and the home page itself says why when opened).
        }
    }

    val nowMs by produceState(System.currentTimeMillis(), resumed) {
        while (true) { value = System.currentTimeMillis(); delay(30_000) }
    }
    val places = store.places
    // A page's state belongs to its SPOT: when "here" moves, what was known of the old spot (its climate, its scores) is not the new one's.
    fun stateOf(p: Place): PlaceState = states.getOrPut(p.page + "|" + p.key) { PlaceState() }
    for (p in places) stateOf(p)

    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        if (places.isEmpty()) {
            // Nothing to show yet: the add page is the whole screen — where the phone is, or a place by name.
            Column(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 60.dp, top = 14.dp)) {
                    Text("euweather", style = MaterialTheme.typography.titleLarge)
                    Text("Where is the weather wanted?", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                AddPlacePage(store, onAdded = { goTo = it.page }, modifier = Modifier.weight(1f))
            }
            // The gear is at the top right from the first screen on (units and the look can be set before any place is).
            Box(Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 6.dp)) { gear() }
        } else {
            val scope = rememberCoroutineScope()
            // Opens on HERE when location is allowed and there is one; else on the place last shown.
            val pager = rememberPagerState(
                initialPage = remember {
                    val here = places.indexOfFirst { it.here }
                    1 + if (here >= 0 && host.locationAllowed()) here else max(0, places.indexOf(store.selected))
                },
            ) { store.places.size + 2 }
            // The page settled on is the place "shown" (what the widget and the telling are about).
            LaunchedEffect(pager.settledPage, places) {
                places.getOrNull(pager.settledPage - 1)?.let { if (it != store.selected) store.select(it) }
            }
            LaunchedEffect(goTo, places) {
                val g = goTo ?: return@LaunchedEffect
                val i = when (g) { MAP -> 0; ADD -> places.size + 1; else -> places.indexOfFirst { it.page == g } + 1 }
                if (i > 0 || g == MAP) pager.animateScrollToPage(i)
                goTo = null
            }
            // A turn asked by the desktop's keys (Ctrl+PageUp/PageDown): to the next or the previous page, never past the ends.
            LaunchedEffect(turn) {
                val t = turn ?: return@LaunchedEffect
                if (overlay == Overlay.NONE) pager.animateScrollToPage((pager.currentPage + t.by).coerceIn(0, pager.pageCount - 1))
            }
            val page = pager.currentPage
            val adding = page == places.size + 1
            val shown = places.getOrNull(page - 1)
            val st = shown?.let { stateOf(it) }
            // Back from the map is back to the weather, not out of the app.
            BackHandler(enabled = (page == 0 || adding) && overlay == Overlay.NONE) { scope.launch { pager.animateScrollToPage(1 + max(0, places.indexOf(store.selected))) } }

            Column(Modifier.fillMaxSize()) {
                val f = st?.forecast
                val status = when {
                    page == 0 -> if (host.hasMap) "Radar anywhere · the next hour · satellite" else "Radar round any place"
                    adding -> if (host.canLocate) "Search by name, or use the phone's location" else "Search by name"
                    st == null -> ""
                    st.busy -> "Updating…"
                    st.note != null -> st.note!!
                    f == null -> st.problem.orEmpty()
                    else -> {
                        val at = java.time.Instant.ofEpochMilli(f.fetchedAt).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
                        val stamp = (if (at.toLocalDate() == LocalDate.now()) "" else at.dayOfWeek.getDisplayName(DateTextStyle.SHORT, Locale.getDefault()) + " ") + clockText(at.hour, at.minute, h24)
                        if (st.problem != null) "${st.problem} · from $stamp" else "Updated $stamp"
                    }
                }
                TopBar(
                    title = when { page == 0 -> if (host.hasMap) "Map" else "Radar"; adding -> "Add a place"; else -> shown?.name.orEmpty() }, here = shown?.here == true, status = status,
                    pages = places.size + 2, page = page, herePage = places.indexOfFirst { it.here } + 1,
                    onPlaces = { overlay = Overlay.PLACES },
                    onRefresh = if (st != null && !st.busy) ({ st.force = true; st.asked++ }) else null,
                    onExplore = { open(Overlay.EXPLORE) },
                    gear = gear,
                    onPage = if (host.pointer) ({ i -> scope.launch { pager.animateScrollToPage(i) } }) else null,
                )
                HorizontalPager(
                    state = pager, modifier = Modifier.fillMaxWidth().weight(1f),
                    key = { if (it == 0) MAP else if (it == places.size + 1) ADD else places.getOrNull(it - 1)?.page ?: "gone$it" },
                ) { n ->
                    if (n == 0) {
                        val about = store.selected
                        // The map itself is made only once the page is settled on: a peek mid-swipe must not start a map (or its requests).
                        if (about != null) MapPage(store, about, forecastOf = { stateOf(it).forecast }, live = pager.settledPage == 0, onOpen = { goTo = it.page }, onExplore = { open(Overlay.EXPLORE) })
                    } else if (n == places.size + 1) {
                        AddPlacePage(store, onAdded = { goTo = it.page })
                    } else {
                        val place = places.getOrNull(n - 1) ?: return@HorizontalPager
                        // Keyed by the spot: when "here" moves, its page starts again for the new one.
                        androidx.compose.runtime.key(place.key) {
                        val ps = stateOf(place)
                        PlaceLoader(store, place, ps, active = pager.settledPage == n, resumed = resumed, settled = overlay == Overlay.NONE)
                        val pf = ps.forecast
                        // DRAG DOWN TO UPDATE (Jim, 2026-11-18), the same as the bar's button, on EVERY state of the
                        // page — the empty one too, where it is wanted most. Its own pull state per page, so a pull
                        // half-made on one page is never shown on the next.
                        val pull = androidx.compose.material3.pulltorefresh.rememberPullToRefreshState()
                        androidx.compose.material3.pulltorefresh.PullToRefreshBox(
                            isRefreshing = ps.busy, onRefresh = { ps.force = true; ps.asked++ }, state = pull, modifier = Modifier.fillMaxSize(),
                        ) {
                        if (pf == null || pf.hourly.size < 2) androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
                        // Scrollable though it fits: a pull is read from the scroll it makes.
                        Column(
                            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                        ) {
                            if (ps.problem != null && !ps.busy) {
                                Text("No forecast yet — the weather service couldn't be reached (" + ps.problem.orEmpty().substringAfter(": ") + ").", color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                                FilledTonalButton(onClick = { ps.force = true; ps.asked++ }) { EuLabel("Try again") }
                            } else {
                                // Working is SHOWN working: the words alone read as a page that had stopped.
                                androidx.compose.material3.CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
                                Text("Getting the forecast for ${place.name}…", color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                            }
                        }
                        } else PlacePage(
                            place, pf, nowMs, store, ps,
                            onSource = { open(Overlay.SOURCE) },
                            onClimate = { d -> climateDate = d; open(Overlay.PAST) },
                            onAccuracy = { open(Overlay.ACCURACY) },
                            onExplore = { open(Overlay.EXPLORE) },
                            onMap = { goTo = MAP },
                        )
                        }
                        }
                    }
                }
            }
        }

        // Places and More lie OVER the pages, so they are as they were on return.
        if (overlay != Overlay.NONE) Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            BackHandler { if (overlay == Overlay.PLACES || overlay == Overlay.MORE || overlay == Overlay.EXPLORE) { overlay = Overlay.NONE; back = Overlay.NONE } else goBack() }
            val done = { goBack() }
            val place = store.selected
            val st = place?.let { states[it.page + "|" + it.key] }
            when (overlay) {
                Overlay.PLACES -> PlacesScreen(store, onDone = { overlay = Overlay.NONE }, onPick = { goTo = it.page }, onAdd = { overlay = Overlay.NONE; goTo = ADD })
                Overlay.PAST -> if (place != null) ClimateScreen(store, place, st?.forecast, climateDate, done)
                Overlay.SOURCE -> st?.forecast?.let { f -> if (place != null) SourceScreen(store, place, f, st.runs, done) }
                Overlay.ACCURACY -> if (place != null) AccuracyScreen(store, place, done)
                // EXPLORE: the past of any places, asked any way; Climate and the models' record open from it and come back to it.
                Overlay.EXPLORE -> if (place != null) ExploreScreen(
                    store, place, st?.forecast?.zone, onDone = { overlay = Overlay.NONE; back = Overlay.NONE },
                    onClimate = { climateDate = null; open(Overlay.PAST, from = Overlay.EXPLORE) },
                    onModels = { open(Overlay.ACCURACY, from = Overlay.EXPLORE) },
                )
                else -> MoreScreen(store, onDone = { overlay = Overlay.NONE })
            }
        }
    }
}

/**
 * THE BAR ACROSS THE TOP, in eumeter's manner: two quiet lines at the left
 * (the page's name; under it where it stands among the pages and how fresh
 * it is), the icons at the right — update, the map, and the family's gear
 * last. The whole left side opens Places — the name carries the fold's
 * down arrow to say so.
 */
@Composable
private fun TopBar(
    title: String, here: Boolean, status: String, pages: Int, page: Int, herePage: Int,
    onPlaces: () -> Unit, onRefresh: (() -> Unit)?, onExplore: () -> Unit, gear: @Composable () -> Unit,
    onPage: ((Int) -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    // The status has its own line when the marks and it would not fit beside each other (measured at the person's text size).
    val tm = androidx.compose.ui.text.rememberTextMeasurer()
    val statusW = with(androidx.compose.ui.platform.LocalDensity.current) { tm.measure(status, MaterialTheme.typography.bodySmall).size.width.toDp() }
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
    val narrow = statusW + (pages * 20).dp + 48.dp * 4 > maxWidth
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(
            Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = onPlaces).padding(horizontal = 8.dp, vertical = 4.dp)
                .semantics { contentDescription = "$title. Page ${page + 1} of $pages. Places" },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (here) GlyphIcon(Glyph.HERE, scheme.primary, Modifier.padding(end = 7.dp).size(15.dp))
                Text(title, style = MaterialTheme.typography.titleLarge, color = scheme.onBackground, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                GlyphIcon(Glyph.DOWN, scheme.onSurfaceVariant, Modifier.padding(start = 4.dp).size(18.dp))
            }
            Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                // The pages, as marks: the map, here, a dot a place, and the add page's plus. The one shown is in the accent —
                // and large enough to be read as "there are more pages, swipe" (they were 6–11 dp: 2026-11-22).
                for (i in 0 until pages) {
                    val tint = if (i == page) scheme.primary else scheme.onSurfaceVariant.copy(alpha = 0.45f)
                    // With a mouse (the desktop) a mark is clicked to turn to its page: no swipe there.
                    val turn = if (onPage == null) Modifier else Modifier.clip(CircleShape).clickable(role = Role.Tab) { onPage(i) }.padding(3.dp)
                    when (i) {
                        0 -> GlyphIcon(Glyph.MAP, tint, turn.padding(end = 6.dp).size(15.dp))
                        pages - 1 -> GlyphIcon(Glyph.ADD, tint, turn.padding(end = 6.dp).size(15.dp))
                        herePage -> GlyphIcon(Glyph.HERE, tint, turn.padding(end = 6.dp).size(13.dp))
                        else -> Box(turn.padding(end = 6.dp).size(if (i == page) 10.dp else 8.dp).clip(CircleShape).background(tint))
                    }
                }
                // Beside the marks while there is room; else on its own line under them (a narrow phone, large text).
                if (status.isNotBlank() && !narrow) Text(status, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
            if (status.isNotBlank() && narrow) Text(status, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (page != 0 && page != pages - 1) IconBtn(Glyph.REFRESH, "Update the forecast", onClick = { onRefresh?.invoke() }, enabled = onRefresh != null)
        // Explore: the past of any places, asked any way (the map is the page at the far left).
        IconBtn(Glyph.CHART, "Explore the past", onClick = onExplore)
        // The gear is the LAST action: a tap drops the quick settings down, "Open settings" under them.
        gear()
    }
    }
}

/** The bar as a preview draws it (euweather-desktop's ExploreScreensPreview): [pages] marks, the third the shown one. */
@Composable
internal fun TopBarPreview(title: String, status: String, pages: Int) =
    TopBar(title, here = false, status = status, pages = pages, page = 2, herePage = 1, onPlaces = {}, onRefresh = {}, onExplore = {}, gear = { IconBtn(Glyph.GEAR, "Settings", onClick = {}) })

/** A place's page as a preview draws it (euweather-desktop's PlacePagePreview): [f] as it stands at [nowMs], [st] holding what is laid over it. Nothing is fetched. */
@Composable
internal fun PlacePagePreview(place: Place, f: Forecast, nowMs: Long, store: Store, st: PlaceState) =
    PlacePage(place, f, nowMs, store, st, onSource = {}, onClimate = {}, onAccuracy = {}, onExplore = {}, onMap = {})

/** A colour per model — none of them the forecast's warm line, the rain's blue or the conditions' green. */
internal fun modelColor(m: Model): Color = when (m) {
    Model.ECMWF -> Color(0xFFB48CFF)
    Model.ICON -> Color(0xFF3CCFC0)
    Model.GFS -> Color(0xFFFF6B9A)
    Model.METEOFRANCE -> Color(0xFFCFC6BA)
    Model.GEM -> Color(0xFFD6E05A)
}

/** How times and days are worded on this phone. */
internal class Wording(val h24: Boolean, val locale: Locale) {
    fun clock(t: LocalDateTime): String = clockText(t.hour, t.minute, h24)
    fun weekday(d: LocalDate): String = d.dayOfWeek.getDisplayName(DateTextStyle.SHORT, locale)
    fun length(a: LocalDateTime, b: LocalDateTime): String = java.time.Duration.between(a, b).toMinutes().let { "${it / 60} h ${it % 60} min" }
}

/** Sunrise or sunset, small: the mark and its time. */
@Composable
internal fun SunTime(up: Boolean, text: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = (if (up) "Sunrise " else "Sunset ") + text }) {
        androidx.compose.foundation.Canvas(Modifier.size(16.dp)) { sunMark(androidx.compose.ui.geometry.Offset(size.width / 2, size.height * 0.62f), size.width * 0.4f, up, color) }
        Text(" $text", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

/**
 * ONE PLACE'S PAGE: now (or the hour under the finger) with the sun's
 * times; the next two days as the graph, the models' lines on it and their
 * chips right under it; the days, each opening into its own detail; then
 * the folds for whoever wants a level deeper.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun PlacePage(
    place: Place,
    f: Forecast,
    nowMs: Long,
    store: Store,
    st: PlaceState,
    onSource: () -> Unit,
    onClimate: (LocalDate) -> Unit,
    onAccuracy: () -> Unit,
    onExplore: () -> Unit,
    onMap: () -> Unit,
) {
    val usual = st.usual
    val is24 = LocalHost.current.is24Hour
    val words = remember(is24) { Wording(is24, Locale.getDefault()) }
    val locale = words.locale
    fun clock(t: LocalDateTime): String = words.clock(t)
    fun weekday(d: LocalDate): String = words.weekday(d)

    val h = f.hourly
    val units = store.units
    val scheme = MaterialTheme.colorScheme
    val colors = graphColors()
    // The spread and the air are laid on a forecast's hours. For the moment between a new forecast arriving and
    // their being laid on IT, they are still the old one's: used only if they are as long as these hours.
    val spread = st.spread?.takeIf { it.fits(h.size) }
    val air = st.air?.takeIf { it.aqi.size == h.size }
    val conditions = store.conditions
    // The model the forecast itself comes from (Settings › Forecast from) is the forecast's own line — not drawn twice.
    // The other models are there only while "Compare models" is on; inside it each is plainly shown or hidden.
    val compare = store.compareModels
    val known = if (compare) st.runs.filter { it.known && it.model != store.source } else emptyList()
    val hidden = store.hiddenModels
    val drawn = known.filter { it.model !in hidden }
    val modelLines = drawn.map { ModelLine(it.model.title, modelColor(it.model), it.temp, it.rain) }
    val host = LocalHost.current

    val nowF = f.indexAt(nowMs)
    val nowIdx = if (nowF.isNaN()) -1 else nowF.toInt()
    val start = max(0, nowIdx - 1)
    // How wide the graph looks: the person's span (the slider under it), as far as the forecast reaches.
    val spans = graphSpans(h.size - start)
    val spanAt = spanStep(spans, store.graphSpan)
    val count = spans.getOrNull(spanAt) ?: 0
    val look = st.cursor?.takeIf { it in 0 until h.size }
    val today = if (nowIdx >= 0) h.time[nowIdx].toLocalDate() else null
    val usualOf: ((LocalDate) -> Pair<Float, Float>?)? = usual?.let { n -> { date: LocalDate -> slot(date).let { k -> n.lowQ[2][k] to n.highQ[2][k] } } }

    // (Drag down to update is round the whole page, in App.)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(bottom = 8.dp)) {
        // ── Now, or the hour under the finger. ──
        val at = look?.toFloat() ?: nowF
        val whole = look ?: nowIdx
        val seen = if (whole >= 0) h.time[whole].toLocalDate() else null          // the date being looked at
        SelectionContainer {
            Column(Modifier.padding(horizontal = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        units.temp(h.temp.at(at)),
                        style = MaterialTheme.typography.displayLarge, fontWeight = FontWeight.Light,
                        modifier = Modifier.weight(1f),
                    )
                    if (whole >= 0) SkyGlyph(skyOf(h.code[whole]), colors.warmA, colors.warmB, colors.rain, Modifier.size(64.dp), night = !h.isDay[whole])
                }
                // THE DAY IN ONE LINE, right under the temperature (2026-11-22: the high and low were a screen and a half down):
                // today's — or, while another hour is looked at, that hour's day's. The service's daily figures (Source says which).
                val dayOn = f.days.firstOrNull { it.date == seen }
                val dayWords = dayOn?.let { dayLine(it, if (it.date == today) "Today" else weekday(it.date), units) }.orEmpty()
                if (dayWords.isNotEmpty()) Text(dayWords, style = MaterialTheme.typography.titleMedium)
                Row(Modifier.heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                    val line = when {
                        look != null -> listOf("${weekday(h.time[look].toLocalDate())} ${clock(h.time[look])}", codeWord(h.code[look]))
                            .filter { it.isNotBlank() }.joinToString(" · ")
                        nowIdx >= 0 -> phrase(f, nowIdx, ::clock)
                        else -> ""
                    }
                    // While another hour is looked at the line names it IN THE ACCENT: the big figure above is that hour's, not now's.
                    Text(line, style = MaterialTheme.typography.bodyLarge, color = if (look != null) scheme.primary else scheme.onSurface, modifier = Modifier.weight(1f))
                    // Back to the present — there only while the finger has left it. Otherwise the radar, one named tap from the top.
                    if (look != null) Pill("Now", onClick = { st.cursor = null }, glyph = Glyph.NOW, modifier = Modifier.padding(start = 8.dp))
                    else Pill("Radar", onClick = onMap, glyph = Glyph.MAP, modifier = Modifier.padding(start = 8.dp))
                }
                if (whole >= 0) {
                    // Rain shown is the hour STARTING here — the bar to the cursor's right.
                    val wet = h.rain.getOrNull(whole + 1)?.takeIf { !it.isNaN() && it >= WET_MM }
                    val bits = listOfNotNull(
                        h.feels.at(at).takeIf { !it.isNaN() }?.let { "Feels ${units.temp(it)}" },
                        h.wind.at(at).takeIf { !it.isNaN() }?.let { "wind ${units.wind(it)} ${compass(h.windDir[whole])}".trim() },
                        wet?.let { units.rain(it) },
                    ) + listOfNotNull(
                        spread?.takeIf { Line.SPREAD in store.lines && it.known[whole] }?.let { sp ->
                            (if (units.temp(sp.t10[whole]) == units.temp(sp.t90[whole])) "9 in 10 runs at ${units.temp(sp.t10[whole])}" else "9 in 10 runs ${units.temp(sp.t10[whole])} to ${units.temp(sp.t90[whole])}") +
                                (if (whole + 1 < h.size && sp.known[whole + 1]) ", rain in ${sp.wet[whole + 1]} of ${sp.members}" else "")
                        },
                        air?.takeIf { Line.AIR in store.lines && !it.aqi[whole].isNaN() }?.let { "air ${it.aqi[whole].toInt()} (${aqiWord(it.aqi[whole])})" },
                    ) + conditions.filter { it.holds(h, whole) }.map { it.name }
                    Text(bits.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                }
                // (Sunrise and sunset are on the graph, at its foot, and in the Sun fold — not said again here.)
            }
        }

        // ── The coming hours, plainly: time, sky, temperature, chance of rain. A tap reads that hour above. ──
        if (nowIdx >= 0) HourStrip(f, nowIdx, look, units, colors, ::clock) { i -> st.cursor = i.takeIf { it != nowIdx } }
        // ── The figures of now (or of the hour looked at); each draws itself on the graph below when tapped. ──
        if (whole >= 0) NowBlock(f, whole, at, look != null, units, air, store, ::clock)

        Spacer(Modifier.height(10.dp))
        if (count >= 2) Meteogram(
            f, start, count, nowF, look, onCursor = { st.cursor = it }, lines = store.lines, units = units,
            hourTick = { hourTickText(it, words.h24) }, dayLabel = { weekday(it.toLocalDate()) }, colors = colors,
            conditions = conditions, models = modelLines, usual = usualOf,
            spread = spread, air = air?.aqi, clock = ::clock, holdToScrub = !host.pointer,
        )
        // How the graph is read, said once under it: nothing here is found only by trying.
        if (count >= 2) Text(
            if (host.pointer) "Click or drag along the graph to read an hour."
            else "Tap the graph to read an hour; hold, then drag, to move along it. A swipe turns to the next place.",
            Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant.copy(alpha = 0.75f),
        )
        // ── How wide the graph looks: half a day to the whole forecast. ──
        if (spans.size > 1) SpanSlider(spans, spanAt) { store.useGraphSpan(spans[it]) }
        // ── What else the graph can show: a chip per line, on and off right here (also in Settings). ──
        LineChips(store)
        // A line switched on that has nothing to draw says why, right here (it was silence before).
        for (why in st.extraProblems.values) Text(why, Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.bodySmall, color = scheme.error)
        // ── COMPARE MODELS: one control, off until asked for (2026-11-22). On, the other models' lines are drawn
        // and each has a chip with its reading at the hour looked at; a tap on a chip hides or shows that model. ──
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.FilterChip(selected = compare, onClick = { store.useCompareModels(!compare) }, label = { EuLabel("Compare models") })
            if (known.isNotEmpty()) {
                // The forecast's own line (the thick warm one), named among them: "Automatic" or the model chosen in Settings.
                ModelChip(forecastLineName(store.source), null, units.temp(h.temp.at(at)), ChipState.SHOWN, warm = Brush.horizontalGradient(listOf(colors.warmA, colors.warmB)), onClick = null)
                for (r in known) {
                    val off = r.model in hidden
                    val rain = r.rain.getOrNull(whole + 1)?.takeIf { !it.isNaN() && it >= WET_MM }
                    ModelChip(
                        r.model.title, modelColor(r.model), units.temp(r.temp.at(at)) + (rain?.let { " · ${units.rain(it)}" } ?: ""),
                        if (off) ChipState.HIDDEN else ChipState.SHOWN, onClick = { store.hideModel(r.model, !off) },
                    )
                }
            }
        }
        if (compare && known.isEmpty()) Text(
            st.runsProblem ?: "Getting the other models…", Modifier.padding(horizontal = 8.dp),
            style = MaterialTheme.typography.bodySmall, color = if (st.runsProblem != null) scheme.error else scheme.onSurfaceVariant,
        )
        if (known.isNotEmpty()) {
            SelectionContainer {
                Column(Modifier.padding(horizontal = 8.dp)) {
                    if (whole >= 0) hourSpread(drawn, whole)?.let { sp ->
                        val wetNext = hourSpread(drawn, whole + 1)
                        Text(
                            "${sp.models} models at ${clock(h.time[whole])}: ${units.temp(sp.tempLow)} to ${units.temp(sp.tempHigh)}" +
                                (wetNext?.takeIf { !it.rainHigh.isNaN() && it.rainHigh >= WET_MM }?.let { " · rain ${units.rain(it.rainLow).substringBefore(' ')} to ${units.rain(it.rainHigh)} in the hour after" } ?: ""),
                            style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        "Thick warm line: the forecast — ${if (store.source == null) "Automatic, the service's pick of the finest model for each hour" else "${store.source!!.title}, as chosen in Settings"}. " +
                            "Thin lines: each other model's temperature; thin steps over the rain bars: its rain. Tap a model to hide it or show it. All from Open-Meteo (Source, below).",
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant.copy(alpha = 0.75f),
                    )
                }
            }
        }

        // ── The days: Today first, always; a tap opens a day into its hours, in place. ──
        Spacer(Modifier.height(8.dp))
        DayList(f, st, store, colors, words, nowF, nowIdx, today, modelLines, drawn, usualOf)

        // ── Explore the past here (and anywhere): years along, summers, first frosts, any quantity since 1940. ──
        Spacer(Modifier.height(8.dp))
        EuNavRow("Explore the past of ${place.name}", onClick = onExplore, modifier = Modifier.padding(horizontal = 8.dp), about = "Getting warmer? Every summer since 1940 · first frost · days over 30° · any quantity, any way")

        // ── A level deeper, for whoever wants it. Closed, each fold is one line with its own key figure. ──
        Spacer(Modifier.height(4.dp))
        fun dayMonth(d: LocalDate) = "${d.dayOfMonth} ${d.month.getDisplayName(DateTextStyle.FULL_STANDALONE, locale)}"

        // Climate, IN the weather: what this date usually brings, with the forecast set in it.
        if (seen != null) {
            val k = slot(seen)
            val on = f.days.firstOrNull { it.date == seen }
            val series = st.series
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
                    EuNavRow("The whole year and the climate here", onClick = { onClimate(seen) }, modifier = Modifier.padding(horizontal = 8.dp))
                } else {
                    Note(
                        "Thirty years of daily weather for ${place.name}, fetched once and kept: the forecast is then shown against what the date usually brings — " +
                            "here, behind the graph, and under each day's bar.",
                    )
                    FilledTonalButton(onClick = { st.wantClimate = true }, enabled = !st.climateBusy, modifier = Modifier.padding(start = 8.dp)) { EuLabel(if (st.climateBusy) "Getting 30 years…" else "Get it (one large request)") }
                    st.climateProblem?.let { Text(it, Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = scheme.error) }
                }
            }
        }

        // The sun, from the forecast's own figures.
        val sunDay = f.days.firstOrNull { it.date == seen && it.sunrise != null && it.sunset != null }
        if (sunDay != null) {
            Fold("Sun", "Up ${clock(sunDay.sunrise!!)}, down ${clock(sunDay.sunset!!)} · ${words.length(sunDay.sunrise, sunDay.sunset)} of day", key = "main-sun") {
                val sunDays = f.days.filter { it.sunrise != null && it.sunset != null }
                DataTable(
                    "main-sun", "${place.name} sun",
                    listOf(TableCol("d", "Day", numeric = false), TableCol("rise", "Rise", numeric = false), TableCol("set", "Set", numeric = false), TableCol("len", "Daylight", "min")),
                    sunDays.map { d ->
                        val mins = java.time.Duration.between(d.sunrise, d.sunset).toMinutes()
                        listOf(
                            TableCell(if (d.date == today) "Today" else "${weekday(d.date)} ${d.date.dayOfMonth}", d.date.toEpochDay().toDouble()),
                            TableCell(clock(d.sunrise!!), d.sunrise.toLocalTime().toSecondOfDay().toDouble()), TableCell(clock(d.sunset!!), d.sunset.toLocalTime().toSecondOfDay().toDouble()),
                            TableCell.num(words.length(d.sunrise, d.sunset), mins.toFloat()),
                        )
                    },
                    first = 92.dp, look = { i -> RowLook(tint = if (sunDays[i].date == seen) scheme.primary else null) },
                )
                Note("Sunrise and sunset as the forecast service computes them for the place, in its own time.")
            }
        }

        // Which model has been closest here — once measured; offered until then.
        val ahead = st.scores.filter { it.lead == 1 }.sortedBy { it.mae }
        if (ahead.isNotEmpty()) {
            val best = ahead.first()
            Fold("Which model does best here", "${best.model.title} was closest a day ahead: ${units.tempDiff(best.mae)} off on average, over ${best.hours} hours" +
                    (st.scoredBy?.let { " (against the thermometer at $it)" } ?: " (against the reanalysis)"), key = "main-models") {
                DataTable(
                    "main-models", "${place.name} models 1 day ahead",
                    listOf(TableCol("m", "1 day ahead", numeric = false), TableCol("off", "Off by", units.temp.label), TableCol("lean", "Leans", units.temp.label)),
                    ahead.map { sc ->
                        listOf(
                            TableCell.label(sc.model.title), units.diffCell(sc.mae),
                            units.diffCell(sc.bias, when { kotlin.math.abs(sc.bias) < 0.15f -> "neither"; sc.bias > 0 -> "${units.tempDiff(sc.bias)} warm"; else -> "${units.tempDiff(sc.bias)} cold" }),
                        )
                    },
                    first = 130.dp, look = { i -> RowLook(tint = if (ahead[i].model == store.source) scheme.primary else null) },
                )
                if (store.source != best.model) TextButton(onClick = { store.useSource(best.model) }, modifier = Modifier.padding(start = 8.dp), contentPadding = PaddingValues(0.dp)) { EuLabel("Take my forecast from ${best.model.title}") }
                EuNavRow("Further ahead, rain, and the method", onClick = onAccuracy, modifier = Modifier.padding(horizontal = 8.dp))
            }
        } else Fold("Which model does best here", "Each model's last 30 days of forecasts for ${place.name}, measured", key = "main-models") {
            Note("What each model said one to three days ahead, set against what then happened here. Two requests; kept a day.")
            EuNavRow("Measure them", onClick = onAccuracy, modifier = Modifier.padding(horizontal = 8.dp))
        }

        // Radar round this place — on every device, for every place (the map page reaches anywhere else).
        Fold("Radar", "What has fallen within $RADAR_KM km, measured, the last two hours", key = "main-radar") {
            RadarView(store, place, store.places, f.zone, onMap = if (host.hasMap) onMap else null)
        }

        Fold("Nearby, 100 km around", "The forecast at the eight compass points 100 km away, hour by hour", key = "main-around") {
            AroundContent(store, place, f.zone)
        }

        // WHOSE forecast, for WHICH grid point, fetched WHEN.
        val fetchedLocal = java.time.Instant.ofEpochMilli(f.fetchedAt).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
        Fold(
            "Source",
            "${store.source?.title ?: com.eumeter.euweather.core.AUTO_MODEL_LONG} via Open-Meteo" + (if (f.elevation.isNaN()) "" else " · grid point ${coords(f.gridLat, f.gridLon)}, ${f.elevation.toInt()} m") + " · fetched ${clock(fetchedLocal)}",
            key = "main-source",
        ) {
            ForecastFacts(store, place, f)
            EuNavRow("Every hour as numbers", onClick = onSource, modifier = Modifier.padding(horizontal = 8.dp), about = "The sentence, the models, the requests")
        }
        Spacer(Modifier.height(20.dp))
    }
}

/** The graph's width, as a slider of [spans] (hours) with what is shown said beside it. */
@Composable
internal fun SpanSlider(spans: List<Int>, at: Int, onPick: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (at == spans.lastIndex) "All ${spanWords(spans[at])}" else "Next ${spanWords(spans[at])}",
            Modifier.width(96.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false,
        )
        androidx.compose.material3.Slider(
            value = at.toFloat(), onValueChange = { v -> val i = v.roundToInt().coerceIn(0, spans.lastIndex); if (i != at) onPick(i) },
            valueRange = 0f..spans.lastIndex.toFloat(), steps = (spans.size - 2).coerceAtLeast(0), modifier = Modifier.weight(1f),
        )
    }
}

/**
 * THE GRAPH'S OTHER LINES, right under it (Jim, 2026-11-18: "where are the
 * chart buttons to see other data points for the day?"): a chip per line —
 * feels like, dew point, rain chance, wind, cloud, pressure, humidity, UV,
 * air, how sure — on and off in place; the same switches as Settings'.
 * Every graph in the app (the days' too) draws the same set.
 */
@Composable
internal fun LineChips(store: Store) {
    ChipRow(Modifier.padding(vertical = 2.dp)) {
        for (l in Line.entries) androidx.compose.material3.FilterChip(
            selected = l in store.lines, onClick = { store.setLine(l, l !in store.lines) },
            label = { EuLabel(if (l == Line.SPREAD) "Likely range" else l.title) },
        )
    }
}

internal enum class ChipState { SHOWN, PICKED, HIDDEN }

/**
 * A MODEL'S CHIP under the graph: its colour, its name, its reading at the
 * hour looked at. Shown = a filled dot; picked out = the chip filled in its
 * colour; put away = a hollow dot and faint words. One line, always.
 */
@Composable
internal fun ModelChip(name: String, color: Color?, value: String, state: ChipState, warm: Brush? = null, onClick: (() -> Unit)?) {
    val scheme = MaterialTheme.colorScheme
    val tint = color ?: scheme.onSurface
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.heightIn(min = 34.dp).clip(shape)
            .background(if (state == ChipState.PICKED) tint.copy(alpha = 0.2f) else scheme.surfaceVariant.copy(alpha = if (state == ChipState.HIDDEN) 0.2f else 0.5f))
            .then(if (state == ChipState.PICKED) Modifier.border(1.dp, tint, shape) else Modifier)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 11.dp, vertical = 6.dp)
            .semantics(mergeDescendants = true) { contentDescription = "$name $value. " + when (state) { ChipState.SHOWN -> "Shown"; ChipState.PICKED -> "Picked out"; ChipState.HIDDEN -> "Hidden" } },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val dot = Modifier.size(9.dp).clip(CircleShape)
        Box(
            when {
                warm != null -> dot.background(warm)
                state == ChipState.HIDDEN -> dot.border(1.5.dp, tint.copy(alpha = 0.6f), CircleShape)
                else -> dot.background(tint)
            },
        )
        Text(
            if (state == ChipState.HIDDEN) "  $name" else "  $name $value", style = MaterialTheme.typography.labelLarge,
            color = if (state == ChipState.HIDDEN) scheme.onSurfaceVariant.copy(alpha = 0.6f) else scheme.onSurface,
            fontWeight = if (state == ChipState.PICKED) FontWeight.SemiBold else null, maxLines = 1, softWrap = false,
        )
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

/**
 * THE COMING HOURS AS A STRIP (2026-11-22: "tomorrow afternoon" needed the
 * graph read): the next day's hours side by side — the time, the sky, the
 * temperature, and the chance of rain in the hour that follows (its amount
 * where the service gives no chance). It scrolls sideways; a tap on an hour
 * reads it in the header above, as a tap on the graph does ([look] is the
 * hour looked at). Under it, what the figures are and whose — the rule that
 * every claim carries its source.
 */
@Composable
private fun HourStrip(f: Forecast, now: Int, look: Int?, units: com.eumeter.euweather.core.Units, colors: GraphColors, clock: (LocalDateTime) -> String, onPick: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val cells = remember(f, now, units) { hourStrip(f, now, units) }
    if (cells.size < 2) return
    androidx.compose.foundation.lazy.LazyRow(Modifier.fillMaxWidth().padding(top = 6.dp), contentPadding = PaddingValues(horizontal = 4.dp)) {
        items(cells.size, key = { cells[it].index }) { k ->
            val c = cells[k]
            val on = c.index == look || (look == null && c.index == now)
            Column(
                Modifier.clip(RoundedCornerShape(12.dp)).background(if (on) scheme.surfaceVariant.copy(alpha = 0.6f) else Color.Transparent)
                    .clickable(role = Role.Button, onClickLabel = "Read this hour") { onPick(c.index) }
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .semantics(mergeDescendants = true) {},
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val small = MaterialTheme.typography.labelMedium
                Text(if (c.index == now) "Now" else clock(c.time), style = small, color = if (on) scheme.primary else scheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                SkyGlyph(c.sky, colors.warmA, colors.warmB, colors.rain, Modifier.padding(vertical = 3.dp).size(26.dp), night = c.night)
                Text(units.temp(c.temp), style = MaterialTheme.typography.bodyLarge, maxLines = 1, softWrap = false)
                // Always a line here, so the hours stand level whether or not rain is said.
                Text(c.rain.ifEmpty { " " }, style = small, color = colors.rain.copy(alpha = if (c.likely) 1f else 0.45f), maxLines = 1, softWrap = false)
            }
        }
    }
    Text(
        "Each hour: sky, temperature, chance of rain in the hour after (≥ 0.1 mm). The forecast's hourly figures, Open-Meteo. Tap an hour to read it.",
        Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant.copy(alpha = 0.75f),
    )
}

/**
 * NOW, IN PLAIN FIGURES (2026-11-22: UV, humidity, pressure and the air were
 * only ever graph strips, off until found): wind, humidity, dew point, UV,
 * pressure, cloud, the air, the sun's times — the forecast's own value for
 * the hour, never an average. Each figure that has a line on the graph is a
 * button: a tap draws that line (again: takes it away), and the figure's
 * frame is in the accent while it is drawn. The air is one more request,
 * made when its figure is first tapped. They wrap; nothing is cut at any
 * width or text size.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun NowBlock(f: Forecast, i: Int, at: Float, looking: Boolean, units: com.eumeter.euweather.core.Units, air: Air?, store: Store, clock: (LocalDateTime) -> String) {
    val scheme = MaterialTheme.colorScheme
    val figures = nowFigures(f, i, at, units, air, clock)
    if (figures.isEmpty()) return
    Text(
        if (looking) "At ${clock(f.hourly.time[i])}" else "Now", Modifier.padding(start = 8.dp, top = 8.dp, bottom = 4.dp),
        style = MaterialTheme.typography.labelLarge, color = if (looking) scheme.primary else scheme.onSurfaceVariant,
    )
    androidx.compose.foundation.layout.FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (fig in figures) {
            val drawn = fig.line != null && fig.line in store.lines
            val shape = RoundedCornerShape(12.dp)
            Column(
                Modifier.clip(shape).background(scheme.surfaceVariant.copy(alpha = 0.32f))
                    .then(if (drawn) Modifier.border(1.dp, scheme.primary, shape) else Modifier)
                    .then(if (fig.line != null) Modifier.clickable(role = Role.Switch, onClickLabel = if (drawn) "Take ${fig.name} off the graph" else "Draw ${fig.name} on the graph") { store.setLine(fig.line, !drawn) } else Modifier)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .semantics(mergeDescendants = true) {},
            ) {
                Text(fig.name, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                Text(fig.value, style = MaterialTheme.typography.bodyLarge, maxLines = 1, softWrap = false)
                if (fig.more.isNotEmpty()) Text(fig.more, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, maxLines = 1, softWrap = false)
            }
        }
    }
    Text(
        "The forecast's figures for this hour, Open-Meteo (air: Copernicus, European index). Tap one to draw it on the graph.",
        Modifier.padding(start = 8.dp, end = 8.dp, top = 4.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant.copy(alpha = 0.75f),
    )
}
