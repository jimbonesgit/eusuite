package com.eumeter.desktop.store

import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.strOrNull
import com.eumeter.ui.files.core.RecordAsk
import org.json.JSONObject

/**
 * EUFILES' RECORD NAVIGATOR ASKS, ON THE COMPUTER (docs/EUFILES_RECORD_OPS.md
 * §5) — the phone's FamilyRecordOps over the desktop store. [plan] finds
 * every named thing in ITS record (the main store, or the room's), words
 * eumeter's confirmation ([RecordAsk.ask]) and returns what to run on yes;
 * nothing changes before that. Each step is the desktop's own operation:
 * CabinetOps for housing and cabinets, Ops for archive and delete, RoomOps
 * for rooms. Moves stay inside one record.
 */
object FamilyRecordDesk {

    class Plan(val ask: RecordAsk.Ask, val run: () -> Unit)

    /**
     * [recordOf]: the store holding a record (null = main) or null when this
     * computer doesn't hold it; [shared]: is a room shared with this person.
     */
    fun plan(
        main: DesktopStore, r: RecordAsk.Request,
        recordOf: (String?) -> DesktopStore?,
        shared: (uid: String, name: String) -> Boolean,
        doorStoreOf: (roomRow: JSONObject) -> DesktopStore,
        afterRoomGone: (String) -> Unit = {},
    ): Plan? {
        if (RecordAsk.vet(r) != null) return null
        val found = ArrayList<RecordAsk.Found>()
        val steps = ArrayList<() -> Unit>()
        var toLabel: String? = null
        // a move: one record, and the destination in it
        val moveStore = if (r.op == RecordAsk.MOVE) recordOf(r.items.first().room) ?: return null else null
        var moveTarget: (() -> String?)? = null
        if (moveStore != null) {
            val to = r.to!!
            when (to) {
                RecordAsk.TO_HOME -> { toLabel = "Home"; moveTarget = { null } }
                RecordAsk.TO_UNSORTED -> { toLabel = "Unsorted"; moveTarget = { CabinetOps.ensureUnsorted(moveStore).optString("uid") } }
                else -> {
                    val drawers = CabinetOps.drawersLive(moveStore)
                    drawers.firstOrNull { it.optString("uid") == to } ?: return null
                    toLabel = CabinetOps.chain(to, drawers).joinToString(" › ") { it.optString("name") }.ifBlank { "Unsorted" }
                    moveTarget = { to }
                }
            }
        }
        for (i in r.items) {
            when (i.kind) {
                RecordAsk.Kind.THING -> {
                    val s = moveStore ?: recordOf(i.room) ?: continue
                    val row = s.rows(T.METRICS).firstOrNull { it.optString("uid") == i.uid && it.isLive } ?: continue
                    val archived = row.optBoolean("isArchived")
                    if (r.op == RecordAsk.ARCHIVE && archived || r.op == RecordAsk.UNARCHIVE && !archived) continue
                    val entries = if (r.op == RecordAsk.DELETE) s.rows(T.ENTRIES).count { it.isLive && it.optString("metricUid") == i.uid } else null
                    found += RecordAsk.Found(i.copy(name = row.optString("name").ifBlank { i.name }), RecordAsk.noun(row.optString("inputType")),
                        entries?.let { "%,d ${if (it == 1) "entry" else "entries"}".format(it) })
                    val step: () -> Unit = when (r.op) {
                        RecordAsk.RENAME -> { { CabinetOps.renameNote(s, i.uid, r.to!!) } }
                        RecordAsk.ARCHIVE -> { { Prefs.clearUnpanelled(listOf(i.uid)); Ops.removePanelsOf(s, i.uid); Ops.setMetricArchived(s, row, true) } }
                        RecordAsk.UNARCHIVE -> { {
                            Ops.setMetricArchived(s, row, false)
                            val linked = s.ownLayoutOrRoom()?.optJSONArray("panelMetrics")?.let { a -> (0 until a.length()).any { a.optJSONObject(it)?.optString("metricUid") == i.uid } } == true
                            if (!linked) PanelOps.addPanelForMetric(s, i.uid, row.optLong("id").takeIf { it > 0 }, drawerUid = CabinetOps.drawerUidOf(row))
                        } }
                        RecordAsk.MOVE -> { val t = moveTarget!!; { CabinetOps.moveNoteToDrawer(s, i.uid, t()) } }
                        else -> { { Prefs.clearUnpanelled(listOf(i.uid)); Ops.deleteMetricPermanently(s, row) } }
                    }
                    steps.add(step)
                }
                RecordAsk.Kind.CABINET -> {
                    val s = moveStore ?: recordOf(i.room) ?: continue
                    val drawers = CabinetOps.drawersLive(s)
                    val d = drawers.firstOrNull { it.optString("uid") == i.uid } ?: continue
                    val isTop = d.strOrNull("parentUid") == null
                    if (r.op == RecordAsk.MOVE && isTop) return null
                    if (r.op == RecordAsk.ARCHIVE || r.op == RecordAsk.UNARCHIVE) continue
                    found += RecordAsk.Found(i.copy(name = d.optString("name").ifBlank { i.name }), if (isTop) "cabinet" else "drawer",
                        if (r.op == RecordAsk.DELETE) CabinetOps.drawerContents(s, i.uid).let { if (it == 0) "empty" else "$it inside" } else null)
                    val step: () -> Unit = when (r.op) {
                        RecordAsk.RENAME -> { { CabinetOps.renameDrawer(s, i.uid, r.to!!) } }
                        RecordAsk.MOVE -> { val t = moveTarget!!; { t()?.let { CabinetOps.moveDrawer(s, i.uid, it) }; Unit } }
                        else -> { { CabinetOps.deleteDrawer(s, i.uid) } }
                    }
                    steps.add(step)
                }
                RecordAsk.Kind.ROOM -> {
                    val row = main.row(T.ROOMS, i.uid)?.takeIf { it.isLive } ?: continue
                    val name = row.optString("name")
                    val isShared = r.op == RecordAsk.DELETE && shared(i.uid, name)
                    found += RecordAsk.Found(i.copy(name = name.ifBlank { i.name }), "room", sharedWithYou = isShared)
                    val step: () -> Unit = when (r.op) {
                        RecordAsk.RENAME -> { {
                            val n = r.to!!.trim()
                            main.editRow(T.ROOMS, i.uid) { put("name", n) }
                            // the room's own record carries the name too (RoomsScreen.renameRoom); its folder is never renamed
                            recordOf(i.uid)?.takeIf { it !== main }?.let { rs -> if (rs.row(T.ROOMS, i.uid) != null) rs.editRow(T.ROOMS, i.uid) { put("name", n) } }
                        } }
                        else -> { { RoomOps.deleteRoom(main, i.uid, doorStoreOf(row)); afterRoomGone(i.uid) } }
                    }
                    steps.add(step)
                }
            }
        }
        if (found.isEmpty()) return null
        val ask = RecordAsk.ask(r.op, found, r.items.size - found.size, r.to, toLabel)
        return Plan(ask) { steps.forEach { runCatching { it() } } }
    }
}
