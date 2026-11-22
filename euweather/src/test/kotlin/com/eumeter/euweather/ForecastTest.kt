package com.eumeter.euweather

import com.eumeter.euweather.core.ALERT_CONDITION
import com.eumeter.euweather.core.ALERT_FROST
import com.eumeter.euweather.core.ALERT_RAIN
import com.eumeter.euweather.core.Condition
import com.eumeter.euweather.core.Day
import com.eumeter.euweather.core.DaySky
import com.eumeter.euweather.core.Forecast
import com.eumeter.euweather.core.Hourly
import com.eumeter.euweather.core.Sky
import com.eumeter.euweather.core.daySky
import com.eumeter.euweather.core.archiveUrl
import com.eumeter.euweather.core.AROUND_NAMES
import com.eumeter.euweather.core.aroundGrid
import com.eumeter.euweather.core.aroundUrl
import com.eumeter.euweather.core.monthUsual
import com.eumeter.euweather.core.monthYears
import com.eumeter.euweather.core.onThisDay
import com.eumeter.euweather.core.parseAround
import com.eumeter.euweather.core.records
import com.eumeter.euweather.core.trendPerDecade
import com.eumeter.euweather.core.YearStat
import com.eumeter.euweather.core.monthly
import com.eumeter.euweather.core.normals
import com.eumeter.euweather.core.parseDaily
import com.eumeter.euweather.core.slot
import com.eumeter.euweather.core.soFar
import com.eumeter.euweather.core.yearOf
import com.eumeter.euweather.core.yearStats
import com.eumeter.euweather.core.Model
import com.eumeter.euweather.core.alertsDue
import com.eumeter.euweather.core.modelsUrl
import com.eumeter.euweather.core.parseModels
import com.eumeter.euweather.core.OpenMeteo
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.RainUnit
import com.eumeter.euweather.core.TempUnit
import com.eumeter.euweather.core.Units
import com.eumeter.euweather.core.WindUnit
import com.eumeter.euweather.core.at
import com.eumeter.euweather.core.compass
import com.eumeter.euweather.core.parseForecast
import com.eumeter.euweather.core.phrase
import com.eumeter.euweather.core.roundCoord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * The service's answer is written here BY HAND to its documented shape
 * (iso8601 local times, `timezone=auto`, nulls where a model has no value) —
 * nothing in these tests touches the network.
 */
class ForecastTest {

    /** [hours] hours from 2026-11-13T00:00, raining where [rain] says, code 3 unless wet. */
    private fun answer(hours: Int = 48, temp: (Int) -> Double = { 5.0 + it % 24 * 0.5 }, rain: (Int) -> Double? = { 0.0 }): String {
        fun arr(v: (Int) -> Any?) = (0 until hours).joinToString(",", "[", "]") { v(it)?.toString() ?: "null" }
        fun time(i: Int) = "\"" + LocalDateTime.of(2026, 11, 13, 0, 0).plusHours(i.toLong()).toString() + "\""
        return """
        {"latitude":51.34,"longitude":12.38,"utc_offset_seconds":3600,"timezone":"Europe/Berlin","timezone_abbreviation":"CET",
         "hourly":{"time":${arr(::time)},
           "temperature_2m":${arr(temp)},
           "apparent_temperature":${arr { 3.0 }},
           "precipitation":${arr(rain)},
           "precipitation_probability":${arr { if (it < 40) 20 else null }},
           "weather_code":${arr { val r = rain(it); if (r != null && r >= 0.1) 61 else 3 }},
           "wind_speed_10m":${arr { 12.0 }}, "wind_gusts_10m":${arr { 25.0 }}, "wind_direction_10m":${arr { 315 }},
           "cloud_cover":${arr { 80 }}, "pressure_msl":${arr { 1013.2 }}, "relative_humidity_2m":${arr { 70 }},
           "dew_point_2m":${arr { 1.0 }}, "is_day":${arr { if (it % 24 in 8..16) 1 else 0 }}},
         "daily":{"time":["2026-11-13","2026-11-14"],"weather_code":[61,3],
           "temperature_2m_max":[16.5,14.0],"temperature_2m_min":[5.0,4.0],"precipitation_sum":[2.4,0.0],
           "precipitation_probability_max":[80,null],"sunrise":["2026-11-13T07:21","2026-11-14T07:23"],
           "sunset":["2026-11-13T16:20","2026-11-14T16:19"],"wind_speed_10m_max":[25.0,18.0]}}
        """.trimIndent()
    }

    private fun forecast(rain: (Int) -> Double? = { 0.0 }): Forecast = parseForecast(answer(rain = rain), 0L)
    private val clock: (LocalDateTime) -> String = { String.format("%02d:00", it.hour) }

