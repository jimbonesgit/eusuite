package com.eumeter.euweather

import com.eumeter.common.UseRows
import com.eumeter.common.WeatherKind
import com.eumeter.euweather.core.History
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryTest {
    private val H = 3_600_000L
    private fun h(at: Long, temp: Float, rain: Float = 0f) =
        History.Hour(at, 60, "Europe/Berlin", temp, temp - 1, rain, 50f, 10f, 1013.2f, Float.NaN)

    @Test fun laterReadingOfTheSameHourReplacesIt() {
        val first = History.merge(null, listOf(h(0, 5f), h(H, 6f)))
        val second = History.merge(first, listOf(h(H, 7f), h(2 * H, 8f)))
        val hours = History.parse(second)
        assertEquals(listOf(0L, H, 2 * H), hours.map { it.at })
        assertEquals(7f, hours[1].temp)
    }

    @Test fun unknownStaysUnknown() {
        val back = History.parse(History.merge(null, listOf(h(0, 5f))))
        assertTrue(back.single().humidity.isNaN())
        // and no humidity row reaches eumeter
        assertTrue(History.rows(back).none { it.kind == WeatherKind.HUMIDITY.id })
    }

    @Test fun rowsAreScaledAndRainCoversTheHourBefore() {
        val rows = History.rows(listOf(h(10 * H, 12.3f, rain = 0.4f)))
        val temp = rows.single { it.kind == "temp" }
        assertEquals(123L, temp.value)
        assertEquals(temp.start, temp.end)
        val rain = rows.single { it.kind == "rain" }
        assertEquals(4L, rain.value)
        assertEquals(9 * H, rain.start)
        assertEquals(0.4, UseRows.numeric(UseRows.WEATHER, rain)!!, 1e-9)
        assertTrue(UseRows.matches(UseRows.WEATHER, "rain", rain))
        assertTrue(!UseRows.matches(UseRows.WEATHER, "temp", rain))
    }

    @Test fun daysSayHowManyHoursAreKnown() {
        val d = History.days(listOf(h(0, 2f, 1f), h(H, 6f, 0.5f))).single()
        assertEquals(2, d.hours)
        assertEquals(2f, d.min); assertEquals(6f, d.max); assertEquals(1.5f, d.rain, 1e-6f)
    }

    @Test fun rainOfTheHourEndingAtMidnightIsTheDayBefores() {
        // at +60 the stamps 22 H and 23 H are 23:00 on 1 Jan and 00:00 on 2 Jan: what is stamped midnight fell from 23:00 on the 1st
        val days = History.days(listOf(h(22 * H, 4f, 0f), h(23 * H, 3f, 3f), h(24 * H, 3f, 0.2f)))
        val first = days.single { it.date.toString() == "1970-01-01" }
        val second = days.single { it.date.toString() == "1970-01-02" }
        assertEquals(3f, first.rain, 1e-6f)
        assertEquals(0.2f, second.rain, 1e-6f)
        assertEquals(1, first.hours); assertEquals(2, second.hours)
    }

    @Test fun monthFileFollowsTheLivedClock() {
        // 23:30 UTC on 31 Oct is already 1 Nov at +60
        val at = java.time.Instant.parse("2026-10-31T23:30:00Z").toEpochMilli()
        assertEquals("2026-11.csv", History.fileOf(at, 60))
    }
}
