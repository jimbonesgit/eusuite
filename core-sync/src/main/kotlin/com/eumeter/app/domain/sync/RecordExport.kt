package com.eumeter.app.domain.sync

import org.json.JSONArray
import org.json.JSONObject
import java.io.Writer

/**
 * THE RECORD, WRITTEN A ROW AT A TIME.
 *
 * A record is a few thousand rows, but its size is their CONTENT — note text,
 * entry values. Every decision the export makes about a row (which room it
 * belongs to, whether it stays out of the main record, whether an old copy's
 * version is newer) reads only its identity and links: uid, stamp, writer,
 * roomUid/sessionUid/metricUid/…, and the legacy key fields. So the bulk
 * tables are held as LIGHT rows carrying exactly those fields, the decisions
 * run on them — through the very same [RoomScope.filterRecord] and
 * [RoomScope.stripRoomScope] and [MergeCore] retention rules, so they cannot
 * drift — and each output's full rows are produced one at a time as it is
 * written. The small structural tables (rooms, metrics, drawers, surveys,
 * layouts…) stay whole: the scope rules need them and they are small.
 *
 * Output is byte-identical to building the whole tree and calling
 * toString(2) (RecordExportTest proves it on generated records).
 *
 * Pure Kotlin + org.json, like [MergeCore].
 */
object RecordExport {

    /** Tables holding the record's bulk — streamed, never built as a tree. */
    val BULK_TABLES: Set<String> = setOf(
        "pulses", "notes", "audioRecordings", "hues", "metricEntries",
        "goalExprHistory", "surveyResponses", "answers", "annotations",
    )

    /** Everything a scope, strip, retention or watermark decision reads. */
    private val LIGHT_FIELDS = listOf(
        "uid", "updatedAt", "writerId", "roomUid", "sessionUid", "metricUid",
        "responseUid", "entryUid", "inRoomOnly",
    )

    /** Position of a light row in the view it was made from. */
    const val POS = "__pos"

    fun lightOf(table: String, row: JSONObject): JSONObject {
        val o = JSONObject()
        for (f in LIGHT_FIELDS) if (row.has(f)) o.put(f, row.opt(f))
        MergeCore.MERGE_IDENTITY[table]?.forEach { f -> if (row.has(f)) o.put(f, row.opt(f)) }
        return o
    }

    /** One bulk table as rows [0, size): a light row per position, and the
     *  full row produced only when asked for. */
    class BulkView(val lights: List<JSONObject>, private val rowAt: (Int) -> JSONObject) {
        val size: Int get() = lights.size
        fun row(i: Int): JSONObject = rowAt(i)

        companion object {
            /** A view of a source's rows, lighted once up front. */
            fun of(table: String, count: Int, rowAt: (Int) -> JSONObject): BulkView =
                BulkView((0 until count).map { lightOf(table, rowAt(it)) }, rowAt)

            /** The rows of [base] that [lights] (carrying [POS]) select, in order. */
            fun selected(lights: JSONArray, base: BulkView): BulkView {
                val picked = (0 until lights.length()).map { lights.getJSONObject(it) }
                return BulkView(picked) { i -> base.row(picked[i].getInt(POS)) }
            }
        }
    }

    /**
     * [MergeCore.Retention] over a [BulkView]: old copies' rows offered one
     * at a time; a newer version replaces its row in place, an unknown one is
     * appended — judged on light rows, holding only the rows that win.
     */
    class Retainer(private val table: String, private val base: BulkView) {
        private val keyFields = MergeCore.MERGE_IDENTITY.getValue(table)
        private val byUid = HashMap<String, Int>()
        private val seenLegacy = HashSet<String>()
        private val stamps = ArrayList<Long>(base.size)
        private val writers = ArrayList<String>(base.size)
        private val replaced = HashMap<Int, JSONObject>()
        private val appended = ArrayList<JSONObject>()

        init {
            base.lights.forEachIndexed { i, row ->
                MergeCore.uidOf(row)?.let { byUid[it] = i }
                seenLegacy += MergeCore.identityKey(row, keyFields)
                stamps += MergeCore.stampOf(row)
                writers += MergeCore.writerOf(row)
            }
        }

        fun offer(entry: JSONObject) {
            val uid = MergeCore.uidOf(entry)
            if (uid != null) {
                val at = byUid[uid]
                if (at != null) {
                    if (MergeCore.newer(MergeCore.stampOf(entry), MergeCore.writerOf(entry), stamps[at], writers[at])) {
                        stamps[at] = MergeCore.stampOf(entry)
                        writers[at] = MergeCore.writerOf(entry)
                        if (at < base.size) replaced[at] = entry else appended[at - base.size] = entry
                    }
                    return
                }
                byUid[uid] = base.size + appended.size
                seenLegacy += MergeCore.identityKey(entry, keyFields)
            } else {
                val key = MergeCore.identityKey(entry, keyFields)
                if (key in seenLegacy) return
                seenLegacy += key
            }
            stamps += MergeCore.stampOf(entry)
            writers += MergeCore.writerOf(entry)
            appended += entry
        }

