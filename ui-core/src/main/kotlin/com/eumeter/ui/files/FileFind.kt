package com.eumeter.ui.files

import com.eumeter.look.*

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified

/** One match of a find: which chunk of the shown text, and where in it (end exclusive). */
data class FindMatch(val chunk: Int, val start: Int, val end: Int)

/**
 * FIND IN A FILE (V2+) — the pure part. Case-insensitive, non-overlapping,
 * capped at [MAX_MATCHES] so a one-letter query on a 2 MB file stays cheap.
 * The query is single-line, so a match never crosses a chunk boundary
 * (chunks are split on newlines).
 */
object TextFind {
    const val MAX_MATCHES = 10_000

    /** Starts of [query] in [text], left to right, at most [limit]. */
    fun starts(text: String, query: String, limit: Int = MAX_MATCHES): List<Int> {
        if (query.isEmpty() || limit <= 0) return emptyList()
        val out = ArrayList<Int>()
        var i = text.indexOf(query, 0, ignoreCase = true)
        while (i >= 0 && out.size < limit) {
            out += i
            i = text.indexOf(query, i + query.length, ignoreCase = true)
        }
        return out
    }

    /** Every match across [chunks], in reading order, at most [limit] in all. */
    fun inChunks(chunks: List<String>, query: String, limit: Int = MAX_MATCHES): List<FindMatch> {
        if (query.isEmpty()) return emptyList()
        val out = ArrayList<FindMatch>()
        for ((c, chunk) in chunks.withIndex()) {
            if (out.size >= limit) break
            for (s in starts(chunk, query, limit - out.size)) out += FindMatch(c, s, s + query.length)
        }
        return out
    }

    /** The next (or previous) match after [current], wrapping round; -1 when there are none. */
    fun step(current: Int, count: Int, forward: Boolean): Int {
        if (count <= 0) return -1
        if (current !in 0 until count) return if (forward) 0 else count - 1
        return ((current + if (forward) 1 else -1) % count + count) % count
    }

    /** "3 of 12", "3 of 10000+", "No matches", or "" before anything is typed. */
    fun label(current: Int, count: Int, query: String, limit: Int = MAX_MATCHES): String = when {
        query.isEmpty() -> ""
        count == 0 -> "No matches"
        else -> "${(current.coerceIn(0, count - 1)) + 1} of $count${if (count >= limit) "+" else ""}"
    }
}

/** [text] with every match given [bg], and the current one [currentBg]. */
internal fun highlightMatches(
    text: AnnotatedString,
    ranges: List<IntRange>,
    current: IntRange?,
    bg: Color,
    currentBg: Color,
): AnnotatedString {
    if (ranges.isEmpty()) return text
    val b = AnnotatedString.Builder(text)
    for (r in ranges) {
        val s = r.first.coerceIn(0, text.length)
        val e = (r.last + 1).coerceIn(s, text.length)
        if (e > s) b.addStyle(SpanStyle(background = if (r == current) currentBg else bg), s, e)
    }
    return b.toAnnotatedString()
}

/** A viewer's text sizes times the host's [FileViewerPrefs.textScale]. */
internal fun TextStyle.scaled(f: Float): TextStyle = if (f == 1f) this else copy(
    fontSize = if (fontSize.isSpecified) fontSize * f else fontSize,
    lineHeight = if (lineHeight.isSpecified) lineHeight * f else lineHeight,
)

/** What a viewer's find bar holds: open or not, the query, which match is current. */
@Stable
class FindState {
    var open by mutableStateOf(false)
    var query by mutableStateOf("")
    var current by mutableIntStateOf(0)
    fun close() { open = false; query = ""; current = 0 }
}

/**
 * The find bar: one quiet line — the field, "3 of 12", previous / next, close.
 * Enter (or the keyboard's search key) goes to the next match, Shift+Enter
 * to the one before; F3 and Shift+F3 the same; Escape closes it.
 */
@Composable
fun FindBar(
    state: FindState,
    count: Int,
    modifier: Modifier = Modifier,
    onStep: ((Int) -> Unit)? = null,
    /** Escape and the ✕: a host with a caret to put back does it here. */
    onClose: () -> Unit = { state.close() },
    /** A change sends the keyboard here again, the query picked (Ctrl+F while the bar is up). */
    focusAsks: Int = 0,
) {
    val focus = remember { FocusRequester() }
    // a query already there is picked whole, so typing replaces it
    var field by remember { mutableStateOf(TextFieldValue(state.query, TextRange(0, state.query.length))) }
    if (field.text != state.query) field = TextFieldValue(state.query, TextRange(state.query.length))
    LaunchedEffect(focusAsks) {
        field = field.copy(selection = TextRange(0, field.text.length))
        runCatching { focus.requestFocus() }
    }
    // [onStep]: a host that acts on a step itself (the editor selects the match in its text)
    val next = { if (count > 0) { state.current = TextFind.step(state.current, count, forward = true); onStep?.invoke(state.current) } }
    val prev = { if (count > 0) { state.current = TextFind.step(state.current, count, forward = false); onStep?.invoke(state.current) } }
    Row(
        modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
            ) {
        Box(
            Modifier.weight(1f)
                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
        ) {
            if (state.query.isEmpty()) Text(
                "Find",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            BasicTextField(
                value = field,
                onValueChange = { next ->
                    val line = next.text.replace("\n", "")
                    field = if (line == next.text) next else TextFieldValue(line, TextRange(line.length))
                    if (line != state.query) { state.query = line; state.current = 0 }
                },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { next() }, onDone = { next() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).onPreviewKeyEvent { e ->
                    val back = e.isShiftPressed
                    when (e.key) {
                        Key.Enter, Key.NumPadEnter, Key.F3 -> { if (e.type == KeyEventType.KeyDown) { if (back) prev() else next() }; true }
                        Key.Escape -> { if (e.type == KeyEventType.KeyDown) onClose(); true }
                        else -> false
                    }
                },
            )
        }
        Text(
            TextFind.label(state.current, count, state.query),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        IconButton(onClick = prev, enabled = count > 0) { Icon(EuIcons.Previous, contentDescription = "Previous match") }
        IconButton(onClick = next, enabled = count > 0) { Icon(EuIcons.Next, contentDescription = "Next match") }
        IconButton(onClick = onClose) { Icon(EuIcons.Close, contentDescription = "Close find") }
    }
}
