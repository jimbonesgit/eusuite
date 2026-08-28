package com.eumeter.desktop.store

import org.json.JSONArray
import org.json.JSONObject

/**
 * Rearranging the grid.
 *
 * Panels are not a data table — they live inside this device's own LAYOUT
 * row, which is why the desktop could always render a grid but never change
 * one. Editing that row is a local act by design: a layout is offered to
 * other devices and never imposed on them (DesktopStore.adoptLayout), so
 * resizing a panel here rearranges YOUR grid and leaves the phone's alone,
 * which is exactly what the phone does in the other direction.
 *
 * All of these go through [DesktopStore.editOwnLayout], so a room's grid is
 * edited in the room's own per-participant row rather than the main one.
 */
object PanelOps {

    private fun JSONArray.objects(): List<JSONObject> =
        (0 until length()).mapNotNull { optJSONObject(it) }

    private fun List<JSONObject>.toArray(): JSONArray =
        JSONArray().also { arr -> forEach(arr::put) }

    /** The panel rows of a layout, or empty. */
    fun panelsOf(layout: JSONObject?): List<JSONObject> =
        layout?.optJSONArray("panels")?.objects().orEmpty()

    /** Next free numeric panel id in this layout. */
    private fun nextPanelId(layout: JSONObject): Long =
        (panelsOf(layout).maxOfOrNull { it.optLong("id") } ?: 0L) + 1L

    // ── Geometry ────────────────────────────────────────────────────────────

    fun resize(store: DesktopStore, panelId: Long, colSpan: Int, rowSpan: Int): Boolean =
        store.editOwnLayout {
            val updated = panelsOf(this).map { p ->
                if (p.optLong("id") == panelId) {
                    JSONObject(p.toString())
                        .put("gridColSpan", colSpan.coerceIn(1, 4))
                        .put("gridRowSpan", rowSpan.coerceAtLeast(1))
                } else p
            }
            put("panels", updated.toArray())
        }

    fun move(store: DesktopStore, panelId: Long, col: Int, row: Int, page: Int? = null): Boolean =
        store.editOwnLayout {
            val updated = panelsOf(this).map { p ->
                if (p.optLong("id") == panelId) {
                    JSONObject(p.toString())
                        .put("gridCol", col.coerceAtLeast(0))
                        .put("gridRow", row.coerceAtLeast(0))
                        .apply { page?.let { put("gridPage", it) } }
                } else p
            }
            put("panels", updated.toArray())
        }

    /** Per-panel display settings (the renderer's `displayConfig` JSON). */
    fun setDisplayConfig(store: DesktopStore, panelId: Long, displayConfig: String): Boolean =
        store.editOwnLayout {
            val updated = panelsOf(this).map { p ->
                if (p.optLong("id") == panelId) {
                    JSONObject(p.toString()).put("displayConfig", displayConfig)
                } else p
            }
            put("panels", updated.toArray())
        }

    // ── Which metrics a panel shows ─────────────────────────────────────────

    /**
     * Set a panel's metrics, in order.
     *
     * `panelMetrics` links by metric UID as well as id, because the layout
     * travels between devices where a numeric metric id means nothing. Writing
     * only the id is how a panel ends up showing a different metric after a
     * sync, so both are always written.
     */
    fun setMetrics(
        store: DesktopStore,
        panelId: Long,
        metricUidsInOrder: List<String>,
        idOfUid: Map<String, Long>,
    ): Boolean = store.editOwnLayout {
        val others = (optJSONArray("panelMetrics")?.objects().orEmpty())
            .filter { it.optLong("panelId") != panelId }
        val mine = metricUidsInOrder.mapIndexed { index, uid ->
            JSONObject()
                .put("panelId", panelId)
                .put("metricUid", uid)
                .put("position", index)
                .apply { idOfUid[uid]?.let { put("metricId", it) } }
        }
        put("panelMetrics", (others + mine).toArray())
    }

    // ── Adding and removing ─────────────────────────────────────────────────

    /**
     * Put a metric on the grid as its own panel.
     *
     * A metric with no panel is invisible — it exists in the record and
     * appears nowhere — so creating a metric on this device has to be able to
     * place it, or the desktop could define metrics it could never see.
     */
    fun addPanelForMetric(
        store: DesktopStore,
        metricUid: String,
        metricId: Long?,
        colSpan: Int = 2,
        rowSpan: Int = 2,
        page: Int = 0,
    ): Boolean = store.editOwnLayout {
        val id = nextPanelId(this)
        val existing = panelsOf(this)
        // Drop it below everything already on that page rather than guessing
        // at a gap: a panel that lands on top of another is worse than one
        // that lands at the end.
        val nextRow = existing.filter { it.optInt("gridPage") == page }
            .maxOfOrNull { it.optInt("gridRow") + it.optInt("gridRowSpan", 1) } ?: 0
        val panel = JSONObject()
            .put("id", id)
            .put("gridCol", 0)
            .put("gridRow", nextRow)
            .put("gridColSpan", colSpan)
            .put("gridRowSpan", rowSpan)
            .put("gridPage", page)
            .put("displayConfig", "{}")
            .put("sortOrder", existing.size)
        put("panels", (existing + panel).toArray())

        val links = optJSONArray("panelMetrics")?.objects().orEmpty()
        val link = JSONObject()
            .put("panelId", id)
            .put("metricUid", metricUid)
            .put("position", 0)
            .apply { metricId?.let { put("metricId", it) } }
        put("panelMetrics", (links + link).toArray())
    }

    /**
     * Take a panel off the grid.
     *
     * The METRIC is untouched: removing a panel is a display decision, and
     * deleting years of history because someone tidied their home screen would
     * be the worst possible reading of that gesture. Child panels go with
     * their parent, since a child with no parent has nowhere to be drawn.
     */
    fun removePanel(store: DesktopStore, panelId: Long): Boolean = store.editOwnLayout {
        val all = panelsOf(this)
        val doomed = mutableSetOf(panelId)
        // Compound panels nest, so collect descendants before removing.
        var changed = true
        while (changed) {
            changed = false
            all.forEach { p ->
                val parent = p.opt("parentPanelId")
                if (parent is Number && parent.toLong() in doomed && doomed.add(p.optLong("id"))) {
                    changed = true
                }
            }
        }
        put("panels", all.filter { it.optLong("id") !in doomed }.toArray())
        put(
            "panelMetrics",
            (optJSONArray("panelMetrics")?.objects().orEmpty())
                .filter { it.optLong("panelId") !in doomed }.toArray(),
        )
    }

    /** Move a panel to another page of the grid. */
    fun setPage(store: DesktopStore, panelId: Long, page: Int): Boolean =
        store.editOwnLayout {
            val updated = panelsOf(this).map { p ->
                if (p.optLong("id") == panelId) {
                    JSONObject(p.toString()).put("gridPage", page)
                } else p
            }
            put("panels", updated.toArray())
        }
}
