package com.eumeter.eutube.json

/**
 * A small JSON reader for the few answers eutube reads itself, on the phone and on the TV. Values come back as
 * Map<String, Any?>, List<Any?>, String, Double, Boolean or null. Pure Kotlin, so the rules that
 * read with it are tested on a plain JVM (Android's own org.json is not there in such a test).
 */
object Json {
    class Bad(message: String) : Exception(message)

    fun parse(text: String): Any? {
        val reader = Reader(text)
        val value = reader.value()
        reader.space()
        if (reader.at < text.length) throw Bad("text after the value at ${reader.at}")
        return value
    }

    /** Null instead of an error for text that is not JSON. */
    fun parseOrNull(text: String): Any? = try { parse(text) } catch (e: Bad) { null }

    fun obj(value: Any?): Map<String, Any?>? { @Suppress("UNCHECKED_CAST") return value as? Map<String, Any?> }
    fun list(value: Any?): List<Any?>? = value as? List<Any?>
    /** A field as text: a string as it is, a number without a needless ".0". */
    fun text(value: Any?): String? = when (value) {
        is String -> value
        is Double -> if (value == Math.floor(value) && Math.abs(value) < 1e15) value.toLong().toString() else value.toString()
        is Boolean -> value.toString()
        else -> null
    }
    fun number(value: Any?): Double? = when (value) {
        is Double -> value
        is String -> value.trim().toDoubleOrNull()
        else -> null
    }

    private class Reader(val text: String) {
        var at = 0

        fun space() { while (at < text.length && text[at].isWhitespace()) at++ }

        fun value(): Any? {
            space()
            if (at >= text.length) throw Bad("ended early")
            return when (val c = text[at]) {
                '{' -> obj()
                '[' -> list()
                '"' -> string()
                't' -> word("true", true)
                'f' -> word("false", false)
                'n' -> word("null", null)
                else -> if (c == '-' || c.isDigit()) number() else throw Bad("unexpected '$c' at $at")
            }
        }

        private fun word(word: String, value: Any?): Any? {
            if (!text.startsWith(word, at)) throw Bad("unexpected text at $at")
            at += word.length
            return value
        }

        private fun number(): Double {
            val from = at
            while (at < text.length && (text[at].isDigit() || text[at] in "+-.eE")) at++
            return text.substring(from, at).toDoubleOrNull() ?: throw Bad("bad number at $from")
        }

        private fun string(): String {
            at++ // the opening quote
            val out = StringBuilder()
            while (true) {
                if (at >= text.length) throw Bad("string never ends")
                val c = text[at++]
                when (c) {
                    '"' -> return out.toString()
                    '\\' -> {
                        if (at >= text.length) throw Bad("string never ends")
                        when (val e = text[at++]) {
                            'n' -> out.append('\n'); 't' -> out.append('\t'); 'r' -> out.append('\r')
                            'b' -> out.append('\b'); 'f' -> out.append('\u000C')
                            'u' -> {
                                if (at + 4 > text.length) throw Bad("bad \\u at $at")
                                out.append((text.substring(at, at + 4).toIntOrNull(16) ?: throw Bad("bad \\u at $at")).toChar())
                                at += 4
                            }
                            else -> out.append(e)
                        }
                    }
                    else -> out.append(c)
                }
            }
        }

        private fun list(): List<Any?> {
            at++
            val out = ArrayList<Any?>()
            space()
            if (at < text.length && text[at] == ']') { at++; return out }
            while (true) {
                out.add(value())
                space()
                if (at >= text.length) throw Bad("list never ends")
                when (text[at++]) { ',' -> Unit; ']' -> return out; else -> throw Bad("unexpected text in a list at ${at - 1}") }
            }
        }

        private fun obj(): Map<String, Any?> {
            at++
            val out = LinkedHashMap<String, Any?>()
            space()
            if (at < text.length && text[at] == '}') { at++; return out }
            while (true) {
                space()
                if (at >= text.length || text[at] != '"') throw Bad("a name was expected at $at")
                val name = string()
                space()
                if (at >= text.length || text[at++] != ':') throw Bad("':' was expected at ${at - 1}")
                out[name] = value()
                space()
                if (at >= text.length) throw Bad("object never ends")
                when (text[at++]) { ',' -> Unit; '}' -> return out; else -> throw Bad("unexpected text in an object at ${at - 1}") }
            }
        }
    }
}
