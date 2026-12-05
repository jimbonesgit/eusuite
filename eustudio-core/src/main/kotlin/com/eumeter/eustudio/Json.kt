package com.eumeter.eustudio

/** A JSON text that could not be read, with the place a person would look. */
class JsonError(val what: String, val line: Int, val column: Int) : Exception("line $line, column $column: $what")

/**
 * THE PROJECT FILES' JSON. Its own small reader and writer, for three things a
 * general library does not give together: an object's keys stay in the order
 * they were written (a file a person edits by hand must not be shuffled by
 * the editor), an error names its line, and what is written is laid out to
 * be read: one note to a line, a drawn wave as rows of numbers.
 *
 * Read values are `Map<String, Any?>` (in file order), `List<Any?>`, `String`,
 * `Double` (every number), `Boolean` and `null`.
 */
object Json {

    fun parse(text: String): Any? {
        val p = Parser(text)
        p.space()
        val v = p.value()
        p.space()
        if (p.i < text.length) p.fail("something after the end of the file's value")
        return v
    }

    private class Parser(val s: String) {
        var i = 0

        fun fail(what: String): Nothing {
            var line = 1; var col = 1
            for (k in 0 until minOf(i, s.length)) if (s[k] == '\n') { line++; col = 1 } else col++
            throw JsonError(what, line, col)
        }

        fun space() { while (i < s.length && (s[i] == ' ' || s[i] == '\n' || s[i] == '\t' || s[i] == '\r')) i++ }

        fun value(): Any? {
            if (i >= s.length) fail("the file ends where a value should be")
            return when (val c = s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> word("true", true)
                'f' -> word("false", false)
                'n' -> word("null", null)
                else -> if (c == '-' || c in '0'..'9') num() else fail("unexpected '$c'")
            }
        }

        fun word(w: String, v: Any?): Any? {
            if (!s.startsWith(w, i)) fail("unexpected word")
            i += w.length
            return v
        }

        fun num(): Double {
            val from = i
            if (s[i] == '-') i++
            while (i < s.length && (s[i] in '0'..'9' || s[i] == '.' || s[i] == 'e' || s[i] == 'E' || s[i] == '+' || s[i] == '-')) i++
            return s.substring(from, i).toDoubleOrNull() ?: run { i = from; fail("not a number") }
        }

        fun str(): String {
            i++
            val b = StringBuilder()
            while (true) {
                if (i >= s.length) fail("a text is not closed with \"")
                val c = s[i++]
                when (c) {
                    '"' -> return b.toString()
                    '\\' -> {
                        if (i >= s.length) fail("a text is not closed with \"")
                        when (val e = s[i++]) {
                            'n' -> b.append('\n'); 't' -> b.append('\t'); 'r' -> b.append('\r')
                            'b' -> b.append('\b'); 'f' -> b.append('\u000C')
                            'u' -> {
                                if (i + 4 > s.length) fail("a \\u needs four digits")
                                b.append(s.substring(i, i + 4).toIntOrNull(16)?.toChar() ?: fail("a \\u needs four hex digits"))
                                i += 4
                            }
                            else -> b.append(e)
                        }
                    }
                    else -> b.append(c)
                }
            }
        }

        fun arr(): List<Any?> {
            i++
            val out = ArrayList<Any?>()
            space()
            if (i < s.length && s[i] == ']') { i++; return out }
            while (true) {
                space()
                out.add(value())
                space()
                if (i >= s.length) fail("a list is not closed with ]")
                when (s[i++]) {
                    ',' -> { space(); if (i < s.length && s[i] == ']') { i--; fail("a comma before ] (remove the last comma)") } }
                    ']' -> return out
                    else -> { i--; fail("expected , or ] in a list") }
                }
            }
        }

