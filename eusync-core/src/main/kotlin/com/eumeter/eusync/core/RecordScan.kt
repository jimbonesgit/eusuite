package com.eumeter.eusync.core

import java.io.Reader

/**
 * ONE TOP-LEVEL ARRAY OUT OF A RECORD, WITHOUT HOLDING THE RECORD.
 *
 * data.json is 12–27 MB and growing. Parsing it whole (String + org.json
 * tree) to read a few dozen metric names costs a few hundred MB of garbage
 * per call; the desktop did that after EVERY sync run, and with the JVM's
 * default heap (¼ of RAM) the garbage simply piled up: eusync sat at 3.4 GB
 * RSS on 2026-11-20 with a live set of 15 MB (docs/DESKTOP_INSTALL.md,
 * "Memory budgets"). The phone already streamed this (RoomSync's
 * streamMetricNames over android.util.JsonReader); this is the plain-JVM
 * twin the desktop can use.
 *
 * It walks the top-level object character by character, skips every value
 * it is not asked for without building it, and hands [eachInTopArray]'s
 * callback the raw text of each element of the ONE array asked for — small
 * objects the caller parses itself. Memory is one 64 KB buffer plus one
 * element at a time.
 */
object RecordScan {

    /**
     * Calls [each] with the raw JSON text of every element of the top-level
     * array named [key]; [each] returns false to stop early. Reading stops
     * at the end of that array — the rest of the record is never read.
     *
     * Returns true when the array was found. Throws on malformed input;
     * callers are best-effort readers and wrap it.
     */
    fun eachInTopArray(input: Reader, key: String, each: (String) -> Boolean): Boolean {
        val s = Chars(input)
        if (s.skipWs() != '{'.code) malformed()
        s.next()
        while (true) {
            var c = s.skipWs()
            if (c == '}'.code) return false
            if (c == ','.code) { s.next(); c = s.skipWs() }
            if (c != '"'.code) malformed()
            s.next()
            val name = s.readString()
            if (s.skipWs() != ':'.code) malformed()
            s.next()
            if (name != key || s.skipWs() != '['.code) { s.skipValue(); continue }
            s.next()
            while (true) {
                c = s.skipWs()
                if (c == ']'.code) return true
                if (c == ','.code) { s.next(); continue }
                val text = StringBuilder()
                s.capture = text
                s.skipValue()
                s.capture = null
                if (!each(text.toString())) return true
            }
        }
    }

    private fun malformed(): Nothing = throw IllegalStateException("not a JSON object")

    private class Chars(private val r: Reader) {
        private val buf = CharArray(64 * 1024)
        private var pos = 0
        private var len = 0

        /** While set, every character consumed is appended here. */
        var capture: StringBuilder? = null

        fun peek(): Int {
            if (pos == len) {
                val n = r.read(buf)
                if (n <= 0) { len = 0; pos = 0; return -1 }
                len = n; pos = 0
            }
            return buf[pos].code
        }

        fun next(): Char {
            if (peek() < 0) malformed()
            val c = buf[pos++]
            capture?.append(c)
            return c
        }

        fun skipWs(): Int {
            while (true) {
                val c = peek()
                if (c == ' '.code || c == '\n'.code || c == '\r'.code || c == '\t'.code) next() else return c
            }
        }

        /** After the opening quote: through the closing one, building nothing. */
        fun skipString() {
            while (true) {
                when (next()) {
                    '\\' -> next()
                    '"' -> return
                }
            }
        }

        /** After the opening quote: the decoded string (object keys only). */
        fun readString(): String {
            val sb = StringBuilder()
            while (true) {
                when (val c = next()) {
                    '"' -> return sb.toString()
                    '\\' -> when (val e = next()) {
                        'b' -> sb.append('\b'); 'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n'); 'r' -> sb.append('\r'); 't' -> sb.append('\t')
                        'u' -> sb.append(String(CharArray(4) { next() }).toInt(16).toChar())
                        else -> sb.append(e)
                    }
                    else -> sb.append(c)
                }
            }
        }

        fun skipValue() {
            when (skipWs()) {
                '"'.code -> { next(); skipString() }
                '{'.code, '['.code -> {
                    next()
                    var depth = 1
                    while (depth > 0) {
                        when (next()) {
                            '"' -> skipString()
                            '{', '[' -> depth++
                            '}', ']' -> depth--
                        }
                    }
                }
                else -> {
                    var any = false
                    while (true) {
                        val c = peek()
                        if (c < 0 || c == ','.code || c == '}'.code || c == ']'.code ||
                            c == ' '.code || c == '\n'.code || c == '\r'.code || c == '\t'.code
                        ) break
                        next(); any = true
                    }
                    if (!any) malformed()
                }
            }
        }
    }
}
