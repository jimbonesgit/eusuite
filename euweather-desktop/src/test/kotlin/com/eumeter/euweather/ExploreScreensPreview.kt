package com.eumeter.euweather

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.eumeter.euweather.core.DayTable
import com.eumeter.euweather.core.Exploration
import com.eumeter.euweather.core.HourTable
import com.eumeter.euweather.core.Measure
import com.eumeter.euweather.core.PRESETS
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.desktop.DeskBack
import com.eumeter.euweather.desktop.DeskEnv
import com.eumeter.euweather.desktop.DeskHost
import org.junit.Test
import java.io.File
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * A LOOK at Explore as a person on a NARROW PHONE WITH LARGE TEXT sees it:
 * 360 dp wide, font scale 1.3, every starting question in turn and the
 * chooser open — rendered with the desktop's Compose into
 * euweather/build/preview/explore-*.png. Made-up days, a throwaway store in
 * a temporary folder; nothing is read from anyone's record and nothing is
 * fetched (the data is handed in, so the loader never runs).
 *
 *   :euweather-desktop:test --tests com.eumeter.euweather.ExploreScreensPreview
 */
class ExploreScreensPreview {
    private val berlin = Place("Berlin", "Germany", 52.52, 13.41)
    private val long = Place("Saint-Rémy-de-Provence", "Bouches-du-Rhône, France", 43.79, 4.83)

    private fun days(warm: Float): DayTable {
        val dates = generateSequence(LocalDate.of(1940, 1, 1)) { it.plusDays(1) }.takeWhile { it < LocalDate.of(2026, 11, 15) }.toList()
        val n = dates.size
        fun w(i: Int) = 4 * sin(i / 5.3) + 2.5 * sin(i / 1.7) + 1.5 * sin(i / 0.37)
        val hi = FloatArray(n) { (14 + warm - 10 * cos((dates[it].dayOfYear - 15) / 365.0 * 2 * PI) + w(it) + 0.02 * (dates[it].year - 1940)).toFloat() }
        return DayTable(dates, linkedMapOf(
            Measure.HIGH to hi, Measure.LOW to FloatArray(n) { hi[it] - 8f }, Measure.MEAN to FloatArray(n) { hi[it] - 4f },
            Measure.RAIN to FloatArray(n) { if (it % 3 == 0) (4.5 + 3 * sin(it / 3.1)).toFloat().coerceAtLeast(0f) else 0f },
        ), 52.5, 13.4, 38f)
    }

    private fun hours(): HourTable {
        val start = LocalDate.of(2016, 1, 1).toEpochDay().toInt() * 24
        val end = LocalDate.of(2026, 1, 1).toEpochDay().toInt() * 24
        val hs = IntArray(end - start) { start + it }
        return HourTable(hs, mapOf(Measure.TEMP_H to FloatArray(hs.size) { (10 + 5 * sin(2 * PI * (Math.floorMod(hs[it], 24) - 9) / 24.0) + 6 * sin(it / 900.0)).toFloat() }))
    }

