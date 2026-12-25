package com.eumeter.eureferences

/**
 * A small JSON reader, enough for CSL-JSON and Crossref's answers: objects become Map, arrays List, numbers
 * Double, and the rest String, Boolean or null. Its own so that the core has no dependency at all (Android's
 * org.json and the JVM's differ, and the check must run from the jar alone).
 */
object Json {
    /** What cannot be read, in words, with the [line] of the text it was found at (0 when there is none to name). */
    open class Bad(message: String, val line: Int = 0) : Exception(message)
    /** How deep lists and entries may stand inside one another: far more than any library has, far less than the stack holds. */
    const val DEEPEST = 200

    fun parse(text: String): Any? {
        val p = Reader(text)
        p.space()
        val v = p.value()
        p.space()
        if (p.i < text.length) p.bad("there is more text after the end of the JSON", p.i)
        return v
    }

    /**
     * A list whose text is broken or cut off somewhere: the whole entries that stand before that, and what is wrong where
     * the reading stopped. Null when the text is not a list at all (it does not begin with "[").
     */
    fun listBefore(text: String): Pair<List<Any?>, Bad>? {
        val p = Reader(text); p.space()
        if (p.i >= text.length || text[p.i] != '[') return null
        p.i++; val out = ArrayList<Any?>()
        try {
            p.space(); if (p.i < text.length && text[p.i] == ']') return null
            while (true) {
                p.space(); out += p.value(); p.space()
                if (p.i >= text.length) p.bad("the list is never closed with ]", text.length)
                when (text[p.i++]) { ',' -> {}; ']' -> return null; else -> p.bad("a , or ] is missing", p.i - 1) }
            }
        } catch (e: Bad) { return out to e }
    }

    // The names in a library are the same few dozen in every work: each is held once, whatever the number of works.
    private val names = Platform.sharedMap<String, String>()
    private fun name(s: String): String = names[s] ?: if (s.length > 40 || names.size > 4000) s else s.also { names[it] = it }

    /** An entry whose parts are made one by one as it is written ([write]): what is as long as a library is never held a second time to be written. */
    class Entries(val each: Sequence<Pair<String, Any?>>)

    private class Reader(val s: String) {
        var i = 0
        private var depth = 0
        /** Where it went wrong, as a line of the file: a person finds a line, never a count of letters. */
        fun bad(what: String, at: Int): Nothing { val p = at.coerceIn(0, s.length); var line = 1; for (k in 0 until p) if (s[k] == '\n') line++; throw Bad("line $line: $what", line) }
        fun space() { while (i < s.length && (s[i].isWhitespace() || s[i] == '\uFEFF')) i++ }

        fun value(): Any? {
            if (i >= s.length) bad("the JSON ends before it is whole", s.length)
            return when (val c = s[i]) {
                '{' -> deeper { obj() }
                '[' -> deeper { arr() }
                '"' -> str()
                't' -> word("true", true)
                'f' -> word("false", false)
                'n' -> word("null", null)
                else -> if (c == '-' || c.isDigit()) num() else bad("“$c” where a value should begin", i)
            }
        }

        // (a file of two hundred thousand "[" ended the program with a stack overflow: said instead, long before that)
        private inline fun <T> deeper(read: () -> T): T { if (++depth > DEEPEST) bad("lists inside lists more than $DEEPEST deep: this is not a library", i); try { return read() } finally { depth-- } }

        private fun word(w: String, v: Any?): Any? {
            if (!s.startsWith(w, i)) bad("a word that is not JSON", i)
            i += w.length
            return v
        }

        private fun num(): Double {
            val from = i
            while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++
            return s.substring(from, i).toDoubleOrNull() ?: bad("a number that cannot be read", from)
        }

