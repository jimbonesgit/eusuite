package com.eumeter.euweather

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import com.eumeter.euweather.core.*
import com.eumeter.euweather.desktop.DeskBack
import com.eumeter.euweather.desktop.DeskEnv
import com.eumeter.euweather.desktop.DeskHost
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * euweather's pictures for its store page (store/README.md), drawn by its real screens. Every place and every
 * figure is invented (no real town, so no invented figure is said of one); nothing is fetched, nothing of anyone's is
 * read. Does nothing unless STORE_SHOTS names a folder:
 *
 *   STORE_SHOTS=/tmp/x scripts/gb :euweather-desktop:test --tests com.eumeter.euweather.StoreShotsTest
 */
class StoreShotsTest {
    private val out = System.getenv("STORE_SHOTS")?.let { File(it).apply { mkdirs() } }
    private val zone = ZoneId.of("UTC")
    private val t0 = LocalDateTime.of(2026, 12, 20, 0, 0)
    private val town = Place("Harbour", "On the coast", 50.1, -5.2)
    private val hills = Place("Upper valley", "In the hills", 47.2, 9.1)
    private val now = t0.plusHours(10).plusMinutes(24).atZone(zone).toInstant().toEpochMilli()

    private fun bump(x: Double, at: Double, w: Double) = exp(-((x - at) / w) * ((x - at) / w))

    private fun forecast(shift: Float = 0f): Forecast {
        val n = 8 * 24; val r = Random(4)
        val mean = floatArrayOf(8.5f, 9.6f, 10.8f, 7.2f, 5.4f, 5.0f, 6.6f, 8.2f); val swing = floatArrayOf(2.6f, 2.0f, 1.8f, 3.0f, 4.0f, 4.2f, 3.2f, 2.6f)
        fun at(a: FloatArray, i: Int): Float { val p = (i - 12) / 24f; val k = kotlin.math.floor(p).toInt(); val f = p - k; return a[k.coerceIn(0, 7)] * (1 - f) + a[(k + 1).coerceIn(0, 7)] * f }
        val temp = FloatArray(n) { at(mean, it) + at(swing, it) * sin(2 * PI * ((it % 24) - 8.5) / 24).toFloat() + (r.nextFloat() - .5f) * .5f + shift }
        val rain = FloatArray(n) { i -> (2.6 * bump(i.toDouble(), 19.5, 2.4) + 1.2 * bump(i.toDouble(), 43.0, 3.0) + 3.1 * bump(i.toDouble(), 63.0, 3.6)).toFloat().let { if (it < .15f) 0f else it } }
        val chance = FloatArray(n) { i -> (92 * bump(i.toDouble(), 19.5, 5.0) + 60 * bump(i.toDouble(), 43.0, 6.0) + 95 * bump(i.toDouble(), 63.0, 7.0) + 4).toFloat().coerceAtMost(98f) }
        val cloud = FloatArray(n) { (28 + 70 * (chance[it] / 98f) + 14 * sin(it / 7.0)).toFloat().coerceIn(2f, 100f) }
        val wind = FloatArray(n) { (15 + 8 * sin(it / 11.0) + 12 * bump(it.toDouble(), 62.0, 9.0)).toFloat() }
        val day = BooleanArray(n) { it % 24 in 8..15 }
        val code = IntArray(n) { if (rain[it] > 1.5f) 63 else if (rain[it] > 0) 61 else if (cloud[it] > 75) 3 else if (cloud[it] > 35) 2 else 1 }
        val h = Hourly(List(n) { t0.plusHours(it.toLong()) }, temp, FloatArray(n) { temp[it] - wind[it] / 11f }, rain, chance, code, wind, FloatArray(n) { wind[it] * 1.55f + 3 },
            FloatArray(n) { 235f + 30 * sin(it / 20.0).toFloat() }, cloud, FloatArray(n) { (1014 + 9 * cos(it / 26.0)).toFloat() }, FloatArray(n) { (74 + 16 * (chance[it] / 98f) - 6 * sin(2 * PI * ((it % 24) - 8) / 24)).toFloat().coerceAtMost(98f) },
            FloatArray(n) { temp[it] - 3.2f }, FloatArray(n) { if (day[it]) (1.3 * sin(PI * ((it % 24) - 7.5) / 9)).toFloat().coerceAtLeast(0f) else 0f }, day, FloatArray(n) { 0f })
        val days = List(8) { d ->
            val x = d * 24 until (d + 1) * 24; val wet = x.sumOf { rain[it].toDouble() }.toFloat()
            Day(t0.toLocalDate().plusDays(d.toLong()), if (wet > 8) 63 else if (wet > 0) 61 else if (d == 4 || d == 5) 1 else 2, x.maxOf { temp[it] }, x.minOf { temp[it] }, wet, x.maxOf { chance[it] },
                t0.plusDays(d.toLong()).withHour(8).withMinute(18), t0.plusDays(d.toLong()).withHour(16).withMinute(21), x.maxOf { wind[it] * 1.55f + 3 }, snow = 0f)
        }
        return Forecast(zone, h, days, now - 120_000)
    }

