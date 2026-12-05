package com.eumeter.euweather

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import com.eumeter.euweather.core.Air
import com.eumeter.euweather.core.Day
import com.eumeter.euweather.core.Forecast
import com.eumeter.euweather.core.Hourly
import com.eumeter.euweather.core.Line
import com.eumeter.euweather.core.Model
import com.eumeter.euweather.core.ModelRun
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.RainUnit
import com.eumeter.euweather.core.TempUnit
import com.eumeter.euweather.core.Units
import com.eumeter.euweather.core.WindUnit
import com.eumeter.euweather.desktop.DeskBack
import com.eumeter.euweather.desktop.DeskEnv
import com.eumeter.euweather.desktop.DeskHost
import org.junit.Test
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.sin

/**
 * A LOOK at a place's page as a person on a NARROW PHONE WITH LARGE TEXT
 * sees it — 360 dp wide, font scale 1.3 — after the usability pass of
 * 2026-11-22: the day in one line, the hours' strip, the figures of now,
 * "Compare models" off and on, an hour looked at. Rendered with the
 * desktop's Compose into euweather/build/preview/place-*.png. A made-up
 * forecast and a throwaway store in a temporary folder: nothing is read
 * from anyone's record and nothing is fetched (the page draws what it is
 * handed; its loader is not run, its folds stay closed).
 *
 *   :euweather-desktop:test --tests com.eumeter.euweather.PlacePagePreview
 */
class PlacePagePreview {
    // The family's grounds follow the hour and the season (eu-look EuTide), so a picture made in the evening is a
    // shade darker all over than one made at noon (up to 3 in 255: the "one shade darker" of 2026-11-22). Pictures
    // that are compared with earlier ones are made on the plain palette.
    private var tide = true
    @org.junit.Before fun plainGrounds() { tide = com.eumeter.look.EuTide.enabled; com.eumeter.look.EuTide.enabled = false }
    @org.junit.After fun groundsBack() { com.eumeter.look.EuTide.enabled = tide }

    private val zone = ZoneId.of("UTC")
    private val t0 = LocalDateTime.of(2026, 11, 22, 0, 0)
    private val place = Place("Saint-Rémy-de-Provence", "Bouches-du-Rhône, France", 43.79, 4.83)

    /** [snowy]: the second day's wet hours fall as snow (code 73, 1.0 cm an hour = all of their 1.4 mm), the first day's as rain and snow. */
    private fun forecast(snowy: Boolean = false): Forecast {
        val n = 8 * 24
        fun wave(i: Int) = (7 + 6 * sin(2 * PI * ((i % 24) - 9) / 24.0) - i / 60.0).toFloat()
        val h = Hourly(
            time = List(n) { t0.plusHours(it.toLong()) },
            temp = FloatArray(n) { wave(it) }, feels = FloatArray(n) { wave(it) - 2.5f },
            rain = FloatArray(n) { if (it in 14..19 || it in 60..70) 1.4f else 0f },
            rainChance = FloatArray(n) { if (it in 12..21 || it in 58..72) 85f else if (it % 7 == 0) 15f else 0f },
            code = IntArray(n) { if (it in 14..19 || it in 60..70) 61 else if (it % 5 == 0) 3 else 1 },
            wind = FloatArray(n) { 22f + it % 9 }, gusts = FloatArray(n) { 48f }, windDir = FloatArray(n) { 315f },
            cloud = FloatArray(n) { 100f }, pressure = FloatArray(n) { 1023.6f }, humidity = FloatArray(n) { 100f },
            dew = FloatArray(n) { -10.4f }, uv = FloatArray(n) { if (it % 24 in 9..15) 10.6f else 0f }, isDay = BooleanArray(n) { it % 24 in 8..16 },
            snow = FloatArray(n) { if (!snowy) Float.NaN else if (it in 60..70) 1.0f else if (it in 14..19) 0.5f else 0f },
        )
        if (snowy) for (i in 60..70) h.code[i] = 73
        val days = List(8) { d ->
            Day(t0.toLocalDate().plusDays(d.toLong()), if (d == 0 || d == 2) 61 else 3, 13f - d, -12f + d, if (d == 0 || d == 2) 12.4f else 0f, if (d == 0 || d == 2) 100f else 15f,
                t0.plusDays(d.toLong()).withHour(7).withMinute(41), t0.plusDays(d.toLong()).withHour(16).withMinute(12), 48f,
                snow = if (!snowy) Float.NaN else if (d == 2) 8.6f else if (d == 0) 3.0f else 0f)
        }
        return Forecast(zone, h, days, 0L)
    }