        fun merged(): BulkView {
            if (replaced.isEmpty() && appended.isEmpty()) return base
            val n = base.size
            val lights = ArrayList<JSONObject>(n + appended.size)
            for (i in 0 until n) lights += replaced[i]?.let { lightOf(table, it) } ?: base.lights[i]
            appended.forEach { lights += lightOf(table, it) }
            val rep = replaced
            val app = appended
            return BulkView(lights) { i -> if (i < n) rep[i] ?: base.row(i) else app[i - n] }
        }
    }

    /**
     * [small] (a whole record whose bulk arrays are empty placeholders) with
     * each bulk table's light rows in place, each tagged with its [POS] in
     * [bulk] — the record the scope rules run on. Small arrays are shared.
     */
    fun skeleton(small: JSONObject, bulk: Map<String, BulkView>): JSONObject {
        val out = JSONObject()
        for (k in small.keys()) {
            val view = bulk[k]
            if (view == null) {
                out.put(k, small.opt(k))
            } else {
                out.put(k, JSONArray().also { arr ->
                    view.lights.forEachIndexed { i, l -> arr.put(JSONObject(l.toString()).put(POS, i)) }
                })
            }
        }
        return out
    }

    /** A value as `toString(2)` renders it nested at [indent]: containers
     *  are their own `toString(2)` re-indented, scalars compact. */
    private fun render(v: Any?, indent: String): String = when (v) {
        is JSONObject, is JSONArray -> {
            val text = if (v is JSONObject) v.toString(2) else (v as JSONArray).toString(2)
            text.replace("\n", "\n$indent")
        }
        else -> JSONArray().put(v ?: JSONObject.NULL).toString().let { it.substring(1, it.length - 1) }
    }

    /**
     * Writes [obj] exactly as `toString(2)` would, with every bulk table's
     * rows taken from [bulk] one at a time. [onRow] sees every row of every
     * merge table as it goes (journals); `journalWatermarks` is computed from
     * every row's writer and stamp before anything is written.
     */
    fun write(
        obj: JSONObject,
        bulk: Map<String, BulkView>,
        out: Writer,
        onRow: (String, JSONObject) -> Unit = { _, _ -> },
    ) {
        // Watermarks up front, from the light rows (they carry writer and
        // stamp) and the small arrays — never dependent on key order.
        val marks = JSONObject()
        fun mark(row: JSONObject) {
            (row.opt("writerId") as? String)?.takeIf { it.isNotBlank() }?.let { w ->
                val s = MergeCore.stampOf(row)
                if (s > marks.optLong(w, 0L)) marks.put(w, s)
            }
        }
        // In MERGE_IDENTITY order, as the whole-tree export built them: the
        // writers' order inside the object is part of the bytes.
        for (k in MergeCore.MERGE_IDENTITY.keys) {
            if (!obj.has(k)) continue
            val view = bulk[k]
            if (view != null) view.lights.forEach(::mark)
            else obj.optJSONArray(k)?.let { a ->
                for (i in 0 until a.length()) a.optJSONObject(i)?.let(::mark)
            }
        }
        fun see(table: String, row: JSONObject) = onRow(table, row)
        out.write("{")
        var first = true
        for (k in obj.keys()) {
            out.write(if (first) "\n" else ",\n")
            first = false
            val view = bulk[k]
            val v: Any? = when {
                view != null -> null
                k == "journalWatermarks" -> marks
                else -> obj.opt(k)
            }
            if (view == null && v is JSONArray && k in MergeCore.MERGE_IDENTITY) {
                for (i in 0 until v.length()) v.optJSONObject(i)?.let { see(k, it) }
            }
            if (view != null || (v is JSONArray && v.length() > 0)) {
                out.write("  ")
                out.write(JSONObject.quote(k))
                out.write(": [")
                val count = view?.size ?: (v as JSONArray).length()
                for (i in 0 until count) {
                    val row: Any? = if (view != null) view.row(i) else (v as JSONArray).opt(i)
                    if (view != null) see(k, row as JSONObject)
                    out.write(if (i == 0) "\n" else ",\n")
                    out.write("    ")
                    out.write(render(row, "    "))
                }
                out.write(if (count == 0) "]" else "\n  ]")
            } else {
                out.write("  ")
                out.write(JSONObject.quote(k))
                out.write(": ")
                out.write(render(v, "  "))
            }
        }
        out.write(if (first) "}" else "\n}")
    }
}
