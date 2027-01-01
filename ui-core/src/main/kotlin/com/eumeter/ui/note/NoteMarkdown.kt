package com.eumeter.ui.note

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp

/**
 * Markdown machinery for the live note editor.
 *
 * Two rendering modes, both driven by [VisualTransformation] so the document
 * is ALWAYS editable:
 *  - [LiveMarkdownTransformation] — Obsidian-style live preview: markdown
 *    "snaps" into its rendered form (checkbox glyphs, big headings, hidden
 *    ** delimiters); only the line the cursor is on reveals its raw syntax.
 *  - [MarkdownTransformation] — plain source with syntax highlighting
 *    (the optional "view source" mode).
 *
 * Task lines are parsed forgivingly — "- []", "* [ ]" and "[X]" all count —
 * but are always written back in canonical "- [ ] " / "- [x] " form.
 */

val TASK_LINE     = Regex("""^(\s*)[-*] \[( ?|x|X)]\s?(.*)$""")
val BULLET_LINE   = Regex("""^(\s*)[-*] (.*)$""")
val NUMBERED_LINE = Regex("""^(\s*)(\d+)\. (.*)$""")
val QUOTE_LINE    = Regex("""^>\s*(.*)$""")
val HR_LINE       = Regex("""^[-_*]{3,}\s*$""")
val INLINE_FMT    = Regex("""\*\*(.+?)\*\*|`(.+?)`|\*(.+?)\*""")

/**
 * LINKS, in the three forms a note actually contains them.
 *
 * 1. `[[wiki links]]` — Obsidian's own, the form an imported vault is full
 *    of. Nothing resolves them to another note yet; they are drawn as links
 *    so the text reads correctly, and an unresolved one is simply inert.
 * 2. `[label](target)` — ordinary markdown.
 * 3. A bare http(s) URL, which is how most links get typed in practice.
 *
 * Group 1/2 = wiki target and its optional |alias; 3/4 = markdown label and
 * target; 5 = a bare URL.
 */
val LINK_FMT = Regex(
    """\[\[([^\[\]|]+)(?:\|([^\[\]]+))?]]""" +
        """|\[([^\[\]]*)]\(([^()\s]+)\)""" +
        """|(https?://[^\s<>()\[\]]+)""",
)

/**
 * FOLDING — which lines are collapsed, and what that hides.
 *
 * A line can be folded when something is nested UNDER it: deeper-indented
 * list items below a bullet or task, or the lines below a heading up to the
 * next heading of the same or higher level. Folding hides those lines from
 * the rendered text entirely; the document itself never changes, so a fold
 * is a view state, never an edit.
 *
 * Folds are keyed by the line's TEXT plus its index, not by index alone: an
 * index shifts the moment a line is inserted above, and a note reopened
 * after an edit would have folded the wrong things.
 */
fun foldKeyOf(lineIndex: Int, line: String): String = "$lineIndex:${line.trim()}"

/** The lines [lineIndex] owns — what folding it would hide. Empty = not foldable. */
fun foldableRangeOf(lines: List<String>, lineIndex: Int): IntRange? {
    val line = lines.getOrNull(lineIndex) ?: return null
    val headingLevel = line.takeWhile { it == '#' }.length.takeIf {
        it in 1..6 && line.getOrNull(it) == ' '
    }
    if (headingLevel != null) {
        // Everything down to the next heading of the same or higher level.
        var end = lineIndex
        for (i in lineIndex + 1 until lines.size) {
            val lvl = lines[i].takeWhile { it == '#' }.length.takeIf {
                it in 1..6 && lines[i].getOrNull(it) == ' '
            }
            if (lvl != null && lvl <= headingLevel) break
            end = i
        }
        return if (end > lineIndex) (lineIndex + 1)..end else null
    }
    // A list item owns the deeper-indented lines below it.
    val isListLine = TASK_LINE.matches(line) || BULLET_LINE.matches(line) ||
        NUMBERED_LINE.matches(line)
    if (!isListLine) return null
    val indent = line.indexOfFirst { it != ' ' }.coerceAtLeast(0)
    var end = lineIndex
    for (i in lineIndex + 1 until lines.size) {
        val l = lines[i]
        if (l.isBlank()) { end = i; continue }
        val ind = l.indexOfFirst { it != ' ' }.coerceAtLeast(0)
        if (ind <= indent) break
        end = i
    }
    // Trailing blanks belong to whatever comes next, not to this fold.
    while (end > lineIndex && lines[end].isBlank()) end--
    return if (end > lineIndex) (lineIndex + 1)..end else null
}

/** A foldable line in the rendered text: where its arrow is, and its key. */
class FoldHit(
    val transStart: Int,
    val transEnd: Int,
    val key: String,
    val folded: Boolean,
    /** Original offset of the line's start. */
    val origLineStart: Int = 0,
    /** Original offset where the line's PROSE begins — past its indent and
     *  its "- " / "- [ ] " / "# " marker. The tap target for a fold is
     *  everything left of this: the arrow, the indent and the bullet,
     *  which is where a finger or a mouse actually lands. */
    val origProseStart: Int = 0,
)

/**
 * Toggle a fold — and KEEP THE CARET VISIBLE. Folding a range the caret
 * sits in would put the caret inside hidden text, and the auto-open rule
 * ([foldsToOpen]) would immediately unfold it again, so nothing containing
 * the caret could ever be collapsed (Jim: "cannot collapse at all"). Every
 * outliner moves the caret to the fold's own line instead; so does this.
 *
 * Returns the new folded set and the selection to apply (unchanged unless
 * it had to move).
 */
fun toggleFold(
    text: String,
    selection: IntRange,
    lineIndex: Int,
    folded: Set<String>,
): Pair<Set<String>, IntRange> {
    val lines = text.split("\n")
    val line = lines.getOrNull(lineIndex) ?: return folded to selection
    val range = foldableRangeOf(lines, lineIndex) ?: return folded to selection
    val key = foldKeyOf(lineIndex, line)
    if (key in folded) return (folded - key) to selection
    var start = 0
    for (i in 0 until lineIndex) start += lines[i].length + 1
    val headEnd = start + line.length
    var ownedEnd = headEnd
    for (j in range) ownedEnd += 1 + lines[j].length
    val caretInside = selection.first <= ownedEnd && selection.last > headEnd
    return (folded + key) to (if (caretInside) headEnd..headEnd else selection)
}

