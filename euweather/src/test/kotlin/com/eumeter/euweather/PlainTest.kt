package com.eumeter.euweather

import com.eumeter.euweather.core.Air
import com.eumeter.euweather.core.Day
import com.eumeter.euweather.core.Forecast
import com.eumeter.euweather.core.Hourly
import com.eumeter.euweather.core.Line
import com.eumeter.euweather.core.RainUnit
import com.eumeter.euweather.core.TempUnit
import com.eumeter.euweather.core.Units
import com.eumeter.euweather.core.WindUnit
import com.eumeter.euweather.core.dayLine
import com.eumeter.euweather.core.lineFigure
import com.eumeter.euweather.core.unitsFor
import com.eumeter.euweather.core.uvWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

/** The plain answers at the top of a place's page (core/Plain.kt) and the first run's units. Made-up hours; no network. */
class PlainTest {
    private val nan = Float.NaN
    private val t0 = LocalDateTime.of(2026, 11, 22, 0, 0)

    private fun forecast(n: Int = 48, chance: (Int) -> Float = { nan }, rain: (Int) -> Float = { 0f }, uv: Float = 3.4f): Forecast {
        val h = Hourly(
            time = List(n) { t0.plusHours(it.toLong()) },
            temp = FloatArray(n) { 5f + it % 24 }, feels = FloatArray(n) { 4f },
            rain = FloatArray(n) { rain(it) }, rainChance = FloatArray(n) { chance(it) },
            code = IntArray(n) { 3 }, wind = FloatArray(n) { 18f }, gusts = FloatArray(n) { 35f }, windDir = FloatArray(n) { 315f },
            cloud = FloatArray(n) { 80f }, pressure = FloatArray(n) { 1012.4f }, humidity = FloatArray(n) { 72f },
            dew = FloatArray(n) { 6f }, uv = FloatArray(n) { uv }, isDay = BooleanArray(n) { it % 24 in 8..16 },
        )
        val day = Day(LocalDate.of(2026, 11, 22), 3, 12f, 4f, 2.4f, 60f, t0.withHour(7).withMinute(41), t0.withHour(16).withMinute(12), 30f)
        return Forecast(ZoneId.of("UTC"), h, listOf(day), 0L)
    }

    private fun day(max: Float = 12f, min: Float = 4f, rain: Float = 2.4f, chance: Float = 60f) =
        Day(LocalDate.of(2026, 11, 22), 3, max, min, rain, chance, null, null, nan)

    @Test fun theDayInOneLine() {
        assertEquals("Today: high 12° · low 4° · rain 60% · 2.4 mm", dayLine(day(), "Today", Units()))
        // a wet day without a chance from the service: the amount alone, never "0%"
        assertEquals("Sat: high 12° · low 4° · rain 2.4 mm", dayLine(day(chance = nan), "Sat", Units()))
        // a chance worth saying with a dry amount: the chance alone
        assertEquals("Today: high 12° · low 4° · rain 30%", dayLine(day(rain = 0f, chance = 30f), "Today", Units()))
        assertEquals("Today: high 12° · low 4° · no rain", dayLine(day(rain = 0f, chance = 3f), "Today", Units()))
        // rain the forecast knows nothing of is not mentioned — unknown is not "no rain"
        assertEquals("Today: high 12° · low 4°", dayLine(day(rain = nan, chance = nan), "Today", Units()))
        assertEquals("", dayLine(day(max = nan, min = nan), "Today", Units()))
        assertEquals("Today: high 54° · low 39° · rain 60% · 0.09 in", dayLine(day(), "Today", Units(TempUnit.F, WindUnit.MPH, RainUnit.IN)))
    }

    @Test fun eachLineSaysItsFigureAtTheHour() {
        val f = forecast(chance = { if (it == 11) 70f else nan })
        fun fig(l: Line, of: com.eumeter.euweather.core.Forecast = f, air: Air? = null) = lineFigure(l, of, 10, 10f, Units(), air, null)
        assertEquals("6°", fig(Line.DEW))
        assertEquals("72%", fig(Line.HUMIDITY))
        assertEquals("18 / 35 km/h", fig(Line.WIND))           // wind / gusts, as the line is named
        assertEquals("3.4 moderate", fig(Line.UV))
        assertEquals("1012 hPa", fig(Line.PRESSURE))
        assertEquals("70%", fig(Line.CHANCE))                   // the chance of the hour starting at 10 is column 11
        // the air and the likely range not fetched: nothing said, never a made-up figure
        assertEquals("", fig(Line.AIR)); assertEquals("", fig(Line.SPREAD))
        val air = Air(FloatArray(48) { 42f }, FloatArray(48) { nan }, FloatArray(48) { nan }, FloatArray(48) { nan }, FloatArray(48) { nan })
        assertEquals("42 moderate", fig(Line.AIR, air = air))
        // what the forecast does not give is left out, never 0
        assertEquals("", fig(Line.UV, forecast(uv = nan)))
        assertEquals("", lineFigure(Line.DEW, f, -1, Float.NaN, Units(), null, null))
        assertEquals("extreme", uvWord(11f)); assertEquals("low", uvWord(0f))
    }

    @Test fun firstRunUnitsFollowTheCountry() {
        assertEquals(Units(TempUnit.F, WindUnit.MPH, RainUnit.IN), unitsFor(Locale.US))
        assertEquals(Units(TempUnit.C, WindUnit.MPH, RainUnit.MM), unitsFor(Locale.UK))
        assertEquals(Units(), unitsFor(Locale.GERMANY))
        assertEquals(Units(), unitsFor(Locale.CANADA))
        // a language without a country says nothing about units: metric
        assertEquals(Units(), unitsFor(Locale.ENGLISH))
    }

    @Test fun unitsFollowThePlacesZone() {
        assertEquals(Units(), com.eumeter.euweather.core.unitsForZone("Europe/Berlin"))
        assertEquals(Units(TempUnit.F, WindUnit.MPH, RainUnit.IN), com.eumeter.euweather.core.unitsForZone("America/Indiana/Indianapolis"))
        assertEquals(Units(TempUnit.F, WindUnit.MPH, RainUnit.IN), com.eumeter.euweather.core.unitsForZone("Pacific/Honolulu"))
        assertEquals(Units(TempUnit.C, WindUnit.MPH, RainUnit.MM), com.eumeter.euweather.core.unitsForZone("Europe/London"))
        assertEquals(Units(), com.eumeter.euweather.core.unitsForZone("America/Toronto"))
        assertEquals(Units(), com.eumeter.euweather.core.unitsForZone("Europe/Dublin"))
        assertEquals(null, com.eumeter.euweather.core.unitsForZone("UTC"))
        assertEquals(null, com.eumeter.euweather.core.unitsForZone("Etc/GMT+2"))
        assertEquals(null, com.eumeter.euweather.core.unitsForZone(null))
    }
}
