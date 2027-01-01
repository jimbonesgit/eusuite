package com.eumeter.app.domain.sync

import org.json.JSONArray
import org.json.JSONObject

/**
 * Shared-room scoping (SYNC_ENGINE_SPEC.md §10) — the pure heart of stage 4.
 *
 * A room record ("kind": "eumeter-room-data", "version": 2) is a FILTERED MAIN
 * RECORD: same array names, same row shapes, same uid twins — so MergeCore,
 * IngestPlanner and the journal format apply to a room folder verbatim. This
 * object holds the two scope decisions:
 *
 *  - [filterRecord]: what LEAVES the device into a room folder (export side).
 *  - [guardForeign]: what a room folder is ALLOWED to change locally (ingest
 *    side) — structural in-scope checks plus the clobber guard: a foreign row
 *    whose uid exists locally OUTSIDE the room's scope is rejected, so a
 *    shared folder can never LWW its way into your general record.
 *
 * Same portability constraint as [MergeCore]: Kotlin stdlib + org.json only.
 */
object RoomScope {

    /** Array names a room record carries, in the main record's shapes. */
    val ROOM_TABLES: List<String> = listOf(
        "rooms", "roomSessions", "drawers", "metrics", "metricEntries",
        "pulses", "notes", "hues", "audioRecordings",
        "goalExprHistory",
        "surveys", "surveyQuestions", "surveyVersions", "surveyResponses", "answers",
        "annotations",
    )

    /** Tables whose rows can be an annotation's target. */
    private val ANNOTATABLE = listOf(
        "pulses", "hues", "notes", "audioRecordings",
        "metricEntries", "surveyResponses", "roomSessions",
    )

    private fun str(row: JSONObject, field: String): String? =
        (row.opt(field) as? String)?.takeIf { it.isNotBlank() }

    private fun rowsOf(o: JSONObject, table: String): List<JSONObject> {
        val arr = o.optJSONArray(table) ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
    }

