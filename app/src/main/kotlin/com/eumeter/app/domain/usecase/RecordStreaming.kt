package com.eumeter.app.domain.usecase

import android.util.JsonReader
import android.util.JsonToken
import com.eumeter.app.domain.sync.Journal
import com.eumeter.app.domain.sync.MergeCore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream

/**
 * Whole-record files read with FLAT MEMORY.
 *
 * data.json is the entire record (~14 MB on the phone). Parsed into a
 * JSONObject tree it costs several times that, and the heap is 256 MB — ONE
 * tree fits beside the export, TWO do not. On 2026-09-26 a reconnect left a
 * data.conflict-1.json beside data.json; every backup parsed both, died of
 * OutOfMemoryError within seconds, and so never reached the merge that
 * deletes the copy. The app crash-looped on every open and every sync.
 *
 * So a second copy is never parsed whole: it is streamed row by row into
 * the one tree already held. Journals likewise: read a line at a time and
 * kept only as the newest version per row, which is all the ingest planner
 * ever uses (IngestPlanner.plan keeps the best stamp per uid).
 */
internal object RecordStreaming {

    /** True when the two records differ in anything but their exportedAt
     *  line — MergeCore.snapshotChanged, a line at a time off two streams. */
    fun recordsDiffer(a: InputStream, b: InputStream): Boolean {
        val ra = a.bufferedReader(Charsets.UTF_8)
        val rb = b.bufferedReader(Charsets.UTF_8)
        while (true) {
            val la = ra.readLine()
            val lb = rb.readLine()
            if (la == null || lb == null) return la != lb
            if (la == lb) continue
            if (la.replace(MergeCore.EXPORTED_AT_LINE, "") != lb.replace(MergeCore.EXPORTED_AT_LINE, "")) return true
        }
    }

    /**
     * One pass over a record copy: the arrays in [keepWhole] (small ones —
     * writers, settings, layouts) come back whole; every row of the
     * [rowTables] goes to [onRow] one at a time and is not kept here.
     * Everything else is skipped unread. Null when the copy could not be read
     * to the end (rows delivered before that stay valid — every row is
     * idempotent — but the caller must not treat the copy as merged).
     */
    fun scanCopy(
        input: InputStream,
        keepWhole: Set<String>,
        rowTables: Set<String>,
        onRow: (String, JSONObject) -> Unit,
    ): JSONObject? = runCatching {
        val small = JSONObject()
        JsonReader(input.bufferedReader(Charsets.UTF_8)).use { r ->
            r.beginObject()
            while (r.hasNext()) {
                val name = r.nextName()
                when {
                    name in keepWhole -> small.put(name, readValue(r) ?: JSONObject.NULL)
                    name in rowTables && r.peek() == JsonToken.BEGIN_ARRAY -> {
                        r.beginArray()
                        while (r.hasNext()) {
                            val v = readValue(r)
                            if (v is JSONObject) onRow(name, v)
                        }
                        r.endArray()
                    }
                    else -> r.skipValue()
                }
            }
            r.endObject()
        }
        small
    }.getOrNull()

    /**
     * One pass over a record copy, each table's rows handed to the consumer
     * [consumerFor] gives for it (null: skipped unread). False when the copy
     * could not be read to the end — rows already handed over stay valid
     * (retention only adds rows or newer versions), but the caller must not
     * treat the copy as merged.
     */
    fun streamCopy(input: InputStream, consumerFor: (String) -> ((JSONObject) -> Unit)?): Boolean =
        runCatching {
            JsonReader(input.bufferedReader(Charsets.UTF_8)).use { r ->
                r.beginObject()
                while (r.hasNext()) {
                    val name = r.nextName()
                    val consume = consumerFor(name)
                    if (consume == null || r.peek() != JsonToken.BEGIN_ARRAY) {
                        r.skipValue()
                        continue
                    }
                    r.beginArray()
                    while (r.hasNext()) {
                        val v = readValue(r)
                        if (v is JSONObject) consume(v)
                    }
                    r.endArray()
                }
                r.endObject()
            }
            true
        }.getOrDefault(false)

