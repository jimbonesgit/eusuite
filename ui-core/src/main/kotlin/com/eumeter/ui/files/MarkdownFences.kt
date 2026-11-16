package com.eumeter.ui.files

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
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

    /** The whole page: prose through [prose] (the host's markdown look), code in [codeStyle]. */
    fun render(source: String, codeStyle: SpanStyle, prose: (String) -> AnnotatedString): Rendered {
        val blocks = mutableListOf<IntRange>()
        val text = buildAnnotatedString {
            split(source).forEachIndexed { i, part ->
                if (i > 0) append('\n')
                when (part) {
                    is Prose -> append(prose(part.text))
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