/**
 * Folds the SELECTION has reached into — an edit above that shifted the
 * offsets, select-all, a jump to the end — which must open, or text would
 * be typed somewhere invisible. The line a fold is ON does not count: a
 * caret at the end of the head line is exactly where [toggleFold] leaves
 * it.
 */
fun foldsToOpen(text: String, selection: IntRange, folded: Set<String>): Set<String> {
    if (folded.isEmpty()) return emptySet()
    val lines = text.split("\n")
    val opened = mutableSetOf<String>()
    var start = 0
    for ((i, line) in lines.withIndex()) {
        val end = start + line.length
        val key = foldKeyOf(i, line)
        if (key in folded) {
            foldableRangeOf(lines, i)?.let { owned ->
                var e = end
                for (j in owned) e += 1 + lines[j].length
                if (selection.first <= e && selection.last > end) opened += key
            }
        }
        start = end + 1
    }
    return opened
}

/**
 * Where to LAND a caret on open without disturbing the folds. A caret is
 * restored (or defaulted to the end) before anyone has typed, and the
 * auto-open rule above would take that landing for a reach into the fold
 * and unroll it — a collapsed outline reopened unrolled, every time, with
 * nobody having touched it (Jim, 2026-09-23). A caret that would land
 * inside a folded range lands at the end of the fold's own line instead,
 * exactly where [toggleFold] leaves it; any other caret is returned as is.
 */
fun caretClearOfFolds(text: String, caret: Int, folded: Set<String>): Int {
    if (folded.isEmpty()) return caret
    val lines = text.split("\n")
    var start = 0
    for ((i, line) in lines.withIndex()) {
        val end = start + line.length
        if (foldKeyOf(i, line) in folded) {
            foldableRangeOf(lines, i)?.let { owned ->
                var e = end
                for (j in owned) e += 1 + lines[j].length
                if (caret > end && caret <= e) return end
            }
        }
        start = end + 1
    }
    return caret
}

/** A tappable link in the rendered text, in transformed offsets. */
class LinkHit(
    val transStart: Int,
    val transEnd: Int,
    /** Where it points: a URL, or a note name for a wiki link. */
    val target: String,
    val isWiki: Boolean,
)

fun MatchResult.isTaskChecked() = groupValues[2].equals("x", ignoreCase = true)

/**
 * How far into [line] its LINE MARKER runs — the "- ", "- [ ] ", "1. ",
 * "# " or "> " that renders as a glyph — or null when the line has none.
 *
 * This is the boundary Obsidian reveals on: a caret at or before it is
 * editing the marker and should see the characters; a caret past it is
 * writing prose and should see the glyph. Measured on the RENDERED prefix
 * (including its trailing space) so clicking just left of the first letter
 * still counts as being in the text, not in the marker.
 */
fun markerEndOf(line: String): Int? {
    val first = firstMark(line)
    if (mayBeList(first)) {
        if (line.indexOf('[') >= 0) TASK_LINE.matchEntire(line)?.let { m ->
            val bracketEnd = line.indexOf(']') + 1
            return bracketEnd + if (line.getOrNull(bracketEnd) == ' ') 1 else 0
        }
        BULLET_LINE.matchEntire(line)?.let {
            val indent = line.indexOfFirst { c -> c != ' ' }.coerceAtLeast(0)
            return indent + 2
        }
    }
    if (first.isDigit()) NUMBERED_LINE.matchEntire(line)?.let { m ->
        return m.groupValues[1].length + m.groupValues[2].length + 2
    }
    when {
        line.startsWith("# ")   -> return 2
        line.startsWith("## ")  -> return 3
        line.startsWith("### ") -> return 4
    }
    if (first == '>') QUOTE_LINE.matchEntire(line)?.let { m ->
        return line.length - m.groupValues[1].length
    }
    return null
}

/** Flips a task line between checked/unchecked; null if [line] is not a task. */
fun toggleTaskLine(line: String): String? {
    val m = TASK_LINE.matchEntire(line) ?: return null
    val box = if (m.isTaskChecked()) "- [ ]" else "- [x]"
    return "${m.groupValues[1]}$box ${m.groupValues[3]}"
}

// ── Live preview rendering ────────────────────────────────────────────────────

/** A rendered document plus everything needed to interact with it. */
class RenderedMarkdown(
    val text: AnnotatedString,
    val mapping: OffsetMapping,
    /** Tappable checkbox glyphs, in transformed offsets, with their source line. */
    val checkboxes: List<CheckboxHit>,
    /** Tappable links, in transformed offsets. */
    val links: List<LinkHit> = emptyList(),
    /** Fold arrows, in transformed offsets. */
    val folds: List<FoldHit> = emptyList(),
)

class CheckboxHit(
    val transStart: Int,
    val transEnd: Int,
    val origLineStart: Int,
    val origLine: String,
)

/** Plain mutable holder — written from filter() during layout, read by gesture handlers. */
class RenderedMarkdownRef {
    var value: RenderedMarkdown? = null
}

class LiveMarkdownTransformation(
    private val accent: Color,
    private val onSurface: Color,
    private val codeBackground: Color,
    /** Original-text range of the cursor's line(s); shown as raw source. Null = render everything. */
    private val revealRange: IntRange?,
    /** The selection itself — see [renderLiveMarkdown]'s caretRange. */
    private val caretRange: IntRange? = null,
    /** Collapsed lines — see [renderLiveMarkdown]'s foldedKeys. */
    private val foldedKeys: Set<String> = emptySet(),
    /** The fold arrow under the pointer (desktop hover) — drawn in the accent. */
    private val hoveredFoldKey: String? = null,
    /** Width in sp of a rendered line prefix — see [renderLiveMarkdown]. */
    private val prefixWidthSp: ((AnnotatedString) -> Float)? = null,
    private val onRendered: (RenderedMarkdown) -> Unit,
) : VisualTransformation {
    // ONE RENDER PER TEXT. The text field asks its transformation more than
    // once per keystroke — its scroll modifier filters again on every
    // recomposition, and the phone's freeze log showed the whole render
    // twice per key (2026-10-12, a 2,300-line note: seconds per letter).
    private var lastText: String? = null
    private var lastOut: TransformedText? = null

    override fun filter(text: AnnotatedString): TransformedText {
        lastOut?.let { if (text.text == lastText) return it }
        val rendered = renderLiveMarkdown(
            text.text, accent, onSurface, codeBackground, revealRange, caretRange, foldedKeys,
            hoveredFoldKey = hoveredFoldKey, prefixWidthSp = prefixWidthSp,
        )
        onRendered(rendered)
        return TransformedText(rendered.text, rendered.mapping).also {
            lastText = text.text
            lastOut = it
        }
    }
}

