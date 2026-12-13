package com.eumeter.eusync.core

import org.json.JSONObject
import java.io.File

/**
 * WHAT MOVED, IN THE USER'S OWN WORDS.
 *
 * eusync carries files, and until now it reported files: "journal/39c3….jsonl,
 * 2 up". That is a true sentence about the transport and a useless one about
 * the person's life, and there was never a reason for it — the file it just
 * carried is a JOURNAL, and every line in a journal names the table and
 * carries the whole row. The information was in eusync's hands the entire
 * time; it simply was not being read.
 *
 * So this reads it. Given the journal files a run touched, it says things
 * like "3 entries for 'coffee', a quick note, 2 pulses" — the same nouns the
 * app itself uses.
 *
 * STRICTLY A READER. It opens files that were just written, parses them, and
 * returns words. It never writes, never decides anything about syncing, and
 * every failure degrades to "no digest" rather than to a broken run: a
 * summary is a nicety and carrying is not.
 */
object JournalDigest {

    /** One kind of thing that moved, and how many. */
    data class Item(val label: String, val count: Int)

    /**
     * Human names for the tables a journal can carry.
     *
     * Only the ones a person would recognise. Bookkeeping tables (layouts,
     * writers, watermarks) are deliberately absent — they are how syncing
     * works, not what the user recorded, and listing them would bury the
     * three real things under a machine's inventory.
     */
    private val NAMES: Map<String, Pair<String, String>> = mapOf(
        "metricEntries" to ("entry" to "entries"),
        "metrics" to ("metric" to "metrics"),
        "notes" to ("quick note" to "quick notes"),
        "pulses" to ("pulse" to "pulses"),
        "hues" to ("hue" to "hues"),
        "audioRecordings" to ("recording" to "recordings"),
        "surveys" to ("survey" to "surveys"),
        "surveyResponses" to ("survey answer" to "survey answers"),
        "rooms" to ("room" to "rooms"),
        "roomSessions" to ("room visit" to "room visits"),
        "tags" to ("tag" to "tags"),
        "annotations" to ("annotation" to "annotations"),
        "drawers" to ("drawer" to "drawers"),
    )

    /** Tables that are pure sync machinery — counted, never named. */
    private val MACHINERY = setOf(
        "layouts", "roomLayouts", "writers", "journalWatermarks", "settings", "removedPanels",
        "panels", "panelMetrics", "goalExprHistory", "panelGoalExprHistory",
        "surveyQuestions", "answers", "surveyVersions",
    )

    /**
     * The same digest, for a caller that does not have java.io.File access
     * to the mirror — Android reaches its folder through SAF.
     *
     * [read] returns a path's bytes, or null when it cannot be read. The
     * whole thing is best-effort, so "cannot be read" is an ordinary answer
     * and simply contributes nothing to the summary.
     */
    fun ofBytes(
        paths: List<String>,
        read: (String) -> ByteArray?,
        metricNames: Map<String, String> = emptyMap(),
        limit: Int = 4,
        /** Per-path byte offset where THIS RUN's new content begins — the
         *  journal's size at the previous sync. Journals are append-only,
         *  so everything before the offset was already reported by earlier
         *  runs; counting it again would describe the record, not the sync
         *  (Jim: "it's about what is being synced that's NEW"). A path
         *  with no offset is a journal whose window this device cannot
         *  work out; only its tail is described — see [newLinesOf]. */
        offsets: Map<String, Long> = emptyMap(),
    ): String? = runCatching {
        digestPaths(
            paths = paths,
            readJournal = { rel -> read(rel)?.takeIf { it.size <= MAX_BYTES } },
            recordNames = { rel ->
                read(rel)?.takeIf { it.size <= MAX_RECORD_BYTES }
                    ?.let { JournalDigest.metricNames(it.inputStream().bufferedReader(Charsets.UTF_8)) }
            },
            mainNames = metricNames, limit = limit, offsets = offsets,
        )
    }.getOrNull()

