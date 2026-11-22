package com.eumeter.common

import org.json.JSONObject

/**
 * THE CARRIER'S FORM (docs/INTEGRATION.md §4): how a family app keeps data
 * eusync can carry between devices without anyone ever being asked to
 * arbitrate. One file per device and kind, `<kind>/<device>.jsonl`, that
 * only its own device writes — the shape eumeter's journals and eusafe's
 * vault already have. Each line is one row's state at one moment:
 *
 *     {"uid":"…","at":1731900000000,"by":"<device>","data":{…}}
 *     {"uid":"…","at":1731900100000,"by":"<device>","gone":true}
 *
 * Reading folds every device's file: per uid, the line with the latest
 * `at` wins (ties: the larger device id, so every device agrees); a `gone`
 * line is a tombstone. A device's file only grows; [compact] rewrites it
 * down to its last line per uid when it gets long. Two devices never write
 * the same file, so a sync never makes a conflict copy of one — and if a
 * copy appears anyway (an old client), [ConflictNames] tells it apart and
 * its lines fold in like any other file's.
 *
 * Plain JSON per line, no schema: each app says what its `data` holds.
 */
object CarryJournal {
    data class Line(val uid: String, val at: Long, val by: String, val data: JSONObject?) {
        val gone: Boolean get() = data == null
        fun text(): String = JSONObject().put("uid", uid).put("at", at).put("by", by).apply {
            if (data == null) put("gone", true) else put("data", data)
        }.toString()
    }

    /** The relpath of [device]'s file for [kind]. */
    fun file(kind: String, device: String): String = "${safe(kind)}/${safe(device)}.jsonl"

    private fun safe(s: String) = s.filter { it.isLetterOrDigit() || it == '-' || it == '_' || it == '.' }.trim('.').ifBlank { "_" }

    fun line(uid: String, at: Long, by: String, data: JSONObject?): String = Line(uid, at, by, data).text()

    /** Lines of one file; a torn last line (a write cut short) is skipped, never fatal. */
    fun parse(text: String): List<Line> = text.lineSequence().mapNotNull { l ->
        if (l.isBlank()) return@mapNotNull null
        runCatching {
            val o = JSONObject(l)
            val uid = o.getString("uid")
            Line(uid, o.getLong("at"), o.optString("by"), if (o.optBoolean("gone")) null else o.optJSONObject("data") ?: JSONObject())
        }.getOrNull()
    }.toList()

    /** Which of two lines for one uid stands. */
    private fun newer(a: Line, b: Line): Line = when {
        a.at != b.at -> if (a.at > b.at) a else b
        else -> if (a.by >= b.by) a else b
    }

    /** Every device's lines folded: uid → the standing line (tombstones included, so a caller can tell gone from never-seen). */
    fun fold(files: Iterable<String>): Map<String, Line> {
        val out = HashMap<String, Line>()
        for (f in files) for (l in parse(f)) out[l.uid] = out[l.uid]?.let { newer(it, l) } ?: l
        return out
    }

    /** The live rows only: uid → data. */
    fun live(files: Iterable<String>): Map<String, JSONObject> =
        fold(files).filterValues { !it.gone }.mapValues { it.value.data!! }

    /**
     * What [device] must append so its file says [now] (uid → data), given
     * the fold of everything it has seen: a line for each row that is new or
     * changed, and a tombstone for each live row it no longer has. Rows it
     * never knew about are left alone — another device's addition is not
     * this device's deletion.
     */
    fun diff(seen: Map<String, Line>, now: Map<String, JSONObject>, device: String, at: Long): List<String> {
        val out = ArrayList<String>()
        for ((uid, data) in now) {
            val was = seen[uid]
            if (was == null || was.gone || !same(was.data!!, data)) out += line(uid, at, device, data)
        }
        return out
    }

    /** Tombstones for [uids] that are live in [seen] (the device deleted them). */
    fun deletions(seen: Map<String, Line>, uids: Collection<String>, device: String, at: Long): List<String> =
        uids.filter { seen[it]?.gone == false }.map { line(it, at, device, null) }

    /** [text] (one device's file) down to its last line per uid, in order of time. */
    fun compact(text: String): String {
        val last = LinkedHashMap<String, Line>()
        for (l in parse(text)) last[l.uid] = last[l.uid]?.let { newer(it, l) } ?: l
        return last.values.sortedBy { it.at }.joinToString("") { it.text() + "\n" }
    }

    private fun same(a: JSONObject, b: JSONObject): Boolean = canon(a) == canon(b)
    private fun canon(o: Any?): String = when (o) {
        is JSONObject -> o.keys().asSequence().sorted().joinToString(",", "{", "}") { "\"$it\":" + canon(o.opt(it)) }
        is org.json.JSONArray -> (0 until o.length()).joinToString(",", "[", "]") { canon(o.opt(it)) }
        is String -> JSONObject.quote(o)
        null, JSONObject.NULL -> "null"
        else -> o.toString()
    }
}
