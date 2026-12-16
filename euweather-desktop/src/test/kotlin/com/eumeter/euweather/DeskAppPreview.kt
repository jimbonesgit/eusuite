package com.eumeter.euweather

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import com.eumeter.euweather.core.OpenMeteo
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.desktop.DeskBack
import com.eumeter.euweather.desktop.DeskEnv
import com.eumeter.euweather.desktop.DeskHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A LOOK at the WHOLE APP as the desktop's window draws it (the very `App`
 * of Main.kt, under the desktop's host), at the window's first size and
 * maximised on a large screen: the page it opens on, and Explore's radar —
 * with its tiles, with the service out of reach, and with pictures that
 * cannot be had. Into euweather/build/preview/desk-*.png.
 *
 * NOTHING IS ASKED OF ANY SERVICE: every request is answered here
 * ([OpenMeteo.standIn]) from the captured answers in src/test/resources/live
 * and from radar tiles painted in the test; what has no stand-in fails as
 * "no connection". A throwaway store in a temporary folder.
 *
 *   :euweather-desktop:test --tests com.eumeter.euweather.DeskAppPreview
 */
class DeskAppPreview {
    private var tide = true
    @org.junit.Before fun plainGrounds() { tide = com.eumeter.look.EuTide.enabled; com.eumeter.look.EuTide.enabled = false }
    @org.junit.After fun back() { com.eumeter.look.EuTide.enabled = tide; OpenMeteo.standIn = null; forgetRadar() }

    private val berlin = Place("Berlin", "Germany", 52.52, 13.41)
    private val lyon = Place("Lyon", "Auvergne-Rhône-Alpes, France", 45.76, 4.84)

    private fun live(name: String) = javaClass.getResource("/live/$name")!!.readBytes()

    /** A radar tile as the service draws one: clear, with a band of rain across it. */
    private fun rainTile(): ByteArray {
        val s = org.jetbrains.skia.Surface.makeRasterN32Premul(256, 256)
        val paint = org.jetbrains.skia.Paint().apply { color = 0xE02A7BFF.toInt() }
        s.canvas.drawRect(org.jetbrains.skia.Rect.makeXYWH(0f, 96f, 256f, 48f), paint)
        paint.color = 0xF0FFD23A.toInt()
        s.canvas.drawCircle(128f, 120f, 18f, paint)
        return s.makeImageSnapshot().encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes
    }

    /** The services, stood in for: [radar] "ok" (index and tiles), "down" (nothing of it answers), "tiles" (the index, no picture). */
    private fun standIn(radar: String, asked: MutableList<String>) {
        val tile = rainTile()
        OpenMeteo.standIn = { url ->
            synchronized(asked) { asked += url }
            when {
                "rainviewer.com/public/weather-maps.json" in url -> if (radar == "down") throw java.net.UnknownHostException("api.rainviewer.com") else live("rv.json")
                "tilecache.rainviewer.com" in url -> if (radar == "ok") tile else throw IllegalStateException("The service answered 403")
                "api.open-meteo.com/v1/forecast" in url && "models=" !in url -> live("one.json")
                else -> throw java.net.UnknownHostException("stood in: nothing answers")
            }
        }
    }

    /** [later]: a page asked for once the window has been open a moment (a family link, a tap on "Radar"), turned to from the page it opened on. */
    private fun shot(name: String, w: Int, h: Int, radar: String, wanted: String?, frames: Int = 60, later: String? = null): Pair<Store, List<String>> {
        val dir = File("../euweather/build/preview").apply { mkdirs() }
        val home = kotlin.io.path.createTempDirectory("euweather-desk").toFile()
        val store = Store(DeskEnv(home), java.util.Locale.GERMANY)
        store.add(berlin); store.add(lyon); store.select(berlin)
        val asked = ArrayList<String>()
        forgetRadar()
        standIn(radar, asked)
        val host = DeskHost(DeskBack(), store)
        val want = androidx.compose.runtime.mutableStateOf(wanted)
        val scene = ImageComposeScene(width = w, height = h, density = Density(1f)) {
            CompositionLocalProvider(LocalDark provides true, LocalHost provides host) {
                com.eumeter.look.EuFamily(true) {
                    androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        App(store, 0, want.value, onWantedTaken = { want.value = null })
                    }
                }
            }
        }
        // the page is turned to, the answers come back off the main thread, then it is drawn
        var t = 0L
        if (later != null) { repeat(10) { scene.render(t); t += 50_000_000L; Thread.sleep(20) }; want.value = later }
        repeat(frames) { scene.render(t); t += 50_000_000L; Thread.sleep(20) }
        File(dir, "desk-$name.png").writeBytes(scene.render(t).encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes)
        scene.close()
        home.deleteRecursively()
        return store to synchronized(asked) { asked.toList() }
    }

    /** The page the window opens on, at its first size. */
    @Test fun opens() { shot("opens", 600, 800, "ok", null) }

    /** The radar's own screen in the window's first size and maximised on a large screen: the picture and its words in view. */
    @Test fun radar() {
        val (_, asked) = shot("radar", 600, 800, "ok", MAP_PAGE)
        assertTrue("the frame list was asked for", asked.any { "weather-maps.json" in it })
        assertTrue("tiles were asked for", asked.any { "tilecache" in it })
        shot("radar-wide", 1920, 1040, "ok", MAP_PAGE)
    }

    /** Explore, turned to from the place the window opened on: the past of places, and no radar is asked for (Jim, 2026-12-16: "the radar is NOT the same as explore"). */
    @Test fun turnsToExplore() {
        val (_, asked) = shot("turned", 600, 800, "ok", null, later = EXPLORE_PAGE)
        assertTrue("Explore asks the archive", asked.any { "archive" in it })
        assertTrue("and never the radar", asked.none { "weather-maps.json" in it || "tilecache" in it })
    }

    /** The radar service out of reach, and its pictures refused: said in the picture's own place, at both sizes. */
    @Test fun radarFails() {
        shot("radar-down", 600, 800, "down", MAP_PAGE)
        shot("radar-down-wide", 1920, 1040, "down", MAP_PAGE)
        shot("radar-no-tiles", 600, 800, "tiles", MAP_PAGE)
    }

    /** The pages in order, on every device: Explore, the places, and only then the ways to a new one (Jim, 2026-11-18, 12-04, 12-16). */
    @Test fun pagesInOrder() {
        assertEquals(listOf(EXPLORE_PAGE, berlin.page, lyon.page, "find", "add"), pageIds(listOf(berlin, lyon)))
        val here = Place("Here", "", 48.1, 11.5, here = true)
        assertEquals(listOf(EXPLORE_PAGE, "here", berlin.page, "add"), pageIds(listOf(here, berlin)))
        for (places in listOf(listOf(berlin), listOf(here), listOf(here, berlin, lyon))) {
            val ids = pageIds(places)
            assertTrue("nothing that looks for a new place stands left of one", minOf(ids.indexOf("find").let { if (it < 0) 99 else it }, ids.indexOf("add")) > places.maxOf { ids.indexOf(it.page) })
            assertTrue("the map is no page", MAP_PAGE !in ids)
        }
    }
}
