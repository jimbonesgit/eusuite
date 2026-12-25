package com.eumeter.app.family

import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.data.local.dao.DrawerDao
import com.eumeter.app.data.local.dao.MetricDao
import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.domain.model.Filing
import com.eumeter.app.domain.model.Panel
import com.eumeter.app.domain.model.PanelWithMetrics
import com.eumeter.app.domain.model.allMetricIds
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PanelRepository
import com.eumeter.app.domain.usecase.ArchiveNoteUseCase
import com.eumeter.app.domain.usecase.DrawerAdminUseCase
import com.eumeter.app.domain.usecase.FileNoteUseCase
import com.eumeter.app.domain.usecase.RepairCabinetsUseCase
import com.eumeter.app.domain.usecase.RoomSyncSupport
import com.eumeter.app.ui.ActiveRoomStore
import com.eumeter.ui.files.core.RecordAsk
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * EUFILES' RECORD NAVIGATOR ASKS (docs/EUFILES_RECORD_OPS.md §5): rename,
 * move, archive, unarchive, delete — one thing or many. Found here by uid,
 * worded by eumeter ([RecordAsk.ask], MainActivity shows it), and on yes
 * done with eumeter's OWN use cases: the cabinet admin, the filing move,
 * the archive use case, the deletes eumeter's Manage and room menus do.
 * Moves stay inside one record; a move into or out of a room is eumeter's
 * own informed drag, never this.
 */
