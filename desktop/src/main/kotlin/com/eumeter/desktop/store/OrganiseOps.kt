package com.eumeter.desktop.store

import com.eumeter.desktop.model.T
import com.eumeter.ui.organise.OrgItem
import com.eumeter.ui.organise.OrgPlace
import com.eumeter.ui.organise.OrgTarget
import org.json.JSONArray
import org.json.JSONObject

/**
 * ORGANISE'S MOVES ON THE DESKTOP — the phone's HomeViewModel.organise*,
 * one for one, written into this device's layout row (editOwnLayout)
 * instead of the phone's database. The sheet and the model are ui-core's
 * (com.eumeter.ui.organise), the same files the phone compiles; only the
 * writes are the desktop's own, as HomeEditGrid's are (FAMILY_UI §13).
 *
 * Items name metrics by the id they render under; [uidOf] turns that back
 * into the record's uid, which is what a layout link holds.
 */
class OrganiseOps(
    private val store: DesktopStore,
    private val uidOf: (Long) -> String?,
    /** The surface being organised: a cabinet's uid, or null for this record's home. */
    private val drawerUid: String?,
    /** The page in view: where a loose arrival or a new drawer lands. */
    private val page: Int,
) {
    private fun JSONArray?.objects(): List<JSONObject> = (0 until (this?.length() ?: 0)).mapNotNull { this!!.optJSONObject(it) }
    private fun List<JSONObject>.arr(): JSONArray = JSONArray().also { a -> forEach(a::put) }
    private fun JSONObject.panels() = optJSONArray("panels").objects()
    private fun JSONObject.links() = optJSONArray("panelMetrics").objects()
    private fun parentOf(p: JSONObject): Long? = (p.opt("parentPanelId") as? Number)?.toLong()
    private fun metricIdOf(uid: String): Long? =
        store.rows(T.METRICS).firstOrNull { it.optString("uid") == uid }?.let { r -> r.optLong("id").takeIf { it != 0L } }
    private fun link(panelId: Long, uid: String, position: Int) = JSONObject()
        .put("panelId", panelId).put("metricUid", uid).put("position", position)
        .apply { metricIdOf(uid)?.let { put("metricId", it) } }
    private fun nextId(layout: JSONObject) = (layout.panels().maxOfOrNull { it.optLong("id") } ?: 0L) + 1L

    /** One place emptied: a loose panel goes; a drawer keeps the rest and
     *  stays a drawer even down to one thing or none. */
    private fun leave(place: OrgPlace) {
        val mid = place.metricId ?: return
        if (place.loose) { PanelOps.removePanel(store, place.holderId); return }
        val uid = uidOf(mid) ?: return
        store.editOwnLayout {
            val all = panels()
            val holder = all.firstOrNull { it.optLong("id") == place.holderId } ?: return@editOwnLayout
            val links = links()
            val mine = links.filter { it.optLong("panelId") == place.holderId }.sortedBy { it.optInt("position") }
            val rest = mine.filter { it.optString("metricUid") != uid }
            val cfgText = holder.optString("displayConfig", "{}")
            if (rest.size < 2 && !com.eumeter.ui.model.DrawerPanel.isDrawer(cfgText)) {
                val cfg = runCatching { JSONObject(cfgText.ifBlank { "{}" }) }.getOrDefault(JSONObject())
                cfg.put(com.eumeter.ui.model.DrawerPanel.KEY, true)
                if (!cfg.has("panelName")) cfg.put("panelName", place.holderName)
                put("panels", all.map { if (it.optLong("id") == place.holderId) JSONObject(it.toString()).put("displayConfig", cfg.toString()) else it }.arr())
            }
            put("panelMetrics", (links.filter { it.optLong("panelId") != place.holderId } +
                rest.mapIndexed { i, l -> JSONObject(l.toString()).put("position", i) }).arr())
        }
    }

    /** Put [uid] at the target: a drawer's list, or a loose 1×1 panel on the surface. */
    private fun arrive(uid: String, targetDrawer: Long?) {
        if (targetDrawer == null) {
            PanelOps.addPanelForMetric(store, uid, metricIdOf(uid), colSpan = 1, rowSpan = 1, page = page, drawerUid = drawerUid)
            return
        }
        store.editOwnLayout {
            val links = links()
            val mine = links.filter { it.optLong("panelId") == targetDrawer }
            if (mine.any { it.optString("metricUid") == uid }) return@editOwnLayout
            put("panelMetrics", (links + link(targetDrawer, uid, mine.size)).arr())
        }
    }

    /** The row an item that is on no panel here gets: the row it already
     *  has elsewhere, else a program's new app-tile row. */
    private fun rowFor(item: OrgItem): String? = when {
        item.rowId != null -> uidOf(item.rowId!!)
        item.pkg != null -> {
            val m = Ops.createMetric(store, item.name, "WIDGET")
            store.editRow(T.METRICS, m.optString("uid")) {
                put("config", com.eumeter.ui.widget.WidgetSpec(com.eumeter.ui.widget.WidgetKind.APP, desktopTarget = item.pkg!!).toConfig())
            }
            m.optString("uid").ifBlank { null }
        }
        else -> null
    }

    /** The phone's nestPanelInside: [id] into [drawerId], after what is there. */
    private fun nest(id: Long, drawerId: Long) {
        if (id == drawerId) return
        store.editOwnLayout {
            val all = panels()
            // never into itself or anything it holds
            val parent = all.associate { it.optLong("id") to parentOf(it) }
            var up: Long? = drawerId; var hops = 0
            while (up != null && hops++ < 64) { if (up == id) return@editOwnLayout; up = parent[up] }
            val position = links().count { it.optLong("panelId") == drawerId } + all.count { parentOf(it) == drawerId }
            put("panels", all.map { p ->
                if (p.optLong("id") == id) JSONObject(p.toString()).put("parentPanelId", drawerId).put("positionInParent", position) else p
            }.arr())
        }
    }

    /** A new drawer on the surface, on the page in view; its id. */
    private fun newDrawer(name: String): Long? {
        var made: Long? = null
        store.editOwnLayout {
            val all = panels()
            val id = nextId(this)
            val (col, row) = PanelOps.freeSlot(all, drawerUid, page, 2, 2)
            val d = JSONObject().put("id", id).put("gridCol", col).put("gridRow", row)
                .put("gridColSpan", 2).put("gridRowSpan", 2).put("gridPage", page)
                .put("displayConfig", com.eumeter.ui.model.DrawerPanel.config(name.ifBlank { "Drawer" }))
                .put("sortOrder", all.size)
                .apply { drawerUid?.let { put("drawerUid", it) } }
            put("panels", (all + d).arr())
            made = id
        }
        return made
    }

    /**
     * MOVE (or ALSO ADD) the items to [target]. A move leaves every other
     * place on this layer; an add keeps them (the same row, one more
     * window). A drawer or door item moves as a panel; it is never copied.
     */
    fun put(items: List<OrgItem>, target: OrgTarget, move: Boolean) {
        val targetDrawer: Long? = when (target) {
            OrgTarget.Loose -> null
            is OrgTarget.Drawer -> target.id
            is OrgTarget.NewDrawer -> newDrawer(target.name) ?: return
        }
        for (item in items) {
            // A DRAWER OR A DOOR: the panel itself moves.
            val pid = item.panelId
            if (pid != null) {
                if (pid == targetDrawer) continue
                if (targetDrawer != null) nest(pid, targetDrawer)
                else if (item.places.firstOrNull()?.loose == false) {
                    PanelOps.detachChild(store, pid)
                    // onto the page in view, at most 2×2 (the phone's rule)
                    store.editOwnLayout {
                        val all = panels()
                        val p = all.firstOrNull { it.optLong("id") == pid } ?: return@editOwnLayout
                        val cs = p.optInt("gridColSpan", 1).coerceAtMost(2)
                        val rs = p.optInt("gridRowSpan", 1).coerceAtMost(2)
                        val (col, row) = PanelOps.freeSlot(all.filter { it.optLong("id") != pid }, drawerUid, page, cs, rs)
                        put("panels", all.map {
                            if (it.optLong("id") == pid) JSONObject(it.toString()).put("gridCol", col).put("gridRow", row)
                                .put("gridPage", page).put("gridColSpan", cs).put("gridRowSpan", rs) else it
                        }.arr())
                    }
                }
                continue
            }
            val atTarget = item.places.filter { if (targetDrawer == null) it.loose else it.holderId == targetDrawer }
            val others = item.places - atTarget.toSet()
            if (atTarget.isEmpty()) {
                val uid = item.places.firstOrNull()?.metricId?.let(uidOf) ?: rowFor(item) ?: continue
                arrive(uid, targetDrawer)
            }
            if (move) others.forEach { leave(it) }
        }
    }

    /**
     * Focused on a drawer, at ✓: the ticked things go in, the unticked come
     * out — in order, so two changes to the same drawer never drop each other.
     */
    fun apply(drawerId: Long, ins: List<OrgItem>, outs: List<OrgItem>) {
        ins.forEach { addHere(it, drawerId) }
        val leaving = outs.filter { it.panelId == null }.map { o -> o.copy(places = o.places.filter { it.holderId == drawerId }) }
        outs.mapNotNull { it.panelId }.forEach { child ->
            val parentId = PanelOps.panelsOf(store.ownLayoutOrRoom()).firstOrNull { it.optLong("id") == drawerId }?.let(::parentOf)
            if (parentId != null) nest(child, parentId) else PanelOps.detachChild(store, child)
        }
        remove(leaving)
    }

    /** Put [item] in the drawer. A loose copy on the surface moves in; one
     *  in another drawer stays (and shows as twice). */
    private fun addHere(item: OrgItem, drawerId: Long) {
        if (item.places.any { it.holderId == drawerId }) return
        item.panelId?.let { if (it != drawerId) nest(it, drawerId); return }
        val uid = item.places.firstOrNull()?.metricId?.let(uidOf) ?: rowFor(item) ?: return
        arrive(uid, drawerId)
        item.places.filter { it.loose }.forEach { leave(it) }
    }

    /**
     * OFF THIS LAYER: every place here goes. A thing still on a panel
     * somewhere else just loses these windows. One left on NO panel is never
     * archived and never asked about (Jim, 2026-11-07; the phone's
     * reviewOrphans): it stays housed where it is, listed under the gear's
     * "No panel here" — only an app's or widget's row goes quietly to the
     * archive (the program is still in the menu).
     */
    fun remove(items: List<OrgItem>) {
        val leaving = items.filter { it.panelId == null }
        val layout = store.ownLayoutOrRoom()
        val shown = HashMap<String, Int>()
        layout?.links()?.forEach { l -> l.optString("metricUid").takeIf { it.isNotBlank() }?.let { shown[it] = (shown[it] ?: 0) + 1 } }
        val going = HashMap<String, Int>()
        leaving.forEach { i -> i.places.mapNotNull { p -> p.metricId?.let(uidOf) }.forEach { going[it] = (going[it] ?: 0) + 1 } }
        val orphans = going.filter { (uid, n) -> (shown[uid] ?: 0) <= n }.keys
        val rows = store.rows(T.METRICS).filter { it.optString("uid") in orphans }
        val (widgets, real) = rows.partition { it.optString("inputType") == "WIDGET" }
        Prefs.markUnpanelled(real.map { it.optString("uid") })
        leaving.forEach { item -> item.places.forEach { leave(it) } }
        widgets.forEach { Ops.setMetricArchived(store, it, true) }
    }
}
