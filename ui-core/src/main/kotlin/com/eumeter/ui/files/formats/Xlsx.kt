package com.eumeter.ui.files.formats

import com.eumeter.ui.files.formats.MiniXml.Type
import java.math.BigDecimal
import java.math.MathContext

/**
 * EXCEL WORKBOOKS (.xlsx) as tables: each sheet's cells as the text a
 * person would read — shared strings looked up, numbers without float
 * noise, dates as dates (a date in a workbook is a day count wearing a
 * format), percentages as percentages. Formulas show their last calculated
 * value, which is what the file stores. Read-only.
 */
object Xlsx {
    const val MAX_ROWS = 20_000
    const val MAX_COLS = 512

    fun read(bytes: ByteArray, maxRows: Int = MAX_ROWS): List<Sheet> {
        val zip = ZipBytes(bytes)
        val bookPath = zip.text("_rels/.rels")?.let(MiniXml::tree)?.all("Relationship")
            ?.firstOrNull { it.attr("Type").orEmpty().endsWith("/officeDocument") }?.attr("Target")?.trimStart('/')?.takeIf { zip.has(it) } ?: "xl/workbook.xml"
        val book = zip.text(bookPath)?.let(MiniXml::tree) ?: throw FormatException("This doesn't look like an Excel workbook (no workbook part inside).")
        val rels = zip.text(bookPath.substringBeforeLast('/') + "/_rels/" + bookPath.substringAfterLast('/') + ".rels")?.let(MiniXml::tree)
            ?.all("Relationship")?.associate { it.attr("Id").orEmpty() to ZipBytes.resolve(bookPath, it.attr("Target").orEmpty()) }.orEmpty()
        val date1904 = book.child("workbookPr")?.attr("date1904").let { it == "1" || it == "true" }

        // shared strings: each <si> is one string, its runs joined (phonetic guides left out)
        val strings = ArrayList<String>()
        zip.text(ZipBytes.resolve(bookPath, "sharedStrings.xml"))?.let { xml ->
            val x = MiniXml(xml)
            while (true) {
                val t = x.next()
                if (t == Type.EOF) break
                if (t == Type.START && x.name == "si") strings += richText(x)
            }
        }

        // which cell styles are dates / percentages
        val dateStyle = ArrayList<Boolean>(); val percentStyle = ArrayList<Boolean>()
        zip.text(ZipBytes.resolve(bookPath, "styles.xml"))?.let(MiniXml::tree)?.let { st ->
            val custom = st.child("numFmts")?.all("numFmt")?.associate { (it.attr("numFmtId")?.toIntOrNull() ?: -1) to it.attr("formatCode").orEmpty() }.orEmpty()
            st.child("cellXfs")?.all("xf")?.forEach { xf ->
                val id = xf.attr("numFmtId")?.toIntOrNull() ?: 0
                val code = custom[id]
                dateStyle += if (code != null) isDateFormat(code) else id in 14..22 || id in 27..36 || id in 45..47 || id in 50..58
                percentStyle += if (code != null) code.contains('%') else id == 9 || id == 10
            }
        }

        val sheets = ArrayList<Sheet>()
        for (s in book.child("sheets")?.all("sheet").orEmpty()) {
            val name = s.attr("name") ?: "Sheet ${sheets.size + 1}"
            val path = rels[s.attr("id").orEmpty()] ?: continue
            val xml = zip.text(path) ?: continue
            if (!xml.contains("sheetData")) continue      // a chart sheet: nothing tabular in it
            sheets += sheet(name, xml, strings, dateStyle, percentStyle, date1904, maxRows)
        }
        if (sheets.isEmpty()) throw FormatException("This workbook has no sheets that can be shown as tables.")
        return sheets
    }

    private fun richText(x: MiniXml): String {
        val depth = x.depth
        val sb = StringBuilder()
        while (true) {
            val t = x.next()
            if (t == Type.EOF || (t == Type.END && x.depth < depth)) break
            if (t == Type.START) when (x.name) { "t" -> sb.append(x.innerText()); "rPh", "phoneticPr" -> x.skip() }
        }
        return sb.toString()
    }

