package com.eumeter.euweather

import com.eumeter.euweather.core.History
import com.eumeter.euweather.core.Model
import com.eumeter.euweather.core.OpenMeteo
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.parseForecast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** Filling the history's gaps from the service's recent past (no network: answers are inline). */
class HistoryFillTest {
    private val H = 3_600_000L
    private val D = 24 * H
    private val now = 1_763_460_000_000L

    @Test fun nothingKeptAsksOneDay() {
        assertEquals(1, History.pastDays(null, now))
    }

    @Test fun aRecentHourStillAsksOneDay() {
        assertEquals(1, History.pastDays(now - 2 * H, now))
        assertEquals(1, History.pastDays(now - 20 * H, now))
        // a kept hour "after" now (a clock set back) is no gap
        assertEquals(1, History.pastDays(now + H, now))
    }

    @Test fun aGapAsksEnoughWholeDays() {
        // 26 h back reaches into the day before yesterday
        assertEquals(2, History.pastDays(now - 26 * H, now))
        // an hour spare: exactly two days back still covers a 23-hour (DST) day in between
        assertEquals(3, History.pastDays(now - 2 * D, now))
        assertEquals(10, History.pastDays(now - 9 * D - 5 * H, now))
    }

    @Test fun neverMoreThanTheServiceKeeps() {
        assertEquals(History.MAX_PAST_DAYS, History.pastDays(now - 400 * D, now))
    }

    @Test fun historyUrlAsksOnlyWhatHistoryKeeps() {
        val u = OpenMeteo.historyUrl(Place("Here", "", 52.52, 13.41, here = true), null, 5)
        assertTrue(u.startsWith("https://api.open-meteo.com/v1/forecast?latitude=52.52&longitude=13.41&"))
        assertTrue("past_days=5" in u)
        assertTrue("forecast_days=1" in u)
        assertTrue("timezone=auto" in u)
        assertFalse("daily=" in u)
        assertFalse("models=" in u)
        val hourly = u.substringAfter("hourly=").substringBefore('&').split(',').toSet()
        assertEquals(
            setOf("temperature_2m", "apparent_temperature", "precipitation", "cloud_cover", "wind_speed_10m", "pressure_msl", "relative_humidity_2m"),
            hourly,
        )
        // every one of them is a column the forecast itself asks for, so filled-in hours match kept ones
        val forecastHourly = OpenMeteo.forecastUrl(Place("x", "", 1.0, 1.0)).substringAfter("hourly=").substringBefore('&').split(',').toSet()
        assertTrue(forecastHourly.containsAll(hourly))
    }

    @Test fun historyUrlClampsAndNamesTheModel() {
        val m = Model.entries.first()
        val u = OpenMeteo.historyUrl(Place("x", "", 1.0, 2.0), m, 500)
        assertTrue("past_days=92" in u)
        assertTrue(u.endsWith("&models=${m.id}"))
        assertTrue("past_days=1&" in OpenMeteo.historyUrl(Place("x", "", 1.0, 2.0), null, 0))
    }

    @Test fun anAnswerWithoutDailyFeedsHistory() {
        val json = """
            {"latitude":52.52,"longitude":13.42,"timezone":"Europe/Berlin","hourly":{
              "time":["2026-11-16T00:00","2026-11-16T01:00","2026-11-16T02:00"],
              "temperature_2m":[4.1,3.8,null],
              "apparent_temperature":[1.0,0.6,0.2],
              "precipitation":[0.0,0.3,0.0],
              "cloud_cover":[90,100,100],
              "wind_speed_10m":[12.0,14.5,15.0],
              "pressure_msl":[1012.3,1011.9,1011.5],
              "relative_humidity_2m":[88,91,93]}}
        """.trimIndent()
        val f = parseForecast(json, 0L)
        assertTrue(f.days.isEmpty())
        val zone = ZoneId.of("Europe/Berlin")
        val cut = LocalDateTime.parse("2026-11-16T01:30").atZone(zone).toInstant().toEpochMilli()
        val hours = History.passed(f, cut)
        assertEquals(2, hours.size)
        assertEquals(0.3f, hours[1].rain)
        assertEquals(1011.9f, hours[1].pressure)
        assertEquals(60, hours[0].tzOffsetMin)
        // a null in the answer stays unknown through the file and back
        val all = History.parse(History.merge(null, History.passed(f, Long.MAX_VALUE)))
        assertEquals(3, all.size)
        assertTrue(all[2].temp.isNaN())
        assertEquals(93f, all[2].humidity)
    }
}