/** The first character that is not blank — what decides which line regexes
 *  can possibly match. On Android every Regex call crosses into ICU, and
 *  seven of them per line on a 2,300-line note were most of a keystroke. */
internal fun firstMark(line: String): Char = line.firstOrNull { !it.isWhitespace() } ?: '\u0000'
internal fun mayBeList(c: Char): Boolean = c == '-' || c == '*'

class MarkdownTransformation(
    private val accent: Color,
    private val onSurface: Color,
    private val codeBackground: Color,
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText = TransformedText(
        highlightMarkdown(text.text, accent, onSurface, codeBackground),
        OffsetMapping.Identity,
    )
}

/** Builds the transformed document: replaced markers, hidden delimiters, styles. */
private class LiveRenderBuilder(val source: String) {
    class Op(val origStart: Int, val origLen: Int, val newLen: Int, val transStart: Int)
    class Style(val style: SpanStyle, val start: Int, val end: Int)

    /** A line laid out as its own paragraph so its wrapped lines can hang
     *  under its prose: transformed range, and where its prose begins in
     *  ORIGINAL offsets (resolved through the mapping once it exists). */
    class Para(val start: Int, val end: Int, val origProseStart: Int)

    val sb = StringBuilder()
    val ops = mutableListOf<Op>()
    val styles = mutableListOf<Style>()
    val checkboxes = mutableListOf<CheckboxHit>()
    val links = mutableListOf<LinkHit>()
    val folds = mutableListOf<FoldHit>()
    val paras = mutableListOf<Para>()

    fun emit(from: Int, to: Int) {
        sb.append(source, from, to)
    }

    fun replace(from: Int, to: Int, new: String) {
        ops += Op(from, to - from, new.length, sb.length)
        sb.append(new)
    }

    fun style(s: SpanStyle, from: Int, to: Int) {
        if (to > from) styles += Style(s, from, to)
    }

    /**
     * Emits [from]..[to] with LINKS drawn as links — brackets and target
     * hidden, the label coloured and recorded as a hit — then hands each
     * stretch between them to the inline-formatting pass.
     *
     * Links are matched first because their target can contain characters
     * the emphasis regex would otherwise claim (an underscore or asterisk
     * inside a URL), which is how a link ends up half-italic.
     */
    fun emitLinked(from: Int, to: Int, codeBackground: Color, accent: Color) {
        // No '[' and no "http" in the run = no link; skip the regex.
        var could = false
        for (i in from until to) {
            val c = source[i]
            if (c == '[' || (c == 'h' && source.startsWith("http", i))) { could = true; break }
        }
        if (!could) { emitInline(from, to, codeBackground); return }
        var pos = from
        for (m in LINK_FMT.findAll(source.subSequence(from, to))) {
            val s = from + m.range.first
            val e = from + m.range.last + 1
            emitInline(pos, s, codeBackground)
            val wiki = m.groupValues[1].isNotEmpty()
            val mdLink = m.groupValues[4].isNotEmpty()
            // What the reader sees, and where it goes.
            val label = when {
                wiki -> m.groupValues[2].ifEmpty { m.groupValues[1] }
                mdLink -> m.groupValues[3].ifEmpty { m.groupValues[4] }
                else -> m.groupValues[5]
            }
            val target = when {
                wiki -> m.groupValues[1]
                mdLink -> m.groupValues[4]
                else -> m.groupValues[5]
            }
            val base = sb.length
            if (label == source.substring(s, e)) {
                // A bare URL is its own label — emit it, never replace it,
                // so its offsets stay identity-mapped.
                emit(s, e)
            } else {
                replace(s, e, label)
            }
            style(
                SpanStyle(color = accent, textDecoration = TextDecoration.Underline),
                base, sb.length,
            )
            links += LinkHit(base, sb.length, target, wiki)
            pos = e
        }
        emitInline(pos, to, codeBackground)
    }

    /** Emits [from]..[to] of the source, hiding inline delimiters and styling their content. */
    fun emitInline(from: Int, to: Int, codeBackground: Color) {
        // No '*' and no '`' = nothing inline to style; skip the regex.
        var could = false
        for (i in from until to) { val c = source[i]; if (c == '*' || c == '`') { could = true; break } }
        if (!could) { emit(from, to); return }
        var pos = from
        for (m in INLINE_FMT.findAll(source.subSequence(from, to))) {
            val s = from + m.range.first
            val e = from + m.range.last + 1
            emit(pos, s)
            when {
                m.groupValues[1].isNotEmpty() -> {
                    replace(s, s + 2, "")
                    val base = sb.length
                    emit(s + 2, e - 2)
                    style(SpanStyle(fontWeight = FontWeight.Bold), base, sb.length)
                    replace(e - 2, e, "")
                }
                m.groupValues[2].isNotEmpty() -> {
                    replace(s, s + 1, "")
                    val base = sb.length
                    emit(s + 1, e - 1)
                    style(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBackground), base, sb.length)
                    replace(e - 1, e, "")
                }
                else -> {
                    replace(s, s + 1, "")
                    val base = sb.length
                    emit(s + 1, e - 1)
                    style(SpanStyle(fontStyle = FontStyle.Italic), base, sb.length)
                    replace(e - 1, e, "")
                }
            }
            pos = e
        }
        emit(pos, to)
    }
}

