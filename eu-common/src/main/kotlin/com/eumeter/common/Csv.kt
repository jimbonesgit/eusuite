package com.eumeter.common

/**
 * CSV / TSV for the whole family (moved from ui-core's table viewer,
 * 2026-11-18; euview's and eufiles' viewers, eumeter's importers and the
 * use files share it). RFC 4180: quoted fields may hold the
 * delimiter, newlines and doubled quotes; CRLF and LF both end a record. The
 * delimiter is sniffed from the first lines when the extension doesn't say.
 * Ragged rows are padded to the widest, never dropped — a viewer shows what
 * the file holds.
 */
object Csv {

    /** The delimiter a file most likely uses: tab, comma, semicolon or pipe. */
    fun sniffDelimiter(text: String, nameHint: String = ""): Char {
        when (extensionOf(nameHint)) {
            "tsv", "tab" -> return '\t'
        }
        val sample = text.lineSequence().take(10).filter { it.isNotBlank() }.toList()
        if (sample.isEmpty()) return ','
        val candidates = listOf(',', '\t', ';', '|')
        // The delimiter that appears the same (non-zero) number of times on
        // the most lines wins; ties go to the order above.
        return candidates.maxByOrNull { d ->
            val counts = sample.map { line -> countOutsideQuotes(line, d) }
            val common = counts.groupingBy { it }.eachCount().filterKeys { it > 0 }.maxByOrNull { it.value }
            (common?.value ?: 0) * 100 + (common?.key ?: 0).coerceAtMost(99)
        }?.takeIf { d -> sample.any { countOutsideQuotes(it, d) > 0 } } ?: ','
    }

    private fun countOutsideQuotes(line: String, d: Char): Int {
        var inQ = false; var n = 0
        for (c in line) { if (c == '"') inQ = !inQ else if (c == d && !inQ) n++ }
        return n
    }

    /** Parses [text] into rows of fields (a leading BOM is dropped). */
    fun parse(text: String, delimiter: Char = sniffDelimiter(text)): List<List<String>> {
        val src = text.removePrefix("﻿")
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        var fieldStarted = false
        fun endField() { row.add(field.toString()); field.setLength(0); fieldStarted = false }
        fun endRow() { endField(); rows.add(row); row = ArrayList() }
        while (i < src.length) {
            val c = src[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < src.length && src[i + 1] == '"') { field.append('"'); i++ } else inQuotes = false
                } else field.append(c)
            } else when (c) {
                '"' -> if (!fieldStarted && field.isEmpty()) { inQuotes = true; fieldStarted = true } else field.append(c)
                delimiter -> endField()
                '\r' -> { if (i + 1 < src.length && src[i + 1] == '\n') i++; endRow() }
                '\n' -> endRow()
                else -> { field.append(c); fieldStarted = true }
            }
            i++
        }
        // A last record without a trailing newline still counts; a trailing newline adds nothing.
        if (field.isNotEmpty() || row.isNotEmpty() || fieldStarted) endRow()
        val width = rows.maxOfOrNull { it.size } ?: 0
        return rows.map { r -> if (r.size < width) r + List(width - r.size) { "" } else r }
    }

    /** [rows] as CSV text (RFC 4180): a field with a comma, a quote or a line break is quoted, quotes doubled. */
    fun write(rows: List<List<String>>): String = buildString {
        for (r in rows) append(line(r)).append("\r\n")
    }

    /** One record as a CSV line, no line ending: the use files' writer. */
    fun line(fields: List<String>): String = fields.joinToString(",") { quote(it) }

    /** A field as CSV writes it: quoted only when it must be. */
    fun quote(f: String): String =
        if (f.any { it == ',' || it == '"' || it == '\n' || it == '\r' } || f.startsWith(" ") || f.endsWith(" "))
            "\"" + f.replace("\"", "\"\"") + "\""
        else f

    /** The extension of a file name, lower case; "" when there is none. */
    fun extensionOf(name: String): String {
        val base = name.substringAfterLast('/').substringAfterLast('\\')
        val dot = base.lastIndexOf('.')
        return if (dot <= 0 || dot == base.length - 1) "" else base.substring(dot + 1).lowercase()
    }

    /**
     * Orders rows by column [col]: numbers numerically (a column whose
     * non-blank cells all read as numbers), everything else
     * case-insensitively; blanks always last.
     */
    fun sortRows(rows: List<List<String>>, col: Int, descending: Boolean): List<List<String>> {
        fun num(s: String): Double? = s.trim().replace(",", "").removeSuffix("%").toDoubleOrNull()
        val cells = rows.map { it.getOrElse(col) { "" } }
        val numeric = cells.filter { it.isNotBlank() }.let { nb -> nb.isNotEmpty() && nb.all { num(it) != null } }
        val (blank, filled) = rows.partition { it.getOrElse(col) { "" }.isBlank() }
        val sorted = if (numeric) filled.sortedBy { num(it[col]) } else filled.sortedBy { it[col].lowercase() }
        return (if (descending) sorted.reversed() else sorted) + blank
    }
}
