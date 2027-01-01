package com.eumeter.euweather

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import com.eumeter.euweather.core.DayTable
import com.eumeter.euweather.core.Exploration
import com.eumeter.euweather.core.HourTable
import com.eumeter.euweather.core.Measure
import com.eumeter.euweather.core.PRESETS
import com.eumeter.euweather.core.Period
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.Query
import com.eumeter.euweather.core.Season
import com.eumeter.euweather.core.Window
import com.eumeter.euweather.core.Across
import com.eumeter.euweather.core.Form
import com.eumeter.euweather.core.Grain
import com.eumeter.euweather.core.Stat
import com.eumeter.euweather.desktop.DeskBack
import com.eumeter.euweather.desktop.DeskEnv
import com.eumeter.euweather.desktop.DeskHost
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import java.io.File
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.cos
import kotlin.random.Random

/**
 * A LOOK at snow, seasons and the figures drawn (2027-01-01), as the real screens draw them, on a narrow phone and a
 * computer, in the dark and once in the light: into euweather/build/preview/snow-*.png. Two places that are nowhere,
 * made-up days, a throwaway store; nothing is fetched (the days are handed in, or kept in the store as fresh answers).
 * SNOW_SHOTS=a,b renders only those.
 *
 *   scripts/gb :euweather-desktop:test --tests com.eumeter.euweather.SnowSeasonPreview
 */
class SnowSeasonPreview {
    private val north = Place("Upper valley", "In the hills, Nowhere", 47.2, 9.1)
    private val south = Place("Long spit", "On the far coast, Nowhere", -45.1, 170.3)
    private val today = LocalDate.of(2026, 12, 23)

    /** Made-up days: a seasonal swing (turned round in the south), winters that differ from one another, snow where it is cold and wet. */
    private fun days(seed: Int, warm: Float, lat: Double): DayTable {
        val r = Random(seed)
        val dates = generateSequence(LocalDate.of(1940, 1, 1)) { it.plusDays(1) }.takeWhile { it <= today.minusDays(6) }.toList()
        val n = dates.size
        val of = HashMap<Int, Float>()
        var spell = 0f
        val season = FloatArray(n) { (if (lat < 0) -1 else 1) * cos((dates[it].dayOfYear - 200) / 365.0 * 2 * PI).toFloat() }
        val hi = FloatArray(n); val rain = FloatArray(n); val sun = FloatArray(n); val wind = FloatArray(n); val snow = FloatArray(n)
        for (i in 0 until n) {
            val year = of.getOrPut(dates[i].plusMonths(6).year) { (r.nextFloat() - 0.5f) * 4f }
            spell = spell * 0.7f + (r.nextFloat() - 0.5f) * 5f
            val wet = r.nextFloat() < 0.30f + (if (i > 0 && rain[i - 1] > 0) 0.25f else 0f)
            rain[i] = if (wet) (-5.0 * Math.log(1.0 - r.nextDouble() * 0.98)).toFloat().coerceAtLeast(0.2f) else 0f
            hi[i] = 11f + warm + 10f * season[i] + spell + year + 0.03f * (dates[i].year - 1980)
            sun[i] = ((if (wet) 1.6f else 6.5f) + 3.5f * season[i] + r.nextFloat() * 2f).coerceAtLeast(0f)
            wind[i] = 16f - 4f * season[i] + r.nextFloat() * 14f
            snow[i] = if (wet && hi[i] < 3.5f) rain[i] * 0.8f else 0f
        }
        return DayTable(dates, linkedMapOf(
            Measure.HIGH to hi, Measure.LOW to FloatArray(n) { hi[it] - 7f }, Measure.MEAN to FloatArray(n) { hi[it] - 3.4f }, Measure.RAIN to rain, Measure.SUN to sun,
            Measure.WIND to wind, Measure.GUST to FloatArray(n) { wind[it] * 1.7f + 4f }, Measure.SNOW to snow, Measure.WET to FloatArray(n) { if (rain[it] > 0) 2f else 0f },
        ), lat, 9.0, 640f)
    }