fun renderLiveMarkdown(
    source: String,
    accent: Color,
    onSurface: Color,
    codeBackground: Color,
    revealRange: IntRange?,
    /** The selection itself, in original offsets — where the caret really
     *  is, as opposed to [revealRange], which is the whole line it sits on.
     *  A line's MARKER reveals only when this reaches into it (Obsidian's
     *  rule); null falls back to revealing the marker on any touched line. */
    caretRange: IntRange? = null,
    /** Keys of the lines the reader has collapsed (see [foldKeyOf]). The
     *  lines they own are hidden; the document itself is untouched. */
    foldedKeys: Set<String> = emptySet(),
    /** The fold whose arrow the pointer is over: drawn in the accent so the
     *  control reads as one before it is clicked. */
    hoveredFoldKey: String? = null,
    /**
     * HANGING INDENTS. Measures a rendered line prefix (arrow, indent,
     * bullet or checkbox — as styled) and returns its width in sp. When
     * given, every list line, quote and indented line is laid out as its
     * own paragraph whose wrapped lines start under the prose, not under
     * the bullet — the way every outliner and Obsidian wrap a list item.
     *
     * Paragraph boundaries cost a rendered line break of their own, and a
     * newline character at one shows up as an EXTRA blank line (on Skia and
     * on Android alike), so the newline beside a hanging line is rendered as
     * a zero-width space instead: same length, one-to-one offsets, no gap.
     * Null keeps the single-paragraph rendering (plain newlines, no indent).
     */
    prefixWidthSp: ((AnnotatedString) -> Float)? = null,
    /** False where the note is only read: an arrow that folds nothing is not drawn. */
    arrows: Boolean = true,
): RenderedMarkdown {
    val b = LiveRenderBuilder(source)
    val subtle = onSurface.copy(alpha = 0.35f)

    var lineStart = 0
    val lines = source.split("\n")
    // Which lines are hidden by a fold, and which lines carry an arrow.
    // Computed up front so a fold's own line still renders (with its arrow)
    // while everything it owns disappears. Nested folds simply union.
    val hidden = HashSet<Int>()
    val foldedAt = HashMap<Int, String>()
    val foldableAt = HashMap<Int, String>()
    // ONE PASS, AND ONLY WHERE IT CAN PAY.
    //
    // foldableRangeOf scans forward from a line and runs several regexes on
    // it, so calling it for every line of a long document on every keystroke
    // was O(lines^2) of pure render cost. A line can only be foldable if the
    // line AFTER it is indented deeper or it is a heading — both cheap tests
    // — so the expensive call is made only for those candidates.
    if (arrows && lines.size > 1) {
        for (i in 0 until lines.size - 1) {
            val line = lines[i]
            val couldFold = line.startsWith("#") ||
                run {
                    val next = lines[i + 1]
                    next.isNotBlank() &&
                        next.indexOfFirst { it != ' ' } > line.indexOfFirst { it != ' ' }
                            .coerceAtLeast(0)
                }
            if (!couldFold) continue
            val range = foldableRangeOf(lines, i) ?: continue
            val key = foldKeyOf(i, lines[i])
            foldableAt[i] = key
            if (key in foldedKeys) {
                foldedAt[i] = key
                for (j in range) hidden += j
            }
        }
    }
    // WHICH LINES HANG (see prefixWidthSp): anything with a prefix its
    // continuation should line up under. Blank lines never do.
    val hangs = BooleanArray(lines.size)
    if (prefixWidthSp != null) {
        for ((i, line) in lines.withIndex()) {
            if (i in hidden || line.isBlank()) continue
            hangs[i] = i in foldableAt || line.startsWith(" ") ||
                firstMark(line).let { c ->
                    (mayBeList(c) && (TASK_LINE.matches(line) || BULLET_LINE.matches(line))) ||
                        (c.isDigit() && NUMBERED_LINE.matches(line)) ||
                        (c == '>' && QUOTE_LINE.matches(line))
                }
        }
    }
    // The next line that is actually rendered after each one — a fold can
    // hide the lines in between, and the newline treatment below depends on
    // the neighbour that is SHOWN, not the one in the source.
    val nextVisible = IntArray(lines.size) { -1 }
    run {
        var nv = -1
        for (i in lines.indices.reversed()) {
            nextVisible[i] = nv
            if (i !in hidden) nv = i
        }
    }
    for ((index, line) in lines.withIndex()) {
        val lineEnd = lineStart + line.length
        val paraStart = b.sb.length
        if (index in hidden) {
            // FOLDED AWAY. The characters must still exist in the document —
            // this is a view, not an edit — so they are replaced with
            // nothing, and the offset mapping carries the caret across them
            // exactly as it does for any other hidden run.
            b.replace(lineStart, lineEnd, "")
            // Its newline goes too, or a fold would leave a blank line
            // behind for every line it hid.
            if (index < lines.lastIndex) b.replace(lineEnd, lineEnd + 1, "")
            lineStart = lineEnd + 1
            continue
        }
        val touched = revealRange != null && lineStart <= revealRange.last && lineEnd >= revealRange.first
        // OBSIDIAN'S RULE, not "the whole line goes raw".
        //
        // A line the caret merely sits ON kept its bullet as "- " and its
        // checkbox as "- [ ]" for as long as you were writing in it, so the
        // line you were working on was the one line that did not look like
        // the document — the single most obviously-different thing about
        // this editor next to Obsidian (Jim). What Obsidian actually
        // reveals is the MARKER THE CARET IS IN: put the caret inside "- [ ]"
        // and you get the characters to edit; put it in the text after it and
        // the checkbox stays a checkbox.
        //
        // So a touched line still renders its marker unless the caret is
        // within the marker itself. Everything else about the line — inline
        // bold, code, italics — still reveals whenever the line is touched,
        // which is what makes those editable at all.
        val revealed = touched && revealRange != null &&
            markerEndOf(line)?.let { markerEnd ->
                // The caret (or the selection) must actually REACH INTO the
                // marker. revealRange spans the caret's whole line, so the
                // test is an overlap with [lineStart, lineStart+markerEnd) —
                // not "does the range start at or before the marker's end",
                // which every caret on the line satisfies.
                caretRange != null && caretRange.first <= lineStart + markerEnd &&
                    caretRange.last >= lineStart
            } ?: true

        // THE ARROW. Inserted text, owned by no source character, so it sits
        // at the very start of the line and the mapping treats it as part of
        // the line's own opening run. Only foldable lines get one; a fold
        // that hides nothing would be a control that does nothing.
        foldableAt[index]?.let { key ->
            val folded = index in foldedAt
            val at = b.sb.length
            b.replace(lineStart, lineStart, if (folded) "\u25B8 " else "\u25BE ")
            b.style(SpanStyle(color = if (key == hoveredFoldKey) accent else subtle), at, b.sb.length)
            b.folds += FoldHit(
                at, b.sb.length, key, folded,
                origLineStart = lineStart,
                origProseStart = lineStart + (markerEndOf(line) ?: 0),
            )
        }
        if (revealed) {
            val base = b.sb.length
            b.emit(lineStart, lineEnd)
            highlightSourceLine(line, base, accent, onSurface, codeBackground) { s, from, to ->
                b.style(s, from, to)
            }
        } else {
            renderPrettyLine(
                b, line, lineStart, lineEnd, accent, onSurface, codeBackground, subtle,
                // Caret on this line but outside its marker: keep the marker
                // rendered, but leave the inline syntax alone so ** and `
                // can still be typed and edited where the caret actually is.
                rawInline = touched,
            )
        }

        if (index < lines.lastIndex) {
            // The newline itself — or, beside a hanging line, the zero-width
            // stand-in that lets the paragraph break carry the line break.
            val nv = nextVisible[index]
            if (hangs[index] || (nv >= 0 && hangs[nv])) b.replace(lineEnd, lineEnd + 1, "\u200B")
            else b.emit(lineEnd, lineEnd + 1)
        }
        if (hangs[index]) {
            val indentLen = line.indexOfFirst { it != ' ' }.coerceAtLeast(0)
            b.paras += LiveRenderBuilder.Para(
                paraStart, b.sb.length, lineStart + (markerEndOf(line) ?: indentLen),
            )
        }
        lineStart = lineEnd + 1
    }

    val mapping = OpsOffsetMapping(b.ops, source.length, b.sb.length)
    val annotated = buildAnnotatedString {
        append(b.sb.toString())
        b.styles.forEach { addStyle(it.style, it.start, it.end) }
    }
    val withParas = if (prefixWidthSp == null || b.paras.isEmpty()) annotated else buildAnnotatedString {
        append(annotated)
        // THE PREFIX OF EACH PARAGRAPH, built from the styles that start in
        // it. annotated.subSequence() walked EVERY style of the document
        // for EVERY paragraph — paragraphs × styles, which on a 2,300-line
        // outline was tens of millions of comparisons per keystroke.
        val sorted = b.styles.sortedBy { it.start }
        val starts = IntArray(sorted.size) { sorted[it].start }
        fun firstAtOrAfter(x: Int): Int {
            var lo = 0; var hi = starts.size
            while (lo < hi) { val mid = (lo + hi) ushr 1; if (starts[mid] < x) lo = mid + 1 else hi = mid }
            return lo
        }
        for (p in b.paras) {
            if (p.end <= p.start) continue
            val proseT = mapping.originalToTransformed(p.origProseStart).coerceIn(p.start, p.end)
            val rest = if (proseT > p.start) {
                val prefix = buildAnnotatedString {
                    append(b.sb, p.start, proseT)
                    var i = firstAtOrAfter(p.start)
                    while (i < sorted.size && starts[i] < proseT) {
                        val st = sorted[i++]
                        val from = st.start - p.start
                        val to = minOf(st.end, proseT) - p.start
                        if (to > from) addStyle(st.style, from, to)
                    }
                }
                prefixWidthSp(prefix)
            } else 0f
            addStyle(ParagraphStyle(textIndent = TextIndent(0.sp, rest.sp)), p.start, p.end)
        }
    }
    return RenderedMarkdown(
        text       = withParas,
        mapping    = mapping,
        checkboxes = b.checkboxes,
        links      = b.links,
        folds      = b.folds,
    )
}

