package com.eumeter.euweather

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eumeter.euweather.core.Glyph
import com.eumeter.euweather.core.OpenMeteo
import com.eumeter.euweather.core.Patch
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.RADAR_INDEX
import com.eumeter.euweather.core.RADAR_MAX_ZOOM
import com.eumeter.euweather.core.RadarFrame
import com.eumeter.euweather.core.RadarRead
import com.eumeter.euweather.core.bearingWord
import com.eumeter.euweather.core.motionBetween
import com.eumeter.euweather.core.motionSpeed
import com.eumeter.euweather.core.parseRadar
import com.eumeter.euweather.core.readRadar
import com.eumeter.euweather.core.tileUrl
import com.eumeter.euweather.core.tileX
import com.eumeter.euweather.core.tileY
import com.eumeter.look.EuLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt

/**
 * RADAR FOR ANY PLACE (Jim, 2026-11-21: "every place you might want radar
 * not only local"), drawn by euweather itself on the phone AND the desktop:
 * RainViewer's measured radar — the same composite the phone's map shows —
 * as the 3 × 3 tiles round the place at the finest zoom the service draws
 * (7: about 200 km a tile at 50° north), cut to [RADAR_KM] km either side,
 * the place at the middle with rings at 25, 50 and 100 km and the other
 * saved places marked. No base map (there is none on the desktop): the rings
 * and the places are the bearings, and the phone's Map page has the real map.
 *
 * Under the picture, read from its pixels (core/Radar.kt [readRadar]): how
 * much of the ground within 25 / 50 km shows an echo, the nearest echo's
 * distance and bearing, and — from the newest picture and one about half an
 * hour older — which way and how fast the rain has moved ([motionBetween]).
 * A ruler, not a forecast; said so.
 *
 * Costs: the frame list (one request) and nine small tiles per picture shown
 * — the newest and the one half an hour before it on opening; the others only
 * when stepped to or played. Kept for the session.
 */

/** How far round the place the picture reaches, either side. */
internal const val RADAR_KM = 150

/** A tile's bytes, kept for the session by address (a radar picture is not re-asked for on every step back and forth). */
private val tileBytes = object : LinkedHashMap<String, ByteArray>(256, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>?): Boolean = size > 240
}

/** A tile's bytes; throws with the reason when it couldn't be had (said on the page: [NoPicture], [Picture.why]). */
private suspend fun tile(url: String): ByteArray {
    synchronized(tileBytes) { tileBytes[url] }?.let { return it }
    val b = withContext(Dispatchers.IO) { OpenMeteo.getBytes(url) }
    synchronized(tileBytes) { tileBytes[url] = b }
    return b
}

/**
 * One radar picture of a patch: its nine tiles decoded (null where one couldn't be had), and their pixels for
 * reading. [missing] of them couldn't be had, for [why] — that part of the picture is blank, which is not "dry".
 */
internal class Picture(val frame: RadarFrame, val tiles: List<ImageBitmap?>, val pixels: IntArray, val n: Int, val missing: Int = 0, val why: String? = null)

/** No tile of a picture could be had; [why] in a person's words ("no connection", "the service answered 403"). */
internal class NoPicture(val why: String) : Exception(why)

/**
 * The picture of [frame] over [patch]. Until 2026-12-04 a tile that failed was dropped without a word and a
 * picture with none came back as nothing: the page then showed an empty square and, under it, at most "couldn't
 * be had" (Jim, on the desktop: "absolutely nothin visible"). Now every failure keeps its reason: all tiles
 * failed throws [NoPicture] with it, some failed says how many and why ([Picture.missing]).
 */
