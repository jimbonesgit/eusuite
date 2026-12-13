package com.eumeter.app.domain.sync

import org.json.JSONArray
import org.json.JSONObject

/**
 * The pure heart of the record merge — extracted from BackupUseCase (sync
 * engine stage 0, see docs/SYNC_ENGINE_SPEC.md) so that it can be unit-tested
 * on the JVM with simulated multi-device histories and later reused outside
 * Android (desktop app, ingestion).
 *
 * PORTABILITY CONSTRAINT: nothing in this file may import Android classes.
 * Allowed: Kotlin stdlib and org.json (present on Android and, for JVM tests,
 * via the org.json:json test dependency). SAF/DocumentFile I/O stays in
 * BackupUseCase; this object only ever sees strings and parsed JSON.
 *
 * Behavior here is LOAD-BEARING for the backup's no-loss guarantees — change
 * it only with the MergeCoreTest suite green and extended to cover the change.
 */
object MergeCore {

    /** data.json's exportedAt line changes every run; comparisons ignore it. */
    val EXPORTED_AT_LINE = Regex("\"exportedAt\":\\s*\\d+,?")

    /** Conflict copies of data.json that the merge must consume: our own
     *  healing's ("data.conflict-3.json") AND the ones file-sync tools mint
     *  when both sides changed the file offline — Syncthing's
     *  "data.sync-conflict-20260824-123456-ABCDEFG.json". Consuming them
     *  means an offline two-sided edit costs nothing: every row is merged
     *  back in and the copy is healed away on the next phone run. */
    val DATA_JSON_CONFLICT = Regex("^data\\.conflict-\\d+\\.json$|^data\\.sync-conflict-.+\\.json$")

    /**
     * Per-array identity for the data.json merge. id alone is not stable
     * across reinstalls (Room autoincrement resets), so an immutable
     * companion field is included: two records are "the same entry" only
     * when BOTH match. Same identity → live DB version wins (edits
     * propagate); different identity → both are kept.
     *
     * Arrays absent from this map (panels, panelMetrics — pure layout) are
     * never merged: the fresh export's version stands.
     */
    val MERGE_IDENTITY: Map<String, List<String>> = mapOf(
        "pulses"          to listOf("id", "timestamp"),
        "notes"           to listOf("id", "timestamp"),
        "audioRecordings" to listOf("id", "timestamp"),
        "hues"            to listOf("id", "timestamp"),
        "metrics"         to listOf("id", "createdAt"),
        "metricEntries"   to listOf("id", "metricId", "timestamp"),
        // Legacy key only for pre-v35 rows, which had no uid at all. A tag
        // WITH a uid is settled by it, so a rename stays one row.
        "tags"            to listOf("id", "name"),
        "surveys"         to listOf("id", "createdAt"),
        "surveyQuestions" to listOf("id", "surveyId", "prompt"),
        "surveyResponses" to listOf("id", "surveyId", "completedAt"),
        "answers"         to listOf("id", "responseId", "questionId"),
        "surveyVersions"  to listOf("id", "surveyId", "effectiveFrom"),
        "annotations"     to listOf("id", "entryKind", "entryId"),
        "rooms"           to listOf("id", "createdAt"),
        "roomSessions"    to listOf("id", "roomId", "startedAt"),
        // Filing cabinets and drawers (FILING_CABINET_SPEC.md §3): born with
        // uids, so the legacy key never decides anything; default cabinets
        // carry DERIVED uids and converge across devices by uid alone.
        "drawers"         to listOf("id", "createdAt"),
        "goalExprHistory"      to listOf("id", "metricId", "effectiveFrom"),
        "panelGoalExprHistory" to listOf("id", "panelId", "effectiveFrom"),
        // Device-name registry: one row per writer (uid = writerId), LWW on
        // rename. Merged and journaled like data; not a DB table — devices
        // harvest it from the snapshot for display.
        "writers"              to listOf("writerId"),
        // Per-device layout snapshots: one row per writer (uid = writerId)
        // holding that device's panel grid, stamped only when the layout
        // actually changed. NEVER auto-applied — a new device ADOPTS one as
        // its starting grid (familiar-by-default), then diverges freely.
        "layouts"              to listOf("writerId"),
        // Per-room layout snapshots: one row per writer PER ROOM, so a
        // shared room can offer each participant's arrangement of its
        // interior. Identity is the pair — the same person arranges
        // different rooms differently, and different people arrange the
        // same room differently. Same rule as [layouts]: offered, never
        // auto-applied; adopting is a one-time copy and grids then diverge.
        "roomLayouts"          to listOf("writerId", "roomUid"),
        // RECORD-WIDE SETTINGS (SYNC_ENGINE_SPEC.md — "settings"): the
        // calendar every device must agree on — day change time, week
        // start. One row per key (uid = key), LWW by updatedAt, exactly the
        // writers registry's shape. Main record only; never a DB table —
        // each app harvests the rows into its own preferences and writes
        // its current values back stamped with when the person last chose
        // them, so an old copy can never outvote a newer choice.
        "settings"             to listOf("key"),
        // REMOVED PANELS (LayoutDiff, 2026-11-09): one row per panel that
        // left a grid with content, snapshot included, LWW by uid so a
        // restore on one device retires it everywhere. Main record only.
        LayoutDiff.TABLE       to listOf("uid"),
    )

