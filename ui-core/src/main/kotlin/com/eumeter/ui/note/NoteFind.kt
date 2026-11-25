package com.eumeter.ui.note

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import com.eumeter.ui.files.FindBar
import com.eumeter.ui.files.FindState
import com.eumeter.ui.files.TextFind
import java.text.Normalizer
import java.util.Locale

/** One match, in the ORIGINAL text's own offsets (end exclusive). */
data class TextMatch(val start: Int, val end: Int) {
    /** The caret, on the match and not over it: the next key typed must never replace the word found. */
    fun caretIn(text: String): TextRange = TextRange(start.coerceIn(0, text.length))
}

/**
 * FIND IN A NOTE, the pure part (Jim, 2026-11-24: "ctrl f in eumeter
 * desktop, find in page in standing notes in mobile"). Case and accents
 * don't count ("cafe" finds "Café", "strasse" finds "Straße"), and every
 * match is given as the exact range of the text as it stands: the text is
 * only ever read here.
 *
 * Folding changes lengths (ß → ss, é as two characters → one), so each
 * folded character remembers which original characters it came from, and a
 * match may begin and end only where an original character does.
 */
object NoteFind {

    /** Combining accents. Not the Japanese voicing marks (か is not が) nor
     *  the vowel signs of other scripts, which spell a different word. */
    private fun isAccent(cp: Int): Boolean =
        cp in 0x0300..0x036F || cp in 0x1AB0..0x1AFF || cp in 0x1DC0..0x1DFF ||
            cp in 0x20D0..0x20FF || cp in 0xFE20..0xFE2F

    /** Characters that show as nothing: a match reads straight past them. */
    private fun isInvisible(cp: Int): Boolean = cp == 0x00AD || cp == 0x200B || cp == 0x2060 || cp == 0xFEFF

    /** [text] as it is compared, and which original characters each folded one came from. */
    class Folded internal constructor(
        internal val text: String,
        private val from: IntArray,
        private val to: IntArray,
        private val original: String,
    ) {
        fun matches(query: String, limit: Int = TextFind.MAX_MATCHES): List<TextMatch> {
            val q = fold(query).text
            if (q.isEmpty() || limit <= 0) return emptyList()
            val out = ArrayList<TextMatch>()
            var i = text.indexOf(q)
            while (i >= 0 && out.size < limit) {
                val last = i + q.length - 1
                // half of a ß, or the first jamo of a syllable, is not a match
                val whole = (i == 0 || from[i - 1] != from[i]) && (last == text.lastIndex || from[last + 1] != from[last])
                if (whole) {
                    out += TextMatch(from[i], withAccents(to[last]))
                    i = text.indexOf(q, last + 1)
                } else i = text.indexOf(q, i + 1)
            }
            return out
        }

        /** An accent typed as its own character belongs to the letter before it. */
        private fun withAccents(end: Int): Int {
            var e = end
            while (e < original.length) {
                val cp = original.codePointAt(e)
                if (!isAccent(cp)) break
                e += Character.charCount(cp)
            }
            return e
        }
    }

    fun fold(text: String): Folded {
        val sb = StringBuilder(text.length)
        var from = IntArray(text.length + 16)
        var to = IntArray(text.length + 16)
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val end = i + Character.charCount(cp)
            val before = sb.length
            foldInto(sb, cp)
            if (sb.length > from.size) {
                val n = maxOf(sb.length, from.size * 2)
                from = from.copyOf(n); to = to.copyOf(n)
            }
            for (k in before until sb.length) { from[k] = i; to[k] = end }
            i = end
        }
        return Folded(sb.toString(), from, to, text)
    }

    private fun foldInto(sb: StringBuilder, cp: Int) {
        if (cp < 0x80) { sb.append(if (cp in 'A'.code..'Z'.code) (cp + 32).toChar() else cp.toChar()); return }
        when {
            isAccent(cp) || isInvisible(cp) -> return
            cp == 0x00A0 || cp == 0x202F || cp == 0x2007 -> { sb.append(' '); return }
            cp == 0x2018 || cp == 0x2019 -> { sb.append('\''); return }
            cp == 0x201C || cp == 0x201D -> { sb.append('"'); return }
        }
        val parts = Normalizer.normalize(String(Character.toChars(cp)), Normalizer.Form.NFD)
        var j = 0
        while (j < parts.length) {
            val p = parts.codePointAt(j)
            j += Character.charCount(p)
            if (isAccent(p)) continue
            // UP, THEN DOWN: ß → SS → ss, and σ and ς meet in Σ.
            val low = String(Character.toChars(p)).uppercase(Locale.ROOT).lowercase(Locale.ROOT)
            for (c in low) if (!isAccent(c.code)) sb.append(c)
        }
    }

    /** Every match of [query] in [text], left to right, never overlapping. */
    fun matches(text: String, query: String, limit: Int = TextFind.MAX_MATCHES): List<TextMatch> =
        if (query.isEmpty()) emptyList() else fold(text).matches(query, limit)

    /** The match to land on from [at]: the first that starts there or after, else the first of all; -1 for none. */
    fun nearest(matches: List<TextMatch>, at: Int): Int =
        if (matches.isEmpty()) -1 else matches.indexOfFirst { it.start >= at }.coerceAtLeast(0)
}

