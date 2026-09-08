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
        "layouts", "roomLayouts", "writers", "journalWatermarks",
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
         *  with no offset is a journal this device has never seen — all of
         *  it is new. */
        offsets: Map<String, Long> = emptyMap(),
    ): String? = runCatching {
        val lines = mutableListOf<String>()
        for (rel in paths) {
            if (!rel.startsWith("journal/") || !rel.endsWith(".jsonl")) continue
            val bytes = read(rel) ?: continue
            if (bytes.size > MAX_BYTES) continue
            lines += newLinesOf(bytes, offsets[rel] ?: 0L)
        }
        digestOf(lines.asSequence(), metricNames, limit)
    }.getOrNull()

    /**
     * The lines appended after [offset]. Append-only journals end every
     * write on a line boundary, so the offset lands on one; if a journal
     * was ever rewritten shorter (offset beyond the end), NOTHING is
     * counted rather than everything twice — and if the slice ever starts
     * mid-line, that fragment fails to parse and degrades to silence,
     * which is this reader's contract.
     */
    private fun newLinesOf(bytes: ByteArray, offset: Long): List<String> {
        if (offset <= 0L) return String(bytes, Charsets.UTF_8).lines()
        if (offset >= bytes.size) return emptyList()
        return String(bytes, offset.toInt(), bytes.size - offset.toInt(), Charsets.UTF_8)
            .lines()
    }

    /** Metric uid → label, from an already-loaded record. */
    fun metricNamesFrom(dataJson: String): Map<String, String> = runCatching {
        namesFrom(JSONObject(dataJson))
    }.getOrDefault(emptyMap())

    /**
     * Read every journal in [paths] (relative to [root]) and say what is in
     * them.
     *
     * [metricNames] maps a metric uid to its label, so an entry can be
     * reported as "3 for “coffee”" rather than "3 entries". Pass an empty
     * map and the labels are simply omitted — never guessed.
     */
    fun of(
        root: File,
        paths: List<String>,
        metricNames: Map<String, String> = emptyMap(),
        limit: Int = 4,
        /** See [ofBytes]: where this run's NEW content begins, per path. */
        offsets: Map<String, Long> = emptyMap(),
    ): String? = runCatching {
        val lines = sequence {
            for (rel in paths) {
                if (!rel.startsWith("journal/") || !rel.endsWith(".jsonl")) continue
                val f = File(root, rel)
                if (!f.isFile || f.length() > MAX_BYTES) continue
                yieldAll(newLinesOf(f.readBytes(), offsets[rel] ?: 0L))
            }
        }
        digestOf(lines, metricNames, limit)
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
        val perTable = LinkedHashMap<String, Int>()
        // Which metrics were touched, and how often — the single most useful
        // thing in the whole digest, because "entries" alone says nothing
        // about WHAT was tracked.
        val perMetric = LinkedHashMap<String, Int>()

        for (line in lines) {
            if (line.isBlank()) continue
            val obj = runCatching { JSONObject(line) }.getOrNull() ?: continue
            // The header line names the writer, not a change.
            if (obj.has("kind")) continue
            val table = obj.optString("table").takeIf { it.isNotBlank() } ?: continue
            if (table in MACHINERY) continue
            // A tombstone is a deletion, and calling it "an entry" would
            // report a removal as an addition.
            val row = obj.optJSONObject("row")
            val deleted = row != null && !row.isNull("deletedAt")
            val key = if (deleted) "$table del" else table
            perTable[key] = (perTable[key] ?: 0) + 1
            if (table == "metricEntries" && !deleted && row != null) {
                val uid = row.optString("metricUid").takeIf { it.isNotBlank() }
                val label = uid?.let { metricNames[it] }?.takeIf { it.isNotBlank() }
                if (label != null) perMetric[label] = (perMetric[label] ?: 0) + 1
            }
        }
        if (perTable.isEmpty()) return null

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
     * Best-effort and cheap: one parse of data.json, and an empty map the
     * moment anything is not as expected. A digest without names is still a
     * digest; a sync that failed because a summary could not be built would
     * be indefensible.
     */
    fun metricNames(root: File): Map<String, String> = runCatching {
        val f = File(root, "data.json")
        if (!f.isFile || f.length() > MAX_RECORD_BYTES) return@runCatching emptyMap()
        namesFrom(JSONObject(f.readText()))
    }.getOrDefault(emptyMap())

    /** The uid → label map, from a parsed record. Shared by both readers. */
    private fun namesFrom(record: JSONObject): Map<String, String> {
        val arr = record.optJSONArray("metrics") ?: return emptyMap()
        val out = HashMap<String, String>(arr.length())
        for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            val uid = m.optString("uid").takeIf { it.isNotBlank() } ?: continue
            // The label the user sees is displayName when set, else name —
            // the same precedence the apps use.
            val display = runCatching {
                JSONObject(m.optString("config").ifBlank { "{}" })
                    .optString("displayName").takeIf { it.isNotBlank() }
            }.getOrNull()
            val label = display ?: m.optString("name").takeIf { it.isNotBlank() } ?: continue
            out[uid] = label
        }
        return out
    }

    /** A journal larger than this is not worth blocking a sync report on. */
    private const val MAX_BYTES = 8L * 1024 * 1024

    /** Likewise for the record we read metric names out of. */
    private const val MAX_RECORD_BYTES = 64L * 1024 * 1024
}
