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

    /**
     * [act]: what a yes does; true = the prompt's "Delete for good", false = its gentle way. It answers with the line to
     * say and, where eumeter can take it back, what its Undo does.
     */
    class Plan(val ask: RecordAsk.Ask, private val act: (forGood: Boolean) -> Done) {
        class Done(val said: String, val undo: (() -> Unit)?)
        fun run(forGood: Boolean = false): Done = act(forGood || ask.wipes)
    }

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
        // WHERE A THING REALLY IS: the record it was named with, then the main one, then each room's. eufiles tells a thing's
        // record by where its tiles stand, and a thing eumeter has was refused as "not found" when the two differed.
        fun holding(room: String?, has: (DesktopStore) -> Boolean): DesktopStore? =
            (sequenceOf(recordOf(room), main) + main.rows(T.ROOMS).asSequence().filter { it.isLive }.map { recordOf(it.optString("uid")) })
                .filterNotNull().firstOrNull(has)
        val found = ArrayList<RecordAsk.Found>()
        val steps = ArrayList<(forGood: Boolean) -> Unit>()
        val backs = ArrayList<() -> Unit>()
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
                    fun rowIn(s: DesktopStore) = s.rows(T.METRICS).firstOrNull { it.optString("uid") == i.uid && it.isLive }
                    val s = moveStore ?: holding(i.room) { rowIn(it) != null } ?: continue
                    val row = rowIn(s) ?: continue
                    val archived = row.optBoolean("isArchived")
                    if (r.op == RecordAsk.ARCHIVE && archived || r.op == RecordAsk.UNARCHIVE && !archived) continue
                    val entries = if (r.op == RecordAsk.DELETE) s.rows(T.ENTRIES).count { it.isLive && it.optString("metricUid") == i.uid } else null
                    found += RecordAsk.Found(i.copy(name = row.optString("name").ifBlank { i.name }), RecordAsk.noun(row.optString("inputType")),
                        entries?.let { "%,d ${if (it == 1) "entry" else "entries"}".format(it) }, archived = archived)
                    fun archive() { Prefs.clearUnpanelled(listOf(i.uid)); Ops.removePanelsOf(s, i.uid); Ops.setMetricArchived(s, row, true) }
                    fun unarchive() {
                            Ops.setMetricArchived(s, rowIn(s) ?: row, false)
                            val linked = s.ownLayoutOrRoom()?.optJSONArray("panelMetrics")?.let { a -> (0 until a.length()).any { a.optJSONObject(it)?.optString("metricUid") == i.uid } } == true
                            if (!linked) PanelOps.addPanelForMetric(s, i.uid, row.optLong("id").takeIf { it > 0 }, drawerUid = CabinetOps.drawerUidOf(row))
                    }
                    if (!archived && (r.op == RecordAsk.ARCHIVE || r.op == RecordAsk.DELETE)) backs.add { unarchive() }
                    steps.add { forGood ->
                        when (r.op) {
                            RecordAsk.RENAME -> CabinetOps.renameNote(s, i.uid, r.to!!)
                            RecordAsk.ARCHIVE -> archive()
                            RecordAsk.UNARCHIVE -> unarchive()
                            RecordAsk.MOVE -> CabinetOps.moveNoteToDrawer(s, i.uid, moveTarget!!())
                            RecordAsk.DELETE -> if (forGood) { Prefs.clearUnpanelled(listOf(i.uid)); Ops.deleteMetricPermanently(s, row) } else if (!archived) archive()
                        }
                    }
                }
                RecordAsk.Kind.CABINET -> {
                    val s = moveStore ?: holding(i.room) { st -> CabinetOps.drawersLive(st).any { it.optString("uid") == i.uid } } ?: continue
                    val drawers = CabinetOps.drawersLive(s)
                    val d = drawers.firstOrNull { it.optString("uid") == i.uid } ?: continue
                    val isTop = d.strOrNull("parentUid") == null
                    if (r.op == RecordAsk.MOVE && isTop) return null
                    if (r.op == RecordAsk.ARCHIVE || r.op == RecordAsk.UNARCHIVE || r.op == RecordAsk.RESTORE) continue
                    found += RecordAsk.Found(i.copy(name = d.optString("name").ifBlank { i.name }), if (isTop) "cabinet" else "drawer",
                        if (r.op == RecordAsk.DELETE) CabinetOps.drawerContents(s, i.uid).let { if (it == 0) "empty" else "$it inside" } else null)
                    steps.add {
                        when (r.op) {
                            RecordAsk.RENAME -> CabinetOps.renameDrawer(s, i.uid, r.to!!)
                            RecordAsk.MOVE -> moveTarget!!()?.let { CabinetOps.moveDrawer(s, i.uid, it) }
                            RecordAsk.DELETE -> CabinetOps.deleteDrawer(s, i.uid)
                        }
                    }
                }
                RecordAsk.Kind.ROOM -> {
                    // (a room that came by its folder has its row only there, and eumeter lists it all the same; a room the
                    // main record has deleted is gone, whatever its folder's own row still says)
                    val known = main.row(T.ROOMS, i.uid)
                    if (r.op == RecordAsk.RESTORE) {
                        val gone = known?.takeIf { !it.isLive } ?: continue
                        found += RecordAsk.Found(i.copy(name = gone.optString("name").ifBlank { i.name }), "room")
                        steps.add { RoomOps.restoreRoom(main, i.uid, doorStoreOf(gone)) }
                        continue
                    }
                    val row = (known ?: recordOf(i.uid)?.takeIf { it !== main }?.row(T.ROOMS, i.uid))?.takeIf { it.isLive } ?: continue
                    val name = row.optString("name")
                    val isShared = r.op == RecordAsk.DELETE && shared(i.uid, name)
                    // (to a name another room has: refused as a whole, as in eumeter's own name field)
                    if (r.op == RecordAsk.RENAME && RoomOps.named(main).let { all -> com.eumeter.common.RoomNames.taken(r.to.orEmpty(), i.uid, all.firstOrNull { it.uid == i.uid }?.parent, all, was = name) } != null) continue
                    found += RecordAsk.Found(i.copy(name = name.ifBlank { i.name }), "room", sharedWithYou = isShared)
                    if (r.op == RecordAsk.DELETE) backs.add { RoomOps.restoreRoom(main, i.uid, doorStoreOf(row)) }
                    steps.add {
                        if (r.op == RecordAsk.RENAME) {
                            val n = r.to!!.trim()
                            if (known != null) main.editRow(T.ROOMS, i.uid) { put("name", n) }
                            // the room's own record carries the name too (RoomsScreen.renameRoom); its folder is never renamed
                            recordOf(i.uid)?.takeIf { it !== main }?.let { rs -> if (rs.row(T.ROOMS, i.uid) != null) rs.editRow(T.ROOMS, i.uid) { put("name", n) } }
                        } else {
                            recordOf(i.uid)?.takeIf { it !== main }?.let { rs -> Ops.activeSession(rs)?.let { Ops.endSession(rs, it, clear = false) } }
                            if (known == null) main.putRow(T.ROOMS, row); RoomOps.deleteRoom(main, i.uid, doorStoreOf(row)); afterRoomGone(i.uid) }
                    }
                }
            }
        }
        if (found.isEmpty()) return null
        val ask = RecordAsk.ask(r.op, found, r.items.size - found.size, r.to, toLabel)
        return Plan(ask) { forGood ->
            steps.forEach { runCatching { it(forGood) } }
            Plan.Done(RecordAsk.done(r.op, found, forGood), backs.takeIf { RecordAsk.undoable(r.op, found, forGood) }?.let { l -> { l.forEach { b -> runCatching { b() } } } })
        }
    }
}