    private fun shot(name: String, w: Int, h: Int, d: Float, store: Store, frames: Int = 14, wait: Long = 0, body: @androidx.compose.runtime.Composable () -> Unit) {
        val host = DeskHost(DeskBack(), store)
        val main = MainQueue()
        val scene = ImageComposeScene((w * d).toInt(), (h * d).toInt(), Density(d, 1f), coroutineContext = main) {
            CompositionLocalProvider(LocalDark provides true, LocalHost provides host) {
                com.eumeter.look.EuFamily(true) { androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { body() } }
            }
        }
        var t = 0L
        repeat(frames) { main.turn(); scene.render(t).close(); t += 50_000_000L; if (wait > 0) Thread.sleep(wait) }
        File(out, "$name.png").writeBytes(scene.render(t).encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes)
        scene.close()
    }

    private fun store() = Store(DeskEnv(kotlin.io.path.createTempDirectory("euweather-store").toFile().apply { deleteOnExit() }), java.util.Locale.GERMANY).apply { add(town); add(hills); useClock(ClockMode.H24) }

    @Test fun places() {
        assumeTrue(out != null)
        val f = forecast(); val n = f.hourly.size
        fun page(s: Store, st: PlaceState, arranging: Boolean = false, others: Map<String, PlaceState> = emptyMap()): @androidx.compose.runtime.Composable () -> Unit =
            { Column { TopBarPreview("Harbour", "Updated 10:22", 4); PlacePagePreview(town, f, now, s, st, arranging, others) } }
        val run = Condition("run", "Good for a run", 4f, 14f, dry = true, windMax = 22f, daylight = true, minHours = 2)
        store().let { s -> shot("euweather-place", 360, 780, 3f, s, body = page(s, PlaceState().apply { forecast = f })) }
        store().let { s -> s.putCondition(run); shot("euweather-condition", 360, 780, 3f, s, body = page(s, PlaceState().apply { forecast = f; openDays = setOf(t0.toLocalDate().plusDays(4)) })) }
        store().let { s -> shot("euweather-arrange", 360, 780, 3f, s, body = page(s, PlaceState().apply { forecast = f }, arranging = true)) }
        store().let { s ->
            for (l in listOf(Line.SPREAD)) s.setLine(l, true)
            for (l in Line.entries.filter { it.strip }) s.setLine(l, true)
            val off = floatArrayOf(0f, .9f, -1.1f, 1.7f, -.6f, .4f, -1.6f, 1.2f)
            val st = PlaceState().apply {
                forecast = f; cursor = 19
                runs = Model.entries.mapIndexed { k, m -> ModelRun(m, FloatArray(n) { f.hourly.temp[it] + off[k % 8] * (it / 40f).coerceAtMost(2f) + .5f * sin(it / (4.0 + k)).toFloat() }, FloatArray(n) { f.hourly.rain[it] * (.7f + k * .12f) }) }
                air = Air(FloatArray(n) { 22f + 8 * sin(it / 9.0).toFloat() }, FloatArray(n) { 6f }, FloatArray(n) { 11f }, FloatArray(n) { 9f }, FloatArray(n) { 48f })
                fun band(a: Float) = FloatArray(n) { f.hourly.temp[it] + a * (.5f + it / 45f) }
                spread = Spread(51, band(-1.3f), band(-.6f), band(.6f), band(1.3f), IntArray(n) { (f.hourly.rainChance[it] / 100 * 51).toInt() }, BooleanArray(n) { true })
            }
            shot("euweather-models", 360, 780, 3f, s, body = page(s, st))
        }
        store().let { s ->
            val A = Arrangement; var c = A.resized(s.arrangement, "graph", 5, 5, 976f); c = A.resized(c, "days", 3, 4, 976f)
            s.arrange(A.moved(c, "days", 5, c.getValue("graph").row))
            shot("euweather-computer", 1120, 720, 1.5f, s, body = page(s, PlaceState().apply { forecast = f }))
        }
        store().let { s ->
            val A = Arrangement; val head = A.keyOf(PageTile.HEAD, hills.page); val days = A.keyOf(PageTile.DAYS, hills.page)
            var c = A.added(s.arrangement.filterKeys { it == "head" || it == "graph" }, head); c = A.added(c, days); s.arrange(c)
            shot("euweather-two-places", 360, 780, 3f, s, body = page(s, PlaceState().apply { forecast = f }, others = mapOf(hills.page to PlaceState().apply { forecast = forecast(-7f) })))
        }
    }

