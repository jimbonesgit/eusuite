package com.eumeter.app.domain.usecase

import com.eumeter.app.data.local.dao.AudioDao
import com.eumeter.app.data.local.dao.DrawerDao
import com.eumeter.app.data.local.dao.HueDao
import com.eumeter.app.data.local.dao.MetricDao
import com.eumeter.app.data.local.dao.MetricEntryDao
import com.eumeter.app.data.local.dao.NoteDao
import com.eumeter.app.data.local.dao.PanelDao
import com.eumeter.app.data.local.dao.PulseDao
import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.data.local.entity.DrawerEntity
import com.eumeter.app.data.local.entity.MetricEntity
import com.eumeter.app.data.local.entity.NoteType
import com.eumeter.app.data.local.entity.PanelEntity
import com.eumeter.app.data.local.entity.PanelMetricEntity
import com.eumeter.app.data.local.entity.RoomEntity
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.roomCaptureScope
import com.eumeter.ui.room.DeletedRoom
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * WHAT A DELETED ROOM HOLDS, and what earlier deletions let go of.
 *
 * Until 2026-12-14 deleting a room removed the tiles inside it, the home
 * screen's delete archived what lived only there, and a start-up repair
 * released the room's room-only captures into the general streams: a
 * deleted room's content read as general and was written into the main
 * record. A deleted room keeps its content now (LeaveRoomUseCase); this
 * pulls back, once and only where it is certain, what those deletions let
 * go of. It never deletes and never archives.
 *
 *  - Entries, captures and sessions tied to the room by their own columns
 *    (session, room) are the room's again the moment ownership is asked
 *    over every room with a row (RoomSyncSupport.scopeRooms): nothing to do.
 *  - [tieCapturesBack]: captures the repair released.
 *  - [tieMetricsBack]: metrics the home delete archived, named by the
 *    room's own folder record.
 */
