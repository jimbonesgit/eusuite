package com.eumeter.euweather

import com.eumeter.euweather.core.ModelLine
import com.eumeter.euweather.core.ModelRun
import com.eumeter.euweather.core.Spread
import com.eumeter.euweather.core.Model
import com.eumeter.euweather.core.Patch
import com.eumeter.euweather.core.SLOTS
import com.eumeter.euweather.core.Units
import com.eumeter.euweather.core.RainUnit
import com.eumeter.euweather.core.axisNumber
import com.eumeter.euweather.core.bearingWord
import com.eumeter.euweather.core.countBelow
import com.eumeter.euweather.core.cumulativeQuantiles
import com.eumeter.euweather.core.cumulativeRain
import com.eumeter.euweather.core.dayDetail
import com.eumeter.euweather.core.estimateMotion
import com.eumeter.euweather.core.hourSpread
import com.eumeter.euweather.core.kmBetween
import com.eumeter.euweather.core.meanDirection
import com.eumeter.euweather.core.motionBetween
import com.eumeter.euweather.core.motionSpeed
import com.eumeter.euweather.core.nearName
import com.eumeter.euweather.core.niceTicks
import com.eumeter.euweather.core.parseDaily
import com.eumeter.euweather.core.parseForecast
import com.eumeter.euweather.core.rangeOf
import com.eumeter.euweather.core.slot
import com.eumeter.euweather.core.tileLat
import com.eumeter.euweather.core.tileLon
import com.eumeter.euweather.core.tileUrl
import com.eumeter.euweather.core.tileX
import com.eumeter.euweather.core.tileY
import com.eumeter.euweather.core.windArrow
import com.eumeter.euweather.core.windTo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * The logic behind the second phone round (2026-11-17): the scales every
 * graph now carries, the wind as an arrow, a day opened into its figures,
 * the models' spread, the radar's predicted hour, a held spot's name, and
 * the year's rain added up. Made-up figures; nothing touches the network.
 */
class ExploreTest {

    // ── Scales ──

    @Test fun ticksAreRoundAndFew() {
        assertEquals(listOf(5f, 10f, 15f), niceTicks(3f, 17f, 5, doubleArrayOf(1.0, 2.0, 5.0)))
        assertEquals(listOf(0f, 2f, 4f), niceTicks(0f, 4f, 3))
        assertEquals(listOf(-4f, -2f, 0f, 2f), niceTicks(-5f, 3.5f, 5))
        assertEquals(listOf(0f, 200f, 400f, 600f), niceTicks(0f, 640f, 5))
        // Never more than asked for; an empty or unknown range has none.
        for ((lo, hi) in listOf(0f to 1f, 2.3f to 2.9f, -40f to 45f, 990f to 1031f)) assertTrue(niceTicks(lo, hi, 5).size in 1..5)
        assertTrue(niceTicks(4f, 4f).isEmpty()); assertTrue(niceTicks(Float.NaN, 4f).isEmpty())
    }

    @Test fun scaleFiguresAreBare() {
        assertEquals("12", axisNumber(12f)); assertEquals("2.5", axisNumber(2.5f)); assertEquals("−3", axisNumber(-3f)); assertEquals("0", axisNumber(-0.01f))
    }

    @Test fun rainOnAScaleFollowsTheUnit() {
        assertEquals(1f, Units(rain = RainUnit.IN).rainValue(25.4f), 1e-4f)
        assertEquals(25.4f, Units(rain = RainUnit.IN).rainFromShown(1f), 1e-4f)
        assertEquals("–", Units().rainTotal(Float.NaN))
    }

    // ── Wind ──

    @Test fun theArrowFliesWithTheWind() {
        // A south-westerly (from 225°) goes north-east; a northerly goes south.
        assertEquals(45f, windTo(225f), 1e-3f); assertEquals("↗", windArrow(225f))
        assertEquals("↓", windArrow(0f)); assertEquals("↓", windArrow(360f)); assertEquals("←", windArrow(90f))
        assertEquals("", windArrow(Float.NaN))
    }

    @Test fun aMeanDirectionGoesRoundNorth() {
        assertEquals(0f, meanDirection(listOf(350f, 10f), listOf(1f, 1f)).let { if (it > 180f) it - 360f else it }, 0.01f)
        // The stronger hours pull it; unknown hours are left out.
        assertEquals(90f, meanDirection(listOf(90f, 270f, Float.NaN), listOf(20f, 5f, 9f)), 0.01f)
        assertTrue(meanDirection(listOf(0f, 180f), listOf(1f, 1f)).isNaN())
    }

