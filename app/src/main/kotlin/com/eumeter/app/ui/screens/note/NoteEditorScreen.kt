@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)
package com.eumeter.app.ui.screens.note

import com.eumeter.look.EuLabel
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material.icons.outlined.DataObject
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.outlined.FormatBold
import androidx.compose.material.icons.outlined.FormatItalic
import androidx.compose.material.icons.outlined.Title
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.eumeter.ui.note.NotePage
import com.eumeter.ui.note.*
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eumeter.app.domain.formatAtRecordedOffset
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.ui.label
import kotlinx.coroutines.launch

/**
 * Full-screen note: ONE always-editable surface, Obsidian/Keep style. Markdown
 * renders in place as you type — checkbox glyphs you can tap, big headings,
 * hidden ** delimiters — and only the line the cursor is on reveals its raw
 * syntax ([LiveMarkdownTransformation]). A top-bar toggle switches to plain
 * source view; a formatting toolbar sits above the keyboard.
 *
 * No save/discard ceremony — edits autosave on keyboard dismiss, page switch,
 * app background, and screen close. Every save is a new metric entry, so
 * history is never lost.
 */
@Composable
fun NoteEditorScreen(
    onBack: () -> Unit,
    /** Follow a [[wiki link]] to another standing note. */
    onOpenNote: (Long) -> Unit = {},
    viewModel: NoteEditorViewModel = hiltViewModel(),
) {
    val metric        by viewModel.metric.collectAsStateWithLifecycle()
    val pages         by viewModel.pages.collectAsStateWithLifecycle()
    val contentLoaded by viewModel.contentLoaded.collectAsStateWithLifecycle()
    val selectedIndex by viewModel.selectedPageIndex.collectAsStateWithLifecycle()
    val ingestBusy    by viewModel.ingestBusy.collectAsStateWithLifecycle()
    val versionTitle  by viewModel.versionTitle.collectAsStateWithLifecycle()
    val versionMode   = viewModel.versionMode

    // Remembered so the editor leaf keeps skipping: a fresh lambda every
    // recomposition would defeat it, which is the trap the desktop editor
    // was full of. The resolve is a suspend DB lookup, so it runs in the
    // VM's scope and navigates only if the note actually exists.
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val followWikiLink: (String) -> Unit = remember(viewModel, onOpenNote) {
        { target ->
            scope.launch {
                viewModel.resolveWikiLink(target)?.let(onOpenNote)
            }
        }
    }

    var showAddPageDialog by remember { mutableStateOf(false) }
    var showSource        by remember { mutableStateOf(false) }
    var showHistory       by remember { mutableStateOf(false) }
    var showSubmitDialog  by remember { mutableStateOf(false) }

    // Autosave on app-switch and on leaving the screen by any route.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) viewModel.saveIfDirty()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.saveIfDirty()
            // An untitled loose note settles on the way out: named from
            // what was written, or deleted if nothing was.
            viewModel.finishUntitled()
        }
    }

    // 112dp clears the pulse bar overlay — but not while the keyboard is up,
    // where it would wedge a dead gap between the toolbar and the keys.
    val imeVisible = WindowInsets.isImeVisible

    // Surface (not a bare Column) so LocalContentColor is onSurface — without
    // it, text renders black-on-black in dark mode.
    //
    // The stand-down notice (below) is an OVERLAY on the editor, not a
    // replacement for it. It used to `return` early and the editor was
    // rebuilt when the ingest finished — every `remember` gone, the caret
    // back at the end of the note, the undo history empty (Jim,
    // 2026-09-21). The editor stays composed underneath; only touches and
    // the keyboard are taken away while the record is being rewritten.
    Box(Modifier.fillMaxSize()) {
    // THE PAGE, a step lighter than the chrome; the ink a step dimmer than
    // the record's off-white — the Obsidian/VS Code pair (ui-core
    // NoteColors), shared with the desktop so both editors are as gentle
    // on the eyes for an hour's writing (Jim, 2026-09-22).
    Surface(modifier = Modifier.fillMaxSize(), color = com.eumeter.ui.theme.notePaperColor()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(bottom = if (imeVisible) 0.dp else 112.dp),
        ) {
            // ── Top bar: Save sits top-right where users expect it; back also
            // saves. Reverting edits is deliberately low-key — an undo icon in
            // the formatting toolbar, never a prominent button where a stray
            // "save" tap would destroy work.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            ) {
                CompactIconButton(
                    icon = Icons.AutoMirrored.Outlined.ArrowBack, label = "Back (saves)",
                    tint = MaterialTheme.colorScheme.onSurface,
                    onClick = { viewModel.saveIfDirty(); onBack() },
                )
                Text(
                    // A past version names its moment beside the note.
                    text       = (metric?.label() ?: "") + (versionTitle?.let { " · $it" } ?: ""),
                    style      = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier   = Modifier.weight(1f).padding(horizontal = 4.dp),
                    maxLines   = 1,
                    overflow   = TextOverflow.Ellipsis,
                )
                // Add a window: another panel onto this note, wherever you like.
                val windowCtx = androidx.compose.ui.platform.LocalContext.current
                val windowDests by viewModel.windowDestinations.collectAsStateWithLifecycle()
                windowDests?.let { dests ->
                    com.eumeter.ui.cabinet.WindowDestinationDialog(
                        title = "Add a window",
                        destinations = dests,
                        onPick = { d ->
                            viewModel.addWindow(d.key) { ok ->
                                android.widget.Toast.makeText(
                                    windowCtx, if (ok) "Window added to ${d.label}" else "Couldn't add the window",
                                    android.widget.Toast.LENGTH_SHORT,
                                ).show()
                            }
                        },
                        onDismiss = { viewModel.closeAddWindow() },
                    )
                }
                if (!versionMode) CompactIconButton(
                    icon = Icons.AutoMirrored.Outlined.OpenInNew, label = "Add a window",
                    onClick = { viewModel.openAddWindow() },
                )
                // FILE IN…: where the note lives, only when asked (Jim: a
                // chip under the title was bulky). The picker names the
                // current place; a loose note's icon is tinted.
                val filing by viewModel.filing.collectAsStateWithLifecycle()
                val fileDests by viewModel.fileDestinations.collectAsStateWithLifecycle()
                val fileCtx = androidx.compose.ui.platform.LocalContext.current
                fileDests?.let { dests ->
                    val toast = { where: String? ->
                        android.widget.Toast.makeText(
                            fileCtx, if (where != null) "Filed in $where" else "Couldn't file the note",
                            android.widget.Toast.LENGTH_SHORT,
                        ).show()
                    }
                    com.eumeter.ui.cabinet.WindowDestinationDialog(
                        title = "File in\u2026",
                        destinations = dests,
                        blurb = "Now in ${filing?.text ?: "Home"}. Its tile moves with it; any windows stay where they are.",
                        newDrawerHint = "name a cabinet to make",
                        onPick = { d -> viewModel.fileAt(d.key) { toast(it) } },
                        onPickNewDrawer = { parent, name -> viewModel.fileAt(parent.key, name) { toast(it) } },
                        onRename = if (viewModel.isUntitled) { name -> viewModel.renameUntitled(name) } else null,
                        onDismiss = { viewModel.closeFileIn() },
                    )
                }
                if (!versionMode) CompactIconButton(
                    icon = Icons.Outlined.FolderOpen, label = "File in\u2026",
                    tint = if (filing?.loose == true) MaterialTheme.colorScheme.tertiary
                           else MaterialTheme.colorScheme.onSurfaceVariant,
                    onClick = { viewModel.openFileIn() },
                )
                // It's all logged anyway — let the user see it from here:
                // edit versions AND submit history (resets = auto-submits).
                CompactIconButton(
                    icon = Icons.Outlined.History, label = "History",
                    onClick = { viewModel.loadHistory(); showHistory = true },
                )
                // "View source" and "Add page" live on the formatting bar
                // below (Jim, 2026-10-26: the top row "has so many buttons
                // it covers the whole name even of a short name").
                // Submit: a quiet icon IN THIS ROW, next to Save (Jim) —
                // an occasional act that must not shout over the writing.
                // A past version was submitted already: no Submit there.
                if (metric?.inputType == com.eumeter.app.domain.model.Metric.InputType.NOTE && !versionMode) {
                    CompactIconButton(
                        icon = Icons.AutoMirrored.Outlined.Send, label = "Submit",
                        onClick = { showSubmitDialog = true },
                    )
                }
                // DISCARD, for an untitled note: the explicit way out for the
                // nervous (Jim). Leaving it empty already discards; this
                // does it on purpose, text or not.
                // A red bin, not a word: the "Discard" label was the child
                // that squashed Save on a phone-width row (Jim); the icon
                // says the same thing in 36dp and names itself on long press.
                // WITH WORDS IN IT, the bin asks first — the same ask every
                // other note's delete has: a mis-tap must not lose the words.
                // An empty one has nothing to lose and goes at once.
                var askDiscard by remember { mutableStateOf(false) }
                if (com.eumeter.app.domain.model.Filing.isUntitled(metric?.config) && !versionMode) {
                    CompactIconButton(
                        icon = Icons.Outlined.Delete, label = "Discard",
                        tint = MaterialTheme.colorScheme.error,
                        onClick = {
                            if (pages.any { it.content.isNotBlank() }) askDiscard = true
                            else { viewModel.discardUntitled(); onBack() }
                        },
                    )
                }
                if (askDiscard) {
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { askDiscard = false },
                        title = { Text("Discard this note?") },
                        text = { Text("What you wrote here is not kept anywhere else.") },
                        confirmButton = {
                            androidx.compose.material3.TextButton(onClick = { askDiscard = false; viewModel.discardUntitled(); onBack() }) {
                                Text("Discard", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            }
                        },
                        dismissButton = { androidx.compose.material3.TextButton(onClick = { askDiscard = false }) { EuLabel("Keep writing") } },
                    )
                }
                // DELETE, for every other note (Jim, 2026-10-26: "nowhere
                // can I just press delete"): the ask, then the archive —
                // every word and version kept, back from Manage › Archived.
                var askDelete by remember { mutableStateOf(false) }
                if (metric != null && !com.eumeter.app.domain.model.Filing.isUntitled(metric?.config) && !versionMode) {
                    CompactIconButton(
                        icon = Icons.Outlined.Delete, label = "Delete\u2026",
                        tint = MaterialTheme.colorScheme.error,
                        onClick = { askDelete = true },
                    )
                }
                if (askDelete) {
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { askDelete = false },
                        title = { Text("Delete \u201C${metric?.name ?: "this note"}\u201D?") },
                        text = { Text("It goes to the archive: every word and every version is kept, and Manage \u203A Archived brings it back to where it was.") },
                        confirmButton = {
                            androidx.compose.material3.TextButton(onClick = { askDelete = false; viewModel.archiveNote(); onBack() }) {
                                Text("Delete", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            }
                        },
                        dismissButton = { androidx.compose.material3.TextButton(onClick = { askDelete = false }) { EuLabel("Cancel") } },
                    )
                }
                // SAVE MUST NEVER BE SQUASHED. Seven 48dp icon buttons plus
                // the title left this last child whatever was left of the
                // row, and "Save" wrapped into a smear (Jim). The icons
                // above are compact for that reason; the label itself is
                // held to one line so it can only ever be roomy or absent.
                LabelTooltip("Save") {
                    FilledTonalButton(
                        onClick = { viewModel.saveIfDirty(explicit = true); onBack() },
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
                    ) {
                        Text("Save", maxLines = 1, softWrap = false)
                    }
                }
            }

            HorizontalDivider()

            // ── The entry's TITLE — part of the note itself, always visible
            // and editable in place (it used to hide behind the tags button,
            // where nobody could find it). Names THIS period's piece; logged
            // with every version and fresh after a reset or submit.
            val entryName by viewModel.entryName.collectAsStateWithLifecycle()
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier          = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, top = 2.dp, bottom = 2.dp),
            ) {
                BasicTextField(
                    value         = entryName ?: "",
                    onValueChange = { viewModel.setEntryName(it) },
                    singleLine    = true,
                    textStyle     = MaterialTheme.typography.titleLarge.copy(
                        color      = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    cursorBrush   = SolidColor(MaterialTheme.colorScheme.primary),
                    // Deliberately NO placeholder: the metric name above already
                    // serves visually as a title; this quiet space is there for
                    // whoever wants a per-entry one, without shouting about it.
                    modifier      = Modifier.weight(1f).padding(vertical = 2.dp),
                )
            }

            // ── Page tabs (only shown when multiple pages exist) ─────────────
            if (pages.size > 1) {
                ScrollableTabRow(
                    selectedTabIndex = selectedIndex.coerceIn(0, pages.lastIndex),
                    edgePadding = 0.dp,
                ) {
                    pages.forEachIndexed { idx, page ->
                        Tab(
                            selected = idx == selectedIndex,
                            onClick  = { viewModel.selectPage(idx) },
                            text     = {
                                Text(
                                    text     = page.name.ifBlank { metric?.label() ?: "Notes" },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                    }
                }
            }

            // ── Another device in a session (docs/SESSIONS_ACROSS_DEVICES.md) ──
            // Asked once, quietly; the editor stays usable beneath it.
            val elsewhereAsk by viewModel.elsewhere.collectAsStateWithLifecycle()
            val elsewhereSyncing by viewModel.elsewhereSyncing.collectAsStateWithLifecycle()
            if (!versionMode) elsewhereAsk?.let { ask ->
                com.eumeter.ui.note.NoteElsewhereStrip(
                    text = ask.text,
                    syncing = elsewhereSyncing,
                    onSyncFirst = { viewModel.elsewhereSyncFirst() },
                    onOpenHere = { viewModel.elsewhereOpenHere() },
                    onNewPage = { viewModel.saveIfDirty(); viewModel.elsewhereNewPage(onOpenNote) },
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            // ── Joined pages: a note and its pages, shown together ──────────
            val joined by viewModel.joined.collectAsStateWithLifecycle()
            if (!versionMode) com.eumeter.ui.note.JoinedPagesStrip(
                joinedToName = joined.joinedTo?.second,
                onOpenOriginal = joined.joinedTo?.let { (id, _) -> { viewModel.saveIfDirty(); onOpenNote(id) } },
                pages = joined.pages.map { (id, name) -> id.toString() to name },
                onOpenPage = { id -> viewModel.saveIfDirty(); id.toLongOrNull()?.let(onOpenNote) },
                onMergeIn = { id -> id.toLongOrNull()?.let { viewModel.mergeInJoined(it) } },
                modifier = Modifier.padding(horizontal = 16.dp),
            )

            // ── Concurrent-edit fork banner ──────────────────────────────────
            // A parallel version from another device exists that this text
            // does NOT include (VersionGraph). Shown until the next save,
            // which records it as reviewed. Never silent, never blocking.
            // A merge just happened: say so, briefly. The text changing under
            // the user with no explanation would be worse than the manual
            // work it replaced — they should know their note absorbed
            // someone else's edits, and that both are in the history.
            val autoMergedAt by viewModel.autoMergedAt.collectAsStateWithLifecycle()
            var mergeNoticeVisible by remember { mutableStateOf(false) }
            LaunchedEffect(autoMergedAt) {
                if (autoMergedAt > 0L) {
                    mergeNoticeVisible = true
                    kotlinx.coroutines.delay(6_000)
                    mergeNoticeVisible = false
                }
            }
            if (mergeNoticeVisible) {
                // Quiet by design: a merge that worked is not an event to
                // celebrate, just something the user should know happened.
                androidx.compose.material3.Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 4.dp)) {
                        androidx.compose.foundation.layout.Box(Modifier.weight(1f), propagateMinConstraints = true) { SelectionContainer {
                            Text(
                                text = "Merged with another device's edits — both versions " +
                                    "are kept in history.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(12.dp),
                            )
                        } }
                        androidx.compose.material3.IconButton(onClick = { mergeNoticeVisible = false }, modifier = Modifier.size(28.dp)) {
                            androidx.compose.material3.Icon(
                                Icons.Outlined.Close, contentDescription = "Dismiss",
                                modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // ── Two readings of the same lines ───────────────────────────────
            // NOT an error: someone else wrote where you wrote, and only a
            // person can say which reading is right. Styled like every other
            // informational surface in the app — a normal decision, not an
            // alarm — with the three ordinary answers offered directly.
            val forkVersions by viewModel.forks.collectAsStateWithLifecycle()

            // ── Picking what the note should keep ────────────────────────
            // The alternative to writing both versions into the document and
            // making the user delete half of it. Each run of lines only one
            // side has is a tick; the note is saved as exactly what is
            // ticked, so no merge bookkeeping ever lands in the prose.
            val pick by viewModel.picking.collectAsStateWithLifecycle()
            // The review itself lives in the document slot below (MergeReviewView).
            // Forks put aside for this sitting (✕): the record still holds
            // them, and the banner returns when a new fork arrives.
            var dismissedForks by remember { mutableStateOf<Set<String>>(emptySet()) }
            if (pick == null) forkVersions.filter { it.uid !in dismissedForks }.forEach { fork ->
                var expanded by remember(fork.uid) { mutableStateOf(false) }
                androidx.compose.material3.Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Row(Modifier.fillMaxWidth()) {
                            Spacer(Modifier.weight(1f))
                            androidx.compose.material3.IconButton(onClick = { dismissedForks = dismissedForks + fork.uid }, modifier = Modifier.size(28.dp)) {
                            androidx.compose.material3.Icon(
                                Icons.Outlined.Close, contentDescription = "Dismiss",
                                modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        }
                        // WHO and WHEN, not "yours" and "theirs". These are
                        // usually the same person's own two devices, so the
                        // only facts that identify a version are where it
                        // was written and at what time.
                        val whenText = remember(fork.timestamp) {
                            runCatching {
                                java.text.SimpleDateFormat(
                                    "d MMM, HH:mm", java.util.Locale.getDefault(),
                                ).format(java.util.Date(fork.timestamp))
                            }.getOrDefault("")
                        }
                        // COPYABLE — the other version is the person's own
                        // text too; a tap still expands it.
                        SelectionContainer {
                            Column {
                                // WHAT IT DOES, in words, before what it
                                // says. An excerpt of the other version told
                                // the reader nothing about the difference;
                                // "adds 3 lines and removes 12" does. The
                                // full text stays a tap away below.
                                Text(
                                    text = buildString {
                                        append("Two versions of this note. The one shown was ")
                                        append("written on ${fork.mineWho}; another was written on ")
                                        append("${fork.theirsWho} at $whenText")
                                        if (fork.summary.isNotBlank()) append(" — it ${fork.summary}")
                                        append(". The parts that don't clash merge on their own; ")
                                        append("the rest is yours to pick. Both stay in history.")
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = fork.text,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = if (expanded) Int.MAX_VALUE else 4,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .padding(top = 6.dp)
                                        .clickable { expanded = !expanded },
                                )
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(top = 4.dp)
                                .horizontalScroll(rememberScrollState()),
                        ) {
                            // PICK WHAT TO KEEP FIRST — the default answer
                            // (Jim, 2026-10-09: "always default to pick
                            // what to keep. Always.").
                            androidx.compose.material3.FilledTonalButton(onClick = { viewModel.openForkPicker(fork) }) {
                                Text("Pick what to keep",
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            }
                            TextButton(onClick = { viewModel.resolveForkTakeTheirs(fork) }) {
                                Text(
                                    "Keep ${fork.theirsWho}'s",
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                                )
                            }
                            TextButton(onClick = { viewModel.resolveForkKeepMine(fork) }) {
                                Text("Keep ${fork.mineWho}'s", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            // ── The document ─────────────────────────────────────────────────
            val currentPage = pages.getOrNull(selectedIndex) ?: NotePage("", "")
            var showTagPicker by remember { mutableStateOf(false) }
            val periodTags by viewModel.periodTags.collectAsStateWithLifecycle()
            val tagNames   by viewModel.availableTagNames.collectAsStateWithLifecycle()
            if (showTagPicker) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    com.eumeter.app.ui.components.TagPickerSection(
                        onCreateTag   = { viewModel.addTag(it) },
                        currentTags   = periodTags,
                        availableTags = tagNames,
                        onTagsChanged = { viewModel.setPeriodTags(it) },
                    )
                    Text(
                        text  = "Tags ride this period's note — they log with it at the next reset, then clear.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    )
                }
            }
            // REVIEWING A FORK: the note itself, with the changes shown in
            // it — green added, red removed, amber rewritten, undo/redo on
            // each — in place of the editor, not a dialog over it.
            val review = pick
            if (review != null) {
                com.eumeter.ui.note.MergeReviewView(
                    pieces = review.pieces,
                    threeWay = review.fork.baseText != null,
                    mineWho = review.fork.mineWho,
                    theirsWho = review.fork.theirsWho,
                    mineIsSelf = review.fork.mineIsSelf,
                    theirsIsSelf = review.fork.theirsIsSelf,
                    textStyle = MaterialTheme.typography.bodyLarge,
                    onAccept = { viewModel.acceptPiece(it) },
                    onReject = { viewModel.rejectPiece(it) },
                    onReopen = { viewModel.reopenPiece(it) },
                    onEdit = { i, t -> viewModel.editPiece(i, t) },
                    onAcceptAll = { viewModel.pickMerged() },
                    onKeepEverything = { viewModel.pickAll() },
                    onOnlyMine = { viewModel.pickSide(mine = true) },
                    onOnlyTheirs = { viewModel.pickSide(mine = false) },
                    onDone = { viewModel.commitPicking() },
                    onCancel = { viewModel.cancelPicking() },
                    modifier = Modifier.weight(1f),
                )
            } else NoteLiveEditor(
                content         = currentPage.content,
                pageKey         = selectedIndex,
                foldKey         = "${metric?.id ?: 0L}:$selectedIndex",
                showSource      = showSource,
                onContentChange = viewModel::updateCurrentPage,
                onFollowWikiLink = followWikiLink,
                // Don't grab focus until the page content has actually loaded —
                // focusing against the placeholder page skipped the
                // scroll-to-end entirely (empty text at effect time).
                contentLoaded   = contentLoaded,
                onToggleTags    = { showTagPicker = !showTagPicker },
                onToggleSource  = { showSource = !showSource },
                onAddPage       = { showAddPageDialog = true },
                modifier        = Modifier.weight(1f),
            )
        }
    }
    // ── STAND DOWN WHILE THE RECORD IS BEING REWRITTEN ──────────────────
    // A big ingest replaces rows wholesale; text typed into an editor over
    // it can be overwritten by the version that lands. Rather than take an
    // edit we might lose (2026-09-10), say plainly what is happening and
    // come back by ourselves when it is done — no action needed, and no
    // pretending the app is ready when it is not.
    if (ingestBusy) {
        IngestStandDown(
            body = "Your notes open again the moment it lands. Nothing is lost — " +
                "this waits so an edit made now can't be overwritten by what " +
                "is being applied.",
            onBack = onBack,
        )
    }
    } // end Box

    // ── Submit dialog: logs & clears. With multiple pages the intent is
    // ambiguous — ask which; with one page just confirm.
    if (showSubmitDialog) {
        val multi = pages.size > 1
        AlertDialog(
            onDismissRequest = { showSubmitDialog = false },
            title            = { Text("Submit") },
            text             = {
                Text(
                    if (multi)
                        "Logs the note to history and clears it, ready for the next entry — the same thing a period reset does by itself, done now. Submit just this page, or all pages?"
                    else
                        "Logs the note to history and clears it, ready for the next entry — the same thing a period reset does by itself, done now.",
                )
            },
            confirmButton    = {
                if (multi) {
                    TextButton(onClick = { viewModel.submit(selectedIndex); showSubmitDialog = false }) {
                        EuLabel("This page")
                    }
                    TextButton(onClick = { viewModel.submit(null); showSubmitDialog = false }) {
                        EuLabel("All pages")
                    }
                } else {
                    FilledTonalButton(onClick = { viewModel.submit(null); showSubmitDialog = false }) {
                        EuLabel("Submit")
                    }
                }
            },
            dismissButton    = { TextButton(onClick = { showSubmitDialog = false }) { EuLabel("Cancel") } },
        )
    }

    // ── History: everything is logged — show it. The Submits view pairs each
    // boundary row (manual submit or period reset, which is an automatic
    // submit) with the content that stood at it; All edits is every version.
    if (showHistory) {
        val history by viewModel.history.collectAsStateWithLifecycle()
        // ALL EDITS FIRST: the versions are what people come here for;
        // submits are the rarer question (Jim, 2026-09-21). Chip order
        // is unchanged.
        var showSubmits by remember { mutableStateOf(false) }
        var openText by remember { mutableStateOf<Triple<String, String, MetricEntry>?>(null) }
        AlertDialog(
            onDismissRequest = { showHistory = false },
            title            = { Text("History") },
            text             = {
                Column {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = showSubmits,
                            onClick  = { showSubmits = true },
                            label    = { EuLabel("Submits") },
                        )
                        FilterChip(
                            selected = !showSubmits,
                            onClick  = { showSubmits = false },
                            label    = { EuLabel("All edits") },
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    val entries = history
                    if (entries == null) {
                        SelectionContainer { Text("Loading…", style = MaterialTheme.typography.bodySmall) }
                    } else {
                        val rows: List<Triple<MetricEntry, String, String>> = if (showSubmits) {
                            entries.filter { it.isReset }.map { r ->
                                val content = entries.firstOrNull {
                                    !it.isReset && it.timestamp < r.timestamp && !it.valueText.isNullOrBlank()
                                }?.valueText.orEmpty()
                                Triple(
                                    r,
                                    if (r.note == "submit") "Submitted" else "Auto-submit · reset",
                                    content,
                                )
                            }
                        } else {
                            entries.filter { !it.isReset }.map { e ->
                                Triple(e, e.note?.takeIf { it.isNotBlank() } ?: "", e.valueText.orEmpty())
                            }
                        }
                        if (rows.isEmpty()) {
                            SelectionContainer {
                                Text(
                                    text  = if (showSubmits)
                                        "No submits yet — the Submit button and period resets land here."
                                    else "No saved versions yet.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                            items(rows, key = { it.first.id }) { (entry, rowLabel, content) ->
                                val dateStr = formatAtRecordedOffset(entry.timestamp, entry.tzOffsetMin)
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            openText = Triple(
                                                if (rowLabel.isBlank()) dateStr else "$rowLabel · $dateStr",
                                                content, entry,
                                            )
                                        }
                                        .padding(vertical = 6.dp),
                                ) {
                                    // COPYABLE (long press); a tap still opens.
                                    SelectionContainer {
                                        Column {
                                            Text(
                                                text  = if (rowLabel.isBlank()) dateStr else "$dateStr · $rowLabel",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                            Text(
                                                text     = content.lineSequence().firstOrNull { it.isNotBlank() }
                                                    ?: "(empty)",
                                                style    = MaterialTheme.typography.bodySmall,
                                                color    = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
                                )
                            }
                        }
                    }
                }
            },
            confirmButton    = { TextButton(onClick = { showHistory = false }) { EuLabel("Close") } },
        )
        openText?.let { (titleStr, content, entry) ->
            // A MERGE can be reviewed again: it lists both tips as parents,
            // so the whole screen — both sides, the base, every hunk — is
            // rebuilt from the record, and a new ruling saves on top.
            val isMerge = com.eumeter.app.domain.sync.VersionGraph
                .parentsOf(entry.basedOnUids).size >= 2
            AlertDialog(
                onDismissRequest = { openText = null },
                title            = { Text(titleStr, style = MaterialTheme.typography.titleSmall) },
                text             = {
                    // COPYABLE — every version is the person's own text.
                    SelectionContainer {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            Text(
                                text  = content.ifBlank { "(empty)" },
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                },
                // RESTORE: this version becomes the text again, saved as a
                // new version on top (history is never rewritten).
                confirmButton    = {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (isMerge) {
                            TextButton(onClick = {
                                viewModel.reopenReview(entry); openText = null; showHistory = false
                            }) { EuLabel("Re-review merge") }
                        }
                        TextButton(
                            enabled = content.isNotBlank(),
                            onClick = { viewModel.restoreVersion(content); openText = null; showHistory = false },
                        ) { EuLabel("Restore this version") }
                    }
                },
                dismissButton    = { TextButton(onClick = { openText = null }) { EuLabel("Close") } },
            )
        }
    }

    // ── Add page dialog ───────────────────────────────────────────────────────
    if (showAddPageDialog) {
        var newPageName by remember { mutableStateOf("") }
        val focusRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) { focusRequester.requestFocus() }
        AlertDialog(
            onDismissRequest = { showAddPageDialog = false },
            title            = { Text("New page") },
            text             = {
                OutlinedTextField(
                    value         = newPageName,
                    onValueChange = { newPageName = it },
                    singleLine    = true,
                    placeholder   = { Text("Page name") },
                    modifier      = Modifier.fillMaxWidth().focusRequester(focusRequester),
                )
            },
            confirmButton    = {
                FilledTonalButton(
                    onClick  = {
                        if (newPageName.isNotBlank()) {
                            viewModel.addPage(newPageName)
                            showAddPageDialog = false
                        }
                    },
                    enabled  = newPageName.isNotBlank(),
                ) { EuLabel("Add") }
            },
            dismissButton    = {
                TextButton(onClick = { showAddPageDialog = false }) { EuLabel("Cancel") }
            },
        )
    }
}

// ── The live editor ───────────────────────────────────────────────────────────

/** Which lines of a note are collapsed — a VIEW state, kept on this device
 *  only (like the caret), never synced. Same rule as the desktop's Prefs. */
private object NoteFoldPrefs {
    private fun prefs(context: android.content.Context) =
        context.getSharedPreferences("note_folds", android.content.Context.MODE_PRIVATE)
    fun load(context: android.content.Context, key: String): Set<String> =
        prefs(context).getString(key, null).orEmpty()
            .split('\u001f').filter { it.isNotBlank() }.toSet()
    fun save(context: android.content.Context, key: String, keys: Set<String>) {
        prefs(context).edit().apply {
            if (keys.isEmpty()) remove(key) else putString(key, keys.joinToString("\u001f"))
        }.apply()
    }
}

/** Where the caret (and the scroll) last stood in a note, on THIS device —
 *  the desktop's Prefs.noteCaret, as SharedPreferences. Null = never opened
 *  here, so the editor opens at the end. Device-local like the folds: where
 *  you were reading is a view, never synced. Keyed like the folds
 *  (metricId:page). */
private object NoteCaretPrefs {
    private fun prefs(context: android.content.Context) =
        context.getSharedPreferences("note_carets", android.content.Context.MODE_PRIVATE)
    fun load(context: android.content.Context, key: String): Pair<Int, Int>? {
        val raw = prefs(context).getString(key, null) ?: return null
        val parts = raw.split(':')
        val caret = parts.getOrNull(0)?.toIntOrNull() ?: return null
        val scroll = parts.getOrNull(1)?.toIntOrNull() ?: 0
        return caret to scroll
    }
    fun save(context: android.content.Context, key: String, caret: Int, scroll: Int) {
        prefs(context).edit().putString(key, "$caret:$scroll").apply()
    }
}

@Composable
private fun NoteLiveEditor(
    content: String,
    pageKey: Int,
    /** Identity for this device's fold state (and caret): the note's uid and page. */
    foldKey: String,
    showSource: Boolean,
    onContentChange: (String) -> Unit,
    contentLoaded: Boolean,
    onToggleTags: () -> Unit = {},
    /** Follow a [[wiki link]] by its target text. */
    onFollowWikiLink: (String) -> Unit = {},
    /** Rendered ⇄ source, and a new page — on the bar, off the title row. */
    onToggleSource: () -> Unit = {},
    onAddPage: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var fieldValue by remember(pageKey) { mutableStateOf(TextFieldValue(content)) }
    val history = remember(pageKey) { NoteEditHistory() }
    // Resync ONLY on genuinely external content changes (the async initial
    // load, mainly). Our own edits round-trip through the VM and arrive equal
    // to what we already hold, so typing is never clobbered.
    // KEEPS THE CARET (the desktop's setDoc rule). Rebuilding the field
    // from a bare string threw the selection away, which the text field
    // renders as caret-to-the-end: an auto-merge, a reload after sync, or
    // the round-trip after this editor's own save yanked the cursor to
    // the bottom mid-sentence (Jim, 2026-09-21). The text may be
    // replaced wholesale; the place in it survives, clamped to the new
    // length. Undo history is kept too: what stood before the reload is
    // recorded as a step, so undo can bring it back — the same thing the
    // desktop does before it merges. (A blank editor filling on first
    // load records nothing; there is nothing to go back to.)
    var lastSeenContent by remember(pageKey) { mutableStateOf(content) }
    if (content != lastSeenContent) {
        lastSeenContent = content
        if (content != fieldValue.text) {
            if (fieldValue.text.isNotEmpty()) history.recordEdit(fieldValue)
            val keep = fieldValue.selection
            fieldValue = TextFieldValue(
                content,
                TextRange(
                    keep.start.coerceIn(0, content.length),
                    keep.end.coerceIn(0, content.length),
                ),
            )
        }
    }

    fun applyEdit(new: TextFieldValue) {
        if (new.text != fieldValue.text) history.recordEdit(fieldValue)
        fieldValue = new
        onContentChange(new.text)
    }

    var isFocused by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val colors = MaterialTheme.colorScheme
    val linkContext = androidx.compose.ui.platform.LocalContext.current
    /**
     * Follow a tapped link. A URL goes to the browser; a [[wiki link]] is
     * resolved against this record by the name it shows and opens that note
     * as its own destination, so back returns here. A link naming a note
     * that was never imported resolves to nothing and stays inert — the
     * honest result, rather than navigation that goes somewhere wrong.
     */
    val onFollowLink: (com.eumeter.ui.note.LinkHit) -> Unit = { link ->
        if (link.isWiki) onFollowWikiLink(link.target)
        else runCatching {
            linkContext.startActivity(
                android.content.Intent(
                    android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse(link.target),
                ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }


    // Obsidian-style reveal: the line(s) the cursor touches show raw syntax.
    // ONLY while the selection is collapsed: revealing raw markdown mid-drag
    // swaps the visual transformation and shifts glyph positions under the
    // user's fingers, which broke selecting large chunks of text. With an
    // active selection the rendered view stays frozen, so handles track
    // reliably across any span — including select-all.
    val revealRange: IntRange? = if (isFocused && !showSource && fieldValue.selection.collapsed) {
        val text = fieldValue.text
        val sel = fieldValue.selection
        val start = if (sel.min == 0) 0 else text.lastIndexOf('\n', sel.min - 1) + 1
        val end = text.indexOf('\n', sel.max).let { if (it == -1) text.length else it }
        start..end
    } else null
    val caretRange: IntRange? = fieldValue.selection.let { it.min..it.max }

    // COLLAPSED BULLETS AND HEADINGS — the desktop's folds, on the phone
    // too (Jim: "on both mobile and desktop"). Restored for this note and
    // page on this device, saved whenever they change.
    val foldContext = androidx.compose.ui.platform.LocalContext.current
    var foldedKeys by remember(foldKey) { mutableStateOf(NoteFoldPrefs.load(foldContext, foldKey)) }
    // A fold never hides where you are typing: whenever the selection
    // reaches into a folded range, that fold opens (shared rule).
    LaunchedEffect(fieldValue.selection, fieldValue.text, foldedKeys) {
        val opened = com.eumeter.ui.note.foldsToOpen(
            fieldValue.text, fieldValue.selection.min..fieldValue.selection.max, foldedKeys,
        )
        if (opened.isNotEmpty()) {
            foldedKeys = foldedKeys - opened
            NoteFoldPrefs.save(foldContext, foldKey, foldedKeys)
        }
    }
    fun toggleFoldAt(lineIdx: Int) {
        val (keys, sel) = com.eumeter.ui.note.toggleFold(
            fieldValue.text, fieldValue.selection.min..fieldValue.selection.max, lineIdx, foldedKeys,
        )
        if (sel.first != fieldValue.selection.min || sel.last != fieldValue.selection.max) {
            fieldValue = fieldValue.copy(selection = TextRange(sel.first, sel.last))
        }
        foldedKeys = keys
        NoteFoldPrefs.save(foldContext, foldKey, foldedKeys)
    }

    val renderedRef = remember { RenderedMarkdownRef() }
    val editorTextStyle = MaterialTheme.typography.bodyLarge.copy(
        color = com.eumeter.ui.theme.noteInkColor(),
        // Per-line height must follow the font (headings render
        // large in place); a fixed paragraph lineHeight clips them.
        lineHeight = TextUnit.Unspecified,
    )
    // HANGING INDENTS (shared renderer): the width of each line's prefix in
    // the font on screen, measured once per distinct prefix and cached.
    val prefixDensity = androidx.compose.ui.platform.LocalDensity.current
    val prefixMeasurer = androidx.compose.ui.text.rememberTextMeasurer()
    val prefixCache = remember(editorTextStyle, prefixDensity) {
        HashMap<androidx.compose.ui.text.AnnotatedString, Float>()
    }
    val prefixWidthSp: (androidx.compose.ui.text.AnnotatedString) -> Float = remember(prefixCache) {
        { prefix ->
            prefixCache.getOrPut(prefix) {
                with(prefixDensity) {
                    prefixMeasurer.measure(prefix, editorTextStyle, softWrap = false).size.width.toSp().value
                }
            }
        }
    }
    val transformation = remember(showSource, revealRange, caretRange, foldedKeys, prefixWidthSp, colors.primary, colors.onSurface, colors.surfaceVariant) {
        if (showSource) {
            renderedRef.value = null
            MarkdownTransformation(colors.primary, colors.onSurface, colors.surfaceVariant)
        } else {
            LiveMarkdownTransformation(
                colors.primary, colors.onSurface, colors.surfaceVariant, revealRange,
                // The caret itself: a line's bullet or checkbox reveals only
                // when the caret is IN it, the way Obsidian does it.
                caretRange = caretRange,
                foldedKeys = foldedKeys,
                prefixWidthSp = prefixWidthSp,
            ) { renderedRef.value = it }
        }
    }

    var layoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }
    // A tap whose layout answer is one line too far (caretOffsetForTap):
    // (where the field will put the caret → where it belongs), applied
    // when the field reports that placement, then forgotten.
    var pendingCaretFix by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val scrollState = rememberScrollState()
    val editorDensity = androidx.compose.ui.platform.LocalDensity.current
    var editorViewportPx by remember { mutableStateOf(0) }
    // Where the TEXT BOX sits on screen, and the scrolling column's own
    // coordinates — so a tap outside the field can be judged against the
    // text: beside a line, or below the last one.
    // The FIELD's own coordinates, never its bounds in the root: those are
    // CLIPPED to the scrolled viewport, so in a note scrolled past its first
    // screen the field's top read as the viewport's top and every tap beside
    // or just under the text was looked up a scroll-distance too high — the
    // caret landed at a "random" line near the top (Jim, 2026-11-17).
    var fieldCoords by remember { mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null) }
    var columnCoords by remember { mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null) }
    /** The fold on [line] whose target (arrow, indent, bullet) covers [x]. */
    fun foldUnder(layout: TextLayoutResult, rendered: com.eumeter.ui.note.RenderedMarkdown, x: Float, line: Int): com.eumeter.ui.note.FoldHit? {
        val len = layout.layoutInput.text.length
        val slack = with(editorDensity) { 12.dp.toPx() }
        return rendered.folds.firstOrNull { f ->
            f.transStart < len && layout.getLineForOffset(f.transStart) == line &&
                x <= layout.getHorizontalPosition(
                    rendered.mapping.originalToTransformed(f.origProseStart).coerceIn(0, len), true,
                ) + slack
        }
    }
    fun lineIndexOf(fold: com.eumeter.ui.note.FoldHit): Int =
        fieldValue.text.take(fold.origLineStart.coerceIn(0, fieldValue.text.length)).count { it == '\n' }
    // Opening a note (or switching pages) starts writing immediately:
    // keyboard up, and the cursor WHERE YOU LEFT OFF (the desktop's rule).
    // A note opened fresh on this device lands at the end, the usual place
    // to continue; one opened here before lands where the caret last
    // stood, scrolled to where you were reading — clamped to the text as
    // it is now, so a shorter note lands at the closest place that still
    // exists, and a blank one at its start (which is its end). Remembered
    // per note and page, on this device only (a caret is a view, like a
    // fold — never synced).
    var openedThisPage by remember(pageKey) { mutableStateOf(false) }
    var openPinActive  by remember(pageKey) { mutableStateOf(false) }
    val imeNowVisible  by rememberUpdatedState(WindowInsets.isImeVisible)
    var rememberedScroll by remember(pageKey) { mutableStateOf<Int?>(null) }
    LaunchedEffect(contentLoaded, pageKey) {
        if (!contentLoaded || openedThisPage) return@LaunchedEffect
        openedThisPage = true
        val remembered = NoteCaretPrefs.load(foldContext, foldKey)
        rememberedScroll = remembered?.second
        // Landing is not reaching: a caret that would fall inside a fold
        // lands on the fold's line, and the fold stays shut (shared rule).
        val caret = com.eumeter.ui.note.caretClearOfFolds(
            fieldValue.text,
            remembered?.first?.coerceIn(0, fieldValue.text.length) ?: fieldValue.text.length,
            foldedKeys,
        )
        fieldValue = fieldValue.copy(selection = TextRange(caret))
        focusRequester.requestFocus()
        keyboard?.show()
        if (fieldValue.text.isNotEmpty()) {
            // Keep the document end pinned into view until the IME has landed
            // AND the layout has stopped moving (hard cap as a safety net).
            // Any touch cancels the pin immediately (see pointerInput below) so
            // a quick tap into the text is never fought over — the field's own
            // bring-cursor-into-view then owns visibility for that tap.
            openPinActive = true
            val start   = withFrameMillis { it }
            var lastMax = -1
            var stable  = 0L
            var lastT   = start
            while (openPinActive) {
                val t = withFrameMillis { it }
                if (t - start > 2_000) break
                if (scrollState.maxValue != lastMax) {
                    lastMax = scrollState.maxValue
                    stable  = 0L
                } else if (imeNowVisible) {
                    stable += t - lastT
                    if (stable > 300) break
                }
                lastT = t
                // Pin the CURSOR just above the keyboard — not maxValue: the
                // field's height can exceed its text, so scrolling to the
                // bottom overshot into blank space with the cursor stranded
                // at the top of the viewport. Same math as the typing
                // follower below. A remembered scroll is honoured as long
                // as the caret stays on screen; the caret wins otherwise.
                val cursor = layoutResult?.let { layout ->
                    val offset = runCatching {
                        renderedRef.value?.mapping?.originalToTransformed(fieldValue.selection.end)
                    }.getOrNull() ?: fieldValue.selection.end
                    runCatching { layout.getCursorRect(offset.coerceIn(0, layout.layoutInput.text.length)) }.getOrNull()
                }
                val pinTarget = cursor?.let { rect ->
                    with(editorDensity) {
                        (rect.bottom + 12.dp.toPx() + 48.dp.toPx() - editorViewportPx).toInt()
                    }
                } ?: scrollState.maxValue
                val cursorTopMax = cursor?.let { rect ->
                    with(editorDensity) { (rect.top + 12.dp.toPx() - 48.dp.toPx()).toInt() }
                } ?: Int.MAX_VALUE
                val target = (rememberedScroll ?: pinTarget).coerceAtLeast(pinTarget).coerceAtMost(cursorTopMax)
                scrollState.scrollTo(target.coerceIn(0, scrollState.maxValue))
            }
            openPinActive = false
        }
    }
    // Remember where the caret and the page are, a beat after they settle
    // (the desktop's 400 ms) — and on the way out, whatever stood last —
    // so the next open of this note lands here. Nothing is written before
    // the restore above has run: a save fired off the placeholder value
    // would overwrite the remembered place with 0.
    LaunchedEffect(fieldValue.selection, scrollState.value) {
        if (!openedThisPage || openPinActive) return@LaunchedEffect
        kotlinx.coroutines.delay(400)
        NoteCaretPrefs.save(foldContext, foldKey, fieldValue.selection.end, scrollState.value)
    }
    DisposableEffect(foldKey) {
        onDispose {
            if (openedThisPage) {
                NoteCaretPrefs.save(foldContext, foldKey, fieldValue.selection.end, scrollState.value)
            }
        }
    }

    // Cursor follower: WHAT YOU ARE TYPING IS ALWAYS ON SCREEN, in both
    // directions (the desktop's rule). As typing pushes the caret toward
    // the keyboard the page eases down; a caret that moved ABOVE the
    // viewport (undo, a tap on a fold arrow, arrowing up, a restored
    // place) brings the page back up with the same margin — it used to
    // scroll down only, and typing at the top of a scrolled note wrote
    // into a line you could not see (Jim, 2026-09-21). Keyed on the
    // selection and text ONLY — never on the layout or the scroll — so a
    // manual scroll to re-read is never fought; the layout for a fresh
    // edit lands a frame later, so it waits two frames before looking.
    LaunchedEffect(fieldValue.selection, fieldValue.text, imeNowVisible) {
        if (openPinActive || !imeNowVisible) return@LaunchedEffect
        withFrameMillis { }
        withFrameMillis { }
        if (openPinActive || editorViewportPx <= 0) return@LaunchedEffect
        val layout = layoutResult ?: return@LaunchedEffect
        // The layout is of the RENDERED text; the selection is an original
        // offset. Map through the transformation, or the caret is looked
        // up in the wrong string.
        val offset = (runCatching {
            renderedRef.value?.mapping?.originalToTransformed(fieldValue.selection.end)
        }.getOrNull() ?: fieldValue.selection.end).coerceIn(0, layout.layoutInput.text.length)
        val rect = runCatching { layout.getCursorRect(offset) }.getOrNull() ?: return@LaunchedEffect
        with(editorDensity) {
            val fieldTopPad = 12.dp.toPx()               // the field's vertical padding
            val cushion     = 48.dp.toPx()               // ~1½ lines of breathing room
            val bottom = rect.bottom + fieldTopPad
            val top    = rect.top + fieldTopPad
            when {
                bottom + cushion > scrollState.value + editorViewportPx ->
                    scrollState.animateScrollTo(
                        (bottom + cushion - editorViewportPx).toInt().coerceIn(0, scrollState.maxValue),
                        androidx.compose.animation.core.tween(220),
                    )
                top - cushion < scrollState.value ->
                    scrollState.animateScrollTo(
                        (top - cushion).toInt().coerceIn(0, scrollState.maxValue),
                        androidx.compose.animation.core.tween(220),
                    )
            }
        }
    }

    Column(modifier) {
        Column(
            Modifier
                .weight(1f)
                // A touch anywhere in the editor cancels the open-time
                // end-pinning so the user's tap target stays where they aimed.
                .pointerInput(pageKey) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        openPinActive = false
                        // A correction noted for an earlier touch that never
                        // placed a caret (it became a scroll) must not be
                        // applied to this one. The field notes a fresh one
                        // after this, on the same pass.
                        pendingCaretFix = null
                    }
                }
                // A TAP OUTSIDE THE FIELD. Only taps the field does not take
                // reach here — and that is not only "below the note": the
                // field has 20dp side margins, so a tap beside a line (at a
                // bullet, at a fold arrow) landed here too, and this used to
                // send the caret to the END OF THE NOTE for every one of
                // them (Jim: "tapping near even jumps cursor to bottom").
                // Now: below the last line = continue writing at the end;
                // beside a foldable line's leading edge = toggle its fold;
                // beside any other line = caret on that line, where aimed.
                .pointerInput(pageKey) {
                    detectTapGestures { pos ->
                        val layout = layoutResult
                        val field = fieldCoords?.takeIf { it.isAttached }
                        val coords = columnCoords?.takeIf { it.isAttached }
                        fun writeAtEnd() {
                            fieldValue = fieldValue.copy(selection = TextRange(fieldValue.text.length))
                            focusRequester.requestFocus()
                            keyboard?.show()
                        }
                        if (layout == null || field == null || coords == null) {
                            writeAtEnd()
                            return@detectTapGestures
                        }
                        // Column → field, through the layout tree: unclipped,
                        // so it is right however far the note is scrolled.
                        val local = field.localPositionOf(coords, pos)
                        if (com.eumeter.ui.note.NoteDeadSpace.writesAtEnd(local.y, layout.size.height)) {
                            writeAtEnd()
                            return@detectTapGestures
                        }
                        val line = layout.getLineForVerticalPosition(local.y.coerceAtLeast(0f))
                        renderedRef.value?.let { rendered ->
                            foldUnder(layout, rendered, local.x, line)?.let { fold ->
                                toggleFoldAt(lineIndexOf(fold))
                                return@detectTapGestures
                            }
                        }
                        val t = com.eumeter.ui.note.caretOffsetForTap(layout, local)
                        val orig = runCatching { renderedRef.value?.mapping?.transformedToOriginal(t) ?: t }
                            .getOrDefault(t).coerceIn(0, fieldValue.text.length)
                        fieldValue = fieldValue.copy(selection = TextRange(orig))
                        focusRequester.requestFocus()
                        keyboard?.show()
                    }
                }
                .onGloballyPositioned { editorViewportPx = it.size.height; columnCoords = it }
                .verticalScroll(scrollState),
        ) {
            Box(Modifier.fillMaxWidth()) {
                BasicTextField(
                    value         = fieldValue,
                    onValueChange = { next ->
                        val fix = pendingCaretFix
                        pendingCaretFix = null
                        val placed = if (fix != null && next.text == fieldValue.text &&
                            next.selection.collapsed && next.selection.start == fix.first
                        ) next.copy(selection = TextRange(fix.second)) else next
                        applyEdit(autoContinueList(fieldValue, placed))
                    },
                    modifier      = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                        .focusRequester(focusRequester)
                        .onFocusChanged { isFocused = it.isFocused }
                        // Checkbox taps toggle in place instead of moving the
                        // cursor. Intercepted on the Initial pass so the text
                        // field never sees the tap (no cursor jump, no keyboard).
                        .onGloballyPositioned { fieldCoords = it }
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown(pass = PointerEventPass.Initial)
                                val rendered = renderedRef.value ?: return@awaitEachGesture
                                val layout = layoutResult ?: return@awaitEachGesture
                                // A FOLD'S LEADING EDGE WINS: the arrow, the
                                // indent and the bullet of a foldable line
                                // collapse or expand what it owns; the prose
                                // still places the caret.
                                foldUnder(
                                    layout, rendered, down.position.x,
                                    layout.getLineForVerticalPosition(down.position.y),
                                )?.let { fold ->
                                    down.consume()
                                    waitForUpOrCancellation(PointerEventPass.Initial)
                                        ?.consume() ?: return@awaitEachGesture
                                    toggleFoldAt(lineIndexOf(fold))
                                    return@awaitEachGesture
                                }
                                val tapped = layout.getOffsetForPosition(down.position)
                                // The end of a hanging line: the field is about
                                // to put the caret one line down; correct it
                                // when it does (see caretOffsetForTap).
                                val wanted = com.eumeter.ui.note.caretOffsetForTap(layout, down.position)
                                if (wanted != tapped) {
                                    pendingCaretFix = rendered.mapping.transformedToOriginal(tapped) to
                                        rendered.mapping.transformedToOriginal(wanted)
                                }
                                // A LINK UNDER THE FINGER WINS. There is no
                                // ctrl+click on a phone, so a tap on a link
                                // follows it; the rest of the line still
                                // places the caret as usual.
                                rendered.links.firstOrNull {
                                    tapped >= it.transStart && tapped <= it.transEnd
                                }?.let { link ->
                                    down.consume()
                                    waitForUpOrCancellation(PointerEventPass.Initial)
                                        ?.consume() ?: return@awaitEachGesture
                                    onFollowLink(link)
                                    return@awaitEachGesture
                                }
                                val hit = rendered.checkboxes.firstOrNull {
                                    tapped >= it.transStart && tapped <= it.transEnd
                                } ?: return@awaitEachGesture
                                // Taps well right of the glyph are cursor placement, not toggling.
                                val glyphBox = runCatching { layout.getBoundingBox(hit.transStart) }.getOrNull()
                                    ?: return@awaitEachGesture
                                if (down.position.x > glyphBox.right + 24.dp.toPx()) return@awaitEachGesture

                                down.consume()
                                val up = waitForUpOrCancellation(PointerEventPass.Initial) ?: return@awaitEachGesture
                                up.consume()

                                val newLine = toggleTaskLine(hit.origLine) ?: return@awaitEachGesture
                                val current = fieldValue
                                val lineEnd = hit.origLineStart + hit.origLine.length
                                if (lineEnd > current.text.length) return@awaitEachGesture
                                val newText = current.text.replaceRange(hit.origLineStart, lineEnd, newLine)
                                val delta = newLine.length - hit.origLine.length
                                fun adjust(o: Int) =
                                    (if (o > lineEnd) o + delta else o).coerceIn(0, newText.length)
                                applyEdit(TextFieldValue(
                                    newText,
                                    TextRange(adjust(current.selection.start), adjust(current.selection.end)),
                                ))
                            }
                        },
                    onTextLayout  = { layoutResult = it },
                    textStyle     = editorTextStyle,
                    cursorBrush          = SolidColor(colors.primary),
                    visualTransformation = transformation,
                    keyboardOptions      = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                if (fieldValue.text.isEmpty()) {
                    Text(
                        text     = "Start writing…",
                        style    = MaterialTheme.typography.bodyLarge,
                        color    = colors.onSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    )
                }
            }
            // Tapping the empty area below the text continues writing at the end.
            Spacer(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 240.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication        = null,
                    ) {
                        fieldValue = fieldValue.copy(selection = TextRange(fieldValue.text.length))
                        focusRequester.requestFocus()
                        keyboard?.show()
                    },
            )
        }

        // ── Formatting toolbar ────────────────────────────────────────────
        HorizontalDivider()
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier          = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        ) {
            fun edit(op: (TextFieldValue) -> TextFieldValue) {
                focusRequester.requestFocus()
                applyEdit(op(fieldValue))
            }
            // The formatting group SCROLLS sideways when the row is narrow
            // (scroll everywhere); the page and undo/redo stay put at the end.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
                    .horizontalScroll(rememberScrollState()),
            ) {
            ToolbarButton(Icons.Outlined.CheckBox, "To-do") { edit(::toggleTaskPrefix) }
            ToolbarButton(Icons.AutoMirrored.Outlined.FormatListBulleted, "Bullet list") { edit(::toggleBulletPrefix) }
            ToolbarButton(Icons.Outlined.Title, "Heading") { edit(::cycleHeadingPrefix) }
            ToolbarButton(Icons.Outlined.FormatBold, "Bold") { edit { wrapSelection(it, "**") } }
            ToolbarButton(Icons.Outlined.FormatItalic, "Italic") { edit { wrapSelection(it, "*") } }
            ToolbarButton(Icons.Outlined.Code, "Code") { edit { wrapSelection(it, "`") } }
            // One-tap select-all — highlighting big chunks shouldn't depend on
            // fiddly handle-dragging.
            ToolbarButton(Icons.Outlined.SelectAll, "Select all") {
                focusRequester.requestFocus()
                fieldValue = fieldValue.copy(selection = TextRange(0, fieldValue.text.length))
            }
            // Period tags: ride this period's note, gone after the next reset.
            ToolbarButton(Icons.Outlined.Sell, "Tags") { onToggleTags() }
            // Rendered ⇄ source (moved down from the title row, 2026-10-26).
            LabelTooltip(if (showSource) "Rendered view" else "View source") {
                IconButton(onClick = onToggleSource) {
                    Icon(
                        imageVector        = Icons.Outlined.DataObject,
                        contentDescription = if (showSource) "Rendered view" else "View source",
                        tint               = if (showSource) MaterialTheme.colorScheme.primary
                                             else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            }
            ToolbarButton(Icons.Outlined.Add, "Add page") { onAddPage() }
            // Standard undo/redo over the edit history (typing coalesces into
            // pause-sized steps; toolbar ops and checkbox taps are steps too).
            LabelTooltip("Undo") {
                IconButton(
                    enabled = history.canUndo,
                    onClick = {
                        history.undo(fieldValue)?.let {
                            fieldValue = it
                            onContentChange(it.text)
                        }
                    },
                ) {
                    Icon(
                        imageVector        = Icons.AutoMirrored.Outlined.Undo,
                        contentDescription = "Undo",
                        tint               = MaterialTheme.colorScheme.onSurfaceVariant
                            .copy(alpha = if (history.canUndo) 1f else 0.35f),
                    )
                }
            }
            LabelTooltip("Redo") {
                IconButton(
                    enabled = history.canRedo,
                    onClick = {
                        history.redo(fieldValue)?.let {
                            fieldValue = it
                            onContentChange(it.text)
                        }
                    },
                ) {
                    Icon(
                        imageVector        = Icons.AutoMirrored.Outlined.Redo,
                        contentDescription = "Redo",
                        tint               = MaterialTheme.colorScheme.onSurfaceVariant
                            .copy(alpha = if (history.canRedo) 1f else 0.35f),
                    )
                }
            }
        }
    }
}

/**
 * A top-row icon that takes 36dp, not Material's 48dp minimum — seven of
 * those in one row on a phone left the Save button squashed while the
 * icons "breathed in tons of space" (Jim). Still a comfortable target;
 * the glyph is 20dp so it reads as smaller rather than merely cropped.
 */
@Composable
private fun CompactIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    tint: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.material3.LocalMinimumInteractiveComponentSize provides androidx.compose.ui.unit.Dp.Unspecified,
    ) {
        // Long press names the icon (LabelTooltip) — the same label a
        // screen reader gets, shown to everyone else on request.
        LabelTooltip(label) {
            IconButton(onClick = onClick, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector        = icon,
                    contentDescription = label,
                    tint               = tint,
                    modifier           = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun ToolbarButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    LabelTooltip(label) {
        IconButton(onClick = onClick) {
            Icon(
                imageVector        = icon,
                contentDescription = label,
                tint               = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * THE STAND-DOWN NOTICE, laid OVER an editor rather than in place of it.
 * A big ingest is rewriting the record (IngestBusy); the editor underneath
 * stays composed — caret, scroll, undo history, all of it — while this
 * takes the touches (a Surface blocks them) and the keyboard, so no edit
 * can be made that the arriving rows would overwrite. Neutral wording: it
 * is a large sync being applied, whatever produced it — it was blamed on
 * "another device" while one device was in use for hours (2026-09-21).
 * The whole notice is copyable, like every other shown text.
 */
@Composable
internal fun IngestStandDown(body: String, onBack: () -> Unit) {
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        runCatching { focusManager.clearFocus(force = true) }
        keyboard?.hide()
    }
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            androidx.compose.material3.CircularProgressIndicator()
            Spacer(Modifier.height(16.dp))
            SelectionContainer {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "Applying a large sync…",
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        body,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
            TextButton(onClick = onBack) { EuLabel("Back") }
        }
    }
}

/**
 * Standard text-editor undo/redo history. Bursts of typing coalesce into one
 * step (a new step starts after a [COALESCE_MS] pause), so undo rewinds in
 * word/pause-sized chunks rather than keystroke by keystroke. Snapshots keep
 * the selection, so undo puts the cursor back where that edit happened.
 */
private class NoteEditHistory {
    private val undoStack = ArrayDeque<TextFieldValue>()
    private val redoStack = ArrayDeque<TextFieldValue>()
    private var lastEditAt = 0L

    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set

    /** Record the state [previous] that the current edit is about to replace. */
    fun recordEdit(previous: TextFieldValue, now: Long = System.currentTimeMillis()) {
        if (undoStack.isEmpty() || now - lastEditAt >= COALESCE_MS) {
            undoStack.addLast(previous)
            if (undoStack.size > MAX_STEPS) undoStack.removeFirst()
        }
        lastEditAt = now
        redoStack.clear()
        canUndo = true
        canRedo = false
    }

    fun undo(current: TextFieldValue): TextFieldValue? {
        val previous = undoStack.removeLastOrNull() ?: return null
        redoStack.addLast(current)
        canUndo = undoStack.isNotEmpty()
        canRedo = true
        lastEditAt = 0L // the next edit starts a fresh step
        return previous
    }

    fun redo(current: TextFieldValue): TextFieldValue? {
        val next = redoStack.removeLastOrNull() ?: return null
        undoStack.addLast(current)
        canUndo = true
        canRedo = redoStack.isNotEmpty()
        lastEditAt = 0L
        return next
    }

    fun clear() {
        undoStack.clear()
        redoStack.clear()
        canUndo = false
        canRedo = false
        lastEditAt = 0L
    }

    private companion object {
        const val COALESCE_MS = 700L
        const val MAX_STEPS   = 100
    }
}
