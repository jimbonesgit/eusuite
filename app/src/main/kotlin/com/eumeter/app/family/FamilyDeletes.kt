package com.eumeter.app.family

import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.domain.usecase.LeaveRoomUseCase
import com.eumeter.app.domain.usecase.SharedRoomSyncUseCase
import com.eumeter.app.ui.ActiveRoomStore
import javax.inject.Inject
import javax.inject.Singleton

/** Rooms for a family app's ask ([FamilyRecordOps]): deleted and brought back the way eumeter's own Rooms page does. */
@Singleton
class FamilyDeletes @Inject constructor(
    private val roomDao: RoomDao,
    private val leaveRoom: LeaveRoomUseCase,
    private val sharedRoomSync: SharedRoomSyncUseCase,
    private val activeRoomStore: ActiveRoomStore,
) {
    /** Linked (shared) rooms: room uid → true when this person owns it (false = shared WITH them: deleting is leaving). */
    suspend fun sharedLinks(): Map<String, Boolean> = sharedRoomSync.links().associate { it.roomUid to it.owned }

    /**
     * The one room Delete (LeaveRoomUseCase): the person's own running
     * session ends, the door goes, the room is tombstoned and a shared
     * room's link is severed (deleting a shared room IS leaving it). What
     * is inside stays tied to the room.
     */
    suspend fun room(uid: String) {
        val room = roomDao.getAllRoomsForBackup().firstOrNull { it.uid == uid && it.deletedAt == null } ?: return
        leaveRoom(room.id, room.uid)
        if (activeRoomStore.activeRoomId.value == room.id) activeRoomStore.exitToHome()
    }

    /** Out of Deleted rooms again, with its door and everything in it. */
    suspend fun restoreRoom(uid: String) {
        roomDao.getAllRoomsForBackup().firstOrNull { it.uid == uid && it.deletedAt != null }?.let { leaveRoom.restore(it.id) }
    }
}
