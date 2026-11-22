package com.eumeter.euclock

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.common.FamilyClock
import com.eumeter.euclock.core.Tags
import com.eumeter.euclock.core.Tie
import com.eumeter.euclock.core.TimeText
import com.eumeter.look.EuConfirm
import com.eumeter.look.EuDeleteIcon
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/** A timer's link as the stopwatch's shape (null: not linked). */
internal fun FamilyClock.Item.tie(): Tie? = link.takeIf { it.isNotBlank() }?.let { Tie(it, linkName, linkUnit) }

/**
 * A LINKED METRIC'S ROWS, IN WORDS (plain, tested): what one entry's value
 * reads as — a duration metric's seconds as a length, a number metric's
 * number with the link's unit — and a typed value read back.
 */
object LinkedRows {
    fun value(row: FamilyClock.EntryRow, type: String, unit: String): String = when {
        type == FamilyClock.TYPE_DURATION -> TimeText.watch((row.whole ?: row.number?.toLong() ?: 0L) * 1000L, tenths = false)
        else -> number(row) + if (unit.isBlank()) "" else " " + Tie.unitWords(unit)
    }

    /** The bare number of a number metric's row, as it is typed back ("12", "12.57"). */
    fun number(row: FamilyClock.EntryRow): String =
        row.whole?.toString() ?: row.number?.let { n -> if (n == Math.rint(n) && Math.abs(n) < 1e15) n.toLong().toString() else n.toString() }.orEmpty()

    /** What the edit field starts with. */
    fun field(row: FamilyClock.EntryRow, type: String): String =
        if (type == FamilyClock.TYPE_DURATION) TimeText.watch((row.whole ?: row.number?.toLong() ?: 0L) * 1000L, tenths = false) else number(row)

    /**
     * [text] as [row] with its new value, in the metric's own terms (a
     * duration metric: a length → seconds; INTEGER: a whole; NUMERIC: a
     * number); null when it isn't one.
     */
    fun parsed(row: FamilyClock.EntryRow, type: String, text: String): FamilyClock.EntryRow? = when (type) {
        FamilyClock.TYPE_DURATION -> TimeText.parseLength(text)?.takeIf { it > 0 }?.let { row.copy(whole = it, number = null) }
        FamilyClock.TYPE_INTEGER -> text.trim().toLongOrNull()?.let { row.copy(whole = it, number = null) }
        else -> text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { !it.isNaN() && !it.isInfinite() }?.let { row.copy(whole = null, number = it) }
    }

    /** Rows as shown: the one the page already shows as "Last run" ([exclude]) is not listed twice. */
    fun shown(rows: List<FamilyClock.EntryRow>, exclude: String): List<FamilyClock.EntryRow> =
        if (exclude.isBlank()) rows else rows.filter { it.uid != exclude }
}

/**
 * THE RUNS OF A LINKED STOPWATCH OR TIMER, READ FROM EUMETER (Jim,
 * 2026-11-22: "default should be linking to eumeter. eutime can read
 * eumeter."). The record of a linked thing's runs lives in the metric it is
 * linked to, so the history is read from there — a page of that metric's
 * entries, newest first (`clock-entries`), every one of them, whoever wrote
 * it — and each row can be CHANGED (its value, when, its tags, its note) or
 * DELETED right here (`clock-row`): the person acting on one row they see.
 * Nothing else of the record is read or reachable.
 *
 * Shown only while eumeter answers those ops ([Clocks.reads]). A row that is
 * also the page's "Last run" ([exclude]) is left to that section.
 */
