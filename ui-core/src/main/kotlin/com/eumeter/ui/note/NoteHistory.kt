package com.eumeter.ui.note

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.eumeter.app.domain.sync.TextPieces
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSelectable
import com.eumeter.look.EuTopBar
import com.eumeter.ui.cabinet.FoldSearchField

/** One saved version of a note, as its history lists it. */
data class HistoryVersion(
    /** Its own for as long as the history is open (the row's id). */
    val key: String,
    /** When, as the screen writes dates. */
    val whenText: String,
    /** "Submitted", a save's note…; blank for a plain edit. */
    val label: String,
    /** The whole note as it stood then. */
    val text: String,
    /** A merge of two versions: it can be reviewed again. */
    val isMerge: Boolean = false,
    /** Written in a session that has ended: changed there, not restored into the note as it is now (T88). */
    val pastSession: Boolean = false,
)

/**
 * A VERSION READ AGAINST THE NOTE NOW, plain so it can be tested. Lines are
 * compared whole; what both share at the start and the end is set aside
 * before the line-by-line comparison, so a long note with a change in the
 * middle costs only its middle, and a middle too big to compare finely is
 * shown as all of one and then all of the other (still true, only coarser).
 */
object VersionDiff {
    enum class Kind {
        /** In both. */
        SAME,
        /** In this version and not in the note now: restoring brings it back. */
        BACK,
        /** In the note now and not in this version: restoring takes it out. */
        GOES,
    }

    data class Run(val kind: Kind, val lines: List<String>)

    /** Above this many line pairs the middle is not compared finely. */
    const val FINE_LIMIT = 2_000_000L

    private fun linesOf(s: String) = if (s.isEmpty()) emptyList() else s.lines()

    fun of(version: String, now: String): List<Run> {
        val a = linesOf(version)
        val b = linesOf(now)
        var head = 0
        while (head < a.size && head < b.size && a[head] == b[head]) head++
        var tail = 0
        while (tail < a.size - head && tail < b.size - head && a[a.size - 1 - tail] == b[b.size - 1 - tail]) tail++
        val midA = a.subList(head, a.size - tail)
        val midB = b.subList(head, b.size - tail)
        val out = ArrayList<Run>()
        fun add(kind: Kind, lines: List<String>) {
            if (lines.isEmpty()) return
            val last = out.lastOrNull()
            if (last != null && last.kind == kind) out[out.lastIndex] = Run(kind, last.lines + lines)
            else out += Run(kind, lines.toList())
        }
        add(Kind.SAME, a.subList(0, head))
        if (midA.size.toLong() * midB.size.toLong() <= FINE_LIMIT) {
            for (p in TextPieces.of(midA.joinToString("\n"), midB.joinToString("\n"))) {
                add(
                    when (p.side) {
                        TextPieces.Side.BOTH -> Kind.SAME
                        TextPieces.Side.MINE -> Kind.BACK
                        TextPieces.Side.THEIRS -> Kind.GOES
                    },
                    p.lines,
                )
            }
        } else {
            add(Kind.BACK, midA)
            add(Kind.GOES, midB)
        }
        add(Kind.SAME, a.subList(a.size - tail, a.size))
        return out
    }

    /** Lines that would come back, lines that would go. */
    fun counts(runs: List<Run>): Pair<Int, Int> =
        runs.filter { it.kind == Kind.BACK }.sumOf { it.lines.size } to runs.filter { it.kind == Kind.GOES }.sumOf { it.lines.size }
}

/**
 * FINDING A VERSION BY WHAT IT SAID, plain so it can be tested. The words of
 * the query are looked for separately (a version must hold every one of
 * them, anywhere), with [NoteFind]'s matcher: case and accents don't count.
 */