        fun obj(): Map<String, Any?> {
            i++
            val out = LinkedHashMap<String, Any?>()
            space()
            if (i < s.length && s[i] == '}') { i++; return out }
            while (true) {
                space()
                if (i >= s.length || s[i] != '"') fail("expected a \"key\"" + if (i < s.length && s[i] == '}') " (remove the last comma)" else "")
                val k = str()
                space()
                if (i >= s.length || s[i] != ':') fail("expected : after \"$k\"")
                i++
                space()
                out[k] = value()
                space()
                if (i >= s.length) fail("an object is not closed with }")
                when (s[i++]) {
                    ',' -> {}
                    '}' -> return out
                    else -> { i--; fail("expected , or } after the value of \"$k\"") }
                }
            }
        }
    }

    // ── writing ──────────────────────────────────────────────────────────

    /** How many numbers of a long list (a drawn wave) go on one line. */
    private const val PER_LINE = 16

    fun write(value: Any?): String = StringBuilder().also { put(it, value, 0) }.append('\n').toString()

    private fun scalar(v: Any?) = v !is Map<*, *> && v !is List<*>

    private fun put(b: StringBuilder, v: Any?, depth: Int) {
        when (v) {
            null -> b.append("null")
            is Boolean -> b.append(v)
            is Number -> b.append(number(v.toDouble()))
            is String -> quote(b, v)
            is Map<*, *> -> {
                if (v.isEmpty()) { b.append("{}"); return }
                // an object of plain values (a note, an envelope) reads best on one line
                if (v.values.all(::scalar)) {
                    b.append("{ ")
                    var first = true
                    for ((k, x) in v) { if (!first) b.append(", "); first = false; quote(b, k.toString()); b.append(": "); put(b, x, depth) }
                    b.append(" }")
                } else {
                    b.append("{\n")
                    var first = true
                    for ((k, x) in v) {
                        if (!first) b.append(",\n"); first = false
                        indent(b, depth + 1); quote(b, k.toString()); b.append(": "); put(b, x, depth + 1)
                    }
                    b.append('\n'); indent(b, depth); b.append('}')
                }
            }
            is List<*> -> {
                if (v.isEmpty()) { b.append("[]"); return }
                if (v.all(::scalar) && v.size <= PER_LINE) {
                    b.append('[')
                    v.forEachIndexed { n, x -> if (n > 0) b.append(", "); put(b, x, depth) }
                    b.append(']')
                } else if (v.all(::scalar)) {
                    b.append("[\n")
                    v.forEachIndexed { n, x ->
                        if (n % PER_LINE == 0) indent(b, depth + 1)
                        put(b, x, depth)
                        if (n < v.size - 1) b.append(if (n % PER_LINE == PER_LINE - 1) ",\n" else ", ")
                    }
                    b.append('\n'); indent(b, depth); b.append(']')
                } else {
                    b.append("[\n")
                    v.forEachIndexed { n, x -> indent(b, depth + 1); put(b, x, depth + 1); if (n < v.size - 1) b.append(','); b.append('\n') }
                    indent(b, depth); b.append(']')
                }
            }
            else -> quote(b, v.toString())
        }
    }

    private fun indent(b: StringBuilder, depth: Int) { repeat(depth) { b.append("  ") } }

    /** A whole number without a trailing ".0"; anything else as short as it reads back exactly. */
    fun number(d: Double): String = when {
        d.isNaN() || d.isInfinite() -> "0"
        d == Math.rint(d) && Math.abs(d) < 1e15 -> d.toLong().toString()
        else -> d.toString()
    }

    private fun quote(b: StringBuilder, s: String) {
        b.append('"')
        for (c in s) when {
            c == '"' -> b.append("\\\"")
            c == '\\' -> b.append("\\\\")
            c == '\n' -> b.append("\\n")
            c == '\t' -> b.append("\\t")
            c == '\r' -> b.append("\\r")
            c < ' ' -> b.append("\\u").append(c.code.toString(16).padStart(4, '0'))
            else -> b.append(c)
        }
        b.append('"')
    }
}
