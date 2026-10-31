package com.eumeter.ui.model

import org.json.JSONObject

/**
 * THE GRID INSIDE A DRAWER (Jim, 2026-10-31: "want to be able to
 * customize inside drawer grid more, and have this arrangement be
 * reflected in drawer icon view in terms of rows and columns" — "real mini
 * grid"). A drawer has its own column count, and each thing in it its own
 * size; things are packed in the drawer's order, each into the first
 * place it fits, like the home grid packs a page. The open drawer and the
 * drawer's Icons front both lay out from [pack], so they always agree.
 *
 * Stored in the DRAWER's displayConfig under "inner":
 *   {"cols": 3, "m": {"<metricId>": "2x1", …}}
 * Metric ids there are device-local and travel through DisplayConfigIds
 * like a compound's rule does. A drawer INSIDE the drawer keeps its size
 * in its own displayConfig ("innerSpan": "2x1") — its own row, portable.
 * Nothing stored = the old look: two columns, every thing 1×1.
 */
object DrawerGrid {
    const val KEY = "inner"
    const val CHILD_SPAN_KEY = "innerSpan"
    const val DEFAULT_COLS = 2
    val COLUMN_CHOICES = listOf(2, 3, 4)
    /** The sizes a thing in a drawer can take (clipped to the columns). */
    val SPAN_CHOICES = listOf(1 to 1, 2 to 1, 1 to 2, 2 to 2, 3 to 1, 4 to 1, 4 to 2)

    data class Cell(val col: Int, val row: Int, val colSpan: Int, val rowSpan: Int)

    fun cols(displayConfig: String?): Int =
        obj(displayConfig)?.optJSONObject(KEY)?.optInt("cols", DEFAULT_COLS)?.coerceIn(1, 6) ?: DEFAULT_COLS

    /** Whether this drawer has been arranged at all. */
    fun arranged(displayConfig: String?): Boolean = obj(displayConfig)?.has(KEY) == true

    fun metricSpan(displayConfig: String?, metricId: Long): Pair<Int, Int> =
        parseSpan(obj(displayConfig)?.optJSONObject(KEY)?.optJSONObject("m")?.optString(metricId.toString(), ""))

    fun childSpan(childDisplayConfig: String?): Pair<Int, Int> =
        parseSpan(obj(childDisplayConfig)?.optString(CHILD_SPAN_KEY, ""))

    fun withCols(displayConfig: String?, cols: Int): String {
        val o = obj(displayConfig) ?: JSONObject()
        val inner = o.optJSONObject(KEY) ?: JSONObject()
        inner.put("cols", cols)
        o.put(KEY, inner)
        return o.toString()
    }

    fun withMetricSpan(displayConfig: String?, metricId: Long, cs: Int, rs: Int): String {
        val o = obj(displayConfig) ?: JSONObject()
        val inner = o.optJSONObject(KEY) ?: JSONObject().put("cols", DEFAULT_COLS)
        val m = inner.optJSONObject("m") ?: JSONObject()
        if (cs == 1 && rs == 1) m.remove(metricId.toString()) else m.put(metricId.toString(), "${cs}x$rs")
        inner.put("m", m)
        o.put(KEY, inner)
        return o.toString()
    }

    fun withChildSpan(childDisplayConfig: String?, cs: Int, rs: Int): String {
        val o = obj(childDisplayConfig) ?: JSONObject()
        if (cs == 1 && rs == 1) o.remove(CHILD_SPAN_KEY) else o.put(CHILD_SPAN_KEY, "${cs}x$rs")
        return o.toString()
    }

    /**
     * Where each thing goes, in order: the first free place it fits,
     * scanning rows top to bottom, left to right. A span wider than the
     * drawer is narrowed to fit.
     */
    fun pack(spans: List<Pair<Int, Int>>, cols: Int): List<Cell> {
        val c = cols.coerceAtLeast(1)
        val taken = HashSet<Pair<Int, Int>>()
        return spans.map { (cs0, rs0) ->
            val cs = cs0.coerceIn(1, c); val rs = rs0.coerceAtLeast(1)
            var row = 0
            while (true) {
                val col = (0..c - cs).firstOrNull { x ->
                    (0 until rs).all { dy -> (0 until cs).all { dx -> (x + dx to row + dy) !in taken } }
                }
                if (col != null) {
                    for (dy in 0 until rs) for (dx in 0 until cs) taken += col + dx to row + dy
                    return@map Cell(col, row, cs, rs)
                }
                row++
            }
            @Suppress("UNREACHABLE_CODE") Cell(0, 0, 1, 1)
        }
    }

    fun rows(cells: List<Cell>): Int = cells.maxOfOrNull { it.row + it.rowSpan } ?: 0

    private fun parseSpan(s: String?): Pair<Int, Int> {
        val parts = s?.split('x') ?: return 1 to 1
        if (parts.size != 2) return 1 to 1
        val cs = parts[0].toIntOrNull() ?: return 1 to 1
        val rs = parts[1].toIntOrNull() ?: return 1 to 1
        return cs.coerceAtLeast(1) to rs.coerceAtLeast(1)
    }

    private fun obj(s: String?): JSONObject? = runCatching { JSONObject(s?.ifBlank { "{}" } ?: "{}") }.getOrNull()
}