private fun renderPrettyLine(
    b: LiveRenderBuilder,
    line: String,
    lineStart: Int,
    lineEnd: Int,
    accent: Color,
    onSurface: Color,
    codeBackground: Color,
    subtle: Color,
    /** Caret is on this line (outside its marker): show inline syntax raw so
     *  ** and ` remain typeable, while the line marker still renders. */
    rawInline: Boolean = false,
) {
    fun inline(from: Int, to: Int) {
        if (rawInline) {
            val base = b.sb.length
            b.emit(from, to)
            // Same highlighting the fully-revealed line gets, applied to the
            // inline spans only — delimiters visible, styling still on.
            highlightInlineSource(b.source.substring(from, to), base, onSurface, codeBackground) { st, f, t ->
                b.style(st, f, t)
            }
        } else {
            b.emitLinked(from, to, codeBackground, accent)
        }
    }
    val headingPrefix = when {
        line.startsWith("# ")   -> 2
        line.startsWith("## ")  -> 3
        line.startsWith("### ") -> 4
        else                    -> 0
    }
    val first = firstMark(line)
    val task = if (headingPrefix == 0 && mayBeList(first) && line.indexOf('[') >= 0) {
        TASK_LINE.matchEntire(line)
    } else null

    when {
        headingPrefix > 0 -> {
            b.replace(lineStart, lineStart + headingPrefix, "")
            val base = b.sb.length
            inline(lineStart + headingPrefix, lineEnd)
            val (size, weight) = when (headingPrefix) {
                2    -> 26.sp to FontWeight.Bold
                3    -> 21.sp to FontWeight.Bold
                else -> 17.sp to FontWeight.SemiBold
            }
            b.style(SpanStyle(fontSize = size, fontWeight = weight), base, b.sb.length)
        }

        task != null -> {
            val indentLen = task.groupValues[1].length
            b.emit(lineStart, lineStart + indentLen)
            val bracketEnd = line.indexOf(']') + 1
            val contentStart = bracketEnd + if (line.getOrNull(bracketEnd) == ' ') 1 else 0
            val checked = task.isTaskChecked()
            val glyphStart = b.sb.length
            b.replace(lineStart + indentLen, lineStart + contentStart, if (checked) "☑ " else "☐ ")
            b.style(SpanStyle(color = accent, fontSize = 19.sp), glyphStart, glyphStart + 1)
            b.checkboxes += CheckboxHit(glyphStart, b.sb.length, lineStart, line)
            val contentBase = b.sb.length
            inline(lineStart + contentStart, lineEnd)
            if (checked) b.style(
                SpanStyle(color = onSurface.copy(alpha = 0.45f), textDecoration = TextDecoration.LineThrough),
                contentBase, b.sb.length,
            )
        }

        mayBeList(first) && BULLET_LINE.matches(line) -> {
            val indentLen = line.indexOfFirst { it != ' ' }.coerceAtLeast(0)
            b.emit(lineStart, lineStart + indentLen)
            val bulletStart = b.sb.length
            // "•" + EN SPACE: two chars replacing the two chars of "- ", so
            // bullet lines map offsets ONE-TO-ONE. The old "•  " (three
            // chars) shifted every offset on the line by +1, and shift+up
            // selection walking the transformed text stalled against the
            // non-round-tripping mapping — the "stops a few characters into
            // a bullet line" bug. The en space keeps the old visual gap.
            b.replace(lineStart + indentLen, lineStart + indentLen + 2, "• ")
            b.style(SpanStyle(color = accent, fontWeight = FontWeight.Bold), bulletStart, bulletStart + 1)
            inline(lineStart + indentLen + 2, lineEnd)
        }

        first.isDigit() && NUMBERED_LINE.matches(line) -> {
            val m = NUMBERED_LINE.matchEntire(line)!!
            val numEnd = lineStart + m.groupValues[1].length + m.groupValues[2].length + 1
            val base = b.sb.length
            b.emit(lineStart, numEnd)
            b.style(SpanStyle(color = accent), base, b.sb.length)
            inline(numEnd, lineEnd)
        }

        first == '>' && QUOTE_LINE.matches(line) -> {
            val m = QUOTE_LINE.matchEntire(line)!!
            val contentStart = lineStart + (line.length - m.groupValues[1].length)
            val barStart = b.sb.length
            b.replace(lineStart, contentStart, "▍ ")
            b.style(SpanStyle(color = accent), barStart, barStart + 1)
            val base = b.sb.length
            inline(contentStart, lineEnd)
            b.style(SpanStyle(color = onSurface.copy(alpha = 0.65f), fontStyle = FontStyle.Italic), base, b.sb.length)
        }

        (first == '-' || first == '_' || first == '*') && HR_LINE.matches(line) -> {
            val base = b.sb.length
            b.emit(lineStart, lineEnd)
            b.style(SpanStyle(color = subtle), base, b.sb.length)
        }

        else -> inline(lineStart, lineEnd)
    }
}