    @Test fun render() {
        val dir = File("../euweather/build/preview").apply { mkdirs() }
        val home = kotlin.io.path.createTempDirectory("euweather-preview").toFile()
        val store = Store(DeskEnv(home))
        val host = DeskHost(DeskBack())
        val loaded = mapOf(
            berlin.key to Loaded(days(0f), listOf(Triple("made up", "https://example.invalid/", 0L)), emptyList(), hours()),
            long.key to Loaded(days(5f), listOf(Triple("made up", "https://example.invalid/", 0L)), emptyList(), null),
        )
        val today = LocalDate.of(2026, 11, 21)
        val shots = PRESETS.map { it.id to it } + listOf("compare" to null)
        for ((name, preset) in shots) {
            val places = if (name == "compare") listOf(berlin, long) else listOf(berlin)
            val q = preset?.query ?: PRESETS.first().query
            store.useExploration(Exploration(places, (preset ?: PRESETS.first()).period(1940, 2025, false), q.copy(highlight = if (name == "year") setOf(2026) else emptySet())))
            val w = 360; val h = 2000
            val main = MainQueue()
            val scene = ImageComposeScene(width = 2 * w, height = 2 * h, density = Density(2f, 1.3f), coroutineContext = main) {
                CompositionLocalProvider(LocalDark provides true, LocalHost provides host) {
                    com.eumeter.look.EuFamily(true) {
                        androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            ExploreScreen(store, listOf(berlin), null, begun = true, onClimate = {}, onModels = {}, preloaded = loaded, today = today, openFolds = name == "warmer")
                        }
                    }
                }
            }
            // A few frames: the answer is worked out off the main thread, then drawn.
            var t = 0L
            repeat(40) { main.turn(); scene.render(t).close(); t += 50_000_000L; Thread.sleep(25) }
            File(dir, "explore-$name.png").writeBytes(scene.render(t).encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes)
            scene.close(); System.gc()   // (its frames lie outside Java's heap)
        }
        // WHERE EXPLORE BEGINS: every saved place, the world, the year's dial, the subjects; a subject; two places; the computer.
        for (p in listOf(berlin, long, Place("Lisbon", "Portugal", 38.72, -9.14), Place("Nairobi", "Kenya", -1.29, 36.82))) store.add(p)
        // GOING DOWN (2026-12-21): a month, a figure's years, a year's days, a year's course, how often, a subject's months, two places, the map's tools.
        val k = berlin.key
        val dives = mapOf(
            "dive-month" to "$k|month:7", "dive-years" to "$k|month:7/years:7:high", "dive-days" to "$k|month:7/years:7:high/days:7:high:2003",
            "dive-course" to "$k|month:7/years:7:high/days:7:high:2003/course:high:2003", "dive-often" to "$k|month:7/years:7:rain/often:7:rain",
            "dive-months" to "$k|months:high", "dive-two" to "$k|month:1", "dive-desk" to "$k|month:7/years:7:rain",
        )
        for ((name, size) in listOf("start" to (360 to 1900), "start-topic" to (360 to 800), "start-two" to (360 to 1200), "start-desk" to (1000 to 1100),
            "dive-month" to (360 to 1500), "dive-years" to (360 to 1700), "dive-days" to (360 to 1700), "dive-course" to (360 to 1700), "dive-often" to (360 to 1700),
            "dive-months" to (360 to 1100), "dive-two" to (360 to 1900), "dive-desk" to (1000 to 1500), "map-tools" to (360 to 700))) {
            val main = MainQueue()
            val scene = ImageComposeScene(width = 2 * size.first, height = 2 * size.second, density = Density(2f, if (name.endsWith("-desk")) 1f else 1.15f), coroutineContext = main) {
                CompositionLocalProvider(LocalDark provides true, LocalHost provides host) { com.eumeter.look.EuFamily(true) {
                    androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        val two = name == "start-two" || name == "dive-two"
                        ExploreStart(store, if (two) listOf(berlin, long) else listOf(berlin), {}, null, "", {}, {}, {}, {}, {}, today, loaded, compare = two, topic = if (name == "start-topic" || name == "dive-months") "warmth" else null,
                            diveAt = dives[name], mapTools = name == "map-tools", mapLayer = if (name == "map-tools") MapLayer.NOW else MapLayer.DAY)
                    }
                } }
            }
            var t = 0L
            repeat(60) { main.turn(); scene.render(t).close(); t += 50_000_000L; Thread.sleep(25) }
            File(dir, "explore-$name.png").writeBytes(scene.render(t).encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes)
            scene.close(); System.gc()   // (its frames lie outside Java's heap)
        }
        // The bar across the top with a long name, at the same size.
        val bar = ImageComposeScene(width = 2 * 360, height = 2 * 200, density = Density(2f, 1.3f)) {
            CompositionLocalProvider(LocalDark provides true, LocalHost provides host) {
                com.eumeter.look.EuFamily(true) {
                    androidx.compose.material3.Surface(color = MaterialTheme.colorScheme.background) { Column {
                        TopBarPreview("Saint-Rémy-de-Provence", "Updated 14:05", 7)
                        TopBarPreview("Map", "Radar anywhere · the next hour · satellite", 7, place = false)
                    } }
                }
            }
        }
        File(dir, "explore-bar.png").writeBytes(bar.render().encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes)
        bar.close()
        home.deleteRecursively()
    }
}