internal suspend fun picture(host: WeatherHost, frame: RadarFrame, patch: Patch): Picture {
    val t = patch.tilePx; val n = patch.px
    val bitmaps = ArrayList<ImageBitmap?>()
    val pixels = IntArray(n * n)
    var got = 0; var wanted = 0
    var why: String? = null
    val buf = IntArray(t * t)
    for (ty in 0 until patch.tiles) for (tx in 0 until patch.tiles) {
        // above or below the map's edge there is no tile to ask for
        if (patch.y0 + ty !in 0 until (1 shl patch.z)) { bitmaps += null; continue }
        wanted++
        val bytes = try {
            tile(tileUrl(frame.tiles, patch.z, patch.x0 + tx, patch.y0 + ty))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            why = OpenMeteo.whyFailed(e); null
        }
        val img = bytes?.let { b -> withContext(Dispatchers.Default) { host.decodeImage(b) } }
        if (bytes != null && (img == null || img.width <= 0 || img.height <= 0)) why = "the service sent something that is not a picture"
        val ok = img?.takeIf { it.width > 0 && it.height > 0 }
        bitmaps += ok
        if (ok != null) {
            // A tile of another size than asked for (the service's larger ones) is drawn to fit and read by its nearest
            // pixels, as the phone's map does (MapScreen `mosaic`); it used to be dropped here without a word.
            withContext(Dispatchers.Default) {
                val w = ok.width; val h = ok.height
                if (w == t && h == t) ok.readPixels(buf, 0, 0, t, t)
                else {
                    val src = IntArray(w * h)
                    ok.readPixels(src, 0, 0, w, h)
                    for (y in 0 until t) for (x in 0 until t) buf[y * t + x] = src[(y * h / t) * w + x * w / t]
                }
            }
            for (y in 0 until t) System.arraycopy(buf, y * t, pixels, (ty * t + y) * n + tx * t, t)
            got++
        }
    }
    if (got == 0) throw NoPicture(why ?: "there is no radar tile for this spot")
    return Picture(frame, bitmaps, pixels, n, wanted - got, why)
}

/** The frame list, asked once per few minutes per session (shared by every radar view). */
private var framesKept: Pair<Long, List<RadarFrame>>? = null

/** Everything kept of the radar let go (a test starts each look with nothing kept). */
internal fun forgetRadar() { synchronized(tileBytes) { tileBytes.clear() }; framesKept = null }

private suspend fun frames(): List<RadarFrame> {
    framesKept?.let { (at, fs) -> if (System.currentTimeMillis() - at < 5 * 60_000L && fs.isNotEmpty()) return fs }
    val fs = withContext(Dispatchers.IO) { parseRadar(OpenMeteo.get(RADAR_INDEX)) }.filter { !it.forecast }
    framesKept = System.currentTimeMillis() to fs
    return fs
}

/**
 * The radar round [place]: the picture, its time and a slider through the
 * last two hours, what the pixels say, and where it comes from. [others] are
 * marked if they fall in view.
 */