    @Test fun parsesColumnsAndDays() {
        val f = forecast()
        assertEquals(48, f.hourly.size)
        assertEquals(ZoneId.of("Europe/Berlin"), f.zone)
        assertEquals(LocalDateTime.of(2026, 11, 13, 5, 0), f.hourly.time[5])
        assertEquals(7.5f, f.hourly.temp[5], 0.001f)
        assertTrue(f.hourly.isDay[10]); assertFalse(f.hourly.isDay[20])
        assertEquals(2, f.days.size)
        assertEquals(LocalDate.of(2026, 11, 13), f.days[0].date)
        assertEquals(LocalDateTime.of(2026, 11, 13, 7, 21), f.days[0].sunrise)
        assertEquals(24, f.indexOfDay(LocalDate.of(2026, 11, 14)))
    }

    @Test fun unknownIsNaNNotZero() {
        val f = forecast()
        assertEquals(20f, f.hourly.rainChance[0], 0f)
        assertTrue(f.hourly.rainChance[45].isNaN())          // a null in the column
        assertTrue(f.hourly.uv.all { it.isNaN() })           // a column the answer left out
        assertTrue(f.days[1].rainChance.isNaN())
    }

    /** A day row's chance of rain, beside its mm: the service's daily precipitation_probability_max, from the answer (a fixture, no network). */
    @Test fun dayRowChanceOfRain() {
        val f = forecast()
        assertEquals(80f, f.days[0].rainChance, 0f)
        assertEquals("80%", com.eumeter.euweather.core.dayChance(f.days[0].rainChance))
        assertEquals("", com.eumeter.euweather.core.dayChance(f.days[1].rainChance))   // not given: nothing, never "0%"
        assertEquals("", com.eumeter.euweather.core.dayChance(9.4f))                   // under 10%: not shown
        assertEquals("10%", com.eumeter.euweather.core.dayChance(9.6f))
        assertEquals("100%", com.eumeter.euweather.core.dayChance(100f))
    }

    /** Settings › Chance of rain: from what chance the rows show it (Always / 10 / 20 / 30 / 50 %; 10 by default). */
    @Test fun dayRowChanceFollowsTheSetting() {
        fun dayChance(v: Float, from: Int) = com.eumeter.euweather.core.dayChance(v, from)
        assertEquals(listOf(0, 10, 20, 30, 50), com.eumeter.euweather.core.DAY_CHANCE_CHOICES)
        assertEquals(10, com.eumeter.euweather.core.DAY_CHANCE_DEFAULT)
        assertEquals("0%", dayChance(0f, 0))           // Always: every chance the service gave, 0% included
        assertEquals("4%", dayChance(4f, 0))
        assertEquals("", dayChance(Float.NaN, 0))     // …but never one it didn't give
        assertEquals("", dayChance(29.4f, 30))
        assertEquals("30%", dayChance(29.6f, 30))
        assertEquals("", dayChance(49f, 50))
        assertEquals("50%", dayChance(50f, 50))
        assertEquals("Always", com.eumeter.euweather.core.dayChanceChoice(0))
        assertEquals("20%", com.eumeter.euweather.core.dayChanceChoice(20))
    }

    @Test fun indexAtFollowsThePlacesClock() {
        val f = forecast()
        val halfPastThree = LocalDateTime.of(2026, 11, 13, 3, 30).atZone(ZoneId.of("Europe/Berlin")).toInstant().toEpochMilli()
        assertEquals(3.5f, f.indexAt(halfPastThree), 0.001f)
        assertEquals(6.75f, f.hourly.temp.at(3.5f), 0.001f)
        assertTrue(f.indexAt(halfPastThree - 86_400_000L).isNaN())
        assertTrue(f.indexAt(halfPastThree + 30L * 86_400_000L).isNaN())
    }

    @Test fun serviceRefusalIsAnError() {
        val e = runCatching { parseForecast("""{"error":true,"reason":"Latitude must be in range of -90 to 90°"}""", 0L) }.exceptionOrNull()
        assertTrue(e is IllegalStateException && e.message!!.contains("Latitude"))
    }

    // rain[i] is the hour ENDING at i, so "raining now (10:xx)" is rain[11].
    @Test fun phraseRainingUntil() {
        val f = forecast { if (it in 9..14) 0.3 else 0.0 }      // falls 08:00–14:00
        assertEquals("Light rain until 14:00", phrase(f, 10, clock))
    }

    @Test fun phraseOneDryHourIsNotTheEnd() {
        val f = forecast { if (it in 9..12 || it in 14..16) 1.0 else 0.0 }   // a gap 12:00–13:00
        assertEquals("Rain until 16:00", phrase(f, 10, clock))
    }

    @Test fun phraseDryThenRain() {
        val f = forecast { if (it in 22..23) 5.0 else 0.0 }     // starts 21:00
        assertEquals("Overcast, heavy rain from 21:00", phrase(f, 10, clock))
    }