/**
 * Maps between original and transformed offsets across the builder's edit list.
 * Offsets inside a replaced region clamp into that region — monotonic in both
 * directions, total over [0, length], as CoreTextField requires.
 */
private class OpsOffsetMapping(
    private val ops: List<LiveRenderBuilder.Op>,
    private val origLen: Int,
    private val transLen: Int,
) : OffsetMapping {

    // BINARY SEARCH, NOT A WALK. The render asks this once per paragraph
    // (the hanging indent's prose start) and once per caret move, and the
    // walk made each ask O(ops) — a note of bullets paid O(lines²) on every
    // keystroke. The ops are in order on both axes; the running delta up
    // to each op is summed once here.
    private val origStarts = IntArray(ops.size) { ops[it].origStart }
    private val transStarts = IntArray(ops.size) { ops[it].transStart }
    /** Sum of (newLen − origLen) over ops[0..i], i.e. the shift AFTER op i. */
    private val deltaAfter = IntArray(ops.size).also { d ->
        var acc = 0
        for (i in ops.indices) { acc += ops[i].newLen - ops[i].origLen; d[i] = acc }
    }

    /** Index of the last op whose [starts] value is ≤ [x], or −1. */
    private fun lastAtOrBefore(starts: IntArray, x: Int): Int {
        var lo = 0; var hi = starts.size - 1; var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (starts[mid] <= x) { ans = mid; lo = mid + 1 } else hi = mid - 1
        }
        return ans
    }

    override fun originalToTransformed(offset: Int): Int {
        val o = offset.coerceIn(0, origLen)
        val i = lastAtOrBefore(origStarts, o)
        if (i < 0) return o.coerceIn(0, transLen)
        val op = ops[i]
        if (o < op.origStart + op.origLen) {
            return (op.transStart + (o - op.origStart).coerceAtMost(op.newLen)).coerceIn(0, transLen)
        }
        return (o + deltaAfter[i]).coerceIn(0, transLen)
    }

    override fun transformedToOriginal(offset: Int): Int {
        val t = offset.coerceIn(0, transLen)
        val i = lastAtOrBefore(transStarts, t)
        if (i < 0) return t.coerceIn(0, origLen)
        val op = ops[i]
        if (t < op.transStart + op.newLen) {
            return (op.origStart + (t - op.transStart).coerceAtMost(op.origLen)).coerceIn(0, origLen)
        }
        return (t - deltaAfter[i]).coerceIn(0, origLen)
    }
}

// ── Source-mode highlighting ──────────────────────────────────────────────────

fun highlightMarkdown(
    text: String,
    accent: Color,
    onSurface: Color,
    codeBackground: Color,
): AnnotatedString = buildAnnotatedString {
    append(text)
    var start = 0
    for (line in text.split("\n")) {
        highlightSourceLine(line, start, accent, onSurface, codeBackground) { s, from, to ->
            if (to > from) addStyle(s, from, to)
        }
        start += line.length + 1
    }
}

/** Styles one raw source line (offsets relative to [base]) without altering text. */
private fun highlightSourceLine(
    line: String,
    base: Int,
    accent: Color,
    onSurface: Color,
    codeBackground: Color,
    add: (SpanStyle, Int, Int) -> Unit,
) {
    val marker = onSurface.copy(alpha = 0.35f)
    val end = base + line.length
    val headingPrefix = when {
        line.startsWith("# ")   -> 2
        line.startsWith("## ")  -> 3
        line.startsWith("### ") -> 4
        else                    -> 0
    }
    if (headingPrefix > 0) {
        val (size, weight) = when (headingPrefix) {
            2    -> 26.sp to FontWeight.Bold
            3    -> 21.sp to FontWeight.Bold
            else -> 17.sp to FontWeight.SemiBold
        }
        add(SpanStyle(fontSize = size, fontWeight = weight), base, end)
        add(SpanStyle(color = marker), base, base + headingPrefix)
        return
    }
    val task = TASK_LINE.matchEntire(line)
    when {
        task != null -> {
            val boxEnd = base + line.indexOf(']') + 1
            add(SpanStyle(color = accent, fontWeight = FontWeight.Medium), base, boxEnd)
            if (task.isTaskChecked()) add(
                SpanStyle(color = onSurface.copy(alpha = 0.45f), textDecoration = TextDecoration.LineThrough),
                boxEnd, end,
            )
        }
        BULLET_LINE.matches(line) -> {
            val i = line.indexOfFirst { it != ' ' }.coerceAtLeast(0)
            add(SpanStyle(color = accent, fontWeight = FontWeight.Bold), base + i, base + i + 1)
        }
        NUMBERED_LINE.matches(line) -> {
            add(SpanStyle(color = accent), base, base + line.indexOf('.') + 1)
        }
        QUOTE_LINE.matches(line) -> {
            add(SpanStyle(color = onSurface.copy(alpha = 0.65f), fontStyle = FontStyle.Italic), base, end)
        }
        HR_LINE.matches(line) -> add(SpanStyle(color = marker), base, end)
    }
    highlightInlineSource(line, base, onSurface, codeBackground, add)
}

