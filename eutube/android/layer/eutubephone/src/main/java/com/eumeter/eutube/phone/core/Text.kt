package com.eumeter.eutube.phone.core

/**
 * Where the phone interface keeps the little it remembers of its own (the person's sources, the
 * TVs they linked). The real one is a preferences file (data/PhoneStore); the tests use a map.
 */
interface TextStore {
    fun read(key: String): String?
    fun write(key: String, text: String)
}

/** Rows of fields as text: a field per tab, a row per line, with tabs, line ends and backslashes inside a field escaped. */
object Rows {
    fun encode(rows: List<List<String>>): String = rows.joinToString("\n") { row -> row.joinToString("\t") { escape(it) } }

    fun decode(text: String?): List<List<String>> =
        if (text.isNullOrEmpty()) emptyList() else text.split('\n').filter { it.isNotEmpty() }.map { line -> line.split('\t').map { unescape(it) } }

    private fun escape(field: String): String = buildString(field.length) {
        for (c in field) when (c) {
            '\\' -> append("\\\\"); '\t' -> append("\\t"); '\n' -> append("\\n"); '\r' -> append("\\r")
            else -> append(c)
        }
    }

    private fun unescape(field: String): String = buildString(field.length) {
        var i = 0
        while (i < field.length) {
            val c = field[i]
            if (c == '\\' && i + 1 < field.length) {
                when (field[i + 1]) { 't' -> append('\t'); 'n' -> append('\n'); 'r' -> append('\r'); else -> append(field[i + 1]) }
                i += 2
            } else { append(c); i++ }
        }
    }
}