    private fun hours(): HourTable {
        val r = Random(9)
        val start = LocalDate.of(2016, 1, 1).toEpochDay().toInt() * 24; val end = LocalDate.of(2026, 1, 1).toEpochDay().toInt() * 24
        val hs = IntArray(end - start) { start + it }
        fun day(i: Int) = cos(2 * PI * (Math.floorMod(hs[i], 24) - 14) / 24)
        return HourTable(hs, mapOf(
            Measure.RAIN_H to FloatArray(hs.size) { if (r.nextFloat() < 0.10f + 0.04f * day(it)) 0.3f + r.nextFloat() * 2f else 0f }, Measure.SNOW_H to FloatArray(hs.size) { if (r.nextFloat() < 0.06f - 0.03f * day(it)) 0.2f + r.nextFloat() else 0f },
            Measure.HUMID to FloatArray(hs.size) { (78 - 12 * day(it) + r.nextFloat() * 6).toFloat() }, Measure.CLOUD to FloatArray(hs.size) { (60 - 8 * day(it) + r.nextFloat() * 10).toFloat() },
        ))
    }

    /** The days of [t] from [from] to [to] as the archive's own answer. */
    private fun answer(t: DayTable, from: LocalDate, to: LocalDate): String {
        val ix = t.dates.indices.filter { t.dates[it] in from..to }
        val d = JSONObject().put("time", JSONArray(ix.map { t.dates[it].toString() }))
        for (m in Measure.entries) m.archive?.let { c -> val a = t.col(m); d.put(c, JSONArray(ix.map { (a[it] * if (m == Measure.SUN) 3600f else 1f).toDouble() })) }
        return JSONObject().put("latitude", t.gridLat).put("longitude", t.gridLon).put("elevation", 640).put("daily", d).toString()
    }

    /** A place kept before snow came with the rest: its snow is taken from Explore's kept file, and nothing is asked. */
    @Test fun aPlaceKeptFromBefore_hasItsSnowFromWhatExploreKept() = kotlinx.coroutines.runBlocking {
        val home = kotlin.io.path.createTempDirectory("euweather-old").toFile()
        val store = Store(DeskEnv(home), java.util.Locale.UK); store.add(north)
        val t = days(4, 0f, 47.2); val whole = JSONObject(answer(t, LocalDate.of(1996, 1, 1), LocalDate.of(2025, 12, 31)))
        val old = JSONObject(whole.toString()).also { j -> j.getJSONObject("daily").let { d -> for (k in d.keys().asSequence().toList()) if (k !in listOf("time", "temperature_2m_max", "temperature_2m_min", "precipitation_sum")) d.remove(k) } }
        store.keepAs(north, "climate_1996_2025", old.toString())
        org.junit.Assert.assertFalse("without Explore's file the snow is not known, and not said to be none", pastYears(store, north, 2026, fetch = false)!!.first.hasSnow)
        store.keepAs(north, "climx_1996_2025", whole.toString())
        val s = pastYears(store, north, 2026, fetch = false)!!.first
        org.junit.Assert.assertTrue(s.hasSnow)
        org.junit.Assert.assertEquals(t.col(Measure.SNOW).filterIndexed { i, _ -> t.dates[i].year in 1996..2025 }.sum(), s.snow.sum(), 1f)
        home.deleteRecursively(); Unit
    }

    private val only = System.getenv("SNOW_SHOTS")?.split(",")

