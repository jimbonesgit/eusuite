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
import com.eumeter.look.EuShapes
import com.eumeter.ui.grid.arrangeOnHold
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
import com.eumeter.euweather.core.GRAPH_ROWS
import com.eumeter.euweather.core.PageTile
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
import com.eumeter.euweather.core.lineFigure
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

/** Another town, not another street: some 25 km or more between the two. */
internal fun farFrom(a: Place, b: Place): Boolean {
    val dLat = a.lat - b.lat
    val dLon = ((a.lon - b.lon + 540) % 360 - 180) * kotlin.math.cos(Math.toRadians((a.lat + b.lat) / 2))
    return dLat * dLat + dLon * dLon > 0.225 * 0.225   // (a degree is about 111 km)
}

private enum class Overlay { NONE, PLACES, MORE, PAST, SOURCE, ACCURACY, SEARCH, MAP }

/** Asked for as a page (the desktop tray's "Settings"): the gear's page, More, opens. */
const val SETTINGS_PAGE = "settings"

/** The Explore page, also as a page asked for from outside (a look at it in a test; the desktop's `wanted`). */
internal const val EXPLORE_PAGE = "explore"
/** Asked for as a page: the map (the desktop: the radar) opens, a screen of its own over the pages. */
internal const val MAP_PAGE = "map"

/** The page after the last place: add one. */
private const val ADD = "add"

/** Quick search as a page, a place looked at without saving it, while there is no "Here": at the right, beside Add a place. */
private const val FIND = "find"

/**
 * THE PAGES IN ORDER, THE SAME ON EVERY DEVICE: Explore at the left; where you are, when there is a "Here"; the
 * saved places in the person's order; then, at the RIGHT, the ways to a new place ([FIND], [ADD]).
 *
 * NOTHING THAT LOOKS FOR A NEW PLACE STANDS LEFT OF THE PLACES, AND THE MAP IS NOT EXPLORE. Jim asked for both
 * again and again: "after the last place added, should be an add place option screen" (2026-11-18), "the map and
 * around here are not explore" (2026-11-21), "explore to the left, saved places to the right" (2026-12-04, mended
 * on the desktop only), and 2026-12-16: "i asked so many times to not have the new location on the left side and
 * map … distinguishing the radar is NOT the same as explore". Do not put either back, on any device.
 */
