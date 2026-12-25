package com.eumeter.app.domain.usecase

import com.eumeter.app.data.local.dao.PanelDao
import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.data.local.entity.PanelEntity
import com.eumeter.app.data.local.entity.RoomEntity
import com.eumeter.app.data.local.entity.pauseClosed
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * DELETING OR LEAVING A ROOM, AND BRINGING ONE BACK: the one place.
 *
 * A deleted room keeps its content tied to it (Jim, 2026-12-14: "tied to
 * dead room and restorable"). So a delete does four things and nothing
 * else: the person's own running session ends, the room's DOOR goes, the
 * room's row is tombstoned, and a share or link is severed (leaving is
 * local: the room lives on for the others, SYNC_ENGINE_SPEC.md §10). The
 * tiles inside stay where they stand, the room's cabinets and drawers stay,
 * and nothing is archived: what was the room's is still the room's
 * (RoomSyncSupport.scopeRooms), kept out of the main record and of every
 * general list exactly as a live room's content is, in its own folder under
 * rooms/, until [restore] lifts the tombstone.
 *
 * Until 2026-12-14 the home screen, Manage › Rooms, eusync's leave and the
 * family's delete each did this in their own lines; all four also removed
 * the tiles inside, the home one archived what lived only there, and every
 * derivation then read a deleted room's content as general: it was written
 * into the main record. They all call here now, so they cannot drift again.
 */
@Singleton
class LeaveRoomUseCase @Inject constructor(
    private val roomDao: RoomDao,
    private val panelDao: PanelDao,
    private val sharedRoomSync: SharedRoomSyncUseCase,
    private val mySessions: com.eumeter.app.family.MySessions,
    private val repairMissingDoors: RepairMissingDoorsUseCase,
) {
    suspend fun byUid(roomUid: String): Boolean {
        val room = roomDao.getAllRoomsForBackup()
            .firstOrNull { it.uid == roomUid && it.deletedAt == null } ?: return false
        invoke(room.id, room.uid)
        return true
    }

    /** THE delete (and the leave). A room already deleted is left as it is. */
    suspend operator fun invoke(roomId: Long, @Suppress("UNUSED_PARAMETER") roomUid: String = "") {
        val room = roomDao.getRoomById(roomId) ?: return
        if (room.deletedAt != null) return
        endOwnSession(roomId)
        removeDoors(roomId)
        val wasShared = runCatching { sharedRoomSync.isShared(room) }.getOrDefault(false)
        roomDao.softDeleteRoom(roomId, System.currentTimeMillis(), deletedConfig(room.config, wasShared))
        sharedRoomSync.leave(room.uid)
    }

    /**
     * Brings a deleted room back: the tombstone lifted under a newer stamp
     * (so it wins the merge on the person's other devices), its door where
     * doors go, its inside as it was, for nothing inside was touched. A
     * room that was shared comes back unshared and unlinked: joining or
     * sharing again is its own act.
     */
    suspend fun restore(roomId: Long): Boolean {
        val room = roomDao.getRoomById(roomId) ?: return false
        if (room.deletedAt == null) return false
        // its name went to another room meanwhile: it comes back beside it, under a name of its own (RoomNames)
        val name = com.eumeter.common.RoomNames.free(room.name, room.uid, room.parentRoomUid, RoomSyncSupport.named(roomDao.getAllRoomsForBackup()))
        roomDao.restoreRoom(roomId, restoredConfig(room.config))
        if (name != room.name) roomDao.getRoomById(roomId)?.let { roomDao.updateRoom(it.copy(name = name)) }
        repairMissingDoors(listOf(roomId))
        return true
    }

    /**
     * What another of the person's devices did, done here: a tombstone that
     * arrived does exactly what [invoke] does on this device (door off, the
     * person's session ended, share severed; the content kept and tied), a
     * restore that arrived brings the door back.
     */
    suspend fun followArrived(deletedRoomIds: Collection<Long>, restoredRoomIds: Collection<Long>) {
        for (id in deletedRoomIds) {
            val room = roomDao.getRoomById(id)?.takeIf { it.deletedAt != null } ?: continue
            endOwnSession(id)
            removeDoors(id)
            sharedRoomSync.leave(room.uid)
        }
        if (restoredRoomIds.isNotEmpty()) repairMissingDoors(restoredRoomIds)
    }

    /** App start: no door leads to a deleted room (a tombstone that arrived before 2026-12-14 left its door standing). */
    suspend fun settleDoors(): Int {
        val dead = roomDao.getAllRoomsForBackup().filter { it.deletedAt != null }.map { it.id }.toSet()
        if (dead.isEmpty()) return 0
        val doors = panelDao.getAllPanelsSuspend().filter { doorRoomIdOf(it) in dead }
        doors.forEach { panelDao.deletePanel(it) }
        return doors.size
    }

    private suspend fun removeDoors(roomId: Long) {
        panelDao.getAllPanelsSuspend().filter { doorRoomIdOf(it) == roomId }.forEach { panelDao.deletePanel(it) }
    }

    /**
     * The person's own session still running in a room that is going ends
     * with it, as the home screen's delete always did. Left running, it had
     * no room to be stopped from and counted time for good (the manage hub,
     * eusync's leave and the family's delete all skipped this).
     */
    suspend fun endOwnSession(roomId: Long) {
        val s = mySessions.active(roomId) ?: return
        val now = System.currentTimeMillis()
        roomDao.updateSession(s.pauseClosed(now).copy(endedAt = now))
    }

    companion object {
        fun doorRoomIdOf(p: PanelEntity): Long? =
            runCatching { JSONObject(p.displayConfig).optLong("roomDoorFor", -1L) }.getOrDefault(-1L).takeIf { it > 0 }

        /** A room's config as its tombstone carries it: whether it was shared when it went. */
        fun deletedConfig(config: String, wasShared: Boolean): String = runCatching {
            JSONObject(config.ifBlank { "{}" }).apply {
                if (wasShared) put(RoomSyncSupport.LEFT_SHARED, true) else remove(RoomSyncSupport.LEFT_SHARED)
            }.toString()
        }.getOrDefault(config)

        /** A restored room's config: unshared (the mark it carried for its own devices goes with the share). */
        fun restoredConfig(config: String): String = runCatching {
            JSONObject(config.ifBlank { "{}" }).apply {
                remove(RoomSyncSupport.LEFT_SHARED)
                remove("sharedLive")
            }.toString()
        }.getOrDefault(config)

        /** Was [room] shared, hosted or joined, when it was deleted? */
        fun wasShared(room: RoomEntity): Boolean = RoomSyncSupport.leftShared(room.config)
    }
}
