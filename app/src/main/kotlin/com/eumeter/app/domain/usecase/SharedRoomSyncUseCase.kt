package com.eumeter.app.domain.usecase

import android.content.ContentResolver
import androidx.documentfile.provider.DocumentFile
import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.data.local.dao.AnnotationDao
import com.eumeter.app.data.local.dao.AudioDao
import com.eumeter.app.data.local.dao.GoalExprHistoryDao
import com.eumeter.app.data.local.dao.HueDao
import com.eumeter.app.data.local.dao.MetricDao
import com.eumeter.app.data.local.dao.MetricEntryDao
import com.eumeter.app.data.local.dao.NoteDao
import com.eumeter.app.data.local.dao.PanelDao
import com.eumeter.app.data.local.dao.PulseDao
import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.data.local.dao.SurveyDao
import com.eumeter.app.data.local.entity.PanelEntity
import com.eumeter.app.domain.sync.Journal
import com.eumeter.app.domain.sync.MergeCore
import com.eumeter.app.domain.sync.RoomScope
import com.eumeter.ui.grid.GRID_COLUMNS
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject

/**
 * The ingest half of shared rooms (SYNC_ENGINE_SPEC.md §10): reads one room
 * folder (this user hosting, or a folder joined from someone else), guards it
 * with [RoomScope.guardForeign] — structural scope + the never-clobber-your-
 * general-record rule — applies what passed through the normal
 * [SyncIngestUseCase], and places arrived metrics INSIDE the room (§10.4:
 * room interiors auto-place; only the home grid is sacred).
 *
 * Also owns the linked-rooms registry (rooms joined from other people) and
 * the leave rule (Jim): deleting a shared room from your own homescreen IS
 * leaving — the link/share mark is dropped BEFORE any export, so the local
 * tombstone never reaches the shared folder and can never kill the room for
 * everyone else.
 */
/** Room tables whose rows are filtered by LocalStamps before ingest — the
 *  bulk ones. Structural rows (rooms, sessions, drawers, metrics, surveys)
 *  are small and the scope guard needs them whole. */
private val ROOM_BULK = setOf(
    "metricEntries", "pulses", "notes", "hues", "audioRecordings",
    "goalExprHistory", "surveyResponses", "answers", "annotations",
)

