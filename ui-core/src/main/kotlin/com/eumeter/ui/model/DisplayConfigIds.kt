package com.eumeter.ui.model

import org.json.JSONArray
import org.json.JSONObject

/**
 * Metric ids inside a panel's `displayConfig` are DEVICE-LOCAL.
 *
 * A compound panel's custom satisfaction rule (`satisfactionRule`, leaves
 * `{"metric": id}`) and its goal expression (`panelGoalExpr`, nodes with
 * `"metricId"`) name metrics by the numeric id of whichever device wrote
 * the layout. The phone's ids are Room row ids; the desktop renders under
 * uid-derived ids. Read on any other device, every leaf resolved to
 * nothing, the rule evaluated false and the compound drew grey — inputs
 * coloured on the phone, not on the desktop (Jim).
 *
 * The layout row itself carries the key: every `panelMetrics` entry pairs
 * the writer's `metricId` with the portable `metricUid`. So a reader
 * builds writer-id → local-id from those pairs and rewrites the config
 * through it, and a writer does the reverse before saving. Ids with no
 * pairing are left as they are — never guessed.
 */
object DisplayConfigIds {

    /** writer-id → local-id, from a layout's `panelMetrics` rows. */
    fun mapOf(panelMetrics: JSONArray?, localIdOfUid: (String) -> Long?): Map<Long, Long> {
        val out = HashMap<Long, Long>()
        if (panelMetrics == null) return out
        for (i in 0 until panelMetrics.length()) {
            val pm = panelMetrics.optJSONObject(i) ?: continue
            if (pm.isNull("metricId")) continue
            val foreign = pm.optLong("metricId")
            val uid = pm.optString("metricUid").takeIf { it.isNotBlank() } ?: continue
            val local = localIdOfUid(uid) ?: continue
            out[foreign] = local
        }
        return out
    }

    /** [displayConfig] with every metric reference rewritten through [idMap]. */
    fun remap(displayConfig: String, idMap: Map<Long, Long>): String {
        if (idMap.isEmpty()) return displayConfig
        val cfg = runCatching { JSONObject(displayConfig) }.getOrNull() ?: return displayConfig
        var changed = false
        cfg.optJSONObject("satisfactionRule")?.let { changed = remapRule(it, idMap) || changed }
        cfg.optJSONObject("panelGoalExpr")?.let { changed = remapGoal(it, idMap) || changed }
        // A drawer's inner grid names its things' sizes by metric id (DrawerGrid).
        cfg.optJSONObject(DrawerGrid.KEY)?.optJSONObject("m")?.let { m ->
            val moved = JSONObject()
            var any = false
            for (k in m.keys()) {
                val to = k.toLongOrNull()?.let { idMap[it] }
                if (to != null) any = true
                moved.put((to ?: k).toString(), m.get(k))
            }
            if (any) { cfg.getJSONObject(DrawerGrid.KEY).put("m", moved); changed = true }
        }
        return if (changed) cfg.toString() else displayConfig
    }

    private fun remapRule(node: JSONObject, idMap: Map<Long, Long>): Boolean {
        var changed = false
        if (node.has("metric") && !node.isNull("metric")) {
            idMap[node.optLong("metric")]?.let { node.put("metric", it); changed = true }
        }
        node.optJSONArray("children")?.let { arr ->
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { changed = remapRule(it, idMap) || changed }
            }
        }
        return changed
    }

    private fun remapGoal(node: JSONObject, idMap: Map<Long, Long>): Boolean {
        var changed = false
        if (node.has("metricId") && !node.isNull("metricId")) {
            idMap[node.optLong("metricId")]?.let { node.put("metricId", it); changed = true }
        }
        node.optJSONArray("children")?.let { arr ->
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { changed = remapGoal(it, idMap) || changed }
            }
        }
        node.optJSONObject("check")?.let { changed = remapGoal(it, idMap) || changed }
        return changed
    }
}