/** At most this many matches either side of the current one are painted; the count still counts them all. */
private const val PAINTED = 500

/**
 * MATCHES SHOWN, NOTHING CHANGED: whatever [inner] renders (live markdown,
 * source), with a ground behind each match. Same characters, same offset
 * mapping, so the caret and the U+200B newline stand-ins are untouched.
 */
class FindHighlight(
    private val inner: VisualTransformation,
    private val matches: List<TextMatch>,
    private val current: Int,
    private val bg: Color,
    private val currentBg: Color,
    /** The rendered links: their hidden source maps to no exact place, so the whole label is lit. */
    private val links: () -> List<LinkHit> = { emptyList() },
) : VisualTransformation {
    private var lastText: String? = null
    private var lastOut: TransformedText? = null

    override fun filter(text: AnnotatedString): TransformedText {
        lastOut?.let { if (text.text == lastText) return it }
        val t = inner.filter(text)
        val out = t.text
        val b = AnnotatedString.Builder(out)
        val shownLinks = links()
        for (i in (current - PAINTED).coerceAtLeast(0)..(current + PAINTED).coerceAtMost(matches.lastIndex)) {
            val m = matches[i]
            if (m.end > text.length) continue
            var s = t.offsetMapping.originalToTransformed(m.start).coerceIn(0, out.length)
            var e = t.offsetMapping.originalToTransformed(m.end).coerceIn(s, out.length)
            if (out.text.substring(s, e) != text.text.substring(m.start, m.end)) {
                shownLinks.firstOrNull { s < it.transEnd && e >= it.transStart }?.let {
                    s = it.transStart.coerceIn(0, out.length)
                    e = it.transEnd.coerceIn(s, out.length)
                }
            }
            if (e > s) b.addStyle(SpanStyle(background = if (i == current) currentBg else bg), s, e)
        }
        return TransformedText(b.toAnnotatedString(), t.offsetMapping).also { lastText = text.text; lastOut = it }
    }
}

/** A find going on over one text: the bar's state, the matches, and where to look. */
@Stable
class NoteFindSession {
    val bar = FindState()
    var matches by mutableStateOf(emptyList<TextMatch>())
        internal set
    /** Bumped each time the find moves to a match, so a host can bring it into view even when the caret is already there. */
    var jumps by mutableIntStateOf(0)
        internal set
    /** Bumped to send the keyboard to the bar's field again. */
    var focusAsks by mutableIntStateOf(0)
        private set
    /** Where the caret stood when the find was opened: typing searches on from there. */
    internal var anchor = 0

    val isOpen: Boolean get() = bar.open
    val current: TextMatch? get() = if (bar.open) matches.getOrNull(bar.current) else null

    /** Open (or go back to) the bar. A short selection becomes what is looked for. */
    fun open(field: TextFieldValue) {
        val picked = if (field.selection.collapsed) "" else field.text.substring(field.selection.min, field.selection.max)
        if (!bar.open) { anchor = field.selection.min; bar.current = 0; bar.open = true }
        if (picked.isNotBlank() && picked.length <= 80 && '\n' !in picked) { anchor = field.selection.min; bar.query = picked }
        focusAsks++
    }

    fun step(forward: Boolean) {
        if (matches.isEmpty()) return
        bar.current = TextFind.step(bar.current, matches.size, forward)
        jumps++
    }

    fun close() { bar.close(); matches = emptyList() }
}

/**
 * The find over [text]. [onGo] is told each match the find moves to, and puts
 * the caret there (never the text: opening, typing a query, stepping and
 * closing change nothing that could be saved).
 */
@Composable
fun rememberNoteFind(key: Any?, text: String, onGo: suspend (TextMatch) -> Unit): NoteFindSession {
    val find = remember(key) { NoteFindSession() }
    val go by rememberUpdatedState(onGo)
    val folded = remember(if (find.isOpen) text else null) { if (find.isOpen) NoteFind.fold(text) else null }
    val found = remember(folded, find.bar.query) {
        if (find.bar.query.isEmpty()) emptyList() else folded?.matches(find.bar.query).orEmpty()
    }
    // A NEW QUERY goes to the nearest match on from where the find began.
    LaunchedEffect(find, find.isOpen, find.bar.query) {
        find.matches = found
        if (!find.isOpen) return@LaunchedEffect
        find.bar.current = NoteFind.nearest(found, find.anchor).coerceAtLeast(0)
        if (found.isNotEmpty()) find.jumps++
    }
    // THE TEXT CHANGED under an open find (typing, a synced version): the
    // same place is kept, and nothing moves.
    LaunchedEffect(find, found) {
        if (find.matches !== found) {
            val at = find.matches.getOrNull(find.bar.current)?.start ?: find.anchor
            find.matches = found
            find.bar.current = NoteFind.nearest(found, at).coerceAtLeast(0)
        }
    }
    LaunchedEffect(find, find.jumps) {
        if (find.jumps > 0) find.current?.let { find.anchor = it.start; go(it) }
    }
    return find
}

