package com.eumeter.app.domain.usecase

import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.data.local.dao.DrawerDao
import com.eumeter.app.data.local.dao.MetricDao
import com.eumeter.app.data.local.dao.PanelDao
import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.data.local.entity.DrawerEntity
import com.eumeter.app.data.local.entity.MetricEntity
import com.eumeter.app.data.local.entity.PanelEntity
import com.eumeter.app.data.local.entity.RoomEntity
import com.eumeter.app.domain.model.Filing
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.sync.SyncStamp
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import javax.inject.Inject

/**
 * Keeps the filing cabinet whole (FILING_CABINET_SPEC.md §3, §16, §17).
 * Idempotent; runs at startup (before the archive invariant) and after
 * every ingest.
 *
 * HOME IS THE TOP OF THE TREE (§16). A thing with no cabinet lives on the
 * floor of its record and its home panel is its filing panel, so nothing
 * here houses an unhoused thing anywhere: the archive invariant places a
 * home metric with no panel on home. What this repair keeps:
 *
 *  1. Every metric HOUSED IN A CABINET — any type, not just notes (§17) —
 *     has its FILING PANEL on that cabinet's surface: the panel that makes
 *     it reachable; every other panel of it is a window. This repair only
 *     ever ADDS inside a cabinet; it never removes a panel elsewhere
 *     (§17.3 — with layout-follow off, the old panel is the user's own
 *     arrangement and becomes a window).
 *  2. Doors, SCOPED exactly like room doors: only cabinets/drawers created
 *     in this run or named in [newDrawerIds] get a door (a cabinet's on its
 *     record's home, a drawer's on its parent's surface). Never all of
 *     them — a door the user removed stays removed — and never Unsorted's:
 *     a door for it is the user's choice ("New window", picking the cabinet).
 *
 * The UNSORTED cabinet ([ensureUnsorted]) is minted lazily, the first time
 * a loose note needs it, under a derived uid so two devices converge.
 *
 * The ONE-TIME TRANSITION ([liftLegacyDefaults]) undoes the v3.2 filing of
 * every pre-cabinet note into a forced "Standing notes" cabinet: notes at
 * its root go back to home, and a legacy cabinet left with nothing in it
 * is tombstoned together with the door that was forced onto home for it.
 * Runs once per device behind a marker — never as a standing rule, or a
 * note deliberately filed there later would be lifted again.
 */