internal fun pageIds(places: List<Place>): List<String> = buildList {
    add(EXPLORE_PAGE)
    places.forEach { add(it.page) }
    if (places.none { it.here }) add(FIND)
    add(ADD)
}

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
    /** How tall each tile of the page stands as drawn, in pixels: arranging shows the tiles at that very size (shared/Arrange.kt). */
    val tileHeights = androidx.compose.runtime.mutableStateMapOf<String, Int>()
    /** The page's scroll, the same while looking and while arranging: what was on screen stays on screen. */
    val scroll = androidx.compose.foundation.ScrollState(0)
    var forecast by mutableStateOf<Forecast?>(null)
    var shownKey by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
    /**
     * The update in flight was asked for by hand (a pull, the bar's button, "Try again"): only then does the pull's
     * wheel turn over the page. An update the app makes itself (a page come back to, a kept forecast grown old) is
     * said in the bar ("Updating…") while the kept forecast stays in view — no wheel over what is already there
     * (Jim, 2026-12-03: "loading wheel shows for a long time, long after important info … has been loaded").
     */
    var byHand by mutableStateOf(false)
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
    /** Why the other models are not there, when none of them could be had (nothing kept, nothing fetched). */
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
        // One update at a time: a pull while one is on its way rides on it (and shows its wheel from now on).
        if (st.fetching?.isActive == true) { if (wanted) st.byHand = true; return@LaunchedEffect }
        val have = st.forecast
        val age = if (have == null) Long.MAX_VALUE else System.currentTimeMillis() - have.fetchedAt
        if (age < MANNERS_MS) {
            // Asked by hand, and the forecast is under a minute old: nothing is sent — but it is SAID, not silently dropped.
            if (wanted) st.note = "Up to date" + com.eumeter.look.EuClock.ago(", updated ${(age / 1000).coerceAtLeast(1)} s ago")
            return@LaunchedEffect
        }
        if (!wanted && age < STALE_MS) return@LaunchedEffect
        val token = ++st.fetchToken
        // Busy at once, in this frame: the pull's indicator holds instead of snapping back and reappearing.
        st.busy = true; st.byHand = wanted; st.problem = null; st.note = null
        st.fetching = scope.launch {
            try {
                val json = withContext(Dispatchers.IO) { OpenMeteo.get(OpenMeteo.forecastUrl(place, source)) }
                val f = withContext(Dispatchers.Default) { parseForecast(json, System.currentTimeMillis(), source) }
                // Only onto the page it was asked for (the model may have been changed meanwhile).
                if (st.shownKey == wantKey) st.forecast = f
                withContext(Dispatchers.IO) { store.keep(place, json, source) }
                // Shown and kept: the update is over for the page. What the host does with it (the notices, the tray,
                // the widgets) is not the page's to wait for.
                if (st.fetchToken == token) st.busy = false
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

    // The other models — all of them, by default: one extra request beside
    // each fresh forecast, kept like it. It is an extra — a failure here
    // leaves the forecast exactly as it is; with none of them to show, why
    // not is said (quietly) where their chips would be.
    LaunchedEffect(st.shownKey, st.forecast?.fetchedAt, active) {
        val f = st.forecast
        if (f == null || st.shownKey != wantKey) { st.runs = emptyList(); st.runsProblem = null; return@LaunchedEffect }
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
            // Keep whatever was kept; nothing is said over the forecast. With nothing kept, why there are no models is said under the graph.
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
 * THE APP: pages side by side. EXPLORE (the past of any places, asked any way) is the leftmost; then
 * HERE — the phone's own position, the page the app opens on once location
 * has been allowed; then the saved places, in the person's order. The bar
 * across the top names the page, shows where it stands among the others
 * (the dots), and opens the list of places — where a place is added,
 * removed or chosen.
 */
@OptIn(ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun App(
    store: Store, resumed: Int, wanted: String? = null, onWantedTaken: () -> Unit = {}, turn: PageTurn? = null,
    /** The place search's field and answers, kept while euweather is open (handed in by the tests, to read it). */
    find: FindState = remember { FindState() },
) {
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
    /** A page to bring into view: a place's [Place.page], or [EXPLORE_PAGE]. */
    var goTo by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    // A PLACE LOOKED AT (quick search, shared/QuickSearch.kt): shown over the pages, never saved unless Save is pressed.
    var peekSaved by rememberSaveable { mutableStateOf<String?>(null) }
    val peek = remember(peekSaved) { peekSaved?.let(::peekOf) }
    val peekState = remember(peek?.key) { PlaceState() }
    val appScope = rememberCoroutineScope()
    /** Leaves the place looked at: kept as one of the places ([save]), or everything fetched for it let go. */
    fun leavePeek(save: Boolean = false, searchDone: Boolean = true) {
        // the search that found it is done with it: the field empty, the list as it was (Jim, 2026-12-23)
        if (searchDone) find.clear()
        val p = peek ?: return
        peekSaved = null
        if (save) { store.add(p); goTo = p.page } else appScope.launch(Dispatchers.IO) { store.forgetUnsaved(p) }
    }
    /** A place chosen in quick search: its saved page if it is one, else a look at it. Search closes either way. */
    fun look(p: Place) {
        store.noteFound(p)
        if (overlay == Overlay.SEARCH) { overlay = back; back = Overlay.NONE }
        val saved = store.savedAt(p)
        if (saved != null) { leavePeek(); goTo = saved.page; return }
        // another place from the answers: the one looked at is left, the name just typed stays with the new one
        if (peek?.key != p.key) leavePeek(searchDone = false)
        peekSaved = peekCode(p)
    }
    // EXPLORE IS ONE PAGE (Jim, 2026-12-20: "things being the same screen two places and looking different like euweather
    // explore"): every way in turns to it, begun at the places it was asked about, and Back returns to where that was:
    // the place's page, the place looked at, the map.
    var exploreWhere by remember { mutableStateOf<List<Place>?>(null) }
    var exploreAsk by rememberSaveable { mutableStateOf(0) }
    var exploreFrom by rememberSaveable { mutableStateOf<String?>(null) }
    var exploreFromPeek by rememberSaveable { mutableStateOf<String?>(null) }
    var exploreFromMap by rememberSaveable { mutableStateOf(false) }
    fun explore(where: List<Place>) {
        exploreFrom = store.selected?.page; exploreFromPeek = peekSaved; exploreFromMap = overlay == Overlay.MAP
        exploreWhere = where; exploreAsk++
        // the place looked at is set aside, not let go: Back shows it again
        peekSaved = null; overlay = Overlay.NONE; back = Overlay.NONE; goTo = EXPLORE_PAGE
    }
    /** Explore left another way (a swipe, a place picked): what it would have gone back to is let go. */
    fun exploreLeft() {
        exploreFromPeek?.let(::peekOf)?.let { p -> find.clear(); appScope.launch(Dispatchers.IO) { store.forgetUnsaved(p) } }
        exploreFrom = null; exploreFromPeek = null; exploreFromMap = false; exploreWhere = null
    }
    // a page asked for from outside: a family link (eu://euweather/place/<key>)
    LaunchedEffect(wanted) {
        if (wanted == null) return@LaunchedEffect
        // the desktop tray's "Settings" opens the gear's page; anything else is a page to go to
        if (wanted == SETTINGS_PAGE) open(Overlay.MORE) else if (wanted == MAP_PAGE) open(Overlay.MAP) else { leavePeek(); goTo = wanted; overlay = Overlay.NONE }
        onWantedTaken()
    }
    // THE PAGE BEING ARRANGED (shared/Arrange.kt): the place pages show their tiles on eumeter's edit grid, the
    // bar says Done. The undo of a change outlives Done for its ten seconds, as on every grid of the family.
    var arranging by rememberSaveable { mutableStateOf(false) }
    val layoutUndo = com.eumeter.ui.grid.rememberGridUndo()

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
            // All of the other models' lines at once; one at a time by its chip under the graph, or in settings.
            Switch("Models' lines", store.hiddenModels.size < Model.entries.size) { store.showModels(it) }
            Divider()
            Switch("Notify me: rain", store.tellRain) { store.useTellRain(it); if (it) tell() else host.arm() }
            Switch("Notify me: frost", store.tellFrost) { store.useTellFrost(it); if (it) tell() else host.arm() }
            Divider()
            // Dark, Light, As the device: the family's one gear item, on euweather's own kept choice (Settings › Appearance has the row)
            Theme(store.theme) { store.useTheme(it) }
            // The page's tiles: moved, resized, taken off, put back (also: a hold on the empty space under the last tile).
            Action("Arrange tiles", enabled = store.places.isNotEmpty()) { overlay = Overlay.NONE; leavePeek(); goTo = store.selected?.page; arranging = true }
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
        val old = store.places.firstOrNull { it.here }
        // Moved since it was last read (a traveller): the page turns to where they are now (Jim, 2026-12-30: "when traveling
        // want to see local first thing"), unless a page was asked for or another view is open.
        host.locate(onFound = { lat, lon ->
            val now = store.moveHere(roundCoord(lat), roundCoord(lon))
            if (old == null || (farFrom(old, now) && wanted == null && overlay == Overlay.NONE)) goTo = "here"
        }, onFail = {})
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
    // A view opened from a tile of ANOTHER place (its Source, its Climate, its models' record) is about that place.
    var about by remember { mutableStateOf<Place?>(null) }
    LaunchedEffect(overlay) { if (overlay == Overlay.NONE) about = null }
    fun elsewhereAbout(p: Place) { about = p }
    // (made each time: its ways read what is shown now)
    val elsewhere = run {
        Elsewhere(
            stateOf = ::stateOf,
            goTo = { p -> leavePeek(); overlay = Overlay.NONE; goTo = p.page },
            source = { p -> about = p; open(Overlay.SOURCE) },
            climate = { p, d -> about = p; climateDate = d; open(Overlay.PAST) },
            accuracy = { p -> about = p; open(Overlay.ACCURACY) },
        )
    }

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
            val ids = pageIds(places)
            fun placeAt(n: Int): Place? = ids.getOrNull(n)?.let { id -> places.firstOrNull { it.page == id } }
            // Opens on HERE when location is allowed and there is one; else on the place last shown. Opened FOR a page
            // (a family link, the desktop started with one): on that page from the first frame, not slid to from another.
            val pager = rememberPagerState(
                initialPage = remember {
                    val here = places.firstOrNull { it.here }
                    val start = if (here != null && host.locationAllowed()) here else store.selected ?: places.first()
                    wanted?.let { ids.indexOf(it) }?.takeIf { it >= 0 } ?: max(1, ids.indexOf(start.page))
                },
            ) { pageIds(store.places).size }
            // The page settled on is the place "shown" (what the widget and the telling are about).
            LaunchedEffect(pager.settledPage, places) {
                placeAt(pager.settledPage)?.let { if (it != store.selected) store.select(it) }
            }
            LaunchedEffect(goTo, places) {
                val g = goTo ?: return@LaunchedEffect
                val i = ids.indexOf(g)
                if (i >= 0) pager.animateScrollToPage(i)
                goTo = null
            }
            // turned away from Explore (not on the way to it): its way back is done with
            var wasExplore by remember { mutableStateOf(pager.settledPage == 0) }
            LaunchedEffect(pager.settledPage) {
                if (pager.settledPage == 0) wasExplore = true
                else if (wasExplore) { wasExplore = false; exploreLeft() }
            }
            // A turn asked by the desktop's keys (Ctrl+PageUp/PageDown): to the next or the previous page, never past the ends.
            LaunchedEffect(turn) {
                val t = turn ?: return@LaunchedEffect
                // over a place looked at, the keys leave it for the page it lies on (the look is no page of the pager)
                if (peek != null) { if (overlay == Overlay.NONE) leavePeek() }
                else if (overlay == Overlay.NONE) pager.animateScrollToPage((pager.currentPage + t.by).coerceIn(0, pager.pageCount - 1))
            }
            val page = pager.currentPage
            val adding = ids.getOrNull(page) == ADD
            val finding = ids.getOrNull(page) == FIND
            val shown = placeAt(page)
            val st = shown?.let { stateOf(it) }
            // Back from Explore (or search, or adding) is back to the weather, not out of the app.
            BackHandler(enabled = (page == 0 || adding || finding) && overlay == Overlay.NONE && peek == null) {
                if (page == 0 && (exploreFromPeek != null || exploreFromMap)) {
                    peekSaved = exploreFromPeek; exploreFromPeek = null
                    if (exploreFromMap) overlay = Overlay.MAP
                    exploreFromMap = false
                }
                val to = exploreFrom?.takeIf { page == 0 } ?: (store.selected ?: places.first()).page
                scope.launch { pager.animateScrollToPage(max(1, ids.indexOf(to))) }
            }
            // Back from arranging is Done.
            BackHandler(enabled = arranging && overlay == Overlay.NONE) { arranging = false }

            Column(Modifier.fillMaxSize()) {
                val f = st?.forecast
                val status = when {
                    page == 0 -> "The past of any places, asked any way"
                    adding -> if (host.canLocate) "Search by name, or use the ${host.device}'s location" else "Search by name"
                    finding -> "Look up any place; nothing is saved"
                    st == null -> ""
                    st.busy -> "Updating…"
                    st.note != null -> st.note!!
                    f == null -> st.problem.orEmpty()
                    else -> {
                        val at = java.time.Instant.ofEpochMilli(f.fetchedAt).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
                        val stamp = (if (at.toLocalDate() == LocalDate.now()) "" else at.dayOfWeek.getDisplayName(DateTextStyle.SHORT, Locale.getDefault()) + " ") + clockText(at.hour, at.minute, h24)
                        // the clock hidden: "Updated today" / "Updated Tue", never the time
                        val said = if (com.eumeter.look.EuClock.hidden) (if (at.toLocalDate() == LocalDate.now()) "today" else at.dayOfWeek.getDisplayName(DateTextStyle.SHORT, Locale.getDefault())) else stamp
                        if (st.problem != null) "${st.problem} · from $said" else "Updated $said"
                    }
                }
                TopBar(
                    title = when { page == 0 -> "Explore"; adding -> "Add a place"; finding -> "Find a place"; else -> shown?.name.orEmpty() }, here = shown?.here == true, status = status,
                    pages = ids.size, page = page, herePage = ids.indexOf("here"), findPage = ids.indexOf(FIND),
                    // the quick look-up, in the bar of a place's page and of Explore (the search and add pages are searches already)
                    onSearch = if (!adding && !finding) ({ open(Overlay.SEARCH) }) else null, placePage = shown != null,
                    onPlaces = { overlay = Overlay.PLACES },
                    onRefresh = if (st != null && !st.busy) ({ st.force = true; st.asked++ }) else null,
                    // on Explore itself the button is the map's: each has its own screen
                    onExplore = if (page == 0) null else ({ explore(listOfNotNull(shown ?: store.selected)) }), onMap = { open(Overlay.MAP) }, hasMap = host.hasMap,
                    gear = gear,
                    onPage = if (host.pointer) ({ i -> scope.launch { pager.animateScrollToPage(i) } }) else null,
                    onDone = if (arranging) ({ arranging = false }) else null,
                )
                HorizontalPager(
                    state = pager, modifier = Modifier.fillMaxWidth().weight(1f),
                    // while arranging, a drag moves a tile: it never turns the page
                    userScrollEnabled = !arranging,
                    key = { ids.getOrNull(it) ?: "gone$it" },
                ) { n ->
                    if (n == 0) {
                        val about = store.selected ?: places.firstOrNull()
                        // Begun only once the page is settled on: a peek mid-swipe must not ask the archive for thirty years.
                        if (about != null) ExplorePage(
                            store, exploreWhere?.takeIf { it.isNotEmpty() } ?: listOf(about), exploreAsk, zone = stateOf(about).forecast?.zone,
                            live = pager.settledPage == 0, backs = page == 0 && overlay == Overlay.NONE && peek == null,
                            onClimate = { p -> elsewhereAbout(p); climateDate = null; open(Overlay.PAST) }, onModels = { p -> elsewhereAbout(p); open(Overlay.ACCURACY) },
                        )
                    } else if (ids.getOrNull(n) == ADD) {
                        AddPlacePage(store, onAdded = { goTo = it.page })
                    } else if (ids.getOrNull(n) == FIND) {
                        // Search plainly; "Use my location" only while never decided.
                        QuickSearch(store, find, onPick = ::look, offerLocation = store.locationUndecided, onLocated = { goTo = it.page })
                    } else {
                        val place = placeAt(n) ?: return@HorizontalPager
                        // Keyed by the spot: when "here" moves, its page starts again for the new one.
                        androidx.compose.runtime.key(place.key) {
                        val ps = stateOf(place)
                        PlaceLoader(store, place, ps, active = pager.settledPage == n, resumed = resumed, settled = overlay == Overlay.NONE)
                        ElsewhereLoaders(store, place.page, elsewhere, active = pager.settledPage == n, resumed = resumed, settled = overlay == Overlay.NONE)
                        val pf = ps.forecast
                        // ARRANGING: the page itself, its tiles where and as large as they are (the same PlacePage, its
                        // tiles handed to eumeter's edit grid). With no forecast to draw yet, the tiles by name.
                        if (arranging && pf != null && pf.hourly.size >= 2) PlacePage(
                            place, pf, nowMs, store, ps, onSource = {}, onClimate = {}, onAccuracy = {}, onExplore = {}, onMap = {}, onArrange = {},
                            arranging = true, undo = layoutUndo, onDone = { arranging = false }, elsewhere = elsewhere,
                        )
                        else if (arranging) ArrangePage(store, place, layoutUndo, onDone = { arranging = false }) else {
                        PlaceBody(place, ps, nowMs, store,
                            onSource = { open(Overlay.SOURCE) },
                            onClimate = { d -> climateDate = d; open(Overlay.PAST) },
                            onAccuracy = { open(Overlay.ACCURACY) },
                            onExplore = { explore(listOf(place)) },
                            onMap = { open(Overlay.MAP) },
                            onArrange = { arranging = true },
                            elsewhere = elsewhere,
                        )
                        }
                        }
                    }
                }
            }
        }

        // A change to the arrangement made just before Done keeps its undo at hand (ui-core's chip, as on eumeter's home).
        if (!arranging && overlay == Overlay.NONE) layoutUndo.current?.let { u ->
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp)) { com.eumeter.ui.grid.UndoChip(u.label, onClick = { layoutUndo.take() }, onDismiss = { layoutUndo.dismiss() }) }
        }

        // A PLACE LOOKED AT lies over the pages, which stay as they were: Back is back to them.
        if (peek != null) Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            BackHandler(enabled = overlay == Overlay.NONE) { leavePeek() }
            PlaceLoader(store, peek, peekState, active = true, resumed = resumed, settled = overlay == Overlay.NONE)
            ElsewhereLoaders(store, peek.page, elsewhere, active = true, resumed = resumed, settled = overlay == Overlay.NONE)
            Column(Modifier.fillMaxSize()) {
                val f = peekState.forecast
                val status = listOfNotNull(
                    "Not saved", peek.detail.ifBlank { null },
                    when {
                        peekState.busy -> "Updating…"
                        peekState.note != null -> peekState.note
                        peekState.problem != null -> peekState.problem
                        f != null -> { val at = java.time.Instant.ofEpochMilli(f.fetchedAt).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime(); if (com.eumeter.look.EuClock.hidden) null else "Updated " + clockText(at.hour, at.minute, h24) }
                        else -> null
                    },
                ).joinToString(" · ")
                PeekBar(peek, status, onBack = { leavePeek() }, onSave = { leavePeek(save = true) }, onSearch = { open(Overlay.SEARCH) }, gear = gear)
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    PlaceBody(peek, peekState, nowMs, store,
                        onSource = { open(Overlay.SOURCE) },
                        onClimate = { d -> climateDate = d; open(Overlay.PAST) },
                        onAccuracy = { open(Overlay.ACCURACY) },
                        onExplore = { explore(listOf(peek)) },
                        onMap = { open(Overlay.MAP) },
                        onArrange = {},
                        elsewhere = elsewhere,
                    )
                }
            }
        }

        // Places and More lie OVER the pages, so they are as they were on return.
        if (overlay != Overlay.NONE) Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            BackHandler { if (overlay == Overlay.PLACES || overlay == Overlay.MORE) { overlay = Overlay.NONE; back = Overlay.NONE } else goBack() }
            val done = { goBack() }
            // A place looked at is the place its views are about, while it is shown — unless the view was opened
            // from a tile of another place, which it is about then.
            val place = about ?: peek ?: store.selected
            val st = if (about == null && peek != null) peekState else place?.let { states[it.page + "|" + it.key] }
            when (overlay) {
                Overlay.SEARCH -> QuickSearchScreen(store, find, onPick = ::look, onDone = done)
                Overlay.PLACES -> PlacesScreen(store, onDone = { overlay = Overlay.NONE }, onPick = { leavePeek(); goTo = it.page }, onAdd = { overlay = Overlay.NONE; leavePeek(); goTo = ADD })
                Overlay.PAST -> if (place != null) ClimateScreen(store, place, st?.forecast, climateDate, done)
                Overlay.SOURCE -> st?.forecast?.let { f -> if (place != null) SourceScreen(store, place, f, st.runs, done) }
                Overlay.ACCURACY -> if (place != null) AccuracyScreen(store, place, done)
                // THE MAP: radar for any place, opened from a place's Radar, or the bar. Back is back to where it was opened.
                Overlay.MAP -> if (place != null) Column(Modifier.fillMaxSize()) {
                    Box(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) { Header(if (host.hasMap) "Map" else "Radar", done) }
                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        MapPage(store, place, forecastOf = { if (it.page == peek?.page) peekState.forecast else stateOf(it).forecast },
                            onOpen = { leavePeek(); goTo = it.page; overlay = Overlay.NONE; back = Overlay.NONE },
                            onExplore = { explore(it) })
                    }
                }
                else -> MoreScreen(store, onDone = { overlay = Overlay.NONE })
            }
        }
    }
}

