package com.eumeter.eureferences

/**
 * A small JSON reader, enough for CSL-JSON and Crossref's answers: objects become Map, arrays List, numbers
 * Double, and the rest String, Boolean or null. Its own so that the core has no dependency at all (Android's
 * org.json and the JVM's differ, and the check must run from the jar alone).
 */
object Json {
    class Bad(message: String) : Exception(message)

    fun parse(text: String): Any? {
        val p = Reader(text)
        p.space()
        val v = p.value()
        p.space()
        if (p.i < text.length) throw Bad("text after the end of the JSON at ${p.i}")
        return v
    }

    private class Reader(val s: String) {
        var i = 0
        fun space() { while (i < s.length && (s[i].isWhitespace() || s[i] == '\uFEFF')) i++ }

        fun value(): Any? {
            if (i >= s.length) throw Bad("JSON ends early")
            return when (val c = s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> word("true", true)
                'f' -> word("false", false)
                'n' -> word("null", null)
                else -> if (c == '-' || c.isDigit()) num() else throw Bad("unexpected '$c' at $i")
            }
        }

        private fun word(w: String, v: Any?): Any? {
            if (!s.startsWith(w, i)) throw Bad("unexpected text at $i")
            i += w.length
            return v
        }

        private fun num(): Double {
            val from = i
            while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++
            return s.substring(from, i).toDoubleOrNull() ?: throw Bad("bad number at $from")
        }

        private fun str(): String {
            val sb = StringBuilder()
            i++
            while (true) {
                if (i >= s.length) throw Bad("string never closed")
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (i >= s.length) throw Bad("string never closed")
                        when (val e = s[i++]) {
                            'n' -> sb.append('\n'); 't' -> sb.append('\t'); 'r' -> sb.append('\r'); 'b' -> sb.append('\b'); 'f' -> sb.append('\u000C')
                            'u' -> {
                                if (i + 4 > s.length) throw Bad("bad \\u escape")
                                sb.append(s.substring(i, i + 4).toIntOrNull(16)?.toChar() ?: throw Bad("bad \\u escape"))
                                i += 4
                            }
                            else -> sb.append(e)
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }

        private fun arr(): List<Any?> {
            val out = ArrayList<Any?>()
            i++
            space()
            if (i < s.length && s[i] == ']') { i++; return out }
            while (true) {
                space(); out += value(); space()
                if (i >= s.length) throw Bad("array never closed")
                when (s[i++]) { ',' -> {}; ']' -> return out; else -> throw Bad("expected , or ] at ${i - 1}") }
            }
        }

        private fun obj(): Map<String, Any?> {
            val out = LinkedHashMap<String, Any?>()
            i++
            space()
            if (i < s.length && s[i] == '}') { i++; return out }
            while (true) {
                space()
                if (i >= s.length || s[i] != '"') throw Bad("expected a name at $i")
                val k = str()
                space()
                if (i >= s.length || s[i] != ':') throw Bad("expected : at $i")
                i++
                space(); out[k] = value(); space()
                if (i >= s.length) throw Bad("object never closed")
                when (s[i++]) { ',' -> {}; '}' -> return out; else -> throw Bad("expected , or } at ${i - 1}") }
            }
        }
    }

    /**
     * The other way: Map, List, String, Number, Boolean and null as JSON text, two spaces a level. Whole numbers
     * are written without ".0", so what [parse] read comes back as it was.
     */
    fun write(value: Any?): String = StringBuilder().also { put(it, value, 0) }.append('\n').toString()

    /** The same value on one line with no spaces, as a word processor's field carries it. */
    fun line(value: Any?): String = StringBuilder().also { flat(it, value) }.toString()

    private fun flat(sb: StringBuilder, v: Any?) {
        when (v) {
            is Map<*, *> -> { sb.append('{'); var first = true; for ((k, x) in v) { if (!first) sb.append(','); first = false; quote(sb, k.toString()); sb.append(':'); flat(sb, x) }; sb.append('}') }
            is List<*> -> { sb.append('['); v.forEachIndexed { i, x -> if (i > 0) sb.append(','); flat(sb, x) }; sb.append(']') }
            else -> put(sb, v, 0)
        }
    }

    private fun put(sb: StringBuilder, v: Any?, depth: Int) {
        val pad = "  ".repeat(depth + 1)
        when (v) {
            null -> sb.append("null")
            is String -> quote(sb, v)
            is Boolean -> sb.append(v)
            is Double -> sb.append(if (v == kotlin.math.floor(v) && !v.isInfinite()) v.toLong().toString() else v.toString())
            is Number -> sb.append(v.toString())
            is Map<*, *> -> {
                if (v.isEmpty()) { sb.append("{}"); return }
                sb.append("{\n")
                var first = true
                for ((k, x) in v) { if (!first) sb.append(",\n"); first = false; sb.append(pad); quote(sb, k.toString()); sb.append(": "); put(sb, x, depth + 1) }
                sb.append('\n').append("  ".repeat(depth)).append('}')
            }
            is List<*> -> {
                if (v.isEmpty()) { sb.append("[]"); return }
                // a list of plain values stays on one line ([[2019, 3]]); a list of objects takes a line each
                if (v.none { it is Map<*, *> }) { sb.append('['); v.forEachIndexed { i, x -> if (i > 0) sb.append(", "); put(sb, x, depth + 1) }; sb.append(']'); return }
                sb.append("[\n")
                v.forEachIndexed { i, x -> if (i > 0) sb.append(",\n"); sb.append(pad); put(sb, x, depth + 1) }
                sb.append('\n').append("  ".repeat(depth)).append(']')
            }
            else -> quote(sb, v.toString())
        }
    }

    private fun quote(sb: StringBuilder, s: String) {
        sb.append('"')
        for (c in s) when (c) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n"); '\t' -> sb.append("\\t"); '\r' -> sb.append("\\r")
            else -> if (c < ' ') sb.append("\\u").append(c.code.toString(16).padStart(4, '0')) else sb.append(c)
        }
        sb.append('"')
    }

    // Reading what was parsed without a cast at every step.
    fun obj(v: Any?): Map<*, *>? = v as? Map<*, *>
    fun list(v: Any?): List<*> = v as? List<*> ?: emptyList<Any?>()
    /** A field as text; numbers lose their ".0" (a volume written as 12 is "12"). */
    fun text(v: Any?): String = when (v) {
        null -> ""
        is String -> v
        is Double -> if (v == kotlin.math.floor(v) && !v.isInfinite()) v.toLong().toString() else v.toString()
        // Crossref gives titles as one-element lists
        is List<*> -> text(v.firstOrNull())
        else -> v.toString()
    }
}