object HistoryFind {
    fun words(query: String): List<String> = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }

    /** Every hit of every word, left to right; empty when any word is missing. */
    fun hits(text: String, words: List<String>): List<TextMatch> {
        if (words.isEmpty()) return emptyList()
        val folded = NoteFind.fold(text)
        val all = ArrayList<TextMatch>()
        for (w in words) {
            val m = folded.matches(w)
            if (m.isEmpty()) return emptyList()
            all += m
        }
        all.sortBy { it.start }
        // two words may overlap ("cafe" and "café au"): keep the first of an overlap
        val out = ArrayList<TextMatch>()
        for (m in all) if (out.isEmpty() || m.start >= out.last().end) out += m
        return out
    }

    /**
     * A few words either side of the first hit, on one line: the excerpt, and
     * the hits that fall in it, in the excerpt's own offsets.
     */
    fun snippet(text: String, hits: List<TextMatch>, radius: Int = 48): Pair<String, List<TextMatch>> {
        val first = hits.firstOrNull() ?: return (text.lineSequence().firstOrNull { it.isNotBlank() } ?: "") to emptyList()
        var start = (first.start - radius).coerceAtLeast(0)
        var end = (first.end + radius * 2).coerceAtMost(text.length)
        // whole words at the edges
        if (start > 0) text.indexOf(' ', start).takeIf { it in start until first.start }?.let { start = it + 1 }
        if (end < text.length) text.lastIndexOf(' ', end).takeIf { it > first.end }?.let { end = it }
        val lead = if (start > 0) "…" else ""
        val trail = if (end < text.length) "…" else ""
        // one line: newlines (and the editor's U+200B stand-ins) read as spaces, same length
        val body = text.substring(start, end).map { if (it == '\n' || it == '\r' || it == '​') ' ' else it }.joinToString("")
        val shift = lead.length - start
        val inside = hits.filter { it.start >= start && it.end <= end }.map { TextMatch(it.start + shift, it.end + shift) }
        return (lead + body + trail) to inside
    }
}

/**
 * A NOTE'S HISTORY (tester, 2026-11-27: "you click one and it asks if you
 * want to restore without even seeing what it said"; "should be able to
 * search in history for when a version contained like keywords").
 *
 *  - The LIST: every version, newest first, with its date; the Submits /
 *    All edits choice as before. A FIND field above it keeps the versions
 *    holding every word typed (case and accents don't count) and shows each
 *    with the words lit where they first appear.
 *  - A click OPENS a version — nothing is done by a click. It is shown read
 *    only, AGAINST THE NOTE NOW (what restoring would bring back, green +,
 *    and take out, red −; long runs both share fold away), or as its whole
 *    text; the find's words stay lit.
 *  - RESTORE is a button there, on purpose. It saves that text as a new
 *    version on top (history is never rewritten), and an Undo then puts
 *    back the text from before, again as a version of its own.
 *
 * Phone and desktop draw this same screen; the host gives the versions, the
 * text now, and what Restore and Re-review do.
 */