    /** Streams a journal file line by line into [sink]. False if reading failed
     *  part-way (rows already delivered stay valid — every row is idempotent). */
    fun forEachJournalRow(input: InputStream, sink: (String, JSONObject) -> Unit): Boolean =
        forEachJournalRow(input, null, sink)

    /** As above; [onSince] is told the header's `since` when the stream
     *  starts at the header (a first read, or a rolled journal). */
    fun forEachJournalRow(
        input: InputStream,
        onSince: ((Long) -> Unit)?,
        sink: (String, JSONObject) -> Unit,
    ): Boolean =
        runCatching {
            input.bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (l in lines) {
                    val parsed = Journal.parseLine(l)
                    if (parsed != null) sink(parsed.first, parsed.second)
                    else if (onSince != null) Journal.sinceOf(l).takeIf { it > 0L }?.let(onSince)
                }
            }
            true
        }.getOrDefault(false)

    /** The same values org.json's own parser produces, so a streamed row is
     *  indistinguishable from one read by JSONObject(text). */
    private fun readValue(r: JsonReader): Any? = when (r.peek()) {
        JsonToken.BEGIN_OBJECT -> {
            val o = JSONObject()
            r.beginObject()
            while (r.hasNext()) {
                val n = r.nextName()
                o.put(n, readValue(r) ?: JSONObject.NULL)
            }
            r.endObject()
            o
        }
        JsonToken.BEGIN_ARRAY -> {
            val a = JSONArray()
            r.beginArray()
            while (r.hasNext()) a.put(readValue(r) ?: JSONObject.NULL)
            r.endArray()
            a
        }
        JsonToken.STRING -> r.nextString()
        JsonToken.NUMBER -> number(r.nextString())
        JsonToken.BOOLEAN -> r.nextBoolean()
        JsonToken.NULL -> { r.nextNull(); JSONObject.NULL }
        else -> { r.skipValue(); null }
    }

    private fun number(s: String): Any {
        if (s.none { it == '.' || it == 'e' || it == 'E' }) {
            s.toLongOrNull()?.let { l ->
                return if (l in Int.MIN_VALUE..Int.MAX_VALUE) l.toInt() else l
            }
        }
        return s.toDoubleOrNull() ?: s
    }
}

/**
 * Foreign rows for the ingest, newest version per uid — IngestPlanner's own
 * selection (first seen wins a tie), applied while reading so a long journal
 * of repeated edits costs one row per record row, not one per edit.
 * Uid-less rows are kept as-is (the planner counts and skips them).
 */
internal class ForeignRows(
    /** Rows this rejects are known locally at the same stamp or newer — the
     *  planner would skip them, so they are never held (see [LocalStamps]). */
    private val keep: (String, JSONObject) -> Boolean = { _, _ -> true },
) {
    private val byTable = LinkedHashMap<String, LinkedHashMap<String, JSONObject>>()
    private val uidless = LinkedHashMap<String, MutableList<JSONObject>>()

    fun add(table: String, row: JSONObject) {
        if (!keep(table, row)) return
        val uid = MergeCore.uidOf(row)
        if (uid == null) {
            uidless.getOrPut(table) { mutableListOf() } += row
            return
        }
        val m = byTable.getOrPut(table) { LinkedHashMap() }
        val cur = m[uid]
        if (cur == null || MergeCore.newer(row, cur)) m[uid] = row
    }

    fun toMap(): Map<String, List<JSONObject>> =
        (byTable.keys + uidless.keys).associateWith { t ->
            byTable[t]?.values.orEmpty().toList() + uidless[t].orEmpty()
        }
}

/**
 * How far each foreign journal has been read. A mark is the byte count read
 * plus a hash of the file's first [HEAD] bytes: a journal only grows at its
 * end, so while its head is unchanged everything before the mark is known.
 * A changed head (the writer rolled it) or a shorter file means start over.
 */
internal class JournalReadMarks(private val file: File) {
    /** [maxStamp]: the highest row stamp read from this journal so far —
     *  what a later header's `since` is checked against (a journal
     *  compacted past it has a hole this device never read). */
    data class Mark(val offset: Long, val head: Int, val maxStamp: Long = 0L)