@Singleton
class FamilyRecordOps @Inject constructor(
    private val metricDao: MetricDao,
    private val entryDao: com.eumeter.app.data.local.dao.MetricEntryDao,
    private val metricRepository: MetricRepository,
    private val panelRepository: PanelRepository,
    private val roomDao: RoomDao,
    private val drawerDao: DrawerDao,
    private val drawerAdmin: DrawerAdminUseCase,
    private val fileNote: FileNoteUseCase,
    private val repairCabinets: RepairCabinetsUseCase,
    private val archiveNote: ArchiveNoteUseCase,
    private val settings: SettingsDataStore,
    private val deletes: FamilyDeletes,
    private val activeRoomStore: ActiveRoomStore,
) {
    /** What was found, ready to confirm. */
    class Plan(val request: RecordAsk.Request, val ask: RecordAsk.Ask, val found: List<RecordAsk.Found>, val target: String?)

    /** The confirmation for [r], or null when nothing it names is here (or the move can't be done here). */
    suspend fun find(r: RecordAsk.Request): Plan? {
        if (RecordAsk.vet(r) != null) return null
        val metrics = metricDao.getAllLiveSuspend().filter { it.deletedAt == null }.associateBy { it.uid }
        val drawers = drawerDao.getLive()
        val rooms = roomDao.getAllRoomsForBackup().filter { it.deletedAt == null }.associateBy { it.uid }
        val links = runCatching { deletes.sharedLinks() }.getOrDefault(emptyMap())
        val found = r.items.mapNotNull { i ->
            when (i.kind) {
                RecordAsk.Kind.THING -> metrics[i.uid]?.let { m ->
                    val n = if (r.op == RecordAsk.DELETE) runCatching { entryDao.countAllForMetric(m.id) }.getOrNull() else null
                    RecordAsk.Found(i.copy(name = m.name.ifBlank { i.name }), RecordAsk.noun(m.inputType),
                        n?.let { "%,d ${if (it == 1) "entry" else "entries"}".format(it) }, archived = m.isArchived)
                }?.takeIf { f ->
                    when (r.op) {
                        RecordAsk.ARCHIVE -> metrics[i.uid]?.isArchived == false
                        RecordAsk.UNARCHIVE -> metrics[i.uid]?.isArchived == true
                        else -> true
                    } && f.item.uid.isNotEmpty()
                }
                RecordAsk.Kind.CABINET -> drawers.firstOrNull { it.uid == i.uid }?.let { d ->
                    RecordAsk.Found(i.copy(name = d.name.ifBlank { i.name }), if (d.parentUid == null) "cabinet" else "drawer",
                        if (r.op == RecordAsk.DELETE) drawerAdmin.contents(d.uid).let { if (it == 0) "empty" else "$it inside" } else null)
                }
                RecordAsk.Kind.ROOM -> if (r.op == RecordAsk.RESTORE) roomDao.getAllRoomsForBackup().firstOrNull { it.uid == i.uid && it.deletedAt != null }
                    ?.let { RecordAsk.Found(i.copy(name = it.name.ifBlank { i.name }), "room") }
                // (to a name another room has: refused as a whole, as in eumeter's own name field)
                else rooms[i.uid]?.takeUnless { room -> r.op == RecordAsk.RENAME && com.eumeter.common.RoomNames.taken(r.to.orEmpty(), room.uid, room.parentRoomUid, RoomSyncSupport.named(roomDao.getAllRoomsForBackup()), was = room.name) != null }?.let { room ->
                    RecordAsk.Found(i.copy(name = room.name.ifBlank { i.name }), "room", sharedWithYou = links[room.uid] == false)
                }
            }
        }
        if (found.isEmpty()) return null
        var toLabel: String? = null
        if (r.op == RecordAsk.MOVE) {
            // ONE RECORD: the destination's and every thing's must agree (a room move is eumeter's informed drag)
            val first = found.first().item
            val record = when (first.kind) {
                RecordAsk.Kind.THING -> fileNote.recordRoomUidOf(metrics.getValue(first.uid).id)
                else -> RoomSyncSupport.cabinetOf(first.uid, drawers)?.roomUid
            }
            val same = found.all { f ->
                when (f.item.kind) {
                    RecordAsk.Kind.THING -> fileNote.recordRoomUidOf(metrics.getValue(f.item.uid).id) == record
                    RecordAsk.Kind.CABINET -> drawers.firstOrNull { it.uid == f.item.uid }?.parentUid != null &&
                        RoomSyncSupport.cabinetOf(f.item.uid, drawers)?.roomUid == record
                    else -> false
                }
            }
            if (!same) return null
            toLabel = when (val to = r.to!!) {
                RecordAsk.TO_HOME -> "Home"
                RecordAsk.TO_UNSORTED -> "Unsorted"
                else -> {
                    val cab = RoomSyncSupport.cabinetOf(to, drawers) ?: return null
                    if (cab.roomUid != record) return null
                    RoomSyncSupport.drawerPath(to, drawers).joinToString(" › ") { it.name }.ifBlank { "Unsorted" }
                }
            }
        }
        val ask = RecordAsk.ask(r.op, found, r.items.size - found.size, r.to, toLabel)
        return Plan(r, ask, found, r.to)
    }

    /** What came of it: the line to say, and what its Undo does where eumeter can take it back. */
    class Done(val said: String, val undo: (suspend () -> Unit)?)

    /** The person said yes: to the gentle way, or ([forGood]) to the prompt's "Delete for good". */
    suspend fun carryOut(p: Plan, forGood: Boolean = false): Done {
        val drawers = drawerDao.getLive()
        val op = p.request.op
        val wipe = forGood || p.ask.wipes
        for (f in p.found) runCatching {
            // a delete archives a thing unless it was "for good" (a cabinet and a room have the one way: RecordAsk.DELETE)
            if (op == RecordAsk.DELETE && !wipe && f.item.kind == RecordAsk.Kind.THING) { if (!f.archived) one(RecordAsk.ARCHIVE, f, null, drawers) }
            else one(op, f, p.target, drawers)
        }
        return Done(RecordAsk.done(op, p.found, wipe), if (!RecordAsk.undoable(op, p.found, wipe)) null else ({
            for (f in p.found) if (!f.archived) runCatching { one(if (f.item.kind == RecordAsk.Kind.ROOM) RecordAsk.RESTORE else RecordAsk.UNARCHIVE, f, null, drawers) }
        }))
    }

    private suspend fun one(op: String, f: RecordAsk.Found, to: String?, drawers: List<com.eumeter.app.data.local.entity.DrawerEntity>) {
        val i = f.item
        when (i.kind) {
            RecordAsk.Kind.THING -> {
                val e = metricDao.getByUidLive(i.uid) ?: return
                when (op) {
                    RecordAsk.RENAME -> metricDao.rename(e.id, to!!.trim())
                    RecordAsk.ARCHIVE -> { settings.clearUnpanelled(listOf(e.id)); archiveNote(e.id) }
                    RecordAsk.UNARCHIVE -> unarchive(e.id)
                    RecordAsk.MOVE -> {
                        val m = metricRepository.getMetricById(e.id) ?: return
                        val record = fileNote.recordRoomUidOf(e.id)
                        val target = when (to) {
                            RecordAsk.TO_HOME -> null
                            RecordAsk.TO_UNSORTED -> repairCabinets.ensureUnsorted(record).uid
                            else -> to
                        }
                        if (target != null && RoomSyncSupport.cabinetOf(target, drawerDao.getLive())?.roomUid != record) return
                        fileNote.move(m, target)
                    }
                    RecordAsk.DELETE -> {
                        // Manage's Delete (the metric and its entries tombstoned); tiles that showed only it go too
                        val tops = panelRepository.observePanelsWithMetrics().first()
                        settings.clearUnpanelled(listOf(e.id))
                        metricRepository.deleteMetric(e.id)
                        suspend fun sweep(pw: PanelWithMetrics) {
                            if (pw.childPanels.isEmpty() && pw.metrics.map { it.id } == listOf(e.id)) panelRepository.deletePanel(pw.panel)
                            else pw.childPanels.forEach { sweep(it) }
                        }
                        tops.forEach { sweep(it) }
                    }
                }
            }
            RecordAsk.Kind.CABINET -> when (op) {
                RecordAsk.RENAME -> drawerAdmin.rename(i.uid, to!!)
                RecordAsk.DELETE -> {
                    val gone = drawerAdmin.delete(i.uid)
                    if (activeRoomStore.activeDrawerUid.value in gone) activeRoomStore.exitToHome()
                }
                RecordAsk.MOVE -> {
                    val target = if (to == RecordAsk.TO_UNSORTED) {
                        val record = RoomSyncSupport.cabinetOf(i.uid, drawers)?.roomUid
                        repairCabinets.ensureUnsorted(record).uid
                    } else to ?: return
                    moveDrawer(i.uid, target)
                }
                else -> {}
            }
            RecordAsk.Kind.ROOM -> when (op) {
                RecordAsk.RENAME -> renameRoom(i.uid, to!!.trim())
                RecordAsk.DELETE -> deletes.room(i.uid)
                RecordAsk.RESTORE -> deletes.restoreRoom(i.uid)
                else -> {}
            }
        }
    }

    /** Out of the archive, and a tile where it is housed (archive ⇔ no tile; unarchive ⇒ one). */
    private suspend fun unarchive(id: Long) {
        metricRepository.setArchived(id, false)
        val tops = panelRepository.observePanelsWithMetrics().first()
        if (id in tops.allMetricIds()) return
        val m = metricRepository.getMetricById(id) ?: return
        val drawerUid = Filing.drawerUidOf(m.config)
        val roomUid = fileNote.recordRoomUidOf(id)
        val roomId = roomUid?.let { ru -> roomDao.getAllRoomsForBackup().firstOrNull { it.uid == ru && it.deletedAt == null }?.id }
        val (col, row) = freeCell(tops, roomId, drawerUid, 2, 2)
        panelRepository.insertPanel(Panel(gridCol = col, gridRow = row, gridColSpan = 2, gridRowSpan = 2, roomId = roomId, drawerUid = drawerUid), listOf(id))
    }

    private fun freeCell(tops: List<PanelWithMetrics>, roomId: Long?, drawerUid: String?, w: Int, h: Int): Pair<Int, Int> {
        val occupied = com.eumeter.ui.grid.GridEdit.occupiedCells(
            tops.filter { it.panel.gridPage == 0 && it.panel.roomId == roomId && it.panel.drawerUid == drawerUid && it.panel.parentPanelId == null }
                .map { com.eumeter.ui.grid.GridEdit.Box(it.panel.id, it.panel.gridCol, it.panel.gridRow, it.panel.gridColSpan, it.panel.gridRowSpan) },
        )
        return com.eumeter.ui.grid.GridEdit.firstFreeCell(w, h, occupied)
    }

    /** HomeViewModel.moveDrawer's rule: a drawer (never a cabinet), never into itself or below itself, never across records; its door follows. */
    private suspend fun moveDrawer(drawerUid: String, newParentUid: String) {
        val all = drawerDao.getLive()
        val d = all.firstOrNull { it.uid == drawerUid } ?: return
        if (d.parentUid == null || drawerUid == newParentUid) return
        var cur: String? = newParentUid
        var hops = 0
        while (cur != null && hops++ < 32) { if (cur == drawerUid) return; cur = all.firstOrNull { it.uid == cur }?.parentUid }
        val src = RoomSyncSupport.cabinetOf(drawerUid, all) ?: return
        val dst = RoomSyncSupport.cabinetOf(newParentUid, all) ?: return
        if (src.roomUid != dst.roomUid) return
        drawerDao.update(d.copy(parentUid = newParentUid))
        val roomId = dst.roomUid?.let { ru -> roomDao.getAllRoomsForBackup().firstOrNull { it.uid == ru }?.id }
        val tops = panelRepository.observePanelsWithMetrics().first()
        tops.forEach { top ->
            val door = runCatching { JSONObject(top.panel.displayConfig).optString("drawerDoorFor", "") }.getOrDefault("")
            if (door == drawerUid) {
                val (c, r) = freeCell(tops, roomId, newParentUid, top.panel.gridColSpan, top.panel.gridRowSpan)
                panelRepository.updatePanel(top.panel.copy(gridCol = c, gridRow = r, gridPage = 0, roomId = roomId, drawerUid = newParentUid, parentPanelId = null))
            }
        }
    }

    /** The room's name, and its doors' (HomeViewModel.updateRoom keeps them together the same way). */
    private suspend fun renameRoom(uid: String, name: String) {
        if (name.isBlank()) return
        val room = roomDao.getAllRoomsForBackup().firstOrNull { it.uid == uid && it.deletedAt == null } ?: return
        roomDao.updateRoom(room.copy(name = name))
        panelRepository.observePanelsWithMetrics().first().forEach { top ->
            suspend fun walk(p: PanelWithMetrics) {
                val cfg = runCatching { JSONObject(p.panel.displayConfig) }.getOrNull()
                if (cfg != null && cfg.optLong("roomDoorFor", -1L) == room.id) panelRepository.updatePanel(p.panel.copy(displayConfig = cfg.put("panelName", name).toString()))
                p.childPanels.forEach { walk(it) }
            }
            walk(top)
        }
    }
}