/**
 * A PLACE'S PAGE AS LOOKED AT: drag down to update, the page while there is
 * no forecast yet, then the page itself. The same for a saved place in the
 * pager and for a place looked at by quick search.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun PlaceBody(
    place: Place, ps: PlaceState, nowMs: Long, store: Store,
    onSource: () -> Unit, onClimate: (LocalDate) -> Unit, onAccuracy: () -> Unit, onExplore: () -> Unit, onMap: () -> Unit, onArrange: () -> Unit,
    elsewhere: Elsewhere? = null,
) {
    val pf = ps.forecast
        // DRAG DOWN TO UPDATE (Jim, 2026-11-18), the same as the bar's button, on EVERY state of the
        // page — the empty one too, where it is wanted most. Its own pull state per page, so a pull
        // half-made on one page is never shown on the next.
        val pull = androidx.compose.material3.pulltorefresh.rememberPullToRefreshState()
        androidx.compose.material3.pulltorefresh.PullToRefreshBox(
            isRefreshing = ps.busy && ps.byHand, onRefresh = { ps.force = true; ps.asked++ }, state = pull, modifier = Modifier.fillMaxSize(),
        ) {
        if (pf == null || pf.hourly.size < 2) androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        // Scrollable though it fits: a pull is read from the scroll it makes.
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        ) {
            if (ps.problem != null && !ps.busy) {
                Text("No forecast yet: the weather service couldn't be reached (" + ps.problem.orEmpty().substringAfter(": ") + ").", color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                FilledTonalButton(onClick = { ps.force = true; ps.asked++ }) { EuLabel("Try again") }
            } else {
                // Working is SHOWN working: the words alone read as a page that had stopped.
                androidx.compose.material3.CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
                Text("Getting the forecast for ${place.name}…", color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
        }
        } else PlacePage(place, pf, nowMs, store, ps, onSource, onClimate, onAccuracy, onExplore, onMap, onArrange, elsewhere = elsewhere)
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
    onPlaces: () -> Unit, onRefresh: (() -> Unit)?, onExplore: (() -> Unit)?, gear: @Composable () -> Unit,
    onPage: ((Int) -> Unit)? = null,
    /** Where quick search is, as a page (when there is no "Here"); -1 = none. */
    findPage: Int = -1,
    /** Quick search (the magnifier): a place looked at without saving it, Save on its page keeps it; null = none. */
    onSearch: (() -> Unit)? = null,
    /** A place's page: the bar has its update. */
    placePage: Boolean = onSearch != null,
    /** The map, where Explore's own button is not needed ([onExplore] null: the Explore page). */
    onMap: () -> Unit = {}, hasMap: Boolean = true,
    /** While the page is being arranged: the icons give way to eumeter's Done (ui-core's EditDoneButton). */
    onDone: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    // The status has its own line when the marks and it would not fit beside each other (measured at the person's text size).
    val tm = androidx.compose.ui.text.rememberTextMeasurer()
    val statusW = with(androidx.compose.ui.platform.LocalDensity.current) { tm.measure(status, MaterialTheme.typography.bodySmall).size.width.toDp() }
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
    val narrow = statusW + (pages * 20).dp + 48.dp * 5 > maxWidth
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(
            Modifier.weight(1f).clip(EuShapes.Small).clickable(role = Role.Button, onClick = onPlaces).padding(horizontal = 8.dp, vertical = 4.dp)
                .semantics { contentDescription = "$title. Page ${page + 1} of $pages. Places" },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (here) GlyphIcon(Glyph.HERE, scheme.primary, Modifier.padding(end = 7.dp).size(15.dp))
                // a long name takes a second, smaller line: beside the buttons it was cut to "Harbour …" (2026-12-20)
                val long = with(androidx.compose.ui.platform.LocalDensity.current) { tm.measure(title, MaterialTheme.typography.titleLarge).size.width.toDp() } > this@BoxWithConstraints.maxWidth - 48.dp * (if (onDone != null) 2 else 4) - 60.dp
                Text(title, style = if (long) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge, color = scheme.onBackground, maxLines = if (long) 2 else 1, softWrap = long, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                GlyphIcon(Glyph.DOWN, scheme.onSurfaceVariant, Modifier.padding(start = 4.dp).size(18.dp))
            }
            Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                // The pages, as marks: Explore's chart, here, a dot a place, and the add page's plus. The one shown is in the accent —
                // and large enough to be read as "there are more pages, swipe" (they were 6–11 dp: 2026-11-22).
                for (i in 0 until pages) {
                    val tint = if (i == page) scheme.primary else scheme.onSurfaceVariant.copy(alpha = 0.45f)
                    // With a mouse (the desktop) a mark is clicked to turn to its page: no swipe there.
                    val turn = if (onPage == null) Modifier else Modifier.clip(CircleShape).clickable(role = Role.Tab) { onPage(i) }.padding(3.dp)
                    when (i) {
                        0 -> GlyphIcon(Glyph.CHART, tint, turn.padding(end = 6.dp).size(15.dp))
                        pages - 1 -> GlyphIcon(Glyph.ADD, tint, turn.padding(end = 6.dp).size(15.dp))
                        herePage -> GlyphIcon(Glyph.HERE, tint, turn.padding(end = 6.dp).size(13.dp))
                        findPage -> GlyphIcon(Glyph.SEARCH, tint, turn.padding(end = 6.dp).size(14.dp))
                        else -> Box(turn.padding(end = 6.dp).size(if (i == page) 10.dp else 8.dp).clip(CircleShape).background(tint))
                    }
                }
                // Beside the marks while there is room; else on its own line under them (a narrow phone, large text).
                if (status.isNotBlank() && !narrow) Text(status, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
            if (status.isNotBlank() && narrow) Text(status, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (onDone != null) com.eumeter.ui.grid.EditDoneButton(onDone, Modifier.padding(end = 8.dp))
        else {
        // on Explore the map stands at the left, where a place has its update: never in the spot of Explore's own button
        if (onExplore == null) IconBtn(Glyph.MAP, if (hasMap) "Map" else "Radar", onClick = onMap)
        if (placePage) IconBtn(Glyph.REFRESH, "Update the forecast", onClick = { onRefresh?.invoke() }, enabled = onRefresh != null)
        // Quick search (Jim, 2026-11-26 and 2026-12-03, as eumeter's bar has its search): look up any place without saving it; Back comes back here.
        if (onSearch != null) IconBtn(Glyph.BAR_SEARCH, "Find a place without saving it", onClick = onSearch)
        // Explore: the past of any places, asked any way (the page itself has no need of it).
        if (onExplore != null) IconBtn(Glyph.CHART, "Explore the past", onClick = onExplore)
        // The gear is the LAST action: a tap drops the quick settings down, "Open settings" under them.
        gear()
        }
    }
    }
}

