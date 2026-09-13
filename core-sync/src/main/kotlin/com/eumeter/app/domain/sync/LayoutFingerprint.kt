package com.eumeter.app.domain.sync

import org.json.JSONArray
import org.json.JSONObject

/**
 * WHAT A LAYOUT LOOKS LIKE, independent of which device wrote it.
 *
 * A layouts / roomLayouts row carries this device's panel ids, which differ
 * on every device; adopting another device's arrangement re-mints them. So
 * "is this the same arrangement?" cannot compare rows — it compares this:
 * every top-level panel's page, position, span, display config (colour
 * included) and metric uids, children nested by position, sorted. Two
 * devices that have adopted each other's layout fingerprint the same, and
 * that is what stops layout-following from ping-ponging forever (each
 * adoption re-stamps the row, which would otherwise look like news).
 */
object LayoutFingerprint {
    fun of(row: JSONObject): String {
        val panels = row.optJSONArray("panels") ?: JSONArray()
        val links = row.optJSONArray("panelMetrics") ?: JSONArray()
        val metricsOf = HashMap<Long, MutableList<String>>()
        for (i in 0 until links.length()) {
            val l = links.optJSONObject(i) ?: continue
            val uid = l.optString("metricUid").ifBlank { "#" + l.optLong("metricId") }
            metricsOf.getOrPut(l.optLong("panelId")) { mutableListOf() } += uid
        }
        val all = (0 until panels.length()).mapNotNull { panels.optJSONObject(it) }
        val children = all.filter { !it.isNull("parentPanelId") }.groupBy { it.optLong("parentPanelId") }
        fun describe(p: JSONObject): String {
            val kids = children[p.optLong("id")].orEmpty()
                .sortedBy { it.optInt("positionInParent") }
                .joinToString(",", "[", "]") { describe(it) }
            val metrics = metricsOf[p.optLong("id")].orEmpty().sorted().joinToString(",")
            return listOf(
                p.optInt("gridPage"), p.optInt("gridCol"), p.optInt("gridRow"),
                p.optInt("gridColSpan"), p.optInt("gridRowSpan"),
                p.optString("roomUid").ifBlank { p.optString("roomId", "") },
                p.optString("drawerUid"), p.optString("doorRoomUid"),
                p.optString("displayConfig"), metrics, kids,
            ).joinToString("|")
        }
        val tops = all.filter { it.isNull("parentPanelId") }.map { describe(it) }.sorted()
        val md = java.security.MessageDigest.getInstance("SHA-256")
        return md.digest(tops.joinToString("\n").toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}
