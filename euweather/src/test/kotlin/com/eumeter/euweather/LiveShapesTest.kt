package com.eumeter.euweather

import com.eumeter.euweather.core.Model
import com.eumeter.euweather.core.OpenMeteo
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.Truth
import com.eumeter.euweather.core.metarUrl
import com.eumeter.euweather.core.parseMetar
import com.eumeter.euweather.core.parseStations
import com.eumeter.euweather.core.stationsUrl
import com.eumeter.euweather.core.zoneOf
import com.eumeter.euweather.core.aqiWord
import com.eumeter.euweather.core.parseAir
import com.eumeter.euweather.core.parseEnsemble
import com.eumeter.euweather.core.satelliteTiles
import com.eumeter.euweather.core.dist
import com.eumeter.euweather.core.aroundDate
import com.eumeter.euweather.core.monthDist
import com.eumeter.euweather.core.normals
import com.eumeter.euweather.core.parseDaily
import com.eumeter.euweather.core.parseForecast
import com.eumeter.euweather.core.parseModels
import com.eumeter.euweather.core.parseRadar
import com.eumeter.euweather.core.previousRunsUrl
import com.eumeter.euweather.core.quantile
import com.eumeter.euweather.core.scoreModels
import com.eumeter.euweather.core.slot
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * The parsers against REAL answers (src/test/resources/live, captured by
 * hand — see its README), and the measuring that rests on them: model
 * scores and distributions. Nothing here touches the network.
 */
class LiveShapesTest {
    private fun live(name: String) = javaClass.getResource("/live/$name")!!.readText()

    @Test fun aSingleModelAnswersInBareColumns() {
        val f = parseForecast(live("one.json"), 0L, Model.ICON)
        assertEquals(24, f.hourly.size)
        assertFalse(f.hourly.temp.any { it.isNaN() })
        assertTrue(f.hourly.uv.all { it.isNaN() })                 // ICON gives no UV: unknown, and said so on Source
        assertEquals("Europe/Berlin", f.zone.id)
        assertEquals(38f, f.elevation, 0f); assertEquals(52.51, f.gridLat, 0.01)   // the model's grid point, not the place asked
        assertEquals(1, f.days.size); assertEquals(7, f.days[0].sunrise!!.hour)
    }

    @Test fun fiveModelsAnswerInSuffixedColumns() {
        val onto = parseForecast(live("one.json"), 0L, Model.ICON)
        val runs = parseModels(live("multi.json"), Model.entries, onto)
        assertEquals(5, runs.size)
        assertTrue(runs.all { it.known })                           // every model id is one the service knows
        assertEquals(onto.hourly.temp[0], runs.first { it.model == Model.ICON }.temp[0], 0.001f)
    }

    @Test fun manyPlacesAnswerAsAList() {
        val root = org.json.JSONTokener(live("many.json")).nextValue()
        assertTrue(root is JSONArray); assertEquals(2, (root as JSONArray).length())
        assertTrue(root.getJSONObject(1).getJSONObject("hourly").has("weather_code"))
    }

    @Test fun theArchiveAndTheGeocoder() {
        val s = parseDaily(live("arch.json"))
        assertEquals(3, s.size); assertEquals(LocalDate.of(2024, 1, 1), s.dates[0]); assertEquals(7.5f, s.max[0], 0f); assertEquals(38f, s.elevation, 0f)
        val p = OpenMeteo.parsePlaces(live("geo.json"))
        assertEquals("Berlin", p[0].name); assertEquals("State of Berlin, Germany", p[0].detail); assertEquals(52.52, p[0].lat, 0.0)
    }

    @Test fun radarFramesBecomeTileAddresses() {
        val frames = parseRadar(live("rv.json"))
        assertEquals(13, frames.size)
        assertTrue(frames.zipWithNext().all { (a, b) -> b.time - a.time == 600L })      // every ten minutes
        assertTrue(frames.none { it.forecast })
        assertTrue(frames[0].tiles.startsWith("https://tilecache.rainviewer.com/v2/radar/")); assertTrue(frames[0].tiles.endsWith("/256/{z}/{x}/{y}/2/1_1.png"))
        assertTrue(parseRadar("{}").isEmpty())
    }