@Composable
internal fun RadarView(store: Store, place: Place, others: List<Place>, zone: ZoneId?, onMap: (() -> Unit)? = null) {
    val host = LocalHost.current
    val scheme = MaterialTheme.colorScheme
    val patch = remember(place.lat, place.lon) { Patch.around(place.lat, place.lon, RADAR_MAX_ZOOM) }
    var list by remember { mutableStateOf<List<RadarFrame>>(emptyList()) }
    var index by remember(place.key) { mutableIntStateOf(-1) }
    var shown by remember(place.key) { mutableStateOf<Picture?>(null) }
    var older by remember(place.key) { mutableStateOf<Picture?>(null) }
    // why there is no frame list, and why the picture asked for last couldn't be had: two requests, two reasons
    var problem by remember { mutableStateOf<String?>(null) }
    var noPicture by remember(place.key) { mutableStateOf<String?>(null) }
    var playing by remember { mutableStateOf(false) }
    var asked by remember { mutableIntStateOf(0) }

    LaunchedEffect(asked) {
        while (true) {
            try {
                val fs = frames()
                if (fs.map { it.time } != list.map { it.time }) {
                    val atNewest = index < 0 || index == list.lastIndex
                    list = fs
                    if (atNewest || index >= fs.size) index = fs.lastIndex
                }
                problem = if (fs.isEmpty()) "The radar service listed no pictures." else null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                problem = "The radar's list of pictures couldn't be had: " + OpenMeteo.whyFailed(e) + "."
            }
            delay(5 * 60_000L)
        }
    }
    val frame = list.getOrNull(index)
    LaunchedEffect(frame?.time, place.key, asked) {
        val f = frame ?: return@LaunchedEffect
        try {
            shown = picture(host, f, patch)
            noPicture = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            noPicture = "The radar picture of ${clockOfFrame(f, zone, host.is24Hour)} couldn't be had: " + ((e as? NoPicture)?.why ?: OpenMeteo.whyFailed(e)) + "."
        }
    }
    // The motion: the newest picture against one about half an hour before it.
    LaunchedEffect(list.lastOrNull()?.time, place.key) {
        val newest = list.lastOrNull() ?: return@LaunchedEffect
        val before = list.lastOrNull { newest.time - it.time >= 25 * 60 } ?: return@LaunchedEffect
        // (an extra: without it there is no motion to say, and nothing is said of it)
        older = try { picture(host, before, patch) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
    }
    LaunchedEffect(playing, list.size) {
        while (playing && list.size > 1) {
            delay(if (index >= list.lastIndex) 1400L else 600L)
            index = (index + 1) % list.size
        }
    }
    val pic = shown?.takeIf { it.frame.time == frame?.time } ?: shown
    val read: RadarRead? = remember(pic, place.key) { pic?.let { readRadar(it.pixels, it.n, patch, place.lat, place.lon) } }
    val newestPic = shown?.takeIf { it.frame.time == list.lastOrNull()?.time }
    val motion = remember(newestPic, older) {
        val a = older; val b = newestPic
        if (a == null || b == null || a.n != b.n) null else {
            val n = a.n
            val m = motionBetween(FloatArray(n * n) { if (a.pixels[it] ushr 24 >= 40) 1f else 0f }, FloatArray(n * n) { if (b.pixels[it] ushr 24 >= 40) 1f else 0f }, n, n)
            m?.let { it to motionSpeed(it.dx.toFloat(), it.dy.toFloat(), (b.frame.time - a.frame.time) / 60f, patch.metresPerPixel(place.lat)) }
        }
    }

    val tm = rememberTextMeasurer()
    val colors = graphColors()
    // what stands in the picture's own place while there is none: why not, or that it is on its way
    val failed = problem ?: noPicture
    Column(Modifier.fillMaxWidth()) {
        // The picture, square, the place at its middle. No wider than 520 dp: the limit stands BEFORE the fill (after
        // it, it limited nothing: in a wide window on the desktop the square was as wide as the window and so as
        // high, taller than the window, and every word under it — also why there was no picture — was out of sight).
        Box(Modifier.widthIn(max = 520.dp).fillMaxWidth().aspectRatio(1f).padding(horizontal = 8.dp)) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(scheme.surfaceVariant.copy(alpha = 0.35f))
            val mpp = patch.metresPerPixel(place.lat)
            val halfPx = (RADAR_KM * 1000.0 / mpp).toFloat()           // patch pixels from the middle to the edge
            val scale = size.width / (2f * halfPx)
            val px = ((tileX(place.lon, patch.z) - patch.x0) * patch.tilePx).toFloat()
            val py = ((tileY(place.lat, patch.z) - patch.y0) * patch.tilePx).toFloat()
            fun toScreen(x: Float, y: Float) = Offset((x - px) * scale + size.width / 2f, (y - py) * scale + size.height / 2f)
            clipRect {
                pic?.let { p ->
                    for (ty in 0 until patch.tiles) for (tx in 0 until patch.tiles) {
                        val img = p.tiles[ty * patch.tiles + tx] ?: continue
                        val o = toScreen((tx * patch.tilePx).toFloat(), (ty * patch.tilePx).toFloat())
                        val s = (patch.tilePx * scale).roundToInt() + 1
                        drawImage(img, dstOffset = IntOffset(o.x.roundToInt(), o.y.roundToInt()), dstSize = IntSize(s, s))
                    }
                }
                // Rings at 25, 50 and 100 km, named.
                val small = TextStyle(fontSize = 10.sp, color = colors.muted)
                for (km in listOf(25, 50, 100)) {
                    val r = (km * 1000.0 / mpp).toFloat() * scale
                    drawCircle(colors.muted.copy(alpha = 0.5f), r, center, style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))))
                    val l = tm.measure("$km km", small)
                    drawText(l, topLeft = Offset(center.x + 3.dp.toPx(), center.y - r - l.size.height))
                }
                // The other places in view.
                for (o in others) {
                    if (o.key == place.key) continue
                    val q = toScreen(((tileX(o.lon, patch.z) - patch.x0) * patch.tilePx).toFloat(), ((tileY(o.lat, patch.z) - patch.y0) * patch.tilePx).toFloat())
                    if (q.x !in 0f..size.width || q.y !in 0f..size.height) continue
                    drawCircle(colors.text, 3.dp.toPx(), q)
                    val l = tm.measure(o.name, TextStyle(fontSize = 11.sp, color = colors.text), maxLines = 1)
                    drawText(l, topLeft = Offset((q.x + 5.dp.toPx()).coerceAtMost(size.width - l.size.width).coerceAtLeast(0f), q.y - l.size.height / 2))
                }
                // The place, a cross at the middle; north is up.
                val c = center; val arm = 7.dp.toPx()
                drawLine(scheme.primary, Offset(c.x - arm, c.y), Offset(c.x + arm, c.y), 2.dp.toPx())
                drawLine(scheme.primary, Offset(c.x, c.y - arm), Offset(c.x, c.y + arm), 2.dp.toPx())
                val n = tm.measure("N ↑", TextStyle(fontSize = 11.sp, color = colors.muted))
                drawText(n, topLeft = Offset(size.width - n.size.width - 4.dp.toPx(), 4.dp.toPx()))
            }
        }
        // NEVER AN EMPTY SQUARE WITHOUT A WORD (Jim, 2026-12-04): no picture says why, in the picture's place, with
        // the way to ask again; on its way says so; and a picture with no rain on it says that this is the answer.
        if (pic == null) Column(
            Modifier.align(Alignment.Center).padding(horizontal = 24.dp).clip(RoundedCornerShape(12.dp)).background(scheme.surface.copy(alpha = 0.92f)).padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (failed == null) Text("Getting the radar…", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            else {
                SelectionContainer { Text(failed, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurface, textAlign = TextAlign.Center) }
                Text("Nothing is drawn: that is no picture, not a dry sky.", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center)
                FilledTonalButton(onClick = { asked++ }) { EuLabel("Try again") }
            }
        } else if (read?.nearestKm?.isNaN() == true && pic.missing == 0) Text(
            "No rain on the radar within $RADAR_KM km",
            Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp).clip(RoundedCornerShape(8.dp)).background(scheme.surface.copy(alpha = 0.85f)).padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
        )
        }
        // The time, and a slider through the last two hours.
        fun clockOf(seconds: Long): String = Instant.ofEpochSecond(seconds).atZone(zone ?: ZoneId.systemDefault()).let { clockText(it.hour, it.minute, host.is24Hour) }
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(if (playing) Glyph.PAUSE else Glyph.PLAY, if (playing) "Pause" else "Play the last two hours", onClick = { playing = !playing }, enabled = list.size > 1, tint = scheme.primary)
            Slider(
                value = index.coerceAtLeast(0).toFloat(), onValueChange = { playing = false; index = it.roundToInt() },
                valueRange = 0f..(list.size - 1).coerceAtLeast(1).toFloat(), enabled = list.size > 1, modifier = Modifier.weight(1f),
            )
            if (list.isNotEmpty() && index != list.lastIndex) Pill("Now", onClick = { playing = false; index = list.lastIndex }, glyph = Glyph.NOW, modifier = Modifier.padding(start = 6.dp, end = 4.dp))
        }
        SelectionContainer {
            Column(Modifier.padding(horizontal = 8.dp)) {
                if (frame != null) {
                    val ago = ((System.currentTimeMillis() / 1000 - frame.time) / 60).toInt()
                    Text("Radar at ${clockOf(frame.time)}" + if (ago <= 0) "" else com.eumeter.look.EuClock.ago(" · measured $ago min ago"), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                read?.let { r -> Text(radarWords(r, store), style = MaterialTheme.typography.bodyMedium) }
                // part of the picture missing: said with its count and reason, since blank there is not dry
                pic?.takeIf { it.missing > 0 }?.let { p ->
                    Text("${p.missing} of the picture's ${p.tiles.size} tiles couldn't be had" + (p.why?.let { " ($it)" } ?: "") + ": that part is blank, not dry.", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
                motion?.let { (m, sp) ->
                    Text(
                        if (m.dx == 0 && m.dy == 0) "The rain hasn't measurably moved over the last ${((newestPic!!.frame.time - older!!.frame.time) / 60)} minutes."
                        else "Over the last ${((newestPic!!.frame.time - older!!.frame.time) / 60)} minutes the rain moved towards the ${bearingWord(sp.second)} at about ${store.units.wind(sp.first)} " +
                            "(the one shift that best lays the older picture on the newer, over the whole picture — a ruler, not a forecast).",
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                    )
                }
                // with a picture shown (an earlier one), why the one asked for is not; without one it stands in the picture's place
                if (pic != null) failed?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant) }
                Text(
                    "Measured, not forecast: what national weather radars saw falling, every ten minutes over the last two hours. " +
                        "Empty is not always dry — radar overshoots low drizzle, is blocked by mountains and does not reach much of the sea and many countries. " +
                        "No map under it here: the rings are distances from ${place.name}.",
                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant.copy(alpha = 0.8f),
                )
            }
        }
        if (onMap != null) com.eumeter.look.EuNavRow("Open the map", onClick = onMap, modifier = Modifier.padding(horizontal = 8.dp), about = "Pan anywhere: radar, the next hour, satellite")
        Fold("Source", "RainViewer radar · zoom ${patch.z} · 9 tiles a picture", key = "radar-source-${place.key}", boxed = false) {
            Facts(
                listOf(
                    "Radar" to "RainViewer (rainviewer.com): a composite of the public weather radars of national services, redrawn as one layer. It shows reflectivity — how strongly rain, snow or hail returned the beam — coloured by intensity.",
                    "This picture" to "The 3 × 3 tiles at zoom ${patch.z} round ${place.name} (tiles ${patch.x0}–${patch.x0 + 2} across, ${patch.y0}–${patch.y0 + 2} down), cut to $RADAR_KM km either side; about ${(patch.metresPerPixel(place.lat) / 1000 * 10).roundToInt() / 10.0} km a pixel here.",
                    "Read from it" to "An echo is a pixel the service drew (opacity over 15%). The share within 25 and 50 km counts those pixels inside each ring; the nearest is the closest such pixel to the middle.",
                    "What leaves this ${host.device}" to "The tiles' addresses: the zoom and two tile numbers, each tile about 200 km across — no finer position than that.",
                    "Requests" to "$RADAR_INDEX\n${frame?.let { tileUrl(it.tiles, patch.z, patch.x0 + 1, patch.y0 + 1) } ?: ""}",
                ),
            )
        }
    }
}

