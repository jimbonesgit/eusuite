package com.eumeter.app.domain.sync

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The "documents" morning (2026-11-09), as a test: what the shelf must and must not list. */
class LayoutDiffTest {
    private fun panel(id: Long, col: Int, row: Int, parent: Long? = null, cfg: String = "{}") = JSONObject()
        .put("id", id).put("gridCol", col).put("gridRow", row).put("gridColSpan", 1).put("gridRowSpan", 1)
        .put("gridPage", 0).put("displayConfig", cfg).put("sortOrder", 0)
        .apply { if (parent != null) put("parentPanelId", parent).put("positionInParent", 1) else put("parentPanelId", JSONObject.NULL) }
    private fun link(panelId: Long, uid: String, pos: Int = 0) = JSONObject().put("panelId", panelId).put("metricUid", uid).put("position", pos)
    private fun layout(panels: List<JSONObject>, links: List<JSONObject>) = JSONObject()
        .put("panels", JSONArray().apply { panels.forEach { put(it) } })
        .put("panelMetrics", JSONArray().apply { links.forEach { put(it) } })
    private val names = mapOf("acrobat" to "Adobe Acrobat", "docs" to "Docs", "screenoff" to "Screen off", "word" to "Word")

    @Test fun `a nested drawer that vanishes in an adoption is listed with its snapshot`() {
        val before = layout(
            listOf(panel(42597, 6, 12), panel(42608, 6, 13, parent = 42597, cfg = """{"panelName":"documents"}""")),
            listOf(link(42597, "screenoff"), link(42608, "acrobat"), link(42608, "docs", 1), link(42608, "word", 2)),
        )
        // Renumbered by the adoption, documents gone, its apps held by nothing.
        val after = layout(listOf(panel(43000, 6, 12)), listOf(link(43000, "screenoff")))
        val rows = LayoutDiff.removed(before, after, 1_000L, "w", "") { names[it] }
        assertEquals(1, rows.size)
        val r = rows[0]
        assertEquals("documents", r.optString("name"))   // the drawer inside, never "Screen off +3"

        assertEquals("drawer", r.optString("kind"))
        assertEquals(3, r.optInt("count"))
        assertEquals(1, r.getJSONObject("snapshot").getJSONArray("panels").length())
        assertEquals(3, r.getJSONObject("snapshot").getJSONArray("links").length())
    }

    @Test fun `renumbering alone, or nesting a drawer into another panel, lists nothing`() {
        val before = layout(
            listOf(panel(1, 0, 0), panel(2, 0, 1, cfg = """{"panelName":"documents"}""")),
            listOf(link(1, "screenoff"), link(2, "acrobat"), link(2, "docs", 1)),
        )
        val renumbered = layout(
            listOf(panel(10, 0, 0), panel(20, 0, 1, cfg = """{"panelName":"documents"}""")),
            listOf(link(10, "screenoff"), link(20, "acrobat"), link(20, "docs", 1)),
        )
        val nested = layout(
            listOf(panel(1, 0, 0), panel(2, 0, 1, parent = 1, cfg = """{"panelName":"documents"}""")),
            listOf(link(1, "screenoff"), link(2, "acrobat"), link(2, "docs", 1)),
        )
        assertTrue(LayoutDiff.removed(before, renumbered, 1L, "w", "") { names[it] }.isEmpty())
        assertTrue(LayoutDiff.removed(before, nested, 1L, "w", "") { names[it] }.isEmpty())
    }

    @Test fun `a lone metric joining a drawer is not a loss, a lone metric losing its panel is`() {
        val before = layout(listOf(panel(1, 0, 0), panel(2, 1, 0)), listOf(link(1, "acrobat"), link(2, "docs")))
        val merged = layout(listOf(panel(1, 0, 0)), listOf(link(1, "acrobat"), link(1, "docs", 1)))
        assertTrue(LayoutDiff.removed(before, merged, 1L, "w", "") { names[it] }.isEmpty())
        val gone = layout(listOf(panel(1, 0, 0)), listOf(link(1, "acrobat")))
        val rows = LayoutDiff.removed(before, gone, 1L, "w", "") { names[it] }
        assertEquals(listOf("Docs"), rows.map { it.optString("name") })
        assertEquals("panel", rows[0].optString("kind"))
    }

    @Test fun `a door to a cabinet that leaves the grid is listed once`() {
        val before = layout(listOf(panel(1, 0, 0, cfg = """{"drawerDoorFor":"cab-1","panelName":"Work"}""")), emptyList())
        val rows = LayoutDiff.removed(before, layout(emptyList(), emptyList()), 1L, "w", "") { names[it] }
        assertEquals(listOf("door"), rows.map { it.optString("kind") })
        assertEquals("Work", rows[0].optString("name"))
        assertTrue(LayoutDiff.dedupe(rows, rows, 2L).isEmpty())
    }
}
