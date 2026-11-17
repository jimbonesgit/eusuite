package com.eumeter.ui.files.formats

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset

/**
 * RICH TEXT (.rtf) — paragraphs, bold / italic / underline / strike,
 * headings where the file marks an outline level, tables as tables. The
 * format is text all the way down (groups in braces, backslashed words),
 * so this is a small state machine; pictures and drawn objects are left
 * out and said to be. Read-only.
 */
object Rtf {
    private class St(var bold: Boolean = false, var italic: Boolean = false, var under: Boolean = false, var strike: Boolean = false,
                     var skip: Boolean = false, var uc: Int = 1, var link: String? = null) { fun copy() = St(bold, italic, under, strike, skip, uc, link) }

    private val SKIPPED = setOf("fonttbl", "colortbl", "stylesheet", "info", "pict", "object", "header", "headerl", "headerr", "headerf",
        "footer", "footerl", "footerr", "footerf", "footnote", "annotation", "themedata", "colorschememapping", "datastore", "latentstyles",
        "listtable", "listoverridetable", "generator", "xmlnstbl", "rsidtbl", "fldinst", "filetbl", "revtbl", "shpinst", "nonshppict",
        "bkmkstart", "bkmkend", "pgdsctbl", "mmathPr", "template", "operator", "author", "title", "subject", "keywords", "comment", "doccomm", "pntxta", "pntxtb")