    /** A row's sync identity, when it carries one (stage-1+ rows). */
    fun uidOf(row: JSONObject): String? =
        (row.opt("uid") as? String)?.takeIf { it.isNotBlank() }

    /** A row's edit stamp; 0 for pre-sync rows so any stamped version beats them. */
    fun stampOf(row: JSONObject): Long = (row.opt("updatedAt") as? Number)?.toLong() ?: 0L

    /** Who wrote this version of a row; "" for rows from before writers were recorded. */
    fun writerOf(row: JSONObject): String = (row.opt("writerId") as? String).orEmpty()

    /**
     * THE ONE ANSWER TO "WHICH VERSION OF A ROW WINS" (Jim, 2026-12-13).
     * The later stamp; and when two devices stamped the same row in the same
     * millisecond, the greater writer id (a version with no writer loses to
     * one with). Before, an equal stamp left "the one I hold" standing on
     * every device, so each kept its own version for good. Every newer-wins
     * comparison on the phone and the computer asks here, so they cannot
     * pick different winners. The same version (same stamp, same writer) is
     * never newer than itself, so a second look changes nothing.
     */
    fun newer(stamp: Long, writer: String?, thanStamp: Long, thanWriter: String?): Boolean =
        stamp > thanStamp || (stamp == thanStamp && writer.orEmpty() > thanWriter.orEmpty())

    /** [newer] for two versions of one row. */
    fun newer(row: JSONObject, than: JSONObject): Boolean =
        newer(stampOf(row), writerOf(row), stampOf(than), writerOf(than))

    /**
     * Merge-retention for data.json — uid-first since sync stage 2.
     *
     * Identity: a row's `uid` when present, else the legacy compound key.
     * Same uid on both sides → the HIGHER updatedAt wins (another device's
     * edit sitting in the folder must not be clobbered by our older copy —
     * ingestion normally applies it to the DB first, so fresh usually already
     * carries it; this rule keeps the FILE correct even when ingestion
     * couldn't run). A UID-LESS old row whose legacy key matches a fresh row
     * is the same row from before the uid upgrade — fresh wins, so pre-uid
     * duplicates converge away; a row that HAS a uid is never legacy-deduped,
     * because two writers who have not yet seen each other mint the same next
     * id and can collide on that compound key while being different rows.
     * Everything else is retained: no entry that was ever backed up
     * disappears. Arrays without a [MERGE_IDENTITY] entry (panels,
     * panelMetrics — pure layout) are left as the fresh export produced them.
     */
    fun mergeRetainedEntries(fresh: JSONObject, olds: List<JSONObject>) {
        if (olds.isEmpty()) return
        for ((arrayName, keyFields) in MERGE_IDENTITY) {
            val freshArr = fresh.optJSONArray(arrayName) ?: continue
            val retain = Retention(freshArr, keyFields)
            for (old in olds) {
                val oldArr = old.optJSONArray(arrayName) ?: continue
                for (i in 0 until oldArr.length()) {
                    oldArr.optJSONObject(i)?.let(retain::offer)
                }
            }
        }
    }

    /**
     * [mergeRetainedEntries] for ONE array, fed a row at a time — so an old
     * copy can be merged while it is streamed off disk, never held whole.
     * Two parsed copies of a ~14 MB record do not fit a phone's heap
     * together (the 2026-09-26 crash loop: a conflict copy appeared, every
     * backup died parsing both, and the merge that would have removed the
     * copy never ran).
     */
    class Retention(private val freshArr: JSONArray, private val keyFields: List<String>) {
        private val byUid = HashMap<String, Int>()
        private val seenLegacy = HashSet<String>()

        init {
            for (i in 0 until freshArr.length()) {
                freshArr.optJSONObject(i)?.let { row ->
                    uidOf(row)?.let { byUid[it] = i }
                    seenLegacy += identityKey(row, keyFields)
                }
            }
        }