/** A frame's time as the page says times, in the place's zone. */
private fun clockOfFrame(f: RadarFrame, zone: ZoneId?, h24: Boolean): String =
    Instant.ofEpochSecond(f.time).atZone(zone ?: ZoneId.systemDefault()).let { clockText(it.hour, it.minute, h24) }

/** What the pixels say, in words: "Rain over 12% of the ground within 25 km; the nearest 8 km west." */
private fun radarWords(r: RadarRead, store: Store): String = when {
    r.nearestKm.isNaN() -> "No echo within $RADAR_KM km."
    r.within25 > 0f -> "Echoes over ${pct(r.within25)} of the ground within 25 km, ${pct(r.within50)} within 50 km" + if (r.nearestKm < 2f) " — over the place itself." else "; the nearest ${r.nearestKm.roundToInt()} km ${bearingWord(r.nearestBearing)}."
    else -> "Nothing within 25 km" + (if (r.within50 > 0f) "; echoes over ${pct(r.within50)} of the ground within 50 km" else "") + "; the nearest ${r.nearestKm.roundToInt()} km ${bearingWord(r.nearestBearing)}."
}

private fun pct(v: Float): String = if (v > 0f && v < 0.01f) "under 1%" else "${(v * 100).roundToInt()}%"

/**
 * RADAR, ITS OWN PAGE where there is no map (the desktop): any saved place
 * a tap away, any town by name, and the radar round it.
 */
