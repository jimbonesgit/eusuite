package com.eumeter.app.domain.usecase

import com.eumeter.app.data.local.dao.PanelDao
import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.ui.ActiveRoomStore
import javax.inject.Inject

/**
 * A session link RESOLVED BY THE CALLER at interaction time — null id
 * means "general recording", pinned. Exists because resolving from live
 * state at EXECUTION time is wrong for deferred writes: a note's autosave
 * lands on its own lane moments after leaving the room, by which point
 * ActiveRoomStore is already cleared (or pointing at a different room) and
 * the save detached from the sitting it was written in — worst case, the
 * note projected into the main record instead of the room's folder.
 */
data class ResolvedSession(val sessionId: Long?)

class LogMetricEntryUseCase @Inject constructor(
    private val metricRepository: MetricRepository,
    private val activeRoomStore: ActiveRoomStore,
    private val roomDao: RoomDao,
    private val panelDao: PanelDao,
    /** The person's own session in a room — never another person's (view only). */
    private val mySessions: com.eumeter.app.family.MySessions,
) {

    /** The session a version of note [metricId] belongs to RIGHT NOW — for
     *  callers whose writes execute later (the note editor resolves this
     *  once at open and pins every save of that sitting to it). Opened from
     *  outside its room, or after the session ended, the note is still that
     *  session's (core-sync SessionLink.ofEdit). */
    suspend fun resolveSessionNow(metricId: Long): ResolvedSession {
        val running = activeRoomStore.activeRoomId.value
            ?.takeIf { rid -> metricBelongsToRoom(metricId, rid) }
            ?.let { mySessions.active(it)?.id }
        return sessionOf(running, if (running != null) null else metricRepository.getLatestEntry(metricId)?.takeIf { !it.isReset }?.sessionId)
    }

    /** An old version brought back onto an empty note ([restored]: the session it was written in): still that session's,
     *  unless one runs here ([now]). The note is empty because that session ended and the room cleared. */
    suspend fun afterRestore(now: ResolvedSession, restored: Long?): ResolvedSession = sessionOf(now.sessionId, restored)

    private suspend fun sessionOf(running: Long?, editedId: Long?): ResolvedSession {
        val edited = if (running != null) null else editedId?.let { roomDao.getSessionById(it) }?.takeIf { it.deletedAt == null }
        val clears = edited?.let { s ->
            runCatching { org.json.JSONObject(roomDao.getRoomById(s.roomId)?.config ?: "{}").optBoolean("sessionCleanSlate", true) }.getOrDefault(true)
        } ?: false
        return ResolvedSession(com.eumeter.app.domain.sync.SessionLink.ofEdit(running, edited?.id, edited?.endedAt != null, clears))
    }

    /** A past version opened in an editor: where its saves go. */
    fun pastVersion(entryId: Long) = SavePastVersion(entryId, metricRepository) { roomDao.getSessionById(it)?.endedAt }

    /** [entry] as the person corrected it, in the log or a data page: a note's text by the same rule, the rest in its row. */
    suspend fun edited(entry: MetricEntry) {
        val was = metricRepository.getEntryById(entry.id) ?: return
        val noteLike = was.sessionId != null && was.valueText != entry.valueText && metricRepository.getMetricById(entry.metricId)?.inputType?.isNoteLike == true
        if (noteLike) pastVersion(entry.id).save(entry.valueText.orEmpty(), entry.note, entry.tags) else metricRepository.updateEntry(entry)
    }

    /** Which of [sessions] have ended. */
    suspend fun ended(sessions: Collection<Long>): Set<Long> = sessions.filter { roomDao.getSessionById(it)?.endedAt != null }.toSet()

    // Note on SURVEY metrics: completing a survey logs a binary companion entry
    // (valueBool = true, "survey entered") through here. These entries power
    // goals/colours/resets like any metric but are hidden from the log timeline —
    // the SurveyResponse row represents the sitting there.
    suspend operator fun invoke(
        metricId: Long,
        valueNumeric: Double? = null,
        valueInt: Long? = null,
        valueBool: Boolean? = null,
        valueText: String? = null,
        note: String? = null,
        /** Past timestamp for backfilled entries; null = now. */
        timestamp: Long? = null,
        /** True when entered after the fact (Log → add past entry). */
        isBackfill: Boolean = false,
        /** Comma-separated tags to store on the entry (standing notes ride
         *  their current period's tags onto every version row). */
        tags: String? = null,
        /** Standing notes: pin the new version row's uid so the editor can
         *  chain ancestry across its own saves. */
        uid: String? = null,
        /** Standing notes: uids of the version(s) this save was based on. */
        basedOnUids: String? = null,
        /** Caller-resolved session link (see [ResolvedSession]); null =
         *  resolve from live state here, as always. */
        resolvedSession: ResolvedSession? = null,
    ): Long {
        // Session link: anything recorded live while a room with an active
        // session is being viewed BELONGS to that session — an explicit id,
        // never a time-window join. Backfills are deliberately exempt: they
        // describe the past, not this sitting. SUPER-ROOM panels are exempt
        // too: they are windows OUT of the room — their metric is general, so
        // recording through them is general recording, never session data.
        val sessionId = when {
            isBackfill -> null
            resolvedSession != null -> resolvedSession.sessionId
            else -> activeRoomStore.activeRoomId.value
                ?.takeIf { rid -> metricBelongsToRoom(metricId, rid) }
                ?.let { mySessions.active(it)?.id }
        }
        val entry = MetricEntry(
            metricId = metricId,
            timestamp = timestamp ?: System.currentTimeMillis(),
            valueNumeric = valueNumeric,
            valueInt = valueInt,
            valueBool = valueBool,
            valueText = valueText,
            note = note,
            isBackfill = isBackfill,
            sessionId = sessionId,
            tags = tags,
            uid = uid,
            basedOnUids = basedOnUids,
        )
        val id = metricRepository.insertEntry(entry)
        mySessions.recorded(sessionId)
        // "When something is recorded" (routines, R3): told once the row is in. Never waits, never throws.
        com.eumeter.app.data.routine.RoutineEvents.tell(
            com.eumeter.app.data.routine.RoutineEvents.Event.Recorded(metricId, id, uid, entry.timestamp, isBackfill),
        )
        return id
    }

    /** True when [metricId] sits on any panel of [roomId] that is not a
     *  super-room window (resolved through compound parents). */
    private suspend fun metricBelongsToRoom(metricId: Long, roomId: Long): Boolean {
        val byId  = panelDao.getAllPanelsSuspend().associateBy { it.id }
        val links = panelDao.getAllPanelMetricsSuspend()
        fun roomOf(panelId: Long): Long? {
            var next = byId[panelId]
            var hops = 0
            while (true) {
                val cur = next ?: return null
                if (hops++ >= 12) return null
                val superWindow = runCatching {
                    org.json.JSONObject(cur.displayConfig).optBoolean("superRoom")
                }.getOrDefault(false)
                if (superWindow) return null
                cur.roomId?.let { return it }
                next = cur.parentPanelId?.let { byId[it] }
            }
        }
        return links.any { it.metricId == metricId && roomOf(it.panelId) == roomId }
    }
}