@Composable
fun NoteHistoryDialog(
    /** Every saved version, newest first; null while they load. */
    edits: List<HistoryVersion>?,
    /** The submits (and period resets), each with the text that stood at it. */
    submits: List<HistoryVersion>?,
    /** The whole note as it stands now. */
    now: String,
    /** Null where a version is only read (a past session's note: restoring is for the note as it is now). */
    onRestore: ((String) -> Unit)?,
    onClose: () -> Unit,
    /** Review a merge again; null where the host has no review for it. */
    onReReview: ((HistoryVersion) -> Unit)? = null,
    /** Open a version in the editor, to change it in its session ([editsOnly]: one session's history; else those of an ended one); null where the host has none. */
    onOpen: ((HistoryVersion) -> Unit)? = null,
    /** What [now] is, in words. */
    nowName: String = "the note now",
    /** There are only edits to show: no choice between them and the submits. */
    editsOnly: Boolean = false,
) {
    var showSubmits by remember { mutableStateOf(false) }
    var openKey by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    /** The text from just before a Restore, while its Undo is offered. */
    var undo by remember { mutableStateOf<Pair<String, String>?>(null) }
    val rows = if (showSubmits) submits else edits
    val open = openKey?.let { k -> rows?.firstOrNull { it.key == k } ?: edits?.firstOrNull { it.key == k } }

    Dialog(
        onDismissRequest = { if (open != null) openKey = null else onClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth(0.94f).widthIn(max = 860.dp).fillMaxHeight(0.9f),
        ) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp)) {
                undo?.let { (whenText, before) ->
                    Row(
                        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.shapes.small)
                            .padding(start = 12.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        EuSelectable(Modifier.weight(1f)) {
                            Text(
                                "Restored the version of $whenText, saved as a new version.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                        TextButton(onClick = { onRestore?.invoke(before); undo = null }) { EuLabel("Undo") }
                        TextButton(onClick = { undo = null }) { EuLabel("OK") }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                if (open == null) {
                    HistoryList(
                        rows = rows, showSubmits = showSubmits, onShowSubmits = { showSubmits = it }, editsOnly = editsOnly,
                        query = query, onQuery = { query = it },
                        onOpen = { openKey = it.key }, onClose = onClose,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    VersionView(
                        version = open, now = now, query = query,
                        onBack = { openKey = null },
                        onRestore = onRestore?.let { restore -> {
                            undo = open.whenText to now
                            restore(open.text)
                            openKey = null
                        } },
                        onOpen = onOpen?.takeIf { editsOnly || open.pastSession }?.let { o -> { o(open) } },
                        nowName = nowName,
                        onReReview = onReReview?.takeIf { open.isMerge }?.let { r -> { r(open) } },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryList(
    rows: List<HistoryVersion>?,
    showSubmits: Boolean,
    onShowSubmits: (Boolean) -> Unit,
    editsOnly: Boolean,
    query: String,
    onQuery: (String) -> Unit,
    onOpen: (HistoryVersion) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("History", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = onClose) { EuLabel("Close") }
        }
        // ALL EDITS FIRST (the phone's default, 2026-09-21); chip order unchanged.
        if (!editsOnly) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = showSubmits, onClick = { onShowSubmits(true) }, label = { EuLabel("Submits") })
            FilterChip(selected = !showSubmits, onClick = { onShowSubmits(false) }, label = { EuLabel("All edits") })
        }
        Spacer(Modifier.height(6.dp))
        FoldSearchField(query, onQuery, placeholder = "Find versions containing…")
        Spacer(Modifier.height(4.dp))
        // the find runs off the main thread, a moment after the last letter
        val words = remember(query) { HistoryFind.words(query) }
        val found by produceState<Map<String, List<TextMatch>>?>(null, rows, words) {
            if (rows == null || words.isEmpty()) { value = null; return@produceState }
            kotlinx.coroutines.delay(120)
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                rows.associate { it.key to HistoryFind.hits(it.text, words) }.filterValues { it.isNotEmpty() }
            }
        }
        val shown = when {
            rows == null -> null
            words.isEmpty() -> rows
            else -> found?.let { f -> rows.filter { it.key in f } }
        }
        if (words.isNotEmpty() && shown != null) {
            Text(
                when (shown.size) { 0 -> "No version contains that."; 1 -> "1 version contains that."; else -> "${shown.size} versions contain that." },
                style = MaterialTheme.typography.labelMedium, color = muted,
            )
        }
        when {
            shown == null -> Text("Loading…", style = MaterialTheme.typography.bodySmall, color = muted)
            rows.isNullOrEmpty() -> SelectionContainer {
                Text(
                    if (showSubmits) "No submits yet: the Submit button and period resets land here." else "No saved versions yet.",
                    style = MaterialTheme.typography.bodySmall, color = muted,
                )
            }
        }
        LazyColumn(Modifier.weight(1f)) {
            items(shown.orEmpty(), key = { it.key }) { v ->
                val hits = found?.get(v.key).orEmpty()
                val (line, lit) = remember(v.text, hits) { HistoryFind.snippet(v.text, hits) }
                Column(Modifier.fillMaxWidth().clickable { onOpen(v) }.padding(vertical = 6.dp)) {
                    // COPYABLE; a click still opens (and only opens).
                    SelectionContainer {
                        Column {
                            Text(
                                if (v.label.isBlank()) v.whenText else "${v.whenText} · ${v.label}",
                                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                if (line.isBlank()) AnnotatedString("(empty)") else findLit(line, lit, null),
                                style = MaterialTheme.typography.bodySmall, color = muted,
                                maxLines = if (hits.isEmpty()) 1 else 2, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
            }
        }
    }
}

/** Runs of shared lines longer than this fold to their edges. */
private const val CONTEXT = 2

@Composable
private fun VersionView(
    version: HistoryVersion,
    now: String,
    query: String,
    onBack: () -> Unit,
    onRestore: (() -> Unit)?,
    onReReview: (() -> Unit)?,
    onOpen: (() -> Unit)?,
    nowName: String,
    modifier: Modifier,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    var whole by remember(version.key) { mutableStateOf(false) }
    val words = remember(query) { HistoryFind.words(query) }
    val runs by produceState<List<VersionDiff.Run>?>(null, version.text, now) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { VersionDiff.of(version.text, now) }
    }
    val same = runs?.all { it.kind == VersionDiff.Kind.SAME } == true
    Column(modifier) {
        // The family's one bar (Jim, 2026-12-22): Back to the list, and the version's moment as a title that can be copied.
        EuTopBar(
            if (version.label.isBlank()) version.whenText else "${version.whenText} · ${version.label}",
            onBack = onBack, selectable = true,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(selected = !whole, onClick = { whole = false }, label = { EuLabel("Changes") })
            FilterChip(selected = whole, onClick = { whole = true }, label = { EuLabel("Whole text") })
            val r = runs
            if (!whole && r != null) {
                val (back, goes) = VersionDiff.counts(r)
                Text(
                    if (same) "Same as $nowName." else "Against $nowName: +$back · −$goes lines",
                    style = MaterialTheme.typography.labelMedium, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
        }
        if (!whole && !same) Text(
            if (onRestore == null) "+ in this version only  ·  − in $nowName only"
            else "+ in this version only (restoring brings it back)  ·  − in $nowName only (restoring takes it out)",
            style = MaterialTheme.typography.labelSmall, color = muted, modifier = Modifier.padding(top = 4.dp),
        )
        Spacer(Modifier.height(6.dp))
        Box(Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.background, MaterialTheme.shapes.small)) {
            if (whole || same) {
                val lit = remember(version.text, words) { HistoryFind.hits(version.text, words) }
                val first = remember(lit) { lit.firstOrNull() }
                SelectionContainer {
                    LazyColumn(Modifier.fillMaxWidth().padding(8.dp)) {
                        item {
                            Text(
                                if (version.text.isBlank()) AnnotatedString("(empty)") else findLit(version.text, lit, first),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            } else {
                val r = runs
                if (r == null) Text("Comparing…", style = MaterialTheme.typography.bodySmall, color = muted, modifier = Modifier.padding(8.dp))
                else DiffLines(r, words)
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onReReview != null) TextButton(onClick = onReReview) { EuLabel("Re-review merge") }
            TextButton(onClick = onBack) { EuLabel("Back") }
            // ON PURPOSE, and undoable: a new version on top; the history keeps the one before.
            if (onOpen != null) FilledTonalButton(onClick = onOpen) { EuLabel("Open this version") }
            if (onRestore != null) FilledTonalButton(onClick = onRestore, enabled = version.text.isNotBlank() && !same) { EuLabel("Restore this version") }
        }
    }
}

/** One line of the comparison: what it is, and the line itself. */
private data class DiffLine(val kind: VersionDiff.Kind?, val text: String, val foldKey: Int = -1, val folded: Int = 0)

@Composable
private fun DiffLines(runs: List<VersionDiff.Run>, words: List<String>) {
    var opened by remember(runs) { mutableStateOf(setOf<Int>()) }
    val lines = remember(runs, opened) {
        val out = ArrayList<DiffLine>()
        runs.forEachIndexed { ri, run ->
            if (run.kind != VersionDiff.Kind.SAME) { run.lines.forEach { out += DiffLine(run.kind, it) }; return@forEachIndexed }
            val keepHead = if (ri == 0) 0 else CONTEXT
            val keepTail = if (ri == runs.lastIndex) 0 else CONTEXT
            if (ri in opened || run.lines.size <= keepHead + keepTail + 1) run.lines.forEach { out += DiffLine(run.kind, it) }
            else {
                run.lines.take(keepHead).forEach { out += DiffLine(run.kind, it) }
                out += DiffLine(null, "", foldKey = ri, folded = run.lines.size - keepHead - keepTail)
                run.lines.takeLast(keepTail).forEach { out += DiffLine(run.kind, it) }
            }
        }
        out
    }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    SelectionContainer {
        LazyColumn(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            items(lines.size) { i ->
                val l = lines[i]
                if (l.kind == null) {
                    Text(
                        "⋯ ${l.folded} ${if (l.folded == 1) "line" else "lines"} the same · show",
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.fillMaxWidth().clickable { opened = opened + l.foldKey }.padding(start = 28.dp, top = 4.dp, bottom = 4.dp),
                    )
                    return@items
                }
                val tint = when (l.kind) {
                    VersionDiff.Kind.BACK -> DiffColors.Added
                    VersionDiff.Kind.GOES -> DiffColors.Removed
                    VersionDiff.Kind.SAME -> null
                }
                val lit = remember(l.text, words) { HistoryFind.hits(l.text, words) }
                Row(Modifier.fillMaxWidth().background(tint?.copy(alpha = 0.11f) ?: androidx.compose.ui.graphics.Color.Transparent)) {
                    Box(Modifier.width(3.dp).heightIn(min = 18.dp).background(tint ?: androidx.compose.ui.graphics.Color.Transparent))
                    Text(
                        when (l.kind) { VersionDiff.Kind.BACK -> "+"; VersionDiff.Kind.GOES -> "−"; else -> "" },
                        style = MaterialTheme.typography.labelLarge, color = tint ?: muted,
                        modifier = Modifier.width(25.dp).padding(start = 8.dp),
                    )
                    val shown = findLit(l.text.ifEmpty { " " }, if (l.text.isEmpty()) emptyList() else lit, null)
                    Text(
                        if (l.kind == VersionDiff.Kind.GOES) AnnotatedString.Builder(shown).apply {
                            addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough), 0, shown.length)
                        }.toAnnotatedString() else shown,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (l.kind == VersionDiff.Kind.SAME) muted else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                    )
                }
            }
        }
    }
}