/** The bar as a preview draws it (euweather-desktop's ExploreScreensPreview): [pages] marks, the third the shown one. */
@Composable
internal fun TopBarPreview(title: String, status: String, pages: Int, place: Boolean = true) =
    TopBar(title, here = false, status = status, pages = pages, page = if (place) 2 else 0, herePage = 1, onPlaces = {}, onRefresh = {}, onExplore = {}, gear = { IconBtn(Glyph.GEAR, "Settings", onClick = {}) }, onSearch = if (place) ({}) else null)

/** A place's page as a preview draws it (euweather-desktop's PlacePagePreview): [f] as it stands at [nowMs], [st] holding what is laid over it. Nothing is fetched. */
@Composable
internal fun PlacePagePreview(place: Place, f: Forecast, nowMs: Long, store: Store, st: PlaceState, arranging: Boolean = false, others: Map<String, PlaceState> = emptyMap()) =
    PlacePage(place, f, nowMs, store, st, onSource = {}, onClimate = {}, onAccuracy = {}, onExplore = {}, onMap = {}, onArrange = {},
        arranging = arranging, undo = if (arranging) remember { com.eumeter.ui.grid.GridUndoState() } else null,
        elsewhere = Elsewhere(stateOf = { others[it.page] ?: PlaceState() }, goTo = {}, source = {}, climate = { _, _ -> }, accuracy = {}))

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
    onArrange: () -> Unit,
    /** The page being arranged: the same tiles, on eumeter's edit grid ([undo], [onDone]). */
    arranging: Boolean = false,
    undo: com.eumeter.ui.grid.GridUndoState? = null,
    onDone: () -> Unit = {},
    /** The other saved places, for their tiles on this page; null = none drawn (the previews). */
    elsewhere: Elsewhere? = null,
) {
    // THE PAGE IS TILES (shared/Arrange.kt), laid out as the person arranged them — or, until they do, as
    // suggested: in the order written here, each the full width (the graph-first page of 2026-11-22). Every
    // place's arrangement, or this page's own where the person chose so.
    // A tile of a place no longer saved is not drawn (the store takes them off as places go; this is the net).
    val cells = store.arrangementOf(place.page).filterKeys { k -> com.eumeter.euweather.core.Arrangement.placeOf(k)?.let { pg -> store.places.any { it.page == pg } } ?: true }
    // One tile's content, drawn the same whether the page is looked at or arranged: the page's own place, or the
    // place the tile was given (core/Arrangement.kt; Jim, 2026-12-03: "each tile to be for its own location").
    val tileFace: @Composable (String) -> Unit = { key ->
        val tile = com.eumeter.euweather.core.Arrangement.tileOf(key)
        val pg = com.eumeter.euweather.core.Arrangement.placeOf(key)
        val other = pg?.let { store.places.firstOrNull { it.page == pg } }
        if (tile != null && pg == null) PlaceTile(tile, key, cells, place, f, nowMs, store, st, onSource, onClimate, onAccuracy, onExplore, onMap)
        else if (tile != null && other != null && elsewhere != null) ElsewhereTile(tile, key, cells, other, nowMs, store, elsewhere, onExplore, onMap)
    }
    if (arranging && undo != null) ArrangePage(store, place, undo, onDone, heights = st.tileHeights, scroll = st.scroll, face = tileFace)
    // A HOLD ARRANGES wherever the page has no other use for it (ui-core's arrangeOnHold; docs/GRID_PRINCIPLE.md):
    // the margins, the space between and under the tiles, a tile's own padding and labels. Not where a hold is
    // the tile's own: the graph (its press is taken), words that a hold selects (SelectionContainer, below).
    else Column(Modifier.fillMaxSize().verticalScroll(st.scroll).arrangeOnHold(onArrange = onArrange).padding(horizontal = 12.dp).padding(bottom = 8.dp)) {
        PageTiles(cells, st.tileHeights, tileFace)
        // (room under the last tile, as there always was)
        Spacer(Modifier.fillMaxWidth().height(96.dp))
    }
}