    private fun sheet(name: String, xml: String, strings: List<String>, dateStyle: List<Boolean>, percentStyle: List<Boolean>, date1904: Boolean, maxRows: Int): Sheet {
        val x = MiniXml(xml)
        val rows = ArrayList<List<String>>()
        var truncated = false
        var row = ArrayList<String>()
        var rowAt = 0
        while (true) {
            val t = x.next()
            if (t == Type.EOF) break
            if (t == Type.END && x.name == "row") {
                if (rows.size < maxRows) rows += row else truncated = true
                continue
            }
            if (t != Type.START) continue
            when (x.name) {
                "row" -> {
                    val r = x.attr("r")?.toIntOrNull() ?: (rowAt + 1)
                    // rows the file leaves out are empty rows (bounded: a stray cell at row 900,000 is not a reason to make them all)
                    val gap = (r - rowAt - 1).coerceIn(0, 200)
                    repeat(gap) { if (rows.size < maxRows) rows += emptyList<String>() }
                    rowAt = r
                    row = ArrayList()
                }
                "c" -> {
                    val col = x.attr("r")?.let(::columnOf) ?: row.size
                    val type = x.attr("t"); val style = x.attr("s")?.toIntOrNull() ?: -1
                    val depth = x.depth
                    var v: String? = null; var inline: String? = null
                    while (true) {
                        val u = x.next()
                        if (u == Type.EOF || (u == Type.END && x.depth < depth)) break
                        if (u == Type.START) when (x.name) { "v" -> v = x.innerText(); "is" -> inline = richText(x); "f" -> x.skip() }
                    }
                    val text = when (type) {
                        "s" -> v?.trim()?.toIntOrNull()?.let { strings.getOrNull(it) }.orEmpty()
                        "inlineStr" -> inline ?: v.orEmpty()
                        "str", "e" -> v.orEmpty()
                        "b" -> if (v?.trim() == "1") "TRUE" else "FALSE"
                        "d" -> v.orEmpty()
                        else -> v?.let { number(it, dateStyle.getOrElse(style) { false }, percentStyle.getOrElse(style) { false }, date1904) } ?: inline.orEmpty()
                    }
                    if (col in 0 until MAX_COLS) {
                        while (row.size < col) row += ""
                        if (row.size == col) row += text else row[col] = text
                    } else truncated = true
                }
            }
        }
        return Sheet(name, rows, truncated)
    }

    /** "B3" → 1, "AA10" → 26. */
    internal fun columnOf(ref: String): Int {
        var n = 0
        for (c in ref) { if (c in 'A'..'Z') n = n * 26 + (c - 'A' + 1) else if (c in 'a'..'z') n = n * 26 + (c - 'a' + 1) else break }
        return n - 1
    }

    /** A number format that shows a date or a time: d, m, y, h or s outside quotes and brackets. */
    internal fun isDateFormat(code: String): Boolean {
        var quoted = false; var bracket = false
        var i = 0
        while (i < code.length) {
            val c = code[i]
            when {
                c == '\\' -> i++
                c == '"' -> quoted = !quoted
                quoted -> {}
                c == '[' -> bracket = true
                c == ']' -> bracket = false
                bracket -> {}
                c in "dmyhsDMYHS" -> return true
            }
            i++
        }
        return false
    }

    internal fun number(raw: String, date: Boolean, percent: Boolean, date1904: Boolean): String {
        val d = raw.trim().toDoubleOrNull() ?: return raw
        if (d.isNaN() || d.isInfinite()) return raw
        if (date) return serialDate(d, date1904)
        // twelve significant digits: what the cell shows, not the float's last bits (0.1 + 0.2 reads 0.3)
        fun tidy(v: Double): String = runCatching {
            val b = BigDecimal(v).round(MathContext(12)).stripTrailingZeros()
            if (b.scale() < 0) b.setScale(0).toPlainString() else b.toPlainString()
        }.getOrDefault(raw)
        return if (percent) tidy(d * 100) + "%" else tidy(d)
    }

    /** A workbook's day count as "2026-11-17", "2026-11-17 09:30" or (a time alone) "09:30". */
    internal fun serialDate(serial: Double, date1904: Boolean): String {
        var days = Math.floor(serial).toLong()
        var seconds = Math.round((serial - days) * 86400.0)
        if (seconds >= 86400) { seconds = 0; days++ }
        fun hm(): String = "%02d:%02d".format(seconds / 3600, seconds % 3600 / 60) + if (seconds % 60 != 0L) ":%02d".format(seconds % 60) else ""
        if (days == 0L && !date1904) return hm()
        // days since 1970-01-01. The 1900 system puts 1970-01-01 at day 25569 and believes in a 29 February 1900
        // (day 60), so days before it sit one later; the 1904 system starts at 1904-01-01.
        val ed = if (date1904) days - 24107 else if (days < 60) days - 25568 else days - 25569
        val (y, m, dd) = civil(ed)
        val day = "%04d-%02d-%02d".format(y, m, dd)
        return if (seconds == 0L) day else "$day ${hm()}"
    }

    /** Days since 1970-01-01 → year, month, day (proleptic Gregorian). */
    internal fun civil(epochDay: Long): Triple<Long, Int, Int> {
        val z = epochDay + 719468
        val era = Math.floorDiv(z, 146097L)
        val doe = z - era * 146097
        val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = (doy - (153 * mp + 2) / 5 + 1).toInt()
        val m = (if (mp < 10) mp + 3 else mp - 9).toInt()
        return Triple(yoe + era * 400 + if (m <= 2) 1 else 0, m, d)
    }
}
