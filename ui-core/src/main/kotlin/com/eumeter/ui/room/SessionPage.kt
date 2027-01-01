package com.eumeter.ui.room

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.app.domain.sync.SessionLength
import com.eumeter.common.EuDate
import com.eumeter.look.EuClock
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSelectable
import com.eumeter.look.EuShapes
import com.eumeter.look.EuTopBar
import com.eumeter.ui.note.HistoryFind
import com.eumeter.ui.note.HistoryVersion
import com.eumeter.ui.note.NoteHistoryDialog
import com.eumeter.ui.note.findLit
import com.eumeter.ui.note.renderLiveMarkdown
import com.eumeter.ui.survey.SurveySitting
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.SimpleTimeZone

/** How a session's times are written: on the clock it was recorded at, without a time of day while the clock is hidden. */
object SessionWords {
    private fun at(ts: Long, tz: Int?, pattern: String): String =
        SimpleDateFormat(pattern, Locale.ENGLISH).apply { if (tz != null) timeZone = SimpleTimeZone(tz * 60_000, "REC") }.format(Date(ts))

    fun time(ts: Long, tz: Int?): String = EuClock.time(at(ts, tz, "HH:mm"))
    fun moment(ts: Long, tz: Int?): String = at(ts, tz, EuClock.pattern(EuDate.withTime(), EuDate.PATTERN))
    fun day(ts: Long, tz: Int?): String = at(ts, tz, EuDate.WITH_DAY)

    /** "14:05 to 15:37", "14:05, still running"; "" while the clock is hidden and it has ended. */
    fun hours(r: SessionRow): String {
        val end = r.endedAt
        if (EuClock.hidden) return if (end == null) "still running" else ""
        val from = at(r.startedAt, r.tzOffsetMin, "HH:mm")
        if (end == null) return "$from, still running"
        val sameDay = at(r.startedAt, r.tzOffsetMin, EuDate.PATTERN) == at(end, r.tzOffsetMin, EuDate.PATTERN)
        return "$from to " + at(end, r.tzOffsetMin, if (sameDay) "HH:mm" else EuDate.withTime())
    }

    fun length(r: SessionRecord): String = r.length?.let { SessionLength.line(it) }.orEmpty()

    /** "14:05 to 15:37 · 1h 32m". */
    fun times(r: SessionRecord): String = listOf(hours(r.row), length(r)).filter { it.isNotBlank() }.joinToString(" · ")
}

/** What the host does for a session's page. A null is a door the host has not. */
class SessionDoors(
    /** A note's version in the note's own editor. */
    val openNote: ((metricId: Long, version: String) -> Unit)? = null,
    /** A note's saved versions in this session, newest first, each with its text. */
    val versions: suspend (NotePiece) -> List<HistoryVersion> = { emptyList() },
    val openMetric: ((Long) -> Unit)? = null,
    val editEntry: ((metricId: Long, key: String) -> Unit)? = null,
    /** A recording's player, in its row's place. */
    val audio: (@Composable (key: String) -> Unit)? = null,
)

/** A note's text in pieces a lazy list can hold: whole lines, a screen at most, so a long one opens at once and at the word looked for. */
internal fun noteParts(text: String): List<String> {
    val out = ArrayList<String>()
    val now = StringBuilder()
    var lines = 0
    for (line in text.trimEnd().lines()) {
        if (lines > 0) now.append('\n')
        now.append(line)
        lines++
        if (lines >= 14 || now.length >= 900) { out += now.toString(); now.clear(); lines = 0 }
    }
    if (lines > 0) out += now.toString()
    return out
}

private sealed interface Block { val anchor: String? }
private class Start(val start: StartAnswers) : Block { override val anchor = SessionFind.START }
private class About(val text: String) : Block { override val anchor = SessionFind.SESSION_NOTE }
private class NoteHead(val note: SessionNote) : Block { override val anchor = SessionFind.noteAnchor(note.piece.final) }
private class NoteBody(val note: SessionNote, val index: Int, val text: String) : Block { override val anchor = null }
private class NoteMore(val note: SessionNote, val open: Boolean) : Block { override val anchor = null }
private class MetricHead(val metric: SessionMetric) : Block { override val anchor = null }
private class EntryRow(val metric: SessionMetric, val entry: SessionEntry, val first: Boolean) : Block { override val anchor = SessionFind.entryAnchor(entry.key) }
private class CaptureHead(val none: Boolean) : Block { override val anchor = null }
private class CaptureRow(val capture: SessionCapture) : Block { override val anchor = SessionFind.captureAnchor(capture.key) }