    @Test fun theEnsemblesRunsBecomeASpread() {
        val onto = parseForecast(live("one.json"), 0L, Model.ICON)
        val sp = parseEnsemble(live("ens.json"), onto)!!
        assertEquals(51, sp.members)                                  // the control run and fifty members
        assertTrue(sp.known.all { it })
        for (i in 0 until onto.hourly.size) {
            assertTrue(sp.t10[i] <= sp.t25[i] && sp.t25[i] <= sp.t75[i] && sp.t75[i] <= sp.t90[i])
            assertTrue(sp.wet[i] in 0..51)
        }
        assertEquals(null, parseEnsemble("""{"hourly":{"time":["2026-11-13T00:00"],"temperature_2m":[1.0]}}""", onto))   // one run is not a spread
    }

    @Test fun theAirOnTheForecastsHours() {
        val onto = parseForecast(live("one.json"), 0L, Model.ICON)
        val air = parseAir(live("air.json"), onto)!!
        assertEquals(28f, air.aqi[0], 0f); assertEquals(9.1f, air.pm25[0], 0.001f)
        assertEquals("fair", aqiWord(air.aqi[0])); assertEquals("good", aqiWord(19.9f)); assertEquals("extremely poor", aqiWord(140f)); assertEquals("", aqiWord(Float.NaN))
        assertEquals(null, parseAir("{}", onto))
        assertTrue(satelliteTiles(LocalDate.of(2026, 11, 12)).contains("/default/2026-11-12/GoogleMapsCompatible_Level9/{z}/{y}/{x}.jpg"))
    }

    // ── Which model does best ──

    @Test fun thePreviousRunsColumnsAreNamedAsScored() {
        val h = JSONObject(live("prev.json")).getJSONObject("hourly")
        assertTrue(h.has("temperature_2m_previous_day1_icon_seamless")); assertTrue(h.has("precipitation_previous_day1_gfs_seamless"))
        val url = previousRunsUrl(Place("x", "", 52.52, 13.41), listOf(Model.ICON, Model.GFS))
        assertTrue(url.contains("temperature_2m_previous_day1,precipitation_previous_day1,temperature_2m_previous_day2"))
        assertTrue(url.contains("&models=icon_seamless,gfs_seamless&past_days=37&"))
    }

    @Test fun aModelIsScoredAgainstWhatHappened() {
        // Ten days, hourly. It was 10° throughout and rained 2 mm on days 3 and 7 (in their first hour).
        val t0 = LocalDateTime.of(2026, 10, 1, 0, 0)
        val n = 240
        val time = List(n) { t0.plusHours(it.toLong()) }
        fun wasWet(i: Int) = i % 24 == 0 && (i / 24 == 3 || i / 24 == 7)
        val truth = Truth(time, FloatArray(n) { 10f }, FloatArray(n) { if (wasWet(it)) 2f else 0f }, 52.5, 13.4, 38f)
        fun arr(v: (Int) -> Any?) = JSONArray((0 until n).map { v(it) ?: JSONObject.NULL })
        val prev = JSONObject().put("hourly", JSONObject()
            .put("time", JSONArray(time.map { it.toString() }))
            // ICON a day ahead: 1° warm always; calls day 3's rain, misses day 7's, cries wolf on day 5.
            .put("temperature_2m_previous_day1_icon_seamless", arr { 11.0 })
            .put("precipitation_previous_day1_icon_seamless", arr { if (it % 24 == 0 && (it / 24 == 3 || it / 24 == 5)) 3.0 else 0.0 })
            // GFS a day ahead: 3° off alternately (no lean), half its hours unknown.
            .put("temperature_2m_previous_day1_gfs_seamless", arr { if (it % 2 == 0) null else if (it % 4 == 1) 13.0 else 7.0 })
            // ECMWF: too few hours to score.
            .put("temperature_2m_previous_day1_ecmwf_ifs025", arr { if (it < 50) 10.0 else null })
        ).toString()
        val scores = scoreModels(prev, truth, listOf(Model.ICON, Model.GFS, Model.ECMWF))
        assertEquals(listOf(Model.ICON, Model.GFS), scores.map { it.model })               // ECMWF left out, not scored on scraps
        val icon = scores[0]
        assertEquals(1, icon.lead); assertEquals(240, icon.hours)
        assertEquals(1f, icon.mae, 0.001f); assertEquals(1f, icon.bias, 0.001f); assertEquals(1f, icon.within2, 0f)
        assertEquals(10, icon.days); assertEquals(1, icon.hits); assertEquals(1, icon.misses); assertEquals(1, icon.falseAlarms)
        assertEquals(6f / 4f, icon.amountRatio, 0.001f)                                    // forecast 6 mm, 4 mm fell
        val gfs = scores[1]
        assertEquals(120, gfs.hours); assertEquals(3f, gfs.mae, 0.001f); assertEquals(0f, gfs.bias, 0.001f); assertEquals(0f, gfs.within2, 0f)
        assertEquals(0, gfs.days)                                                          // it gave no rain at all: nothing to count
        assertTrue(scoreModels("{}", truth, listOf(Model.ICON)).isEmpty())
    }

