package com.eumeter.app.domain.usecase

import androidx.room.withTransaction
import com.eumeter.app.data.local.EumeterDatabase
import com.eumeter.app.data.local.dao.AnnotationDao
import com.eumeter.app.data.local.dao.AudioDao
import com.eumeter.app.data.local.dao.GoalExprHistoryDao
import com.eumeter.app.data.local.dao.HueDao
import com.eumeter.app.data.local.dao.MetricDao
import com.eumeter.app.data.local.dao.MetricEntryDao
import com.eumeter.app.data.local.dao.NoteDao
import com.eumeter.app.data.local.dao.PulseDao
import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.data.local.dao.SurveyDao
import com.eumeter.app.data.local.dao.SyncDao
import com.eumeter.app.data.local.dao.TagDao
import com.eumeter.app.data.local.entity.SyncRowCodec
import com.eumeter.app.data.local.entity.TagEntity
import com.eumeter.app.data.local.entity.historyRowFor
import com.eumeter.app.data.local.entity.toHistoryJson
import com.eumeter.app.domain.sync.IngestPlanner
import com.eumeter.app.domain.sync.SyncStamp
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import javax.inject.Inject

/**
 * The write half of bidirectional sync (SYNC_ENGINE_SPEC.md §6): applies an
 * [IngestPlanner] plan to the local database inside one transaction, in
 * FK-safe order, with every cross-device reference resolved uid → local id.
 *
 * Discipline:
 *  - Foreign stamps (updatedAt/writerId) are applied VERBATIM via the raw DAO
 *    methods — re-stamping would echo every ingested row back out as a fresh
 *    local edit, forever.
 *  - A row whose REQUIRED reference cannot be resolved is skipped and
 *    reported, never guessed — it retries next run once its parent arrived.
 *  - Every LWW-losing local version of a content row is recorded into
 *    sync_history ("lww-loss") before being replaced (§4a).
 *  - Per-row failures never abort the ingest (the backup's per-item lesson).
 */