    @Test fun phraseTomorrowIsSaid() {
        val f = forecast { if (it == 28) 1.0 else 0.0 }         // 03:00–04:00 next day
        // the person's day turns at 04:00 (the family's day, eu-common FamilyDay): 03:00 tonight is still today
        assertEquals("Overcast, rain from 03:00", phrase(f, 10, 4 * 60, clock))
        // someone whose day turns at midnight
        assertEquals("Overcast, rain from tomorrow 03:00", phrase(f, 10, 0, clock))
        val later = forecast { if (it == 30) 1.0 else 0.0 }     // 05:00–06:00 next day
        assertEquals("Overcast, rain from tomorrow 05:00", phrase(later, 10, 4 * 60, clock))
    }

    @Test fun phrasePlainWhenNothingComes() {
        assertEquals("Overcast", phrase(forecast(), 10, clock))
        assertEquals("", phrase(forecast(), -1, clock))
    }

    // ── Your conditions ──

    @Test fun conditionHoldsOnlyOnKnownGoodHours() {
        // temp = 5 + hour/2: 8° at 06:00, 12° at 14:00. Day is 08–16. Rain falls 11:00–13:00.
        val f = forecast { if (it in 12..13) 1.0 else 0.0 }
        val c = Condition("r", "Run", tempMin = 8f, tempMax = 12f, dry = true, daylight = true)
        assertFalse(c.holds(f.hourly, 5))            // 7.5°: too cold
        assertFalse(c.holds(f.hourly, 6))            // 8° but dark
        assertTrue(c.holds(f.hourly, 8)); assertTrue(c.holds(f.hourly, 10))
        assertFalse(c.holds(f.hourly, 11)); assertFalse(c.holds(f.hourly, 12))   // wet
        assertTrue(c.holds(f.hourly, 13)); assertTrue(c.holds(f.hourly, 14))
        assertFalse(c.holds(f.hourly, 15))           // 12.5°: too warm
        assertFalse(c.holds(f.hourly, 47))           // the last hour's rain is unknown: no promise
        assertEquals(listOf(8..10, 13..14), c.windows(f.hourly, 0, 23))
        assertEquals(listOf(8..10), c.copy(minHours = 3).windows(f.hourly, 0, 23))
        // Cut to the view, but judged whole: 9..10 is still the three-hour window.
        assertEquals(listOf(9..10), c.copy(minHours = 3).windows(f.hourly, 9, 23))
        assertEquals("8–12°, dry, daylight", c.summary(Units()))
        assertEquals("wind under 12 mph", Condition("x", "x", dry = false, windMax = 20f).summary(Units(wind = WindUnit.MPH)))
        assertEquals(c, Condition.fromJson(org.json.JSONObject(c.toJson().toString())))
        val bare = Condition("x", "x", dry = false)
        assertEquals(bare, Condition.fromJson(org.json.JSONObject(bare.toJson().toString())))
    }

    @Test fun aDayNamesEveryWindowThatStartsInItAndIsStillToCome() {
        val d13 = LocalDate.of(2026, 11, 13); val d14 = d13.plusDays(1)
        val day: (LocalDate) -> String = { "D${it.dayOfMonth}" }
        // Holds 00:00–01:00, then from 21:00 across midnight to 01:00, then 06:00–09:00 and 13:00–17:00 the next day.
        val good = setOf(0, 21, 22, 23, 24, 30, 31, 32, 37, 38, 39, 40)
        val f = parseForecast(answer(temp = { if (it in good) 10.0 else 30.0 }), 0L)
        val c = Condition("r", "run", tempMin = 5f, tempMax = 15f, dry = false)
        assertEquals(listOf(0..0, 21..24, 30..32, 37..40), c.windows(f.hourly))
        // Before anything is over (now unknown): each window under the day it STARTS in, the end past midnight said plainly.
        assertEquals("00:00–01:00, 21:00–01:00", c.dayText(f.hourly, d13, -1, clock, day))
        assertEquals("06:00–09:00, 13:00–17:00", c.dayText(f.hourly, d14, -1, clock, day))
        // 10:07: the window that closed at 01:00 this morning is gone.
        assertEquals("21:00–01:00", c.dayText(f.hourly, d13, 10, clock, day))
        // 22:07, inside the window: it is today's, from now — and not also tomorrow's 00:00–01:00.
        assertEquals("now–01:00", c.dayText(f.hourly, d13, 22, clock, day))
        assertEquals("06:00–09:00, 13:00–17:00", c.dayText(f.hourly, d14, 22, clock, day))
        // 00:20 the next day, its last hour: now it is that day's.
        assertEquals("now–01:00, 06:00–09:00, 13:00–17:00", c.dayText(f.hourly, d14, 24, clock, day))
        // 07:10: one open, one to come; 10:00: only the afternoon; 18:00: nothing left, nothing said.
        assertEquals("now–09:00, 13:00–17:00", c.dayText(f.hourly, d14, 31, clock, day))
        assertEquals("13:00–17:00", c.dayText(f.hourly, d14, 34, clock, day))
        assertEquals(null, c.dayText(f.hourly, d14, 42, clock, day))
        assertEquals(null, c.dayText(f.hourly, d13, 42, clock, day))
        // The shortest window is judged on the whole run, not on what is left of it.
        assertEquals("now–01:00", c.copy(minHours = 4).dayText(f.hourly, d13, 23, clock, day))
        assertEquals("13:00–17:00", c.copy(minHours = 4).dayText(f.hourly, d14, 23, clock, day))   // 06:00–09:00 is too short
    }

