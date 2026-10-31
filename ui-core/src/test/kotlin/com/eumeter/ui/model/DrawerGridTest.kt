package com.eumeter.ui.model

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawerGridTest {
    @Test fun packsFirstFitInOrder() {
        // 3 columns: a 2×2, then 1×1s fill the gap beside it, then below.
        val cells = DrawerGrid.pack(listOf(2 to 2, 1 to 1, 1 to 1, 1 to 1, 3 to 1), 3)
        assertEquals(DrawerGrid.Cell(0, 0, 2, 2), cells[0])
        assertEquals(DrawerGrid.Cell(2, 0, 1, 1), cells[1])
        assertEquals(DrawerGrid.Cell(2, 1, 1, 1), cells[2])
        assertEquals(DrawerGrid.Cell(0, 2, 1, 1), cells[3])
        assertEquals(DrawerGrid.Cell(0, 3, 3, 1), cells[4])
        assertEquals(4, DrawerGrid.rows(cells))
    }

    @Test fun tooWideIsNarrowed() {
        assertEquals(DrawerGrid.Cell(0, 0, 2, 1), DrawerGrid.pack(listOf(4 to 1), 2)[0])
    }

    @Test fun unarrangedIsTwoColumnsOfOnes() {
        assertEquals(2, DrawerGrid.cols("{}"))
        assertEquals(1 to 1, DrawerGrid.metricSpan("{}", 5))
        assertTrue(!DrawerGrid.arranged("{\"drawer\":true}"))
    }

    @Test fun spansRoundTripAndRemap() {
        var cfg = DrawerGrid.withCols("{\"drawer\":true}", 3)
        cfg = DrawerGrid.withMetricSpan(cfg, 7, 2, 1)
        assertEquals(3, DrawerGrid.cols(cfg))
        assertEquals(2 to 1, DrawerGrid.metricSpan(cfg, 7))
        val moved = DisplayConfigIds.remap(cfg, mapOf(7L to 70L))
        assertEquals(2 to 1, DrawerGrid.metricSpan(moved, 70))
        assertEquals(1 to 1, DrawerGrid.metricSpan(moved, 7))
        assertTrue(JSONObject(moved).optBoolean("drawer"))
        // Back to 1×1 drops the entry.
        assertEquals(1 to 1, DrawerGrid.metricSpan(DrawerGrid.withMetricSpan(cfg, 7, 1, 1), 7))
    }
}