/**
 * Styles the inline spans of a raw line WITHOUT hiding their delimiters —
 * the ** and ` stay visible and greyed. Shared by source mode and by the
 * caret's own line in live preview, where the delimiters must remain
 * typeable even though the line's bullet or checkbox still renders.
 */
private fun highlightInlineSource(
    line: String,
    base: Int,
    onSurface: Color,
    codeBackground: Color,
    add: (SpanStyle, Int, Int) -> Unit,
) {
    val marker = onSurface.copy(alpha = 0.35f)
    for (m in INLINE_FMT.findAll(line)) {
        val s = base + m.range.first
        val e = base + m.range.last + 1
        when {
            m.groupValues[1].isNotEmpty() -> {
                add(SpanStyle(fontWeight = FontWeight.Bold), s, e)
                add(SpanStyle(color = marker), s, s + 2)
                add(SpanStyle(color = marker), e - 2, e)
            }
            m.groupValues[2].isNotEmpty() -> add(
                SpanStyle(fontFamily = FontFamily.Monospace, background = codeBackground), s, e,
            )
            else -> {
                add(SpanStyle(fontStyle = FontStyle.Italic), s, e)
                add(SpanStyle(color = marker), s, s + 1)
                add(SpanStyle(color = marker), e - 1, e)
            }
        }
    }
}

/**
 * Inline spans with delimiters hidden and NO colour spans — for previews whose
 * container picks the text colour (e.g. home panels with contrast-computed
 * content colours).
 */
fun renderInlineSpans(text: String): AnnotatedString = buildAnnotatedString {
    var lastEnd = 0
    for (m in INLINE_FMT.findAll(text)) {
        if (m.range.first > lastEnd) append(text.substring(lastEnd, m.range.first))
        when {
            m.groupValues[1].isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                append(m.groupValues[1])
            }
            m.groupValues[2].isNotEmpty() -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) {
                append(m.groupValues[2])
            }
            else -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                append(m.groupValues[3])
            }
        }
        lastEnd = m.range.last + 1
    }
    if (lastEnd < text.length) append(text.substring(lastEnd))
}

// ── Toolbar text operations ───────────────────────────────────────────────────

/** Marks the cursor's line as a to-do, or strips an existing task marker. */
fun toggleTaskPrefix(value: TextFieldValue): TextFieldValue {
    val (lineStart, line) = currentLineOf(value)
    val task = TASK_LINE.matchEntire(line)
    val replacement = when {
        task != null -> task.groupValues[1] + task.groupValues[3]
        else -> {
            val bullet = BULLET_LINE.matchEntire(line)
            if (bullet != null) "${bullet.groupValues[1]}- [ ] ${bullet.groupValues[2]}"
            else {
                val indent = line.takeWhile { it == ' ' }
                "$indent- [ ] ${line.drop(indent.length)}"
            }
        }
    }
    return replaceLine(value, lineStart, line, replacement)
}

/** Marks the cursor's line as a bullet, or strips an existing bullet/task marker. */
fun toggleBulletPrefix(value: TextFieldValue): TextFieldValue {
    val (lineStart, line) = currentLineOf(value)
    val task   = TASK_LINE.matchEntire(line)
    val bullet = if (task == null) BULLET_LINE.matchEntire(line) else null
    val replacement = when {
        task != null   -> "${task.groupValues[1]}- ${task.groupValues[3]}"
        bullet != null -> bullet.groupValues[1] + bullet.groupValues[2]
        else -> {
            val indent = line.takeWhile { it == ' ' }
            "$indent- ${line.drop(indent.length)}"
        }
    }
    return replaceLine(value, lineStart, line, replacement)
}

/**
 * Cycles the cursor's line: plain → # heading → ### subheading → plain.
 * "## " is deliberately skipped — that prefix is the page separator in the
 * stored document (see [parsePages]); an existing "## " line is nudged to "### ".
 */
fun cycleHeadingPrefix(value: TextFieldValue): TextFieldValue {
    val (lineStart, line) = currentLineOf(value)
    val replacement = when {
        line.startsWith("# ")   -> "### " + line.removePrefix("# ")
        line.startsWith("### ") -> line.removePrefix("### ")
        line.startsWith("## ")  -> "### " + line.removePrefix("## ")
        else                    -> "# $line"
    }
    return replaceLine(value, lineStart, line, replacement)
}

/**
 * Toggle-style inline wrap (e.g. "**") — organic for people who don't know
 * markdown: the same button opens AND closes the formatting.
 *  - no selection, nothing typed yet ("**|**") → remove the pair (undo)
 *  - no selection, cursor before the closing delimiter ("**abc|**") → hop past it (finish)
 *  - no selection otherwise → insert a pair, cursor inside
 *  - selection exactly wrapped → unwrap it
 *  - selection otherwise → wrap it
 */
