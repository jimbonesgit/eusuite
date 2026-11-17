package com.eumeter.app.domain.sync

import org.json.JSONArray
import org.json.JSONObject

/**
 * REMOVED PANELS (Jim, 2026-11-09: "if one layout had a panel, then it
 * doesn't, it's not a genius to figure out the panel is gone and show it
 * in removed panels"). Pure logic over two layout rows — the shape every
 * device writes to `layouts`/`roomLayouts` (panels + panelMetrics, each
 * link naming its metric's uid) — so one rule serves the phone, the
 * desktop and any device that adopts another's arrangement.
 *
 * A panel of [before] counts as REMOVED when no panel of [after] holds the
 * same set of metrics (the same set may have moved, been renumbered by an
 * adoption, or been nested — none of those is a loss), and either it was a
 * compound (a drawer: more than one metric, something nested, or the drawer
 * flag) or at least one of its metrics has NO panel at all any more. A lone
 * metric that merely joined a drawer is not listed; a lone metric whose
 * panel went is. A door is removed when no door to the same place remains.
 * Only the top-most removed panel of a subtree is recorded — its snapshot
 * carries everything nested in it.
 *
 * Rows go to the `removedPanels` table: record-wide, synced, LWW by uid, so
 * whichever device notices, every device can list and restore it.
 */
object LayoutDiff {
    const val TABLE = "removedPanels"
    /** How long a removed panel stays on the shelf. */
    const val KEEP_MS = 30L * 24 * 3600 * 1000

    private fun objects(a: JSONArray?): List<JSONObject> =
        (0 until (a?.length() ?: 0)).mapNotNull { a!!.optJSONObject(it) }

    private fun cfg(p: JSONObject): JSONObject =
        runCatching { JSONObject(p.optString("displayConfig", "{}").ifBlank { "{}" }) }.getOrDefault(JSONObject())

    private fun doorTarget(p: JSONObject): String? = cfg(p).let { c ->
        c.optString("drawerDoorFor", "").takeIf { it.isNotBlank() }?.let { "drawer:$it" }
            ?: c.optLong("roomDoorFor", -1L).takeIf { it > 0 }?.let { "room:$it" }
            ?: p.optString("doorRoomUid", "").takeIf { it.isNotBlank() }?.let { "roomUid:$it" }
    }

    private class Side(row: JSONObject?) {
        val panels = objects(row?.optJSONArray("panels"))
        val links = objects(row?.optJSONArray("panelMetrics"))
        val byId = panels.associateBy { it.optLong("id") }
        val children: Map<Long, List<JSONObject>> = panels.filter { it.opt("parentPanelId") is Number }
            .groupBy { (it.opt("parentPanelId") as Number).toLong() }
        val linksByPanel = links.groupBy { it.optLong("panelId") }
        val heldUids: Set<String> = links.map { it.optString("metricUid") }.filter { it.isNotBlank() }.toSet()
        fun uidsUnder(id: Long): List<String> =
            linksByPanel[id].orEmpty().map { it.optString("metricUid") }.filter { it.isNotBlank() } +
                children[id].orEmpty().flatMap { uidsUnder(it.optLong("id")) }
        fun sig(id: Long): String = uidsUnder(id).sorted().joinToString(",")
        fun ownSig(id: Long): String = linksByPanel[id].orEmpty().map { it.optString("metricUid") }.filter { it.isNotBlank() }.sorted().joinToString(",")
        fun subtree(id: Long): List<JSONObject> =
            listOfNotNull(byId[id]) + children[id].orEmpty().flatMap { subtree(it.optLong("id")) }
    }

