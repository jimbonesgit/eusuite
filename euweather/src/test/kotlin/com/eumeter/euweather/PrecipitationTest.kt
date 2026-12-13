package com.eumeter.euweather

import com.eumeter.euweather.core.Day
import com.eumeter.euweather.core.Fall
import com.eumeter.euweather.core.Forecast
import com.eumeter.euweather.core.Hourly
import com.eumeter.euweather.core.OpenMeteo
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.RainUnit
import com.eumeter.euweather.core.TempUnit
import com.eumeter.euweather.core.Units
import com.eumeter.euweather.core.WindUnit
import com.eumeter.euweather.core.alertsDue
import com.eumeter.euweather.core.dayDetail
import com.eumeter.euweather.core.dayFallWord
import com.eumeter.euweather.core.dayLine
import com.eumeter.euweather.core.fall
import com.eumeter.euweather.core.fallAmount
import com.eumeter.euweather.core.fallOf
import com.eumeter.euweather.core.hourFall
import com.eumeter.euweather.core.parseForecast
import com.eumeter.euweather.core.phrase
import com.eumeter.euweather.core.snowShare
import com.eumeter.euweather.core.snowWater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * NOT EVERYTHING THAT FALLS IS RAIN (Jim, 2026-11-26: "is it treating all
 * precipitation as rain or actually would show snow and others properly?").
 * Snow, rain and snow together, freezing rain, drizzle, showers and hail are
 * named as such, and snow is given in its own depth. Made-up hours; no network.
 */
class PrecipitationTest {
    private val nan = Float.NaN
    private val t0 = LocalDateTime.of(2026, 12, 3, 0, 0)
    private fun clock(t: LocalDateTime) = "%02d:%02d".format(t.hour, t.minute)

    /** 48 hours, dry but for hours 3..5 (the hours ENDING then), which carry [mm], [code] and [cm]. */
    private fun forecast(mm: Float, code: Int, cm: Float, snowGiven: Boolean = true): Forecast {
        val n = 48
        val wet = 3..5
        val h = Hourly(
            time = List(n) { t0.plusHours(it.toLong()) },
            temp = FloatArray(n) { -1f }, feels = FloatArray(n) { -4f },
            rain = FloatArray(n) { if (it in wet) mm else 0f }, rainChance = FloatArray(n) { 80f },
            code = IntArray(n) { if (it in wet) code else 3 }, wind = FloatArray(n) { 10f }, gusts = FloatArray(n) { 20f }, windDir = FloatArray(n) { 0f },
            cloud = FloatArray(n) { 100f }, pressure = FloatArray(n) { 1005f }, humidity = FloatArray(n) { 90f },
            dew = FloatArray(n) { -2f }, uv = FloatArray(n) { 0f }, isDay = BooleanArray(n) { it % 24 in 8..16 },
            snow = if (snowGiven) FloatArray(n) { if (it in wet) cm else 0f } else FloatArray(n) { nan },
        )
        val day = Day(t0.toLocalDate(), code, 1f, -3f, mm * 3, 80f, null, null, 20f, if (snowGiven) cm * 3 else nan)
        return Forecast(ZoneId.of("UTC"), h, listOf(day), 0L)
    }

    @Test fun snowsWaterIsTheServicesRatio() {
        // Open-Meteo: 7 cm of fresh snow = 10 mm of water
        assertEquals(10f, snowWater(7f), 1e-4f)
        assertEquals(0f, snowWater(nan), 0f)
        assertEquals(1f, snowShare(10f, 7f), 1e-4f)
        assertEquals(0.5f, snowShare(10f, 3.5f), 1e-4f)
        assertTrue(snowShare(0f, 1f).isNaN() && snowShare(2f, nan).isNaN())
    }

    @Test fun eachKindIsNamed() {
        assertEquals(Fall.HAIL, fallOf(96, nan)); assertEquals(Fall.HAIL, fallOf(99, 0f))
        assertEquals(Fall.THUNDER, fallOf(95, nan))
        assertEquals(Fall.FREEZING_RAIN, fallOf(66, nan)); assertEquals(Fall.FREEZING_RAIN, fallOf(67, 0f))
        assertEquals(Fall.FREEZING_DRIZZLE, fallOf(56, nan))
        assertEquals(Fall.DRIZZLE, fallOf(53, 0f))
        assertEquals(Fall.SHOWERS, fallOf(81, 0f))
        assertEquals(Fall.RAIN, fallOf(63, 0f))
        // snow by its code where no snowfall is given; by the share of the water where it is
        assertEquals(Fall.SNOW, fallOf(73, nan))
        assertEquals(Fall.SNOW, fallOf(63, 1f))                  // the code says rain, the amounts snow
        assertEquals(Fall.MIXED, fallOf(63, 0.5f))               // half the water as snow: rain and snow
        assertEquals(Fall.MIXED, fallOf(73, 0.05f))              // a snow code over water that is nearly all rain
        assertEquals(Fall.SNOW_GRAINS, fallOf(77, 1f))
        assertEquals(Fall.SNOW_SHOWERS, fallOf(86, nan))
    }

    @Test fun theSentenceSaysSnowAndItsDepth() {
        // 2.1 cm an hour, all of it snow (3 mm of water): "snow", from the hour it starts
        val snow = forecast(3f, 73, 2.1f)
        assertEquals(Fall.SNOW, snow.hourly.fall(3))
        assertEquals("Overcast, snow from 02:00", phrase(snow, 0, 240, ::clock))
        assertEquals("Snow until 05:00", phrase(snow, 2, 0, ::clock))     // (a day turning at midnight: at 04:00, 05:00 would be "tomorrow")
        assertEquals("Overcast, heavy snow from 02:00", phrase(forecast(6f, 75, 4.2f), 0, 240, ::clock))
        // the amount where it is said: snow in cm, never "mm of rain"
        assertEquals("2.1 cm snow", hourFall(snow.hourly, 3, Units()))
        assertEquals("0.8 in snow", hourFall(snow.hourly, 3, Units(TempUnit.F, WindUnit.MPH, RainUnit.IN)))
        // a dry hour says nothing
        assertNull(hourFall(snow.hourly, 10, Units()))
    }

    @Test fun rainAndSnowTogetherFreezingRainAndHail() {
        val mixed = forecast(4f, 63, 1.4f)                  // 2 mm of the 4 as snow
        assertEquals("Overcast, rain and snow from 02:00", phrase(mixed, 0, 240, ::clock))
        assertEquals("4.0 mm with 1.4 cm snow", hourFall(mixed.hourly, 4, Units()))
        assertEquals("Overcast, freezing rain from 02:00", phrase(forecast(1f, 66, 0f), 0, 240, ::clock))
        assertEquals("Overcast, freezing drizzle from 02:00", phrase(forecast(0.3f, 56, 0f), 0, 240, ::clock))
        assertEquals("Overcast, thunderstorms with hail from 02:00", phrase(forecast(8f, 96, 0f), 0, 240, ::clock))
        assertEquals("Overcast, light showers from 02:00", phrase(forecast(0.6f, 80, 0f), 0, 240, ::clock))
        // plain rain is as it was
        assertEquals("Overcast, rain from 02:00", phrase(forecast(1f, 63, 0f), 0, 240, ::clock))
        assertEquals("1.0 mm", hourFall(forecast(1f, 63, 0f).hourly, 3, Units()))
    }

    @Test fun aKeptForecastWithoutSnowfallStillReadsItsCodes() {
        // answers kept before snowfall was asked for: the codes alone, the amount as water
        val old = forecast(3f, 73, 0f, snowGiven = false)
        assertEquals("Overcast, snow from 02:00", phrase(old, 0, 240, ::clock))
        assertEquals("3.0 mm", hourFall(old.hourly, 3, Units()))
    }

    @Test fun theDayLineAndTheDayDetail() {
        val snow = forecast(3f, 73, 2.1f)
        assertEquals("snow", dayFallWord(snow.days[0]))
        assertEquals("Today: high 1° · low -3° · snow 80% · 6.3 cm snow", dayLine(snow.days[0], "Today", Units()))
        val mixed = forecast(4f, 63, 1.4f)
        assertEquals("Today: high 1° · low -3° · rain and snow 80% · 12.0 mm with 4.2 cm snow", dayLine(mixed.days[0], "Today", Units()))
        val d = dayDetail(snow, snow.days[0].date)!!
        assertEquals("snow", d.kind); assertEquals(6.3f, d.snow, 1e-4f); assertEquals(2.1f, d.snowPeak, 1e-4f)
        assertEquals("rain", dayDetail(forecast(1f, 63, 0f), t0.toLocalDate())!!.kind)
    }

    // 2026-12-08, second pass: an hour's rain is the hour ENDING then, so a day is the hours ending 01:00 to midnight
    @Test fun aDaysWetHoursAreItsOwnNotTheEveningBefores() {
        val f = forecast(0f, 3, 0f)
        f.hourly.rain[0] = 5f      // fell 23:00 to midnight the evening BEFORE the first day
        f.hourly.rain[24] = 2f     // fell 23:00 to midnight of the first day itself
        val d = dayDetail(f, t0.toLocalDate())!!
        assertEquals(1, d.wetHours)
        assertEquals(2f, d.rainPeak, 1e-4f)
        assertEquals(t0.plusHours(23), d.rainPeakFrom)
    }

    @Test fun amounts() {
        val u = Units()
        assertEquals("1.2 mm", fallAmount(1.2f, nan, u))
        assertEquals("1.2 mm", fallAmount(1.2f, 0f, u))
        assertEquals("12 cm snow", fallAmount(17f, 12f, u))
        assertEquals("", fallAmount(nan, 1f, u))
    }

    @Test fun theWidgetsLineAndTheNotice() {
        val snow = forecast(3f, 73, 2.1f)
        assertEquals("Next 6 h: 6.3 cm snow", rainAheadText(snow, 0, Units()))
        val a = alertsDue(snow, 1, rain = true, frost = false, conditions = emptyList(), units = Units(), clock = ::clock)
        assertEquals("Snow from 02:00", a.single().title)
    }

    @Test fun snowfallIsAskedAndRead() {
        val url = OpenMeteo.forecastUrl(Place("X", "", 46.0, 7.0))
        assertTrue(url.contains("snowfall") && url.contains("snowfall_sum"))
        val json = """{"timezone":"UTC","hourly":{"time":["2026-12-03T00:00","2026-12-03T01:00"],"precipitation":[0,2.0],"snowfall":[0,1.4],"weather_code":[3,73]},
            "daily":{"time":["2026-12-03"],"precipitation_sum":[2.0],"snowfall_sum":[1.4],"weather_code":[73]}}"""
        val f = parseForecast(json, 0L)
        assertEquals(1.4f, f.hourly.snow[1], 1e-4f)
        assertEquals(1.4f, f.days[0].snow, 1e-4f)
        assertEquals(LocalDate.of(2026, 12, 3), f.days[0].date)
        // an answer without the column: unknown, never 0
        val older = parseForecast("""{"timezone":"UTC","hourly":{"time":["2026-12-03T00:00"],"precipitation":[1.0]}}""", 0L)
        assertTrue(older.hourly.snow[0].isNaN())
    }
}