    /**
     * Builds the version-2 room record for [roomUid] out of a merged
     * main-format record. [roomMetricUids] is the layout-derived room-owned
     * metric set (uids), computed by the caller — layout itself never travels.
     *
     * Scope closure: room row → its sessions → owned metrics → their entries
     * (plus session-linked entries) → session/room-linked captures → goal
     * history → referenced surveys (start survey + metric surveys) → their
     * questions/versions/responses/answers → annotations on any included row.
     * The writers registry passes through whole (it is the attribution map),
     * and journalWatermarks are recomputed over exactly the included rows.
     */
    fun filterRecord(full: JSONObject, roomUid: String, roomMetricUids: Set<String>): JSONObject {
        val roomRows = rowsOf(full, "rooms").filter { MergeCore.uidOf(it) == roomUid }
        val sessions = rowsOf(full, "roomSessions").filter { str(it, "roomUid") == roomUid }
        val sessionUids = sessions.mapNotNull { MergeCore.uidOf(it) }.toSet()
        // The room's cabinets and every drawer beneath them. A filed note's
        // record is its drawer's record (FILING_CABINET_SPEC.md §3), so the
        // metrics closure is the caller's layout-derived set PLUS every
        // note filed in one of these drawers.
        val drawers = roomDrawers(rowsOf(full, "drawers"), roomUid)
        val drawerUids = drawers.mapNotNull { MergeCore.uidOf(it) }.toSet()
        val metrics = rowsOf(full, "metrics").filter {
            MergeCore.uidOf(it) in roomMetricUids || str(it, "drawerUid") in drawerUids
        }
        val metricUids = metrics.mapNotNull { MergeCore.uidOf(it) }.toSet()
        val surveyUids = buildSet {
            roomRows.forEach { str(it, "startSurveyUid")?.let { u -> add(u) } }
            metrics.forEach { str(it, "surveyUid")?.let { u -> add(u) } }
        }.toMutableSet()
        val startResponseUids = sessions.mapNotNull { str(it, "startSurveyResponseUid") }.toSet()
        // A past session's answers go with their questions: the room asks another survey now, and without the one
        // they answered the folder held answers to nothing (2027-01-01). [stripRoomScope] leaves it in the main record.
        rowsOf(full, "surveyResponses").forEach { if (MergeCore.uidOf(it) in startResponseUids) str(it, "surveyUid")?.let { u -> surveyUids += u } }
        val entries = rowsOf(full, "metricEntries").filter {
            str(it, "metricUid") in metricUids || str(it, "sessionUid") in sessionUids
        }
        fun captures(table: String) = rowsOf(full, table).filter {
            str(it, "roomUid") == roomUid || str(it, "sessionUid") in sessionUids
        }
        val pulses = captures("pulses")
        val notes = captures("notes")
        val hues = captures("hues")
        val audios = captures("audioRecordings")
        val goalHist = rowsOf(full, "goalExprHistory").filter { str(it, "metricUid") in metricUids }
        val surveys = rowsOf(full, "surveys").filter { MergeCore.uidOf(it) in surveyUids }
        val questions = rowsOf(full, "surveyQuestions").filter { str(it, "surveyUid") in surveyUids }
        val versions = rowsOf(full, "surveyVersions").filter { str(it, "surveyUid") in surveyUids }
        val responses = rowsOf(full, "surveyResponses").filter {
            str(it, "metricUid") in metricUids || MergeCore.uidOf(it) in startResponseUids
        }
        val responseUids = responses.mapNotNull { MergeCore.uidOf(it) }.toSet()
        val answers = rowsOf(full, "answers").filter { str(it, "responseUid") in responseUids }
        val annotatable = buildSet {
            listOf(pulses, hues, notes, audios, entries, responses, sessions).forEach { rows ->
                rows.forEach { MergeCore.uidOf(it)?.let { u -> add(u) } }
            }
        }
        val annotations = rowsOf(full, "annotations").filter { str(it, "entryUid") in annotatable }

        val included = mapOf(
            "rooms" to roomRows, "roomSessions" to sessions,
            "drawers" to drawers,
            "metrics" to metrics, "metricEntries" to entries,
            "pulses" to pulses, "notes" to notes, "hues" to hues,
            "audioRecordings" to audios,
            "goalExprHistory" to goalHist,
            "surveys" to surveys, "surveyQuestions" to questions,
            "surveyVersions" to versions, "surveyResponses" to responses,
            "answers" to answers,
            "annotations" to annotations,
        )
        return JSONObject().apply {
            put("version", 2)
            put("kind", "eumeter-room-data")
            full.opt("exportedAt")?.let { put("exportedAt", it) }
            ROOM_TABLES.forEach { t ->
                put(t, JSONArray().also { arr -> included.getValue(t).forEach { arr.put(it) } })
            }
            // COPY, never share, the writers array: the caller merges the
            // room record against the folder's copies, which appends OTHER
            // participants' rows — a shared reference would mutate the main
            // export's array and leak room A's participants into room B.
            full.optJSONArray("writers")?.let { arr ->
                put("writers", JSONArray().also { out ->
                    for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { out.put(it) }
                })
            }
            // ROOM LAYOUTS (§7, room-scoped): how each participant arranged
            // THIS room's interior. Offered, never imposed — layouts are
            // per-writer rows exactly like the main record's, and adopting
            // one is a one-time copy. Two people can arrange the same shared
            // room completely differently and still share every reading.
            // Only rows for THIS room travel, and only panels inside it.
            full.optJSONArray("roomLayouts")?.let { arr ->
                val mine = JSONArray()
                for (i in 0 until arr.length()) {
                    val row = arr.optJSONObject(i) ?: continue
                    if (str(row, "roomUid") == roomUid) mine.put(row)
                }
                if (mine.length() > 0) put("roomLayouts", mine)
            }
            val marks = JSONObject()
            included.values.forEach { rows ->
                rows.forEach { row ->
                    val w = str(row, "writerId") ?: return@forEach
                    val s = MergeCore.stampOf(row)
                    if (s > marks.optLong(w, 0L)) marks.put(w, s)
                }
            }
            put("journalWatermarks", marks)
        }
    }

