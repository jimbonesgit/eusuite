package com.eumeter.ui.files.core

import java.io.Reader

/**
 * ONE STREAMED PASS OVER A RECORD (data.json, ~12 MB): the small tables
 * eufiles' record navigator needs, as text, and a TALLY of one big table —
 * how many live rows each key has and the newest time among them — without
 * ever holding the big table (project_snapshot_oom: never materialise the
 * record). Each element of a tallied array is walked field by field; only
 * the few wanted scalars of its top level are read, everything else is
 * skipped character by character.
 */
object RecordScan {

    /**
     * What to count in a big array: rows grouped by [keyField] (a string), newest [timeField] (a number), rows whose
     * [deadField] is set left out. [resetField] (eumeter's `isReset`): such rows are blank slates, not versions —
     * counted apart ([Tally.resets], [Tally.newestReset]). [groupField] (`sessionUid`): each key's rows also tallied
     * by that field's value ([Tally.groups]; "" = none). [overlay]: newer copies of some rows by uid (a folder's
     * journals, read first) — a row of the array with such a uid is weighed against its copy by `updatedAt` and
     * only the newer is counted.
     */
    data class TallySpec(
        val keyField: String, val timeField: String, val deadField: String = "deletedAt",
        val resetField: String? = null, val groupField: String? = null,
        val overlay: Map<String, org.json.JSONObject> = emptyMap(),
    )

    /**
     * One key's rows: [count] and [newest] of the live rows that are not resets, [first] the oldest of them;
     * [resets] and [newestReset] of the blank slates; [groups] the same per [TallySpec.groupField] value.
     */
    data class Tally(
        var count: Int = 0, var newest: Long = 0L, var first: Long = 0L,
        var resets: Int = 0, var newestReset: Long = 0L,
        var groups: HashMap<String, Tally>? = null,
    ) {
        internal fun add(time: Long, reset: Boolean, group: String?) {
            if (reset) { resets++; if (time > newestReset) newestReset = time }
            else { count++; if (time > newest) newest = time; if (first == 0L || time < first) first = time }
            if (group != null) (groups ?: HashMap<String, Tally>().also { groups = it }).getOrPut(group) { Tally() }.add(time, reset, null)
        }
        /** The newest row is a blank slate: what eumeter shows now is empty. */
        val emptyNow: Boolean get() = newestReset > 0L && newestReset >= newest
    }

    class Result(val arrays: Map<String, String>, val tallies: Map<String, Map<String, Tally>>)

    fun scan(r: Reader, arrays: Set<String>, tallies: Map<String, TallySpec> = emptyMap()): Result {
        val got = HashMap<String, String>()
        val counted = HashMap<String, HashMap<String, Tally>>()
        val inp = In(r)
        if (inp.skipWs() != '{') return Result(got, counted)
        while (true) {
            var c = inp.skipWs() ?: break
            if (c == '}') break
            if (c == ',') c = inp.skipWs() ?: break
            if (c != '"') break
            val k = readString(inp)
            if (inp.skipWs() != ':') break
            val v = inp.skipWs() ?: break
            val spec = tallies[k]
            when {
                k in arrays && v == '[' -> got[k] = "[" + capture(inp)
                spec != null && v == '[' -> counted[k] = tallyArray(inp, spec)
                else -> skipValue(inp, v)
            }
        }
        // a record without the array at all still has its overlay's rows (a journal written before any snapshot)
        for ((k, spec) in tallies) if (k !in counted && spec.overlay.isNotEmpty()) counted[k] = tallyArray(In("]".reader()), spec)
        return Result(got, counted)
    }

