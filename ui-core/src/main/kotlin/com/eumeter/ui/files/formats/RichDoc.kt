package com.eumeter.ui.files.formats

/**
 * A DOCUMENT AS THE VIEWER DRAWS IT — what every word-processor, slide,
 * e-book and mail format is read into: sections (a book's chapters, a
 * deck's slides; one for a plain document) of blocks (paragraphs, headings,
 * list items, tables, pictures). Pure data: parsers fill it, one viewer
 * shows it, and [toText] / [toMarkdown] are the "save a copy as" forms.
 */
data class Span(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strike: Boolean = false,
    val code: Boolean = false,
    /** Where it leads, shown and copyable — never followed by the viewer. */
    val link: String? = null,
)

sealed interface Block {
    /** A paragraph. [heading] 1–6 makes it a heading; [marker] ("•", "3.") a list item; [indent] its depth. */
    data class Para(
        val spans: List<Span>,
        val heading: Int = 0,
        val marker: String? = null,
        val indent: Int = 0,
        val quote: Boolean = false,
        /** Kept exactly as spaced (code, preformatted text). */
        val pre: Boolean = false,
        /** Docx only: this paragraph's place in the file, when its text can be edited without losing anything. */
        val editKey: Int = -1,
    ) : Block {
        val text: String get() = if (spans.size == 1) spans[0].text else spans.joinToString("") { it.text }
    }

    data class Table(val rows: List<List<String>>) : Block

    /** A picture. [bytes] null: one the document refers to but that can't be shown (its [name] is said instead). */
    class Image(val name: String, val bytes: ByteArray?) : Block

    /** A break between pages or parts. */
    data object Rule : Block
}

class DocSection(val title: String, loader: () -> List<Block>) {
    constructor(title: String, blocks: List<Block>) : this(title, { blocks })
    /** Read when first shown: a long book is not unpacked whole to show its first chapter. */
    val blocks: List<Block> by lazy(loader)
}

class RichDoc(
    val sections: List<DocSection>,
    val title: String? = null,
    /** What this view leaves out, said plainly under the document ("Footnotes and headers aren't shown."). */
    val notes: List<String> = emptyList(),
    /** One section at a time with a chooser (a book); false = all in one scroll (a deck, a document). */
    val paged: Boolean = false,
) {
    constructor(blocks: List<Block>, title: String? = null, notes: List<String> = emptyList()) : this(listOf(DocSection("", blocks)), title, notes)

    /** The whole document as plain text. */
    fun toText(): String = buildString {
        sections.forEachIndexed { i, s ->
            if (sections.size > 1 && s.title.isNotBlank()) { if (isNotEmpty()) append('\n'); append(s.title).append("\n\n") }
            for (b in s.blocks) when (b) {
                is Block.Para -> { repeat(b.indent) { append("  ") }; b.marker?.let { append(it).append(' ') }; append(b.text).append(if (b.heading > 0) "\n\n" else "\n") }
                is Block.Table -> { b.rows.forEach { r -> append(r.joinToString("\t") { it.replace('\n', ' ') }).append('\n') }; append('\n') }
                is Block.Image -> append("[picture: ").append(b.name).append("]\n")
                Block.Rule -> append('\n')
            }
        }
    }.trimEnd() + "\n"

    /** The whole document as markdown: headings, emphasis, lists, tables, links. Pictures become their names. */
    fun toMarkdown(): String = buildString {
        fun esc(t: String) = t.replace("\\", "\\\\").replace("*", "\\*").replace("_", "\\_").replace("`", "\\`").replace("[", "\\[")
        fun spans(l: List<Span>): String = l.joinToString("") { sp ->
            if (sp.text.isBlank()) return@joinToString sp.text
            val lead = sp.text.takeWhile { it.isWhitespace() }; val trail = sp.text.takeLastWhile { it.isWhitespace() }
            var t = if (sp.code) "`" + sp.text.trim() + "`" else esc(sp.text.trim())
            if (sp.strike) t = "~~$t~~"
            if (sp.bold && sp.italic) t = "***$t***" else if (sp.bold) t = "**$t**" else if (sp.italic) t = "*$t*"
            if (sp.link != null) t = "[$t](${sp.link})"
            lead + t + trail
        }
        var inList = false
        sections.forEach { s ->
            if (sections.size > 1 && s.title.isNotBlank()) { if (isNotEmpty()) append('\n'); append("# ").append(s.title).append("\n\n"); inList = false }
            for (b in s.blocks) when (b) {
                is Block.Para -> {
                    val listItem = b.marker != null
                    if (inList && !listItem) append('\n')
                    when {
                        b.pre -> append("```\n").append(b.text).append("\n```\n\n")
                        // inside a multi-section document the section title is the top heading
                        b.heading > 0 -> { repeat((b.heading + if (sections.size > 1) 1 else 0).coerceAtMost(6)) { append('#') }; append(' ').append(spans(b.spans).replace('\n', ' ')).append("\n\n") }
                        listItem -> {
                            repeat(b.indent) { append("  ") }
                            append(if (b.marker!!.firstOrNull()?.isLetterOrDigit() == true) b.marker.trimEnd('.', ')') + "." else "-").append(' ')
                            append(spans(b.spans).replace("\n", "  \n  ")).append('\n')
                        }
                        b.quote -> append("> ").append(spans(b.spans).replace("\n", "\n> ")).append("\n\n")
                        b.text.isBlank() -> {}
                        else -> append(spans(b.spans).replace("\n", "  \n")).append("\n\n")
                    }
                    inList = listItem
                }
                is Block.Table -> {
                    if (inList) { append('\n'); inList = false }
                    val w = b.rows.maxOfOrNull { it.size } ?: 0
                    fun row(r: List<String>) = "| " + (0 until w).joinToString(" | ") { c -> r.getOrElse(c) { "" }.replace("|", "\\|").replace("\n", "<br>") } + " |\n"
                    b.rows.firstOrNull()?.let { append(row(it)); append("|").append(" --- |".repeat(w)).append('\n') }
                    b.rows.drop(1).forEach { append(row(it)) }
                    append('\n')
                }
                is Block.Image -> { if (inList) { append('\n'); inList = false }; append("*[picture: ").append(b.name).append("]*\n\n") }
                Block.Rule -> { if (inList) { append('\n'); inList = false }; append("---\n\n") }
            }
        }
    }.trimEnd() + "\n"
}