/** [inner] with the find's matches lit, while there are any. */
@Composable
fun rememberFindHighlight(find: NoteFindSession, inner: VisualTransformation, links: () -> List<LinkHit> = { emptyList() }): VisualTransformation {
    val accent = MaterialTheme.colorScheme.primary
    return remember(inner, find.isOpen, find.matches, find.bar.current, accent) {
        if (!find.isOpen || find.matches.isEmpty()) inner
        else FindHighlight(inner, find.matches, find.bar.current, accent.copy(alpha = 0.22f), accent.copy(alpha = 0.55f), links)
    }
}

/** A plain line of shown text with the matches of [query] lit ([current]: the one the find stands on). */
@Composable
fun findLit(text: String, matches: List<TextMatch>, current: TextMatch?): AnnotatedString {
    val accent = MaterialTheme.colorScheme.primary
    return remember(text, matches, current, accent) {
        if (matches.isEmpty()) AnnotatedString(text)
        else AnnotatedString.Builder(text).apply {
            for (m in matches) if (m.end <= text.length)
                addStyle(SpanStyle(background = accent.copy(alpha = if (m == current) 0.55f else 0.22f)), m.start, m.end)
        }.toAnnotatedString()
    }
}

/** The family's find bar (the files' own) on a [NoteFindSession]. Draws nothing while closed. */
@Composable
fun NoteFindBar(find: NoteFindSession, onClose: () -> Unit, modifier: Modifier = Modifier) {
    if (!find.isOpen) return
    FindBar(
        find.bar, find.matches.size, modifier,
        onStep = { find.jumps++ },
        onClose = { find.close(); onClose() },
        focusAsks = find.focusAsks,
    )
}


/** A note that is only READ while the find is up: its text with the matches lit, the current one kept in view. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NoteFindReader(
    text: String,
    find: NoteFindSession,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    color: Color = MaterialTheme.colorScheme.onSurface,
) {
    val view = remember { BringIntoViewRequester() }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        findLit(text, find.matches, find.current), style = style, color = color,
        onTextLayout = { layout = it },
        modifier = modifier.bringIntoViewRequester(view),
    )
    LaunchedEffect(find.jumps) {
        if (find.jumps == 0) return@LaunchedEffect
        withFrameNanos { }
        val at = find.current?.start ?: return@LaunchedEffect
        layout?.takeIf { at < it.layoutInput.text.length }?.let { view.bringIntoView(it.getBoundingBox(at)) }
    }
}

/** Finding in a LIST of shown lines (a to-do note): the lines as one text, and each match back to its line. */
class LinesFind(val lines: List<String>) {
    val text: String = lines.joinToString("\n")
    private val starts = IntArray(lines.size).also { var at = 0; for (i in lines.indices) { it[i] = at; at += lines[i].length + 1 } }

    /** Which line [m] is in (a query never spans two). */
    fun lineOf(m: TextMatch): Int {
        val i = starts.binarySearch(m.start)
        return if (i >= 0) lastOfEqual(i) else (-i - 2).coerceAtLeast(0)
    }
    private fun lastOfEqual(i: Int): Int { var k = i; while (k + 1 < starts.size && starts[k + 1] == starts[i]) k++; return k }

    /** [m] in its own line's offsets. */
    fun inLine(m: TextMatch): TextMatch = starts[lineOf(m)].let { TextMatch(m.start - it, m.end - it) }

    /** The matches in line [i], in that line's offsets. */
    fun matchesIn(i: Int, all: List<TextMatch>): List<TextMatch> {
        val from = starts.getOrNull(i) ?: return emptyList()
        val to = from + lines[i].length
        return all.filter { it.start >= from && it.end <= to }.map { TextMatch(it.start - from, it.end - from) }
    }
}

/** Line [i] of a list being searched, its matches lit. */
@Composable
fun findLitLine(index: LinesFind, i: Int, find: NoteFindSession): AnnotatedString {
    val text = index.lines.getOrElse(i) { "" }
    if (!find.isOpen || find.matches.isEmpty()) return AnnotatedString(text)
    val current = find.current?.takeIf { index.lineOf(it) == i }?.let { index.inLine(it) }
    return findLit(text, remember(index, i, find.matches) { index.matchesIn(i, find.matches) }, current)
}