class SharedRoomSyncUseCase @Inject constructor(
    private val settings: SettingsDataStore,
    private val pulseDao: PulseDao,
    private val noteDao: NoteDao,
    private val hueDao: HueDao,
    private val audioDao: AudioDao,
    private val metricDao: MetricDao,
    private val metricEntryDao: MetricEntryDao,
    private val roomDao: RoomDao,
    private val surveyDao: SurveyDao,
    private val annotationDao: AnnotationDao,
    private val goalExprHistoryDao: GoalExprHistoryDao,
    private val panelDao: PanelDao,
    private val syncIngest: SyncIngestUseCase,
    private val repairMissingDoors: RepairMissingDoorsUseCase,
    private val drawerDao: com.eumeter.app.data.local.dao.DrawerDao,
    private val repairCabinets: RepairCabinetsUseCase,
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
    private val syncDao: com.eumeter.app.data.local.dao.SyncDao,
) {

    // ── Linked-rooms registry (device-local, like the storage URI) ────────

    data class LinkedRoom(
        val roomUid: String,
        val uri: String,
        /** True once an ingest has bound the folder to a local room — only
         *  then does a missing/tombstoned local room mean "left". */
        val joined: Boolean = false,
        /** Detected, not configured: the folder refused our last write. */
        val readOnly: Boolean = false,
        val roomName: String = "",
        /** True when this link shares one of THIS user's own rooms outward
         *  (courier mirror / Syncthing folder), false for joined rooms. */
        val owned: Boolean = false,
    )

    suspend fun links(): List<LinkedRoom> = parseLinks(settings.linkedRooms.first())

    /** Live view of joined rooms' uids — UI gates (e.g. the personal-record
     *  opt-in is never offered on a joined room) observe this. */
    val linkedRoomUids: kotlinx.coroutines.flow.Flow<Set<String>>
        get() = settings.linkedRooms.map { json ->
            parseLinks(json).map { it.roomUid }.toSet()
        }

    fun parseLinks(json: String): List<LinkedRoom> = runCatching {
        val arr = JSONArray(json)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val uid = o.optString("roomUid").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val uri = o.optString("uri").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            LinkedRoom(
                uid, uri, o.optBoolean("joined"), o.optBoolean("readOnly"),
                o.optString("roomName"), o.optBoolean("owned"),
            )
        }
    }.getOrDefault(emptyList())

    private fun encodeLinks(links: List<LinkedRoom>): String =
        JSONArray().also { arr ->
            links.forEach {
                arr.put(
                    JSONObject()
                        .put("roomUid", it.roomUid)
                        .put("uri", it.uri)
                        .put("joined", it.joined)
                        .put("readOnly", it.readOnly)
                        .put("roomName", it.roomName)
                        .put("owned", it.owned),
                )
            }
        }.toString()

    suspend fun addLink(link: LinkedRoom) {
        val cur = links().filter { it.roomUid != link.roomUid }
        settings.setLinkedRooms(encodeLinks(cur + link))
    }

    suspend fun updateLink(roomUid: String, transform: (LinkedRoom) -> LinkedRoom) {
        settings.setLinkedRooms(encodeLinks(links().map { if (it.roomUid == roomUid) transform(it) else it }))
    }

    suspend fun removeLink(roomUid: String) {
        settings.setLinkedRooms(encodeLinks(links().filter { it.roomUid != roomUid }))
    }

    /** Leave = stop participating, both directions. Called from the room
     *  delete flows and as a sweep at the start of every sync run. */
    suspend fun leave(roomUid: String) {
        val shared = settings.sharedRoomUids.first()
        if (roomUid in shared) settings.setSharedRoomUids(shared - roomUid)
        removeLink(roomUid)
    }

    /** Is [room] shared right now: hosted (the mark, a folder share, its own "sharedLive") or joined (a link)? */
    suspend fun isShared(room: com.eumeter.app.data.local.entity.RoomEntity): Boolean =
        room.uid in settings.sharedRoomUids.first() || links().any { it.roomUid == room.uid } ||
            runCatching { JSONObject(room.config).optBoolean("sharedLive") }.getOrDefault(false)

    /** Marks one of this user's own rooms as shared (folder becomes
     *  bidirectional on the next run) — or unshares it. */
    suspend fun setShared(roomUid: String, shared: Boolean) {
        val cur = settings.sharedRoomUids.first()
        settings.setSharedRoomUids(if (shared) cur + roomUid else cur - roomUid)
    }

    // ── Ingest one room folder ────────────────────────────────────────────

    data class RoomIngestResult(
        val applied: Int,
        val rejected: List<String>,
        val placedInRoom: Int,
        val roomArrived: Boolean,
        val error: String? = null,
        /** Rows were held back for a reason that may pass (IngestSkips): the folder must be read again, so its
         *  digest is not to be recorded as seen. */
        val heldBack: Boolean = false,
        /** How many such rows were given up on after IngestSkips.HOLD_LIMIT runs (0 = none): to be said. */
        val gaveUpOn: Int = 0,
    )

    suspend fun ingestRoomFolder(
        cr: ContentResolver,
        dir: DocumentFile,
        roomUid: String,
    ): RoomIngestResult {
        val listing = runCatching { RecordFileWrite.mended(dir) }.getOrNull()
            ?: return RoomIngestResult(0, emptyList(), 0, false, "folder unreadable")
        // Metrics an earlier ingest took in and never got to place (below).
        val placedLate = runCatching { placePending(roomUid) }.getOrDefault(0)
        // A room is a self-contained sub-record and gets the SAME care as
        // the main one: copies and journals STREAMED, only journal lines not
        // read before, and only rows the ingest could act on held — bulk
        // rows known here at the same stamp are skipped (the planner would
        // skip them). Structural rows stay whole: the scope guard reads them
        // to admit children. A room with nothing new therefore costs a read
        // and nothing else — the whole-database load below never happens.
        val stamps = LocalStamps(
            ROOM_BULK.associateWith { t ->
                LocalStamps.of(runCatching { syncDao.uidStampsOf(t) }.getOrDefault(emptyList()))
            },
        )
        val rows = ForeignRows { t, row -> t !in ROOM_BULK || stamps.isCandidate(t, row) }
        val roomTables = RoomScope.ROOM_TABLES.toSet()
        val copies = listing
            .filter { !it.isDirectory && (it.name == "data.json" || it.name?.matches(MergeCore.DATA_JSON_CONFLICT) == true) }
            .mapNotNull { f ->
                runCatching {
                    cr.openInputStream(f.uri)?.use { RecordStreaming.scanCopy(it, setOf("writers"), roomTables, rows::add) }
                }.getOrNull()
            }
        val marks = JournalReadMarks(java.io.File(context.filesDir, "journal-read-marks-room-$roomUid.json"))
        val seen = marks.load()
        val reached = HashMap<String, JournalReadMarks.Mark>()
        val ownWriter = settings.getOrCreateInstallId()
        listing.firstOrNull { it.isDirectory && it.name == Journal.DIR_NAME }?.let { jd ->
            runCatching { jd.listFiles() }.getOrDefault(emptyArray())
                // Every journal file — live and sealed segments — except our own.
                .filter { !it.isDirectory && it.name?.endsWith(".jsonl") == true && Journal.writerOf(it.name!!) != ownWriter }
                .forEach { f ->
                    runCatching {
                        cr.openInputStream(f.uri)?.use { raw ->
                            val rest = JournalReadMarks.resume(java.io.BufferedInputStream(raw, 64 * 1024), seen[f.name])
                            val complete = RecordStreaming.forEachJournalRow(rest) { table, row ->
                                if (table in roomTables) rows.add(table, row)
                            }
                            if (complete) reached[f.name!!] = rest.mark
                        }
                    }
                }
        }
        val foreign = rows.toMap()
        if (foreign.values.all { it.isEmpty() }) {
            marks.save(reached)
            return RoomIngestResult(0, emptyList(), 0, false)
        }
        // Advanced only once this ingest has applied (below).
        val saveMarks = { marks.save(reached) }

        // Local scope partition via the SAME closure the export uses.
        val entities = localEntities()
        val skeleton = RoomSyncSupport.scopeSkeleton(entities)
        val panels = panelDao.getAllPanelsSuspend()
        val joins = panelDao.getAllPanelMetricsSuspend()
        // Ownership over EVERY room with a row (RoomSyncSupport.scopeRooms):
        // a deleted room's content is outside this room's scope because it
        // is that room's, never because it is general.
        val owned = RoomSyncSupport.roomOwned(
            panels, joins, entities.metrics, RoomSyncSupport.scopeRooms(entities.rooms),
            drawers = entities.drawers.filter { it.deletedAt == null },
        )
        val localRoomId = entities.rooms.firstOrNull { it.uid == roomUid }?.id
        val metricUidById = entities.metrics.associate { it.id to it.uid }
        val roomMetricUids = owned.filterValues { it == localRoomId }
            .keys.mapNotNull { metricUidById[it] }.toSet()
        val scoped = RoomScope.filterRecord(skeleton, roomUid, roomMetricUids)
        fun uidsOf(o: JSONObject, table: String): Set<String> {
            val arr = o.optJSONArray(table) ?: return emptySet()
            return (0 until arr.length())
                .mapNotNull { arr.optJSONObject(it)?.optString("uid")?.takeIf { u -> u.isNotBlank() } }
                .toSet()
        }
        val inScope = RoomScope.ROOM_TABLES.associateWith { uidsOf(scoped, it) }
        val outside = RoomScope.ROOM_TABLES.associateWith {
            uidsOf(skeleton, it) - inScope.getValue(it)
        }

        val guarded = RoomScope.guardForeign(foreign, roomUid, inScope, outside)
        if (guarded.accepted.values.all { it.isEmpty() }) {
            saveMarks()
            return RoomIngestResult(0, guarded.rejected, 0, false)
        }

        val preMetricUids = entities.metrics.map { it.uid }.toSet()
        val acceptedMetricUids = guarded.accepted["metrics"].orEmpty()
            .mapNotNull { MergeCore.uidOf(it) }.toSet()

        // Names are judged within THIS room's record, never against the
        // personal record or other rooms.
        // Which metrics are about to arrive is written down BEFORE they do:
        // a metric of this room is the room's only through its tile inside
        // it, and the tile is laid after the ingest. Killed in between (a
        // background run), the metric was here with no tile: outside the
        // room's scope, so in the personal record, and refused from the
        // room's folder ever after ("uid exists locally outside this room").
        val arriving = acceptedMetricUids - preMetricUids
        if (arriving.isNotEmpty()) runCatching { notePending(roomUid, arriving) }
        val r = runCatching { syncIngest(guarded.accepted, scopeRoomUid = roomUid) }.getOrNull()
            ?: return RoomIngestResult(0, guarded.rejected, 0, false, "ingest failed")
        // Rows held back for a parent not here yet (or a database busy or
        // full) are read again next time; a row that cannot be read never
        // holds the folder, and holding ends after a bounded number of runs
        // (IngestSkips), so one row that can never resolve does not make
        // every pass read the whole folder for good.
        val held = com.eumeter.app.domain.sync.IngestSkips.marks(r.skipped, marks.heldRuns())
        marks.setHeldRuns(held.heldRuns)
        if (held.advance) saveMarks()

        if (r.newRoomIds.isNotEmpty()) runCatching { repairMissingDoors(r.newRoomIds) }

        // Interior placement (§10.4): metrics that just arrived through THIS
        // room go into this room's grid, before the archive invariant could
        // home-place them — and BEFORE the cabinet repair, which files any
        // unfiled note by the panels it owns: run first, it saw a note with
        // no panel at all and filed it in the HOME cabinet, and the room's
        // note walked into the personal record.
        var placed = 0
        val roomIdNow = roomDao.getAllRoomsForBackup()
            .firstOrNull { it.uid == roomUid && it.deletedAt == null }?.id
        if (roomIdNow != null) {
            val arrivedIds = metricDao.getAllForBackup()
                .filter { it.uid in acceptedMetricUids && it.uid !in preMetricUids && it.deletedAt == null }
                .map { it.id }
            placed = placedLate + placeInRoomInterior(roomIdNow, arrivedIds)
            runCatching { pendingFile(roomUid).delete() }
        }
        runCatching { repairCabinets(newDrawerIds = r.newDrawerIds) }

        // Writers registry from the room record — the attribution map for
        // "who recorded this" (userName · device). Own rows are skipped:
        // a room may carry this person's per-room pseudonym, which must
        // never flow back into their global identity.
        RoomSyncSupport.mergeWritersRegistry(
            settings.knownWriters.first(), copies,
            skipUserUid = settings.getOrCreateUserUid(),
        )?.let { settings.setKnownWriters(it) }

        if (r.changedAnything) com.eumeter.app.domain.SyncEvents.bumpIngest()
        return RoomIngestResult(
            applied = r.inserted + r.updated + r.adopted,
            rejected = guarded.rejected,
            placedInRoom = placed,
            roomArrived = r.newRoomIds.isNotEmpty(),
            heldBack = !held.advance,
            gaveUpOn = if (held.gaveUp) r.skipped.count(com.eumeter.app.domain.sync.IngestSkips::isPassing) else 0,
        )
    }

    private fun pendingFile(roomUid: String) =
        java.io.File(context.filesDir, "room-pending-place-$roomUid.json")

    private fun notePending(roomUid: String, metricUids: Set<String>) {
        val f = pendingFile(roomUid)
        val all = (readPending(f) + metricUids).sorted()
        com.eumeter.common.SafeFile.writeText(f, JSONArray(all).toString())
    }

    private fun readPending(f: java.io.File): Set<String> = runCatching {
        if (!f.exists()) return emptySet()
        val arr = JSONArray(f.readText())
        (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { u -> u.isNotBlank() } }.toSet()
    }.getOrDefault(emptySet())

    /** Lays the tiles an ingest that was cut short owed this room; the list
     *  is kept until the room is here to take them. */
    private suspend fun placePending(roomUid: String): Int {
        val f = pendingFile(roomUid)
        val uids = readPending(f)
        if (uids.isEmpty()) return 0
        val roomId = roomDao.getAllRoomsForBackup()
            .firstOrNull { it.uid == roomUid && it.deletedAt == null }?.id ?: return 0
        val ids = metricDao.getAllForBackup()
            .filter { it.uid in uids && it.deletedAt == null }.map { it.id }
        val placed = placeInRoomInterior(roomId, ids)
        f.delete()
        return placed
    }

    private suspend fun localEntities() = RoomSyncSupport.LocalEntities(
        pulses = pulseDao.getAllForBackup(),
        notes = noteDao.getAllForBackup(),
        hues = hueDao.getAllForBackup(),
        audios = audioDao.getAllForBackup(),
        metrics = metricDao.getAllForBackup(),
        entries = metricEntryDao.getAllForBackup(),
        rooms = roomDao.getAllRoomsForBackup(),
        sessions = roomDao.getAllSessionsForBackup(),
        surveys = surveyDao.getAllSurveys(),
        questions = surveyDao.getAllQuestions(),
        responses = surveyDao.getAllResponses(),
        answers = surveyDao.getAllAnswers(),
        versions = surveyDao.getAllVersions(),
        annotations = annotationDao.getAllForBackup(),
        goalHist = goalExprHistoryDao.getAllMetricHistoryForBackup(),
        drawers = drawerDao.getAllForBackup(),
    )

    /** 2×2 free-slot placement inside the room's grid — same shape the other
     *  auto-placements use. Skips metrics that already sit on any panel. */
    internal suspend fun placeInRoomInterior(roomId: Long, metricIds: List<Long>): Int {
        if (metricIds.isEmpty()) return 0
        val panels = panelDao.getAllPanelsSuspend()
        val joins = panelDao.getAllPanelMetricsSuspend()
        val alreadyPlaced = joins.map { it.metricId }.toSet()
        val toPlace = metricIds.filter { it !in alreadyPlaced }
        if (toPlace.isEmpty()) return 0
        val occupied = mutableSetOf<Pair<Int, Int>>()
        panels.filter { it.roomId == roomId && it.parentPanelId == null }
            .forEach { p ->
                for (r in 0 until p.gridRowSpan)
                    for (c in 0 until p.gridColSpan)
                        occupied.add((p.gridCol + c) to (p.gridRow + r))
            }
        fun findFree2x2(): Pair<Int, Int> {
            for (r in 0..9999) {
                for (c in 0 until GRID_COLUMNS step 2) {
                    if ((c to r) !in occupied && (c + 1 to r) !in occupied &&
                        (c to r + 1) !in occupied && (c + 1 to r + 1) !in occupied
                    ) return c to r
                }
            }
            return 0 to 0
        }
        toPlace.forEach { mid ->
            val (col, row) = findFree2x2()
            for (r in 0 until 2) for (c in 0 until 2) occupied.add((col + c) to (row + r))
            panelDao.insertPanelWithMetrics(
                PanelEntity(
                    gridCol = col, gridRow = row, gridColSpan = 2, gridRowSpan = 2,
                    gridPage = 0, roomId = roomId,
                ),
                listOf(mid),
            )
        }
        return toPlace.size
    }
}
