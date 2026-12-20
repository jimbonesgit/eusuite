package com.eumeter.ui.files

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

/**
 * FENCED CODE in a markdown FILE (``` or ~~~, with or without a language).
 * eumeter's note renderer works a line at a time and knows no fences — in a
 * note the fence lines are text the person is typing — so the read-only file
 * viewer takes the fenced blocks out first, hands only the prose between
 * them to the host's renderer, and sets the code itself as it stands: no
 * fence lines, no markdown inside. Nothing here touches the note editor.
 * Pure on purpose: tested without a screen.
 */
object MarkdownFences {

    sealed interface Part { val text: String }
    data class Prose(override val text: String) : Part
    /** A fenced block's lines, without its fences; [lang] is the word after the opening fence ("" when none). */
    data class Code(override val text: String, val lang: String) : Part
    /** A table's cells, its heading row first; [text] is its source. */
    data class Table(override val text: String, val rows: List<List<String>>) : Part

    /** The page as one text, and where in it each code block sits (to draw the block's surface behind). */
    class Rendered(val text: AnnotatedString, val blocks: List<IntRange>)

    private val OPEN = Regex("""^ {0,3}(`{3,}|~{3,})(.*)$""")
    private val CLOSE = Regex("""^ {0,3}(`{3,}|~{3,})\s*$""")

    /** [source] in order: prose, code, prose… An unclosed fence runs to the end, as markdown has it. */
    fun split(source: String): List<Part> {
        val parts = mutableListOf<Part>()
        val buf = mutableListOf<String>()
        var fence: String? = null
        var lang = ""
        fun flush(code: Boolean) {
            if (code) parts += Code(buf.joinToString("\n"), lang)
            else if (buf.isNotEmpty()) parts += Prose(buf.joinToString("\n"))
            buf.clear()
        }
        for (raw in source.split('\n')) {
            val line = raw.removeSuffix("\r")
            val open = fence
            if (open == null) {
                val m = OPEN.matchEntire(line)
                val info = m?.groupValues?.get(2)?.trim().orEmpty()
                // a backtick fence's info can't hold a backtick (that is inline code, e.g. ```x```)
                if (m != null && !(m.groupValues[1][0] == '`' && '`' in info)) {
                    flush(code = false)
                    fence = m.groupValues[1]
                    lang = info.substringBefore(' ')
                } else buf += line
            } else {
                val m = CLOSE.matchEntire(line)
                if (m != null && m.groupValues[1][0] == open[0] && m.groupValues[1].length >= open.length) {
                    flush(code = true)
                    fence = null
                } else buf += line
            }
        }
        flush(code = fence != null)
        return parts
    }

    private val RULE_CELL = Regex(""":?-+:?""")

    /** A row's cells: the bars at its two ends are not cells, and \\| is a bar inside one. */
    internal fun cells(line: String): List<String> {
        val t = line.trim().removePrefix("|")
        val out = mutableListOf(StringBuilder())
        var i = 0
        while (i < t.length) {
            if (t[i] == '\\' && t.getOrNull(i + 1) == '|') { out.last().append('|'); i += 2; continue }
            if (t[i] == '|') out += StringBuilder() else out.last().append(t[i])
            i++
        }
        if (out.size > 1 && out.last().isBlank()) out.removeAt(out.lastIndex)
        return out.map { it.toString().trim() }
    }

    /** Prose with its tables taken out: a line with a bar, then a line of dashes with as many cells, then rows until a line without a bar. */
    fun tables(prose: Prose): List<Part> {
        val lines = prose.text.split('\n')
        val out = mutableListOf<Part>()
        val buf = mutableListOf<String>()
        var i = 0
        while (i < lines.size) {
            val head = if ('|' in lines[i] && i + 1 < lines.size && '|' in lines[i + 1] && '-' in lines[i + 1]) cells(lines[i]) else null
            val rule = head?.let { cells(lines[i + 1]) }
            if (head == null || rule == null || rule.size != head.size || !rule.all { RULE_CELL.matches(it) }) { buf += lines[i++]; continue }
            var end = i + 2
            while (end < lines.size && '|' in lines[end]) end++
            if (buf.isNotEmpty()) { out += Prose(buf.joinToString("\n")); buf.clear() }
            out += Table(lines.subList(i, end).joinToString("\n"), listOf(head) + lines.subList(i + 2, end).map { r -> cells(r).let { c -> List(head.size) { c.getOrElse(it) { "" } } } })
            i = end
        }
        if (buf.isNotEmpty()) out += Prose(buf.joinToString("\n"))
        return out
    }

    private val BOLD = SpanStyle(fontWeight = FontWeight.SemiBold)

    /** Columns that line up where [columns] letters hold them; narrower than that, each row as its first cell, then "heading: value" lines. */
    private fun AnnotatedString.Builder.table(t: Table, codeStyle: SpanStyle, columns: Int, prose: (String) -> AnnotatedString): Boolean {
        val rows = t.rows.map { r -> r.map { if (it.isEmpty()) AnnotatedString("") else prose(it) } }
        val widths = rows.first().indices.map { c -> rows.maxOf { it[c].length } }
        if (widths.sum() + 2 * (widths.size - 1) <= columns) {
            withStyle(codeStyle) {
                rows.forEachIndexed { y, r ->
                    if (y > 0) append('\n')
                    r.forEachIndexed { x, cell ->
                        if (y == 0) withStyle(BOLD) { append(cell) } else append(cell)
                        if (x < r.lastIndex) append(" ".repeat(widths[x] - cell.length + 2))
                    }
                }
            }
            return true
        }
        rows.drop(1).forEachIndexed { y, r ->
            if (y > 0) append("\n\n")
            withStyle(BOLD) { append(r.first()) }
            for (x in 1 until r.size) if (r[x].isNotEmpty()) {
                append('\n')
                if (rows.first()[x].isNotEmpty()) { append(rows.first()[x]); append(": ") }
                append(r[x])
            }
        }
        return false
    }

    /** The whole page: prose through [prose] (the host's markdown look), code in [codeStyle], tables for a page [columns] letters wide. */
    fun render(source: String, codeStyle: SpanStyle, columns: Int = 80, prose: (String) -> AnnotatedString): Rendered {
        val blocks = mutableListOf<IntRange>()
        val text = buildAnnotatedString {
            split(source).flatMap { if (it is Prose) tables(it) else listOf(it) }.forEachIndexed { i, part ->
                if (i > 0) append('\n')
                when (part) {
                    is Prose -> append(prose(part.text))
                    is Table -> {
                        val from = length
                        if (table(part, codeStyle, columns, prose)) blocks += from until length
                    }
                    is Code -> {
                        val from = length
                        withStyle(codeStyle) { append(part.text) }
                        blocks += from until length
                    }
                }
            }
        }
        return Rendered(text, blocks)
    }
}
