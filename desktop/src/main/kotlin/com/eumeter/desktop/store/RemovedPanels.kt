package com.eumeter.desktop.store

import com.eumeter.app.domain.sync.LayoutDiff
import com.eumeter.desktop.model.T
import org.json.JSONObject

/**
 * THE REMOVED-PANELS SHELF (Jim, 2026-11-09): the record-wide, synced
 * `removedPanels` table, written by every device's layout diff
 * (DesktopStore.recordRemovedPanels, the phone's HomeViewModel) and read
 * here for the gear's "Removed panels". Restore puts a row's snapshot back
 * (PanelOps.restoreSubtree), un-archives what the removal archived, and
 * retires the row — a tombstone that travels, so no device offers it again.
 */
object RemovedPanels {
    const val TABLE = LayoutDiff.TABLE

    fun live(store: DesktopStore): List<JSONObject> =
        LayoutDiff.live(store.rows(TABLE).filter { it.optString("roomUid", "") == "" }, System.currentTimeMillis())

    fun restore(store: DesktopStore, uid: String): Boolean {
        val row = store.rows(TABLE).firstOrNull { it.optString("uid") == uid } ?: return false
        val snap = row.optJSONObject("snapshot") ?: return false
        val links = snap.optJSONArray("links")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
        val uids = links.map { it.optString("metricUid") }.filter { it.isNotBlank() }.toSet()
        val metrics = store.rows(T.METRICS)
        // Back from the archive: a removal archives app tiles quietly; the thing is wanted again.
        uids.forEach { u -> metrics.firstOrNull { it.optString("uid") == u && it.optBoolean("isArchived") }?.let { Ops.setMetricArchived(store, it, false) } }
        Prefs.clearUnpanelled(uids)
        val ok = PanelOps.restoreSubtree(store, snap)
        if (ok) store.editRow(TABLE, uid) { put("restoredAt", System.currentTimeMillis()); put("deletedAt", System.currentTimeMillis()) }
        return ok
    }

    /** The per-device shelf file this replaced (one day old): its rows join the table once, then it goes. */
    fun importLegacyShelf(store: DesktopStore) {
        val old = Prefs.removedDrawers()
        if (old.isEmpty()) return
        val existing = store.rows(TABLE)
        val now = System.currentTimeMillis()
        old.forEach { o ->
            val links = o.optJSONArray("links")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
            val sig = links.map { it.optString("metricUid") }.sorted().joinToString(",")
            if (existing.any { it.optString("sig") == sig && it.isNull("restoredAt") }) return@forEach
            store.putRow(TABLE, JSONObject()
                .put("uid", o.optString("id").ifBlank { java.util.UUID.randomUUID().toString() })
                .put("name", o.optString("name").ifBlank { "Drawer" })
                .put("kind", "drawer")
                .put("roomUid", o.optString("roomUid", ""))
                .put("count", o.optInt("count"))
                .put("sig", sig)
                .put("removedAt", o.optLong("removedAt", now))
                .put("updatedAt", now)
                .put("writerId", store.writerId)
                .put("snapshot", JSONObject().put("panels", o.optJSONArray("panels")).put("links", o.optJSONArray("links"))))
        }
        Prefs.clearRemovedDrawers()
    }
}