    // ── Room journals ────────────────────────────────────────────────────
    // A room folder is a sync surface of its own (SYNC_ENGINE_SPEC.md §10),
    // with its own `journal/` — and the MAIN record's run carries in-place
    // rooms along at `rooms/<name>/journal/<writer>.jsonl` (nested:
    // `rooms/A/rooms/B/journal/…`). Until 2026-09-21 only `journal/…` was
    // read, so a run whose whole news was three entries in a shared room
    // listed a raw filename and said nothing (Jim). Room lines are
    // digested like any other, named from THAT room's own record (its
    // metrics live there, not in the main data.json), and attributed to
    // the room in the output: `…; in room “Gym”: 3 for “squats”`.

    private val ROOM_JOURNAL = Regex("^rooms/(.+)/journal/[^/]+\\.jsonl$")

    /** "rooms/A/rooms/B/journal/x.jsonl" → "A/B"; null for a main journal
     *  or anything that is not a journal at all. */
    fun roomOf(rel: String): String? =
        ROOM_JOURNAL.matchEntire(rel)?.groupValues?.get(1)?.split("/rooms/")?.joinToString("/")

    /** The room record that names a room journal's metrics. */
    private fun roomRecordPath(rel: String): String? =
        ROOM_JOURNAL.matchEntire(rel)?.groupValues?.get(1)?.let { "rooms/$it/data.json" }

    private fun isMainJournal(rel: String) = rel.startsWith("journal/") && rel.endsWith(".jsonl")

    /** How a room part opens. Room names are written between the quotes
     *  eusync uses everywhere; parts are joined with "; " (bodies only ever
     *  contain ", "), so a digest splits back into its parts losslessly. */
    private const val ROOM_TAG = "in room \u201C"
    private const val PART_SEP = "; "

    /**
     * The part of a digest that belongs to [room] ("A/B" for nested), with
     * the "in room" prefix removed — for a room's own history screen, which
     * must show only what happened in that room. Null when the digest
     * says nothing about it. [room] matches case-insensitively, and a
     * bare leaf name matches a nested room by its last segment.
     */
    fun forRoom(digest: String, room: String): String? {
        for (part in digest.split(PART_SEP)) {
            if (!part.startsWith(ROOM_TAG)) continue
            val rest = part.removePrefix(ROOM_TAG)
            val name = rest.substringBefore("\u201D: ")
            val body = rest.substringAfter("\u201D: ", "")
            val hit = name.equals(room, ignoreCase = true) ||
                name.substringAfterLast('/').equals(room.substringAfterLast('/'), ignoreCase = true)
            if (hit && body.isNotBlank()) return body
        }
        return null
    }

    /** The digest without its room parts — what happened in the record
     *  itself. Null when the run moved only room journals. */
    fun withoutRooms(digest: String): String? =
        digest.split(PART_SEP).filterNot { it.startsWith(ROOM_TAG) }
            .joinToString(PART_SEP).takeIf { it.isNotBlank() }

    /**
     * THE ONE WALK over a run's paths, for both entry points: sort every
     * journal into the main record or its room, digest each group with
     * that surface's own metric names, and join them.
     */
    private fun digestPaths(
        paths: List<String>,
        readJournal: (String) -> ByteArray?,
        /** A room record's metric names, streamed (never the record held). */
        recordNames: (String) -> Map<String, String>?,
        mainNames: Map<String, String>,
        limit: Int,
        offsets: Map<String, Long>,
    ): String? {
        // Surface (null = the main record) → its new lines and re-send count.
        class Group(val lines: MutableList<String> = mutableListOf(), var resent: Int = 0)
        val groups = LinkedHashMap<String?, Group>()
        val recordPaths = HashMap<String, String>()
        for (rel in paths) {
            val room = when {
                isMainJournal(rel) -> null
                else -> roomOf(rel) ?: continue
            }
            val bytes = readJournal(rel) ?: continue
            if (room != null) roomRecordPath(rel)?.let { recordPaths[room] = it }
            val g = groups.getOrPut(room) { Group() }
            // ABSENT vs ZERO, and the difference is the whole fix. No key
            // at all = no agreement on record = the run re-sent this
            // journal whole; named, never counted (see [resentLabel]). A
            // key that IS present and zero is a journal starting at its
            // first byte — a real first carry, and every line of it is
            // genuinely news.
            val mark = offsets[rel]
            if (mark == null) g.resent++ else g.lines += newLinesOf(bytes, mark)
        }
        if (groups.isEmpty()) return null
        val parts = mutableListOf<String>()
        groups[null]?.let { withResent(digestOf(it.lines.asSequence(), mainNames, limit), it.resent) }
            ?.let { parts += it }
        for ((room, g) in groups) {
            if (room == null) continue
            // The room's own record names its metrics; the main record is
            // the fallback for a room whose data.json is not here.
            val names = recordPaths[room]?.let { recordNames(it) }
                ?.takeIf { it.isNotEmpty() } ?: mainNames
            withResent(digestOf(g.lines.asSequence(), names, limit), g.resent)
                ?.let { parts += "$ROOM_TAG$room\u201D: $it" }
        }
        return parts.joinToString(PART_SEP).takeIf { it.isNotBlank() }
    }