    private fun days(warm: Double, seed: Int): DayTable {
        val dates = generateSequence(LocalDate.of(1940, 1, 1)) { it.plusDays(1) }.takeWhile { it < LocalDate.of(2026, 12, 15) }.toList()
        val r = java.util.Random(seed.toLong()); var w = 0.0; val year = HashMap<Int, Double>(); var wet = false
        val hi = FloatArray(dates.size); val rain = FloatArray(dates.size)
        for ((i, d) in dates.withIndex()) {
            w = .78 * w + r.nextGaussian() * 2.1
            val y = year.getOrPut(d.year) { r.nextGaussian() * .55 }
            hi[i] = (13.2 + warm - 8.5 * cos((d.dayOfYear - 22) / 365.0 * 2 * PI) + w + y + 1.6 / (1 + exp(-(d.year - 1992) / 11.0))).toFloat()
            wet = r.nextDouble() < (if (wet) .62 else .27) + .07 * cos(d.dayOfYear / 365.0 * 2 * PI)
            rain[i] = if (wet) (-4.6 * Math.log(1 - r.nextDouble())).toFloat() else 0f
        }
        val lo = FloatArray(hi.size) { hi[it] - 6.5f - 1.5f * sin(it / 3.0).toFloat() }
        return DayTable(dates, linkedMapOf(Measure.HIGH to hi, Measure.LOW to lo, Measure.MEAN to FloatArray(hi.size) { (hi[it] + lo[it]) / 2 }, Measure.RAIN to rain,
            Measure.SNOW to FloatArray(hi.size) { if ((hi[it] + lo[it]) / 2 < -0.5f) rain[it] * 0.8f else 0f },
            Measure.SUN to (java.util.Random(seed + 1L).let { q -> FloatArray(hi.size) { i -> (if (rain[i] > 0f) 1.2f else 5f) + 3.2f * (1 - cos((dates[i].dayOfYear + 10) / 365.0 * 2 * PI).toFloat()) * q.nextFloat() } }),
            Measure.GUST to (java.util.Random(seed + 2L).let { q -> FloatArray(hi.size) { (28 + q.nextGaussian() * 11 + (if (rain[it] > 0f) 8 else 0)).toFloat().coerceAtLeast(8f) } })), 50.1, -5.2, 38f)
    }