/** A sheet of a workbook (or any table read from a file): rows of cells, padded to the widest. */
class Sheet(val name: String, rows: List<List<String>>, val truncated: Boolean = false) {
    val rows: List<List<String>> = run {
        // rows and columns that are empty to the end are not part of the table
        var last = rows.size
        while (last > 0 && rows[last - 1].all { it.isEmpty() }) last--
        val kept = rows.subList(0, last)
        val width = kept.maxOfOrNull { r -> r.indexOfLast { it.isNotEmpty() } + 1 } ?: 0
        kept.map { r -> if (r.size == width) r else if (r.size > width) r.subList(0, width) else r + List(width - r.size) { "" } }
    }
}

/** Counts a list's items the way its numbering asks: 1 2 3, a b c, i ii iii. */
internal object ListNumbers {
    fun format(n: Int, style: String): String = when (style) {
        "lowerLetter", "a" -> letters(n)
        "upperLetter", "A" -> letters(n).uppercase()
        "lowerRoman", "i" -> roman(n).lowercase()
        "upperRoman", "I" -> roman(n)
        else -> n.toString()
    }
    private fun letters(n: Int): String { var x = n; val sb = StringBuilder(); while (x > 0) { x--; sb.append('a' + x % 26); x /= 26 }; return sb.reverse().toString().ifEmpty { "a" } }
    private fun roman(n: Int): String {
        if (n <= 0 || n >= 4000) return n.toString()
        val v = intArrayOf(1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1)
        val r = arrayOf("M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I")
        var x = n; val sb = StringBuilder()
        for (i in v.indices) while (x >= v[i]) { sb.append(r[i]); x -= v[i] }
        return sb.toString()
    }
}

/** Merges neighbours that look the same and drops empty spans, so a run-per-word document reads as paragraphs. */
internal fun tidySpans(spans: List<Span>): List<Span> {
    val out = ArrayList<Span>(spans.size)
    for (s in spans) {
        if (s.text.isEmpty()) continue
        val last = out.lastOrNull()
        if (last != null && last.copy(text = "") == s.copy(text = "")) out[out.size - 1] = last.copy(text = last.text + s.text) else out += s
    }
    return out
}