    /**
     * The drawers of [roomUid]: its cabinets (parentless rows whose roomUid
     * is the room) and their transitive children, tombstones included so a
     * deletion propagates. Pure over the rows given.
     */
    fun roomDrawers(all: List<JSONObject>, roomUid: String): List<JSONObject> {
        val byParent = all.groupBy { str(it, "parentUid") ?: "" }
        val out = mutableListOf<JSONObject>()
        val seen = mutableSetOf<String>()
        fun walk(row: JSONObject, depth: Int) {
            val uid = MergeCore.uidOf(row) ?: return
            if (depth > 32 || !seen.add(uid)) return
            out += row
            byParent[uid].orEmpty().forEach { walk(it, depth + 1) }
        }
        all.filter { str(it, "parentUid") == null && str(it, "roomUid") == roomUid }
            .forEach { walk(it, 0) }
        return out
    }

    /** Uids of every drawer of [roomUid] in [all] — see [roomDrawers]. */
    fun roomDrawerUids(all: List<JSONObject>, roomUid: String): Set<String> =
        roomDrawers(all, roomUid).mapNotNull { MergeCore.uidOf(it) }.toSet()

    /** Capture tables carrying the per-kind scope flag: inRoomOnly == false
     *  with a room link means "BOTH" — the user chose to keep the capture in
     *  the general stream too, so it stays in the main record as well. */
    private val CAPTURE_TABLES = setOf("pulses", "notes", "hues", "audioRecordings")

    /**
     * FULL PHYSICAL SEPARATION (Jim, 2026-08-25): removes every room's
     * content from the main record IN PLACE — each room folder is the sole
     * machine record of its room. What stays in main:
     *
     *  - rooms rows for rooms this user owns (definitions + tombstones — how
     *    a deletion propagates between the user's own devices), but NOT rows
     *    of rooms joined from someone else ([linkedRoomUids]);
     *  - captures whose user chose "both" (inRoomOnly=false with a room
     *    link) — deliberately general too.
     *
     * NOTHING REVERTS. A DELETED (or left) room keeps its content tied to
     * it (Jim, 2026-12-14: "tied to dead room and restorable"; the day
     * before: "rooms are nested, they are NOT equivalent to just a
     * subfolder… why would metrics go from a room to the main record like
     * that??"). The caller therefore passes a record for EVERY room that has
     * a row, tombstoned ones included, and a deleted room's content is
     * stripped exactly as a live room's is; its file home stays its own
     * folder under rooms/. Until that day only live rooms' records were
     * passed, and a deleted room's content, outside every closure, was
     * written into the main record.
     *
     * A second net independent of scope: any row authored by ANOTHER PERSON
     * ([foreignWriterIds]) never enters the main record — foreign rows'
     * only file home is the room folder they arrived through.
     *
     * [roomRecords] are the just-built per-room records — their uid sets ARE
     * the closures, so export and strip can never disagree. A record need
     * not carry the room's own row (a deleted room's does not: its
     * tombstone is the owner's and stays in the main record); the closure
     * is what the record lists.
     * Returns table → removed count for diagnostics.
     */
    fun stripRoomScope(
        main: JSONObject,
        roomRecords: Collection<JSONObject>,
        linkedRoomUids: Set<String>,
        foreignWriterIds: Set<String>,
    ): Map<String, Int> {
        // A survey a room only holds for its past sessions' answers is not the room's: it stays here as well.
        fun lent(rec: JSONObject): Set<String> {
            val room = rowsOf(rec, "rooms").firstOrNull() ?: return emptySet()
            val own = rowsOf(rec, "metrics").mapNotNull { str(it, "surveyUid") }.toSet() + setOfNotNull(str(room, "startSurveyUid"))
            return rowsOf(rec, "surveys").mapNotNull { MergeCore.uidOf(it) }.toSet() - own
        }
        val closure: Map<String, Set<String>> = ROOM_TABLES.associateWith { t ->
            buildSet {
                roomRecords.forEach { rec ->
                    val lent = if (t == "surveys" || t == "surveyQuestions" || t == "surveyVersions") lent(rec) else emptySet()
                    rowsOf(rec, t).forEach { row ->
                        if (lent.isEmpty() || (if (t == "surveys") MergeCore.uidOf(row) else str(row, "surveyUid")) !in lent)
                            MergeCore.uidOf(row)?.let { u -> add(u) }
                    }
                }
            }
        }
        val removed = mutableMapOf<String, Int>()
        for (t in ROOM_TABLES) {
            val arr = main.optJSONArray(t) ?: continue
            val keep = mutableListOf<JSONObject>()
            var dropped = 0
            for (i in 0 until arr.length()) {
                val row = arr.optJSONObject(i) ?: continue
                val uid = MergeCore.uidOf(row)
                val foreign = (row.opt("writerId") as? String) in foreignWriterIds
                val inClosure = uid != null && uid in closure.getValue(t)
                val strip = when {
                    foreign -> true
                    t == "rooms" -> uid in linkedRoomUids
                    t in CAPTURE_TABLES ->
                        inClosure && row.optBoolean("inRoomOnly", false)
                    else -> inClosure
                }
                if (strip) dropped++ else keep += row
            }
            if (dropped > 0) {
                removed[t] = dropped
                main.put(t, JSONArray().also { out -> keep.forEach { out.put(it) } })
            }
        }
        return removed
    }