@Composable
internal fun LinkedRuns(clocks: Clocks, tie: Tie, exclude: String = "", refresh: Any? = null) {
    if (!clocks.reads) return
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var page by remember(tie.metricUid) { mutableStateOf<FamilyClock.EntryPage?>(null) }
    var failed by remember(tie.metricUid) { mutableStateOf(false) }
    var wanted by remember(tie.metricUid) { mutableStateOf(PAGE) }
    var editing by remember { mutableStateOf<FamilyClock.EntryRow?>(null) }
    var deleting by remember { mutableStateOf<FamilyClock.EntryRow?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }

    /** The newest [wanted] rows, page by page (the door gives at most FamilyClock.PAGE_MAX at once). */
    suspend fun load() {
        var got: FamilyClock.EntryPage? = null
        while (true) {
            val before = got?.rows?.lastOrNull()?.at
            val next = clocks.entries(tie.metricUid, before) ?: break
            got = got?.let { next.copy(rows = it.rows + next.rows) } ?: next
            if (!next.more || next.rows.isEmpty() || got.rows.size >= wanted) break
        }
        if (got == null) failed = true else { page = got; failed = false }
    }
    LaunchedEffect(tie.metricUid, refresh, wanted) { load() }

    Column(Modifier.fillMaxWidth()) {
        Spacer(Modifier.height(16.dp))
        Text("In ${page?.name?.ifBlank { null } ?: tie.metricName} in eumeter", style = MaterialTheme.typography.titleSmall)
        val p = page
        when {
            p == null && failed -> Text("eumeter didn't answer.", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            p == null -> Text("Asking eumeter…", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            else -> {
                val rows = LinkedRows.shown(p.rows, exclude)
                Text(if (rows.isEmpty()) (if (exclude.isBlank()) "Nothing recorded there yet." else "Nothing earlier is recorded there.")
                    else "What is recorded there, newest first. A change or a delete here is made in eumeter.",
                    style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                for (r in rows) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        SelectionContainer(Modifier.weight(1f)) {
                            Column {
                                Text(LinkedRows.value(r, p.type, tie.unit), style = TabularFigures.merge(MaterialTheme.typography.bodyLarge))
                                Text((if (com.eumeter.look.EuClock.hidden) DateFormat.getDateInstance(DateFormat.MEDIUM) else DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)).format(Date(r.at)) +
                                    (if (r.tags.isEmpty()) "" else " · " + r.tags.joinToString(", ")),
                                    style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                                if (r.note.isNotBlank()) Text(r.note, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                            }
                        }
                        IconButton(onClick = { problem = null; editing = r }) { Icon(EuIcons.Edit, contentDescription = "Change this entry") }
                        IconButton(onClick = { problem = null; deleting = r }) { EuDeleteIcon("Delete this entry") }
                    }
                    HorizontalDivider()
                }
                if (p.more) TextButton(onClick = { wanted += PAGE }, contentPadding = PaddingValues(horizontal = 4.dp)) { EuLabel("Earlier") }
            }
        }
        problem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.error) }
    }

    val type = page?.type
    editing?.let { row ->
        if (type == null) editing = null
        else RowEditDialog(row, type, tie.unit,
            onSave = { next ->
                editing = null
                scope.launch {
                    if (clocks.rowAct(FamilyClock.RowAct(tie.metricUid, row.uid, next))) load()
                    else problem = "That entry wasn't changed: eumeter didn't take it (it may be locked there, or gone)."
                }
            },
            onDismiss = { editing = null })
    }
    deleting?.let { row ->
        EuConfirm(
            title = "Delete this entry?",
            text = "It is removed from ${page?.name?.ifBlank { null } ?: tie.metricName} in eumeter" +
                (if (row.own) "." else ". eutime didn't write this one: it was made in eumeter or by something else."),
            confirm = "Delete", destructive = true,
            onConfirm = {
                deleting = null
                scope.launch {
                    if (clocks.rowAct(FamilyClock.RowAct(tie.metricUid, row.uid, null))) load()
                    else problem = "That entry wasn't deleted: eumeter didn't take it (it may be locked there, or gone)."
                }
            },
            onDismiss = { deleting = null },
        )
    }
}

private const val PAGE = 20