    private fun shot(name: String, w: Int, h: Int, font: Float, host: DeskHost, dark: Boolean = true, content: @Composable () -> Unit) {
        if (only != null && name !in only) return
        val dir = File("../euweather/build/preview").apply { mkdirs() }
        val main = MainQueue()
        val scene = ImageComposeScene(width = 2 * w, height = 2 * h, density = Density(2f, font), coroutineContext = main) {
            CompositionLocalProvider(LocalDark provides dark, LocalHost provides host) { com.eumeter.look.EuFamily(dark) {
                androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() }
            } }
        }
        var t = 0L
        repeat(70) { main.turn(); scene.render(t).close(); t += 50_000_000L; if (it % 10 == 9) System.gc(); Thread.sleep(25) }   // (the frames lie outside Java's heap)
        File(dir, "snow-$name.png").writeBytes(scene.render(t).encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes)
        scene.close()
    }

    @Test fun render() {
        com.eumeter.look.EuTide.enabled = false
        val home = kotlin.io.path.createTempDirectory("euweather-snow").toFile()
        val store = Store(DeskEnv(home), java.util.Locale.UK)
        val host = DeskHost(DeskBack(), store)
        for (p in listOf(north, south)) store.add(p)
        val src = listOf(Triple("made up", "https://example.invalid/", today.minusDays(40).toEpochDay() * 86_400_000L))
        val n = days(4, 0f, 47.2); val s = days(8, 1f, -45.1)
        val loaded = mapOf(north.key to Loaded(n, src, emptyList(), hours()), south.key to Loaded(s, src, emptyList(), null))
        val lately = DayTable(n.dates.takeLast(20).map { it.plusDays(5) }, linkedMapOf(*listOf(Measure.HIGH, Measure.LOW, Measure.RAIN, Measure.SNOW).map { m -> m to n.col(m).let { a -> a.copyOfRange(a.size - 20, a.size) } }.toTypedArray()))
        val at = today.toEpochDay() * 86_400_000L
        @Composable fun start(where: List<Place>, open: Boolean = false, pre: VisitPreview = VisitPreview(lately, at), topic: String? = null, dive: String? = null) =
            ExploreStart(store, where, {}, null, "", {}, {}, {}, {}, {}, today, loaded, openFolds = open, compare = where.size > 1, visitPreview = pre, topic = topic, diveAt = dive)

        store.useVisit(Window.season(Season.WINTER))
        shot("winter", 360, 3400, 1.15f, host) { start(listOf(north), pre = VisitPreview(lately, at, pickYear = 2010, snowByDate = true)) }
        shot("winter-open", 360, 7600, 1.15f, host) { start(listOf(north), open = true) }
        shot("winter-desk", 1000, 3000, 1f, host) { start(listOf(north)) }
        shot("winter-light", 360, 2600, 1f, host, dark = false) { start(listOf(north), pre = VisitPreview(lately, at, pickYear = 2010)) }
        shot("winter-two", 360, 4600, 1.15f, host) { start(listOf(north, south)) }
        store.useVisit(Window.season(Season.SUMMER))
        shot("south-winter", 360, 1500, 1.15f, host) { start(listOf(south)) }
        store.useVisit(Window(1, 10, 1, 24))
        shot("visit", 360, 3600, 1.15f, host) { start(listOf(north)) }
        store.useVisit(null)
        shot("start", 360, 1900, 1.15f, host) { start(listOf(north)) }
        shot("start-two", 360, 1500, 1.15f, host) { start(listOf(north, south)) }
        shot("start-desk", 1000, 1100, 1f, host) { start(listOf(north)) }
        shot("topic", 360, 1000, 1.15f, host) { start(listOf(north), topic = "snow") }
        val k = north.key
        shot("dive-month", 360, 1900, 1.15f, host) { start(listOf(north), dive = "$k|month:1") }
        shot("dive-years", 360, 2100, 1.15f, host) { start(listOf(north), dive = "$k|month:1/years:1:snow") }
        shot("dive-days", 360, 2200, 1.15f, host) { start(listOf(north), dive = "$k|month:1/years:1:snow/days:1:snow:2012") }
        shot("dive-often", 360, 1900, 1.15f, host) { start(listOf(north), dive = "$k|month:1/often:1:snow") }

        @Composable fun asked(where: Place, e: Exploration) { store.useExploration(e); ExploreScreen(store, listOf(where), null, begun = true, preloaded = loaded, today = today) }
        for (p in PRESETS.filter { it.query.y == Measure.SNOW }) shot("ask-${p.id}", 360, 760, 1.15f, host) { asked(north, Exploration(listOf(north), p.period(1940, 2025, false), p.query)) }
        val winter = Period(1996, 2026, setOf(12, 1, 2))
        shot("ask-winter-rain", 360, 1700, 1.15f, host) { asked(north, Exploration(listOf(north), winter, Query(Measure.RAIN, Stat.SUM, across = Across.TIME, grain = Grain.YEAR, form = Form.BARS))) }
        shot("ask-winter-days", 360, 700, 1.15f, host) { asked(north, Exploration(listOf(north), winter, Query(Measure.HIGH, Stat.MEAN, across = Across.DAY_OF_YEAR, highlight = setOf(2026)))) }
        shot("ask-winter-months", 360, 700, 1.15f, host) { asked(north, Exploration(listOf(north), winter, Query(Measure.SNOW, Stat.SUM, across = Across.MONTH_OF_YEAR, form = Form.BOXES))) }
        shot("ask-south", 360, 1700, 1.15f, host) { asked(south, Exploration(listOf(south), Period(1996, 2025, setOf(6, 7, 8)), Query(Measure.SNOW, Stat.SUM, across = Across.TIME, grain = Grain.YEAR, form = Form.BARS))) }

        // CLIMATE: read from what is kept, so the answers are put there as if fetched just now.
        store.keepAs(north, "climate_1996_2025", answer(n, LocalDate.of(1996, 1, 1), LocalDate.of(2025, 12, 31)))
        store.keepAs(north, "climate_2026", answer(n, LocalDate.of(2026, 1, 1), today.minusDays(6)))
        shot("climate", 360, 6400, 1.15f, host) { ClimateScreen(store, north, null, today, {}, now = today, openFolds = true) }
        shot("climate-desk", 1000, 3000, 1f, host) { ClimateScreen(store, north, null, today, {}, now = today, openFolds = true) }
        home.deleteRecursively()
    }

    /** How well each model did, and the days lived through: made-up forecasts a little off made-up weather, kept as if asked for today. */
    @Test fun renderScoresAndHistory() {
        com.eumeter.look.EuTide.enabled = false
        val home = kotlin.io.path.createTempDirectory("euweather-scores").toFile()
        val store = Store(DeskEnv(home), java.util.Locale.GERMANY); store.add(north)
        val host = DeskHost(DeskBack(), store)
        val r = Random(3); val end = LocalDate.now().minusDays(6); val hours = 30 * 24
        val stamps = List(hours) { end.minusDays(29).atStartOfDay().plusHours(it.toLong()) }
        val temp = FloatArray(hours) { 4f + 5f * kotlin.math.sin(it * 0.2618f) + 3f * kotlin.math.sin(it * 0.01f) }
        val rain = FloatArray(hours) { if ((it / 24) % 4 == 1 && it % 24 in 8..13) 1.2f else 0f }
        fun arr(f: (Int) -> Float) = org.json.JSONArray().also { a -> for (i in 0 until hours) a.put(f(i).toDouble()) }
        val t = org.json.JSONArray(stamps.map { it.toString() })
        store.keepAs(north, "accuracy_truth", JSONObject().put("latitude", 47.2).put("longitude", 9.1).put("elevation", 640).put("hourly", JSONObject().put("time", t).put("temperature_2m", arr { temp[it] }).put("precipitation", arr { rain[it] })).toString())
        val h = JSONObject().put("time", t)
        for ((k, m) in com.eumeter.euweather.core.Model.entries.withIndex()) for (lead in com.eumeter.euweather.core.LEADS) {
            h.put("temperature_2m_previous_day${lead}_${m.id}", arr { temp[it] + (k - 2) * 0.4f + (r.nextFloat() - 0.5f) * (2f + lead) })
            h.put("precipitation_previous_day${lead}_${m.id}", arr { if ((it / 24) % 7 == k) 0f else rain[it] })
        }
        store.keepAs(north, "accuracy_runs", JSONObject().put("timezone", "UTC").put("hourly", h).toString())
        shot("accuracy", 360, 1500, 1.15f, host) { AccuracyScreen(store, north, {}) }
        shot("accuracy-desk", 1000, 1000, 1f, host) { AccuracyScreen(store, north, {}) }
        val lived = List(31) { i -> com.eumeter.euweather.core.History.DayLived(LocalDate.of(2026, 11, 23).plusDays(i.toLong()), if (i == 4) 17 else 24, -3f + (i * 7 % 5), 4f + (i * 5 % 7), if (i % 4 == 1) 6.5f else 0f, 30f + i * 13 % 60) }
        shot("lived", 360, 420, 1.15f, host) { androidx.compose.foundation.layout.Column { LivedDays(lived, store.units) } }
        home.deleteRecursively()
    }
}