    @Test fun render() {
        val dir = File("../euweather/build/preview").apply { mkdirs() }
        val f = forecast()
        val now = t0.plusHours(10).plusMinutes(30).atZone(zone).toInstant().toEpochMilli()
        val n = f.hourly.size
        // plain (as first opened) · every line and the models on · an hour looked at, in the widest units
        for (shot in listOf("plain", "full", "hour", "snow")) {
            val home = kotlin.io.path.createTempDirectory("euweather-place").toFile()
            val store = Store(DeskEnv(home), java.util.Locale.GERMANY)
            val st = PlaceState().apply { forecast = if (shot == "snow") forecast(snowy = true) else f }
            // snow: the second day opened and an hour of its snow looked at
            if (shot == "snow") { st.cursor = 64; st.openDays = setOf(t0.toLocalDate().plusDays(2)) }
            if (shot != "plain" && shot != "snow") {
                for (l in Line.entries) if (l != Line.SPREAD) store.setLine(l, true)
                st.runs = Model.entries.mapIndexed { k, m -> ModelRun(m, FloatArray(n) { f.hourly.temp[it] + k - 2 }, FloatArray(n) { f.hourly.rain[it] * (1 + k / 3f) }) }
                st.air = Air(FloatArray(n) { 105f }, FloatArray(n) { 30f }, FloatArray(n) { 40f }, FloatArray(n) { 20f }, FloatArray(n) { 60f })
                st.extraProblems = mapOf(Line.SPREAD.key to "The likely range couldn't be shown: no connection.")
            }
            if (shot == "hour") { st.cursor = 39; st.openDays = setOf(t0.toLocalDate().plusDays(1)); store.useUnits(Units(TempUnit.F, WindUnit.KMH, RainUnit.IN)); store.useClock(ClockMode.H12) }
            val host = DeskHost(DeskBack(), store)
            val scene = ImageComposeScene(width = 2 * 360, height = 2 * 2600, density = Density(2f, 1.3f)) {
                CompositionLocalProvider(LocalDark provides true, LocalHost provides host) {
                    com.eumeter.look.EuFamily(true) {
                        androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            PlacePagePreview(place, st.forecast!!, now, store, st)
                        }
                    }
                }
            }
            var t = 0L
            repeat(12) { scene.render(t); t += 50_000_000L }
            File(dir, "place-$shot.png").writeBytes(scene.render(t).encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes)
            scene.close()
            home.deleteRecursively()
        }
    }

    /**
     * QUICK SEARCH (2026-11-26): the bar of a place looked at, not saved, and the search with the places looked
     * at lately — as the first page shows it where there is no "Here". Into place-find.png.
     */
    @Test fun find() {
        val dir = File("../euweather/build/preview").apply { mkdirs() }
        val home = kotlin.io.path.createTempDirectory("euweather-place").toFile()
        val store = Store(DeskEnv(home), java.util.Locale.GERMANY)
        store.add(Place("Lyon", "Auvergne-Rhône-Alpes, France", 45.76, 4.84))
        store.noteFound(place); store.noteFound(Place("Lyon", "Auvergne-Rhône-Alpes, France", 45.76, 4.84)); store.noteFound(Place("Tromsø", "Troms, Norway", 69.65, 18.96))
        val host = DeskHost(DeskBack(), store)
        val scene = ImageComposeScene(width = 2 * 360, height = 2 * 640, density = Density(2f, 1.3f)) {
            CompositionLocalProvider(LocalDark provides true, LocalHost provides host) {
                com.eumeter.look.EuFamily(true) {
                    androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        androidx.compose.foundation.layout.Column {
                            PeekBar(place, "Not saved · Bouches-du-Rhône, France · Updated 14:05", onBack = {}, onSave = {}, onSearch = {}, gear = { IconBtn(com.eumeter.euweather.core.Glyph.GEAR, "Settings", onClick = {}) })
                            QuickSearch(store, FindState(), onPick = {}, offerLocation = true)
                        }
                    }
                }
            }
        }
        var t = 0L
        repeat(8) { scene.render(t); t += 50_000_000L }
        File(dir, "place-find.png").writeBytes(scene.render(t).encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes)
        scene.close()
        home.deleteRecursively()
    }

    /**
     * The page AS TILES (2026-11-22): being arranged on a phone (the tiles by name on eumeter's edit grid, one
     * taken off and listed to put back), and an arrangement of the person's own on a wide window — the days
     * beside the graph. Into place-arrange.png and place-wide.png.
     */
    @Test fun arranged() {
        val dir = File("../euweather/build/preview").apply { mkdirs() }
        val f = forecast()
        val now = t0.plusHours(10).plusMinutes(30).atZone(zone).toInstant().toEpochMilli()
        // "arrange": the tiles by name (no forecast yet); "arranging": the page itself being arranged, every tile at
        // its own size and place (2026-11-23), the lines given a row more — their chips on two lines
        for (shot in listOf("arrange", "arranging", "taller", "wide")) {
            val home = kotlin.io.path.createTempDirectory("euweather-place").toFile()
            val store = Store(DeskEnv(home), java.util.Locale.GERMANY)
            val st = PlaceState().apply { forecast = f }
            val A = com.eumeter.euweather.core.Arrangement
            if (shot == "arrange") store.arrange(A.removed(store.arrangement, "nearby"))
            else if (shot == "arranging") {}
            else if (shot == "taller") store.arrange(A.resized(store.arrangement, "lines", 8, com.eumeter.euweather.core.PageTile.LINES.rows + 1, 336f))
            else {
                var c = A.resized(store.arrangement, "graph", 5, 5, 976f)
                c = A.resized(c, "days", 3, 4, 976f)
                store.arrange(A.moved(c, "days", 5, c.getValue("graph").row))
            }
            val host = DeskHost(DeskBack(), store)
            val (w, h) = when (shot) { "arrange" -> 360 to 1900; "arranging", "taller" -> 360 to 2600; else -> 1000 to 1500 }
            val scene = ImageComposeScene(width = 2 * w, height = 2 * h, density = Density(2f, if (shot == "wide") 1f else 1.3f)) {
                CompositionLocalProvider(LocalDark provides true, LocalHost provides host) {
                    com.eumeter.look.EuFamily(true) {
                        androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            if (shot == "arrange") ArrangePage(store, place, com.eumeter.ui.grid.GridUndoState(), onDone = {})
                            else PlacePagePreview(place, f, now, store, st, arranging = shot == "arranging")
                        }
                    }
                }
            }
            var t = 0L
            repeat(12) { scene.render(t); t += 50_000_000L }
            File(dir, "place-$shot.png").writeBytes(scene.render(t).encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes)
            scene.close()
            home.deleteRecursively()
        }
    }

    /**
     * EVERY TILE ITS OWN PLACE (2026-12-03): the page's own graph big at the top, then the now of two other saved
     * places side by side and a third's days — on a wide window and on a narrow phone (the side-by-side tiles one
     * under another there); and the same being arranged, the tiles named with their places. Into
     * place-mixed-wide.png, place-mixed-phone.png, place-mixed-arranging.png.
     */
    @Test fun mixed() {
        val dir = File("../euweather/build/preview").apply { mkdirs() }
        val f = forecast()
        val now = t0.plusHours(10).plusMinutes(30).atZone(zone).toInstant().toEpochMilli()
        val lyon = Place("Lyon", "France", 45.76, 4.84)
        val oslo = Place("Oslo", "Norway", 59.91, 10.75)
        for (shot in listOf("wide", "phone", "arranging")) {
            val home = kotlin.io.path.createTempDirectory("euweather-place").toFile()
            val store = Store(DeskEnv(home), java.util.Locale.GERMANY)
            store.add(place); store.add(lyon); store.add(oslo)
            val A = com.eumeter.euweather.core.Arrangement
            var c = mapOf("graph" to com.eumeter.ui.filesmanager.FolderLayout.Cell(0, 0, 8, 7))
            c = A.added(c, A.keyOf(com.eumeter.euweather.core.PageTile.HEAD, lyon.page)); c = A.added(c, A.keyOf(com.eumeter.euweather.core.PageTile.HEAD, oslo.page))
            c = A.resized(c, A.keyOf(com.eumeter.euweather.core.PageTile.HEAD, lyon.page), 4, com.eumeter.euweather.core.PageTile.HEAD.rows, 976f)
            c = A.resized(c, A.keyOf(com.eumeter.euweather.core.PageTile.HEAD, oslo.page), 4, com.eumeter.euweather.core.PageTile.HEAD.rows, 976f)
            c = A.moved(c, A.keyOf(com.eumeter.euweather.core.PageTile.HEAD, oslo.page), 4, c.getValue(A.keyOf(com.eumeter.euweather.core.PageTile.HEAD, lyon.page)).row)
            c = A.added(c, A.keyOf(com.eumeter.euweather.core.PageTile.DAYS, oslo.page))
            store.arrange(c)
            // the other places' forecasts, made from the same one shifted (nothing fetched)
            fun shifted(by: Float) = forecast().let { g -> for (i in 0 until g.hourly.size) g.hourly.temp[i] += by; g }
            val others = mapOf(lyon.page to PlaceState().apply { forecast = shifted(4f) }, oslo.page to PlaceState().apply { forecast = shifted(-9f) })
            val st = PlaceState().apply { forecast = f }
            val host = DeskHost(DeskBack(), store)
            val (w, h) = when (shot) { "wide" -> 1000 to 1500; else -> 360 to 2200 }
            val scene = ImageComposeScene(width = 2 * w, height = 2 * h, density = Density(2f, if (shot == "wide") 1f else 1.3f)) {
                CompositionLocalProvider(LocalDark provides true, LocalHost provides host) {
                    com.eumeter.look.EuFamily(true) {
                        androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            PlacePagePreview(place, f, now, store, st, arranging = shot == "arranging", others = others)
                        }
                    }
                }
            }
            var t = 0L
            repeat(12) { scene.render(t); t += 50_000_000L }
            File(dir, "place-mixed-$shot.png").writeBytes(scene.render(t).encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes)
            scene.close()
            home.deleteRecursively()
        }
    }
}
