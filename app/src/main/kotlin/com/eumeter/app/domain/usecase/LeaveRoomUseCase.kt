package com.eumeter.app.domain.usecase

import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.domain.repository.PanelRepository
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Leaving / deleting a room from anywhere OUTSIDE the home screen — the
 * rooms-manage hub, or eusync tapping in through the companion intent
 * (SYNC_ENGINE_SPEC.md §10: leave = local tombstone; the share/link is
 * severed so the tombstone never reaches the shared folder, and the door +
 * interior panels go with it).
 */
@Singleton
class LeaveRoomUseCase @Inject constructor(
    private val roomDao: RoomDao,
    private val panelRepository: PanelRepository,
    private val sharedRoomSync: SharedRoomSyncUseCase,
) {
    suspend fun byUid(roomUid: String): Boolean {
        val room = roomDao.getAllRoomsForBackup()
            .firstOrNull { it.uid == roomUid && it.deletedAt == null } ?: return false
        invoke(room.id, room.uid)
        return true
    }

    suspend operator fun invoke(roomId: Long, roomUid: String) {
        val allPanels = panelRepository.observePanelsWithMetrics().first()
        allPanels.filter { it.panel.roomId == roomId }
            .forEach { panelRepository.deletePanel(it.panel) }
        allPanels.map { it.panel }.filter { p ->
            runCatching {
                org.json.JSONObject(p.displayConfig).optLong("roomDoorFor", -1L) == roomId
            }.getOrDefault(false)
        }.forEach { panelRepository.deletePanel(it) }
        roomDao.softDeleteRoom(roomId, System.currentTimeMillis())
        sharedRoomSync.leave(roomUid)
    }
}
