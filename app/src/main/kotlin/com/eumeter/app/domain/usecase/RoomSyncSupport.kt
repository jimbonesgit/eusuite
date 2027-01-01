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
    /** The live rooms as eu-common's RoomNames asks for them: is a name taken beside a room? */
    fun named(rooms: Collection<RoomEntity>): List<com.eumeter.common.RoomNames.Room> =
        rooms.filter { it.deletedAt == null }.map { com.eumeter.common.RoomNames.Room(it.uid, it.name, it.parentRoomUid) }


    /**
     * THE ROOMS THAT OWN CONTENT: every room that has a row, live or deleted.
     *
     * A deleted (or left) room keeps its content tied to it (Jim,
     * 2026-12-14: "tied to dead room and restorable"; the day before: "rooms
     * are nested, they are NOT equivalent to just a subfolder… why would
     * metrics go from a room to the main record like that??"). So whatever
     * asks WHOSE a metric, a note, a capture or a session is, and what is
     * kept out of the main record, asks over these: ownership, the room
     * records, the separation strip, the room folders, the quick push's room
     * rows, "is this metric general?".
     *
     * [liveRooms] is for the other question: can it be entered, shown as a
     * door, offered in a picker, read from, joined, or written to someone
     * else's linked folder.
     */
    fun scopeRooms(all: Collection<RoomEntity>): List<RoomEntity> = all.toList()

    /** The rooms that can be entered: not deleted. See [scopeRooms]. */
    fun liveRooms(all: Collection<RoomEntity>): List<RoomEntity> = all.filter { it.deletedAt == null }

    /** Room config key, written at the delete: the room was shared (hosted or joined) when it went.
     *  Restore says so in a line and clears it; such a room is never read as opted into the personal record. */
    const val LEFT_SHARED = "leftShared"

    /** The uid of a session's start survey answers: by this phone's id, else as it arrived (core-sync SessionLink). */
    fun startResponseUid(paramsJson: String?, uidOf: Map<Long, String>): String? =
        com.eumeter.app.domain.sync.SessionLink.responseId(paramsJson)?.let { uidOf[it] }
            ?: com.eumeter.app.domain.sync.SessionLink.responseUid(paramsJson)

    fun leftShared(config: String?): Boolean =
        runCatching { JSONObject(config ?: "{}").optBoolean(LEFT_SHARED) }.getOrDefault(false)

    /**
     * EVERY ROOM'S RECORD, cut from [record] (a main-format record, whole or
     * light): roomId → its `RoomScope.filterRecord`. One per room with a
     * row, deleted ones included; these are the closures the separation
     * strip takes out of the main record, so a deleted room's content
     * leaves main exactly as a live room's does and is in its own record.
     *
     * A DELETED room's record carries everything of the room but the room's
     * own row: its tombstone is the person's own (it travels in the main
     * record, to their devices) and must never reach a folder other people
     * may still sync, where it would win the merge of the room's definition
     * for them. The folder keeps the row it already holds.
     */
    fun roomRecords(
        record: JSONObject,
        scopeRooms: Collection<RoomEntity>,
        owned: Map<Long, Long>,
        metricUidById: Map<Long, String>,
    ): Map<Long, JSONObject> = scopeRooms.mapNotNull { r ->
        if (r.uid.isBlank()) return@mapNotNull null
        val ownedUids = owned.filterValues { it == r.id }.keys.mapNotNull { metricUidById[it] }.toSet()
        val rec = com.eumeter.app.domain.sync.RoomScope.filterRecord(record, r.uid, ownedUids)
        if (r.deletedAt != null) rec.put("rooms", JSONArray())
        r.id to rec
    }.toMap()

    private fun flag(config: String?, key: String): Boolean =
        runCatching { JSONObject(config ?: "{}").optBoolean(key) }.getOrDefault(false)

    /**
     * Rooms opted into the personal record ("Store in personal data"): an
     * UNSHARED room whose person chose it. A deleted room keeps that
     * meaning: its content was in the personal file by the person's choice
     * and stays there. One that was shared when it went ([LEFT_SHARED]; its
     * share marks are gone with the leave) never reads as opted in.
     */
    fun personalRoomUids(scopeRooms: Collection<RoomEntity>, linked: Set<String>, sharedMarks: Set<String>): Set<String> =
        scopeRooms.filter { r ->
            flag(r.config, "personalRecord") && !flag(r.config, "sharedLive") && !leftShared(r.config) &&
                r.uid !in linked && r.uid !in sharedMarks
        }.map { it.uid }.toSet()

    /** The linked (other people's) folders that may be written: those of LIVE rooms. A room that was left is
     *  never written to again there, whatever the link registry still holds. */
    fun writableLinkUids(linkRoomUids: Collection<String>, rooms: Collection<RoomEntity>): Set<String> {
        val live = rooms.filter { it.deletedAt == null }.map { it.uid }.toSet()
        return linkRoomUids.filter { it in live }.toSet()
    }

    /** The metrics a DELETED room owns: out of every general list and engine until the room is restored. */
    fun deadOwnedMetricIds(
        panels: List<PanelEntity>,
        panelMetrics: List<PanelMetricEntity>,
        metrics: List<MetricEntity>,
        rooms: Collection<RoomEntity>,
        drawers: Collection<DrawerEntity> = emptyList(),
    ): Set<Long> {
        val dead = rooms.filter { it.deletedAt != null }.map { it.id }.toSet()
        if (dead.isEmpty()) return emptySet()
        return roomOwned(panels, panelMetrics, metrics, rooms, drawers).filterValues { it in dead }.keys
    }

    /**
     * ROOM OWNERSHIP: a metric is room-owned when any panel placement
     * (through compound parents) resolves to a room — several rooms → a
     * live room before a deleted one, then the lowest room id,
     * deterministically. Super-room panels are windows OUT of
     * the room: the panel renders inside but the metric stays general. A
     * room's start-survey metric is owned by the room like anything placed
     * inside it. Returns metricId → roomId.
     *
     * [scopeRooms] is every room with a row ([scopeRooms]), deleted ones
     * included: a deleted room still owns what was placed, filed or asked in
     * it. Given live rooms only, a deleted room's filed notes and start
     * survey read as general, which is how they once walked into the main
     * record.
     */
    fun roomOwned(
        panels: List<PanelEntity>,
        panelMetrics: List<PanelMetricEntity>,
        metrics: List<MetricEntity>,
        scopeRooms: Collection<RoomEntity>,
        drawers: Collection<DrawerEntity> = emptyList(),
    ): Map<Long, Long> {
        // Deleted rooms first, so that where two rooms name one thing the live one is kept.
        val ordered = scopeRooms.sortedBy { it.deletedAt == null }
        val deadIds = scopeRooms.filter { it.deletedAt != null }.map { it.id }.toSet()
        // FILED NOTES: the drawer decides (FILING_CABINET_SPEC.md §3). A
        // note's record is its drawer's record — its cabinet's room, or
        // home — and no panel placement can override that; every panel of
        // it elsewhere is a window. Decided first, so the placement walk
        // below never gets a say for these metrics.
        val roomIdByUid = ordered.associate { it.uid to it.id }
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
        val startSurveyRoom: Map<Long, Long> = ordered.mapNotNull { r ->
            runCatching { JSONObject(r.config).optLong("startSurveyId", -1L) }.getOrDefault(-1L)
                .takeIf { it > 0 }?.let { it to r.id }
        }.toMap()
        val placed = panelMetrics
            .filter { it.metricId !in filed }
            .mapNotNull { pm -> roomOfPanel(pm.panelId)?.let { pm.metricId to it } }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, rids) -> rids.filter { it !in deadIds }.minOrNull() ?: rids.min() } +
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

    private fun sanitisedDirName(r: RoomEntity): String = r.name
        .replace(Regex("[\\\\/:*?\"<>|]"), " ")
        .replace(Regex("\\s+"), " ").trim()
        .ifBlank { "room-${r.id}" }

    /**
     * The folder path of EVERY room with a row (roomId → segments, as
     * [roomDirPath] gives them), deleted rooms included: a deleted room's
     * record keeps a file home under rooms/.
     *
     * A LIVE room's path is exactly what [roomDirNames] and [roomDirPath]
     * give over the live rooms alone: nothing here can rename or move a live
     * room's folder (RoomDirPathTest proves it).
     *
     * A DELETED room keeps its own name, unless a live room's folder or
     * another deleted room is called the same: then "name-id". It sits where
     * it sat: inside its parent's folder, whether the parent is live or
     * deleted itself.
     */
    fun scopeDirPaths(all: Collection<RoomEntity>): Map<Long, List<String>> {
        val live = liveRooms(all)
        val liveNames = roomDirNames(live)
        val out = LinkedHashMap<Long, List<String>>()
        live.forEach { out[it.id] = roomDirPath(it.id, live, liveNames) }
        val dead = all.filter { it.deletedAt != null }
        if (dead.isEmpty()) return out
        val taken = liveNames.values.mapTo(HashSet()) { it.lowercase() }
        val bases = dead.associate { it.id to sanitisedDirName(it) }
        val sameBase = bases.values.groupingBy { it.lowercase() }.eachCount()
        val leaf = HashMap<Long, String>()
        dead.sortedBy { it.id }.forEach { r ->
            val base = bases.getValue(r.id)
            var name = if (base.lowercase() in taken || (sameBase[base.lowercase()] ?: 0) > 1) "$base-${r.id}" else base
            while (name.lowercase() in taken) name += "-${r.id}"
            taken += name.lowercase()
            leaf[r.id] = name
        }
        val byUid = all.filter { it.uid.isNotBlank() }.associateBy { it.uid }
        fun pathOf(r: RoomEntity, depth: Int, seen: MutableSet<Long>): List<String> {
            out[r.id]?.let { return it }
            val seg = leaf[r.id] ?: return emptyList()
            val parent = r.parentRoomUid?.takeIf { it.isNotBlank() }?.let { byUid[it] }
            // A cycle or an over-deep chain: top level, as roomDirPath does.
            if (parent == null || depth >= MAX_ROOM_DEPTH || !seen.add(r.id)) return listOf(seg)
            return pathOf(parent, depth + 1, seen) + seg
        }
        dead.forEach { out[it.id] = pathOf(it, 1, mutableSetOf()) }
        return out
    }

    /** The last segment of each [scopeDirPaths] path: a live room's is its [roomDirNames] name. */
    fun scopeDirNames(paths: Map<Long, List<String>>): Map<Long, String> =
        paths.mapNotNull { (id, p) -> p.lastOrNull()?.let { id to it } }.toMap()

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
                row(
                    s.uid, "roomUid" to roomUidOf[s.roomId],
                    "startSurveyResponseUid" to startResponseUid(s.paramsJson, responseUidOf),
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
