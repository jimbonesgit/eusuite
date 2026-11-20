package com.eumeter.app.family

import com.eumeter.app.data.local.dao.DrawerDao
import com.eumeter.app.data.local.dao.MetricDao
import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.domain.model.Filing
import com.eumeter.app.domain.model.PanelWithMetrics
import com.eumeter.app.domain.model.allMetricIds
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PanelRepository
import com.eumeter.app.domain.usecase.DrawerAdminUseCase
import com.eumeter.app.domain.usecase.LeaveRoomUseCase
import com.eumeter.app.domain.usecase.SharedRoomSyncUseCase
import com.eumeter.app.ui.ActiveRoomStore
import com.eumeter.ui.files.core.FamilyDeleteAsk
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/** Finding the asked-for thing and deleting it the way eumeter's own Delete does. */
@Singleton
class FamilyDeletes @Inject constructor(
    private val metricDao: MetricDao,
    private val metricRepository: MetricRepository,
    private val panelRepository: PanelRepository,
    private val roomDao: RoomDao,
    private val mySessions: MySessions,
    private val drawerDao: DrawerDao,
    private val drawerAdmin: DrawerAdminUseCase,
    private val leaveRoom: LeaveRoomUseCase,
    private val sharedRoomSync: SharedRoomSyncUseCase,
    private val activeRoomStore: ActiveRoomStore,
) {
    /** Linked (shared) rooms: room uid → true when this person owns it (false = shared WITH them: deleting is leaving). */
    suspend fun sharedLinks(): Map<String, Boolean> = sharedRoomSync.links().associate { it.roomUid to it.owned }

    /** The confirmation for [r], or null when there is no such live thing. */
    suspend fun find(r: FamilyDeleteAsk.Request): FamilyDeleteAsk.Ask? = when (r.kind) {
        FamilyDeleteAsk.Kind.NOTE -> metricDao.getAllLiveSuspend()
            .firstOrNull { it.uid == r.uid && it.deletedAt == null }
            ?.takeIf { it.inputType.equals("NOTE", true) || it.inputType.equals("TODO", true) }
            ?.let { FamilyDeleteAsk.noteAsk(it.uid, it.id, it.name.ifBlank { r.label }, it.inputType.equals("TODO", true)) }
        FamilyDeleteAsk.Kind.ROOM -> roomDao.getAllRoomsForBackup()
            .firstOrNull { it.uid == r.uid && it.deletedAt == null }
            ?.let { room ->
                val link = runCatching { sharedRoomSync.links() }.getOrDefault(emptyList()).firstOrNull { it.roomUid == room.uid }
                FamilyDeleteAsk.roomAsk(room.uid, room.id, room.name.ifBlank { r.label }, sharedWithYou = link != null && !link.owned)
            }
        FamilyDeleteAsk.Kind.CABINET -> drawerDao.getByUid(r.uid)
            ?.takeIf { it.deletedAt == null }
            ?.let { d ->
                val all = drawerDao.getLive()
                val doomed = mutableSetOf<String>()
                fun collect(uid: String) { if (doomed.add(uid)) all.filter { it.parentUid == uid }.forEach { collect(it.uid) } }
                collect(d.uid)
                val inside = metricRepository.observeAll().first()
                    .count { !it.isArchived && Filing.drawerUidOf(it.config) in doomed }
                FamilyDeleteAsk.cabinetAsk(d.uid, d.id, d.name.ifBlank { r.label }, d.isCabinet, inside)
            }
    }

    /** The person said yes: delete it exactly as eumeter's own Delete does. */
    suspend fun carryOut(a: FamilyDeleteAsk.Ask) {
        when (a.kind) {
            // Settings › Manage's Delete (metric + its entries tombstoned),
            // and the tiles that showed only this note go with it.
            FamilyDeleteAsk.Kind.NOTE -> {
                val tops = panelRepository.observePanelsWithMetrics().first()
                metricRepository.deleteMetric(a.rowId)
                suspend fun sweep(p: PanelWithMetrics) {
                    if (p.childPanels.isEmpty() && p.metrics.map { it.id } == listOf(a.rowId)) panelRepository.deletePanel(p.panel)
                    else p.childPanels.forEach { sweep(it) }
                }
                tops.forEach { sweep(it) }
            }
            // The home's room Delete (HomeViewModel.deleteRoom): the running
            // session ends, things that lived only in the room are archived,
            // door + interior go, the room is tombstoned, and a shared room's
            // link is severed (deleting a shared room IS leaving it).
            FamilyDeleteAsk.Kind.ROOM -> {
                val room = roomDao.getRoomById(a.rowId) ?: return
                mySessions.active(room.id)?.let { s -> // the person's own; another person's session in a shared room is theirs (view only)
                    val now = System.currentTimeMillis()
                    roomDao.updateSession(s.copy(
                        endedAt = now,
                        pauseStartedAt = null,
                        pausedAccumMs = s.pausedAccumMs + (s.pauseStartedAt?.let { now - it } ?: 0L),
                    ))
                }
                val all = panelRepository.observePanelsWithMetrics().first()
                val inside = all.filter { it.panel.roomId == room.id }.flatMap { it.allMetricIds() }.toSet()
                val elsewhere = all.filter { it.panel.roomId != room.id }.flatMap { it.allMetricIds() }.toSet()
                (inside - elsewhere).forEach { metricRepository.setArchived(it, true) }
                leaveRoom(room.id, room.uid)
                if (activeRoomStore.activeRoomId.value == room.id) activeRoomStore.exitToHome()
            }
            // The one cabinet Delete (Settings › Manage cabinets and the home grid).
            FamilyDeleteAsk.Kind.CABINET -> {
                val gone = drawerAdmin.delete(a.uid)
                if (activeRoomStore.activeDrawerUid.value in gone) activeRoomStore.exitToHome()
            }
        }
    }
}