    @Test fun aWindowLongerThanADaySaysWhichDayItEnds() {
        val day: (LocalDate) -> String = { "D${it.dayOfMonth}" }
        val d13 = LocalDate.of(2026, 11, 13)
        val c = Condition("r", "run", tempMin = 5f, tempMax = 15f, dry = false)
        // 20:00 on the 13th to 14:00 on the 15th.
        val long = parseForecast(answer(hours = 72, temp = { if (it in 20..61) 10.0 else 30.0 }), 0L)
        assertEquals("20:00–D15 14:00", c.dayText(long.hourly, d13, 3, clock, day))
        assertEquals(null, c.dayText(long.hourly, d13.plusDays(1), 3, clock, day))
        // 02:00 on the 13th to 03:00 on the 14th: 25 hours, so "02:00–03:00" would read as one hour.
        val day25 = parseForecast(answer(temp = { if (it in 2..26) 10.0 else 30.0 }), 0L)
        assertEquals("02:00–D14 03:00", c.dayText(day25.hourly, d13, 0, clock, day))
        // Running off the end of the forecast: the end is left open, as in what is told.
        val open = parseForecast(answer(temp = { if (it >= 40) 10.0 else 30.0 }), 0L)
        assertEquals("16:00–", c.dayText(open.hourly, d13.plusDays(1), 3, clock, day))
    }

    // ── What is told ──

    @Test fun rainIsToldTwoHoursAheadOnceDry() {
        val f = forecast { if (it in 13..15) 0.3 else 0.0 }        // falls 12:00–15:00
        assertTrue(alertsDue(f, 8, true, false, emptyList(), Units(), clock).isEmpty())     // 4 h off: too far
        val a = alertsDue(f, 10, true, false, emptyList(), Units(), clock).single()
        assertEquals(ALERT_RAIN, a.kind)
        assertEquals("Light rain from 12:00", a.title)
        assertEquals("Until about 15:00.", a.text)
        assertEquals(LocalDateTime.of(2026, 11, 13, 12, 0), a.at)
        assertTrue(alertsDue(f, 12, true, false, emptyList(), Units(), clock).isEmpty())    // already raining
        assertTrue(alertsDue(f, 10, false, false, emptyList(), Units(), clock).isEmpty())   // not asked for
    }

    @Test fun frostIsToldFromTheAfternoonForTheNightAhead() {
        val cold = parseForecast(answer(temp = { if (it == 29) -2.4 else 3.0 }), 0L)          // 05:00 tomorrow
        assertTrue(alertsDue(cold, 10, false, true, emptyList(), Units(), clock).isEmpty())  // morning: not yet
        val a = alertsDue(cold, 16, false, true, emptyList(), Units(), clock).single()
        assertEquals(ALERT_FROST, a.kind)
        assertEquals("2026-11-13", a.key)
        assertEquals("Down to -2° around 05:00.", a.text)
        // Frost the night AFTER is not tonight's.
        val later = parseForecast(answer(temp = { if (it == 40) -5.0 else 3.0 }), 0L)
        assertTrue(alertsDue(later, 16, false, true, emptyList(), Units(), clock).isEmpty())
    }

    @Test fun aConditionTellsWhenItsWindowOpens() {
        val f = forecast()
        val c = Condition("r", "Run", tempMin = 10f, tempMax = 12f, dry = true, notify = true)   // 10:00–15:00
        assertTrue(alertsDue(f, 5, false, false, listOf(c), Units(), clock).isEmpty())
        val a = alertsDue(f, 8, false, false, listOf(c), Units(), clock).single()
        assertEquals(ALERT_CONDITION, a.kind)
        assertEquals("Run: 10:00–15:00", a.title)
        assertEquals("r@2026-11-13T10:00", a.key)
        assertEquals(a.key, alertsDue(f, 10, false, false, listOf(c), Units(), clock).single().key)   // same window, same event
        assertTrue(alertsDue(f, 12, false, false, listOf(c), Units(), clock).isEmpty())                 // well under way: not news
        assertTrue(alertsDue(f, 8, false, false, listOf(c.copy(notify = false)), Units(), clock).isEmpty())
    }

