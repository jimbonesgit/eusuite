package com.eumeter.ui.model

import com.eumeter.ui.time.PeriodStart
import com.eumeter.ui.time.isAutomaticResetUid
import com.eumeter.ui.time.resetInstantFor
import com.eumeter.ui.time.wallClockPeriodOf
import java.util.Calendar
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * THE TRAVEL DAY. Jim logged at 09:00 at home (UTC+2), flew at noon, and
 * set the phone six hours back (UTC-4) — where it now read 06:00, past the
 * 04:00 reset. Nothing had passed 04:00 twice. Yet every entry from that
 * morning read as yesterday's, a true switch showed unlit, and the tap
 * meant to confirm it logged a false.
 *
 * The rule is the one a person would state: a fixed reset is a time on the
 * clock; an entry is in today's period if the clock it was logged under had
 * passed 04:00 and the clock here has not passed the next one.
 */
class WallClockPeriodTest {

    private val home = TimeZone.getTimeZone("GMT+02:00")
    private val away = TimeZone.getTimeZone("GMT-04:00")
    private lateinit var saved: TimeZone

    @Before fun pin() { saved = TimeZone.getDefault() }
    @After fun restore() { TimeZone.setDefault(saved) }

    /** An instant reading [hour]:00 on 2026-09-20 in [zone]. */
    private fun at(zone: TimeZone, hour: Int, day: Int = 20): Long =
        Calendar.getInstance(zone).apply {
            clear(); set(2026, Calendar.SEPTEMBER, day, hour, 0, 0)
        }.timeInMillis

    private val daily = """{"resetMode":"fixed","periodResetAnchor":"04:00"}"""

    private fun switchPanel() = PanelWithContent(
        panel = PanelBox(id = 1, gridCol = 0, gridRow = 0, displayConfig = "{}"),
        metrics = listOf(PanelMetric(id = 1, name = "switch", inputType = PanelInputType.BOOLEAN, config = daily)),
    )

    @Test
    fun `the morning's entries stay today's after the clock is set back`() {
        TimeZone.setDefault(away)                       // the phone after landing
        val now = at(away, 6)                           // 06:00 there = 12:00 at home
        val logged = at(home, 9)                        // 09:00 at home, before the flight
        val e = PanelEntry(metricId = 1, timestamp = logged, valueBool = true, tzOffsetMin = 120)

        val shown = enrichPanels(listOf(switchPanel()), listOf(e), now).first().latestEntries[1]
        assertEquals(true, shown?.valueBool)
        assertTrue(enrichPanels(listOf(switchPanel()), listOf(e), now).first().metricActiveThisPeriod[1] == true)
    }

    @Test
    fun `a boundary row conjured by the old instant test cannot hide them`() {
        TimeZone.setDefault(away)
        val now = at(away, 6)
        val logged = at(home, 9)
        val e = PanelEntry(metricId = 1, timestamp = logged, valueBool = true, tzOffsetMin = 120)
        // What the old code wrote: "today's 04:00" recomputed in the new zone,
        // an instant AFTER the morning's entry, with the engine's derived uid.
        val spurious = PanelEntry(
            metricId = 1, timestamp = at(away, 4), valueBool = false, isReset = true,
            tzOffsetMin = -240, uid = "r0" + "0".repeat(30),
        )
        assertTrue(isAutomaticResetUid(spurious.uid))
        val shown = enrichPanels(listOf(switchPanel()), listOf(e, spurious), now).first().latestEntries[1]
        assertEquals(true, shown?.valueBool)
    }

    @Test
    fun `a hand submit is always the current state`() {
        TimeZone.setDefault(away)
        val now = at(away, 6)
        val e = PanelEntry(metricId = 1, timestamp = at(home, 9), valueBool = true, tzOffsetMin = 120)
        val submit = PanelEntry(
            metricId = 1, timestamp = at(away, 4), valueBool = false, isReset = true,
            tzOffsetMin = -240, uid = "0123456789abcdef0123456789abcdef",
        )
        assertFalse(isAutomaticResetUid(submit.uid))
        val shown = enrichPanels(listOf(switchPanel()), listOf(e, submit), now).first().latestEntries[1]
        assertEquals(false, shown?.valueBool)
    }

