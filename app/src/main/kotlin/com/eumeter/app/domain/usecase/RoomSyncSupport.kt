package com.eumeter.app.domain.usecase

import com.eumeter.app.data.local.entity.AnnotationEntity
import com.eumeter.app.data.local.entity.AnswerEntity
import com.eumeter.app.data.local.entity.AudioEntity
import com.eumeter.app.data.local.entity.DrawerEntity
import com.eumeter.app.data.local.entity.HueEntity
import com.eumeter.app.data.local.entity.MetricEntity
import com.eumeter.app.data.local.entity.MetricEntryEntity
import com.eumeter.app.data.local.entity.MetricGoalExprHistoryEntity
import com.eumeter.app.data.local.entity.NoteEntity
import com.eumeter.app.data.local.entity.PanelEntity
import com.eumeter.app.data.local.entity.PanelMetricEntity
import com.eumeter.app.data.local.entity.PulseEntity
import com.eumeter.app.data.local.entity.QuestionEntity
import com.eumeter.app.data.local.entity.RoomEntity
import com.eumeter.app.data.local.entity.RoomSessionEntity
import com.eumeter.app.data.local.entity.SurveyEntity
import com.eumeter.app.data.local.entity.SurveyResponseEntity
import com.eumeter.app.data.local.entity.SurveyVersionEntity
import org.json.JSONArray
import org.json.JSONObject

/**
 * Room derivations shared between the backup export and the shared-room sync
 * path (SYNC_ENGINE_SPEC.md §10) — extracted so the two can never disagree
 * about what a room owns or what its folder is called.
 */
object RoomSyncSupport {

