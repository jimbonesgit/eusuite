package com.eumeter.euweather

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import com.eumeter.euweather.core.DayTable
import com.eumeter.euweather.core.HourTable
import com.eumeter.euweather.core.Measure
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.Window
import com.eumeter.euweather.desktop.DeskBack
import com.eumeter.euweather.desktop.DeskEnv
import com.eumeter.euweather.desktop.DeskHost
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.io.File
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * A LOOK at Explore's visit (shared/Visit.kt) and at the place search with its answers, as drawn by the real
 * screens: a narrow phone with large text and a computer's window, into euweather/build/preview/visit-*.png and
 * search-*.png. Every place and figure is invented (no real town, so nothing invented is said of one); a throwaway
 * store in a temporary folder; the days are handed in, so nothing is read and nothing is fetched.
 *
 *   scripts/gb :euweather-desktop:test --tests com.eumeter.euweather.VisitScreensPreview
 */
class VisitScreensPreview {
    private val town = Place("Harbour", "On the coast, Nowhere", 50.1, -5.2)
    private val hills = Place("Upper valley", "In the hills, Nowhere", 47.2, 9.1)
    private val today = LocalDate.of(2026, 12, 23)

    /** Made-up days 1940 to a week ago: a seasonal swing, showers in runs, more of them in winter; [dry] thins them. */
    private fun days(seed: Int, warm: Float, dry: Float): DayTable {
        val r = Random(seed)
        val dates = generateSequence(LocalDate.of(1940, 1, 1)) { it.plusDays(1) }.takeWhile { it <= today.minusDays(6) }.toList()
        val n = dates.size
        var spell = 0f
        val season = FloatArray(n) { cos((dates[it].dayOfYear - 200) / 365.0 * 2 * PI).toFloat() }
        val hi = FloatArray(n); val rain = FloatArray(n); val sun = FloatArray(n); val wind = FloatArray(n); val snow = FloatArray(n)
        for (i in 0 until n) {
            spell = spell * 0.6f + (r.nextFloat() - 0.5f) * 5f
            val wetness = (0.42f - 0.16f * season[i]) * dry
            val wet = r.nextFloat() < wetness + (if (i > 0 && rain[i - 1] > 0) 0.25f else 0f)
            rain[i] = if (wet) (-6.0 * Math.log(1.0 - r.nextDouble() * 0.98)).toFloat().coerceAtLeast(0.2f) else 0f
            hi[i] = 13f + warm + 7f * season[i] + spell + 0.025f * (dates[i].year - 1980) - (if (wet) 1.5f else 0f)
            sun[i] = ((if (wet) 2.2f else 7.5f) + 3.5f * season[i] + r.nextFloat() * 2f).coerceAtLeast(0f)
            wind[i] = 16f - 4f * season[i] + r.nextFloat() * 14f + (if (wet) 6f else 0f)
            snow[i] = if (wet && hi[i] < 2.5f) rain[i] * 0.7f else 0f
        }
        return DayTable(dates, linkedMapOf(
            Measure.HIGH to hi, Measure.LOW to FloatArray(n) { hi[it] - 6.5f - 1.5f * season[it] }, Measure.MEAN to FloatArray(n) { hi[it] - 3.4f }, Measure.RAIN to rain,
            Measure.SUN to sun, Measure.WIND to wind, Measure.GUST to FloatArray(n) { wind[it] * 1.7f + 4f }, Measure.SNOW to snow, Measure.WET to FloatArray(n) { if (rain[it] > 0) 2f + rain[it] / 3f else 0f },
        ), 50.0, -5.25, 12f)
    }

    private fun hours(): HourTable {
        val r = Random(9)
        val start = LocalDate.of(2016, 1, 1).toEpochDay().toInt() * 24; val end = LocalDate.of(2026, 1, 1).toEpochDay().toInt() * 24
        val hs = IntArray(end - start) { start + it }
        fun k(i: Int) = Math.floorMod(hs[i], 24)
        return HourTable(hs, mapOf(
            Measure.RAIN_H to FloatArray(hs.size) { if (r.nextFloat() < 0.06f + 0.07f * sin(PI * ((k(it) - 9).coerceIn(0, 12)) / 12.0).toFloat()) 0.3f + r.nextFloat() * 2f else 0f },
            Measure.HUMID to FloatArray(hs.size) { (82 - 18 * sin(PI * ((k(it) - 6).coerceIn(0, 14)) / 14.0) + r.nextFloat() * 6).toFloat() },
            Measure.CLOUD to FloatArray(hs.size) { (55 + 20 * sin(it / 37.0) + r.nextFloat() * 10).toFloat().coerceIn(0f, 100f) },
        ))
    }

    /** The last two weeks, made up: wetter than these dates usually are. */
    private fun lately(): DayTable {
        val dates = (15L downTo 0L).map { today.minusDays(it) }
        val r = Random(3)
        return DayTable(dates, linkedMapOf(
            Measure.HIGH to FloatArray(dates.size) { 9.5f + r.nextFloat() * 3f }, Measure.LOW to FloatArray(dates.size) { 4f + r.nextFloat() * 2f },
            Measure.RAIN to FloatArray(dates.size) { if (it % 3 == 2) 0f else 3f + r.nextFloat() * 9f }, Measure.SNOW to FloatArray(dates.size) { 0f }, Measure.WIND to FloatArray(dates.size) { 24f + r.nextFloat() * 20f },
        ))
    }