    /**
     * The lines appended after [offset]. Append-only journals end every
     * write on a line boundary, so the offset lands on one; if a journal
     * was ever rewritten shorter (offset beyond the end), NOTHING is
     * counted rather than everything twice — and if the slice ever starts
     * mid-line, that fragment fails to parse and degrades to silence,
     * which is this reader's contract.
     */
    private fun newLinesOf(bytes: ByteArray, offset: Long): List<String> {
        // A KNOWN zero is a journal read from its first byte — all news.
        // Only an ABSENT mark means "window unknown", and that never
        // reaches here; the callers turn it into a re-send instead.
        if (offset <= 0L) return String(bytes, Charsets.UTF_8).lines()
        // SHORTER THAN ITS MARK = ROLLED. A journal only ever shrinks when
        // its writer rolls it (the old lines go to that device's archive
        // and the file starts again), so everything now in it postdates
        // the mark. Counting nothing here is why a pull of the phone's
        // journal right after a roll showed no digest at all while the
        // next one named its entries (Jim, 2026-09-22: "not mentioned by
        // name anywhere"). Equal to the size = nothing appended.
        if (offset > bytes.size) return String(bytes, Charsets.UTF_8).lines()
        if (offset == bytes.size.toLong()) return emptyList()
        return String(bytes, offset.toInt(), bytes.size - offset.toInt(), Charsets.UTF_8)
            .lines()
    }

    /**
     * NO OFFSET = A WHOLE-FILE RE-SEND, and it must be NAMED as one.
     *
     * This used to count every line in the file, on the reasoning that a
     * journal with no recorded mark has never been seen here so all of it
     * is new. It is the one case where that reasoning is most wrong. A
     * missing agreement is ALSO what makes the full walk re-upload the
     * journal whole (MirrorSync: `known == null || localChanged` →
     * uploadNew), so the single most likely reason there is no offset is
     * that eusync just re-sent a file it had already sent. The digest then
     * described the re-send as the user's activity: a metric tapped three
     * or four times reported as 172 entries (Jim).
     *
     * Capping the count was the first fix here and it was still a lie —
     * "50 entries" is the same false claim in a smaller font. The history
     * is supposed to say WHAT CHANGED, so when this run's window cannot be
     * worked out, the honest sentence is that the file went up again, not
     * a number nobody asked to be cumulative. A count is only ever printed
     * for a window we actually know.
     */
    private fun resentLabel(count: Int): String =
        if (count == 1) "1 journal re-sent in full"
        else "$count journals re-sent in full"

    /**
     * Add the re-send note to a digest, keeping REAL CHANGES FIRST.
     *
     * Both halves can be true at once — a run can carry three new entries
     * and re-send a journal whose agreement was lost — and the ordering
     * matters: what the person actually did is the news, and the transport
     * having repeated itself is a footnote that explains the size of the
     * run without pretending to be activity.
     */
    private fun withResent(digest: String?, resent: Int): String? = when {
        resent <= 0 -> digest
        digest == null -> resentLabel(resent)
        else -> "$digest (${resentLabel(resent)})"
    }