    // ── A day, opened ──

    private fun answer(): String {
        val hours = 48
        fun arr(v: (Int) -> Any?) = (0 until hours).joinToString(",", "[", "]") { v(it)?.toString() ?: "null" }
        fun time(i: Int) = "\"" + LocalDateTime.of(2026, 11, 13, 0, 0).plusHours(i.toLong()) + "\""
        return """{"timezone":"Europe/Berlin","hourly":{"time":${arr(::time)},
           "temperature_2m":${arr { 5.0 + it % 24 * 0.5 }},
           "precipitation":${arr { when (it) { 10 -> 0.4; 11 -> 2.0; 30 -> 0.05; else -> 0.0 } }},
           "precipitation_probability":${arr { if (it < 24) 20 + it else null }},
           "wind_speed_10m":${arr { if (it < 24) 10.0 + it else 5.0 }}, "wind_gusts_10m":${arr { 30.0 + it }},
           "wind_direction_10m":${arr { if (it < 24) 270 else 90 }}},
         "daily":{"time":["2026-11-13","2026-11-14"],"temperature_2m_max":[16.5,14.0],"temperature_2m_min":[5.0,4.0],
           "precipitation_sum":[2.4,null],"precipitation_probability_max":[80,null],"wind_speed_10m_max":[33.0,null],
           "sunrise":["2026-11-13T07:21","2026-11-14T07:23"],"sunset":["2026-11-13T16:20","2026-11-14T16:19"]}}"""
    }

    @Test fun aDayOpensIntoItsFigures() {
        val f = parseForecast(answer(), 0L)
        val icon = ModelRun(Model.ICON, FloatArray(48) { 4f + it % 24 * 0.5f }, FloatArray(48) { if (it == 11) 3f else 0f })
        val gem = ModelRun(Model.GEM, FloatArray(48) { if (it < 24) Float.NaN else 7f }, FloatArray(48) { Float.NaN })
        val d = dayDetail(f, LocalDate.of(2026, 11, 13), listOf(icon, gem))!!
        assertEquals(0, d.first); assertEquals(24, d.count)
        assertEquals(2.4f, d.rain, 1e-4f)                     // the service's own daily sum
        assertEquals(2, d.wetHours)
        assertEquals(2.0f, d.rainPeak, 1e-4f)
        // The wettest hour ENDS at 11:00, so it started at 10:00.
        assertEquals(LocalDateTime.of(2026, 11, 13, 10, 0), d.rainPeakFrom)
        assertEquals(80f, d.chanceMax, 1e-4f); assertEquals(33f, d.windMax, 1e-4f); assertEquals(53f, d.gustMax, 1e-4f)
        assertEquals(270f, d.windFrom, 0.01f)
        // A model with nothing for the day is left out, not shown as zeros.
        assertEquals(listOf(Model.ICON), d.models.map { it.model })
        assertEquals(15.5f, d.models[0].high, 1e-4f); assertEquals(4f, d.models[0].low, 1e-4f); assertEquals(3f, d.models[0].rain, 1e-4f)

        // The second day has no daily sum: its hours are added up; a trace is not a wet hour.
        val e = dayDetail(f, LocalDate.of(2026, 11, 14))!!
        assertEquals(24, e.first); assertEquals(0.05f, e.rain, 1e-4f); assertEquals(0, e.wetHours); assertNull(e.rainPeakFrom)
        assertEquals(5f, e.windMax, 1e-4f); assertEquals(90f, e.windFrom, 0.01f)
        assertTrue(e.chanceMax.isNaN())
        assertNull(dayDetail(f, LocalDate.of(2026, 12, 1)))
    }

