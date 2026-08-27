package com.eumeter.ui.model

import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The value engine decides what a panel SHOWS and how lit it is.
 *
 * The reset tests below are the ones that matter most: a reset row is
 * written lazily, so "has an isReset entry?" is the wrong question. The
 * right one is "is this entry inside the CURRENT period?" — and answering
 * the wrong one is what left daily-reset metrics presenting yesterday's
 * content as if it were current.
 */
class PanelValueEngineTest {

    private val now = 1_700_000_000_000L  // fixed: the engine takes `now`

    /** Millis since today's 04:00 anchor, so tests can place entries either side. */
    private fun sinceAnchor(): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 4); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis > now) cal.add(Calendar.DAY_OF_YEAR, -1)
        return now - cal.timeInMillis
    }

    private fun metric(
        id: Long = 1, type: PanelInputType = PanelInputType.STRING, config: String? = null,
    ) = PanelMetric(id = id, name = "m$id", inputType = type, config = config)

    private fun entry(metricId: Long = 1, ts: Long, text: String? = null,
                      bool: Boolean? = null, num: Double? = null, reset: Boolean = false) =
        PanelEntry(metricId = metricId, timestamp = ts, valueText = text,
            valueBool = bool, valueNumeric = num, isReset = reset)

    private fun panel(
        metrics: List<PanelMetric>, cfg: String = "{}", id: Long = 1,
    ) = PanelWithContent(
        panel = PanelBox(id = id, gridCol = 0, gridRow = 0, displayConfig = cfg),
        metrics = metrics,
    )

    private fun enrich(p: PanelWithContent, entries: List<PanelEntry>) =
        enrichPanels(listOf(p), entries, now).first()

    // ── The reported bug: daily reset, stale content still shown ────────────

    @Test
    fun `a daily-reset metric hides an entry from a previous period`() {
        // No isReset row exists yet — reset rows are written lazily. The entry
        // is simply from before today's anchor, and must not be shown.
        val cfg = """{"resetMode":"fixed","periodResetAnchor":"04:00"}"""
        val m = metric(config = cfg)
        val yesterday = now - sinceAnchor() - 3_600_000L
        val out = enrich(panel(listOf(m)), listOf(entry(ts = yesterday, text = "yesterday's note")))
        assertNull(
            "an entry from before today's anchor is not current content",
            out.latestEntries[1L],
        )
    }

    @Test
    fun `a daily-reset metric shows an entry from the current period`() {
        val cfg = """{"resetMode":"fixed","periodResetAnchor":"04:00"}"""
        val m = metric(config = cfg)
        val out = enrich(panel(listOf(m)), listOf(entry(ts = now - 60_000L, text = "today's note")))
        assertEquals("today's note", out.latestEntries[1L]?.valueText)
    }

    @Test
    fun `an explicit reset row is trusted and shows nothing`() {
        val cfg = """{"resetMode":"fixed","periodResetAnchor":"04:00"}"""
        val m = metric(config = cfg)
        val out = enrich(
            panel(listOf(m)),
            listOf(
                entry(ts = now - 120_000L, text = "before"),
                entry(ts = now - 60_000L, reset = true),
            ),
        )
        assertTrue("the reset row is the current state", out.latestEntries[1L]?.isReset == true)
        assertNull("and it displays nothing", liveEntry(out.latestEntries[1L]))
    }

    @Test
    fun `a never-resetting metric keeps showing an old entry`() {
        // resetMode "none": a standing value has no period to fall out of.
        val m = metric(config = """{"resetMode":"none"}""")
        val old = now - 90L * 24 * 3_600_000L
        val out = enrich(panel(listOf(m)), listOf(entry(ts = old, text = "still true")))
        assertEquals("still true", out.latestEntries[1L]?.valueText)
    }

    @Test
    fun `a rolling-window metric drops an entry past the window`() {
        val m = metric(config = """{"resetMode":"rolling","periodHours":24}""")
        val out = enrich(panel(listOf(m)), listOf(entry(ts = now - 25L * 3_600_000L, text = "stale")))
        assertNull(out.latestEntries[1L])
    }

    @Test
    fun `a rolling-window metric keeps an entry inside the window`() {
        val m = metric(config = """{"resetMode":"rolling","periodHours":24}""")
        val out = enrich(panel(listOf(m)), listOf(entry(ts = now - 2L * 3_600_000L, text = "recent")))
        assertEquals("recent", out.latestEntries[1L]?.valueText)
    }

    @Test
    fun `a lapsed boolean reads as off rather than blank`() {
        // BOOLEAN synthesises the off state so the panel shows its real
        // "not done today" face instead of an empty one.
        val cfg = """{"resetMode":"fixed","periodResetAnchor":"04:00"}"""
        val m = metric(type = PanelInputType.BOOLEAN, config = cfg)
        val yesterday = now - sinceAnchor() - 3_600_000L
        val out = enrich(panel(listOf(m)), listOf(entry(ts = yesterday, bool = true)))
        assertNotNull(out.latestEntries[1L])
        assertEquals(false, out.latestEntries[1L]?.valueBool)
    }

    // ── Compound panel lighting ─────────────────────────────────────────────

    @Test
    fun `a compound panel is not silently left unsatisfied`() {
        // Defaults meant compoundSatisfied=false for every compound panel,
        // so they all rendered as grey regardless of their metrics.
        val cfg = """{"satisfactionMode":"always-true"}"""
        val out = enrich(panel(listOf(metric(1), metric(2)), cfg = cfg), emptyList())
        assertTrue(out.compoundSatisfied)
        assertEquals(1f, out.compoundSaturation, 0.001f)
    }

    @Test
    fun `always-false keeps a compound panel dark`() {
        val cfg = """{"satisfactionMode":"always-false"}"""
        val out = enrich(panel(listOf(metric(1), metric(2)), cfg = cfg), emptyList())
        assertTrue(!out.compoundSatisfied)
        assertEquals(0f, out.compoundSaturation, 0.001f)
    }

    @Test
    fun `an empty panel is unsatisfied rather than vacuously true`() {
        val out = enrich(panel(emptyList()), emptyList())
        assertTrue(!out.compoundSatisfied)
    }

    @Test
    fun `child panels are enriched too, not just the top level`() {
        val cfg = """{"satisfactionMode":"always-true"}"""
        val child = PanelWithContent(
            panel = PanelBox(id = 2, gridCol = 0, gridRow = 0, parentPanelId = 1, displayConfig = cfg),
            metrics = listOf(metric(2)),
        )
        val parent = PanelWithContent(
            panel = PanelBox(id = 1, gridCol = 0, gridRow = 0, displayConfig = cfg),
            metrics = listOf(metric(1)),
            childPanels = listOf(child),
        )
        val out = enrichPanels(listOf(parent), emptyList(), now).first()
        assertTrue("a nested panel lights up like any other",
            out.childPanels[0].compoundSatisfied)
    }

    @Test
    fun `malformed metric config does not crash the engine`() {
        val out = enrich(panel(listOf(metric(config = "{not json"))), listOf(entry(ts = now, text = "x")))
        assertEquals(1, out.metrics.size)
    }
}