    // ── Other models ──

    @Test fun modelColumnsLandOnTheForecastsHours() {
        val f = forecast()
        // The comparison starts three hours into the forecast and carries one model the answer lacks.
        val json = """{"hourly":{"time":["2026-11-13T03:00","2026-11-13T04:00","2026-11-13T05:00","2030-01-01T00:00"],
            "temperature_2m_icon_seamless":[1.5,null,2.5,9.0],"precipitation_icon_seamless":[0.0,0.2,0.0,0.0],
            "temperature_2m_gfs_seamless":[3.0,3.5,4.0,9.0]}}"""
        val runs = parseModels(json, listOf(Model.ICON, Model.GFS, Model.ECMWF), f)
        assertEquals(3, runs.size)
        assertEquals(48, runs[0].temp.size)
        assertTrue(runs[0].temp[2].isNaN()); assertEquals(1.5f, runs[0].temp[3], 0f); assertTrue(runs[0].temp[4].isNaN()); assertEquals(2.5f, runs[0].temp[5], 0f)
        assertEquals(0.2f, runs[0].rain[4], 0.0001f)
        assertEquals(4.0f, runs[1].temp[5], 0f); assertTrue(runs[1].rain.all { it.isNaN() })
        assertFalse(runs[2].known)                                    // absent model: unknown, not an error
        // One model asked for: the bare column name.
        val one = parseModels("""{"hourly":{"time":["2026-11-13T00:00"],"temperature_2m":[7.0]}}""", listOf(Model.GFS), f)
        assertEquals(7.0f, one.single().temp[0], 0f)
        assertTrue(parseModels("{}", listOf(Model.GFS), f).isEmpty())
        assertTrue(modelsUrl(Place("x", "", 51.34, 12.37), listOf(Model.ICON, Model.GFS)).contains("&models=icon_seamless,gfs_seamless&"))
    }

    // ── A chosen model ──

    @Test fun aChosenModelsColumnsReadEitherWay() {
        val bare = """{"timezone":"UTC","hourly":{"time":["2026-11-13T00:00","2026-11-13T01:00"],"temperature_2m":[4.0,5.0]}}"""
        val suffixed = """{"timezone":"UTC","hourly":{"time":["2026-11-13T00:00","2026-11-13T01:00"],"temperature_2m_icon_seamless":[4.0,5.0],"weather_code_icon_seamless":[3,61]}}"""
        assertEquals(5f, parseForecast(bare, 0L, Model.ICON).hourly.temp[1], 0f)
        val f = parseForecast(suffixed, 0L, Model.ICON)
        assertEquals(5f, f.hourly.temp[1], 0f); assertEquals(61, f.hourly.code[1])
        assertTrue(parseForecast(suffixed, 0L).hourly.temp[1].isNaN())      // not asked of that model: not guessed at
        assertTrue(OpenMeteo.forecastUrl(Place("x", "", 1.0, 2.0), Model.ICON).endsWith("&models=icon_seamless"))
        assertFalse(OpenMeteo.forecastUrl(Place("x", "", 1.0, 2.0)).contains("models="))
    }

    // ── Around here ──

    @Test fun aroundIsNinePointsAHundredKilometresApart() {
        val p = Place("x", "", 60.0, 10.0)
        val (lats, lons) = aroundGrid(p)
        assertEquals(60.0, lats[1], 0.0); assertEquals(10.0, lons[1], 0.0)
        // 100 km: 0.9° of latitude, and twice that in longitude at 60°N.
        assertEquals(0.90, lats[0] - 60.0, 0.011); assertEquals(1.80, lons[2] - 10.0, 0.021)
        val url = aroundUrl(p)
        val asked = url.substringAfter("latitude=").substringBefore("&").split(",")
        assertEquals(9, asked.size)
        assertTrue(asked.all { it.substringAfter(".").length == 2 })            // rounded like everything sent
        assertEquals(listOf("NW", "N", "NE", "W", "Here", "E", "SW", "S", "SE"), AROUND_NAMES)
        assertTrue(url.contains("timezone=GMT")); assertTrue(url.contains("forecast_days=2"))
    }

    @Test fun aroundReadsThePointsInTheOrderAsked() {
        val p = Place("x", "", 50.0, 10.0)
        val json = (0 until 9).joinToString(",", "[", "]") { i ->
            """{"hourly":{"time":["2026-11-13T00:00","2026-11-13T01:00"],"temperature_2m":[$i,null],"precipitation":[0.0,${i * 0.1}],
               "weather_code":[${if (i == 3) 61 else 3},null],"wind_speed_10m":[10,10],"wind_direction_10m":[270,270]}}"""
        }
        val a = parseAround(json, p, 7L)
        assertEquals(2, a.time.size); assertEquals(7L, a.fetchedAt)
        assertEquals(4f, a.temp[4][0], 0f); assertTrue(a.temp[4][1].isNaN())      // "Here" is the middle point
        assertEquals(61, a.code[3][0]); assertEquals(-1, a.code[3][1])
        assertEquals(0.8f, a.rain[8][1], 0.001f)
        assertTrue(runCatching { parseAround("[]", p, 0L) }.isFailure)
        assertTrue(runCatching { parseAround("""{"error":true,"reason":"no"}""", p, 0L) }.isFailure)
    }