@Composable
internal fun RadarPage(store: Store, start: Place?, zoneOf: (Place) -> ZoneId?) {
    var place by remember { mutableStateOf(start) }
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Place>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun search() {
        val q = query.trim()
        if (q.length < 2 || searching) return
        searching = true; note = null
        scope.launch {
            try {
                val json = withContext(Dispatchers.IO) { OpenMeteo.get(OpenMeteo.searchUrl(q, Locale.getDefault().language.ifBlank { "en" })) }
                found = withContext(Dispatchers.Default) { OpenMeteo.parsePlaces(json) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                found = null; note = "The search couldn't be reached."
            } finally {
                searching = false
            }
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp)) {
        ChipRow {
            for (p in store.places) FilterChip(selected = place?.key == p.key, onClick = { place = p; found = null }, label = { EuLabel(p.name, Modifier.widthIn(max = 180.dp)) })
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            com.eumeter.look.EuOutlinedTextField(
                query, { query = it }, Modifier.weight(1f), singleLine = true, label = { EuLabel("Any town or city") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { search() }),
            )
            TextButton(onClick = { search() }, enabled = query.trim().length >= 2 && !searching) { EuLabel(if (searching) "Searching…" else "Search") }
        }
        found?.let { list ->
            if (list.isEmpty()) Note("No place by that name.")
            for (p in list) Column(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 8.dp, vertical = 2.dp)
                    .clickable { place = p; found = null; query = "" },
            ) {
                Text(p.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (p.detail.isNotBlank()) Text(p.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        note?.let { Note(it) }
        val p = place
        if (p == null) Note("Choose a place, or find any town by name.")
        else {
            Text(p.name + if (p.detail.isNotBlank()) " · ${p.detail}" else "", Modifier.padding(horizontal = 8.dp, vertical = 6.dp), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            androidx.compose.runtime.key(p.key) { RadarView(store, p, store.places, zoneOf(p)) }
            if (store.places.none { it.key == p.key }) TextButton(onClick = { store.add(p) }, modifier = Modifier.padding(start = 4.dp)) { EuLabel("Save ${p.name} as a place") }
        }
    }
}