    /**
     * ROOM OWNERSHIP: a metric is room-owned when any panel placement
     * (through compound parents) resolves to a room — several rooms → lowest
     * room id wins, deterministically. Super-room panels are windows OUT of
     * the room: the panel renders inside but the metric stays general. A
     * room's start-survey metric is owned by the room like anything placed
     * inside it. Returns metricId → roomId.
     */
    fun roomOwned(
        panels: List<PanelEntity>,
        panelMetrics: List<PanelMetricEntity>,
        metrics: List<MetricEntity>,
        liveRooms: Collection<RoomEntity>,
        drawers: Collection<DrawerEntity> = emptyList(),
    ): Map<Long, Long> {
        // FILED NOTES: the drawer decides (FILING_CABINET_SPEC.md §3). A
        // note's record is its drawer's record — its cabinet's room, or
        // home — and no panel placement can override that; every panel of
        // it elsewhere is a window. Decided first, so the placement walk
        // below never gets a say for these metrics.
        val roomIdByUid = liveRooms.associate { it.uid to it.id }
        val filed: Map<Long, Long?> = metrics.mapNotNull { m ->
            val d = com.eumeter.app.domain.model.Filing.drawerUidOf(m.config) ?: return@mapNotNull null
            val cabinet = cabinetOf(d, drawers) ?: return@mapNotNull null
            m.id to cabinet.roomUid?.let { roomIdByUid[it] }
        }.toMap()
        val panelById = panels.associateBy { it.id }
        fun roomOfPanel(panelId: Long): Long? {
            var next = panelById[panelId]
            var hops = 0
            while (true) {
                val cur = next ?: return null
                if (hops++ >= 12) return null
                val superWindow = runCatching {
                    JSONObject(cur.displayConfig).optBoolean("superRoom")
                }.getOrDefault(false)
                if (superWindow) return null
                cur.roomId?.let { return it }
                next = cur.parentPanelId?.let { panelById[it] }
            }
        }
        val startSurveyRoom: Map<Long, Long> = liveRooms.mapNotNull { r ->
            runCatching { JSONObject(r.config).optLong("startSurveyId", -1L) }.getOrDefault(-1L)
                .takeIf { it > 0 }?.let { it to r.id }
        }.toMap()
        val placed = panelMetrics
            .filter { it.metricId !in filed }
            .mapNotNull { pm -> roomOfPanel(pm.panelId)?.let { pm.metricId to it } }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, rids) -> rids.min() } +
            metrics.filter { it.id !in filed }.mapNotNull { m ->
                m.surveyId?.let { sid -> startSurveyRoom[sid]?.let { m.id to it } }
            }
        val filedInRooms = filed.mapNotNull { (id, rid) -> rid?.let { id to it } }.toMap()
        return placed + filedInRooms
    }

    /** The cabinet (parentless drawer) a drawer chains up to, or null if broken. */
    fun cabinetOf(drawerUid: String, drawers: Collection<DrawerEntity>): DrawerEntity? {
        val byUid = drawers.associateBy { it.uid }
        var cur = byUid[drawerUid] ?: return null
        var hops = 0
        while (cur.parentUid != null) {
            if (hops++ >= 32) return null
            cur = byUid[cur.parentUid] ?: return null
        }
        return cur
    }

    /** Drawer chain from the cabinet down to [drawerUid], inclusive; empty if broken. */
    fun drawerPath(drawerUid: String, drawers: Collection<DrawerEntity>): List<DrawerEntity> {
        val byUid = drawers.associateBy { it.uid }
        val out = ArrayDeque<DrawerEntity>()
        var cur = byUid[drawerUid] ?: return emptyList()
        var hops = 0
        while (true) {
            out.addFirst(cur)
            val p = cur.parentUid ?: return out.toList()
            if (hops++ >= 32) return emptyList()
            cur = byUid[p] ?: return emptyList()
        }
    }

    /**
     * Sanitised, collision-suffixed folder SEGMENT per live room
     * (roomId → segment). Collisions are scoped PER PARENT: two rooms may
     * share a name if they live in different parents, because their folders
     * are then in different directories and cannot collide. Only siblings
     * need the disambiguating suffix.
     */
    fun roomDirNames(liveRooms: Collection<RoomEntity>): Map<Long, String> {
        val sanitised = liveRooms.associate { r ->
            r.id to r.name
                .replace(Regex("[\\\\/:*?\"<>|]"), " ")
                .replace(Regex("\\s+"), " ").trim()
                .ifBlank { "room-${r.id}" }
        }
        val siblingCounts: Map<String?, Map<String, Int>> = liveRooms
            .groupBy { it.parentRoomUid }
            .mapValues { (_, sibs) ->
                sibs.mapNotNull { sanitised[it.id] }
                    .groupingBy { it.lowercase() }.eachCount()
            }
        return sanitised.mapValues { (id, base) ->
            val parent = liveRooms.firstOrNull { it.id == id }?.parentRoomUid
            val n = siblingCounts[parent]?.get(base.lowercase()) ?: 0
            if (n > 1) "$base-$id" else base
        }
    }

    /** Guard for any walk up a parent chain: corrupted or hostile data must
     *  degrade to "treat as top-level", never spin or overflow. */
    const val MAX_ROOM_DEPTH = 8

    /**
     * The folder path segments for a room, outermost first — the physical
     * shape of containment. A top-level room is `[A]`; a room inside A is
     * `[A, B]`, written on disk as `rooms/A/rooms/B` (every level nests
     * under its parent's own `rooms/` subfolder, so a room folder looks
     * exactly the same whether it is top-level or nested).
     *
     * A chain longer than [MAX_ROOM_DEPTH], or one that loops, is treated as
     * top-level rather than followed — a corrupted parent pointer must not
     * be able to hang a backup run.
     */
    fun roomDirPath(
        roomId: Long,
        liveRooms: Collection<RoomEntity>,
        dirNames: Map<Long, String> = roomDirNames(liveRooms),
    ): List<String> {
        val byUid = liveRooms.associateBy { it.uid }
        var cur = liveRooms.firstOrNull { it.id == roomId } ?: return emptyList()
        val chain = ArrayDeque<String>()
        val seen = mutableSetOf<String>()
        var hops = 0
        while (true) {
            val seg = dirNames[cur.id] ?: return chain.toList()
            chain.addFirst(seg)
            val parentUid = cur.parentRoomUid?.takeIf { it.isNotBlank() } ?: return chain.toList()
            // A cycle or an over-deep chain: keep what we have, stop walking.
            if (!seen.add(cur.uid) || ++hops >= MAX_ROOM_DEPTH) return chain.toList()
            cur = byUid[parentUid] ?: return chain.toList()
        }
    }

    /**
     * Merges writers-registry rows found in record copies into the stored
     * knownWriters JSON. Values are {"name","userUid","userName","updatedAt"};
     * legacy bare-string values upgrade in place. Always a MERGE, never a
     * replace — writers harvested from a room folder (other people) must
     * survive the next main-folder harvest (this person's devices), and vice
     * versa. Returns the new JSON, or null when nothing changed.
     */
    fun mergeWritersRegistry(
        existingJson: String,
        sources: List<JSONObject>,
        /** Own userUid when harvesting a ROOM folder: this person's rows are
         *  skipped there, because a room may carry a per-room pseudonym —
         *  identity is authored at home (main folder), never learned back
         *  from a room. */
        skipUserUid: String? = null,
    ): String? {
        val out = JSONObject()
        runCatching { JSONObject(existingJson) }.getOrDefault(JSONObject()).let { existing ->
            existing.keys().forEach { k ->
                when (val v = existing.opt(k)) {
                    is JSONObject -> out.put(k, v)
                    is String -> out.put(k, JSONObject().put("name", v).put("updatedAt", 0L))
                    else -> {}
                }
            }
        }
        var changed = false
        for (src in sources) {
            val arr = src.optJSONArray("writers") ?: continue
            for (i in 0 until arr.length()) {
                val row = arr.optJSONObject(i) ?: continue
                val id = (row.opt("writerId") as? String)?.takeIf { it.isNotBlank() } ?: continue
                if (skipUserUid != null && row.optString("userUid") == skipUserUid) continue
                val stamp = com.eumeter.app.domain.sync.MergeCore.stampOf(row)
                val candidate = JSONObject().put("updatedAt", stamp)
                (row.opt("name") as? String)?.takeIf { it.isNotBlank() }?.let { candidate.put("name", it) }
                (row.opt("userUid") as? String)?.takeIf { it.isNotBlank() }?.let { candidate.put("userUid", it) }
                (row.opt("userName") as? String)?.takeIf { it.isNotBlank() }?.let { candidate.put("userName", it) }
                val cur = out.optJSONObject(id)
                val differs = cur == null || listOf("name", "userUid", "userName").any {
                    cur.optString(it) != candidate.optString(it)
                }
                val newer = cur == null || stamp > cur.optLong("updatedAt", 0L) ||
                    (stamp == cur.optLong("updatedAt", 0L) && differs)
                if (newer && differs) {
                    out.put(id, candidate)
                    changed = true
                }
            }
        }
        return if (changed) out.toString() else null
    }

    /** Attribution line for a writer: "userName · deviceName" when both are
     *  known and distinct; whichever exists otherwise. Tolerates the legacy
     *  bare-string registry format. */
    fun writerDisplay(known: JSONObject, writerId: String): String? =
        when (val v = known.opt(writerId)) {
            is String -> v.takeIf { it.isNotBlank() }
            is JSONObject -> {
                val device = v.optString("name").takeIf { it.isNotBlank() }
                val user = v.optString("userName").takeIf { it.isNotBlank() }
                when {
                    user != null && device != null && user != device -> "$user · $device"
                    user != null -> user
                    else -> device
                }
            }
            else -> null
        }

    /** Everything [scopeSkeleton] needs, queried once by the caller. */
    data class LocalEntities(
        val pulses: List<PulseEntity>,
        val notes: List<NoteEntity>,
        val hues: List<HueEntity>,
        val audios: List<AudioEntity>,
        val metrics: List<MetricEntity>,
        val entries: List<MetricEntryEntity>,
        val rooms: List<RoomEntity>,
        val sessions: List<RoomSessionEntity>,
        val surveys: List<SurveyEntity>,
        val questions: List<QuestionEntity>,
        val responses: List<SurveyResponseEntity>,
        val answers: List<AnswerEntity>,
        val versions: List<SurveyVersionEntity>,
        val annotations: List<AnnotationEntity>,
        val goalHist: List<MetricGoalExprHistoryEntity>,
        val drawers: List<DrawerEntity> = emptyList(),
    )

    /**
     * A SKELETON main-format record — uid + reference uids only, no content —
     * built from the live database so `RoomScope.filterRecord` can compute a
     * room's in-scope uid sets with the exact same closure the export uses.
     * Tombstoned rows are included: a tombstoned in-room row is still in-room.
     */
    fun scopeSkeleton(e: LocalEntities): JSONObject {
        val roomUidOf = e.rooms.associate { it.id to it.uid }
        val sessionUidOf = e.sessions.associate { it.id to it.uid }
        val metricUidOf = e.metrics.associate { it.id to it.uid }
        val surveyUidOf = e.surveys.associate { it.id to it.uid }
        val responseUidOf = e.responses.associate { it.id to it.uid }
        val pulseUidOf = e.pulses.associate { it.id to it.uid }
        val hueUidOf = e.hues.associate { it.id to it.uid }
        val noteUidOf = e.notes.associate { it.id to it.uid }
        val audioUidOf = e.audios.associate { it.id to it.uid }
        val entryUidOf = e.entries.associate { it.id to it.uid }
        fun annotatedUidOf(kind: String, id: Long): String? = when (kind) {
            "PULSE" -> pulseUidOf[id]
            "HUE" -> hueUidOf[id]
            "NOTE" -> noteUidOf[id]
            "AUDIO" -> audioUidOf[id]
            "METRIC_ENTRY" -> entryUidOf[id]
            "SURVEY_RESPONSE" -> responseUidOf[id]
            "ROOM_SESSION" -> sessionUidOf[id]
            else -> null
        }
        fun row(uid: String?, vararg refs: Pair<String, String?>) = JSONObject().apply {
            put("uid", uid ?: JSONObject.NULL)
            refs.forEach { (k, v) -> put(k, v ?: JSONObject.NULL) }
        }
        fun arr(rows: List<JSONObject>) = JSONArray().also { a -> rows.forEach { a.put(it) } }
        return JSONObject().apply {
            put("rooms", arr(e.rooms.map { r ->
                val startSurveyId = runCatching {
                    JSONObject(r.config).optLong("startSurveyId", -1L)
                }.getOrDefault(-1L)
                row(r.uid, "startSurveyUid" to startSurveyId.takeIf { it > 0 }?.let { surveyUidOf[it] })
            }))
            put("roomSessions", arr(e.sessions.map { s ->
                val startResponseId = s.paramsJson?.let { pj ->
                    runCatching { JSONObject(pj).optLong("startSurveyResponseId", -1L) }
                        .getOrDefault(-1L)
                } ?: -1L
                row(
                    s.uid, "roomUid" to roomUidOf[s.roomId],
                    "startSurveyResponseUid" to startResponseId.takeIf { it > 0 }?.let { responseUidOf[it] },
                )
            }))
            put("metrics", arr(e.metrics.map { m ->
                row(
                    m.uid, "surveyUid" to m.surveyId?.let { surveyUidOf[it] },
                    "drawerUid" to com.eumeter.app.domain.model.Filing.drawerUidOf(m.config),
                )
            }))
            put("drawers", arr(e.drawers.map { d ->
                row(d.uid, "parentUid" to d.parentUid, "roomUid" to d.roomUid)
            }))
            put("metricEntries", arr(e.entries.map { en ->
                row(
                    en.uid, "metricUid" to metricUidOf[en.metricId],
                    "sessionUid" to en.sessionId?.let { sessionUidOf[it] },
                )
            }))
            put("pulses", arr(e.pulses.map {
                row(it.uid, "roomUid" to it.roomId?.let { r -> roomUidOf[r] },
                    "sessionUid" to it.sessionId?.let { s -> sessionUidOf[s] })
            }))
            put("notes", arr(e.notes.map {
                row(it.uid, "roomUid" to it.roomId?.let { r -> roomUidOf[r] },
                    "sessionUid" to it.sessionId?.let { s -> sessionUidOf[s] })
            }))
            put("hues", arr(e.hues.map {
                row(it.uid, "roomUid" to it.roomId?.let { r -> roomUidOf[r] },
                    "sessionUid" to it.sessionId?.let { s -> sessionUidOf[s] })
            }))
            put("audioRecordings", arr(e.audios.map {
                row(it.uid, "roomUid" to it.roomId?.let { r -> roomUidOf[r] },
                    "sessionUid" to it.sessionId?.let { s -> sessionUidOf[s] })
            }))
            put("goalExprHistory", arr(e.goalHist.map {
                row(it.uid, "metricUid" to metricUidOf[it.metricId])
            }))
            put("surveys", arr(e.surveys.map { row(it.uid) }))
            put("surveyQuestions", arr(e.questions.map {
                row(it.uid, "surveyUid" to surveyUidOf[it.surveyId])
            }))
            put("surveyVersions", arr(e.versions.map {
                row(it.uid, "surveyUid" to surveyUidOf[it.surveyId])
            }))
            put("surveyResponses", arr(e.responses.map {
                row(it.uid, "metricUid" to it.metricId?.let { m -> metricUidOf[m] })
            }))
            put("answers", arr(e.answers.map {
                row(it.uid, "responseUid" to responseUidOf[it.responseId])
            }))
            put("annotations", arr(e.annotations.map {
                row(it.uid, "entryUid" to annotatedUidOf(it.entryKind, it.entryId))
            }))
        }
    }
}