/**
 * ONE TILE of [place]'s page: what [tile] says of [f], [st] as it stands (the hour looked at, the days opened, the
 * models), at the room [cells] give it ([key]). The same for the page's own place and for a tile of another place.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun PlaceTile(
    tile: PageTile, key: String, cells: Map<String, com.eumeter.ui.filesmanager.FolderLayout.Cell>,
    place: Place, f: Forecast, nowMs: Long, store: Store, st: PlaceState,
    onSource: () -> Unit, onClimate: (LocalDate) -> Unit, onAccuracy: () -> Unit, onExplore: () -> Unit, onMap: () -> Unit,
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
    val known = st.runs.filter { it.known && it.model != store.source }
    val hidden = store.hiddenModels
    val focus = st.focus?.takeIf { m -> m !in hidden && known.any { it.model == m } }
    val drawn = known.filter { it.model !in hidden }
    val modelLines = drawn.map { ModelLine(it.model.title, modelColor(it.model), it.temp, it.rain, strong = it.model == focus, dim = focus != null && it.model != focus) }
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
    val at = look?.toFloat() ?: nowF
    val whole = look ?: nowIdx
    val seen = if (whole >= 0) h.time[whole].toLocalDate() else null          // the date being looked at
    fun dayMonth(d: LocalDate) = "${d.dayOfMonth} ${d.month.getDisplayName(DateTextStyle.FULL_STANDALONE, locale)}"
    when (tile) {
        // ── Now, or the hour under the finger. ──
        PageTile.HEAD ->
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
                Row(Modifier.heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                    val line = when {
                        look != null -> listOf("${weekday(h.time[look].toLocalDate())} ${clock(h.time[look])}", codeWord(h.code[look]))
                            .filter { it.isNotBlank() }.joinToString(" · ")
                        nowIdx >= 0 -> phrase(f, nowIdx, ::clock)
                        else -> ""
                    }
                    // While another hour is looked at the line names it IN THE ACCENT: the big figure above is that hour's, not now's.
                    Text(line, style = MaterialTheme.typography.titleMedium, color = if (look != null) scheme.primary else scheme.onSurface, modifier = Modifier.weight(1f))
                    // Back to the present — there only while the finger has left it. Otherwise the radar, one named tap from the top.
                    if (look != null) Pill("Now", onClick = { st.cursor = null }, glyph = Glyph.NOW, modifier = Modifier.padding(start = 8.dp))
                    else Pill("Radar", onClick = onMap, glyph = Glyph.MAP, modifier = Modifier.padding(start = 8.dp))
                }
                if (whole >= 0) {
                    // Rain shown is the hour STARTING here — the bar to the cursor's right.
                    val wet = com.eumeter.euweather.core.hourFall(h, whole + 1, units)
                    val bits = listOfNotNull(
                        h.feels.at(at).takeIf { !it.isNaN() }?.let { "Feels ${units.temp(it)}" },
                        h.wind.at(at).takeIf { !it.isNaN() }?.let { "wind ${units.wind(it)} ${compass(h.windDir[whole])}".trim() },
                        wet,
                    ) + listOfNotNull(
                        spread?.takeIf { Line.SPREAD in store.lines && it.known[whole] }?.let { sp ->
                            (if (units.temp(sp.t10[whole]) == units.temp(sp.t90[whole])) "9 in 10 runs at ${units.temp(sp.t10[whole])}" else "9 in 10 runs ${units.temp(sp.t10[whole])} to ${units.temp(sp.t90[whole])}") +
                                (if (whole + 1 < h.size && sp.known[whole + 1]) ", rain in ${sp.wet[whole + 1]} of ${sp.members}" else "")
                        },
                        air?.takeIf { Line.AIR in store.lines && !it.aqi[whole].isNaN() }?.let { "air ${it.aqi[whole].toInt()} (${aqiWord(it.aqi[whole])})" },
                    ) + conditions.filter { it.holds(h, whole) }.map { it.name }
                    Text(bits.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                }
                // The day's high, low and rain, as one quiet line (today's — or, while another hour is looked at, that hour's
                // day's): the service's daily figures, the same as the day's row below. One line; the graph stays next.
                val dayOn = f.days.firstOrNull { it.date == seen }
                val dayWords = dayOn?.let { dayLine(it, if (it.date == today) "Today" else weekday(it.date), units) }.orEmpty()
                if (dayWords.isNotEmpty()) Text(dayWords, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                // (Sunrise and sunset are on the graph, at its foot, and in the Sun fold — not said again here.)
            }
        }

        // ── THE GRAPH, straight under the head: nothing stands between the temperature and the forecast drawn
        // (Jim, 2026-11-22: an hourly strip and a "Now" block above it said the graph's own figures again, crowded). ──
        PageTile.GRAPH -> {
        Spacer(Modifier.height(10.dp))
        if (count >= 2) Meteogram(
            f, start, count, nowF, look, onCursor = { st.cursor = it }, lines = store.lines, units = units,
            hourTick = { hourTickText(it, words.h24) }, dayLabel = { weekday(it.toLocalDate()) }, colors = colors,
            conditions = conditions, models = modelLines, usual = usualOf,
            spread = spread, air = air?.aqi, clock = ::clock, mainDim = focus != null,
            // the tile made taller or lower while arranging: the plot with it
            mainHeight = com.eumeter.euweather.core.MAIN_H * ((cells[key]?.rowSpan ?: GRAPH_ROWS).toFloat() / GRAPH_ROWS),
        )
        // Snow in the hours drawn: what its pale bar tops are, once, quietly, with the figures behind them.
        if (count >= 2 && (start until minOf(f.hourly.size, start + count)).any { !f.hourly.snow[it].isNaN() && f.hourly.snow[it] >= 0.05f }) Text(
            "Pale top of a bar: the part that fell as snow, as its water (Open-Meteo: 7 cm of fresh snow = 10 mm). " +
                "The words above give snow in ${units.snow(1f).substringAfter(' ')} of snow.",
            Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
        )
        }
        // ── How wide the graph looks: half a day to the whole forecast. ──
        PageTile.SPAN -> if (spans.size > 1) SpanSlider(spans, spanAt) { store.useGraphSpan(spans[it]) }
        // ── What else the graph can show: ONE row, a chip per line — it draws the line and says its figure
        // at the hour looked at (also in Settings). ──
        PageTile.LINES -> {
        // (on as many lines as the tile was given rows: one, until the person makes it taller)
        LineChips(store, lines = 1 + com.eumeter.euweather.core.Arrangement.extraRows(cells, key)) { l -> if (whole >= 0) lineFigure(l, f, whole, at, units, air, spread) else "" }
        // A line switched on that has nothing to draw says why, right here (it was silence before).
        for (why in st.extraProblems.values) Text(why, Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.bodySmall, color = scheme.error)
        }
        // ── The models, right at the graph: a chip each, with its reading at the hour looked at. ──
        PageTile.MODELS ->
        if (known.isNotEmpty()) {
            // The chips in the person's order, on as many lines as the tile was given rows (one, until made taller).
            val modelLinesAllowed = 1 + com.eumeter.euweather.core.Arrangement.extraRows(cells, key)
            val inOrder = if (store.modelOrder == Model.entries) known else known.sortedBy { store.modelOrder.indexOf(it.model) }
            val chips: @Composable () -> Unit = {
                // The forecast's own line (the thick warm one), named among them: "Best match" or the model chosen
                // in Settings. A tap on it puts back a model picked out, so the forecast is the line that stands out again.
                ModelChip(
                    forecastLineName(store.source), null, units.temp(h.temp.at(at)), ChipState.SHOWN,
                    warm = Brush.horizontalGradient(listOf(colors.warmA, colors.warmB)), onClick = if (focus != null) ({ st.focus = null }) else null,
                )
                for (r in inOrder) {
                    val state = when { r.model in hidden -> ChipState.HIDDEN; r.model == focus -> ChipState.PICKED; else -> ChipState.SHOWN }
                    val rain = r.rain.getOrNull(whole + 1)?.takeIf { !it.isNaN() && it >= WET_MM }
                    ModelChip(
                        r.model.title, modelColor(r.model), units.temp(r.temp.at(at)) + (rain?.let { " · ${units.rain(it)}" } ?: ""), state,
                        onClick = {
                            // One tap picks the model out, the next puts it away, the next brings it back.
                            when (state) {
                                ChipState.SHOWN -> st.focus = r.model
                                ChipState.PICKED -> { st.focus = null; store.hideModel(r.model, true) }
                                ChipState.HIDDEN -> store.hideModel(r.model, false)
                            }
                        },
                    )
                }
            }
            if (modelLinesAllowed <= 1) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { chips() }
            else ChipLines(modelLinesAllowed, Modifier.padding(vertical = 6.dp), lineGap = 8.dp, content = chips)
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
                        "Thick warm line: the forecast, ${if (store.source == null) "Best match, the service's pick of the finest model for each hour" else "${store.source!!.title}, as chosen in Settings"}" +
                            (if (focus != null) " (faint while ${focus.title} is picked out)" else "") + ". " +
                            "Thin lines: each other model's temperature; thin steps over the rain bars: its rain. Tap a model to pick it out, again to hide it, again to bring it back.",
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant.copy(alpha = 0.75f),
                    )
                }
            }
        } else st.runsProblem?.let {
            // None of the other models to show: why, once, quietly (an extra never shouts over the forecast).
            Text(it, Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        }

        // ── The days: Today first, always; a tap opens a day into its hours, in place. ──
        PageTile.DAYS -> {
        Spacer(Modifier.height(8.dp))
        DayList(f, st, store, colors, words, nowF, nowIdx, today, modelLines, drawn, usualOf)
        }

        // ── Explore the past here (and anywhere): years along, summers, first frosts, any quantity since 1940. ──
        PageTile.EXPLORE -> {
        Spacer(Modifier.height(8.dp))
        EuNavRow("Explore the past of ${place.name}", onClick = onExplore, modifier = Modifier.padding(horizontal = 8.dp), about = "Getting warmer? Every summer since 1940 · first frost · days over 30° · any quantity, any way")
        }

        // ── A level deeper, for whoever wants it. Closed, each fold is one line with its own key figure. ──
        // Climate, IN the weather: what this date usually brings, with the forecast set in it.
        PageTile.USUAL -> {
        Spacer(Modifier.height(4.dp))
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
                        "Thirty years of daily weather for ${place.name}, fetched once and kept: the forecast is then shown against what the date usually brings: " +
                            "here, behind the graph, and under each day's bar.",
                    )
                    FilledTonalButton(onClick = { st.wantClimate = true }, enabled = !st.climateBusy, modifier = Modifier.padding(start = 8.dp)) { EuLabel(if (st.climateBusy) "Getting 30 years…" else "Get it (one large request)") }
                    st.climateProblem?.let { Text(it, Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = scheme.error) }
                }
            }
        }

        }

        // The sun, from the forecast's own figures.
        PageTile.SUN -> {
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

        }

        // Which model has been closest here — once measured; offered until then.
        PageTile.BEST -> {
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

        }

        // Radar round this place — on every device, for every place (the map page reaches anywhere else).
        PageTile.RADAR -> Fold("Radar", "What has fallen within $RADAR_KM km, measured, the last two hours", key = "main-radar") {
            RadarView(store, place, store.places, f.zone, onMap = if (host.hasMap) onMap else null)
        }

        PageTile.NEARBY -> Fold("Nearby, 100 km around", "The forecast at the eight compass points 100 km away, hour by hour", key = "main-around") {
            AroundContent(store, place, f.zone)
        }

        // WHOSE forecast, for WHICH grid point, fetched WHEN.
        PageTile.SOURCE -> {
        val fetchedLocal = java.time.Instant.ofEpochMilli(f.fetchedAt).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
        Fold(
            "Source",
            "${store.source?.title ?: com.eumeter.euweather.core.BEST_MATCH_LONG} via Open-Meteo" + (if (f.elevation.isNaN()) "" else " · grid point ${coords(f.gridLat, f.gridLon)}, ${f.elevation.toInt()} m") + " · fetched ${clock(fetchedLocal)}",
            key = "main-source",
        ) {
            ForecastFacts(store, place, f)
            EuNavRow("Every hour as numbers", onClick = onSource, modifier = Modifier.padding(horizontal = 8.dp), about = "The sentence, the models, the requests")
        }
        }
    }
}

/**
 * WHAT A TILE OF ANOTHER SAVED PLACE NEEDS on a page (core/Arrangement.kt): that place's state (kept while
 * euweather is open, the same its own page has, so its hour looked at and its days opened are the same), its
 * page, and its views — Source, Climate, the models' record — about IT, not about the page it stands on.
 */