    @Test fun aRunLaidOnAShorterForecastIsUnknownNotACrash() {
        // The moment after a longer forecast arrives, the models' runs are still laid on the old, shorter one.
        val f = parseForecast(answer(), 0L)
        val stale = ModelRun(Model.ICON, FloatArray(30) { 4f + it % 24 * 0.5f }, FloatArray(30) { 0f })
        // The first day lies inside what the run has: read as ever.
        assertEquals(listOf(Model.ICON), dayDetail(f, LocalDate.of(2026, 11, 13), listOf(stale))!!.models.map { it.model })
        // The second day runs past its end: the six hours it has are used, the rest unknown — no reading past the end.
        val second = dayDetail(f, LocalDate.of(2026, 11, 14), listOf(stale))!!
        assertEquals(6, second.models.single().hours)
        // A run with none of the day's hours at all is left out.
        assertTrue(dayDetail(f, LocalDate.of(2026, 11, 14), listOf(ModelRun(Model.GEM, FloatArray(10) { 1f }, FloatArray(10) { 0f })))!!.models.isEmpty())
        // The graph draws a line or a spread only when it is as long as the forecast's hours.
        assertTrue(ModelLine("ICON", androidx.compose.ui.graphics.Color.Red, FloatArray(48), FloatArray(48)).fits(48))
        assertTrue(!ModelLine("ICON", androidx.compose.ui.graphics.Color.Red, FloatArray(30), FloatArray(30)).fits(48))
        assertTrue(!ModelLine("ICON", androidx.compose.ui.graphics.Color.Red, FloatArray(48), FloatArray(30)).fits(48))
        fun spread(n: Int) = Spread(51, FloatArray(n), FloatArray(n), FloatArray(n), FloatArray(n), IntArray(n), BooleanArray(n))
        assertTrue(spread(48).fits(48)); assertTrue(!spread(30).fits(48))
    }

    @Test fun theModelsSpreadAtAnHourNeedsTwoOfThem() {
        val a = ModelRun(Model.ICON, floatArrayOf(4f, 6f), floatArrayOf(0f, 1.5f))
        val b = ModelRun(Model.GFS, floatArrayOf(7f, Float.NaN), floatArrayOf(0.2f, Float.NaN))
        val sp = hourSpread(listOf(a, b), 0)!!
        assertEquals(2, sp.models); assertEquals(4f, sp.tempLow, 0f); assertEquals(7f, sp.tempHigh, 0f); assertEquals(0f, sp.rainLow, 0f); assertEquals(0.2f, sp.rainHigh, 0f)
        assertNull(hourSpread(listOf(a, b), 1))               // only one model speaks there
        assertNull(hourSpread(listOf(a), 0)); assertNull(hourSpread(listOf(a, b), 9))
        assertEquals(1f to 3f, rangeOf(listOf(3f, Float.NaN, 1f))); assertNull(rangeOf(listOf(Float.NaN)))
    }

    // ── The radar's predicted hour ──

    /** A [w]×[h] picture with two blocks of rain, moved [dx] east and [dy] south. */
    private fun rain(w: Int, h: Int, dx: Int, dy: Int): FloatArray = FloatArray(w * h) { i ->
        val x = i % w - dx; val y = i / w - dy
        if ((x in w / 4 until w / 4 + w / 6 && y in h / 3 until h / 3 + h / 8) || (x in w / 2 until w / 2 + w / 10 && y in h / 2 until h / 2 + h / 5)) 1f else 0f
    }

    @Test fun theShiftBetweenTwoPicturesIsFound() {
        val m = estimateMotion(rain(64, 64, 0, 0), rain(64, 64, 3, -2), 64, 64, 8)!!
        assertEquals(3, m.dx); assertEquals(-2, m.dy)
        assertEquals(0f, m.miss, 1e-6f)                       // slid, the older picture lies exactly on the newer
        assertTrue(m.still > 0.01f)                           // unslid, it does not
        // Rain that has not moved is found not to have moved.
        estimateMotion(rain(64, 64, 0, 0), rain(64, 64, 0, 0), 64, 64, 8)!!.let { assertEquals(0, it.dx); assertEquals(0, it.dy) }
    }

    /** Widespread rain, predicted, was one sheet of stripes: the picture keeps the radar's colours now. */
    @Test fun aPredictedFrameKeepsTheIntensityColours() {
        val n = 64
        val light = 0xFF88DDEE.toInt(); val heavy = 0xFFEE2211.toInt(); val faint = 0x10FFFFFF
        // rain everywhere: light on the left half, heavy on the right, a strip of "no rain" along row 30
        val src = IntArray(n * n) { i -> if (i / n == 30) faint else if (i % n < n / 2) light else heavy }
        val out = com.eumeter.euweather.core.predictedPixels(src, n, 40)
        val inner = (2 until n - 2).flatMap { y -> (2 until n - 2).map { x -> y * n + x } }.filter { it / n != 30 }
        // off the hatch, a pixel is the radar's own, untouched — and that is nearly all of them
        val kept = inner.count { out[it] == src[it] }
        assertTrue("kept $kept of ${inner.size}", kept >= inner.size * 7 / 8 - n)
        // on the hatch it is paler but still its own colour: light and heavy rain stay apart
        val hatched = inner.filter { out[it] != src[it] }
        assertTrue(hatched.isNotEmpty())
        assertTrue(hatched.all { (it % n + it / n) % com.eumeter.euweather.core.PREDICT_HATCH == 0 && out[it] ushr 24 == 0xFF })
        val l = hatched.filter { it % n < n / 2 }.map { out[it] }.toSet(); val h = hatched.filter { it % n >= n / 2 }.map { out[it] }.toSet()
        assertEquals(1, l.size); assertEquals(1, h.size)
        assertTrue("heavy stays red", (h.single() shr 16 and 0xff) > (h.single() and 0xff) + 60)
        assertTrue("light stays blue", (l.single() and 0xff) > (l.single() shr 16 and 0xff) + 20)
        // no rain stays empty, and the dashed frame is drawn at the edge with gaps in it
        assertTrue((2 until n - 2).all { out[30 * n + it] == 0 })
        val top = (0 until n).map { out[it] }
        assertTrue(top.any { it ushr 24 == 0xC0 } && top.drop(2).dropLast(2).any { it == src[0] || it == heavy })
    }