    // ── Past years ──

    /** Two whole years: 10° highs / 2° lows, a degree warmer in the second; 1 mm every day. */
    private fun twoYears(): String {
        val days = generateSequence(LocalDate.of(2023, 1, 1)) { it.plusDays(1) }.takeWhile { it.year <= 2024 }.toList()
        fun arr(v: (LocalDate) -> Any) = days.joinToString(",", "[", "]") { v(it).toString() }
        return """{"daily":{"time":${arr { "\"$it\"" }},"temperature_2m_max":${arr { if (it.year == 2023) 10.0 else 11.0 }},
            "temperature_2m_min":${arr { if (it.year == 2023) 2.0 else 3.0 }},"precipitation_sum":${arr { 1.0 }}}}"""
    }

    @Test fun whatIsUsualIsTheAverageOfTheYears() {
        val s = parseDaily(twoYears())
        assertEquals(731, s.size)
        assertEquals(slot(LocalDate.of(2023, 3, 1)), slot(LocalDate.of(2024, 3, 1)))      // leap or not, the same slot
        val n = normals(s)!!
        assertEquals(2023, n.firstYear); assertEquals(2024, n.lastYear)
        assertEquals(10.5f, n.max[100], 0.01f); assertEquals(2.5f, n.min[200], 0.01f); assertEquals(1f, n.rain[300], 0.01f)
        assertFalse(n.max[59].isNaN())                                                    // 29 Feb: one sample, smoothed in
        assertEquals(31f, monthly(n.rain)[0], 0.01f); assertEquals(29f, monthly(n.rain)[1], 0.01f)
        val stats = yearStats(s)
        assertEquals(listOf(2023, 2024), stats.map { it.year })
        assertEquals(6f, stats[0].meanTemp, 0.01f); assertEquals(7f, stats[1].meanTemp, 0.01f); assertEquals(366f, stats[1].rain, 0.01f)
        assertEquals(11f, yearOf(s, 2024).first[10], 0f); assertTrue(yearOf(s, 2022).first.all { it.isNaN() })
        assertEquals(null, normals(parseDaily("{}")))
    }

    @Test fun everyClaimCarriesItsFigures() {
        // Two years with one hot day, one cold night and one downpour planted in them.
        val days = generateSequence(LocalDate.of(2023, 1, 1)) { it.plusDays(1) }.takeWhile { it.year <= 2024 }.toList()
        fun arr(v: (LocalDate) -> Any) = days.joinToString(",", "[", "]") { v(it).toString() }
        val s = parseDaily("""{"latitude":51.3,"longitude":12.4,"elevation":116.0,"daily":{"time":${arr { "\"$it\"" }},
            "temperature_2m_max":${arr { if (it == LocalDate.of(2024, 7, 20)) 36.5 else if (it.year == 2023) 10.0 else 11.0 }},
            "temperature_2m_min":${arr { if (it == LocalDate.of(2023, 2, 3)) -14.0 else 2.0 }},
            "precipitation_sum":${arr { if (it == LocalDate.of(2023, 7, 1)) 41.0 else 1.0 }}}}""")
        assertEquals(51.3, s.gridLat, 0.0); assertEquals(116f, s.elevation, 0f)       // the grid point it is the weather OF

        // "Usual" says how many days it is the average of.
        val n = normals(s)!!
        assertEquals(7, n.halfWindow); assertEquals(30, n.samples[100])               // 15 days × 2 years
        assertEquals(29, n.samples[59 + 7])                                           // a window holding 29 Feb, which 2023 lacks

        // This date in each year, newest first, as it was.
        val rows = onThisDay(s, 7, 20)
        assertEquals(listOf(2024, 2023), rows.map { it.year }); assertEquals(36.5f, rows[0].max, 0f); assertEquals(10f, rows[1].max, 0f)
        assertEquals(1, onThisDay(s, 2, 29).size)

        // Records, with their dates; of the period and of one month.
        val all = records(s)
        assertEquals(LocalDate.of(2024, 7, 20), all.hottest!!.date); assertEquals(36.5f, all.hottest!!.value, 0f)
        assertEquals(LocalDate.of(2023, 2, 3), all.coldest!!.date); assertEquals(LocalDate.of(2023, 7, 1), all.wettest!!.date)
        assertEquals(11f, records(s, 3).hottest!!.value, 0f); assertEquals(2024, records(s, 3).hottest!!.date.year)

        // A month in each year, and what is usual for it.
        val july = monthYears(s, 7)
        assertEquals(listOf(2024, 2023), july.map { it.year })
        assertEquals(71f, july[1].rain, 0.01f); assertEquals(10f, july[1].high, 0.01f)
        val usual = monthUsual(s, 7)!!
        assertEquals(2, usual.year); assertEquals((71f + 31f) / 2, usual.rain, 0.01f)
        assertEquals(null, monthUsual(parseDaily("{}"), 7))
    }