internal class Elsewhere(
    val stateOf: (Place) -> PlaceState,
    val goTo: (Place) -> Unit,
    val source: (Place) -> Unit,
    val climate: (Place, LocalDate) -> Unit,
    val accuracy: (Place) -> Unit,
)

/**
 * A TILE OF ANOTHER PLACE: its name over it (a tap goes to its page), then the tile as that place's page draws
 * it. While its forecast is not there yet, a quiet line in the tile says so — nothing over the page.
 */
@Composable
private fun ElsewhereTile(
    tile: PageTile, key: String, cells: Map<String, com.eumeter.ui.filesmanager.FolderLayout.Cell>,
    other: Place, nowMs: Long, store: Store, el: Elsewhere, onExplore: () -> Unit, onMap: () -> Unit,
) {
    val ost = el.stateOf(other)
    val of = ost.forecast
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(horizontal = 4.dp).clip(EuShapes.Small).clickable(role = Role.Button) { el.goTo(other) }.padding(horizontal = 4.dp, vertical = 2.dp)
                .semantics { contentDescription = "${placeName(other)}: open its page" },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (other.here) GlyphIcon(Glyph.HERE, scheme.primary, Modifier.padding(end = 5.dp).size(13.dp))
            Text(placeName(other), style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (of == null || of.hourly.size < 2) Text(
            if (ost.problem != null && !ost.busy) "No forecast yet: " + ost.problem.orEmpty().substringAfter(": ") else "Getting the forecast…",
            Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
        )
        else PlaceTile(
            tile, key, cells, other, of, nowMs, store, ost,
            onSource = { el.source(other) }, onClimate = { d -> el.climate(other, d) }, onAccuracy = { el.accuracy(other) }, onExplore = onExplore, onMap = onMap,
        )
    }
}