@Singleton
class DeadRoomContentUseCase @Inject constructor(
    private val roomDao: RoomDao,
    private val metricDao: MetricDao,
    private val entryDao: MetricEntryDao,
    private val panelDao: PanelDao,
    private val drawerDao: DrawerDao,
    private val noteDao: NoteDao,
    private val pulseDao: PulseDao,
    private val hueDao: HueDao,
    private val audioDao: AudioDao,
    private val sharedRoomSync: SharedRoomSyncUseCase,
) {
    /** A capture row, as the rule reads it. */
    data class Capture(val id: Long, val roomId: Long?, val inRoomOnly: Boolean, val updatedAt: Long, val deleted: Boolean, val kind: String)

    class MetricPlan(
        /** Metrics to tie back to the room (an interior tile). */
        val tie: List<Long>,
        /** Listed in the room's record, general now, standing on a tile somewhere: not told from one the person placed, so left. */
        val onATile: Int,
        /** Listed, general now, on no tile, but not archived at the room's deletion: left. */
        val unsure: Int,
    )

    companion object {
        /** How near the room's deletion a metric's last change must be to be the delete's own archiving. */
        const val DELETE_WINDOW_MS = 120_000L

        /**
         * Captures to make room-only again. Exactly those the old repair
         * released: the room is deleted, the room keeps that kind to itself
         * (capture scope "room"; a kind kept as "both" is general by the
         * person's choice and is never taken out of the general streams),
         * and the row was last written after the room was deleted (the
         * repair's own stamp).
         */
        fun capturesToTieBack(captures: List<Capture>, rooms: Collection<RoomEntity>): List<Capture> {
            val dead = rooms.filter { it.deletedAt != null }.associateBy { it.id }
            if (dead.isEmpty()) return emptyList()
            return captures.filter { c ->
                if (c.inRoomOnly || c.deleted) return@filter false
                val room = c.roomId?.let { dead[it] } ?: return@filter false
                roomCaptureScope(room.config, c.kind) == "room" && c.updatedAt > (room.deletedAt ?: Long.MAX_VALUE)
            }
        }

        /**
         * Metrics of the deleted [room] to tie back, out of the uids its own
         * folder record lists ([listedUids]). Only a metric that exists
         * here, belongs to no room now, stands on NO tile anywhere, and was
         * archived by the deletion itself (archived, and last written
         * within [DELETE_WINDOW_MS] of the room's deletion). One that stands
         * on a tile is not touched: it cannot be told from one the person
         * put there.
         */
        fun metricsToTieBack(
            room: RoomEntity,
            listedUids: Set<String>,
            metrics: List<MetricEntity>,
            panels: List<PanelEntity>,
            panelMetrics: List<PanelMetricEntity>,
            rooms: Collection<RoomEntity>,
            drawers: Collection<DrawerEntity>,
        ): MetricPlan {
            val deletedAt = room.deletedAt ?: return MetricPlan(emptyList(), 0, 0)
            val owned = RoomSyncSupport.roomOwned(panels, panelMetrics, metrics, RoomSyncSupport.scopeRooms(rooms), drawers)
            val panelIds = panels.map { it.id }.toSet()
            val tiled = panelMetrics.filter { it.panelId in panelIds }.map { it.metricId }.toSet()
            val tie = mutableListOf<Long>()
            var onATile = 0
            var unsure = 0
            for (m in metrics) {
                if (m.uid !in listedUids || m.deletedAt != null || m.id in owned) continue
                when {
                    m.id in tiled -> onATile++
                    m.isArchived && m.updatedAt in (deletedAt - DELETE_WINDOW_MS)..(deletedAt + DELETE_WINDOW_MS) -> tie += m.id
                    else -> unsure++
                }
            }
            return MetricPlan(tie, onATile, unsure)
        }

        /** The figures Manage › Rooms shows for one deleted room. */
        fun heldOf(
            room: RoomEntity,
            owned: Map<Long, Long>,
            metrics: List<MetricEntity>,
            panels: List<PanelEntity>,
            entryCount: (Long) -> Int,
            looseNotes: Int,
            sessions: Int,
            rooms: Collection<RoomEntity>,
        ): DeletedRoom {
            val mine = metrics.filter { it.deletedAt == null && owned[it.id] == room.id }
            val noteLike = mine.count { m -> runCatching { Metric.InputType.valueOf(m.inputType).isNoteLike }.getOrDefault(false) }
            return DeletedRoom(
                uid = room.uid, name = room.name,
                tiles = panels.count { it.roomId == room.id && it.parentPanelId == null && it.drawerUid == null },
                entries = mine.sumOf { entryCount(it.id) },
                notes = noteLike + looseNotes,
                sessions = sessions,
                wasShared = RoomSyncSupport.leftShared(room.config),
                insideName = room.parentRoomUid?.takeIf { it.isNotBlank() }?.let { p -> rooms.firstOrNull { it.uid == p }?.name },
            )
        }
    }

    /** Every deleted room in [dead] with what it holds, newest deletion first. */
    suspend fun held(dead: List<RoomEntity>): List<DeletedRoom> {
        val rooms = roomDao.getAllRoomsForBackup()
        val metrics = metricDao.getAllForBackup()
        val panels = panelDao.getAllPanelsSuspend()
        val owned = RoomSyncSupport.roomOwned(
            panels, panelDao.getAllPanelMetricsSuspend(), metrics, RoomSyncSupport.scopeRooms(rooms),
            drawers = drawerDao.getAllForBackup().filter { it.deletedAt == null },
        )
        val sessions = roomDao.getAllSessionsForBackup().filter { it.deletedAt == null }
        val notes = noteDao.getAllForBackup().filter { it.deletedAt == null && it.type == NoteType.FREE_NOTE.name }
        val counts = HashMap<Long, Int>()
        return dead.sortedByDescending { it.deletedAt ?: 0L }.map { room ->
            metrics.filter { owned[it.id] == room.id }.forEach { m -> counts.getOrPut(m.id) { entryDao.countAllForMetric(m.id) } }
            val sids = sessions.filter { it.roomId == room.id }.map { it.id }.toSet()
            heldOf(
                room, owned, metrics, panels, { counts[it] ?: 0 },
                looseNotes = notes.count { it.roomId == room.id || (it.sessionId != null && it.sessionId in sids) },
                sessions = sids.size, rooms = rooms,
            )
        }
    }

    /** Released captures of deleted rooms made room-only again. Returns how many. Running it again changes nothing. */
    suspend fun tieCapturesBack(): Int {
        val rooms = roomDao.getAllRoomsForBackup()
        if (rooms.none { it.deletedAt != null }) return 0
        var n = 0
        val pulses = pulseDao.getAllForBackup()
        capturesToTieBack(pulses.map { Capture(it.id, it.roomId, it.inRoomOnly, it.updatedAt, it.deletedAt != null, "pulses") }, rooms)
            .map { it.id }.toSet().let { ids -> pulses.filter { it.id in ids }.forEach { pulseDao.update(it.copy(inRoomOnly = true)); n++ } }
        val notes = noteDao.getAllForBackup()
        capturesToTieBack(
            notes.map { Capture(it.id, it.roomId, it.inRoomOnly, it.updatedAt, it.deletedAt != null, 
                when (it.type) { NoteType.FREE_NOTE.name -> "notes"; NoteType.WORD.name -> "words"; else -> "" }) },
            rooms,
        ).map { it.id }.toSet().let { ids -> notes.filter { it.id in ids }.forEach { noteDao.update(it.copy(inRoomOnly = true)); n++ } }
        val hues = hueDao.getAllForBackup()
        capturesToTieBack(hues.map { Capture(it.id, it.roomId, it.inRoomOnly, it.updatedAt, it.deletedAt != null, "hues") }, rooms)
            .map { it.id }.toSet().let { ids -> hues.filter { it.id in ids }.forEach { hueDao.update(it.copy(inRoomOnly = true)); n++ } }
        val audios = audioDao.getAllForBackup()
        capturesToTieBack(audios.map { Capture(it.id, it.roomId, it.inRoomOnly, it.updatedAt, it.deletedAt != null, "audio") }, rooms)
            .map { it.id }.toSet().let { ids -> audios.filter { it.id in ids }.forEach { audioDao.update(it.copy(inRoomOnly = true)); n++ } }
        return n
    }

    /**
     * The deleted room [roomUid]'s archived metrics get their tie back: a
     * tile inside the room, each. [listedUids] is the `metrics` table of the
     * room's own folder record, read by the caller. Running it again
     * changes nothing (a tied metric belongs to the room).
     */
    suspend fun tieMetricsBack(roomUid: String, listedUids: Set<String>): MetricPlan? {
        val rooms = roomDao.getAllRoomsForBackup()
        val room = rooms.firstOrNull { it.uid == roomUid && it.deletedAt != null } ?: return null
        val plan = metricsToTieBack(
            room, listedUids, metricDao.getAllForBackup(), panelDao.getAllPanelsSuspend(), panelDao.getAllPanelMetricsSuspend(),
            rooms, drawerDao.getAllForBackup().filter { it.deletedAt == null },
        )
        if (plan.tie.isNotEmpty()) sharedRoomSync.placeInRoomInterior(room.id, plan.tie)
        return plan
    }

    /** The uids a room record's `metrics` table lists, or null when the record could not be read to its end. */
    fun listedMetricUids(input: java.io.InputStream): Set<String>? {
        val uids = HashSet<String>()
        val complete = RecordStreaming.streamCopy(input) { table ->
            if (table == "metrics") { row: JSONObject -> row.optString("uid").takeIf { it.isNotBlank() }?.let { uids += it } } else null
        }
        return if (complete) uids else null
    }
}