class SyncIngestUseCase @Inject constructor(
    private val db: EumeterDatabase,
    private val pulseDao: PulseDao,
    private val noteDao: NoteDao,
    private val hueDao: HueDao,
    private val audioDao: AudioDao,
    private val metricDao: MetricDao,
    private val metricEntryDao: MetricEntryDao,
    private val surveyDao: SurveyDao,
    private val roomDao: RoomDao,
    private val annotationDao: AnnotationDao,
    private val goalExprHistoryDao: GoalExprHistoryDao,
    private val tagDao: TagDao,
    private val syncDao: SyncDao,
    /** Announces a heavy ingest so the UI can stand down (see invoke). */
    private val heavyIngest: IngestBusy,
    private val drawerDao: com.eumeter.app.data.local.dao.DrawerDao,
    private val panelDao: com.eumeter.app.data.local.dao.PanelDao,
) {

    data class Result(
        val inserted: Int,
        val updated: Int,
        val adopted: Int,
        /** Rows skipped with the reason — surfaced in backup diagnostics. */
        val skipped: List<String>,
        /** Rooms that did not exist locally before this ingest — the caller
         *  derives door panels for them (§7). */
        val newRoomIds: List<Long>,
        val maxForeignStamp: Long,
        /** Drawers/cabinets that did not exist locally before this ingest —
         *  the caller derives doors (and cabinet doors on home) for them,
         *  scoped exactly like room doors. */
        val newDrawerIds: List<Long> = emptyList(),
        /** Rooms whose tombstone arrived (live here before), and rooms whose
         *  tombstone was lifted (deleted here before): the caller does on
         *  this device what the other one did (LeaveRoomUseCase.followArrived). */
        val deletedRoomIds: List<Long> = emptyList(),
        val restoredRoomIds: List<Long> = emptyList(),
    ) {
        val changedAnything: Boolean get() = inserted + updated + adopted > 0
    }

    private val sep = Char(0).toString()
    private fun key(vararg parts: Any?) = parts.joinToString(sep) { it?.toString() ?: "null" }

    /**
     * [scopeRoomUid]: the record these rows come FROM — a room's uid when
     * ingesting a room folder, null for the personal record. Metric names
     * are unique within that record only (MetricNameScopeUseCase).
     */
    suspend operator fun invoke(
        foreign: Map<String, List<JSONObject>>,
        scopeRoomUid: String? = null,
    ): Result {
        if (foreign.values.all { it.isEmpty() }) {
            return Result(0, 0, 0, emptyList(), emptyList(), 0L)
        }
        // A BIG ingest makes the app unusable while it runs (a 525-note
        // vault import took minutes, 2026-09-10), so it is announced —
        // screens that would write into the record wait rather than
        // pretending to work. An ordinary run moves a handful of rows and
        // must stay completely invisible.
        //
        // JUDGED ON WHAT WILL BE APPLIED, NOT ON WHAT WAS READ. `foreign`
        // is every row of every copy in the folder — the whole record,
        // this device's own rows echoed back included — plus every journal
        // line, so its size is the size of the record, not of the change.
        // Counting it flipped the stand-down on EVERY folder read of a
        // ~12 MB data.json with one device in use and nothing new for
        // hours ("catching up on a big change from another device" on
        // every open, Jim 2026-09-21). Only the plan knows how many rows
        // are actually newer than ours; the flag waits for it.
        var heavy = false
        try {
            val result = db.withTransaction {
                applyAll(foreign, scopeRoomUid) { applying ->
                    if (applying >= HEAVY_INGEST_ROWS) {
                        heavy = true
                        heavyIngest.setHeavyIngest(true)
                    }
                }
            }
            if (result.maxForeignStamp > 0) SyncStamp.observe(result.maxForeignStamp)
            return result
        } finally {
            if (heavy) heavyIngest.setHeavyIngest(false)
        }
    }

    /**
     * Metric names are UNIQUE PER RECORD — concurrent creators in the SAME
     * record may collide; a room's metric never collides with a personal
     * one or another room's. Taken names are kept per scope: the room
     * whose panels own the metric (a filed note: its drawer's room), or the
     * personal record (null). An arriving row is judged in the scope it
     * came from ([fromScope]); an update in the scope its local twin lives
     * in. A class rather than locals: applyAll sits at the JVM method-size
     * limit.
     */
    private inner class MetricNames(
        private val metrics: List<com.eumeter.app.data.local.entity.MetricEntity>,
        rooms: List<com.eumeter.app.data.local.entity.RoomEntity>,
        drawers: List<com.eumeter.app.data.local.entity.DrawerEntity>,
        panels: List<com.eumeter.app.data.local.entity.PanelEntity>,
        panelMetrics: List<com.eumeter.app.data.local.entity.PanelMetricEntity>,
        private val fromScope: String?,
    ) {
        private val metricById = metrics.associateBy { it.id }
        private val roomOwned: Map<Long, Long> = runCatching {
            RoomSyncSupport.roomOwned(panels, panelMetrics, metrics, rooms, drawers = drawers)
        }.getOrDefault(emptyMap())
        private val roomUidById = rooms.associate { it.id to it.uid }
        private val takenByScope = HashMap<String?, MutableSet<String>>()
        // A DELETED metric must not keep a name a live one wants: "Sleep"
        // re-created on the desktop arrived as "Sleep ·2" under the same
        // uid, and the two devices kept different names for one metric
        // forever. The tombstone steps aside instead.
        private val tombstonedByName = metrics.filter { it.deletedAt != null }
            .groupBy { it.name.lowercase() }.toMutableMap()

        init { metrics.forEach { takenIn(scopeOfLocal(it.id)) += it.name.lowercase() } }

        fun scopeOfLocal(id: Long): String? = roomOwned[id]?.let { roomUidById[it] }
        private fun takenIn(scope: String?): MutableSet<String> = takenByScope.getOrPut(scope) { mutableSetOf() }
        fun claimInserted(name: String) { takenIn(fromScope) += name.lowercase() }
        fun claimUpdated(id: Long, name: String) { takenIn(scopeOfLocal(id) ?: fromScope) += name.lowercase() }

        suspend fun free(wanted: String, ownId: Long?): String {
            // An update is judged where its local twin lives; a twin not yet
            // placed anywhere (it arrived a moment ago through this very
            // room; interior placement runs after ingest) belongs to the
            // record the rows came from.
            val scope = if (ownId != null) (scopeOfLocal(ownId) ?: fromScope) else fromScope
            val taken = takenIn(scope)
            val ownName = ownId?.let { metricById[it]?.name?.lowercase() }
            if (wanted.lowercase() == ownName || wanted.lowercase() !in taken) return wanted
            val holders = tombstonedByName[wanted.lowercase()]
            if (holders != null && metrics.none {
                    it.deletedAt == null && it.name.equals(wanted, true) && scopeOfLocal(it.id) == scope
                }
            ) {
                holders.forEach { gone ->
                    metricDao.update(gone.copy(name = "${gone.name} (deleted ${gone.uid.take(6)})"))
                }
                tombstonedByName.remove(wanted.lowercase())
                taken -= wanted.lowercase()
                return wanted
            }
            var n = 2
            while ("$wanted \u00b7$n".lowercase() in taken) n++
            return "$wanted \u00b7$n"
        }
    }

    /** The incoming version of a session won; written with what [old] (ours) held that it never saw. */
    private suspend fun writeSessionKeeping(
        arrived: com.eumeter.app.data.local.entity.RoomSessionEntity,
        old: com.eumeter.app.data.local.entity.RoomSessionEntity?,
    ) {
            // The start survey's answers stay linked when the newer version lost them (core-sync SessionLink).
            val incoming = arrived.copy(paramsJson = com.eumeter.app.domain.sync.SessionLink.keepingResponse(arrived.paramsJson, old?.paramsJson))
            // AN END IS STICKY (core-sync SessionEnd): ended
            // here, paused/resumed there before the end
            // arrived — the session stays ended, restamped
            // so the other device takes it.
            // NO PAUSE IS LOST to a newer version that never
            // saw it (core-sync SessionPauses.kept): paused
            // here and there before the two met, both pauses
            // stand, restamped so the other device takes them.
            val pausesKept = if (old == null || incoming.deletedAt != null) null else
                com.eumeter.app.domain.sync.SessionPauses.kept(
                    incoming.pausedAccumMs, incoming.pauses, old.pausedAccumMs, old.pauses, incoming.endedAt,
                )
            roomDao.updateSessionRaw(
                if (old != null && com.eumeter.app.domain.sync.SessionEnd.mustKeepEnd(
                        incoming.endedAt, incoming.deletedAt != null, old.endedAt,
                    )
                ) com.eumeter.app.domain.sync.SessionPauses.until(
                    old.endedAt!!,
                    com.eumeter.app.domain.sync.SessionPauses.total(
                        incoming.pausedAccumMs, incoming.pauses, old.pausedAccumMs, old.pauses,
                    ),
                    com.eumeter.app.domain.sync.SessionPauses.merged(incoming.pauses, old.pauses),
                ).let { (total, all) -> incoming.copy(
                    endedAt = old.endedAt,
                    pauseStartedAt = null,
                    pausedAccumMs = total,
                    pauses = all,
                    updatedAt = com.eumeter.app.domain.sync.SyncStamp.now(),
                    writerId = com.eumeter.app.domain.sync.SyncStamp.writerId,
                ) } else if (pausesKept != null) incoming.copy(
                    pauseStartedAt = com.eumeter.app.domain.sync.SessionPauses.stillPaused(incoming.pauseStartedAt, pausesKept.second),
                    pausedAccumMs = pausesKept.first,
                    pauses = pausesKept.second,
                    updatedAt = com.eumeter.app.domain.sync.SyncStamp.now(),
                    writerId = com.eumeter.app.domain.sync.SyncStamp.writerId,
                ) else incoming,
            )
    }

    /**
     * OUR ROW IS THE NEWER ONE, and the older version still holds an end or
     * a pause ours never saw (IngestPlanner.HEARD). The rules in [applyAll]
     * ran only when the incoming row won; with ours the winner nothing
     * looked, and two phones in a shared room (no desktop to do the merge)
     * each kept their own for good. Same rules, the other way round; a row
     * that already holds everything writes nothing, so it settles. Returns
     * how many rows were written. (Its own function: applyAll is at the
     * JVM's limit for one method.)
     */
    private suspend fun hearSessions(
        heard: List<IngestPlanner.Update>,
        sessionById: Map<Long, com.eumeter.app.data.local.entity.RoomSessionEntity>,
        skipped: MutableList<String>,
    ): Int {
        var written = 0
        for (h in heard) {
            runCatching {
                val mine = sessionById[h.localId] ?: return@runCatching
                if (mine.deletedAt != null) return@runCatching
                fun lng(k: String) = if (h.row.has(k) && !h.row.isNull(k)) (h.row.opt(k) as? Number)?.toLong() else null
                if (lng("deletedAt") != null) return@runCatching
                val theirEnd = lng("endedAt")
                val theirAccum = lng("pausedAccumMs") ?: 0L
                val theirPauses = if (h.row.isNull("pauses")) null else h.row.optString("pauses").ifBlank { null }
                val keepEnd = com.eumeter.app.domain.sync.SessionEnd.mustKeepEnd(mine.endedAt, false, theirEnd)
                val kept = com.eumeter.app.domain.sync.SessionPauses.kept(mine.pausedAccumMs, mine.pauses, theirAccum, theirPauses, mine.endedAt)
                if (!keepEnd && kept == null) return@runCatching
                val endNow = if (keepEnd) theirEnd else mine.endedAt
                val (total, all) = com.eumeter.app.domain.sync.SessionPauses.until(
                    endNow ?: Long.MAX_VALUE,
                    com.eumeter.app.domain.sync.SessionPauses.total(mine.pausedAccumMs, mine.pauses, theirAccum, theirPauses),
                    com.eumeter.app.domain.sync.SessionPauses.merged(mine.pauses, theirPauses),
                )
                roomDao.updateSessionRaw(
                    mine.copy(
                        endedAt = endNow,
                        pauseStartedAt = if (keepEnd) null else com.eumeter.app.domain.sync.SessionPauses.stillPaused(mine.pauseStartedAt, all),
                        pausedAccumMs = total,
                        pauses = all,
                        updatedAt = com.eumeter.app.domain.sync.SyncStamp.now(),
                        writerId = com.eumeter.app.domain.sync.SyncStamp.writerId,
                    ),
                )
                written++
            }.onFailure { skipped += com.eumeter.app.domain.sync.IngestSkips.say("roomSessions heard ${h.uid.take(8)}", it) }
        }
        return written
    }

    /** One held row, as the index needs it. */
    private class Held(val id: Long, val uid: String, val updatedAt: Long, val writerId: String?)

    private suspend fun applyAll(
        foreign: Map<String, List<JSONObject>>,
        scopeRoomUid: String?,
        /** Told how many rows the plan will insert or update, before any
         *  of them lands — the heavy-ingest gate (see invoke). */
        onPlanned: (Int) -> Unit = {},
    ): Result {
        // ── Local state, tombstones included ─────────────────────────────
        val pulses = pulseDao.getAllForBackup()
        val notes = noteDao.getAllForBackup()
        val hues = hueDao.getAllForBackup()
        val audios = audioDao.getAllForBackup()
        val metrics = metricDao.getAllForBackup()
        val entries = metricEntryDao.getAllForBackup()
        val surveys = surveyDao.getAllSurveys()
        val questions = surveyDao.getAllQuestions()
        val responses = surveyDao.getAllResponses()
        val answers = surveyDao.getAllAnswers()
        val versions = surveyDao.getAllVersions()
        val rooms = roomDao.getAllRoomsForBackup()
        val sessions = roomDao.getAllSessionsForBackup()
        val annotations = annotationDao.getAllForBackup()
        val goalHist = goalExprHistoryDao.getAllMetricHistoryForBackup()
        val tagRows = tagDao.getAllForBackup()
        val drawers = drawerDao.getAllForBackup()

        // The light index of what is held, with who wrote each version (an equal stamp goes to the greater
        // writer, MergeCore.newer). A function of its own: applyAll is at the JVM's limit for one method.
        fun localIndex(): Map<String, List<IngestPlanner.LocalRow>> {
            // What each row belongs to, by uid (IngestPlanner.PARENT_REFS order):
            // a row of another device that shares ours' legacy key but hangs
            // under a different parent is another row, not ours renamed.
            fun idx(rows: List<Held>, keys: List<String>, parents: List<List<String?>>? = null) =
                rows.mapIndexed { i, h ->
                    IngestPlanner.LocalRow(h.id, h.uid, h.updatedAt, keys[i], parents?.get(i).orEmpty(), h.writerId.orEmpty())
                }
            val surveyUidOf = surveys.associate { it.id to it.uid }
            val questionUidOf = questions.associate { it.id to it.uid }
            val responseUidOf = responses.associate { it.id to it.uid }
            val metricUidOf = metrics.associate { it.id to it.uid }
            val roomUidOf = rooms.associate { it.id to it.uid }

            return mapOf(
                "pulses" to idx(pulses.map { Held(it.id, it.uid, it.updatedAt, it.writerId) },
                    pulses.map { key(it.id, it.timestamp) }),
                "notes" to idx(notes.map { Held(it.id, it.uid, it.updatedAt, it.writerId) },
                    notes.map { key(it.id, it.timestamp) }),
                "hues" to idx(hues.map { Held(it.id, it.uid, it.updatedAt, it.writerId) },
                    hues.map { key(it.id, it.timestamp) }),
                "audioRecordings" to idx(audios.map { Held(it.id, it.uid, it.updatedAt, it.writerId) },
                    audios.map { key(it.id, it.timestamp) }),
                "metrics" to idx(metrics.map { Held(it.id, it.uid, it.updatedAt, it.writerId) },
                    metrics.map { key(it.id, it.createdAt) }),
                "metricEntries" to idx(entries.map { Held(it.id, it.uid, it.updatedAt, it.writerId) },
                    entries.map { key(it.id, it.metricId, it.timestamp) }, entries.map { listOf(metricUidOf[it.metricId]) }),
                "surveys" to idx(surveys.map { Held(it.id, it.uid, it.updatedAt, it.writerId) },
                    surveys.map { key(it.id, it.createdAt) }),
                "surveyQuestions" to idx(questions.map { Held(it.id, it.uid, it.updatedAt, it.writerId) },
                    questions.map { key(it.id, it.surveyId, it.prompt) }, questions.map { listOf(surveyUidOf[it.surveyId]) }),
                "surveyResponses" to idx(responses.map { Held(it.id, it.uid, it.updatedAt, it.writerId) },
                    responses.map { key(it.id, it.surveyId, it.completedAt) }, responses.map { listOf(surveyUidOf[it.surveyId]) }),
                "answers" to idx(answers.map { Held(it.id, it.uid, it.updatedAt, it.writerId) },
                    answers.map { key(it.id, it.responseId, it.questionId) },
                    answers.map { listOf(responseUidOf[it.responseId], questionUidOf[it.questionId]) }),
                "surveyVersions" to idx(versions.map { Held(it.id, it.uid, it.updatedAt, it.writerId) },
                    versions.map { key(it.id, it.surveyId, it.effectiveFrom) }, versions.map { listOf(surveyUidOf[it.surveyId]) }),
                "rooms" to idx(rooms.map { Held(it.id, it.uid, it.updatedAt, it.writerId) },
                    rooms.map { key(it.id, it.createdAt) }),
                "roomSessions" to idx(sessions.map { Held(it.id, it.uid, it.updatedAt, it.writerId) },
                    sessions.map { key(it.id, it.roomId, it.startedAt) }, sessions.map { listOf(roomUidOf[it.roomId]) }),
                "annotations" to idx(annotations.map { Held(it.id, it.uid, it.updatedAt, it.writerId) },
                    annotations.map { key(it.id, it.entryKind, it.entryId) }),
                "goalExprHistory" to idx(goalHist.map { Held(it.id, it.uid, it.updatedAt, it.writerId) },
                    goalHist.map { key(it.id, it.metricId, it.effectiveFrom) }, goalHist.map { listOf(metricUidOf[it.metricId]) }),
                "tags" to idx(tagRows.map { Held(it.id, it.uid, it.updatedAt, it.writerId) },
                    tagRows.map { key(it.id, it.name) }),
                "drawers" to idx(drawers.map { Held(it.id, it.uid, it.updatedAt, it.writerId) },
                    drawers.map { key(it.id, it.createdAt) }),
            )
        }
        val local = localIndex()

        val plan = IngestPlanner.plan(foreign, local)
        onPlanned(plan.tables.sumOf { it.inserts.size + it.updates.size })

        // uid → local id, per table, growing as inserts land.
        val uidId: Map<String, MutableMap<String, Long>> = local.mapValues { (_, rows) ->
            rows.filter { it.uid.isNotBlank() }.associate { it.uid to it.id }.toMutableMap()
        }

        var inserted = 0
        var updated = 0
        var adopted = 0
        val skipped = mutableListOf<String>()
        val newRoomIds = mutableListOf<Long>()
        val deletedRoomIds = mutableListOf<Long>()
        val restoredRoomIds = mutableListOf<Long>()
        val newDrawerIds = mutableListOf<Long>()
        val ingestedTagCsvs = mutableListOf<String?>()

        fun res(table: String, row: JSONObject, field: String): Long? =
            (row.opt(field) as? String)?.takeIf { it.isNotBlank() }?.let { uidId[table]?.get(it) }

        fun req(table: String, row: JSONObject, field: String, refTable: String): Long =
            res(refTable, row, field)
                ?: throw IllegalArgumentException("$table row: unresolved $field")

        /**
         * An OPTIONAL link that, when the row names one, must resolve. A
         * capture with no session or room is general and links to nothing;
         * a capture that NAMES a room whose row is not here yet is
         * deferred — thrown, skipped, retried next run — never inserted
         * with a null link. Inserted with null it became a general capture
         * for good (known rows only update on a newer stamp), and an
         * in-room-only capture then walked into the personal record.
         */
        fun optRef(refTable: String, row: JSONObject, field: String): Long? {
            val uid = (row.opt(field) as? String)?.takeIf { it.isNotBlank() } ?: return null
            return uidId[refTable]?.get(uid)
                ?: throw IllegalArgumentException("row: unresolved $field ($refTable)")
        }

        // Entity-by-id maps for history + device-local-field preservation.
        val pulseById = pulses.associateBy { it.id }
        val noteById = notes.associateBy { it.id }
        val hueById = hues.associateBy { it.id }
        val audioById = audios.associateBy { it.id }
        val metricById = metrics.associateBy { it.id }
        val entryById = entries.associateBy { it.id }
        val surveyById = surveys.associateBy { it.id }
        val questionById = questions.associateBy { it.id }
        val responseById = responses.associateBy { it.id }
        val answerById = answers.associateBy { it.id }
        val versionById = versions.associateBy { it.id }
        val roomById = rooms.associateBy { it.id }
        val sessionById = sessions.associateBy { it.id }
        val annotationById = annotations.associateBy { it.id }
        val goalById = goalHist.associateBy { it.id }
        val tagById = tagRows.associateBy { it.id }
        val drawerById = drawers.associateBy { it.id }

        // Metric names are UNIQUE PER RECORD (MetricNames, below).
        val names = MetricNames(
            // every room with a row: a deleted room's metrics keep its name scope (RoomSyncSupport.scopeRooms)
            metrics, RoomSyncSupport.scopeRooms(rooms), drawers.filter { it.deletedAt == null },
            panelDao.getAllPanelsSuspend(), panelDao.getAllPanelMetricsSuspend(), scopeRoomUid,
        )

        val annotationByTarget = annotations.associateBy { it.entryKind to it.entryId }.toMutableMap()

        fun minimalSnapshot(uid: String, updatedAtOld: Long): JSONObject = JSONObject()
            .put("uid", uid)
            .put("updatedAt", updatedAtOld)
            .put("note", "pre-LWW version; content retained in snapshot/journal history")

        for (tablePlan in plan.tables) {
            val t = tablePlan.table
            // ── adoptions: identity bookkeeping only, stamps untouched ────
            for (a in tablePlan.adoptions) {
                runCatching {
                    when (t) {
                        "pulses" -> pulseDao.updateRaw(pulseById.getValue(a.localId).copy(uid = a.uid))
                        "notes" -> noteDao.updateRaw(noteById.getValue(a.localId).copy(uid = a.uid))
                        "hues" -> hueDao.updateRaw(hueById.getValue(a.localId).copy(uid = a.uid))
                        "audioRecordings" -> audioDao.updateRaw(audioById.getValue(a.localId).copy(uid = a.uid))
                        "metrics" -> metricDao.updateRaw(metricById.getValue(a.localId).copy(uid = a.uid))
                        "metricEntries" -> metricEntryDao.updateRaw(entryById.getValue(a.localId).copy(uid = a.uid))
                        "surveys" -> surveyDao.updateSurveyRaw(surveyById.getValue(a.localId).copy(uid = a.uid))
                        "surveyQuestions" -> surveyDao.updateQuestionRaw(questionById.getValue(a.localId).copy(uid = a.uid))
                        "surveyResponses" -> surveyDao.updateResponseRaw(responseById.getValue(a.localId).copy(uid = a.uid))
                        "answers" -> surveyDao.updateAnswerRaw(answerById.getValue(a.localId).copy(uid = a.uid))
                        "surveyVersions" -> surveyDao.updateVersionRaw(versionById.getValue(a.localId).copy(uid = a.uid))
                        "rooms" -> roomDao.updateRoomRaw(roomById.getValue(a.localId).copy(uid = a.uid))
                        "roomSessions" -> roomDao.updateSessionRaw(sessionById.getValue(a.localId).copy(uid = a.uid))
                        "annotations" -> annotationDao.update(annotationById.getValue(a.localId).copy(uid = a.uid))
                        "goalExprHistory" -> goalExprHistoryDao.updateMetricHistoryRaw(goalById.getValue(a.localId).copy(uid = a.uid))
                        "tags" -> tagDao.updateFromSync(tagById.getValue(a.localId).copy(uid = a.uid))
                        "drawers" -> drawerDao.updateFromSync(drawerById.getValue(a.localId).copy(uid = a.uid))
                    }
                    uidId[t]?.put(a.uid, a.localId)
                    adopted++
                }.onFailure { skipped += com.eumeter.app.domain.sync.IngestSkips.say("$t adopt ${a.localId}", it) }
            }

            // ── inserts, then updates, references resolving as we go ──────
            for (ins in tablePlan.inserts) {
                runCatching {
                    val row = ins.row
                    val newId: Long? = when (t) {
                        "surveys" -> surveyDao.insertSurvey(SyncRowCodec.survey(row, ins.uid))
                        "tags" -> tagDao.insertRaw(SyncRowCodec.tag(row, ins.uid))
                        "drawers" -> drawerDao.insertRaw(SyncRowCodec.drawer(row, ins.uid))
                            .also { if (it > 0) newDrawerIds += it }
                        "surveyQuestions" -> surveyDao.insertQuestion(
                            SyncRowCodec.question(row, req(t, row, "surveyUid", "surveys"), ins.uid),
                        )
                        "metrics" -> {
                            val name = names.free(row.optString("name"), ownId = null)
                            names.claimInserted(name)
                            metricDao.insert(
                                SyncRowCodec.metric(row, res("surveys", row, "surveyUid"), name, ins.uid),
                            )
                        }
                        "rooms" -> {
                            val cfg = SyncRowCodec.rewriteEmbeddedId(
                                row.optString("config", "{}"), "startSurveyId",
                                res("surveys", row, "startSurveyUid"),
                            ) ?: "{}"
                            roomDao.insertRoom(SyncRowCodec.room(row, cfg, ins.uid))
                                .also { newRoomIds += it }
                        }
                        "roomSessions" -> {
                            val params = com.eumeter.app.domain.sync.SessionLink.withResponse(
                                if (row.has("paramsJson") && !row.isNull("paramsJson")) row.optString("paramsJson") else null,
                                res("surveyResponses", row, "startSurveyResponseUid"),
                                if (row.isNull("startSurveyResponseUid")) null else row.optString("startSurveyResponseUid"),
                            )
                            roomDao.insertSession(
                                SyncRowCodec.roomSession(row, req(t, row, "roomUid", "rooms"), params, ins.uid),
                            )
                        }
                        "surveyResponses" -> surveyDao.insertResponse(
                            SyncRowCodec.surveyResponse(
                                row, req(t, row, "surveyUid", "surveys"),
                                res("metrics", row, "metricUid"), ins.uid,
                            ),
                        )
                        "answers" -> surveyDao.insertAnswer(
                            SyncRowCodec.answer(
                                row,
                                req(t, row, "responseUid", "surveyResponses"),
                                req(t, row, "questionUid", "surveyQuestions"),
                                ins.uid,
                            ),
                        )
                        "surveyVersions" -> surveyDao.insertVersion(
                            SyncRowCodec.surveyVersion(row, req(t, row, "surveyUid", "surveys"), ins.uid),
                        )
                        "pulses" -> pulseDao.insert(
                            SyncRowCodec.pulse(row, optRef("roomSessions", row, "sessionUid"), optRef("rooms", row, "roomUid"), ins.uid),
                        )
                        "notes" -> noteDao.insert(
                            SyncRowCodec.note(row, optRef("roomSessions", row, "sessionUid"), optRef("rooms", row, "roomUid"), ins.uid),
                        )
                        "hues" -> hueDao.insert(
                            SyncRowCodec.hue(row, optRef("roomSessions", row, "sessionUid"), optRef("rooms", row, "roomUid"), ins.uid),
                        )
                        "audioRecordings" -> audioDao.insert(
                            SyncRowCodec.audio(row, optRef("roomSessions", row, "sessionUid"), optRef("rooms", row, "roomUid"), ins.uid),
                        )
                        "metricEntries" -> metricEntryDao.insert(
                            SyncRowCodec.metricEntry(
                                row, req(t, row, "metricUid", "metrics"),
                                optRef("roomSessions", row, "sessionUid"), ins.uid,
                            ),
                        )
                        "goalExprHistory" -> {
                            goalExprHistoryDao.insertMetricHistory(
                                SyncRowCodec.goalExprHistory(row, req(t, row, "metricUid", "metrics"), ins.uid),
                            )
                            null
                        }
                        "annotations" -> {
                            val kind = row.optString("entryKind")
                            val refTable = ANNOTATION_REF_TABLE[kind]
                                ?: throw IllegalArgumentException("annotations row: unknown entryKind $kind")
                            val entryId = req(t, row, "entryUid", refTable)
                            val clash = annotationByTarget[kind to entryId]
                            if (clash != null && clash.uid != ins.uid) {
                                // One annotation per entry: both devices
                                // annotated the same observation. LWW between
                                // them under the smaller uid.
                                val adoptedUid = minOf(ins.uid, clash.uid)
                                val foreignStamp = (row.opt("updatedAt") as? Number)?.toLong() ?: 0L
                                if (foreignStamp > clash.updatedAt) {
                                    syncDao.recordHistory(
                                        historyRowFor(clash.uid, "annotations", clash.toHistoryJson(), reason = "lww-loss"),
                                    )
                                    annotationDao.update(
                                        SyncRowCodec.annotation(row, entryId, adoptedUid).copy(id = clash.id),
                                    )
                                    updated++
                                } else if (adoptedUid != clash.uid) {
                                    annotationDao.update(clash.copy(uid = adoptedUid))
                                    adopted++
                                }
                                uidId[t]?.put(adoptedUid, clash.id)
                                null
                            } else {
                                annotationDao.insert(SyncRowCodec.annotation(row, entryId, ins.uid))
                            }
                        }
                        else -> null
                    }
                    if (newId != null) {
                        uidId[t]?.put(ins.uid, newId)
                        inserted++
                        ingestedTagCsvs += (row.opt("tags") as? String)
                    }
                }.onFailure { skipped += com.eumeter.app.domain.sync.IngestSkips.say("$t insert ${ins.uid.take(8)}", it) }
            }

            for (u in tablePlan.updates) {
                runCatching {
                    val row = u.row
                    when (t) {
                        "pulses" -> {
                            val old = pulseById.getValue(u.localId)
                            syncDao.recordHistory(historyRowFor(old.uid, t, old.toHistoryJson(), "lww-loss"))
                            pulseDao.updateRaw(
                                SyncRowCodec.pulse(row, optRef("roomSessions", row, "sessionUid"), optRef("rooms", row, "roomUid"), u.uid)
                                    .copy(id = u.localId),
                            )
                        }
                        "notes" -> {
                            val old = noteById.getValue(u.localId)
                            syncDao.recordHistory(historyRowFor(old.uid, t, old.toHistoryJson(), "lww-loss"))
                            noteDao.updateRaw(
                                SyncRowCodec.note(row, optRef("roomSessions", row, "sessionUid"), optRef("rooms", row, "roomUid"), u.uid)
                                    .copy(id = u.localId),
                            )
                        }
                        "hues" -> {
                            val old = hueById.getValue(u.localId)
                            syncDao.recordHistory(historyRowFor(old.uid, t, old.toHistoryJson(), "lww-loss"))
                            hueDao.updateRaw(
                                SyncRowCodec.hue(row, optRef("roomSessions", row, "sessionUid"), optRef("rooms", row, "roomUid"), u.uid)
                                    .copy(id = u.localId),
                            )
                        }
                        "audioRecordings" -> {
                            val old = audioById.getValue(u.localId)
                            syncDao.recordHistory(historyRowFor(old.uid, t, old.toHistoryJson(), "lww-loss"))
                            audioDao.updateRaw(
                                SyncRowCodec.audio(row, optRef("roomSessions", row, "sessionUid"), optRef("rooms", row, "roomUid"), u.uid)
                                    // filePath is device-local: keep ours.
                                    .copy(id = u.localId, filePath = old.filePath),
                            )
                        }
                        "metrics" -> {
                            val old = metricById.getValue(u.localId)
                            syncDao.recordHistory(historyRowFor(old.uid, t, old.toHistoryJson(), "lww-loss"))
                            val name = names.free(row.optString("name"), ownId = u.localId)
                            names.claimUpdated(u.localId, name)
                            metricDao.updateRaw(
                                SyncRowCodec.metric(row, res("surveys", row, "surveyUid"), name, u.uid)
                                    .copy(id = u.localId),
                            )
                        }
                        "metricEntries" -> {
                            val old = entryById.getValue(u.localId)
                            syncDao.recordHistory(historyRowFor(old.uid, t, old.toHistoryJson(), "lww-loss"))
                            metricEntryDao.updateRaw(
                                SyncRowCodec.metricEntry(
                                    row, req(t, row, "metricUid", "metrics"),
                                    optRef("roomSessions", row, "sessionUid"), u.uid,
                                ).copy(id = u.localId),
                            )
                        }
                        "surveys" -> surveyDao.updateSurveyRaw(
                            SyncRowCodec.survey(row, u.uid).copy(id = u.localId),
                        )
                        "tags" -> tagDao.updateFromSync(
                            SyncRowCodec.tag(row, u.uid).copy(id = u.localId),
                        )
                        "drawers" -> {
                            val old = drawerById.getValue(u.localId)
                            syncDao.recordHistory(historyRowFor(old.uid, t, old.toHistoryJson(), "lww-loss"))
                            drawerDao.updateFromSync(SyncRowCodec.drawer(row, u.uid).copy(id = u.localId))
                        }
                        "surveyQuestions" -> surveyDao.updateQuestionRaw(
                            SyncRowCodec.question(row, req(t, row, "surveyUid", "surveys"), u.uid)
                                .copy(id = u.localId),
                        )
                        "surveyResponses" -> {
                            val old = responseById.getValue(u.localId)
                            syncDao.recordHistory(historyRowFor(old.uid, t, minimalSnapshot(old.uid, old.updatedAt), "lww-loss"))
                            surveyDao.updateResponseRaw(
                                SyncRowCodec.surveyResponse(
                                    row, req(t, row, "surveyUid", "surveys"),
                                    res("metrics", row, "metricUid"), u.uid,
                                ).copy(id = u.localId),
                            )
                        }
                        "answers" -> surveyDao.updateAnswerRaw(
                            SyncRowCodec.answer(
                                row,
                                req(t, row, "responseUid", "surveyResponses"),
                                req(t, row, "questionUid", "surveyQuestions"),
                                u.uid,
                            ).copy(id = u.localId),
                        )
                        "surveyVersions" -> surveyDao.updateVersionRaw(
                            SyncRowCodec.surveyVersion(row, req(t, row, "surveyUid", "surveys"), u.uid)
                                .copy(id = u.localId),
                        )
                        "rooms" -> {
                            val old = roomById.getValue(u.localId)
                            syncDao.recordHistory(historyRowFor(old.uid, t, old.toHistoryJson(), "lww-loss"))
                            val cfg = SyncRowCodec.rewriteEmbeddedId(
                                row.optString("config", "{}"), "startSurveyId",
                                res("surveys", row, "startSurveyUid"),
                            ) ?: "{}"
                            val arrived = SyncRowCodec.room(row, cfg, u.uid).copy(id = u.localId)
                            roomDao.updateRoomRaw(arrived)
                            // Deleted or restored on another of the person's devices: the caller follows (LeaveRoomUseCase.followArrived).
                            if (old.deletedAt == null && arrived.deletedAt != null) deletedRoomIds += u.localId
                            if (old.deletedAt != null && arrived.deletedAt == null) restoredRoomIds += u.localId
                        }
                        "roomSessions" -> {
                            val params = com.eumeter.app.domain.sync.SessionLink.withResponse(
                                if (row.has("paramsJson") && !row.isNull("paramsJson")) row.optString("paramsJson") else null,
                                res("surveyResponses", row, "startSurveyResponseUid"),
                                if (row.isNull("startSurveyResponseUid")) null else row.optString("startSurveyResponseUid"),
                            )
                            val incoming = SyncRowCodec.roomSession(row, req(t, row, "roomUid", "rooms"), params, u.uid)
                                .copy(id = u.localId)
                            writeSessionKeeping(incoming, sessionById[u.localId])
                        }
                        "annotations" -> {
                            val old = annotationById.getValue(u.localId)
                            syncDao.recordHistory(historyRowFor(old.uid, t, old.toHistoryJson(), "lww-loss"))
                            annotationDao.update(
                                SyncRowCodec.annotation(row, old.entryId, u.uid).copy(id = u.localId),
                            )
                        }
                        "goalExprHistory" -> goalExprHistoryDao.updateMetricHistoryRaw(
                            SyncRowCodec.goalExprHistory(row, req(t, row, "metricUid", "metrics"), u.uid)
                                .copy(id = u.localId),
                        )
                    }
                    uidId[t]?.put(u.uid, u.localId)
                    updated++
                    ingestedTagCsvs += (u.row.opt("tags") as? String)
                }.onFailure { skipped += com.eumeter.app.domain.sync.IngestSkips.say("$t update ${u.uid.take(8)}", it) }
            }

            if (t == "roomSessions") updated += hearSessions(tablePlan.heard, sessionById, skipped)
        }

        // ── Tag registry: names arriving on ingested rows become real tags ──
        //
        // A convenience for tags typed freehand on another device, NOT the
        // transport: the `tags` table above is that, and it carries renames
        // and deletions properly.
        //
        // getAllForBackup, not observeAll: the latter hides tombstoned rows,
        // so a tag the user DELETED was re-created here the moment any row
        // still carried its name — which is every row that ever had it. The
        // deletion then appeared to undo itself on the next sync. A name
        // this device has already made a decision about is left alone.
        runCatching {
            val decided = tagDao.getAllForBackup().map { it.name.lowercase() }.toMutableSet()
            ingestedTagCsvs.filterNotNull()
                .flatMap { com.eumeter.ui.model.parseTags(it) }
                .forEach { name ->
                    if (decided.add(name.lowercase())) tagDao.insert(TagEntity(name = name))
                }
        }

        return Result(inserted, updated, adopted, skipped, newRoomIds, plan.maxForeignStamp, newDrawerIds, deletedRoomIds, restoredRoomIds)
    }

    companion object {
        private val ANNOTATION_REF_TABLE = mapOf(
            "PULSE" to "pulses",
            "HUE" to "hues",
            "NOTE" to "notes",
            "AUDIO" to "audioRecordings",
            "METRIC_ENTRY" to "metricEntries",
            "SURVEY_RESPONSE" to "surveyResponses",
            "ROOM_SESSION" to "roomSessions",
        )

        /** Rows one ingest will actually INSERT OR UPDATE past which the
         *  app is not usable until it finishes — see [IngestBusy]. An
         *  ordinary sync is far below it; the size of the record itself
         *  never counts (a read-back of unchanged rows applies nothing). */
        const val HEAVY_INGEST_ROWS = 400
    }
}
