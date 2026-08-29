package com.eumeter.ui.data

import com.eumeter.ui.model.PanelEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The per-type data analysis, shared by both platforms.
 *
 * The distinction these pin is the one the whole screen turns on: an EVENT
 * metric's entries are increments, while a STATE metric's value HOLDS until
 * changed. Counting a state's entries answers the wrong question — an
 * alternating yes/no is 50/50 by definition however you log it.
 */
class MetricDataViewsTest {

    private val hour = 3_600_000L
    private val t0 = 1_700_000_000_000L

    private fun entry(ts: Long, num: Double? = null, bool: Boolean? = null, text: String? = null) =
        PanelEntry(metricId = 1, timestamp = ts, valueNumeric = num, valueBool = bool, valueText = text)

    // ── Which view a metric gets ────────────────────────────────────────────

    @Test fun `an event numeric buckets, a state numeric shows its series`() {
        assertEquals(
            DataView.EVENT_RAW,
            dataViewFor(false, isNumeric = true, isBool = false, isTextual = false,
                grouping = DataGrouping.RAW, isEvent = true),
        )
        assertEquals(
            DataView.NUMERIC_RAW,
            dataViewFor(false, isNumeric = true, isBool = false, isTextual = false,
                grouping = DataGrouping.RAW, isEvent = false),
        )
    }

    @Test fun `an until-changed boolean is read as time in state, not a count`() {
        // Counting yes-vs-no for a state is tautological; the story is TIME.
        assertEquals(
            DataView.BOOLEAN_STATE_RAW,
            dataViewFor(false, isNumeric = false, isBool = true, isTextual = false,
                grouping = DataGrouping.RAW, isEvent = false),
        )
        assertEquals(
            DataView.BOOLEAN_RAW,
            dataViewFor(false, isNumeric = false, isBool = true, isTextual = false,
                grouping = DataGrouping.RAW, isEvent = true),
        )
    }

    @Test fun `an alarm always gets the alarm view`() {
        assertEquals(
            DataView.ALARM,
            dataViewFor(true, isNumeric = true, isBool = false, isTextual = false,
                grouping = DataGrouping.DAY, isEvent = true),
        )
    }

    // ── Time weighting ──────────────────────────────────────────────────────

    @Test fun `a value holding for a week outweighs one reading taken after it`() {
        val pairs = listOf(t0 to 80.0, (t0 + 168 * hour) to 79.0)
        val w = timeWeights(pairs, now = t0 + 169 * hour)
        // 80 held a week, 79 an hour — the honest average is nowhere near 79.5.
        assertEquals(168 * hour, w[80.0])
        assertEquals(1 * hour, w[79.0])
    }

    @Test fun `time weights are empty for no entries`() {
        assertEquals(emptyMap<Double, Long>(), timeWeights(emptyList<Pair<Long, Double>>()))
    }

    // ── Series extraction ───────────────────────────────────────────────────

    @Test fun `resets and summaries are machinery, not entries`() {
        val entries = listOf(
            entry(t0, num = 1.0),
            entry(t0 + hour, num = 2.0).copy(isReset = true),
            entry(t0 + 2 * hour, num = 3.0).copy(isSummary = true),
            entry(t0 + 3 * hour, num = 4.0),
        )
        assertEquals(listOf(1.0, 4.0), numericSeries(entries).map { it.second })
    }

    @Test fun `a running total lifts by each entry's own value`() {
        assertEquals(listOf(1.0, 3.0, 6.0), cumulative(listOf(1.0, 2.0, 3.0)))
    }

    @Test fun `blank text values are not values`() {
        val entries = listOf(entry(t0, text = "good"), entry(t0 + hour, text = "  "))
        assertEquals(listOf("good"), textSeries(entries).map { it.second })
    }

    @Test fun `values are ranked by how often they were chosen`() {
        val entries = listOf(
            entry(t0, text = "tired"), entry(t0 + hour, text = "good"),
            entry(t0 + 2 * hour, text = "tired"),
        )
        assertEquals(listOf("tired" to 2, "good" to 1), valueFrequencies(entries))
    }

    // ── Alarms ──────────────────────────────────────────────────────────────

    @Test fun `an alarm counts rings, answers and misses`() {
        val entries = listOf(
            entry(t0).copy(valueInt = 30L),          // answered after 30s
            entry(t0 + hour).copy(valueText = "missed"),
            entry(t0 + 2 * hour).copy(valueText = "off", valueInt = 90L),
        )
        val s = alarmStatsOf(entries)
        assertEquals(3, s.rings)
        assertEquals(2, s.answered)
        assertEquals(1, s.missed)
        assertEquals(listOf(30L, 90L), s.latencies)
    }

    // ── Goals ───────────────────────────────────────────────────────────────

    @Test fun `a threshold goal reads as a direction and a number`() {
        val g = goalInfoOf("""{"goalValue":8,"goalDirection":"over"}""")!!
        assertEquals(8.0, g.threshold!!, 0.001)
        assertEquals(true, g.over)
        assertEquals("≥ 8", g.summary)
    }

    @Test fun `an under goal says so`() {
        val g = goalInfoOf("""{"goalValue":2,"goalDirection":"under"}""")!!
        assertEquals(false, g.over)
        assertEquals("≤ 2", g.summary)
    }

    @Test fun `a count goal is per period`() {
        val g = goalInfoOf("""{"goalCount":3}""")!!
        assertEquals(3, g.countTarget)
        assertEquals("3 per period", g.summary)
    }

    @Test fun `no goal is no goal`() {
        assertNull(goalInfoOf("{}"))
        assertNull(goalInfoOf(null))
    }

    // ── Period configuration ────────────────────────────────────────────────

    @Test fun `a fixed metric buckets on its anchor, not on its goal window`() {
        // periodHours is the GOAL window and belongs to rolling metrics; a
        // fixed metric reading it as a rolling width would bucket by a
        // window it does not actually reset on.
        val p = periodInfoOf("""{"resetMode":"fixed","periodResetAnchor":"06:00","periodHours":48}""")
        assertEquals("06:00", p.anchor)
        assertNull(p.rollingWindowMs)
    }

    @Test fun `a rolling metric buckets by its exact width`() {
        val p = periodInfoOf("""{"resetMode":"rolling","periodHours":12}""")
        assertEquals(12 * hour, p.rollingWindowMs)
        assertNull(p.anchor)
    }

    @Test fun `a metric with no reset has no periods`() {
        val p = periodInfoOf("""{"resetMode":"none"}""")
        assertEquals(false, p.hasPeriod)
    }
}