class RepairCabinetsUseCase @Inject constructor(
    private val metricDao: MetricDao,
    private val drawerDao: DrawerDao,
    private val panelDao: PanelDao,
    private val roomDao: RoomDao,
    private val settings: SettingsDataStore,
) {
    /** Returns how many panels (filing + doors) were created. */
    suspend operator fun invoke(newDrawerIds: Collection<Long> = emptyList()): Int {
        val allRooms = roomDao.getAllRoomsForBackup()
        val liveRooms = RoomSyncSupport.liveRooms(allRooms)
        // Surfaces resolve over EVERY room with a row: a deleted room's
        // cabinet door or filing tile is laid inside the deleted room, where
        // it comes back with the room. Resolved over live rooms only, the
        // room read as "none" and a deleted room's cabinet got its door on
        // HOME.
        val roomIdByUid = RoomSyncSupport.scopeRooms(allRooms).associate { it.uid to it.id }
        var drawers = drawerDao.getLive()

        if (liftLegacyDefaults(liveRooms, drawers)) drawers = drawerDao.getLive()

        val panels = panelDao.getAllPanelsSuspend().toMutableList()
        val joins = panelDao.getAllPanelMetricsSuspend()

        val placement = SurfacePlacement(panels)
        var created = 0

        // DOORS BEFORE FILING PANELS (Jim, 2026-10-25: "loose notes
        // shouldn't appear in front of folders but the other way by default
        // on the grid"). Both claim the first free slot on their surface, so
        // whichever is placed first sits first: a cabinet arriving with
        // drawers and notes at once shows its drawers at the top.
        // 1. Doors, scoped.
        val wanted = newDrawerIds.toSet()
        if (wanted.isNotEmpty()) {
            val doored = panels.mapNotNull { doorTargetOf(it) }.toSet()
            for (dr in drawers) {
                if (dr.id !in wanted || dr.uid in doored) continue
                // UNSORTED GETS NO DOOR UNASKED (and neither does a legacy
                // default cabinet): a panel for it on the home screen is
                // the user's choice — "New window" in the add chooser,
                // picking the cabinet, puts one there (Jim: cabinets are
                // not forced onto the home screen).
                if (isSystemCabinet(dr)) continue
                val cabinet = RoomSyncSupport.cabinetOf(dr.uid, drawers) ?: continue
                val roomId = cabinet.roomUid?.let { roomIdByUid[it] }
                val surface = Surface(roomId, dr.parentUid)
                val (col, row) = placement.claim2x2(surface)
                val p = PanelEntity(
                    gridCol = col, gridRow = row, gridColSpan = 2, gridRowSpan = 2,
                    gridPage = 0, roomId = surface.roomId, drawerUid = surface.drawerUid,
                    displayConfig = doorConfig(dr.uid, dr.name),
                )
                val id = panelDao.insertPanel(p)
                panels += p.copy(id = id)
                created++
            }
        }

        // 2. Filing panels.
        val panelById = panels.associateBy { it.id }
        fun topOf(panelId: Long): PanelEntity? {
            var cur = panelById[panelId] ?: return null
            var hops = 0
            while (cur.parentPanelId != null && hops++ < 12) cur = panelById[cur.parentPanelId] ?: return null
            return cur
        }
        val surfacesOfMetric: Map<Long, Set<String?>> = joins
            .groupBy({ it.metricId }, { topOf(it.panelId)?.drawerUid })
            .mapValues { it.value.toSet() }
        // A panel taken off on purpose stays off (SettingsDataStore.unpanelledMetricIds).
        val unpanelled = settings.unpanelledMetricIds.first()
        val filedNow = metricDao.getAllForBackup().filter { it.deletedAt == null && !it.isArchived && it.id !in unpanelled }
        for (m in filedNow) {
            val d = Filing.drawerUidOf(m.config) ?: continue
            val cabinet = RoomSyncSupport.cabinetOf(d, drawers) ?: continue
            if (d in surfacesOfMetric[m.id].orEmpty()) continue
            val surface = Surface(cabinet.roomUid?.let { roomIdByUid[it] }, d)
            val (col, row) = placement.claim2x2(surface)
            val p = PanelEntity(
                gridCol = col, gridRow = row, gridColSpan = 2, gridRowSpan = 2,
                gridPage = 0, roomId = surface.roomId, drawerUid = surface.drawerUid,
            )
            val id = panelDao.insertPanelWithMetrics(p, listOf(m.id))
            panels += p.copy(id = id)
            created++
        }

        // 1b. THE ONE-TIME PULL-UP. Displacement used to count every
        // surface's panels as a cabinet's occupancy, so a bumped panel
        // landed rows below the last real one and each filing went below
        // that: dead space, then a cliff. Close the empty rows of every
        // cabinet surface once — columns and order untouched, only the
        // vertical gaps nobody occupies go. Never a standing rule: a row
        // someone leaves empty on purpose afterwards is theirs.
        if (!settings.cabinetGapsClosed.first()) {
            panels.filter { it.parentPanelId == null && it.drawerUid != null }
                .groupBy { Triple(it.roomId, it.drawerUid, it.gridPage) }
                .values.forEach { group ->
                    val moves = com.eumeter.ui.grid.GridEdit.closeEmptyRows(
                        group.map { com.eumeter.ui.grid.GridEdit.Box(it.id, it.gridCol, it.gridRow, it.gridColSpan, it.gridRowSpan) },
                    )
                    group.forEach { p -> moves[p.id]?.let { panelDao.updatePanel(p.copy(gridRow = it)) } }
                }
            settings.setCabinetGapsClosed()
        }

        return created
    }

    /**
     * The Unsorted cabinet of the record [roomUid] names (null = home):
     * the live row, a tombstoned one revived, or a fresh one under the
     * derived uid. Revived, never re-minted: a second row under the same
     * uid left two local rows for one identity, and its fresh stamp undid
     * the deletion on every device, forever.
     */
    suspend fun ensureUnsorted(roomUid: String?): DrawerEntity {
        val uid = SyncStamp.unsortedUidFor(roomUid)
        drawerDao.getByUid(uid)?.let { row ->
            if (row.deletedAt == null) return row
            drawerDao.update(row.copy(deletedAt = null))
            return drawerDao.getById(row.id) ?: row.copy(deletedAt = null)
        }
        val row = DrawerEntity(
            name = SyncStamp.UNSORTED_CABINET_NAME,
            parentUid = null,
            roomUid = roomUid?.takeIf { it.isNotBlank() },
            createdAt = System.currentTimeMillis(),
            uid = uid,
        )
        val id = drawerDao.insert(row)
        return drawerDao.getById(id) ?: row.copy(id = id)
    }

    /**
     * The one-time lift (§16). Returns true when it changed the drawers.
     * Deterministic across devices on purpose — panels are device-local,
     * so the rule looks at filing only: EVERY note at a legacy cabinet's
     * root goes home, on every device, and home placement supplies a panel
     * where one is missing.
     */
    private suspend fun liftLegacyDefaults(liveRooms: List<RoomEntity>, drawers: List<DrawerEntity>): Boolean {
        if (settings.cabinetHomeTransitionDone.first()) return false
        var changedDrawers = false
        val legacy = drawers.filter { it.parentUid == null && SyncStamp.isLegacyDefaultUid(it.uid, it.roomUid) }
        if (legacy.isNotEmpty()) {
            val metrics = metricDao.getAllForBackup().filter { it.deletedAt == null }
            val panels = panelDao.getAllPanelsSuspend()
            val joins = panelDao.getAllPanelMetricsSuspend()
            val holdersOf = joins.groupBy({ it.panelId }, { it.metricId })
            for (cab in legacy) {
                val lifted = metrics.filter { it.isNoteLike() && Filing.drawerUidOf(it.config) == cab.uid }
                val liftedIds = lifted.map { it.id }.toSet()
                for (m in lifted) metricDao.update(m.copy(config = Filing.fileAtHome(m.config)))
                // Their auto-placed filing panels on the cabinet's surface go;
                // the home window they always had is now the filing panel.
                for (p in panels) {
                    if (p.parentPanelId != null || p.drawerUid != cab.uid) continue
                    val held = holdersOf[p.id].orEmpty()
                    if (held.size == 1 && held.single() in liftedIds) panelDao.deletePanel(p)
                }
                // A legacy cabinet with nothing left in it was only ever
                // forced on the user: it goes, and so does its door — the
                // one exception to "doors are never auto-removed" (Jim).
                val hasChildren = drawers.any { it.parentUid == cab.uid }
                if (!hasChildren) {
                    for (p in panels) if (doorTargetOf(p) == cab.uid) panelDao.deletePanel(p)
                    drawerDao.softDelete(cab.id)
                    changedDrawers = true
                }
            }
        }
        settings.setCabinetHomeTransitionDone()
        return changedDrawers
    }

    private fun MetricEntity.isNoteLike(): Boolean =
        runCatching { Metric.InputType.valueOf(inputType).isNoteLike }.getOrDefault(false)

    private fun isSystemCabinet(d: DrawerEntity): Boolean =
        d.parentUid == null && (SyncStamp.isUnsortedUid(d.uid, d.roomUid) || SyncStamp.isLegacyDefaultUid(d.uid, d.roomUid))

    companion object {
        fun doorConfig(drawerUid: String, name: String): String =
            JSONObject().put("drawerDoorFor", drawerUid).put("panelName", name).toString()

        fun doorTargetOf(p: PanelEntity): String? =
            runCatching { JSONObject(p.displayConfig).optString("drawerDoorFor", "") }
                .getOrDefault("").takeIf { it.isNotBlank() }
    }
}