    fun read(bytes: ByteArray): RichDoc {
        val s = String(bytes, Charsets.ISO_8859_1)
        if (!s.trimStart().startsWith("{\\rtf")) throw FormatException("This doesn't look like a rich text file.")
        var charset: Charset = cs("windows-1252")
        val out = ArrayList<Block>()
        val spans = ArrayList<Span>()
        val text = StringBuilder()
        val hex = ByteArrayOutputStream()
        val stack = ArrayList<St>()
        var st = St()
        var heading = 0; var inTable = false
        var cells = ArrayList<String>(); val rows = ArrayList<List<String>>()
        var ucSkip = 0
        var pictures = false; var starred = false
        // style number → heading level, from the file's own list of styles ("Heading 2", "Title")
        val headingStyles = HashMap<Int, Int>()
        var pendingLink: String? = null

        /** The text of the group the reader is inside, from [from] to its closing brace. */
        fun groupText(from: Int): String {
            var depth = 0; var j = from
            while (j < s.length) {
                val ch = s[j]
                if (ch == '\\') { j += 2; continue }
                if (ch == '{') depth++ else if (ch == '}') { if (depth == 0) break; depth-- }
                j++
            }
            return s.substring(from, minOf(j, s.length))
        }

        fun flushHex() { if (hex.size() > 0) { text.append(String(hex.toByteArray(), charset)); hex.reset() } }
        fun flushText() { flushHex(); if (text.isNotEmpty()) { spans += Span(text.toString(), st.bold, st.italic, st.under && st.link == null, st.strike, link = st.link); text.setLength(0) } }
        fun flushTable() {
            if (cells.isNotEmpty()) { rows += cells; cells = ArrayList() }
            if (rows.isEmpty()) return
            val w = rows.maxOf { it.size }
            out += Block.Table(rows.map { if (it.size < w) it + List(w - it.size) { "" } else it })
            rows.clear()
        }
        fun paraText(): String { flushText(); val t = spans.joinToString("") { it.text }; spans.clear(); return t }
        fun endPara() {
            if (inTable) { flushText(); if (spans.isNotEmpty()) spans += Span("\n"); return }
            flushTable()
            flushText()
            out += Block.Para(tidySpans(spans), heading)
            spans.clear()
        }
        fun put(c: Char) { if (st.skip) return; if (ucSkip > 0) { ucSkip--; return }; flushHex(); text.append(c) }

        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == '{' -> { flushText(); stack += st; st = st.copy(); starred = false; ucSkip = 0; i++ }
                c == '}' -> { flushText(); if (stack.isNotEmpty()) st = stack.removeAt(stack.size - 1); ucSkip = 0; i++ }
                c == '\r' || c == '\n' -> i++
                c != '\\' -> { if (c.code >= 0x80) { if (!st.skip) { if (ucSkip > 0) ucSkip-- else hex.write(c.code) } } else put(c); i++ }
                i + 1 >= s.length -> i++
                s[i + 1] == '\'' -> {
                    val b = if (i + 3 < s.length) s.substring(i + 2, i + 4).toIntOrNull(16) else null
                    if (b != null && !st.skip) { if (ucSkip > 0) ucSkip-- else hex.write(b) }
                    i += 4
                }
                !s[i + 1].isLetter() -> {
                    when (s[i + 1]) {
                        '\\', '{', '}' -> put(s[i + 1])
                        '~' -> put(' '); '_' -> put('‑')
                        '*' -> starred = true
                        '\r', '\n' -> { if (!st.skip) endPara() }
                    }
                    i += 2
                }
                else -> {
                    var j = i + 1
                    while (j < s.length && s[j].isLetter() && s[j].code < 128) j++
                    val word = s.substring(i + 1, j)
                    val ns = j
                    if (j < s.length && (s[j] == '-' || s[j].isDigit())) { j++; while (j < s.length && s[j].isDigit()) j++ }
                    val num = if (j > ns) s.substring(ns, j).toIntOrNull() else null
                    if (j < s.length && s[j] == ' ') j++
                    i = j
                    ucSkip = if (word == "u") ucSkip else 0
                    if (word == "fldinst") {
                        // a field's code is not text — but where a link leads is kept for the words that show it
                        pendingLink = Regex("""HYPERLINK\s+"([^"]+)"""").find(groupText(i))?.groupValues?.get(1)
                    } else if (word == "stylesheet") {
                        Regex("""\{[^{}]*?\\s(\d+)(?![a-z])[^{}]*?\s([^;{}\\]*);""").findAll(groupText(i)).forEach { m ->
                            val name = m.groupValues[2].trim().lowercase().replace(" ", "")
                            val level = when { name == "title" -> 1; name == "subtitle" -> 2; else -> Regex("^heading([1-9])$").find(name)?.groupValues?.get(1)?.toInt()?.coerceAtMost(6) }
                            if (level != null) headingStyles[m.groupValues[1].toInt()] = level
                        }
                    }
                    if (starred) { starred = false; if (word != "shppict" && word != "listtext" && word != "pntext") { st.skip = true; continue } }
                    if (word in SKIPPED) { if (word == "pict" || word == "object" || word == "shpinst") pictures = true; st.skip = true; continue }
                    if (word == "bin") { i = minOf(s.length, i + (num ?: 0).coerceAtLeast(0)); continue }
                    if (st.skip) continue
                    val on = num != 0
                    when (word) {
                        "par", "sect" -> endPara()
                        "page" -> { endPara(); out += Block.Rule }
                        "line" -> put('\n'); "tab" -> put('\t')
                        "emdash" -> put('—'); "endash" -> put('–'); "bullet" -> put('•')
                        "lquote" -> put('‘'); "rquote" -> put('’'); "ldblquote" -> put('“'); "rdblquote" -> put('”')
                        "emspace", "enspace", "qmspace" -> put(' ')
                        "u" -> { flushHex(); if (num != null) { val cp = if (num < 0) num + 65536 else num; text.append(cp.toChar()) }; ucSkip = st.uc }
                        "uc" -> st.uc = (num ?: 1).coerceIn(0, 8)
                        "b" -> { flushText(); st.bold = on }
                        "i" -> { flushText(); st.italic = on }
                        "ul", "uld", "uldb", "ulw", "ulwave", "ulth" -> { flushText(); st.under = on }
                        "ulnone" -> { flushText(); st.under = false }
                        "strike", "striked" -> { flushText(); st.strike = on }
                        "plain" -> { flushText(); st.bold = false; st.italic = false; st.under = false; st.strike = false }
                        "pard" -> { heading = 0; inTable = false }
                        "s" -> { if (heading == 0) heading = headingStyles[num ?: -1] ?: 0 }
                        "fldrslt" -> { flushText(); st.link = pendingLink; pendingLink = null }
                        "outlinelevel" -> heading = if (num != null && num in 0..8) (num + 1).coerceAtMost(6) else 0
                        "intbl" -> inTable = true
                        "cell", "nestcell" -> { cells.add(paraText().trim('\n')); inTable = true }
                        "row", "nestrow" -> { if (cells.isNotEmpty()) { rows += cells; cells = ArrayList() } }
                        "ansicpg" -> num?.let { n -> charset = cs("windows-$n", cs("cp$n", charset)) }
                        "mac" -> charset = cs("x-MacRoman", charset)
                        "pc" -> charset = cs("IBM437", charset); "pca" -> charset = cs("IBM850", charset)
                    }
                }
            }
        }
        flushText()
        if (cells.isNotEmpty() || rows.isNotEmpty()) flushTable()
        if (spans.any { it.text.isNotBlank() }) out += Block.Para(tidySpans(spans), heading)
        while (out.isNotEmpty() && (out.last() as? Block.Para)?.text?.isBlank() == true) out.removeAt(out.size - 1)
        return RichDoc(out, null, listOfNotNull("Pictures and drawn objects aren't shown.".takeIf { pictures }))
    }

    private fun cs(name: String, fallback: Charset = Charsets.ISO_8859_1): Charset = runCatching { Charset.forName(name) }.getOrDefault(fallback)
}