    private fun shot(name: String, w: Int, h: Int, font: Float, host: DeskHost, content: @androidx.compose.runtime.Composable () -> Unit) {
        val dir = File("../euweather/build/preview").apply { mkdirs() }
        val main = MainQueue()
        val scene = ImageComposeScene(width = 2 * w, height = 2 * h, density = Density(2f, font), coroutineContext = main) {
            CompositionLocalProvider(LocalDark provides true, LocalHost provides host) { com.eumeter.look.EuFamily(true) {
                androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() }
            } }
        }
        var t = 0L
        repeat(70) { main.turn(); scene.render(t).close(); t += 50_000_000L; Thread.sleep(25) }
        File(dir, "$name.png").writeBytes(scene.render(t).encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes)
        scene.close(); System.gc()   // (its frames lie outside Java's heap)
    }

    @Test fun render() {
        com.eumeter.look.EuTide.enabled = false
        val home = kotlin.io.path.createTempDirectory("euweather-visit").toFile()
        val store = Store(DeskEnv(home), java.util.Locale.UK)
        val host = DeskHost(DeskBack(), store)
        for (p in listOf(town, hills)) store.add(p)
        val src = listOf(Triple("made up", "https://example.invalid/", today.minusDays(40).toEpochDay() * 86_400_000L))
        val loaded = mapOf(town.key to Loaded(days(4, 0f, 1f), src, emptyList(), hours()), hills.key to Loaded(days(8, -4f, 0.7f), src, emptyList(), null))
        val pre = VisitPreview(lately(), today.toEpochDay() * 86_400_000L, pickYear = 2014)
        @androidx.compose.runtime.Composable fun start(where: List<Place>, open: Boolean = false, dates: Boolean = false, compare: Boolean = false) =
            ExploreStart(store, where, {}, null, "", {}, {}, {}, {}, {}, today, loaded, openFolds = open, compare = compare, visitPreview = pre, visitDates = dates)

        store.useVisit(Window(7, 12, 7, 26))
        shot("visit-plain", 360, 2100, 1.15f, host) { start(listOf(town)) }
        shot("visit-large", 360, 2600, 1.3f, host) { start(listOf(town), dates = true) }
        shot("visit-open", 360, 5200, 1.15f, host) { start(listOf(town), open = true) }
        shot("visit-desk", 1000, 1900, 1f, host) { start(listOf(town)) }
        shot("visit-two", 360, 2700, 1.15f, host) { start(listOf(town, hills), compare = true) }
        // answers that came without a column: no sunshine and no gusts in the extras, no rain in the last days
        val full = days(4, 0f, 1f)
        val thin = DayTable(full.dates, linkedMapOf(*listOf(Measure.HIGH, Measure.LOW, Measure.RAIN, Measure.MEAN, Measure.WIND, Measure.SNOW, Measure.WET).map { it to full.col(it) }.toTypedArray()), 50.0, -5.25, 12f)
        val l = lately()
        val noRain = DayTable(l.dates, linkedMapOf(Measure.HIGH to l.col(Measure.HIGH), Measure.LOW to l.col(Measure.LOW)))
        val srcX = src + Triple("1996–2025: mean, snow, wet hours, sunshine, wind, gusts", "https://example.invalid/x", src[0].third)
        @androidx.compose.runtime.Composable fun lacking(t: DayTable, lately: DayTable) =
            ExploreStart(store, listOf(town), {}, null, "", {}, {}, {}, {}, {}, today, mapOf(town.key to Loaded(t, srcX, emptyList(), null)), visitPreview = VisitPreview(lately, today.toEpochDay() * 86_400_000L))
        shot("visit-lacking", 360, 1500, 1.15f, host) { lacking(thin, noRain) }
        val noLow = DayTable(full.dates, linkedMapOf(Measure.HIGH to full.col(Measure.HIGH), Measure.RAIN to full.col(Measure.RAIN)), 50.0, -5.25, 12f)
        shot("visit-lacking-base", 360, 700, 1.15f, host) { lacking(noLow, l) }
        store.useVisit(Window(12, 20, 1, 5))
        shot("visit-newyear", 360, 2100, 1.15f, host) { start(listOf(hills)) }
        store.useVisit(Window.season(com.eumeter.euweather.core.Season.SUMMER))
        shot("visit-season", 360, 2000, 1.15f, host) { start(listOf(town)) }
        store.useVisit(null)
        shot("visit-wholeyear", 360, 900, 1.15f, host) { start(listOf(town)) }

        // THE PLACE SEARCH: answers under the field while typing (the second stood on by the arrow keys), and with no connection.
        val made = listOf(Place("Springfield", "North Riding, Upper Shire, Nowhere", 10.11, 20.22), Place("Springfield", "Coast, Elsewhere", 30.33, 40.44), Place("Springfield", "South Riding, Upper Shire, Nowhere", 11.11, 21.22), town)
        val find = FindState(ask = { made }, pause = {}, answers = HashMap())
        runBlocking { find.typed("Spring", this) }
        find.move(1); find.move(1)
        shot("search-typing", 360, 620, 1.15f, host) { QuickSearch(store, find, onPick = {}) }
        shot("search-desk", 800, 520, 1f, host) { QuickSearch(store, find, onPick = {}) }
        val off = FindState(ask = { throw java.net.UnknownHostException("stood in") }, pause = {}, answers = HashMap())
        runBlocking { off.typed("Spring", this) }
        store.noteFound(hills)
        shot("search-offline", 360, 520, 1.15f, host) { QuickSearch(store, off, onPick = {}) }
        home.deleteRecursively()
    }
}
