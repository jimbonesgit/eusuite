package com.eumeter.ui.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * These pin the rules the desktop home got wrong by re-deriving them. Each
 * test names the symptom it prevents, because the symptoms are what was
 * actually reported — and re-deriving these rules is how they came back.
 */
class HomeRulesTest {

    private fun metric(id: Long, archived: Boolean = false) =
        PanelMetric(id = id, name = "m$id", inputType = PanelInputType.NUMERIC, isArchived = archived)

    private fun entry(ts: Long, reset: Boolean = false, summary: Boolean = false, text: String? = null) =
        PanelEntry(metricId = 1, timestamp = ts, isReset = reset, isSummary = summary, valueText = text)

    private fun box(
        id: Long = 1, page: Int = 0, roomId: Long? = null,
        parent: Long? = null, cfg: String = "{}",
    ) = PanelBox(id = id, gridCol = 0, gridRow = 0, gridPage = page,
        roomId = roomId, parentPanelId = parent, displayConfig = cfg)

    // ── Resets ──────────────────────────────────────────────────────────────

    @Test fun `a reset metric displays nothing, not its stale pre-reset value`() {
        // SYMPTOM: "resets showing stuff that should have been reset as live
        // versions". Filtering resets out BEFORE taking the latest picks the
        // old user value back up; taking the latest and then rejecting resets
        // correctly shows an empty panel.
        val history = listOf(entry(100, text = "old value"), entry(200, reset = true))
        val latest = history.maxByOrNull { it.timestamp }
        assertNull(liveEntry(latest))
    }

    @Test fun `a value logged after a reset displays normally`() {
        val history = listOf(
            entry(100, text = "old"),
            entry(200, reset = true),
            entry(300, text = "fresh"),
        )
        val latest = history.maxByOrNull { it.timestamp }
        assertEquals("fresh", liveEntry(latest)?.valueText)
    }

    @Test fun `a never-logged metric displays nothing`() {
        assertNull(liveEntry(null))
    }

    @Test fun `edit history excludes system entries but keeps real ones`() {
        // SYMPTOM: "doesn't keep aware of edit histories vs resets" — version
        // history and current state were conflated behind one filter.
        val history = listOf(
            entry(300, text = "v2"),
            entry(200, reset = true),
            entry(100, text = "v1"),
            entry(250, summary = true),
        )
        assertEquals(listOf("v1", "v2"), history.userVersions().map { it.valueText })
    }

    @Test fun `resets and summaries are both system entries`() {
        assertTrue(entry(1, reset = true).isSystemEntry)
        assertTrue(entry(1, summary = true).isSystemEntry)
        assertFalse(entry(1, text = "real").isSystemEntry)
    }

    // ── Spacers and doors ───────────────────────────────────────────────────

    @Test fun `spacers are recognised and keep their colour`() {
        // SYMPTOM: "layout stuff from nowhere" — spacers were dropped from the
        // grid, so every panel after one reflowed into the gap.
        val s = box(cfg = """{"spacer":true,"spacerColor":"#3AA6A0"}""")
        assertTrue(s.isSpacer)
        assertEquals("#3AA6A0", s.spacerColorHex)
        assertTrue(s.isStructural)
    }

    @Test fun `door panels expose their room`() {
        // SYMPTOM: "clicks on the homescreen don't work" — doors were the one
        // panel type desktop explicitly disabled.
        val d = box(cfg = """{"roomDoorFor":42}""")
        assertEquals(42L, d.doorRoomId)
        assertTrue(d.isStructural)
    }

    @Test fun `an ordinary panel is neither spacer nor door`() {
        val p = box()
        assertFalse(p.isSpacer)
        assertNull(p.doorRoomId)
        assertFalse(p.isStructural)
    }

    @Test fun `malformed displayConfig does not crash classification`() {
        val bad = box(cfg = "{not json")
        assertFalse(bad.isSpacer)
        assertNull(bad.doorRoomId)
    }

    // ── Visibility / archive invariant ──────────────────────────────────────

    @Test fun `an all-archived panel leaves the home screen`() {
        // SYMPTOM: panels "not active anywhere on the device it was synced
        // from" reappearing. Upholds the archive <-> no-home-panel invariant.
        val p = PanelWithContent(box(), metrics = listOf(metric(1, archived = true)))
        assertFalse(p.isVisible())
    }

    @Test fun `a partly-archived panel stays, showing only live metrics`() {
        val p = PanelWithContent(
            box(), metrics = listOf(metric(1, archived = true), metric(2)),
        )
        assertTrue(p.isVisible())
        assertEquals(listOf(2L), p.liveMetrics().map { it.id })
    }

    @Test fun `structural panels survive having no metrics`() {
        assertTrue(PanelWithContent(box(cfg = """{"spacer":true}""")).isVisible())
        assertTrue(PanelWithContent(box(cfg = """{"roomDoorFor":7}""")).isVisible())
    }

    @Test fun `an empty non-structural panel is not shown`() {
        assertFalse(PanelWithContent(box()).isVisible())
    }

    @Test fun `a container survives on its children`() {
        val parent = PanelWithContent(
            box(id = 1),
            childPanels = listOf(PanelWithContent(box(id = 2, parent = 1), metrics = listOf(metric(9)))),
        )
        assertTrue(parent.isVisible())
    }

    // ── Surfaces ────────────────────────────────────────────────────────────

    @Test fun `room panels never bleed onto the home surface`() {
        val panels = listOf(
            PanelWithContent(box(id = 1), metrics = listOf(metric(1))),
            PanelWithContent(box(id = 2, roomId = 5), metrics = listOf(metric(2))),
        )
        assertEquals(listOf(1L), panels.onSurface(null).map { it.panel.id })
        assertEquals(listOf(2L), panels.onSurface(5).map { it.panel.id })
    }

    @Test fun `child panels are not top-level on any surface`() {
        val panels = listOf(
            PanelWithContent(box(id = 2, parent = 1), metrics = listOf(metric(2))),
        )
        assertTrue(panels.onSurface(null).isEmpty())
    }

    // ── Pages ───────────────────────────────────────────────────────────────

    @Test fun `page zero always exists`() {
        // SYMPTOM: "shows page numbers from nowhere".
        assertEquals(listOf(0), pagesOf(emptyList()))
    }

    @Test fun `pages come only from the panels given`() {
        val panels = listOf(
            PanelWithContent(box(id = 1, page = 0), metrics = listOf(metric(1))),
            PanelWithContent(box(id = 2, page = 2), metrics = listOf(metric(2))),
        )
        assertEquals(listOf(0, 2), pagesOf(panels))
    }

    @Test fun `negative pages sort left of the default`() {
        val panels = listOf(
            PanelWithContent(box(id = 1, page = -1), metrics = listOf(metric(1))),
            PanelWithContent(box(id = 2, page = 0), metrics = listOf(metric(2))),
        )
        assertEquals(listOf(-1, 0), pagesOf(panels))
    }

    @Test fun `the remembered page is kept when it still exists`() {
        // SYMPTOM: "the view doesn't start on the same page it does on the
        // thing it's imported from" — desktop always opened the lowest page.
        assertEquals(2, resolvePage(listOf(0, 1, 2), preferred = 2))
    }

    @Test fun `a vanished page falls back to the nearest, not the first`() {
        assertEquals(2, resolvePage(listOf(0, 2), preferred = 3))
    }

    @Test fun `no pages at all resolves to zero`() {
        assertEquals(0, resolvePage(emptyList(), preferred = 4))
    }
}