    @Test fun tooLittleRainIsNoMotion() {
        val dry = FloatArray(64 * 64)
        assertNull(estimateMotion(dry, rain(64, 64, 0, 0), 64, 64, 8))
        assertNull(estimateMotion(rain(64, 64, 0, 0), dry, 64, 64, 8))
        // A few lit pixels are not a rain field.
        assertNull(estimateMotion(FloatArray(64 * 64) { if (it < 10) 1f else 0f }, FloatArray(64 * 64) { if (it in 5..14) 1f else 0f }, 64, 64, 8))
    }

    @Test fun theMotionOfFullPicturesIsInTheirOwnPixels() {
        // Coarse first, then fine: a shift of (24, −12) pixels on a 256-pixel picture.
        val m = motionBetween(rain(256, 256, 0, 0), rain(256, 256, 24, -12), 256, 256)!!
        assertEquals(24, m.dx); assertEquals(-12, m.dy)
    }

    @Test fun tilesAndGroundAgree() {
        // Zoom 0 is the whole world in one tile; Greenwich on the equator is its middle.
        assertEquals(0.5, tileX(0.0, 0), 1e-9); assertEquals(0.5, tileY(0.0, 0), 1e-9)
        // There and back.
        assertEquals(12.37, tileLon(tileX(12.37, 6), 6), 1e-9); assertEquals(51.34, tileLat(tileY(51.34, 6), 6), 1e-9)
        val p = Patch.around(51.34, 12.37, 6)
        assertEquals(34 - 1, p.x0); assertEquals(21 - 1, p.y0); assertEquals(768, p.px)
        // Corners: top-left, top-right, bottom-right, bottom-left, as [lon, lat]; north is up, east is right.
        val c = p.corners()
        assertTrue(c[0][0] < c[1][0] && c[0][1] > c[3][1]); assertEquals(c[0][1], c[1][1], 1e-9); assertEquals(c[1][0], c[2][0], 1e-9)
        assertEquals(tileLon(33.0, 6), c[0][0], 1e-9); assertEquals(tileLat(20.0, 6), c[0][1], 1e-9)
        // Slid one tile east and half a tile south.
        val s = p.corners(256f, 128f)
        assertEquals(tileLon(34.0, 6), s[0][0], 1e-9); assertEquals(tileLat(20.5, 6), s[0][1], 1e-9)
        // About 1.5 km to a pixel at Leipzig's latitude at zoom 6.
        assertEquals(1528.0, p.metresPerPixel(51.34), 5.0)
    }

    @Test fun aPredictionIsOfItsPatchOnly() {
        // Worked out round Leipzig: Leipzig and Berlin are on the patch, Lisbon and Lima are not —
        // looking there, the prediction is asked for afresh.
        val p = Patch.around(51.34, 12.37, 6)
        assertTrue(p.holds(51.34, 12.37)); assertTrue(p.holds(52.52, 13.40))
        assertTrue(!p.holds(38.72, -9.14)); assertTrue(!p.holds(-12.05, -77.04))
        // Its own corners' inside, and just outside each edge.
        val c = p.corners()
        assertTrue(p.holds(c[0][1] - 0.01, c[0][0] + 0.01)); assertTrue(!p.holds(c[0][1] + 0.01, c[0][0] + 0.01)); assertTrue(!p.holds(c[0][1] - 0.01, c[0][0] - 0.01))
        // A patch across the date line holds both of its sides.
        val fiji = Patch.around(-17.7, 179.9, 6)
        assertTrue(fiji.holds(-17.7, 179.9)); assertTrue(fiji.holds(-17.7, -179.0)); assertTrue(!fiji.holds(-17.7, 0.0))
    }

