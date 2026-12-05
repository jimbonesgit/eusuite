package com.eumeter.euweather

import androidx.compose.material3.FilledTonalButton
import com.eumeter.euweather.core.Glyph
import com.eumeter.euweather.core.GlyphIcon
import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.text.format.DateFormat
import android.util.Base64
import android.view.MotionEvent
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.eumeter.euweather.core.Forecast
import com.eumeter.euweather.core.Motion
import com.eumeter.euweather.core.OpenMeteo
import com.eumeter.euweather.core.Patch
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.RADAR_INDEX
import com.eumeter.euweather.core.RADAR_MAX_ZOOM
import com.eumeter.euweather.core.RadarFrame
import com.eumeter.euweather.core.SATELLITE_MAX_ZOOM
import com.eumeter.euweather.core.WET_MM
import com.eumeter.euweather.core.WindArrow
import com.eumeter.euweather.core.at
import com.eumeter.euweather.core.bearingWord
import com.eumeter.euweather.core.codeWord
import com.eumeter.euweather.core.motionBetween
import com.eumeter.euweather.core.motionSpeed
import com.eumeter.euweather.core.nearName
import com.eumeter.euweather.core.parseForecast
import com.eumeter.euweather.core.predictedPixels
import com.eumeter.euweather.core.parseRadar
import com.eumeter.euweather.core.roundCoord
import com.eumeter.euweather.core.satelliteTiles
import com.eumeter.euweather.core.tileUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale
import kotlin.math.roundToInt

private const val MAP_HOST = "appassets.androidplatform.net"

/** The predicted hour: this many steps of ten minutes after the newest measured picture. */
private const val PREDICT_STEPS = 6

/** The patch the motion is read from and the prediction drawn on: 3×3 tiles at this zoom — about 1,200 km across at 50° north. */
private const val PREDICT_ZOOM = 6

/** A radar tile's pixel counts as rain from this much opacity (the service draws faint fringes round every echo). */
private const val RAIN_ALPHA = 40

/**
 * The next hour, as worked out here (core/Nowcast.kt): the newest measured
 * picture ([base]) on [patch], and the motion found between it and [older].
 */
private class Prediction(val patch: Patch, val motion: Motion, val base: RadarFrame, val older: RadarFrame, val kmh: Float, val toward: Float) {
    val minutes: Float get() = (base.time - older.time) / 60f

    /** The patch's corners after [step] steps of ten minutes. */
    fun corners(step: Int): List<DoubleArray> = patch.corners(motion.dx * 10f * step / minutes, motion.dy * 10f * step / minutes)
}

/**
 * THE MAP: a real one — eumaps' own base (MapLibre on OpenFreeMap, from the
 * same vendored files) with measured RADAR over it, the hour after the
 * radar as a stated prediction, and the person's places marked with their
 * temperature.
 *
 * The page (assets/map/index.html) only draws. Everything else is here, in
 * the app's own controls: the frames are fetched and read by the app
 * (core/Radar.kt), the prediction is worked out by the app (core/Nowcast.kt),
 * the slider and Play step through them, and the source is spelled out
 * underneath like every other view's.
 */
