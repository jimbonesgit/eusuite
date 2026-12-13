package com.eumeter.ui.data

import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.model.PanelMetric
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/** The second audit pass (2026-12-08): the engine, the goal bar and typed figures. Made-up data only. */
class SecondPassTest {
    private fun <T> inZone(id: String, block: () -> T): T {
        val was = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone(id))
        try { return block() } finally { TimeZone.setDefault(was) }
    }

    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int = 0) =
        Calendar.getInstance().apply { clear(); set(y, m, d, h, min, 0) }.timeInMillis

    private fun tileOf(m: PanelMetric, entries: List<PanelEntry>, now: Long) = com.eumeter.ui.model.enrichPanels(
        listOf(com.eumeter.ui.model.PanelWithContent(com.eumeter.ui.model.PanelBox(-1, 0, 0), listOf(m), metricPositions = mapOf(m.id to 0))),
        entries, now, publishChoices = false,
    ).first()

    @Test fun `a met goal draws a full bar whatever the dimmed colour level, and a level reads 100 only when full`() {
        assertEquals(1f, com.eumeter.ui.goal.goalBarFraction(true, com.eumeter.ui.model.GOAL_DIM), 0f)
        assertEquals(0.4f, com.eumeter.ui.goal.goalBarFraction(false, 0.4f), 0f)
        assertEquals(100, com.eumeter.ui.goal.levelPercent(1f))
        assertEquals(99, com.eumeter.ui.goal.levelPercent(0.996f))
        assertEquals(1, com.eumeter.ui.goal.levelPercent(0.004f))
        assertEquals(0, com.eumeter.ui.goal.levelPercent(0f))
        assertEquals(50, com.eumeter.ui.goal.levelPercent(0.5f))
    }

    @Test fun `a typed figure is stored as typed, never through a float`() {
        assertEquals(72.45, com.eumeter.ui.panel.typedDecimal("72.45", 0.0, 100.0)!!, 0.0)
        assertEquals(72.45, com.eumeter.ui.panel.typedDecimal(" 72,45 ", 0.0, 100.0)!!, 0.0)
        assertEquals(0.1, com.eumeter.ui.panel.typedDecimal("0.05", 0.1, 100.0)!!, 0.0)
        assertEquals(null, com.eumeter.ui.panel.typedDecimal("seventy", 0.0, 100.0))
        assertEquals(16_777_217L, com.eumeter.ui.panel.typedWhole("16777217", 0L, 100_000_000L))
        assertEquals(100L, com.eumeter.ui.panel.typedWhole("250", 0L, 100L))
        assertEquals(null, com.eumeter.ui.panel.typedWhole("2.5", 0L, 100L))
        // a slider's figure is the decimal it showed, not the float widened (72.4000015)
        assertEquals(72.4, com.eumeter.ui.panel.sliderStored(72.4f), 0.0)
        assertEquals(3.5, com.eumeter.ui.panel.sliderOverlayNumeric(3.4568f), 0.0)
        // the overlay printed the nearest whole number and logged the one below
        assertEquals(4L, com.eumeter.ui.panel.sliderOverlayWhole(3.6f))
    }

    @Test fun `yes in at least five on a state with no reset is yes on five days`() = inZone("Europe/Paris") {
        val now = at(2026, Calendar.JANUARY, 12, 12)
        fun metric(n: Int) = PanelMetric(id = 1, name = "abroad", inputType = PanelInputType.BOOLEAN,
            config = """{"entrySemantics":"state","resetMode":"none","goalFrequencyCount":$n,"goalFrequencyTarget":true}""")
        fun yes(day: Int) = PanelEntry(id = day.toLong(), metricId = 1, timestamp = at(2026, Calendar.JANUARY, day, 9), valueBool = true)
        fun no(day: Int) = PanelEntry(id = 100L + day, metricId = 1, timestamp = at(2026, Calendar.JANUARY, day, 9), valueBool = false)
        // Yes set on the 6th and left: it stood on the 6th..12th, seven days; five are asked
        assertEquals(true, tileOf(metric(5), listOf(yes(6)), now).metricSatisfied[1L])
        // set on the 10th: three days, not five
        assertEquals(false, tileOf(metric(5), listOf(yes(10)), now).metricSatisfied[1L])
        // Yes on the 2nd, No from the 5th: the 2nd, 3rd, 4th were Yes (the 5th ends on No)
        assertEquals(true, tileOf(metric(3), listOf(yes(2), no(5)), now).metricSatisfied[1L])
        assertEquals(false, tileOf(metric(4), listOf(yes(2), no(5)), now).metricSatisfied[1L])
        // a goal of ONE keeps the one stretch: what stands now
        assertEquals(false, tileOf(metric(1), listOf(yes(2), no(5)), now).metricSatisfied[1L])
        assertEquals(true, tileOf(metric(1), listOf(no(2), yes(5)), now).metricSatisfied[1L])
        // the rule itself: without a day anchor one stretch, with it the days
        fun count(anchor: String?) = com.eumeter.ui.model.qualifyingPeriods(
            rows = listOf(yes(6)), at = { it.timestamp }, tzOffsetMin = { null }, isReset = { false }, isHandReset = { false }, bool = { it.valueBool },
            target = true, holds = true, opening = null, leaves = null, period = periodInfoOf("""{"resetMode":"none"}""", "none"),
            windowStart = 0L, now = now, dayAnchor = anchor)
        assertEquals(1, count(null))
        assertEquals(7, count("04:00"))
        // the words follow
        val words = com.eumeter.ui.goal.SimpleGoal.words(PanelInputType.BOOLEAN, metric(5).config)
        assertEquals(true, words?.contains("on at least 5 days"))
    }

    @Test fun `a number that holds meets its goal in a window with no entry, as the tile shows it`() = inZone("Europe/Paris") {
        val now = at(2026, Calendar.JANUARY, 30, 12)
        val m = PanelMetric(id = 1, name = "weight", inputType = PanelInputType.NUMERIC,
            config = """{"entrySemantics":"state","resetMode":"none","goalValue":80,"goalDirection":"under","goalPeriodMode":"rolling","goalPeriodHours":168}""")
        // 79 entered twenty days ago and standing on the tile; the goal reads the last seven days
        val tile = tileOf(m, listOf(PanelEntry(id = 1, metricId = 1, timestamp = at(2026, Calendar.JANUARY, 10, 9), valueNumeric = 79.0)), now)
        assertEquals(true, tile.metricSatisfied[1L])
        assertEquals(true, (tile.metricSaturation[1L] ?: 0f) > 0f)
        // an event number is not carried: nothing happened in the window
        val ev = m.copy(config = """{"entrySemantics":"event","resetMode":"none","accumulate":false,"goalValue":80,"goalDirection":"under","goalPeriodMode":"rolling","goalPeriodHours":168}""")
        assertEquals(false, tileOf(ev, listOf(PanelEntry(id = 1, metricId = 1, timestamp = at(2026, Calendar.JANUARY, 10, 9), valueNumeric = 79.0)), now).metricSatisfied[1L])
    }
}