    /** Metric uid → label, from an already-loaded record. */
    fun metricNamesFrom(dataJson: String): Map<String, String> =
        metricNames(java.io.StringReader(dataJson))

    /**
     * Read every journal in [paths] (relative to [root]) and say what is in
     * them.
     *
     * [metricNames] maps a metric uid to its label, so an entry can be
     * reported as "3 for “coffee”" rather than "3 entries". Pass an empty
     * map and the labels are simply omitted — never guessed. Room journals
     * are named from their own room's record under [root].
     */
    fun of(
        root: File,
        paths: List<String>,
        metricNames: Map<String, String> = emptyMap(),
        limit: Int = 4,
        /** See [ofBytes]: where this run's NEW content begins, per path. */
        offsets: Map<String, Long> = emptyMap(),
    ): String? = runCatching {
        digestPaths(
            paths = paths,
            readJournal = { rel ->
                File(root, rel).takeIf { it.isFile && it.length() <= MAX_BYTES }?.readBytes()
            },
            recordNames = { rel ->
                File(root, rel).takeIf { it.isFile }
                    ?.bufferedReader(Charsets.UTF_8)?.use { JournalDigest.metricNames(it) }
            },
            mainNames = metricNames, limit = limit, offsets = offsets,
        )
    }.getOrNull()

    /**
     * THE ONE IMPLEMENTATION — both entry points feed it journal lines.
     *
     * Kept single deliberately: the desktop reads java.io.File and Android
     * reads through SAF, and that difference is about REACHING the bytes,
     * never about what the words should say. Two copies would drift, and
     * the two platforms would start describing the same sync differently.
     */
    private fun digestOf(
        lines: Sequence<String>,
        metricNames: Map<String, String>,
        limit: Int,
    ): String? {
        // ONE ROW IS ONE THING, HOWEVER OFTEN IT WAS SAVED (2026-12-08, second pass). A journal line is a row's
        // whole state at one save, so a quick note typed over a minute is a dozen lines of the same row, and the
        // digest counted lines: "12 quick notes" for one note, "4 for “weight”" for one entry corrected three
        // times, and an entry added then removed as "1 entry, 1 entry removed". Rows are now told apart by
        // their uid (within their table) and each is counted once, as its newest state in this window says.
        // A row with no uid (not a thing the apps write) is still one per line, as before.
        class Seen(var deleted: Boolean, var label: String?, var stamp: Long)
        val rows = LinkedHashMap<String, Seen>()
        var nameless = 0

        // A rolled journal's header carries the writer's watermark
        // ("since"): a row at or below it was already sent before the roll,
        // so it is a re-send, never news (2026-09-26: weeks-old rooms and
        // metrics listed as edited).
        var since = 0L
        for (line in lines) {
            if (line.isBlank()) continue
            val obj = runCatching { JSONObject(line) }.getOrNull() ?: continue
            // The header line names the writer, not a change.
            if (obj.has("kind")) {
                // A SEALED SEGMENT repeats rows the live file already
                // reported when they were news; nothing to say about it.
                if (obj.optBoolean("sealed")) return null
                since = maxOf(since, obj.optLong("since"))
                continue
            }
            val table = obj.optString("table").takeIf { it.isNotBlank() } ?: continue
            if (table in MACHINERY) continue
            // A tombstone is a deletion, and calling it "an entry" would
            // report a removal as an addition.
            val row = obj.optJSONObject("row")
            if (since > 0 && row != null && row.optLong("updatedAt") <= since) continue
            val deleted = row != null && !row.isNull("deletedAt")
            val label = if (table == "metricEntries" && !deleted && row != null)
                row.optString("metricUid").takeIf { it.isNotBlank() }?.let { metricNames[it] }?.takeIf { it.isNotBlank() }
            else null
            val uid = row?.optString("uid").orEmpty()
            val stamp = row?.optLong("updatedAt") ?: 0L
            val id = table + "\u0000" + (if (uid.isNotBlank()) uid else "#${nameless++}")
            val seen = rows[id]
            // the newest state stands; lines of one writer are in stamp order, so an equal stamp is the later line
            if (seen == null) rows[id] = Seen(deleted, label, stamp)
            else if (stamp >= seen.stamp) { seen.deleted = deleted; seen.label = label; seen.stamp = stamp }
        }
        if (rows.isEmpty()) return null
        val perTable = LinkedHashMap<String, Int>()
        // Which metrics were touched, and how often — the single most useful
        // thing in the whole digest, because "entries" alone says nothing
        // about WHAT was tracked.
        val perMetric = LinkedHashMap<String, Int>()
        for ((id, seen) in rows) {
            val table = id.substringBefore('\u0000')
            val key = if (seen.deleted) "$table del" else table
            perTable[key] = (perTable[key] ?: 0) + 1
            seen.label?.let { perMetric[it] = (perMetric[it] ?: 0) + 1 }
        }

        val parts = mutableListOf<String>()
        // Named metrics first: they are the most specific thing we can say.
        perMetric.entries.sortedByDescending { it.value }.take(limit).forEach { (label, n) ->
            parts += "$n for \u201C$label\u201D"
        }
        // Entries already reported BY NAME must not be counted again as a
        // bare "n entries"; only a remainder this device cannot name is.
        val namedEntries = perMetric.entries.sortedByDescending { it.value }
            .take(limit).sumOf { it.value }
        perTable.entries
            .sortedByDescending { it.value }
            .forEach { (key, n) ->
                if (parts.size >= limit + 2) return@forEach
                val deleted = key.endsWith(" del")
                val table = key.removeSuffix(" del")
                val count = if (table == "metricEntries" && !deleted) n - namedEntries else n
                if (count <= 0) return@forEach
                val (one, many) = NAMES[table] ?: return@forEach
                val noun = if (count == 1) one else many
                parts += if (deleted) "$count $noun removed" else "$count $noun"
            }
        return parts.joinToString(", ").takeIf { it.isNotBlank() }
    }