        private fun str(): String {
            val sb = StringBuilder()
            i++
            while (true) {
                if (i >= s.length) bad("a text in quotes is never closed", s.length)
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (i >= s.length) bad("a text in quotes is never closed", s.length)
                        when (val e = s[i++]) {
                            'n' -> sb.append('\n'); 't' -> sb.append('\t'); 'r' -> sb.append('\r'); 'b' -> sb.append('\b'); 'f' -> sb.append('\u000C')
                            'u' -> {
                                if (i + 4 > s.length) bad("a \\u that is not four hex digits", i)
                                sb.append(s.substring(i, i + 4).toIntOrNull(16)?.toChar() ?: bad("a \\u that is not four hex digits", i))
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
                if (i >= s.length) bad("a list is never closed with ]", s.length)
                when (s[i++]) { ',' -> {}; ']' -> return out; else -> bad("a , or ] is missing", i - 1) }
            }
        }

        private fun obj(): Map<String, Any?> {
            val out = LinkedHashMap<String, Any?>(8)
            i++
            space()
            if (i < s.length && s[i] == '}') { i++; return out }
            while (true) {
                space()
                if (i >= s.length || s[i] != '"') bad("a name in quotes is missing", i)
                val k = name(str())
                space()
                if (i >= s.length || s[i] != ':') bad("a : is missing after a name", i)
                i++
                space(); out[k] = value(); space()
                if (i >= s.length) bad("an entry is never closed with }", s.length)
                when (s[i++]) { ',' -> {}; '}' -> return out; else -> bad("a , or } is missing", i - 1) }
            }
        }
    }

    /**
     * The other way: Map, List, String, Number, Boolean and null as JSON text, two spaces a level. Whole numbers
     * are written without ".0", so what [parse] read comes back as it was.
     */
    fun write(value: Any?): String = StringBuilder().also { write(value, it) }.toString()
    /** The same, written to [out] as it is made: a library of any size is never held as one text. */
    fun write(value: Any?, out: Appendable) { put(out, value, 0); out.append('\n') }

    /** The same value on one line with no spaces, as a word processor's field carries it. */
    fun line(value: Any?): String = StringBuilder().also { flat(it, value) }.toString()

    private fun flat(sb: StringBuilder, v: Any?) {
        when (v) {
            is Map<*, *> -> { sb.append('{'); var first = true; for ((k, x) in v) { if (!first) sb.append(','); first = false; quote(sb, k.toString()); sb.append(':'); flat(sb, x) }; sb.append('}') }
            is List<*> -> { sb.append('['); v.forEachIndexed { i, x -> if (i > 0) sb.append(','); flat(sb, x) }; sb.append(']') }
            else -> put(sb, v, 0)
        }
    }

    private fun put(sb: Appendable, v: Any?, depth: Int) {
        val pad = "  ".repeat(depth + 1)
        when (v) {
            null -> sb.append("null")
            is String -> quote(sb, v)
            is Boolean -> sb.append(v.toString())
            is Double -> sb.append(if (v == kotlin.math.floor(v) && !v.isInfinite()) v.toLong().toString() else v.toString())
            is Number -> sb.append(v.toString())
            is Map<*, *> -> {
                if (v.isEmpty()) { sb.append("{}"); return }
                sb.append("{\n")
                var first = true
                for ((k, x) in v) { if (!first) sb.append(",\n"); first = false; sb.append(pad); quote(sb, k.toString()); sb.append(": "); put(sb, x, depth + 1) }
                sb.append('\n').append("  ".repeat(depth)).append('}')
            }
            is Entries -> { sb.append("{"); var first = true
                for ((k, x) in v.each) { sb.append(if (first) "\n" else ",\n"); first = false; sb.append(pad); quote(sb, k); sb.append(": "); put(sb, x, depth + 1) }
                if (!first) sb.append('\n').append("  ".repeat(depth)); sb.append('}') }
            // (a list made as it is written is one of entries, each on lines of its own)
            is Sequence<*> -> { sb.append("["); var first = true
                for (x in v) { sb.append(if (first) "\n" else ",\n"); first = false; sb.append(pad); put(sb, x, depth + 1) }
                if (!first) sb.append('\n').append("  ".repeat(depth)); sb.append(']') }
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

    private fun quote(sb: Appendable, s: String) {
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
