package com.eumeter.app.domain.usecase

import com.eumeter.app.data.local.dao.DrawerDao
import com.eumeter.app.data.local.dao.MetricDao
import com.eumeter.app.data.local.dao.PanelDao
import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.data.local.entity.DrawerEntity
import com.eumeter.app.data.local.entity.PanelEntity
import com.eumeter.app.data.local.entity.PanelMetricEntity
import com.eumeter.app.domain.model.Filing
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.sync.SyncStamp
import org.json.JSONObject
import javax.inject.Inject

/**
 * Keeps the filing cabinet whole (FILING_CABINET_SPEC.md §3). Idempotent;
 * runs at startup (before the archive invariant) and after every ingest.
 *
 *  1. Every record has its default cabinet ("Standing notes"): home's has a
 *     fixed uid, a room's a uid derived from the room's, so two devices
 *     create ONE row between them.
 *  2. Every live standing note is FILED: an unfiled note goes to the
 *     default cabinet of the record it belongs to (its room by placement,
 *     else home). This is the one-time migration of existing notes, and
 *     it stays on as the rule for anything that slips through.
 *  3. Every filed note has its FILING PANEL on its drawer's surface — the
 *     panel that makes it reachable; every other panel of it is a window.
 *  4. Doors, SCOPED exactly like room doors: only cabinets/drawers created
 *     in this run or named in [newDrawerIds] get a door (a cabinet's on its
 *     record's home, a drawer's on its parent's surface). Never all of
 *     them — a door the user removed stays removed.
 */
class RepairCabinetsUseCase @Inject constructor(
    private val metricDao: MetricDao,
    private val drawerDao: DrawerDao,
    private val panelDao: PanelDao,
    private val roomDao: RoomDao,
) {
    /** Returns how many panels (filing + doors) were created. */
    suspend operator fun invoke(newDrawerIds: Collection<Long> = emptyList()): Int {
        val liveRooms = roomDao.getAllRoomsForBackup().filter { it.deletedAt == null }
        val roomIdByUid = liveRooms.associate { it.uid to it.id }
        val drawers = drawerDao.getLive().toMutableList()
        val createdThisRun = mutableListOf<Long>()

        suspend fun ensureCabinet(uid: String, roomUid: String?): DrawerEntity {
            drawers.firstOrNull { it.uid == uid }?.let { return it }
            // Any live cabinet of this record will do if the well-known one
            // was renamed away; only mint the well-known row when there is none.
            drawers.firstOrNull { it.isCabinet && it.roomUid == roomUid }?.let { return it }
            // A TOMBSTONED well-known cabinet (deleted through its door) is
            // restored, never minted again: a second row under the same uid
            // left two local rows for one identity, and its fresh stamp
            // undid the deletion on every device, forever.
            drawerDao.getByUid(uid)?.let { gone ->
                drawerDao.update(gone.copy(deletedAt = null))
                val back = drawerDao.getById(gone.id) ?: gone.copy(deletedAt = null)
                drawers += back
                return back
            }
            val row = DrawerEntity(
                name = SyncStamp.DEFAULT_CABINET_NAME,
                parentUid = null,
                roomUid = roomUid,
                createdAt = System.currentTimeMillis(),
                uid = uid,
            )
            val id = drawerDao.insert(row)
            val stored = drawerDao.getById(id) ?: row.copy(id = id)
            drawers += stored
            createdThisRun += id
            return stored
        }

        // 1. Home's default cabinet always exists.
        ensureCabinet(SyncStamp.HOME_CABINET_UID, null)

        // 2. File every unfiled live note.
        val metrics = metricDao.getAllForBackup().filter { it.deletedAt == null }
        val panels = panelDao.getAllPanelsSuspend().toMutableList()
        val joins = panelDao.getAllPanelMetricsSuspend()
        val owned = RoomSyncSupport.roomOwned(panels, joins, metrics, liveRooms, drawers)
        val noteLike = metrics.filter {
            runCatching { Metric.InputType.valueOf(it.inputType).isNoteLike }.getOrDefault(false)
        }
        for (m in noteLike) {
            if (m.isArchived) continue
            if (Filing.drawerUidOf(m.config) != null) continue
            val roomId = owned[m.id]
            val cabinet = if (roomId != null) {
                val room = liveRooms.firstOrNull { it.id == roomId }
                if (room != null) ensureCabinet(SyncStamp.defaultCabinetUid(room.uid), room.uid)
                else ensureCabinet(SyncStamp.HOME_CABINET_UID, null)
            } else ensureCabinet(SyncStamp.HOME_CABINET_UID, null)
            metricDao.update(m.copy(config = Filing.file(m.config, cabinet.uid)))
        }

        // 3. Filing panels.
        val placement = SurfacePlacement(panels)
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
        var created = 0
        val filedNow = metricDao.getAllForBackup().filter { it.deletedAt == null && !it.isArchived }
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

        // 4. Doors, scoped.
        val wanted = (createdThisRun + newDrawerIds).toSet()
        if (wanted.isNotEmpty()) {
            val doored = panels.mapNotNull {
                runCatching { JSONObject(it.displayConfig).optString("drawerDoorFor", "") }
                    .getOrDefault("").takeIf { u -> u.isNotBlank() }
            }.toSet()
            for (dr in drawers) {
                if (dr.id !in wanted || dr.uid in doored) continue
                // THE DEFAULT CABINET GETS NO DOOR UNASKED. It exists as the
                // filing invariant needs it to (every note has a drawer),
                // but a panel for it on the home screen is the user's
                // choice — "Door to an existing cabinet" in the add chooser
                // puts one there (Jim: "shouldn't force standing note
                // cabinet until users request it").
                val isDefault = dr.uid == SyncStamp.HOME_CABINET_UID ||
                    (dr.roomUid != null && dr.uid == SyncStamp.defaultCabinetUid(dr.roomUid))
                if (isDefault) continue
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
        return created
    }

    companion object {
        fun doorConfig(drawerUid: String, name: String): String =
            JSONObject().put("drawerDoorFor", drawerUid).put("panelName", name).toString()
    }
}
