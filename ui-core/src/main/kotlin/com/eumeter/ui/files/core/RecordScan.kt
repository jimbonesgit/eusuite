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

    /** What to count in a big array: rows grouped by [keyField] (a string), newest [timeField] (a number), rows whose [deadField] is set left out. */
    data class TallySpec(val keyField: String, val timeField: String, val deadField: String = "deletedAt")

    data class Tally(var count: Int = 0, var newest: Long = 0L)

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
        return Result(got, counted)
    }

    private fun tallyArray(inp: In, spec: TallySpec): HashMap<String, Tally> {
        val out = HashMap<String, Tally>()
        while (true) {
            val c = inp.skipWs() ?: return out
            when (c) {
                ']' -> return out
                ',' -> continue
                '{' -> {
                    var key: String? = null; var time = 0L; var dead = false
                    while (true) {
                        var d = inp.skipWs() ?: return out
                        if (d == '}') break
                        if (d == ',') d = inp.skipWs() ?: return out
                        if (d == '}') break
                        if (d != '"') return out
                        val f = readString(inp)
                        if (inp.skipWs() != ':') return out
                        val v = inp.skipWs() ?: return out
                        when {
                            f == spec.keyField && v == '"' -> key = readString(inp)
                            (f == spec.timeField || f == spec.deadField) && v != '"' && v != '{' && v != '[' -> {
                                val tok = readToken(inp, v)
                                if (f == spec.timeField) time = tok.toLongOrNull() ?: tok.toDoubleOrNull()?.toLong() ?: 0L
                                else dead = tok != "null" && tok != "0" && tok != "false"
                            }
                            else -> skipValue(inp, v)
                        }
                    }
                    if (key != null && !dead) out.getOrPut(key) { Tally() }.let { t -> t.count++; if (time > t.newest) t.newest = time }
                }
                else -> skipValue(inp, c)
            }
        }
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