    fun removed(
        before: JSONObject?,
        after: JSONObject?,
        now: Long,
        writerId: String,
        /** The room this layout belongs to; "" for the record's home. */
        roomUid: String,
        nameOf: (String) -> String?,
    ): List<JSONObject> {
        if (before == null) return emptyList()
        val b = Side(before); val a = Side(after)
        // A panel is judged by its OWN metrics: the same set held by any
        // panel afterwards (moved, renumbered, nested — no matter) means it
        // is still there, and only what it holds is looked at next. This is
        // what makes the drawer INSIDE Screen off the thing listed, not
        // "Screen off +3" with Screen off still on the grid.
        val afterOwnSigs = a.panels.map { a.ownSig(it.optLong("id")) }.filter { it.isNotEmpty() }.toSet()
        val afterDoors = a.panels.mapNotNull(::doorTarget).toSet()
        val covered = HashSet<Long>()
        val out = ArrayList<JSONObject>()
        fun absent(id: Long): Boolean = b.ownSig(id).let { it.isNotEmpty() && it !in afterOwnSigs }
        fun anyDescendantPresent(id: Long): Boolean = b.children[id].orEmpty().any { c ->
            val cid = c.optLong("id")
            (b.ownSig(cid).isNotEmpty() && !absent(cid)) || anyDescendantPresent(cid)
        }
        // Top-level first, so a removed drawer covers what it held.
        val ordered = b.panels.sortedBy { if (it.opt("parentPanelId") is Number) 1 else 0 }
        for (p in ordered) {
            val id = p.optLong("id")
            if (id in covered) continue
            val own = b.linksByPanel[id].orEmpty()
            val kids = b.children[id].orEmpty()
            val door = doorTarget(p)
            val ownSig = b.ownSig(id)
            val compound = own.size > 1 || kids.isNotEmpty() || cfg(p).optBoolean("drawer", false)
            val isRemoved = when {
                door != null && own.isEmpty() && kids.isEmpty() -> door !in afterDoors
                // A container with no metrics of its own: gone only when everything it held is gone too.
                ownSig.isEmpty() -> kids.isNotEmpty() && b.uidsUnder(id).isNotEmpty() && !anyDescendantPresent(id)
                ownSig in afterOwnSigs -> false
                else -> compound || b.uidsUnder(id).any { it !in a.heldUids }
            }
            if (!isRemoved) continue
            val sig = b.sig(id)
            // Nested panels that still live elsewhere are not taken into the snapshot (a restore must not duplicate them).
            fun gone(sub: List<JSONObject>): List<JSONObject> = sub.filter { q -> q.optLong("id") == id || b.ownSig(q.optLong("id")).isEmpty() || absent(q.optLong("id")) }
            val sub = gone(b.subtree(id))
            b.subtree(id).forEach { covered += it.optLong("id") }
            val subIds = sub.map { it.optLong("id") }.toSet()
            val uids = b.uidsUnder(id)
            val names = uids.mapNotNull(nameOf)
            val panelName = cfg(p).optString("panelName", "")
            val kind = when {
                door != null && own.isEmpty() && kids.isEmpty() -> "door"
                own.size > 1 || kids.isNotEmpty() || cfg(p).optBoolean("drawer", false) -> "drawer"
                else -> "panel"
            }
            val name = panelName.ifBlank {
                when {
                    kind == "door" -> if (door!!.startsWith("drawer:")) "Cabinet door" else "Room door"
                    names.isEmpty() -> "Panel"
                    names.size == 1 -> names[0]
                    else -> "${names[0]} +${names.size - 1}"
                }
            }
            out += JSONObject()
                .put("uid", java.util.UUID.randomUUID().toString())
                .put("name", name)
                .put("kind", kind)
                .put("roomUid", roomUid)
                .put("drawerUid", p.optString("drawerUid", ""))
                .put("count", own.size + kids.size)
                .put("sig", if (door != null && sig.isEmpty()) door else sig)
                .put("removedAt", now)
                .put("updatedAt", now)
                .put("writerId", writerId)
                .put("snapshot", JSONObject()
                    .put("panels", JSONArray().apply { sub.forEach { put(JSONObject(it.toString())) } })
                    .put("links", JSONArray().apply { b.links.filter { it.optLong("panelId") in subIds }.forEach { put(JSONObject(it.toString())) } }))
        }
        return out
    }

    /** What a row IS, for the list: a door says which kind — cabinet or room (its sig is its target). */
    fun shownKind(row: JSONObject): String = row.optString("kind").let { k ->
        if (k != "door") k else if (row.optString("sig").startsWith("drawer:")) "cabinet door" else "room door"
    }

    /**
     * A row's name for the list; an old row's bare "Door" says its kind. A
     * nameless tile's row is written "Panel" (the stored value stays as it
     * always was) and reads "Tile", the word the app uses for it.
     */
    fun shownName(row: JSONObject): String = row.optString("name").let { n ->
        when {
            n == "Door" && row.optString("kind") == "door" -> shownKind(row).replaceFirstChar { it.uppercase() }
            n.isBlank() || (n == "Panel" && row.optString("kind") == "panel") -> "Tile"
            else -> n
        }
    }

    /** Rows not tombstoned, not restored, newer than [KEEP_MS]; newest first. */
    fun live(rows: List<JSONObject>, now: Long): List<JSONObject> = rows
        .filter { it.isNull("deletedAt") && it.isNull("restoredAt") && now - it.optLong("removedAt") < KEEP_MS }
        .sortedByDescending { it.optLong("removedAt") }

    /** Drop [fresh] rows whose signature a live row already carries from the last day — the same loss seen twice. */
    fun dedupe(fresh: List<JSONObject>, existing: List<JSONObject>, now: Long): List<JSONObject> {
        val recent = live(existing, now).filter { now - it.optLong("removedAt") < 24 * 3600_000L }.map { it.optString("sig") }.toSet()
        return fresh.filter { it.optString("sig") !in recent }
    }
}