    @Test fun aTrendIsALineThroughTenYearsOrNothing() {
        val warming = (2001..2020).map { YearStat(it, 9f + (it - 2001) * 0.05f, 600f) }
        assertEquals(0.5f, trendPerDecade(warming)!!, 0.001f)
        assertEquals(0f, trendPerDecade((2001..2020).map { YearStat(it, 9f, 600f) })!!, 0.001f)
        assertEquals(null, trendPerDecade(warming.take(9)))
    }

    @Test fun theForecastKnowsItsGridPoint() {
        val f = parseForecast("""{"latitude":51.34,"longitude":12.38,"elevation":116.0,"timezone":"UTC","hourly":{"time":["2026-11-13T00:00"],"temperature_2m":[4.0]}}""", 0L)
        assertEquals(51.34, f.gridLat, 0.0); assertEquals(12.38, f.gridLon, 0.0); assertEquals(116f, f.elevation, 0f)
        assertTrue(parseForecast("""{"timezone":"UTC","hourly":{"time":[]}}""", 0L).elevation.isNaN())
    }

    @Test fun thisYearSoFarAgainstUsual() {
        val n = normals(parseDaily(twoYears()))!!
        val now = parseDaily("""{"daily":{"time":["2026-01-01","2026-01-02","2026-01-03","2026-01-04","2026-01-05","2026-01-06","2026-01-07","2026-01-08"],
            "temperature_2m_max":[12.5,12.5,12.5,12.5,12.5,12.5,12.5,12.5],"temperature_2m_min":[4.5,4.5,4.5,4.5,4.5,4.5,4.5,4.5],
            "precipitation_sum":[0,0,0,4,0,0,null,0]}}""")
        val (diff, fell, usual) = soFar(now, n)!!
        assertEquals(2f, diff, 0.01f); assertEquals(4f, fell, 0.01f); assertEquals(7f, usual, 0.01f)
        assertEquals(null, soFar(parseDaily("{}"), n))
        assertTrue(archiveUrl(Place("x", "", 51.34, 12.37), LocalDate.of(2016, 1, 1), LocalDate.of(2025, 12, 31))
            .contains("latitude=51.34&longitude=12.37&start_date=2016-01-01&end_date=2025-12-31&"))
        assertEquals("10.4°", Units().tempOne(10.44f)); assertEquals("512 mm", Units().rainTotal(512.4f)); assertEquals("1.4°", Units().tempDiff(-1.4f))
    }

    @Test fun onlyRoundedCoordinatesLeave() {
        assertEquals(51.34, roundCoord(51.33962), 0.0)
        val url = OpenMeteo.forecastUrl(Place("x", "", roundCoord(51.33962), roundCoord(12.37129)))
        assertTrue(url, url.contains("latitude=51.34&longitude=12.37&"))
        assertFalse(url.contains("51.339"))
    }

    @Test fun geocoderAnswer() {
        val json = """{"results":[{"id":1,"name":"Leipzig","latitude":51.33962,"longitude":12.37129,"country":"Germany","admin1":"Saxony"},
            {"id":2,"name":"Leipzig","latitude":50.1,"longitude":-100.5,"country":"Canada"}],"generationtime_ms":0.5}"""
        val p = OpenMeteo.parsePlaces(json)
        assertEquals(2, p.size)
        assertEquals(Place("Leipzig", "Saxony, Germany", 51.34, 12.37), p[0])
        assertEquals("Canada", p[1].detail)
        assertTrue(OpenMeteo.parsePlaces("""{"generationtime_ms":0.2}""").isEmpty())
        assertTrue(OpenMeteo.searchUrl("São Paulo", "pt").contains("name=S%C3%A3o+Paulo"))
    }

    @Test fun unitsOnlyChangeTheShowing() {
        val us = Units(TempUnit.F, WindUnit.MPH, RainUnit.IN)
        assertEquals("50°", us.temp(10f))
        assertEquals("10°", Units().temp(10.4f))
        assertEquals("6 mph", us.wind(10f))
        assertEquals("0.10 in", us.rain(2.54f))
        assertEquals("–", Units().rain(Float.NaN))
        assertEquals("NW", compass(315f)); assertEquals("N", compass(350f)); assertEquals("", compass(Float.NaN))
    }