    @Test fun aThermometerIsASecondYardstick() {
        val berlin = Place("Berlin", "", 52.52, 13.41)
        // What the station service is sent: a box to ONE decimal, coarser than anything else that leaves.
        val url = stationsUrl(berlin)
        assertTrue(url, url.contains("bbox=51.8,12.3,53.2,14.6&"))
        val stations = parseStations(live("st.json"), berlin)
        assertEquals(listOf("EDDB"), stations.map { it.id })              // the two forecast-only airfields are not thermometers
        assertEquals("Berlin/Brandenburg Intl", stations[0].name); assertEquals(17, stations[0].km); assertEquals(48f, stations[0].elevation, 0f)
        assertTrue(parseStations(live("st.json"), Place("x", "", 40.0, 0.0)).isEmpty())   // too far to stand for the place

        val truth = parseMetar(live("metar.json"), java.time.ZoneId.of("Europe/Berlin"))
        assertTrue(truth.time.size in 20..31)                             // sixty half-hourly reports → about thirty hours
        assertTrue(truth.time.zipWithNext().all { (a, b) -> b.isAfter(a) })
        assertTrue(truth.time.all { it.minute == 0 })
        assertTrue(truth.temp.none { it.isNaN() }); assertTrue(truth.rain.all { it.isNaN() })
        assertEquals(52.38, truth.gridLat, 0.01); assertEquals(48f, truth.elevation, 0f)
        assertEquals("Europe/Berlin", zoneOf(live("prev.json")).id)
        assertTrue(metarUrl("EDDB").contains("ids=EDDB&"))
    }

    // ── Distributions ──

    @Test fun aSpreadIsWhereTheValuesLie() {
        val d = dist((1..101).map { it.toFloat() } + Float.NaN)!!
        assertEquals(101, d.n); assertEquals(1f, d.min, 0f); assertEquals(101f, d.max, 0f)
        assertEquals(11f, d.p10, 0.001f); assertEquals(26f, d.p25, 0.001f); assertEquals(51f, d.p50, 0.001f); assertEquals(76f, d.p75, 0.001f); assertEquals(91f, d.p90, 0.001f)
        assertEquals(2.5f, quantile(floatArrayOf(1f, 2f, 3f, 4f), 0.5f), 0.001f)
        assertEquals(null, dist(listOf(Float.NaN)))
    }

    @Test fun usualIsTheMiddleOfRealDaysNotAnAverageOfAverages() {
        // Two years: highs 10° in the first, 20° in the second — and every low 2°.
        val days = generateSequence(LocalDate.of(2023, 1, 1)) { it.plusDays(1) }.takeWhile { it.year <= 2024 }.toList()
        fun arr(v: (LocalDate) -> Any) = days.joinToString(",", "[", "]") { v(it).toString() }
        val s = parseDaily("""{"daily":{"time":${arr { "\"$it\"" }},"temperature_2m_max":${arr { if (it.year == 2023) 10.0 else 20.0 }},
            "temperature_2m_min":${arr { 2.0 }},"precipitation_sum":${arr { if (it.dayOfMonth == 1) 5.0 else 0.0 }}}}""")
        val n = normals(s)!!
        val k = slot(LocalDate.of(2024, 6, 15))
        // 30 days: fifteen at 10°, fifteen at 20°. The quartiles are those two values; the median lies between.
        assertEquals(10f, n.highQ[0][k], 0f); assertEquals(10f, n.highQ[1][k], 0f); assertEquals(15f, n.highQ[2][k], 0.001f); assertEquals(20f, n.highQ[3][k], 0f)
        assertEquals(2f, n.lowQ[2][k], 0f)
        val (highs, lows, rain) = aroundDate(s, k, n.halfWindow)
        assertEquals(30, highs.size); assertEquals(30, lows.size); assertEquals(0, rain.count { it >= 1f })      // 8–22 June holds no 1st of the month
        assertEquals(15, highs.count { it == 10f })
        val (jh, jl) = monthDist(s, 6)
        assertEquals(60, jh!!.n); assertEquals(15f, jh.p50, 0.001f); assertEquals(2f, jl!!.p90, 0f)
    }
}