    @Test fun aShiftIsASpeedAndAHeading() {
        // 20 pixels east in 30 minutes at 1.5 km a pixel: 60 km/h, heading east.
        motionSpeed(20f, 0f, 30f, 1500.0).let { (kmh, to) -> assertEquals(60f, kmh, 1e-3f); assertEquals(90f, to, 1e-3f) }
        // Up the picture is north; down and left is south-west.
        assertEquals(0f, motionSpeed(0f, -5f, 30f, 1500.0).second, 1e-3f)
        assertEquals("south-west", bearingWord(motionSpeed(-5f, 5f, 30f, 1500.0).second))
    }

    @Test fun tileAddressesWrapRoundTheWorld() {
        assertEquals("h/a/256/6/33/20/2/1_1.png", tileUrl("h/a/256/{z}/{x}/{y}/2/1_1.png", 6, 33, 20))
        assertEquals("6/63/5", tileUrl("{z}/{x}/{y}", 6, -1, 5)); assertEquals("6/0/5", tileUrl("{z}/{x}/{y}", 6, 64, 5))
    }

    // ── A held spot's name ──

    @Test fun aHeldSpotTakesTheNearestKnownName() {
        val known = listOf(Triple("Leipzig", 51.34, 12.37), Triple("Halle", 51.48, 11.97))
        assertEquals("Leipzig", nearName(51.345, 12.375, known))
        // About 11 km north of Leipzig's mark.
        assertEquals("11 km north of Leipzig", nearName(51.44, 12.37, known))
        assertEquals("Halle", nearName(51.48, 11.98, known))
        // Nothing known within reach: no name is made up.
        assertNull(nearName(48.14, 11.58, known)); assertNull(nearName(51.34, 12.37, emptyList()))
        assertEquals(0.0, kmBetween(51.34, 12.37, 51.34, 12.37), 1e-9); assertEquals(111.2, kmBetween(50.0, 10.0, 51.0, 10.0), 0.3)
    }

    // ── The year's rain, added up ──

    @Test fun rainAddsUpThroughEachYear() {
        // 2023 (a common year) 1 mm every day, 2024 (a leap year) 2 mm every day, 2026 only to 10 January.
        val days = generateSequence(LocalDate.of(2023, 1, 1)) { it.plusDays(1) }.takeWhile { it.year <= 2024 }.toList() +
            generateSequence(LocalDate.of(2026, 1, 1)) { it.plusDays(1) }.takeWhile { it <= LocalDate.of(2026, 1, 10) }.toList()
        fun arr(v: (LocalDate) -> Any) = days.joinToString(",", "[", "]") { v(it).toString() }
        val s = parseDaily("""{"daily":{"time":${arr { "\"$it\"" }},"temperature_2m_max":${arr { 10 }},"temperature_2m_min":${arr { 2 }},"precipitation_sum":${arr { if (it.year == 2024) 2 else 1 }}}}""")
        val by = cumulativeRain(s)
        assertEquals(setOf(2023, 2024, 2026), by.keys)
        assertEquals(1f, by.getValue(2023)[0], 0f); assertEquals(365f, by.getValue(2023)[SLOTS - 1], 0f); assertEquals(732f, by.getValue(2024)[SLOTS - 1], 0f)
        // 29 February in a common year carries the day before.
        val feb29 = slot(LocalDate.of(2024, 2, 29))
        assertEquals(59f, by.getValue(2023)[feb29], 0f); assertEquals(60f, by.getValue(2023)[feb29 + 1], 0f); assertEquals(120f, by.getValue(2024)[feb29], 0f)
        // This year is known to its last day and unknown after it.
        assertEquals(10f, by.getValue(2026)[9], 0f); assertTrue(by.getValue(2026)[10].isNaN())

        // The spread is of WHOLE years only: the median of 365 and 732 at the year's end, of 1 and 2 on 1 January.
        val q = cumulativeQuantiles(by.values)
        assertEquals(548.5f, q[2][SLOTS - 1], 1e-3f); assertEquals(1.5f, q[2][0], 1e-3f)
        assertTrue(q[0][SLOTS - 1] < q[4][SLOTS - 1])
        assertEquals(1, countBelow(15f, listOf(10f, 20f, Float.NaN)))
        assertNotNull(q)
    }
}