    // ── A day's mark is what the day is mostly like, not its worst hour. ──

    /** One day (2026-11-13, light 08:00–16:00) of hourly [code]s and [rain], under the service's daily [worst] code and [total]. */
    private fun oneDay(worst: Int, total: Float, rain: (Int) -> Float = { 0f }, code: (Int) -> Int): Pair<Forecast, Day> {
        val nan = FloatArray(24) { Float.NaN }
        val hourly = Hourly(
            time = List(24) { LocalDateTime.of(2026, 11, 13, it, 0) }, temp = nan, feels = nan, rain = FloatArray(24) { rain(it) }, rainChance = nan,
            code = IntArray(24) { code(it) }, wind = nan, gusts = nan, windDir = nan, cloud = nan, pressure = nan, humidity = nan, dew = nan, uv = nan,
            isDay = BooleanArray(24) { it in 8..16 },
        )
        val day = Day(LocalDate.of(2026, 11, 13), worst, 10f, 4f, total, Float.NaN, null, null, Float.NaN)
        return Forecast(ZoneId.of("Europe/Berlin"), hourly, listOf(day), 0L) to day
    }
    private fun mark(worst: Int, total: Float, rain: (Int) -> Float = { 0f }, code: (Int) -> Int): DaySky = oneDay(worst, total, rain, code).let { (f, d) -> daySky(f, d) }

    @Test fun dayMarkIsTheDaylightSky() {
        assertEquals(DaySky(Sky.CLEAR), mark(3, 0f) { if (it in 8..16) 1 else 3 })          // overcast only at night
        assertEquals(DaySky(Sky.CLOUD), mark(3, 0f) { if (it in 8..16) 3 else 0 })
        assertEquals(DaySky(Sky.PARTLY), mark(3, 0f) { if (it in 8..12) 0 else 3 })         // clear morning, grey afternoon
        assertEquals(DaySky(Sky.FOG), mark(45, 0f) { if (it in 6..13) 45 else 2 })
    }

    @Test fun dayMarkTraceOfRainIsNotARainDay() {
        // The first run's week: 0.1 mm at four in the morning made the daily code 61 on a clear day.
        val trace = mark(61, 0.1f, rain = { if (it == 4) 0.1f else 0f }) { if (it == 4) 61 else 1 }
        assertEquals(DaySky(Sky.PARTLY, trace = Sky.RAIN), trace)
        assertEquals("Partly cloudy, a little rain", trace.word)
        // 0.2 mm in two hours of a grey day: its cloud, with a drop.
        assertEquals(DaySky(Sky.CLOUD, trace = Sky.RAIN), mark(61, 0.2f, rain = { if (it in 13..14) 0.1f else 0f }) { if (it in 13..14) 61 else 3 })
        // A flake where the little that falls is snow.
        assertEquals(DaySky(Sky.CLOUD, trace = Sky.SNOW), mark(71, 0.2f, rain = { if (it == 10) 0.2f else 0f }) { if (it == 10) 71 else 3 })
    }

    @Test fun dayMarkRainWhenItIsARainDay() {
        // 7.2 mm: rain, though most of the daylight is only overcast.
        assertEquals(DaySky(Sky.RAIN), mark(63, 7.2f, rain = { if (it in 17..19) 2.4f else 0f }) { if (it in 17..19) 63 else 3 })
        // Under a millimetre, but wet for hours: the lighter mark.
        assertEquals(DaySky(Sky.DRIZZLE), mark(61, 0.6f, rain = { if (it in 9..14) 0.1f else 0f }) { if (it in 9..14) 61 else 3 })
        assertEquals(DaySky(Sky.DRIZZLE), mark(53, 1.2f, rain = { if (it in 9..14) 0.2f else 0f }) { if (it in 9..14) 53 else 3 })
        assertEquals(DaySky(Sky.SNOW), mark(73, 3f, rain = { if (it in 9..14) 0.5f else 0f }) { if (it in 9..14) 73 else 3 })
        // A thunderstorm in any hour is the day's mark, whatever fell.
        assertEquals(DaySky(Sky.THUNDER), mark(95, 0.4f, rain = { if (it == 18) 0.4f else 0f }) { if (it == 18) 95 else 1 })
    }

    @Test fun dayMarkWithoutHourlyCodesKeepsTheDailyOneByAmount() {
        assertEquals(DaySky(Sky.RAIN), mark(61, 4f) { -1 })
        assertEquals(DaySky(Sky.CLOUD, trace = Sky.RAIN), mark(61, 0.2f) { -1 })
        assertEquals(DaySky(Sky.PARTLY), mark(2, 0f) { -1 })
        assertEquals(DaySky(Sky.UNKNOWN), mark(-1, Float.NaN) { -1 })
    }
}