private fun blocks(r: SessionRecord, open: Set<String>): List<Block> = buildList {
    r.start?.let { add(Start(it)) }
    r.row.note?.takeIf { it.isNotBlank() }?.let { add(About(it)) }
    for (n in r.notes) {
        add(NoteHead(n))
        val parts = noteParts(n.text)
        val whole = n.piece.final in open
        parts.take(if (whole) parts.size else 1).forEachIndexed { i, p -> add(NoteBody(n, i, p)) }
        if (parts.size > 1) add(NoteMore(n, whole))
    }
    for (m in r.metrics) { add(MetricHead(m)); m.entries.forEachIndexed { i, e -> add(EntryRow(m, e, i == 0)) } }
    add(CaptureHead(r.captures.isEmpty()))
    r.captures.forEach { add(CaptureRow(it)) }
}

private val sets = listSaver<androidx.compose.runtime.MutableState<Set<String>>, String>({ it.value.toList() }, { mutableStateOf(it.toSet()) })

/**
 * ONE PAST SESSION, READ (2027-01-01; Jim: "can't see start survey answers linked, notes are just big ugly view ...
 * not useful for knowing about past sessions"). Its times; what it was started with; its notes, each as it was left,
 * its edits one tap away; then everything else. The same page on the phone and the computer.
 */
@Composable
fun SessionPage(
    record: SessionRecord?,
    roomName: String,
    doors: SessionDoors,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    barModifier: Modifier = Modifier,
    /** The words looked for, lit; and the place they were found, where the page opens. */
    find: String = "",
    at: String? = null,
    state: LazyListState = rememberLazyListState(),
    bottom: androidx.compose.ui.unit.Dp = 48.dp,
    /** Under the times: what the phone did meanwhile, where the room asks for it. */
    during: (@Composable () -> Unit)? = null,
) {
    val c = MaterialTheme.colorScheme
    val words = remember(find) { HistoryFind.words(find) }
    Column(modifier.fillMaxSize()) {
        EuTopBar(record?.row?.let { SessionWords.day(it.startedAt, it.tzOffsetMin) } ?: "Session", onBack = onBack, modifier = barModifier, sub = roomName)
        if (record == null) return@Column
        // A note that was opened stays open when the page is come back to; one the words are in opens by itself.
        var open by rememberSaveable(record.row.key, saver = sets) {
            mutableStateOf(record.notes.filter { n -> SessionFind.noteAnchor(n.piece.final) == at }.map { it.piece.final }.toSet())
        }
        val blocks = remember(record, open) { blocks(record, open) }
        var landed by rememberSaveable(record.row.key) { mutableStateOf(at == null) }
        LaunchedEffect(Unit) {
            if (landed) return@LaunchedEffect
            val head = blocks.indexOfFirst { it.anchor == at }
            // in a note: the part holding the first of the words
            val part = blocks.withIndex().firstOrNull { (i, b) -> i > head && b is NoteBody && SessionFind.noteAnchor(b.note.piece.final) == at && SessionFind.lit(b.text, words).isNotEmpty() }
            val to = part?.takeIf { (it.value as NoteBody).index > 0 }?.index ?: head
            if (to >= 0) state.scrollToItem(to + 1)
            landed = true
        }
        var edits by remember { mutableStateOf<SessionNote?>(null) }
        edits?.let { n ->
            val rows by produceState<List<HistoryVersion>?>(null, n.piece) { value = doors.versions(n.piece) }
            NoteHistoryDialog(
                edits = rows, submits = null, now = n.text, onRestore = null, onClose = { edits = null }, editsOnly = true,
                nowName = "what this session left",
                onOpen = doors.openNote?.let { o -> { v -> edits = null; o(n.piece.metricId, v.key) } },
            )
        }
        EuSelectable(Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize(), state = state) {
                item(key = "times") {
                    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                        Text(SessionWords.times(record), style = MaterialTheme.typography.bodyLarge, color = c.onSurface)
                        during?.invoke()
                        if (record.isEmpty) Text("Nothing was recorded in this session.", style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp))
                    }
                }
                items(blocks.size, contentType = { blocks[it]::class }) { i ->
                    when (val b = blocks[i]) {
                        is Start -> StartBlock(b.start, words)
                        is About -> Column(Modifier.padding(top = 20.dp)) {
                            Heading("About this session")
                            Text(findLit(b.text, remember(b.text, words) { SessionFind.lit(b.text, words) }, null), style = MaterialTheme.typography.bodyMedium)
                        }
                        is NoteHead -> NoteHeadRow(b.note, doors) { edits = b.note }
                        is NoteBody -> NoteText(b.text, words)
                        is NoteMore -> TextButton(onClick = { open = if (b.open) open - b.note.piece.final else open + b.note.piece.final }, modifier = Modifier.hand()) {
                            EuLabel(if (b.open) "Show less" else "Read all")
                        }
                        is MetricHead -> MetricHeadRow(b.metric, doors)
                        is EntryRow -> EntryBlock(b, doors, words)
                        is CaptureHead -> Column(Modifier.padding(top = 20.dp)) {
                            Heading("Captures")
                            if (b.none) Text("No pulses, words, hues or recordings in this session.", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                        }
                        is CaptureRow -> CaptureBlock(b.capture, doors, words)
                    }
                }
                item(key = "foot") { Spacer(Modifier.height(bottom)) }
            }
        }
    }
}