    fun load(): Map<String, Mark> = runCatching {
        val o = org.json.JSONObject(file.readText())
        o.keys().asSequence().associateWith { k ->
            val m = o.getJSONObject(k)
            Mark(m.getLong("offset"), m.getInt("head"), m.optLong("maxStamp", 0L))
        }
    }.getOrDefault(emptyMap())

    fun save(marks: Map<String, Mark>) {
        runCatching {
            val o = org.json.JSONObject()
            marks.forEach { (k, m) -> o.put(k, org.json.JSONObject().put("offset", m.offset).put("head", m.head).put("maxStamp", m.maxStamp)) }
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(o.toString())
            if (!tmp.renameTo(file)) file.writeText(o.toString())
        }
    }

    /** Runs in a row the marks were held back for rows that may yet be taken (IngestSkips.marks). */
    fun heldRuns(): Int = runCatching { File(file.parentFile, file.name + ".held").readText().trim().toInt() }.getOrDefault(0)

    fun setHeldRuns(n: Int) {
        val f = File(file.parentFile, file.name + ".held")
        runCatching { if (n <= 0) f.delete() else if (heldRuns() != n) f.writeText(n.toString()) }
    }

    companion object {
        private const val HEAD = 4096

        /**
         * Positions [input] after what [prev] already covered (or at the
         * start, when the journal was rolled) and returns a stream that
         * counts what the caller then reads; [Resumed.mark] is the mark to
         * save once the caller has read to the end. [input] must support
         * mark/reset (a BufferedInputStream) for the head check.
         */
        fun resume(input: java.io.BufferedInputStream, prev: Mark?): Resumed {
            input.mark(HEAD + 1)
            val head = ByteArray(HEAD)
            var n = 0
            while (n < HEAD) {
                val r = input.read(head, n, HEAD - n)
                if (r < 0) break
                n += r
            }
            val headHash = head.copyOf(n).contentHashCode()
            var pos = n.toLong()
            if (prev != null && prev.head == headHash && prev.offset >= n) {
                var toSkip = prev.offset - n
                while (toSkip > 0) {
                    val k = input.skip(toSkip)
                    if (k <= 0) break
                    toSkip -= k
                    pos += k
                }
            } else {
                input.reset()
                pos = 0
            }
            return Resumed(input, pos, headHash)
        }
    }

    /** The rest of a journal, counted as it is read. */
    class Resumed(input: InputStream, private val start: Long, private val head: Int) :
        java.io.FilterInputStream(input) {
        private var count = 0L
        override fun read(): Int = super.read().also { if (it >= 0) count++ }
        override fun read(b: ByteArray, off: Int, len: Int): Int =
            super.read(b, off, len).also { if (it > 0) count += it }
        override fun skip(n: Long): Long = super.skip(n).also { count += it }
        val mark: Mark get() = Mark(start + count, head)
    }
}

/**
 * uid → updatedAt of every synced row in the local database, per record
 * table: a few MB for the whole record, where the rows themselves were the
 * whole record again. A foreign row is a CANDIDATE for the ingest only if it
 * has no uid, its uid is unknown here, or it is newer — exactly the rows
 * IngestPlanner acts on; everything else it would skip.
 */
internal class LocalStamps(private val byTable: Map<String, Map<String, Held>>) {
    /** The version held: its stamp and who wrote it (an equal stamp goes to the greater writer, MergeCore.newer). */
    class Held(val updatedAt: Long, val writerId: String)

    fun isCandidate(table: String, row: JSONObject): Boolean {
        val uid = MergeCore.uidOf(row) ?: return true
        val local = byTable[table]?.get(uid) ?: return true
        return MergeCore.newer(MergeCore.stampOf(row), MergeCore.writerOf(row), local.updatedAt, local.writerId)
    }

    companion object {
        /** A table's index from its (uid, stamp, writer) rows; the few writer ids are held once each. */
        fun of(rows: List<com.eumeter.app.data.local.dao.UidStamp>): Map<String, Held> {
            val names = HashMap<String, String>()
            return rows.associate { r ->
                val w = r.writerId.orEmpty()
                r.uid to Held(r.updatedAt, names.getOrPut(w) { w })
            }
        }
    }
}