/** One entry of the linked metric, changed by hand: its value in the metric's own terms, when, its tags, its note. */
@Composable
private fun RowEditDialog(row: FamilyClock.EntryRow, type: String, unit: String, onSave: (FamilyClock.EntryRow) -> Unit, onDismiss: () -> Unit) {
    var value by rememberSaveable(row.uid) { mutableStateOf(LinkedRows.field(row, type)) }
    var at by rememberSaveable(row.uid) { mutableStateOf(row.at) }
    var tags by rememberSaveable(row.uid) { mutableStateOf(row.tags.joinToString(", ")) }
    var note by rememberSaveable(row.uid) { mutableStateOf(row.note) }
    val duration = type == FamilyClock.TYPE_DURATION
    val next = LinkedRows.parsed(row, type, value)?.copy(at = at, tags = Tags.parse(tags), note = note.trim())
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Change this entry") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(value, { value = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    label = { Text(if (duration) "How long" else if (unit.isBlank()) "Number" else Tie.unitWords(unit).replaceFirstChar { it.uppercase() }) },
                    supportingText = { Text(when {
                        !duration -> if (type == FamilyClock.TYPE_INTEGER) "A whole number" else "A number"
                        else -> next?.whole?.let { TimeText.length(it * 1000) } ?: "Minutes, or m:ss, or h:mm:ss"
                    }) })
                Spacer(Modifier.height(4.dp))
                Text("When", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                com.eumeter.ui.time.EntryTimeField(timestamp = at, tzOffsetMin = java.util.TimeZone.getDefault().getOffset(row.at) / 60_000,
                    onApply = { at = it }, original = row.at, resetKey = row.uid)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(tags, { tags = it }, label = { Text("Tags") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    supportingText = { Text("Separate with commas") })
                OutlinedTextField(note, { note = it }, label = { Text("Note") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { FilledTonalButton(onClick = { next?.let(onSave) }, enabled = next != null) { EuLabel("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

/**
 * WHERE A TIMER'S RUNS GO, set, changed and removed — the stopwatch's own
 * section, in the stopwatch's words: "Into <metric>" with Change and Remove
 * (no ask: nothing in eumeter changes), or "Record into…". The picker is
 * the stopwatch's ([MetricPickDialog]: any duration or number metric, the
 * unit asked for a number metric, "Don't record" as the way out).
 */
@Composable
internal fun TimerLink(clocks: Clocks, t: FamilyClock.Item, say: (String) -> Unit) {
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var picking by remember { mutableStateOf(false) }
    val tie = t.tie()
    fun set(next: Tie?) { scope.launch { if (!clocks.link(t, next)) say("${itemTitle(t)}: the link wasn't kept.") } }
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            if (tie != null) {
                EuLabel("Into ${tie.words}", style = MaterialTheme.typography.bodyLarge, color = c.primary)
                EuLabel("A run goes there when it finishes, or when you press Record.", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            } else EuLabel("Not linked to a metric", style = MaterialTheme.typography.bodyLarge)
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (tie == null) TextButton(onClick = { picking = true }) { EuLabel("Record into…") }
            else {
                TextButton(onClick = { picking = true }) { EuLabel("Change") }
                TextButton(onClick = { set(null) }) { EuLabel("Remove") }
            }
        }
    }
    if (picking) TimerPick(clocks, t, onPick = { picking = false; set(it) }, onClose = { picking = false })
}

/** The metric picker, worded for a timer; [onPick] null = "Don't record". */
@Composable
internal fun TimerPick(clocks: Clocks, t: FamilyClock.Item, onPick: (Tie?) -> Unit, onClose: () -> Unit) {
    MetricPickDialog(
        clocks = clocks,
        title = "Record ${itemTitle(t)} into",
        about = "A run goes there when it finishes, or when you press Record. Reset never records. Change or remove this whenever you like.",
        current = t.tie(),
        onPick = { onPick(it) },
        onNone = if (t.link.isNotBlank()) ({ onPick(null) }) else null,
        onDismiss = onClose,
    )
}