fun wrapSelection(value: TextFieldValue, wrap: String): TextFieldValue {
    val text = value.text
    val min = value.selection.min
    val max = value.selection.max
    val w = wrap.length

    if (min == max) {
        val pairBefore = min >= w && text.regionMatches(min - w, wrap, 0, w)
        val pairAfter  = min + w <= text.length && text.regionMatches(min, wrap, 0, w)
        return when {
            pairBefore && pairAfter -> TextFieldValue(
                text.removeRange(min - w, min + w),
                TextRange(min - w),
            )
            pairAfter -> TextFieldValue(text, TextRange(min + w))
            else -> TextFieldValue(
                text.substring(0, min) + wrap + wrap + text.substring(min),
                TextRange(min + w),
            )
        }
    }

    val selectionWrapped = min >= w && text.regionMatches(min - w, wrap, 0, w) &&
        max + w <= text.length && text.regionMatches(max, wrap, 0, w)
    return if (selectionWrapped) {
        TextFieldValue(
            text.removeRange(max, max + w).removeRange(min - w, min),
            TextRange(min - w, max - w),
        )
    } else {
        TextFieldValue(
            text.substring(0, min) + wrap + text.substring(min, max) + wrap + text.substring(max),
            TextRange(max + 2 * w),
        )
    }
}

/**
 * EMPTIED ON PURPOSE: one edit took the field from wholly selected text to nothing — a select-all (Ctrl+A, the
 * menu's Select all) followed by Delete, Backspace or Cut. The note editors (phone and desktop) let an automatic
 * save write that emptying like any edit (Jim, 2026-11-29: "if its clearly selected all deleted intentionally then
 * can"); every other way of reaching empty — a run of Backspace (its caret is collapsed), a restore, a reload, sync,
 * a crash — keeps the never-blank rule. Call with the field's value before the edit and after it.
 */
fun emptiedAllAtOnce(before: TextFieldValue, after: TextFieldValue): Boolean =
    after.text.isEmpty() && before.text.isNotEmpty() &&
        before.selection.min == 0 && before.selection.max == before.text.length

/**
 * List continuation on Enter: a newline typed on a task/bullet/numbered line
 * carries the marker onto the new line; Enter on an EMPTY marker line clears
 * the marker instead (ends the list) — the behaviour every notes app trains
 * your thumbs to expect. Call from onValueChange with the previous and new
 * field values; returns [new] untouched when the change wasn't a single Enter.
 */
fun autoContinueList(old: TextFieldValue, new: TextFieldValue): TextFieldValue {
    if (!new.selection.collapsed) return new
    val pos = new.selection.start - 1
    if (pos < 0 || pos >= new.text.length || new.text[pos] != '\n') return new
    // Exactly one newline was added…
    if (new.text.count { it == '\n' } != old.text.count { it == '\n' } + 1) return new
    // …at (roughly) the caret. The IME may autocorrect the final word in the
    // SAME update that commits the Enter, so the text BEFORE the newline can
    // differ from [old] — but everything after the caret must be untouched and
    // the newline must sit near the old caret (rules out multi-line pastes).
    val oldCursor = old.selection.start.coerceIn(0, old.text.length)
    if (new.text.substring(new.selection.start) != old.text.substring(oldCursor)) return new
    if (kotlin.math.abs(pos - oldCursor) > 24) return new

    val lineStart = if (pos == 0) 0 else new.text.lastIndexOf('\n', pos - 1) + 1
    val prevLine = new.text.substring(lineStart, pos)
    val task     = TASK_LINE.matchEntire(prevLine)
    val bullet   = if (task == null) BULLET_LINE.matchEntire(prevLine) else null
    val numbered = if (task == null && bullet == null) NUMBERED_LINE.matchEntire(prevLine) else null

    fun continueWith(markerText: String): TextFieldValue {
        val t = StringBuilder(new.text).insert(pos + 1, markerText).toString()
        return TextFieldValue(t, TextRange(pos + 1 + markerText.length))
    }
    // Enter on an empty marker line: remove the marker and the fresh newline.
    fun endList(): TextFieldValue =
        TextFieldValue(new.text.removeRange(lineStart, pos + 1), TextRange(lineStart))

    return when {
        task != null ->
            if (task.groupValues[3].isBlank()) endList()
            else continueWith("${task.groupValues[1]}- [ ] ")
        bullet != null ->
            if (bullet.groupValues[2].isBlank()) endList()
            else continueWith("${bullet.groupValues[1]}- ")
        numbered != null ->
            if (numbered.groupValues[3].isBlank()) endList()
            else continueWith("${numbered.groupValues[1]}${(numbered.groupValues[2].toIntOrNull() ?: 0) + 1}. ")
        else -> new
    }
}

private fun currentLineOf(value: TextFieldValue): Pair<Int, String> {
    val cursor = value.selection.start.coerceIn(0, value.text.length)
    val lineStart = if (cursor == 0) 0 else value.text.lastIndexOf('\n', cursor - 1) + 1
    val lineEnd = value.text.indexOf('\n', cursor).let { if (it == -1) value.text.length else it }
    return lineStart to value.text.substring(lineStart, lineEnd)
}

private fun replaceLine(
    value: TextFieldValue,
    lineStart: Int,
    line: String,
    replacement: String,
): TextFieldValue {
    val newText = value.text.replaceRange(lineStart, lineStart + line.length, replacement)
    val cursor = (value.selection.max + (replacement.length - line.length))
        .coerceIn(lineStart, lineStart + replacement.length)
    return TextFieldValue(newText, TextRange(cursor))
}

// ── Document rows: the editor AND the home panel render the WHOLE document
// in order — tasks, headings, notes between them — so a list has structure.
//
// These moved here from TodoEditorScreen when the home surface became
// shared: the panel and the editor had always been two readers of one
// document model, and the model belongs with the rest of the markdown
// parsing rather than inside one of its readers.
sealed interface TodoDocRow { val lineIndex: Int }
data class TodoTaskRow(override val lineIndex: Int, val checked: Boolean, val label: String) : TodoDocRow
data class TodoHeadingRow(override val lineIndex: Int, val level: Int, val text: String) : TodoDocRow
data class TodoTextRow(override val lineIndex: Int, val text: String) : TodoDocRow

fun parseTodoRows(lines: List<String>): List<TodoDocRow> = lines.mapIndexedNotNull { i, line ->
    val m = TASK_LINE.matchEntire(line)
    when {
        m != null      -> TodoTaskRow(i, m.isTaskChecked(), m.groupValues[3])
        line.isBlank() -> null
        line.startsWith("#") -> TodoHeadingRow(
            i,
            line.takeWhile { it == '#' }.length.coerceAtMost(3),
            line.dropWhile { it == '#' }.trim(),
        )
        else -> TodoTextRow(i, line)
    }
}