private fun Modifier.hand() = pointerHoverIcon(PointerIcon.Hand)

@Composable
private fun Heading(text: String, modifier: Modifier = Modifier) =
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, modifier = modifier)

@Composable
private fun StartBlock(s: StartAnswers, words: List<String>) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(top = 16.dp).background(c.surfaceContainerLow, EuShapes.Card).padding(14.dp)) {
        Heading(s.title.ifBlank { "At the start" })
        if (s.away) Text("This session's start survey was answered, and its answers are not on this device yet.", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        Answers(s.said, words)
        if (s.byTime) Text("Found by their time: answered just before this session started.", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp))
    }
}

@Composable
private fun Answers(said: List<SurveySitting.Said>, words: List<String>) {
    val c = MaterialTheme.colorScheme
    said.forEach { q ->
        Text(findLit(q.prompt, remember(q.prompt, words) { SessionFind.lit(q.prompt, words) }, null), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp))
        val a = q.answer
        if (a.isNullOrBlank()) Text("not answered", style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
        else Text(findLit(a, remember(a, words) { SessionFind.lit(a, words) }, null), style = MaterialTheme.typography.bodyLarge, color = c.onSurface)
    }
}

@Composable
private fun NoteHeadRow(n: SessionNote, doors: SessionDoors, onEdits: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    Column(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Heading(n.name)
                Text(
                    listOfNotNull(
                        SessionWords.time(n.at, n.tzOffsetMin).let { if (n.piece.later) SessionWords.moment(n.at, n.tzOffsetMin) + ", after the session" else it },
                        n.piece.emptiedAt?.let { "left empty at the end" },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
                )
            }
            if (n.piece.versions.size > 1) TextButton(onClick = onEdits, modifier = Modifier.hand()) { EuLabel("${n.piece.versions.size} edits") }
            IconButton(onClick = { clipboard.setText(AnnotatedString(n.text)) }, modifier = Modifier.hand()) {
                Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy this note", tint = c.onSurfaceVariant, modifier = Modifier.size(18.dp))
            }
            doors.openNote?.let { o ->
                IconButton(onClick = { o(n.piece.metricId, n.piece.final) }, modifier = Modifier.hand()) {
                    Icon(Icons.Outlined.Edit, contentDescription = "Open in the editor", tint = c.onSurfaceVariant, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

/** Part of a note as its editor draws it: headings, lists, boxes; the words looked for lit. */
@Composable
private fun NoteText(text: String, words: List<String>) {
    val c = MaterialTheme.colorScheme
    val style: TextStyle = MaterialTheme.typography.bodyLarge
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val shown = remember(text, words, c.primary, c.onSurface, density, style) {
        val r = renderLiveMarkdown(text, c.primary, c.onSurface, c.surfaceVariant, revealRange = null, arrows = false,
            prefixWidthSp = { p -> with(density) { measurer.measure(p, style, softWrap = false).size.width.toSp().value } })
        val lit = SessionFind.lit(text, words)
        if (lit.isEmpty()) r.text else AnnotatedString.Builder(r.text).apply {
            for (m in lit) {
                val from = r.mapping.originalToTransformed(m.start)
                val to = r.mapping.originalToTransformed(m.end).coerceAtMost(r.text.length)
                if (to > from) addStyle(SpanStyle(background = c.primary.copy(alpha = 0.22f)), from, to)
            }
        }.toAnnotatedString()
    }
    // no wider than a line is read at, in a wide window
    Text(shown, style = style, color = c.onSurface, modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth())
}

@Composable
private fun MetricHeadRow(m: SessionMetric, doors: SessionDoors) {
    val open = doors.openMetric
    Row(
        Modifier.fillMaxWidth().padding(top = 16.dp).then(if (open != null) Modifier.hand().clickable { open(m.metricId) } else Modifier).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Heading(m.name, Modifier.weight(1f))
        if (open != null) Icon(EuIcons.Into, contentDescription = "All its entries", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun TimeCell(ts: Long, tz: Int?) =
    Text(SessionWords.time(ts, tz), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(48.dp).padding(top = 2.dp))

@Composable
private fun EntryBlock(b: EntryRow, doors: SessionDoors, words: List<String>) {
    val c = MaterialTheme.colorScheme
    val e = b.entry
    if (!b.first) HorizontalDivider(color = c.outlineVariant.copy(alpha = 0.35f))
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        TimeCell(e.at, e.tzOffsetMin)
        Column(Modifier.weight(1f)) {
            Text(findLit(e.value.ifBlank { "no value" }, remember(e.value, words) { SessionFind.lit(e.value, words) }, null), style = MaterialTheme.typography.bodyMedium, color = c.onSurface)
            e.note?.let { Text(findLit(it, remember(it, words) { SessionFind.lit(it, words) }, null), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant) }
            if (e.said.isNotEmpty()) Answers(e.said, words)
        }
        doors.editEntry?.let { edit ->
            IconButton(onClick = { edit(b.metric.metricId, e.key) }, modifier = Modifier.hand().size(34.dp)) {
                Icon(if (e.locked) Icons.Outlined.Lock else Icons.Outlined.Edit, contentDescription = "Edit entry", tint = c.onSurfaceVariant, modifier = Modifier.size(17.dp))
            }
        }
    }
}

@Composable
private fun CaptureBlock(x: SessionCapture, doors: SessionDoors, words: List<String>) {
    val player = doors.audio
    if (x.kind == SessionCapture.Kind.AUDIO && player != null) { player(x.key); return }
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        TimeCell(x.at, x.tzOffsetMin)
        if (x.color != null) Box(Modifier.padding(top = 2.dp, end = 10.dp).size(18.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color(x.color)))
        if (x.text.isNotBlank()) Text(findLit(x.text, remember(x.text, words) { SessionFind.lit(x.text, words) }, null), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
    }
}

/** [query] looked for in [records], off the screen's thread, a moment after the last letter. Null while nothing is asked. */
@Composable
fun rememberSessionFind(records: List<SessionRecord>, query: String): List<SessionFind.Hit>? {
    val found by produceState<List<SessionFind.Hit>?>(null, records, query) {
        if (query.isBlank()) { value = null; return@produceState }
        kotlinx.coroutines.delay(120)
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { SessionFind.find(records, query) }
    }
    return if (query.isBlank()) null else found.orEmpty()
}

/** A room's sessions, newest first, with a find over everything in them. For a list of the host's own, so more can stand under it. */
fun LazyListScope.sessionList(
    records: List<SessionRecord>,
    query: String,
    onQuery: (String) -> Unit,
    /** What [rememberSessionFind] says of [query]. */
    hits: List<SessionFind.Hit>?,
    /** A session, and where in it the words are. */
    onOpen: (key: String, at: String?) -> Unit,
) {
    if (records.size > 1 || query.isNotBlank()) item(key = "find") {
        com.eumeter.look.EuSearchField(query, onQuery, Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), placeholder = "Find in these sessions")
    }
    if (hits == null) items(records.size, key = { "s-" + records[it].row.key }, contentType = { "session" }) { i -> SessionListRow(records[i], emptyList(), i > 0, onOpen) }
    else {
        if (hits.isEmpty()) item(key = "none") { Text("No session holds that.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp)) }
        items(hits.size, key = { "s-" + hits[it].record.row.key }, contentType = { "session" }) { i -> SessionListRow(hits[i].record, hits[i].places, i > 0, onOpen) }
    }
}

@Composable
private fun SessionListRow(r: SessionRecord, places: List<SessionFind.Place>, divider: Boolean, onOpen: (String, String?) -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        if (divider) HorizontalDivider(color = c.outlineVariant.copy(alpha = 0.35f))
        Column(Modifier.fillMaxWidth().hand().clickable { onOpen(r.row.key, places.firstOrNull()?.anchor) }.padding(vertical = 10.dp)) {
            Row {
                Text(SessionWords.day(r.row.startedAt, r.row.tzOffsetMin), style = MaterialTheme.typography.titleSmall, color = c.onSurface, modifier = Modifier.weight(1f))
                Text(SessionWords.hours(r.row), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            }
            Text(SessionWords.length(r), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            if (places.isEmpty()) Text(r.line, style = MaterialTheme.typography.bodyMedium, color = c.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
        }
        places.take(PLACES).forEach { p ->
            Column(Modifier.fillMaxWidth().hand().clickable { onOpen(r.row.key, p.anchor) }.padding(start = 12.dp, top = 4.dp, bottom = 6.dp)) {
                Text(p.label, style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
                Text(findLit(p.snippet, p.lit, null), style = MaterialTheme.typography.bodyMedium, color = c.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
        if (places.size > PLACES) Text("and ${places.size - PLACES} more in this session", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, modifier = Modifier.padding(start = 12.dp, bottom = 8.dp))
    }
}

private const val PLACES = 3
