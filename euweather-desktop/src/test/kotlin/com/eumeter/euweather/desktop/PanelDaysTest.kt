package com.eumeter.euweather.desktop

import com.eumeter.euweather.core.Model
import com.eumeter.euweather.core.parseForecast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The tray panel's day arrows: which hours each day shows and what it is called (a captured answer; no network). */
class PanelDaysTest {
    /** The captured answer holds one day; its hours are said again for four more days (only the clock matters here). */
    private val f = run {
        val o = org.json.JSONObject(javaClass.getResource("/live/one.json")!!.readText())
        val h = o.getJSONObject("hourly")
        val first = java.time.LocalDateTime.parse(h.getJSONArray("time").getString(0))
        for (k in h.keys().asSequence().toList()) {
            val a = h.getJSONArray(k); val n = a.length()
            for (d in 1..4) for (i in 0 until n) a.put(if (k == "time") first.plusHours((d * n + i).toLong()).toString().take(16) else a.get(i))
        }
        parseForecast(o.toString(), 0L, Model.ICON)
    }
    private val t = f.hourly.time
    private val now = 2

    @Test fun theFirstViewIsFromNowAsBefore() {
        assertEquals(1 to 25, panelSpan(f, now, 0))
        assertEquals("Next 24 hours", panelDayName(f, now, 0))
    }

    @Test fun eachDayAfterIsMidnightToMidnight() {
        val last = panelLastDay(f, now)
        assertEquals("the forecast's four further days", 4, last)
        for (d in 1..last) {
            val (start, count) = panelSpan(f, now, d)
            val date = t[now].toLocalDate().plusDays(d.toLong())
            assertEquals(date, t[start].toLocalDate()); assertEquals(0, t[start].hour)
            assertTrue("day $d has $count hours", count >= 12)
            // every hour is that day's, but for the closing midnight
            for (i in start until start + count - 1) assertEquals(date, t[i].toLocalDate())
            if (count == 25) assertEquals(date.plusDays(1), t[start + 24].toLocalDate())
        }
        // past the last day there is nothing to show, so no arrow leads there
        assertTrue(panelSpan(f, now, last + 1).second < 12)
    }

    @Test fun theNames() {
        assertEquals("Tomorrow", panelDayName(f, now, 1))
        val d = t[now].toLocalDate().plusDays(2)
        assertEquals(d.format(java.time.format.DateTimeFormatter.ofPattern("EEE yyyy/MM/dd", java.util.Locale.UK)), panelDayName(f, now, 2, java.util.Locale.UK))
    }
}