    /**
     * Metric uid → label, read straight from a carried record.
     *
     * Best-effort and cheap: one streamed pass over data.json (only its
     * metrics array is built), and an empty map the
     * moment anything is not as expected. A digest without names is still a
     * digest; a sync that failed because a summary could not be built would
     * be indefensible.
     */
    fun metricNames(root: File): Map<String, String> = runCatching {
        val f = File(root, "data.json")
        if (!f.isFile) return@runCatching emptyMap()
        f.bufferedReader(Charsets.UTF_8).use { metricNames(it) }
    }.getOrDefault(emptyMap())

    /**
     * The uid → label map, STREAMED: only the metrics array is read, one
     * metric at a time ([RecordScan]). Until 2026-11-20 this parsed the
     * whole record (27 MB of text into a String and an org.json tree) after
     * every desktop sync run — a few hundred MB of garbage each time, which
     * is how eusync reached 3.4 GB on an uncapped heap. Shared by both readers.
     */
    fun metricNames(record: java.io.Reader): Map<String, String> = runCatching {
        val out = HashMap<String, String>()
        RecordScan.eachInTopArray(record, "metrics") { text ->
            runCatching { JSONObject(text) }.getOrNull()?.let { m -> labelOf(m)?.let { out[it.first] = it.second } }
            true
        }
        out as Map<String, String>
    }.getOrDefault(emptyMap())

    /** One metric's uid and label, or null when it has neither. */
    private fun labelOf(m: JSONObject): Pair<String, String>? {
        val uid = m.optString("uid").takeIf { it.isNotBlank() } ?: return null
        // The label the user sees is displayName when set, else name —
        // the same precedence the apps use.
        val display = runCatching {
            JSONObject(m.optString("config").ifBlank { "{}" })
                .optString("displayName").takeIf { it.isNotBlank() }
        }.getOrNull()
        val label = display ?: m.optString("name").takeIf { it.isNotBlank() } ?: return null
        return uid to label
    }

    /** A journal larger than this is not worth blocking a sync report on. */
    private const val MAX_BYTES = 8L * 1024 * 1024

    /** Likewise for the record we read metric names out of. */
    private const val MAX_RECORD_BYTES = 64L * 1024 * 1024
}
