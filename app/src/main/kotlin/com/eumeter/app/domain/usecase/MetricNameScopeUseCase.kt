package com.eumeter.app.domain.usecase

import com.eumeter.app.data.local.dao.DrawerDao
import com.eumeter.app.data.local.dao.MetricDao
import com.eumeter.app.data.local.dao.PanelDao
import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.data.local.entity.MetricEntity
import javax.inject.Inject
import javax.inject.Singleton

/**
 * METRIC NAMES ARE UNIQUE PER RECORD, not per device.
 *
 * The personal record is one name space; every room is its own. Two people
 * can each keep a standing note called "Diary" and share a room with a
 * third "Diary" in it, and nothing clashes — a room is sectioned off from
 * the personal record by design, so its names never needed to be reconciled
 * with it. They were: a global unique index on `metrics.name` meant a
 * metric added to a shared room on one device arrived on the other as
 * "Name ·2" whenever the other device already had a personal metric of
 * that name (Jim).
 *
 * The scope of a metric is the record its ROWS live in, which is what
 * [RoomSyncSupport.roomOwned] already decides for the backup: the room
 * whose panels hold it (a filed note: its drawer's room), or the personal
 * record. This class is the one place that answers "is this name free
 * HERE", for creation, renaming and ingest alike.
 */
@Singleton
class MetricNameScopeUseCase @Inject constructor(
    private val metricDao: MetricDao,
    private val panelDao: PanelDao,
    private val roomDao: RoomDao,
    private val drawerDao: DrawerDao,
) {
    /** Snapshot of who owns what: metric id → room id (absent = personal). */
    class Scopes(
        val roomOwned: Map<Long, Long>,
        val roomUidById: Map<Long, String>,
        val metrics: List<MetricEntity>,
    ) {
        fun scopeRoomId(metricId: Long): Long? = roomOwned[metricId]
        fun scopeUid(metricId: Long): String? = roomOwned[metricId]?.let { roomUidById[it] }

        /** A LIVE metric named [name] in the scope [roomId] (null = personal), other than [exceptId]. */
        fun clash(name: String, roomId: Long?, exceptId: Long? = null): MetricEntity? =
            metrics.firstOrNull {
                it.deletedAt == null && it.id != exceptId &&
                    it.name.equals(name, ignoreCase = true) && roomOwned[it.id] == roomId
            }
    }

    suspend fun snapshot(): Scopes {
        val metrics = metricDao.getAllForBackup()
        // Every room with a row: a deleted room's metrics are in ITS scope,
        // never the personal one (RoomSyncSupport.scopeRooms).
        val rooms = RoomSyncSupport.scopeRooms(roomDao.getAllRoomsForBackup())
        val roomOwned = RoomSyncSupport.roomOwned(
            panelDao.getAllPanelsSuspend(),
            panelDao.getAllPanelMetricsSuspend(),
            metrics,
            rooms,
            drawers = drawerDao.getAllForBackup().filter { it.deletedAt == null },
        )
        return Scopes(roomOwned, rooms.associate { it.id to it.uid }, metrics)
    }

    /** Is [name] already used by a live metric in the scope [roomId] (null = the personal record)? */
    suspend fun nameTaken(name: String, roomId: Long?, exceptId: Long? = null): Boolean =
        snapshot().clash(name.trim(), roomId, exceptId) != null

    /** The scope a metric lives in right now — its room id, or null for the personal record. */
    suspend fun scopeRoomIdOf(metricId: Long): Long? = snapshot().scopeRoomId(metricId)

    /** [base] if it is free in [roomId], else "base (2)", "base (3)", … —
     *  the automatic name of an unnamed alarm ("Alarm 07:30"), which two
     *  alarms at the same time would otherwise share. */
    suspend fun freeName(base: String, roomId: Long?, exceptId: Long? = null): String {
        val snap = snapshot()
        if (snap.clash(base.trim(), roomId, exceptId) == null) return base.trim()
        var n = 2
        while (snap.clash("${base.trim()} ($n)", roomId, exceptId) != null) n++
        return "${base.trim()} ($n)"
    }
}