/**
 * Keeps the forecasts of the OTHER places whose tiles stand on [page]'s arrangement as their own pages do
 * ([PlaceLoader]: what is kept at once; renewed only while [active]).
 */
@Composable
private fun ElsewhereLoaders(store: Store, page: String, el: Elsewhere, active: Boolean, resumed: Int, settled: Boolean) {
    val pages = store.arrangementOf(page).keys.mapNotNull { com.eumeter.euweather.core.Arrangement.placeOf(it) }.distinct().filter { it != page }
    for (pg in pages) {
        val other = store.places.firstOrNull { it.page == pg } ?: continue
        androidx.compose.runtime.key(other.page, other.key) { PlaceLoader(store, other, el.stateOf(other), active, resumed, settled) }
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
 * chart buttons to see other data points for the day?"): ONE row, a chip per
 * line — feels like, dew point, rain chance, wind, cloud, pressure, humidity,
 * UV, air, likely range. A chip draws its line on and off in place (the same
 * switches as Settings') AND says the line's figure at the hour looked at
 * ([figure]; "" = nothing to say, and then the name stands alone). They are
 * the only controls for these lines on the page (Jim, 2026-11-22: the
 * figures were liked; a second, figure-less row for the same switches was
 * not). Every graph in the app (the days' too) draws the same set.
 */
@Composable
internal fun LineChips(store: Store, lines: Int = 1, figure: (Line) -> String = { "" }) {
    // In the person's order (Store.lineOrder), on [lines] lines (one: the row that scrolls sideways, as always).
    ChipLines(lines, Modifier.padding(vertical = 2.dp)) {
        for (l in store.lineOrder) {
            val on = l in store.lines
            val name = if (l == Line.SPREAD) "Likely range" else l.title
            val value = figure(l)
            androidx.compose.material3.FilterChip(
                selected = on, onClick = { store.setLine(l, !on) },
                label = { EuLabel(if (value.isEmpty()) name else "$name  $value") },
                modifier = Modifier.semantics { contentDescription = "$name${if (value.isEmpty()) "" else " $value"}. ${if (on) "Drawn on the graph" else "Not drawn"}" },
            )
        }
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
    val shape = EuShapes.Card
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
    // THE CLOCK HIDDEN (eu-look EuClock; docs/FAMILY_UI.md §15): every clock time euweather words goes
    // through here (the sentence, sunrise and sunset, "updated", the radar's frame, the widget), and
    // reads "–:–" while eumeter hides the clock. Days, amounts and lengths stay.
    if (com.eumeter.look.EuClock.hidden) return com.eumeter.common.HiddenClock.DASH
    if (h24) return String.format(Locale.ROOT, "%02d:%02d", hour, minute)
    val h12 = if (hour % 12 == 0) 12 else hour % 12
    val half = if (hour < 12) "am" else "pm"
    return if (minute == 0) "$h12 $half" else String.format(Locale.ROOT, "%d:%02d %s", h12, minute, half)
}

/** The graph's hour ticks: "06", or "6a". */
internal fun hourTickText(hour: Int, h24: Boolean): String =
    // the clock hidden (EuClock): the graph keeps its shape and its days; the hours under it are not named
    if (com.eumeter.look.EuClock.hidden) "" else if (h24) String.format(Locale.ROOT, "%02d", hour) else "${if (hour % 12 == 0) 12 else hour % 12}${if (hour < 12) "a" else "p"}"