@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
internal fun ExploreMap(store: Store, place: Place, shown: Forecast?, onOpen: (Place) -> Unit, onClimate: (Place) -> Unit) {
    val zone = shown?.zone
    val ctx = LocalContext.current
    val h24 = store.h24(DateFormat.is24HourFormat(ctx))
    val dark = LocalDark.current
    var frames by remember { mutableStateOf<List<RadarFrame>>(emptyList()) }
    var fetchedAt by remember { mutableStateOf(0L) }
    var index by remember { mutableIntStateOf(-1) }
    var playing by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var gone by remember { mutableStateOf(false) }
    var radarOn by remember { mutableStateOf(true) }
    var satelliteOn by remember { mutableStateOf(false) }
    val satelliteDay = remember { LocalDate.now(ZoneOffset.UTC).minusDays(1) }
    // A spot held on the map: where, the nearest name the map had drawn, and (once fetched) its forecast and the answer it came in.
    var probe by remember { mutableStateOf<Place?>(null) }
    var probeNear by remember { mutableStateOf<Triple<String, Double, Double>?>(null) }
    var probed by remember { mutableStateOf<Forecast?>(null) }
    var probeJson by remember { mutableStateOf<String?>(null) }
    var probeNote by remember { mutableStateOf<String?>(null) }
    var naming by remember { mutableStateOf<String?>(null) }
    // Where the map is looking (its centre), as the page last said.
    var view by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    // The hour after the radar: ON by default (Jim, 2026-11-18: "radar should default to including the next
    // hour") — worked out, or why it could not be. The chip still switches it off.
    var predictOn by remember { mutableStateOf(true) }
    var prediction by remember { mutableStateOf<Prediction?>(null) }
    var predictNote by remember { mutableStateOf<String?>(null) }
    // Finding any town by name (Open-Meteo's geocoder, as Add a place does), to look at its radar.
    var finding by remember { mutableStateOf(false) }
    var findText by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Place>?>(null) }
    val findScope = androidx.compose.runtime.rememberCoroutineScope()
    fun find() {
        val q = findText.trim()
        if (q.length < 2) return
        findScope.launch {
            found = try {
                val json = withContext(Dispatchers.IO) { OpenMeteo.get(OpenMeteo.searchUrl(q, Locale.getDefault().language.ifBlank { "en" })) }
                withContext(Dispatchers.Default) { OpenMeteo.parsePlaces(json) }.take(8)
            } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
        }
    }
    // The prediction follows the map: once the view has settled off the patch it was worked out for, it is worked out again there.
    var again by remember { mutableIntStateOf(0) }
    val main = remember { Handler(Looper.getMainLooper()) }

    val web = remember {
        WebView(ctx).apply {
            // MATCH_PARENT, said outright: left to itself inside Compose a WebView is laid out as
            // "wrap content", and then the page's own height:100% comes to nothing — the map had
            // a height of zero and the screen was blank (seen on the emulator, 2026-11-14).
            layoutParams = android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
            setBackgroundColor(0xFF14110E.toInt())
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.setSupportMultipleWindows(false)
            // The map sits in a page that swipes sideways: a finger that goes down ON the map is the
            // map's (to pan), never the pager's. The pages are left by the bar above, or Back.
            setOnTouchListener { v, e -> if (e.actionMasked == MotionEvent.ACTION_DOWN) v.parent?.requestDisallowInterceptTouchEvent(true); false }
            webViewClient = object : WebViewClient() {
                // The page and the map library come out of the APK, as in eumaps: served
                // for a private https origin and for the pinned unpkg address the page names.
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    val u = request.url
                    val path = when {
                        u.host == MAP_HOST -> (u.path ?: "/").trimStart('/')
                        u.host == "unpkg.com" && (u.path ?: "").startsWith("/maplibre-gl@5.6.0/dist/") -> "vendor" + u.path
                        else -> return null
                    }
                    return try {
                        val type = when (path.substringAfterLast('.')) { "html" -> "text/html"; "js" -> "text/javascript"; "css" -> "text/css"; else -> "application/octet-stream" }
                        WebResourceResponse(type, "utf-8", 200, "OK", mapOf("Access-Control-Allow-Origin" to "*", "Cache-Control" to "no-cache"), ctx.assets.open(path))
                    } catch (e: Exception) {
                        WebResourceResponse("text/plain", "utf-8", 404, "Not found", emptyMap(), "".byteInputStream())
                    }
                }

                // Links in the attribution don't navigate the map away.
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = request.url.host != MAP_HOST

                // Android may end the page's renderer to free memory (a map is heavy); unhandled, that ends the app.
                override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean { gone = true; return true }
            }
            addJavascriptInterface(object {
                @JavascriptInterface fun event(kind: String, text: String) {
                    main.post {
                        if (kind == "ready") ready = true
                        if (kind == "view") text.split(',').mapNotNull { it.toDoubleOrNull() }.takeIf { it.size >= 2 }?.let { view = it[0] to it[1] }
                        // "lat,lon" and, when the map had a town's name drawn nearby, "|name|lat,lon" of that name.
                        if (kind == "hold") text.split('|').let { parts ->
                            parts[0].split(',').mapNotNull { it.toDoubleOrNull() }.takeIf { it.size == 2 }?.let { (lat, lon) ->
                                // Rounded here, like every coordinate that leaves the phone.
                                probe = Place("", "", roundCoord(lat), roundCoord(lon)); probed = null; probeJson = null; probeNote = null; naming = null
                                val at = parts.getOrNull(2)?.split(',')?.mapNotNull { it.toDoubleOrNull() }
                                probeNear = parts.getOrNull(1)?.takeIf { it.isNotBlank() && at?.size == 2 }?.let { Triple(it, at!![0], at[1]) }
                            }
                        }
                    }
                }
            }, "EuweatherAndroid")
            loadUrl(String.format(Locale.ROOT, "https://%s/map/index.html?lat=%.2f&lon=%.2f&zoom=6&theme=%s", MAP_HOST, place.lat, place.lon, if (dark) "dark" else "light"))
        }
    }
    DisposableEffect(Unit) { onDispose { web.destroy() } }
    fun js(code: String) { if (ready && !gone) web.evaluateJavascript(code, null) }
    // The place explored changed (Explore's place chips): the map goes to it. The first time, it is already there.
    var centredOn by remember { mutableStateOf(place.key) }
    LaunchedEffect(ready, place.key) {
        if (!ready || centredOn == place.key) return@LaunchedEffect
        centredOn = place.key
        js(String.format(Locale.ROOT, "euw.goTo(%.2f, %.2f, 7);", place.lat, place.lon))
    }

    // The frames: now, and again every five minutes while the map is open (a new one appears every ten).
    LaunchedEffect(Unit) {
        while (true) {
            try {
                val json = withContext(Dispatchers.IO) { OpenMeteo.get(RADAR_INDEX) }
                val got = parseRadar(json)
                if (got.isNotEmpty() && got.map { it.time } != frames.map { it.time }) {
                    val atNewest = index < 0 || index == frames.indexOfLast { !it.forecast }
                    frames = got; fetchedAt = System.currentTimeMillis()
                    if (atNewest || index >= got.size) index = got.indexOfLast { !it.forecast }.takeIf { it >= 0 } ?: got.size - 1
                }
                problem = if (got.isEmpty()) "The radar service gave no frames." else null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                problem = "The radar couldn't be reached (" + OpenMeteo.whyFailed(e) + ")."
            }
            delay(5 * 60_000L)
        }
    }
    val newest = frames.indexOfLast { !it.forecast }
    val ownNowcast = frames.any { it.forecast }          // the service's own forecast frames, when it gives any
    val pred = prediction?.takeIf { predictOn && newest >= 0 && it.base.time == frames[newest].time }
    val steps = frames.size + if (pred != null) PREDICT_STEPS else 0
    // Hand the page its frames (which of them are forecasts, so it draws those apart), then the frame to show.
    LaunchedEffect(ready, frames) {
        js("euw.setFrames(${JSONArray(frames.map { it.tiles })}, $RADAR_MAX_ZOOM, ${JSONArray(frames.map { it.forecast })});")
    }
    LaunchedEffect(ready, frames, index, pred) {
        when {
            index in frames.indices -> { js("euw.showPredicted(null);"); js("euw.show($index);") }
            pred != null && index in frames.size until steps -> js("euw.showPredicted(${JSONArray(pred.corners(index - frames.size + 1).map { JSONArray(it) })});")
        }
    }

    // ── The hour after the radar, worked out here when asked for (core/Nowcast.kt says exactly what it is). ──
    LaunchedEffect(view) {
        val v = view ?: return@LaunchedEffect
        val p = prediction ?: return@LaunchedEffect
        if (p.patch.holds(v.first, v.second)) return@LaunchedEffect
        delay(1500)
        again++
    }
    LaunchedEffect(predictOn, newest, frames.getOrNull(newest)?.time, ready, again) {
        if (!predictOn || !ready || newest < 1) { if (!predictOn) { predictNote = null; if (index >= frames.size) index = newest }; return@LaunchedEffect }
        val base = frames[newest]
        // Kept while it is still of the newest picture AND of the part of the map being looked at: asked
        // for again after the map has been moved off its patch, it is worked out afresh round the new view.
        val (atLat, atLon) = view ?: (place.lat to place.lon)
        if (prediction?.let { it.base.time == base.time && it.patch.holds(atLat, atLon) } == true) return@LaunchedEffect
        // The older picture: about half an hour before the newest — long enough for slow rain to have visibly moved.
        val older = frames.take(newest).lastOrNull { !it.forecast && base.time - it.time >= 25 * 60 } ?: frames.first { !it.forecast }
        if (older.time >= base.time) { predictNote = "One radar picture is not enough to tell a motion from."; return@LaunchedEffect }
        predictNote = "Reading the last ${((base.time - older.time) / 60)} minutes' motion…"
        try {
            val lat = atLat; val lon = atLon
            val patch = Patch.around(lat, lon, PREDICT_ZOOM)
            val now = withContext(Dispatchers.IO) { mosaic(base.tiles, patch) }
            val then = withContext(Dispatchers.IO) { mosaic(older.tiles, patch) }
            val n = patch.px
            val motion = withContext(Dispatchers.Default) {
                motionBetween(FloatArray(n * n) { if (then[it] ushr 24 >= RAIN_ALPHA) 1f else 0f }, FloatArray(n * n) { if (now[it] ushr 24 >= RAIN_ALPHA) 1f else 0f }, n, n)
            }
            if (motion == null) { prediction = null; predictNote = "Too little rain on this part of the map to tell its motion — there is nothing to predict here. Move the map and ask again."; return@LaunchedEffect }
            val minutes = (base.time - older.time) / 60f
            val (kmh, toward) = motionSpeed(motion.dx.toFloat(), motion.dy.toFloat(), minutes, patch.metresPerPixel(lat))
            val picture = withContext(Dispatchers.Default) { predictedPicture(now, n) }
            val p = Prediction(patch, motion, base, older, kmh, toward)
            js("euw.setPredicted(${JSONObject.quote(picture)}, ${JSONArray(p.corners(0).map { JSONArray(it) })});")
            prediction = p; predictNote = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            prediction = null; predictNote = "The radar pictures couldn't be had to work the prediction out."
        }
    }

    // The person's places, each with its temperature now where a forecast is kept. The place being
    // shown is read off the SAME forecast as the main screen, and "now" moves on as it does there:
    // read once from the kept file at opening, a mark could say 7° under a main screen saying 8°.
    var kept by remember { mutableStateOf<Map<String, Forecast>>(emptyMap()) }
    LaunchedEffect(store.places, store.source) {
        kept = withContext(Dispatchers.IO) { store.places.mapNotNull { p -> store.cached(p)?.let { p.key to it } }.toMap() }
    }
    val nowMs by produceState(System.currentTimeMillis()) {
        while (true) { delay(30_000); value = System.currentTimeMillis() }
    }
    fun tempAt(p: Place): String? {
        val f = (if (p.key == place.key) shown else null) ?: kept[p.key]
        val now = f?.indexAt(nowMs) ?: Float.NaN
        return if (f != null && !now.isNaN()) store.units.temp(f.hourly.temp.at(now)) else null
    }
    val marks = JSONArray().apply {
        for (p in store.places) put(JSONObject().put("name", p.name).put("lat", p.lat).put("lon", p.lon).put("label", listOfNotNull(p.name, tempAt(p)).joinToString(" ")).put("here", p.page == place.page))
    }.toString()
    LaunchedEffect(ready, marks) { js("euw.setPlaces($marks);") }
    LaunchedEffect(ready, radarOn) { js("euw.setRadar($radarOn);") }
    LaunchedEffect(ready, satelliteOn) {
        js(if (satelliteOn) "euw.setSatellite(${JSONObject.quote(satelliteTiles(satelliteDay))}, $SATELLITE_MAX_ZOOM, ${JSONObject.quote("Imagery: NASA GIBS / VIIRS NOAA-20")});" else "euw.setSatellite(null);")
    }
    // A held spot: mark it, and ask for its forecast — one request, only on a hold.
    LaunchedEffect(ready, probe) {
        if (!ready || gone) return@LaunchedEffect
        val p = probe
        js(if (p == null) "euw.setProbe(null);" else String.format(Locale.ROOT, "euw.setProbe(%.2f, %.2f);", p.lat, p.lon))
        if (p == null) return@LaunchedEffect
        try {
            val json = withContext(Dispatchers.IO) { OpenMeteo.get(OpenMeteo.forecastUrl(p, store.source)) }
            probed = parseForecast(json, System.currentTimeMillis(), store.source); probeJson = json
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            probeNote = "The forecast for that spot couldn't be had."
        }
    }
    LaunchedEffect(playing, steps) {
        while (playing && steps > 1) {
            // Hold on the last picture a moment, so the loop reads as "…and this is where it ends".
            delay(if (index >= steps - 1) 1400L else 450L)
            index = (index + 1) % steps
        }
    }

    Column(Modifier.fillMaxSize()) {
        if (gone) Note("The phone closed the map to free memory. Leave this page and come back to it.")
        else AndroidView(factory = { web }, modifier = Modifier.fillMaxWidth().weight(1f))

        // The spot being asked about: what it is like there now, and the way to keep it as a place.
        probe?.let { p ->
            val pf = probed
            val nowAt = pf?.indexAt(System.currentTimeMillis()) ?: Float.NaN
            // A name for it without asking anyone: the nearest town the map had drawn, or the nearest saved place.
            val known = listOfNotNull(probeNear) + store.places.filter { !it.here }.map { Triple(it.name, it.lat, it.lon) }
            val name = remember(p, probeNear) { nearName(p.lat, p.lon, known) }
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.foundation.layout.Box(Modifier.weight(1f).padding(start = 8.dp), propagateMinConstraints = true) { SelectionContainer {
                        Column {
                            Text(
                                (name ?: coords(p.lat, p.lon)) + when {
                                    pf != null && !nowAt.isNaN() -> ": ${store.units.temp(pf.hourly.temp.at(nowAt))}" + codeWord(pf.hourly.code[nowAt.toInt()]).let { if (it.isBlank()) "" else ", ${it.lowercase()}" }
                                    probeNote != null -> ""
                                    else -> " …"
                                },
                                style = MaterialTheme.typography.titleSmall,
                            )
                            // Today there, in figures; the coordinates stay beside the name, since the name is only the nearest one.
                            val today = pf?.takeIf { !nowAt.isNaN() }?.let { f -> f.days.firstOrNull { it.date == f.hourly.time[nowAt.toInt()].toLocalDate() } }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    listOfNotNull(
                                        today?.takeIf { !it.min.isNaN() && !it.max.isNaN() }?.let { "today ${store.units.temp(it.min)} to ${store.units.temp(it.max)}" },
                                        today?.rain?.takeIf { !it.isNaN() && it >= WET_MM }?.let { store.units.rain(it) },
                                        pf?.takeIf { !nowAt.isNaN() }?.hourly?.wind?.at(nowAt)?.takeIf { !it.isNaN() }?.let { "wind ${store.units.wind(it)}" },
                                        if (name != null) coords(p.lat, p.lon) else null,
                                    ).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                pf?.takeIf { !nowAt.isNaN() }?.hourly?.windDir?.get(nowAt.toInt())?.takeIf { !it.isNaN() }?.let { WindArrow(it, MaterialTheme.colorScheme.onSurfaceVariant, Modifier.padding(start = 4.dp).size(13.dp)) }
                            }
                        }
                    } }
                    // The past at any spot on Earth: its thirty years, as for a saved place.
                    if (naming == null) TextButton(onClick = { onClimate(p.copy(name = name ?: coords(p.lat, p.lon))) }) { Text("Climate", maxLines = 1, softWrap = false) }
                    if (pf != null && naming == null) TextButton(onClick = { naming = probeNear?.first?.takeIf { name == it }.orEmpty() }) { Text("Save", maxLines = 1, softWrap = false) }
                    TextButton(onClick = { probe = null; naming = null }) { Text("Close", maxLines = 1, softWrap = false) }
                }
                probeNote?.let { Note(it) }
                naming?.let { typed ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        com.eumeter.look.EuOutlinedTextField(typed, { naming = it }, Modifier.weight(1f).padding(start = 8.dp), singleLine = true, label = { Text("Its name") })
                        FilledTonalButton(
                            enabled = typed.isNotBlank(),
                            modifier = Modifier.padding(start = 8.dp),
                            onClick = {
                                val saved = p.copy(name = typed.trim())
                                val keep = probeJson
                                // Kept with the forecast just fetched, so the place opens on it at once.
                                if (keep != null) runCatching { store.keep(saved, keep) }
                                store.add(saved)
                                probe = null; naming = null
                                onOpen(saved)
                            },
                        ) { Text("Save", maxLines = 1, softWrap = false) }
                    }
                }
            }
        }

        // What is drawn, and the way to each saved place: one row, scrolled sideways rather than wrapped.
        if (finding) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            com.eumeter.look.EuOutlinedTextField(
                findText, { findText = it }, Modifier.weight(1f), singleLine = true, label = { Text("Any town or city", maxLines = 1) },
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { find() }),
            )
            TextButton(onClick = { find() }, enabled = findText.trim().length >= 2) { Text("Go", maxLines = 1, softWrap = false) }
        }
        found?.let { list ->
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (list.isEmpty()) Text("No place by that name.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                for (p in list) Pill(p.name + if (p.detail.isNotBlank()) ", " + p.detail.substringBefore(',') else "", onClick = {
                    js(String.format(Locale.ROOT, "euw.goTo(%.2f, %.2f, 8);", p.lat, p.lon))
                    // Held, as a finger would: its weather under the map, Save and Climate beside it.
                    probe = Place("", "", roundCoord(p.lat), roundCoord(p.lon)); probeNear = Triple(p.name, p.lat, p.lon); probed = null; probeJson = null; probeNote = null; naming = null
                    found = null; finding = false; findText = ""
                })
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(selected = radarOn, onClick = { radarOn = !radarOn }, label = { Text("Radar", maxLines = 1, softWrap = false) })
            // The hour after: ours, unless the radar service gives forecast frames of its own (then those are already on the slider).
            if (!ownNowcast) FilterChip(selected = predictOn, onClick = { predictOn = !predictOn }, label = { Text("Next hour", maxLines = 1, softWrap = false) })
            FilterChip(selected = satelliteOn, onClick = { satelliteOn = !satelliteOn }, label = { Text("Satellite $satelliteDay", maxLines = 1, softWrap = false) })
            // Every saved place a tap away (Jim, 2026-11-21: "every place you might want radar, not only local"), then any town by name.
            for (p in store.places) Pill(listOfNotNull(p.name, tempAt(p)).joinToString(" "), onClick = { js(String.format(Locale.ROOT, "euw.goTo(%.2f, %.2f, 8);", p.lat, p.lon)) }, glyph = if (p.here) Glyph.HERE else Glyph.MAP)
            FilterChip(selected = finding, onClick = { finding = !finding }, label = { Text("Find a town", maxLines = 1, softWrap = false) })
        }
        val f = frames.getOrNull(index)
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(if (playing) Glyph.PAUSE else Glyph.PLAY, if (playing) "Pause" else "Play the radar", onClick = { playing = !playing }, enabled = steps > 1, tint = MaterialTheme.colorScheme.primary)
            Slider(
                value = index.coerceAtLeast(0).toFloat(), onValueChange = { playing = false; index = it.roundToInt() },
                valueRange = 0f..(steps - 1).coerceAtLeast(1).toFloat(), enabled = steps > 1, modifier = Modifier.weight(1f),
            )
            // Back to the newest measured picture — there only when the slider has left it.
            if (newest >= 0 && index != newest) Pill("Now", onClick = { playing = false; index = newest }, glyph = Glyph.NOW, modifier = Modifier.padding(start = 6.dp, end = 4.dp))
        }
        fun clockOf(seconds: Long): String = Instant.ofEpochSecond(seconds).atZone(zone ?: ZoneId.systemDefault()).let { clockText(it.hour, it.minute, h24) }
        SelectionContainer {
            Column(Modifier.padding(horizontal = 20.dp)) {
                when {
                    f != null -> {
                        val ago = ((System.currentTimeMillis() / 1000 - f.time) / 60).toInt()
                        Text(
                            if (f.forecast) "Forecast for ${clockOf(f.time)} — not measured" else "Radar at ${clockOf(f.time)}" + if (ago <= 0) "" else com.eumeter.look.EuClock.ago(" · measured $ago min ago"),
                            style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        if (f.forecast) Text("One of RainViewer's own forecast frames (its extrapolation of the radar), drawn grey to keep it apart from what was measured.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    pred != null && index >= frames.size -> {
                        val k = index - frames.size + 1
                        Text("Predicted for ${clockOf(pred.base.time + k * 600L)} · +${k * 10} min — not measured", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(predictionText(pred, ::clockOf, store), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        Note(
            listOfNotNull(
                problem, predictNote,
                if (pred != null && index < frames.size) "The slider now runs an hour past the newest radar picture: those six steps are predicted (fainter, finely hatched, in a dashed frame), not measured." else null,
                // The prediction covers one patch of the map; looking elsewhere, say so and how to have it here.
                if (pred != null && view?.let { (la, lo) -> !pred.patch.holds(la, lo) } == true) "The prediction was worked out for the part of the map looked at before; it is being worked out again here." else null,
                if (pred == null || index < frames.size) "Radar: what was measured falling, every ten minutes over the last two hours. Hold a finger on the map to ask about a spot." else null,
            ).joinToString(" "),
        )
        Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
            Fold("Source", "RainViewer radar · NASA satellite · OpenFreeMap base", key = "map-source") {
                Facts(
                    listOf(
                        "Satellite" to "NASA's GIBS: the true-colour picture from the VIIRS instrument on the NOAA-20 satellite for $satelliteDay — the cloud as it looked from orbit in the early afternoon, local time, of that day. " +
                            "One picture a day; yesterday's is the last whole one. It is a past picture under a present radar: read them as two different times.",
                        "Radar" to "RainViewer (rainviewer.com): a composite of the public weather radars of national services, redrawn as one layer. " +
                            "It shows reflectivity — how strongly rain, snow or hail returned the beam — coloured by intensity.",
                        "What it is not" to "A rain gauge. Radar overshoots low drizzle, is blocked by mountains, and has no coverage over much of the sea and many countries: empty is not always dry.",
                        "Next hour" to (
                            if (ownNowcast) "RainViewer's own forecast frames, as its index lists them; drawn grey."
                            else "euweather's own, worked out on this phone when asked for, and exactly this: the newest radar picture and one about half an hour older are compared over a patch of 3 × 3 map tiles " +
                                "(zoom $PREDICT_ZOOM, about 1,200 km across at 50° north) round the middle of the map; the ONE shift that lays the older picture best on the newer is the rain's motion; " +
                                "the newest picture is then slid on by that motion, ten minutes a step, for an hour. Everything moves together and nothing grows, fades, turns or forms — it is a ruler laid along the last half hour, not a weather model. " +
                                "It costs 18 small radar tiles. The radar service lists no forecast frames of its own (its “nowcast” list is empty)." +
                                (pred?.let { " This one: ${it.motion.dx} px east, ${it.motion.dy} px south in ${it.minutes.roundToInt()} min; the slid picture differs from the newer in ${(it.motion.miss * 100).roundToInt()}% of the patch, the unslid one in ${(it.motion.still * 100).roundToInt()}%; rain on ${(it.motion.wet * 100).roundToInt()}% of it." } ?: "")
                            ),
                        "Frames" to if (frames.isEmpty()) "" else "${frames.size}, from ${stamp(frames.first().time * 1000)} to ${stamp(frames.last().time * 1000)}; the list fetched ${stamp(fetchedAt)}.",
                        "Detail" to "Drawn by the service to zoom level $RADAR_MAX_ZOOM (roughly 1 km a pixel at this latitude and coarser further out); the map stretches it beyond that.",
                        "A held spot's name" to "The nearest town name the map had already drawn (OpenStreetMap, from the map's own tiles), or the nearest of your places — nothing is asked of anyone for it. The coordinates stay beside it.",
                        "Base map" to "OpenFreeMap styles over OpenStreetMap data (© OpenStreetMap contributors), drawn by MapLibre — the same as eumaps.",
                        "Place marks" to "Your saved places, each with the temperature now from its kept forecast.",
                        "Requests" to "$RADAR_INDEX\n${f?.tiles.orEmpty()}\n${satelliteTiles(satelliteDay)}",
                    ),
                )
            }
        }
    }
}

/** What a predicted frame IS, said under it every time one is shown. */
private fun predictionText(p: Prediction, clock: (Long) -> String, store: Store): String {
    val m = p.motion
    val moved = if (m.dx == 0 && m.dy == 0) "The rain has not measurably moved in those ${p.minutes.roundToInt()} minutes, so the picture is held where it is."
    else "It moved at about ${store.units.wind(p.kmh)} towards the ${bearingWord(p.toward)}."
    val doubt = if ((m.dx != 0 || m.dy != 0) && m.miss > 0.85f * m.still) " The two pictures agree poorly on one motion (showers forming or fading, or moving different ways): take this as a rough guide." else ""
    return "The ${clock(p.base.time)} radar picture, slid along the motion found between it and the ${clock(p.older.time)} one. $moved$doubt " +
        "Nothing grows, fades or forms in it. Drawn fainter and finely hatched, in a dashed frame, to keep it apart from what was measured; the colours are the radar's own."
}

/** The radar tiles of [patch] from the address pattern [tiles], as one picture's pixels (ARGB; a tile that can't be had stays empty). Blocking. */
private fun mosaic(tiles: String, patch: Patch): IntArray {
    val n = patch.px; val t = patch.tilePx
    val out = IntArray(n * n)
    val row = IntArray(t * t)
    var got = 0
    for (ty in 0 until patch.tiles) for (tx in 0 until patch.tiles) {
        if (patch.y0 + ty !in 0 until (1 shl patch.z)) continue
        val bytes = runCatching { OpenMeteo.getBytes(tileUrl(tiles, patch.z, patch.x0 + tx, patch.y0 + ty)) }.getOrNull() ?: continue
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: continue
        val bmp = if (raw.width == t && raw.height == t) raw else Bitmap.createScaledBitmap(raw, t, t, false)
        bmp.getPixels(row, 0, t, 0, 0, t, t)
        for (y in 0 until t) System.arraycopy(row, y * t, out, (ty * t + y) * n + tx * t, t)
        got++
    }
    if (got == 0) throw IllegalStateException("No radar tiles")
    return out
}

/**
 * The newest radar picture redrawn for the PREDICTED frames: its own
 * intensity colours kept, under a thin hatch and inside a dashed frame
 * (core/Nowcast.kt [predictedPixels]) — so that a predicted frame can never
 * be taken for a measured one, and heavy rain can still be told from light.
 * A PNG, as a data address the map can show.
 */
private fun predictedPicture(pixels: IntArray, n: Int): String {
    val out = predictedPixels(pixels, n, RAIN_ALPHA)
    val bmp = Bitmap.createBitmap(out, n, n, Bitmap.Config.ARGB_8888)
    val bytes = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    return "data:image/png;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
}
