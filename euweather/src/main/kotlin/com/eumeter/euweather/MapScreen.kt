package com.eumeter.euweather

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.text.format.DateFormat
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import com.eumeter.euweather.core.Forecast
import com.eumeter.euweather.core.OpenMeteo
import com.eumeter.euweather.core.SATELLITE_MAX_ZOOM
import com.eumeter.euweather.core.codeWord
import com.eumeter.euweather.core.parseForecast
import com.eumeter.euweather.core.roundCoord
import com.eumeter.euweather.core.satelliteTiles
import java.time.LocalDate
import java.time.ZoneOffset
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.RADAR_INDEX
import com.eumeter.euweather.core.RADAR_MAX_ZOOM
import com.eumeter.euweather.core.RadarFrame
import com.eumeter.euweather.core.at
import com.eumeter.euweather.core.parseRadar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt

private const val MAP_HOST = "appassets.androidplatform.net"

/**
 * THE MAP (the Map button, and More): a real one — eumaps' own base
 * (MapLibre on OpenFreeMap, from the same vendored files) with measured
 * RADAR over it and the person's places marked with their temperature.
 *
 * The page (assets/map/index.html) only draws. Everything else is here, in
 * the app's own controls: the frames are fetched and read by the app
 * (core/Radar.kt), the slider and Play step through them, and the source
 * is spelled out underneath like every other view's.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MapScreen(store: Store, place: Place, shown: Forecast?, onDone: () -> Unit) {
    val zone = shown?.zone
    val ctx = LocalContext.current
    val h24 = remember { DateFormat.is24HourFormat(ctx) }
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
    // A spot held on the map: where, and (once fetched) its forecast and the answer it came in.
    var probe by remember { mutableStateOf<Place?>(null) }
    var probed by remember { mutableStateOf<Forecast?>(null) }
    var probeJson by remember { mutableStateOf<String?>(null) }
    var probeNote by remember { mutableStateOf<String?>(null) }
    var naming by remember { mutableStateOf<String?>(null) }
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
                        if (kind == "hold") text.split(',').mapNotNull { it.toDoubleOrNull() }.takeIf { it.size == 2 }?.let { (lat, lon) ->
                            // Rounded here, like every coordinate that leaves the phone.
                            probe = Place("", "", roundCoord(lat), roundCoord(lon)); probed = null; probeJson = null; probeNote = null; naming = null
                        }
                    }
                }
            }, "EuweatherAndroid")
            loadUrl(String.format(Locale.ROOT, "https://%s/map/index.html?lat=%.2f&lon=%.2f&zoom=6&theme=%s", MAP_HOST, place.lat, place.lon, if (dark) "dark" else "light"))
        }
    }
    DisposableEffect(Unit) { onDispose { web.destroy() } }

    // The frames: now, and again every five minutes while the map is open (a new one appears every ten).
    LaunchedEffect(Unit) {
        while (true) {
            try {
                val json = withContext(Dispatchers.IO) { OpenMeteo.get(RADAR_INDEX) }
                val got = parseRadar(json)
                if (got.isNotEmpty() && got.map { it.time } != frames.map { it.time }) {
                    val atEnd = index < 0 || index >= frames.size - 1
                    frames = got; fetchedAt = System.currentTimeMillis()
                    if (atEnd) index = got.indexOfLast { !it.forecast }.takeIf { it >= 0 } ?: got.size - 1
                }
                problem = if (got.isEmpty()) "The radar service gave no frames." else null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                problem = "The radar couldn't be reached."
            }
            delay(5 * 60_000L)
        }
    }
    // Hand the page its frames, then the frame to show.
    LaunchedEffect(ready, frames) {
        if (ready && !gone) web.evaluateJavascript("euw.setFrames(${JSONArray(frames.map { it.tiles })}, $RADAR_MAX_ZOOM);", null)
    }
    LaunchedEffect(ready, frames, index) {
        if (ready && !gone && index in frames.indices) web.evaluateJavascript("euw.show($index);", null)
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
    val marks = JSONArray().apply {
        for (p in store.places) {
            val f = (if (p.key == place.key) shown else null) ?: kept[p.key]
            val now = f?.indexAt(nowMs) ?: Float.NaN
            val label = if (f != null && !now.isNaN()) "${p.name} ${store.units.temp(f.hourly.temp.at(now))}" else p.name
            put(JSONObject().put("name", p.name).put("lat", p.lat).put("lon", p.lon).put("label", label).put("here", p.key == place.key))
        }
    }.toString()
    LaunchedEffect(ready, marks) { if (ready && !gone) web.evaluateJavascript("euw.setPlaces($marks);", null) }
    LaunchedEffect(ready, radarOn) { if (ready && !gone) web.evaluateJavascript("euw.setRadar($radarOn);", null) }
    LaunchedEffect(ready, satelliteOn) {
        if (!ready || gone) return@LaunchedEffect
        val call = if (satelliteOn) "euw.setSatellite(${JSONObject.quote(satelliteTiles(satelliteDay))}, $SATELLITE_MAX_ZOOM, ${JSONObject.quote("Imagery: NASA GIBS / VIIRS NOAA-20")});" else "euw.setSatellite(null);"
        web.evaluateJavascript(call, null)
    }
    // A held spot: mark it, and ask for its forecast — one request, only on a hold.
    LaunchedEffect(ready, probe) {
        if (!ready || gone) return@LaunchedEffect
        val p = probe
        web.evaluateJavascript(if (p == null) "euw.setProbe(null);" else String.format(Locale.ROOT, "euw.setProbe(%.2f, %.2f);", p.lat, p.lon), null)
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
    LaunchedEffect(playing, frames.size) {
        while (playing && frames.size > 1) {
            // Hold on the newest frame a moment, so the loop reads as "…and this is now".
            delay(if (index >= frames.size - 1) 1400L else 450L)
            index = (index + 1) % frames.size
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Map", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = onDone) { Text("Done") }
        }
        if (gone) Note("The phone closed the map to free memory. Go back and open it again.")
        else AndroidView(factory = { web }, modifier = Modifier.fillMaxWidth().weight(1f))

        // The spot being asked about: what it is like there now, and the way to keep it as a place.
        probe?.let { p ->
            val pf = probed
            val nowAt = pf?.indexAt(System.currentTimeMillis()) ?: Float.NaN
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        coords(p.lat, p.lon) + when {
                            pf != null && !nowAt.isNaN() -> ": ${store.units.temp(pf.hourly.temp.at(nowAt))}" + codeWord(pf.hourly.code[nowAt.toInt()]).let { if (it.isBlank()) "" else ", ${it.lowercase()}" }
                            probeNote != null -> ""
                            else -> " …"
                        },
                        Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleSmall,
                    )
                    if (pf != null && naming == null) TextButton(onClick = { naming = "" }) { Text("Save as a place") }
                    TextButton(onClick = { probe = null; naming = null }) { Text("Close") }
                }
                probeNote?.let { Note(it) }
                naming?.let { name ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(name, { naming = it }, Modifier.weight(1f).padding(start = 8.dp), singleLine = true, label = { Text("Its name") })
                        TextButton(
                            enabled = name.isNotBlank(),
                            onClick = {
                                val saved = p.copy(name = name.trim())
                                val keep = probeJson
                                // Kept with the forecast just fetched, so the place opens on it at once.
                                if (keep != null) runCatching { store.keep(saved, keep) }
                                store.add(saved)
                                probe = null; naming = null
                                onDone()
                            },
                        ) { Text("Save") }
                    }
                }
            }
        }

        Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = radarOn, onClick = { radarOn = !radarOn }, label = { Text("Radar") })
            FilterChip(selected = satelliteOn, onClick = { satelliteOn = !satelliteOn }, label = { Text("Satellite, $satelliteDay") })
        }
        val f = frames.getOrNull(index)
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { playing = !playing }, enabled = frames.size > 1) { Text(if (playing) "Pause" else "Play") }
            Slider(
                value = index.coerceAtLeast(0).toFloat(), onValueChange = { playing = false; index = it.roundToInt() },
                valueRange = 0f..(frames.size - 1).coerceAtLeast(1).toFloat(), enabled = frames.size > 1, modifier = Modifier.weight(1f),
            )
        }
        if (f != null) {
            val t = Instant.ofEpochSecond(f.time).atZone(zone ?: ZoneId.systemDefault())
            val ago = ((System.currentTimeMillis() / 1000 - f.time) / 60).toInt()
            Text(
                "Radar at ${clockText(t.hour, t.minute, h24)}" + when { f.forecast -> " — the service's extrapolation, not a measurement"; ago <= 0 -> ""; else -> " · $ago min ago" },
                Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleMedium,
            )
        }
        Note((problem?.let { "$it " } ?: "") + "Radar: what was measured falling, every ten minutes over the last two hours — not a forecast. Hold a finger on the map to ask about a spot.")
        Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
            Fold("Source", "RainViewer radar · NASA satellite · OpenFreeMap base", key = "map-source") {
            Facts(
                listOf(
                    "Satellite" to "NASA's GIBS: the true-colour picture from the VIIRS instrument on the NOAA-20 satellite for $satelliteDay — the cloud as it looked from orbit in the early afternoon, local time, of that day. " +
                        "One picture a day; yesterday's is the last whole one. It is a past picture under a present radar: read them as two different times.",
                    "Radar" to "RainViewer (rainviewer.com): a composite of the public weather radars of national services, redrawn as one layer. " +
                        "It shows reflectivity — how strongly rain, snow or hail returned the beam — coloured by intensity.",
                    "What it is not" to "A forecast, or a rain gauge. Radar overshoots low drizzle, is blocked by mountains, and has no coverage over much of the sea and many countries: empty is not always dry.",
                    "Frames" to if (frames.isEmpty()) "" else "${frames.size}, from ${stamp(frames.first().time * 1000)} to ${stamp(frames.last().time * 1000)}; the list fetched ${stamp(fetchedAt)}.",
                    "Detail" to "Drawn by the service to zoom level $RADAR_MAX_ZOOM (roughly 1 km a pixel at this latitude and coarser further out); the map stretches it beyond that.",
                    "Base map" to "OpenFreeMap styles over OpenStreetMap data (© OpenStreetMap contributors), drawn by MapLibre — the same as eumaps.",
                    "Place marks" to "Your saved places, each with the temperature now from its kept forecast.",
                    "Requests" to "$RADAR_INDEX\n${f?.tiles.orEmpty()}\n${satelliteTiles(satelliteDay)}",
                ),
            )
            }
        }
    }
}