    /** Explore for a visit (2026-12-23): a made-up fortnight in July at a made-up harbour; the last two weeks made up too. */
    @Test fun visit() {
        assumeTrue(out != null)
        val today = LocalDate.of(2026, 12, 20)
        val s = store(); val src = listOf(Triple("made up", "https://example.invalid/", 0L))
        val loaded = mapOf(town.key to Loaded(days(0.0, 3), src, emptyList(), null), hills.key to Loaded(days(-3.5, 8), src, emptyList(), null))
        val r = java.util.Random(5)
        val last = (15L downTo 0L).map { today.minusDays(it) }
        val lately = DayTable(last, linkedMapOf(Measure.HIGH to FloatArray(last.size) { 8f + r.nextFloat() * 3f }, Measure.LOW to FloatArray(last.size) { 3f + r.nextFloat() * 2f },
            Measure.RAIN to FloatArray(last.size) { if (it % 3 == 0) 0f else 2f + r.nextFloat() * 8f }))
        s.useVisit(Window(7, 12, 7, 26))
        shot("euweather-visit", 360, 1160, 3f, s, 60, 25) {
            ExploreStart(s, listOf(town), {}, null, "", {}, {}, {}, {}, {}, today, loaded, visitPreview = VisitPreview(lately, 0L, pickYear = 2014))
        }
        // a season is its years: every winter of the made-up hills (2027-01-01)
        s.useVisit(Window.season(com.eumeter.euweather.core.Season.WINTER))
        shot("euweather-winters", 360, 860, 3f, s, 60, 25) {
            ExploreStart(s, listOf(hills), {}, null, "", {}, {}, {}, {}, {}, today, loaded, visitPreview = VisitPreview(lately, 0L, pickYear = 2009))
        }
        s.useVisit(null)
        shot("euweather-explore-start", 360, 780, 3f, s, 50, 25) { ExploreStart(s, listOf(hills), {}, null, "", {}, {}, {}, {}, {}, today, loaded) }
        shot("euweather-explore-start-computer", 1120, 720, 1.5f, s, 50, 25) { ExploreStart(s, listOf(hills), {}, null, "", {}, {}, {}, {}, {}, today, loaded) }
        val find = FindState(ask = { listOf(Place("Millbrook", "North Riding, Upper Shire", 10.11, 20.22), Place("Millbrook", "The Coast", 30.33, 40.44), Place("Millbrook Ferry", "South Riding, Upper Shire", 11.11, 21.22)) }, pause = {}, answers = HashMap())
        kotlinx.coroutines.runBlocking { find.typed("Millb", this) }
        shot("euweather-search", 360, 300, 3f, s, 20, 10) { QuickSearch(s, find, onPick = {}) }
    }

    @Test fun explore() {
        assumeTrue(out != null)
        val s = store(); val src = listOf(Triple("made up", "https://example.invalid/", 0L))
        val loaded = mapOf(town.key to Loaded(days(0.0, 3), src, emptyList(), null), hills.key to Loaded(days(-3.5, 8), src, emptyList(), null))
        for ((name, id, places) in listOf(Triple("euweather-explore", "warmer", listOf(town, hills)), Triple("euweather-explore-year", "year", listOf(town)), Triple("euweather-explore-computer", "warmer", listOf(town)))) {
            val p = PRESETS.first { it.id == id }
            s.useExploration(Exploration(places, p.period(1940, 2025, false), p.query.copy(highlight = if (id == "year") setOf(2026) else emptySet())))
            val big = name.endsWith("computer")
            shot(name, if (big) 1120 else 360, if (big) 720 else 780, if (big) 1.5f else 3f, s, 50, 25) {
                ExploreScreen(s, listOf(town), null, begun = true, onClimate = {}, onModels = {}, preloaded = loaded, today = LocalDate.of(2026, 12, 20), openFolds = big)
            }
        }
    }
}