    private fun tallyArray(inp: In, spec: TallySpec): HashMap<String, Tally> {
        val out = HashMap<String, Tally>()
        // the array's own copies of rows the overlay holds too (only those are kept, as their few fields)
        class Seen(val key: String?, val time: Long, val dead: Boolean, val reset: Boolean, val group: String?, val stamp: Long)
        val shadowed = HashMap<String, Seen>()
        fun count(key: String?, time: Long, dead: Boolean, reset: Boolean, group: String?) {
            if (key != null && !dead) out.getOrPut(key) { Tally() }.add(time, reset, if (spec.groupField != null) group.orEmpty() else null)
        }
        fun flag(tok: String) = tok != "null" && tok != "0" && tok != "false"
        loop@ while (true) {
            val c = inp.skipWs() ?: break
            when (c) {
                ']' -> break@loop
                ',' -> continue@loop
                '{' -> {
                    var key: String? = null; var time = 0L; var dead = false; var reset = false; var group: String? = null
                    var uid: String? = null; var stamp = 0L
                    while (true) {
                        var d = inp.skipWs() ?: break@loop
                        if (d == '}') break
                        if (d == ',') d = inp.skipWs() ?: break@loop
                        if (d == '}') break
                        if (d != '"') break@loop
                        val f = readString(inp)
                        if (inp.skipWs() != ':') break@loop
                        val v = inp.skipWs() ?: break@loop
                        val scalar = v != '"' && v != '{' && v != '['
                        when {
                            f == spec.keyField && v == '"' -> key = readString(inp)
                            f == spec.groupField && v == '"' -> group = readString(inp).ifEmpty { null }
                            f == "uid" && v == '"' && spec.overlay.isNotEmpty() -> uid = readString(inp)
                            scalar && (f == spec.timeField || f == spec.deadField || f == spec.resetField || (f == "updatedAt" && spec.overlay.isNotEmpty())) -> {
                                val tok = readToken(inp, v)
                                val n = tok.toLongOrNull() ?: tok.toDoubleOrNull()?.toLong() ?: 0L
                                when (f) {
                                    spec.timeField -> time = n
                                    spec.deadField -> dead = flag(tok)
                                    spec.resetField -> reset = flag(tok)
                                    else -> stamp = n
                                }
                            }
                            else -> skipValue(inp, v)
                        }
                    }
                    if (uid != null && uid in spec.overlay) shadowed[uid] = Seen(key, time, dead, reset, group, stamp)
                    else count(key, time, dead, reset, group)
                }
                else -> skipValue(inp, c)
            }
        }
        // the overlay's rows: each counted once — the overlay's copy, unless the array's is newer (then that one)
        for ((uid, row) in spec.overlay) {
            val mine = shadowed[uid]
            if (mine != null && mine.stamp > ((row.opt("updatedAt") as? Number)?.toLong() ?: 0L)) {
                count(mine.key, mine.time, mine.dead, mine.reset, mine.group); continue
            }
            fun str(f: String?) = f?.let { (row.opt(it) as? String)?.ifEmpty { null } }
            fun num(f: String) = (row.opt(f) as? Number)?.toLong() ?: 0L
            fun on(f: String?) = f != null && when (val x = row.opt(f)) { is Boolean -> x; is Number -> x.toLong() != 0L; else -> false }
            count(str(spec.keyField), num(spec.timeField), on(spec.deadField), on(spec.resetField), str(spec.groupField))
        }
        return out
    }

    private fun readToken(inp: In, first: Char): String {
        val sb = StringBuilder().append(first)
        while (true) {
            val c = inp.read() ?: return sb.toString()
            if (c == ',' || c == '}' || c == ']' || c.isWhitespace()) { inp.unread(c); return sb.toString() }
            sb.append(c)
        }
    }

    private fun readString(inp: In): String {
        val sb = StringBuilder()
        while (true) {
            val c = inp.read() ?: return sb.toString()
            if (c == '\\') {
                val n = inp.read() ?: return sb.toString()
                when (n) {
                    'n' -> sb.append('\n'); 't' -> sb.append('\t'); 'r' -> sb.append('\r')
                    'u' -> { val h = CharArray(4) { inp.read() ?: '0' }; sb.append(String(h).toIntOrNull(16)?.toChar() ?: '?') }
                    else -> sb.append(n)
                }
                continue
            }
            if (c == '"') return sb.toString()
            sb.append(c)
        }
    }

    private fun capture(inp: In): String {
        val sb = StringBuilder(); var depth = 1
        while (depth > 0) {
            val c = inp.read() ?: break
            sb.append(c)
            when (c) {
                '"' -> while (true) { val d = inp.read() ?: break; sb.append(d); if (d == '\\') { inp.read()?.let(sb::append) } else if (d == '"') break }
                '[', '{' -> depth++
                ']', '}' -> depth--
            }
        }
        return sb.toString()
    }

    private fun skipValue(inp: In, first: Char) {
        when (first) {
            '"' -> { while (true) { val c = inp.read() ?: return; if (c == '\\') inp.read() else if (c == '"') return } }
            '{', '[' -> {
                var depth = 1
                while (depth > 0) {
                    when (inp.read() ?: return) {
                        '"' -> skipValue(inp, '"')
                        '{', '[' -> depth++
                        '}', ']' -> depth--
                    }
                }
            }
            else -> while (true) { val c = inp.read() ?: return; if (c == ',' || c == '}' || c == ']') { inp.unread(c); return } }
        }
    }

    private class In(private val r: Reader) {
        private val buf = CharArray(64 * 1024); private var pos = 0; private var len = 0; private var back: Char? = null
        fun read(): Char? {
            back?.let { back = null; return it }
            if (pos == len) { len = r.read(buf); pos = 0; if (len <= 0) { len = 0; return null } }
            return buf[pos++]
        }
        fun unread(c: Char) { back = c }
        fun skipWs(): Char? { while (true) { val c = read() ?: return null; if (!c.isWhitespace()) return c } }
    }
}
