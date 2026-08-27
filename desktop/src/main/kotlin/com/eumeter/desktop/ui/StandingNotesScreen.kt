package com.eumeter.desktop.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.DataObject
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import com.eumeter.ui.note.NoteEditHistory
import com.eumeter.ui.note.NoteFormattingToolbar
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.model.metricLabel
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.formatAt
import com.eumeter.desktop.model.intOrNull
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.rowUid
import com.eumeter.desktop.model.strOrNull
import com.eumeter.desktop.model.timestampMs
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.model.isEntryInCurrentPeriod
import com.eumeter.desktop.store.Ops
import org.json.JSONObject

/**
 * Standing notes — NOTE/TODO metrics as living documents. Saving an edit
 * APPENDS a new version row (the append-only rule): history is never
 * rewritten, so a concurrent phone edit can never be lost — both versions
 * stand in the record.
 */
@Composable
fun StandingNotesScreen(
    store: DesktopStore,
    /** Open on this note (a home panel asked for it), not the last selection. */
    initialUid: String? = null,
    onConsumedInitial: () -> Unit = {},
) {
    val standing = store.rows(T.METRICS)
        .filter { it.isLive && it.optString("inputType") in setOf("NOTE", "TODO") && !it.optBoolean("isArchived") }
        .sortedBy { it.metricLabel().lowercase() }
    var selectedUid by remember { mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(initialUid) {
        if (initialUid != null) { selectedUid = initialUid; onConsumedInitial() }
    }
    val selected = standing.firstOrNull { it.rowUid == selectedUid } ?: standing.firstOrNull()

    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(260.dp).fillMaxHeight().padding(12.dp)) {
            Text("Standing notes", style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(8.dp))
            if (standing.isEmpty()) EmptyHint("No standing notes yet — create a NOTE metric on the phone.")
            ScrollableList(Modifier.weight(1f)) {
                items(standing, key = { it.rowUid }) { m ->
                    Surface(
                        color = if (m.rowUid == selected?.rowUid) SurfaceOverlay
                        else MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                            .handCursor()
                            .clickable { selectedUid = m.rowUid },
                    ) {
                        Text(
                            m.metricLabel(),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
            }
        }
        HorizontalDivider(Modifier.width(1.dp).fillMaxHeight(), color = MaterialTheme.colorScheme.outline)
        selected?.let { metric -> StandingEditor(store, metric) }
    }
}

@Composable
private fun StandingEditor(store: DesktopStore, metric: JSONObject) {
    val metricId = metric.optLong("id")
    val versions: List<JSONObject> = store.rows(T.ENTRIES)
        .filter { row ->
            row.isLive && row.optLong("metricId") == metricId &&
                !row.optBoolean("isReset") && !row.optBoolean("isSummary")
        }
        .sortedByDescending { row -> row.timestampMs }

    // A daily-reset note whose newest version belongs to a PREVIOUS period
    // is not the current draft — it is history. Editing it would silently
    // continue yesterday's note into today. The period test is the shared
    // one (reset rows are written lazily, so "is there a reset row?" is the
    // wrong question); when it says the period has lapsed the editor starts
    // empty and the old text stays where it belongs, in versions below.
    val head: JSONObject? = versions.firstOrNull()
    val headIsCurrent: Boolean = remember(head?.optString("uid"), metric.rowUid) {
        val newest = head ?: return@remember false
        isEntryInCurrentPeriod(
            metricConfig = metric.strOrNull("config"),
            inputType = runCatching {
                PanelInputType.valueOf(metric.optString("inputType").uppercase())
            }.getOrDefault(PanelInputType.NOTE),
            timestamp = newest.timestampMs,
        )
    }
    val current: String = if (headIsCurrent) head?.strOrNull("valueText") ?: "" else ""
    val latestUid: String? = if (headIsCurrent) head?.optString("uid") else null
    // TextFieldValue, not String: the formatting toolbar works on the
    // SELECTION (wrap in bold, toggle a task prefix on the current line), and
    // undo restores the cursor to where the edit happened. A plain string
    // throws all of that away.
    var field by remember(metric.rowUid, latestUid) {
        mutableStateOf(TextFieldValue(current))
    }
    val history = remember(metric.rowUid, latestUid) { NoteEditHistory() }
    var showHistory by remember(metric.rowUid) { mutableStateOf(false) }
    var showSource by remember(metric.rowUid) { mutableStateOf(false) }
    var showSubmit by remember(metric.rowUid) { mutableStateOf(false) }
    // The entry's own name, carried on its `note` field — and blank again
    // once the period has lapsed, since the name belongs to the piece that
    // stood, not to the next one.
    var title by remember(metric.rowUid, latestUid) {
        mutableStateOf(if (headIsCurrent) head?.strOrNull("note") ?: "" else "")
    }
    // The editor's text, read straight off the field — never mirrored into a
    // second state. A mirror updated by LaunchedEffect lags composition by a
    // frame, and a save in the same breath as an edit (Ctrl+S, a checklist
    // tick) would then persist the text from before that edit.
    val text = field.text

    // Concurrent-edit forks (VersionGraph): versions the current text does
    // NOT descend from. Saving lists them as parents = reviewed.
    val analysis = com.eumeter.app.domain.sync.VersionGraph.analyze(
        versions.filter { it.strOrNull("uid") != null }.map { v ->
            com.eumeter.app.domain.sync.VersionGraph.V(
                uid = v.optString("uid"),
                parents = com.eumeter.app.domain.sync.VersionGraph.parentsOf(v.strOrNull("basedOnUids")),
                stamp = v.timestampMs,
                writerId = v.strOrNull("writerId") ?: "",
            )
        },
    )
    val buried: List<JSONObject> = analysis.buriedTipUids
        .mapNotNull { uid -> versions.firstOrNull { it.strOrNull("uid") == uid } }

    // AUTO-MERGE (same engine as the phone): additions and deletions in
    // different places combine themselves; only lines both sides rewrote
    // differently are left for the user. Offered as one click rather than
    // applied silently — on desktop the text is right there in an editor
    // the user may be looking at.
    val autoMerge: Pair<String, JSONObject>? = remember(versions.size, current) {
        val currentUid = analysis.currentUid
        val fork = buried.firstOrNull()
        val forkUid = fork?.strOrNull("uid")
        if (currentUid == null || fork == null || forkUid == null) return@remember null
        val graph = versions.filter { it.strOrNull("uid") != null }.map { v ->
            com.eumeter.app.domain.sync.VersionGraph.V(
                uid = v.optString("uid"),
                parents = com.eumeter.app.domain.sync.VersionGraph.parentsOf(v.strOrNull("basedOnUids")),
                stamp = v.timestampMs,
                writerId = v.strOrNull("writerId") ?: "",
            )
        }
        val baseUid = com.eumeter.app.domain.sync.VersionGraph
            .commonAncestor(graph, currentUid, forkUid) ?: return@remember null
        val base = versions.firstOrNull { it.strOrNull("uid") == baseUid } ?: return@remember null
        val res = com.eumeter.app.domain.sync.TextMerge.merge(
            base = base.strOrNull("valueText") ?: "",
            mine = current,
            theirs = fork.strOrNull("valueText") ?: "",
        )
        if (res.clean && res.merged != current) res.merged to fork else null
    }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        autoMerge?.let { (mergedText, _) ->
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text(
                        "A parallel edit merges cleanly with this one — different " +
                            "lines changed on each side.",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Button(
                        onClick = {
                            history.recordEdit(field)
                            field = TextFieldValue(mergedText)
                        },
                        modifier = Modifier.padding(top = 6.dp),
                    ) { Text("Merge them") }
                }
            }
        }
        // Two readings of the same lines — a normal decision, not an error,
        // so it wears the same neutral surface as everything else and offers
        // the ordinary answers directly.
        buried.forEach { fork ->
            val forkText = fork.strOrNull("valueText") ?: ""
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text(
                        "${store.displayNameFor(fork.strOrNull("writerId"))} edited some of " +
                            "the same lines " +
                            "(${formatAt(fork.timestampMs, fork.intOrNull("tzOffsetMin"))}). " +
                            "Both versions are saved — pick one, or combine them.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        forkText.take(600),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    Row(
                        Modifier.padding(top = 6.dp),
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement
                            .spacedBy(6.dp),
                    ) {
                        Button(onClick = {
                            history.recordEdit(field)
                            field = TextFieldValue(forkText)
                        }) { Text("Use theirs") }
                        Button(onClick = {
                            history.recordEdit(field)
                            field = TextFieldValue(buildString {
                                append(com.eumeter.app.domain.sync.TextMerge.MINE_START).append('\n')
                                append(text).append('\n')
                                append(com.eumeter.app.domain.sync.TextMerge.SEPARATOR).append('\n')
                                append(forkText).append('\n')
                                append(com.eumeter.app.domain.sync.TextMerge.THEIRS_END)
                            })
                        }) { Text("Combine") }
                    }
                }
            }
        }
        val savedTitle = if (headIsCurrent) head?.strOrNull("note") ?: "" else ""
        val canSave = text != current || title.trim() != savedTitle.trim() || buried.isNotEmpty()
        val doSave = {
            Ops.appendStandingVersion(
                store, metric, text,
                parents = listOfNotNull(analysis.currentUid) + analysis.buriedTipUids,
                note = title.trim().takeIf { it.isNotBlank() },
            )
            Unit
        }
        // TODO metrics get a real checklist: ONLY the box ticks (a click on
        // the words must never flip state — same rule as the phone); each
        // tick saves a version immediately. The textarea below stays the
        // full-text escape hatch for edits and reordering.
        if (metric.optString("inputType") == "TODO") {
            val taskLine = remember { Regex("""^(\s*)[-*] \[( ?|x|X)]\s?(.*)$""") }
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    Modifier
                        .padding(10.dp)
                        .heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    val lines = text.lines()
                    lines.forEachIndexed { i, line ->
                        val m = taskLine.matchEntire(line)
                        when {
                            m != null -> {
                                val checked = m.groupValues[2].equals("x", ignoreCase = true)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        if (checked) "☑" else "☐",
                                        style = MaterialTheme.typography.bodyLarge,
                                        modifier = Modifier
                                            .handCursor()
                                            .clickable {
                                                val flipped = m.groupValues[1] + "- [" +
                                                    (if (checked) " " else "x") + "] " +
                                                    m.groupValues[3]
                                                history.recordEdit(field)
                                                field = TextFieldValue(
                                                    lines.toMutableList()
                                                        .also { it[i] = flipped }
                                                        .joinToString("\n"),
                                                )
                                                doSave()
                                            }
                                            .padding(horizontal = 4.dp),
                                    )
                                    Text(
                                        m.groupValues[3],
                                        style = MaterialTheme.typography.bodyMedium,
                                        textDecoration =
                                            if (checked) TextDecoration.LineThrough else null,
                                        color = if (checked) {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        } else MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                            line.startsWith("#") -> Text(
                                line.dropWhile { it == '#' }.trim(),
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
                            )
                            line.isNotBlank() -> Text(
                                line,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        // ── Top row: the phone's own actions, same order ────────────────
        // No metric name here: the list on the left already shows which note
        // is open, and repeating it made the head of this screen say the
        // same word twice before the writing even started.
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Spacer(Modifier.weight(1f))
            // It's all logged anyway — let the user see it from here.
            IconButton(onClick = { showHistory = !showHistory }) {
                Icon(
                    Icons.Outlined.History,
                    contentDescription = "History",
                    tint = if (showHistory) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = { showSource = !showSource }) {
                Icon(
                    Icons.Outlined.DataObject,
                    contentDescription = if (showSource) "Rendered view" else "View source",
                    tint = if (showSource) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // Submit: a quiet icon in this row — an occasional act that must
            // not shout over the writing.
            if (metric.optString("inputType") == "NOTE") {
                IconButton(onClick = { showSubmit = true }) {
                    Icon(
                        Icons.AutoMirrored.Outlined.Send,
                        contentDescription = "Submit",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        // A per-entry TITLE, exactly as on the phone: names THIS period's
        // piece, is logged with every version, and starts fresh after a
        // reset or submit. Deliberately no placeholder — the metric name in
        // the row above already reads as the heading; this quiet line is
        // there for whoever wants a name for the entry itself.
        BasicTextField(
            value = title,
            onValueChange = { title = it },
            singleLine = true,
            textStyle = MaterialTheme.typography.titleLarge.copy(
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
            ),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        )
        NoteFormattingToolbar(
            value = field,
            onValueChange = { field = it },
            history = history,
        )
        OutlinedTextField(
            value = field,
            onValueChange = { next ->
                // Record the PREVIOUS state before it is replaced; the history
                // coalesces bursts of typing into pause-sized steps itself.
                if (next.text != field.text) history.recordEdit(field)
                field = next
            },
            modifier = Modifier.fillMaxWidth().weight(1f)
                .onCommitKey(enabled = canSave, saveStyle = true) { doSave() },
            label = {
                Text(
                    if (showSource) "source  ·  Ctrl+S saves a new version"
                    else "current  ·  Ctrl+S saves a new version",
                )
            },
        )
        Spacer(Modifier.height(8.dp))
        Row {
            Button(
                enabled = canSave,
                onClick = doSave,
            ) { Text("Save as new version") }
            Spacer(Modifier.width(12.dp))
            Text(
                "saving appends — history below stays intact",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp),
            )
        }
        if (showSubmit) {
            SubmitDialog(
                onSubmit = {
                    Ops.submitStandingNote(
                        store, metric, text,
                        parents = listOfNotNull(analysis.currentUid) + analysis.buriedTipUids,
                        note = title.trim().takeIf { it.isNotBlank() },
                    )
                    title = ""
                    showSubmit = false
                },
                onDismiss = { showSubmit = false },
            )
        }
        // History is asked for, not forced — the writing surface is the
        // point of this screen, and the phone keeps versions behind the
        // History button for exactly that reason.
        if (!showHistory) return@Column
        Spacer(Modifier.height(12.dp))
        Text("versions", style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        ScrollableList(Modifier.height(180.dp)) {
            items(versions, key = { row -> row.optString("uid") }) { v: JSONObject ->
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text(
                        formatAt(v.timestampMs, v.intOrNull("tzOffsetMin")),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        (v.strOrNull("valueText") ?: "").take(200),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/**
 * Submit: log what stands and clear the note for the next entry.
 *
 * The phone's wording, because the phone's wording is what the user has
 * learned. Submitting is an append plus a reset boundary — nothing is
 * lost, it just moves into history.
 */
@Composable
private fun SubmitDialog(onSubmit: () -> Unit, onDismiss: () -> Unit) {
    ConfirmDialog(
        title = "Submit",
        body = "Logs the note to history and clears it, ready for the next entry.",
        confirmLabel = "Submit",
        onDismiss = onDismiss,
        onConfirm = onSubmit,
    )
}
