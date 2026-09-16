package com.eumeter.app.domain.usecase

import com.eumeter.app.data.local.dao.DrawerDao
import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.domain.model.Filing
import com.eumeter.app.domain.model.Panel
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PanelRepository
import com.eumeter.ui.cabinet.WindowDestination
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * "Add a window" from a note (or any metric) itself: the places a window
 * can go, and putting one there. A window is an ordinary panel onto the
 * metric — the same thing the home add chooser's "new panel for an
 * existing metric" makes, reached from the other end.
 *
 * WHERE it can go follows the record the metric lives in
 * (FILING_CABINET_SPEC.md §11 — cross-record windows are deferred): a
 * general note offers home, every general drawer, and every room (as a
 * SUPER-ROOM window: the note stays general); a note filed in a room's
 * cabinet offers that room's home and that room's drawers.
 */
@Singleton
class AddWindowUseCase @Inject constructor(
    private val panelRepository: PanelRepository,
    private val metricRepository: MetricRepository,
    private val drawerDao: DrawerDao,
    private val roomDao: RoomDao,
    private val nameScope: MetricNameScopeUseCase,
) {
    /**
     * The record a note belongs to: its drawer's cabinet's room, else — a
     * note filed AT HOME (§16) — where its panels say.
     */
    private suspend fun recordRoomUidOf(metric: com.eumeter.app.domain.model.Metric, drawers: List<com.eumeter.app.data.local.entity.DrawerEntity>): String? {
        Filing.drawerUidOf(metric.config)?.let { d ->
            RoomSyncSupport.cabinetOf(d, drawers)?.let { return it.roomUid }
        }
        val roomId = nameScope.scopeRoomIdOf(metric.id) ?: return null
        return roomDao.getRoomById(roomId)?.takeIf { it.deletedAt == null }?.uid
    }
    suspend fun destinations(metricId: Long): List<WindowDestination> {
        val metric = metricRepository.getMetricById(metricId) ?: return emptyList()
        val drawers = drawerDao.getLive()
        val rooms = roomDao.getAllRoomsForBackup().filter { it.deletedAt == null && !it.isArchived }
        val ownRoomUid = recordRoomUidOf(metric, drawers)
        fun chain(uid: String): String {
            val byUid = drawers.associateBy { it.uid }
            val names = mutableListOf<String>()
            var cur = byUid[uid]
            while (cur != null) { names.add(0, cur.name); cur = cur.parentUid?.let { byUid[it] } }
            return names.joinToString(" › ")
        }
        val out = mutableListOf<WindowDestination>()
        if (ownRoomUid == null) {
            out += WindowDestination("home", "Home", "the main home screen")
            drawers.filter { RoomSyncSupport.cabinetOf(it.uid, drawers)?.roomUid == null }
                .sortedBy { chain(it.uid).lowercase() }
                .forEach { d ->
                    out += WindowDestination(
                        "drawer:${d.uid}", chain(d.uid),
                        if (d.parentUid == null) "cabinet" else "drawer",
                    )
                }
            rooms.forEach { r ->
                out += WindowDestination("room:${r.id}", r.name, "room — a window from the room; the note stays in your personal record")
            }
        } else {
            val room = rooms.firstOrNull { it.uid == ownRoomUid } ?: return out
            out += WindowDestination("room:${room.id}", room.name, "this room's home")
            drawers.filter { RoomSyncSupport.cabinetOf(it.uid, drawers)?.roomUid == ownRoomUid }
                .sortedBy { chain(it.uid).lowercase() }
                .forEach { d ->
                    out += WindowDestination(
                        "drawer:${d.uid}", chain(d.uid),
                        if (d.parentUid == null) "cabinet" else "drawer",
                    )
                }
        }
        return out
    }

    /** Puts a window onto [metricId] at [destinationKey]; returns its label. */
    suspend fun add(metricId: Long, destinationKey: String): Boolean {
        val metric = metricRepository.getMetricById(metricId) ?: return false
        val drawers = drawerDao.getLive()
        val ownRoomUid = recordRoomUidOf(metric, drawers)
        var roomId: Long? = null
        var drawerUid: String? = null
        var superRoom = false
        when {
            destinationKey == "home" -> Unit
            destinationKey.startsWith("drawer:") -> {
                drawerUid = destinationKey.removePrefix("drawer:")
                val cabinet = RoomSyncSupport.cabinetOf(drawerUid, drawers) ?: return false
                roomId = cabinet.roomUid?.let { ru ->
                    roomDao.getAllRoomsForBackup().firstOrNull { it.uid == ru && it.deletedAt == null }?.id
                }
            }
            destinationKey.startsWith("room:") -> {
                roomId = destinationKey.removePrefix("room:").toLongOrNull() ?: return false
                val room = roomDao.getRoomById(roomId) ?: return false
                superRoom = ownRoomUid != room.uid
            }
            else -> return false
        }
        val panels = panelRepository.observePanelsWithMetrics().first()
        val maxRow = panels
            .filter { it.panel.gridPage == 0 && it.panel.roomId == roomId && it.panel.drawerUid == drawerUid && it.panel.parentPanelId == null }
            .maxOfOrNull { it.panel.gridRow + it.panel.gridRowSpan } ?: 0
        panelRepository.insertPanel(
            Panel(
                gridCol = 0, gridRow = maxRow, gridColSpan = 2, gridRowSpan = 2,
                gridPage = 0, roomId = roomId, drawerUid = drawerUid,
                displayConfig = if (superRoom) JSONObject().put("superRoom", true).toString() else "{}",
            ),
            listOf(metricId),
        )
        return true
    }
}
