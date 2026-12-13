package com.eumeter.ui.data

import com.eumeter.ui.model.PanelEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A period report on an alarm or a timer (2026-12-09). Their entries keep
 * seconds (how long a ring rang before it was turned off, how long a timer
 * ran) and a word for what happened; reports wrote the bare seconds and
 * "3 entries". Invented entries only.
 */
class ReportClockTest {
    private var nextId = 1L
    private fun e(ts: Long, int: Long? = null, text: String? = null) =
        PanelEntry(id = nextId++, metricId = 1, timestamp = ts, valueInt = int, valueText = text)

    private val alarm = ReportMetric(1, "Wake", null, "ALARM", "daily@04:00")
    private val timer = ReportMetric(1, "Tea", null, "TIMER", "daily@04:00")

    @Test fun `an alarm's line says what became of the ring, not the seconds it kept`() {
        assertEquals("turned off after 37s", reportEntryText("ALARM", e(1, int = 37, text = "off")))
        assertEquals("turned off after 1m 5s", reportEntryText("ALARM", e(1, int = 65)))
        assertEquals("turned off", reportEntryText("ALARM", e(1, text = "off")))
        assertEquals("missed", reportEntryText("ALARM", e(1, text = "missed")))
        assertEquals("did not ring", reportEntryText("ALARM", e(1, text = com.eumeter.ui.time.ClockConfig.DID_NOT_RING)))
    }

    @Test fun `a timer's line says how long it ran and how it ended`() {
        assertEquals("ran 10m 0s · finished", reportEntryText("TIMER", e(1, int = 600, text = com.eumeter.ui.time.TIMER_END_FINISHED)))
        assertEquals("ran 4m 10s · stopped early", reportEntryText("TIMER", e(1, int = 250, text = com.eumeter.ui.time.TIMER_END_STOPPED)))
        assertEquals("ran 42s", reportEntryText("TIMER", e(1, int = 42, text = com.eumeter.ui.time.TIMER_END_STOPWATCH)))
    }

    @Test fun `other types keep the writer's own rule`() {
        assertNull(reportEntryText("NUMERIC", e(1, int = 3)))
        assertNull(reportEntryText("DURATION", e(1, int = 3)))
    }

    @Test fun `an alarm's figure counts rings, answers and misses as its data page does`() {
        val es = listOf(e(1, int = 20, text = "off"), e(2, text = "missed"), e(3, int = 5, text = "off"),
            e(4, text = com.eumeter.ui.time.ClockConfig.DID_NOT_RING))
        assertEquals("3 rings · 2 turned off · 1 missed · 1 did not ring", reportFigureText(alarm, es))
        assertEquals("1 ring · 1 turned off · 0 missed", reportFigureText(alarm, es.take(1)))
        val stats = alarmStatsOf(es)
        assertEquals(3, stats.rings); assertEquals(2, stats.answered); assertEquals(1, stats.missed); assertEquals(1, stats.didNotRing)
    }

    @Test fun `a timer's figure is its runs and their lengths added up`() {
        assertEquals("2 runs · total 14m 10s", reportFigureText(timer, listOf(e(1, int = 600, text = "finished"), e(2, int = 250, text = "stopped"))))
        assertEquals("1 run · total 42s", reportFigureText(timer, listOf(e(1, int = 42, text = "stopwatch"))))
    }

    @Test fun `a report written before says so, and is not called changed`() {
        val es = listOf(e(10, int = 20, text = "off"), e(20, text = "missed"))
        val behind = reportBehind(ReportSection("Wake", 3, "2 entries", 2), alarm, es, 0L..100L, "the period")
        assertTrue(behind.how, behind.how.contains("2026-12-09"))
        assertTrue(behind.how, behind.how.contains("2 rings · 1 turned off · 1 missed"))
        assertTrue(behind.how, !behind.how.contains("added, changed or removed"))
    }
}