        fun offer(entry: JSONObject) {
            val uid = uidOf(entry)
            if (uid != null) {
                val at = byUid[uid]
                if (at != null) {
                    val cur = freshArr.optJSONObject(at)
                    if (cur != null && newer(entry, cur)) {
                        freshArr.put(at, entry)
                    }
                    return
                }
                // A row WITH a uid is a distinct row, full stop. It is
                // deliberately not legacy-deduped: the legacy key is a
                // compound of local fields (notes key on id+timestamp),
                // and two writers who have not yet seen each other mint
                // the same next id independently. Two such rows made in
                // the same millisecond collide on that key while being
                // genuinely different captures — dropping one here lost
                // a note that had already been written to the folder.
                // Uid-less rows still dedupe by legacy key below, which
                // is the case that rule was written for.
                byUid[uid] = freshArr.length()
                seenLegacy += identityKey(entry, keyFields)
                freshArr.put(entry)
            } else {
                val key = identityKey(entry, keyFields)
                if (key in seenLegacy) return
                seenLegacy += key
                freshArr.put(entry)
            }
        }
    }

    fun identityKey(entry: JSONObject, fields: List<String>): String =
        fields.joinToString("\u0000") { f -> entry.opt(f)?.toString() ?: "null" }

    /**
     * True when the merged snapshot's content actually differs from the
     * existing file — ignoring the exportedAt line, so an unchanged database
     * never re-uploads the (large) data.json.
     *
     * STREAMED, NEVER MATERIALISED. The obvious version of this —
     * `existing.replace(R, "") != merged.replace(R, "")` — built a stripped
     * COPY of each side before comparing. data.json is the whole record, and
     * a real one reaches tens of megabytes; a Java string is UTF-16, so an
     * 11.8MB file needs a ~24MB allocation PER SIDE, both alive at once,
     * every single backup run. That is exactly what was killing the app:
     * `OutOfMemoryError: Failed to allocate a 24105464 byte allocation`,
     * repeatedly, on the backup's dispatcher thread.
     *
     * Nothing here needs the stripped text — only whether the two differ. So
     * this walks both sides at once, skipping each exportedAt match in
     * place, and allocates nothing but the match bounds. Same answer, flat
     * memory, and it exits early on the first difference.
     */
    fun snapshotChanged(existing: String, merged: String): Boolean {
        // Where the volatile line sits on each side, in order. Matching is
        // the one unavoidable scan; it yields ranges, not copies.
        val aSkips = EXPORTED_AT_LINE.findAll(existing).map { it.range }.iterator()
        val bSkips = EXPORTED_AT_LINE.findAll(merged).map { it.range }.iterator()
        var aSkip = if (aSkips.hasNext()) aSkips.next() else null
        var bSkip = if (bSkips.hasNext()) bSkips.next() else null
        var i = 0
        var j = 0
        while (true) {
            // Step over a volatile match on either side without copying it.
            if (aSkip != null && i == aSkip.first) {
                i = aSkip.last + 1
                aSkip = if (aSkips.hasNext()) aSkips.next() else null
                continue
            }
            if (bSkip != null && j == bSkip.first) {
                j = bSkip.last + 1
                bSkip = if (bSkips.hasNext()) bSkips.next() else null
                continue
            }
            val aEnd = i >= existing.length
            val bEnd = j >= merged.length
            if (aEnd || bEnd) return aEnd != bEnd
            if (existing[i] != merged[j]) return true
            i++
            j++
        }
    }

    /**
     * Normalization for the duplicate-merger comparison: volatile header lines
     * (date:/updated:/exportedAt) stripped ONLY in the header zone (before the
     * first blank line) — a body line that happens to start with "date: " is
     * USER CONTENT and must count in the comparison — plus trailing-whitespace
     * trimming. Two files equal under this normalization are the same file
     * modulo timezone-variant date lines and may be safely deduplicated.
     */
    fun normalizeVolatileText(text: String): String {
        val lines = text.lines()
        val firstBlank = lines.indexOfFirst { it.isBlank() }.let { if (it < 0) lines.size else it }
        return lines.mapIndexed { i, l ->
            if (i < firstBlank &&
                (l.startsWith("date: ") || l.startsWith("updated: ") || l.contains("\"exportedAt\""))
            ) null else l.trimEnd()
        }.filterNotNull().joinToString("\n").trim()
    }

    /** Matches "<base>.conflict-N.<ext>" siblings of [name] (eu-common's ConflictNames). */
    fun conflictSiblingRegex(name: String): Regex = com.eumeter.common.ConflictNames.siblingRegex(name)

    /**
     * Conflict-preservation name for [name]: "data.json" → "data.conflict-1.json"
     * (marker before the extension so the file keeps its MIME type), first free N.
     */
    fun conflictNameFor(name: String, taken: Collection<String>): String =
        com.eumeter.common.ConflictNames.nameFor(name, taken)
}