    @Test
    fun `flying east past the anchor does pass it`() {
        // Logged at 02:00 (UTC-4), then the clock set forward to UTC+2 where
        // it reads 08:00 the same date: 02:00 → 08:00 crossed 04:00.
        TimeZone.setDefault(home)
        val now = at(home, 8)
        val e = PanelEntry(metricId = 1, timestamp = at(away, 2), valueBool = true, tzOffsetMin = -240)
        val shown = enrichPanels(listOf(switchPanel()), listOf(e), now).first().latestEntries[1]
        assertEquals(false, shown?.valueBool)   // synthesised off-state
    }

    @Test
    fun `yesterday is still yesterday at home`() {
        TimeZone.setDefault(home)
        val now = at(home, 9)
        val e = PanelEntry(metricId = 1, timestamp = at(home, 3), valueBool = true, tzOffsetMin = 120)
        assertEquals(false, enrichPanels(listOf(switchPanel()), listOf(e), now).first().latestEntries[1]?.valueBool)
        val later = PanelEntry(metricId = 1, timestamp = at(home, 5), valueBool = true, tzOffsetMin = 120)
        assertEquals(true, enrichPanels(listOf(switchPanel()), listOf(later), now).first().latestEntries[1]?.valueBool)
    }

    @Test
    fun `a rolling window is elapsed time in any zone`() {
        TimeZone.setDefault(away)
        val now = at(away, 6)
        val window = PeriodStart.rolling(24 * 3_600_000L, now)
        assertTrue(window.contains(at(home, 9), 120))            // 3 h ago
        assertFalse(window.contains(at(home, 9, day = 18), 120)) // 51 h ago
    }

    @Test
    fun `period identity - the same wall-clock day on both sides of the boundary`() {
        TimeZone.setDefault(away)
        // The entry's own day (09:00 at home) and the spurious boundary's day
        // (04:00 away, same date) resolve to ONE period start; the real
        // boundary that morning at home (04:00 home) is that same period's
        // start too, while 03:00 at home belongs to the day before.
        val p1 = wallClockPeriodOf("04:00", at(home, 9), 120)
        val p2 = wallClockPeriodOf("04:00", at(away, 4), -240)
        val p3 = wallClockPeriodOf("04:00", at(home, 4), 120)
        val p0 = wallClockPeriodOf("04:00", at(home, 3), 120)
        assertEquals(p1, p2); assertEquals(p1, p3); assertNotEquals(p0, p1)
    }

    @Test
    fun `a zone jump that crosses the anchor puts the boundary after the entry`() {
        // Logged at 02:00 at UTC-4 (before the 04:00 reset), then the clock
        // set to UTC+2 where it reads 08:00. The new zone's "today 04:00" is
        // an instant BEFORE the entry (04:00 at UTC+2 = 22:00 at UTC-4, the
        // day before). The boundary row must still come after the entry it
        // closes, or anything ordering by instant reads the entry as today's.
        TimeZone.setDefault(home)
        // 02:00 at UTC-4 IS 08:00 at UTC+2 (one instant); the engine runs an hour on.
        val logged = at(away, 2)
        val now = at(home, 9)
        val anchorInstant = com.eumeter.ui.time.periodAnchorMs("04:00", now)
        assertTrue(anchorInstant < logged)
        val reset = resetInstantFor(anchorInstant, logged)
        assertTrue(reset > logged)
        assertTrue(reset <= now)
        // The ordinary case is untouched: the anchor after the entry IS the boundary.
        assertEquals(at(home, 4), resetInstantFor(at(home, 4), at(home, 3)))
        // And the entry itself is not in the new period.
        assertFalse(PeriodStart.fixed("04:00", now).contains(logged, -240))
    }

    @Test
    fun `isEntryInCurrentPeriod takes the entry's clock`() {
        TimeZone.setDefault(away)
        val now = at(away, 6)
        assertTrue(isEntryInCurrentPeriod(daily, PanelInputType.NOTE, at(home, 9), now, tzOffsetMin = 120))
        assertFalse(isEntryInCurrentPeriod(daily, PanelInputType.NOTE, at(home, 3), now, tzOffsetMin = 120))
    }
}