    data class Guarded(
        val accepted: Map<String, List<JSONObject>>,
        /** "table uid-prefix reason" — surfaced in diagnostics, never silent. */
        val rejected: List<String>,
    )

    /**
     * Filters what a room folder may apply locally. [localInScopeUids] /
     * [localOutsideUids] partition the LOCAL record's uids per table into
     * this-room's-scope and everything-else (computed by the caller from the
     * same derivation the export uses). Rules:
     *
     *  - Any row whose uid is local-outside-scope is rejected (clobber guard).
     *  - rooms: only THIS room's row, and never a tombstoned version — leaving
     *    is local-only (Jim), so a deletedAt on the shared room row is a
     *    peer's private state (or an attack) and must not propagate.
     *  - Everything else must chain structurally to the room: sessions by
     *    roomUid; captures by roomUid or an in-scope session; entries by an
     *    in-scope metric or session; surveys via the room/metrics; answers via
     *    included responses; annotations on an in-scope row. Foreign metrics
     *    not known locally are accepted — they are the room's new metrics and
     *    get placed in the room's interior by the caller.
     */
    fun guardForeign(
        foreign: Map<String, List<JSONObject>>,
        roomUid: String,
        localInScopeUids: Map<String, Set<String>>,
        localOutsideUids: Map<String, Set<String>>,
    ): Guarded {
        val accepted = mutableMapOf<String, MutableList<JSONObject>>()
        val rejected = mutableListOf<String>()
        fun inScope(table: String) = localInScopeUids[table].orEmpty()
        fun outside(table: String) = localOutsideUids[table].orEmpty()
        fun acceptedUids(table: String): Set<String> =
            accepted[table].orEmpty().mapNotNull { MergeCore.uidOf(it) }.toSet()

        fun take(table: String, structural: (JSONObject) -> String?) {
            for (row in foreign[table].orEmpty()) {
                val uid = MergeCore.uidOf(row) ?: continue // uid-less rows are never ingested anyway
                if (uid in outside(table)) {
                    rejected += "$table ${uid.take(8)}: uid exists locally outside this room"
                    continue
                }
                val reason = structural(row)
                if (reason != null) {
                    rejected += "$table ${uid.take(8)}: $reason"
                    continue
                }
                accepted.getOrPut(table) { mutableListOf() } += row
            }
        }

        take("rooms") { row ->
            when {
                MergeCore.uidOf(row) != roomUid -> "not this room"
                !row.isNull("deletedAt") -> "room tombstone (leave is local-only)"
                else -> null
            }
        }
        take("roomSessions") { row ->
            if (str(row, "roomUid") == roomUid) null else "session of another room"
        }
        val sessionUids = inScope("roomSessions") + acceptedUids("roomSessions")
        // Drawers chain to the room through their cabinet: a cabinet by its
        // roomUid, a drawer by a parent that is (or chains to) one — among
        // the foreign rows or already known locally in scope.
        val foreignDrawerUids = roomDrawerUids(foreign["drawers"].orEmpty(), roomUid)
        take("drawers") { row ->
            val uid = MergeCore.uidOf(row)
            val ok = uid in foreignDrawerUids ||
                str(row, "parentUid").let { it != null && it in inScope("drawers") }
            if (ok) null else "drawer not in this room's cabinets"
        }
        take("metrics") { null } // outside-guard above is the only metric gate
        val metricUids = inScope("metrics") + acceptedUids("metrics")
        val startResponseUids = foreign["roomSessions"].orEmpty()
            .mapNotNull { str(it, "startSurveyResponseUid") }.toSet()
        take("surveys") { row ->
            val uid = MergeCore.uidOf(row)
            val referenced = uid in inScope("surveys") ||
                foreign["metrics"].orEmpty().any { str(it, "surveyUid") == uid } ||
                foreign["rooms"].orEmpty().any { str(it, "startSurveyUid") == uid } ||
                foreign["surveyResponses"].orEmpty().any { str(it, "surveyUid") == uid && MergeCore.uidOf(it) in startResponseUids }
            if (referenced) null else "survey not referenced by this room"
        }
        val surveyUids = inScope("surveys") + acceptedUids("surveys")
        take("surveyQuestions") { row ->
            if (str(row, "surveyUid") in surveyUids) null else "question of out-of-scope survey"
        }
        take("surveyVersions") { row ->
            if (str(row, "surveyUid") in surveyUids) null else "version of out-of-scope survey"
        }
        take("surveyResponses") { row ->
            val ok = str(row, "metricUid") in metricUids ||
                MergeCore.uidOf(row) in startResponseUids ||
                MergeCore.uidOf(row) in inScope("surveyResponses")
            if (ok) null else "response not linked to this room"
        }
        val responseUids = inScope("surveyResponses") + acceptedUids("surveyResponses")
        take("answers") { row ->
            if (str(row, "responseUid") in responseUids) null else "answer of out-of-scope response"
        }
        fun captureGate(row: JSONObject): String? {
            val ok = str(row, "roomUid") == roomUid || str(row, "sessionUid") in sessionUids
            return if (ok) null else "capture not linked to this room"
        }
        take("pulses", ::captureGate)
        take("notes", ::captureGate)
        take("hues", ::captureGate)
        take("audioRecordings", ::captureGate)
        take("metricEntries") { row ->
            val ok = str(row, "metricUid") in metricUids || str(row, "sessionUid") in sessionUids
            if (ok) null else "entry of out-of-scope metric"
        }
        take("goalExprHistory") { row ->
            if (str(row, "metricUid") in metricUids) null else "history of out-of-scope metric"
        }
        val annotatable = buildSet {
            ANNOTATABLE.forEach { t ->
                addAll(inScope(t))
                addAll(acceptedUids(t))
            }
        }
        take("annotations") { row ->
            if (str(row, "entryUid") in annotatable) null else "annotation on out-of-scope row"
        }
        return Guarded(accepted, rejected)
    }
}
