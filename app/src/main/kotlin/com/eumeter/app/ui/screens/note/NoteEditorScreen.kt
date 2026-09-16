@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)
package com.eumeter.app.ui.screens.note

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.OpenInNew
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
import androidx.compose.ui.layout.boundsInRoot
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

    // ── STAND DOWN WHILE THE RECORD IS BEING REWRITTEN ──────────────────
    // A big ingest replaces rows wholesale; text typed into an editor over
    // it can be overwritten by the version that lands. Rather than take an
    // edit we might lose (2026-09-10), say plainly what is happening and
    // come back by ourselves when it is done — no action needed, and no
    // pretending the app is ready when it is not.
    if (ingestBusy) {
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
            Text(
                "Catching up on a big change from another device",
                style = MaterialTheme.typography.titleMedium,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Your notes open again the moment it lands. Nothing is lost — " +
                    "this waits so an edit made now can't be overwritten by what " +
                    "is arriving.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))
            TextButton(onClick = onBack) { Text("Back") }
        }
        return
    }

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
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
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
                    text       = metric?.label() ?: "",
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
                CompactIconButton(
                    icon = Icons.Outlined.OpenInNew, label = "Add a window",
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
                        blurb = "Now in ${filing?.text ?: "Home"}. Its panel moves with it; any windows stay where they are.",
                        newDrawerHint = "name a drawer to make",
                        onPick = { d -> viewModel.fileAt(d.key) { toast(it) } },
                        onPickNewDrawer = { parent, name -> viewModel.fileAt(parent.key, name) { toast(it) } },
                        onDismiss = { viewModel.closeFileIn() },
                    )
                }
                CompactIconButton(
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
                CompactIconButton(
                    icon = Icons.Outlined.DataObject,
                    label = if (showSource) "Rendered view" else "View source",
                    tint = if (showSource) MaterialTheme.colorScheme.primary
                           else MaterialTheme.colorScheme.onSurfaceVariant,
                    onClick = { showSource = !showSource },
                )
                CompactIconButton(
                    icon = Icons.Outlined.Add, label = "Add page",
                    tint = MaterialTheme.colorScheme.onSurface,
                    onClick = { showAddPageDialog = true },
                )
                // Submit: a quiet icon IN THIS ROW, next to Save (Jim) —
                // an occasional act that must not shout over the writing.
                if (metric?.inputType == com.eumeter.app.domain.model.Metric.InputType.NOTE) {
                    CompactIconButton(
                        icon = Icons.AutoMirrored.Outlined.Send, label = "Submit",
                        onClick = { showSubmitDialog = true },
                    )
                }
                // DISCARD, for an untitled note: the explicit way out for the
                // nervous (Jim). Leaving it empty already discards; this
                // does it on purpose, text or not.
                if (com.eumeter.app.domain.model.Filing.isUntitled(metric?.config)) {
                    TextButton(
                        onClick = { viewModel.discardUntitled(); onBack() },
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
                    ) {
                        Text("Discard", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false)
                    }
                }
                // SAVE MUST NEVER BE SQUASHED. Seven 48dp icon buttons plus
                // the title left this last child whatever was left of the
                // row, and "Save" wrapped into a smear (Jim). The icons
                // above are compact for that reason; the label itself is
                // held to one line so it can only ever be roomy or absent.
                FilledTonalButton(
                    onClick = { viewModel.saveIfDirty(explicit = true); onBack() },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
                ) {
                    Text("Save", maxLines = 1, softWrap = false)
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
                    Text(
                        text = "Merged with another device's edits — both versions " +
                            "are kept in history.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp),
                    )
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
            pick?.let { p ->
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = { viewModel.cancelPicking() },
                    title = { Text("What should this note keep?") },
                    text = {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = 420.dp)
                                .verticalScroll(rememberScrollState()),
                        ) {
                            Text(
                                "Everything is kept by default. Untick anything " +
                                    "that shouldn't be in the note.",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(vertical = 4.dp),
                            ) {
                                TextButton(onClick = { viewModel.pickAll() }) {
                                    Text("All", style = MaterialTheme.typography.labelMedium)
                                }
                                TextButton(onClick = { viewModel.pickSide(mine = true) }) {
                                    Text("Only this one",
                                        style = MaterialTheme.typography.labelMedium)
                                }
                                TextButton(onClick = { viewModel.pickSide(mine = false) }) {
                                    Text("Only ${p.fork.deviceName}'s",
                                        style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            p.pieces.forEachIndexed { i, piece ->
                                when (piece.side) {
                                    com.eumeter.app.domain.sync.TextPieces.Side.BOTH ->
                                        piece.lines.forEach { line ->
                                            Text(
                                                line.ifBlank { " " },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme
                                                    .onSurfaceVariant,
                                                modifier = Modifier.padding(start = 40.dp),
                                            )
                                        }
                                    else -> Row(
                                        verticalAlignment = Alignment.Top,
                                        modifier = Modifier.fillMaxWidth()
                                            .padding(vertical = 2.dp),
                                    ) {
                                        androidx.compose.material3.Checkbox(
                                            checked = piece.chosen,
                                            onCheckedChange = {
                                                viewModel.togglePiece(i, it)
                                            },
                                        )
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                if (piece.side == com.eumeter.app.domain.sync
                                                        .TextPieces.Side.MINE
                                                ) "only here"
                                                else "only on ${p.fork.deviceName}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                            piece.lines.forEach { line ->
                                                Text(
                                                    line.ifBlank { " " },
                                                    style = MaterialTheme.typography.bodySmall,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { viewModel.commitPicking() }) { Text("Save") }
                    },
                    dismissButton = {
                        TextButton(onClick = { viewModel.cancelPicking() }) { Text("Cancel") }
                    },
                )
            }
            forkVersions.forEach { fork ->
                var expanded by remember(fork.uid) { mutableStateOf(false) }
                androidx.compose.material3.Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    Column(Modifier.padding(12.dp)) {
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
                        Text(
                            text = "Another version of this note was written on " +
                                "${fork.deviceName} at $whenText, and edits the same " +
                                "lines as the one here. Both are saved — keep one, or " +
                                "put them side by side to edit down.",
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
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(top = 4.dp),
                        ) {
                            TextButton(onClick = { viewModel.resolveForkTakeTheirs(fork) }) {
                                Text(
                                    "Keep ${fork.deviceName}'s",
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                            TextButton(onClick = { viewModel.resolveForkKeepMine(fork) }) {
                                Text("Keep this one", style = MaterialTheme.typography.labelMedium)
                            }
                            TextButton(onClick = { viewModel.openForkPicker(fork) }) {
                                Text("Pick what to keep",
                                    style = MaterialTheme.typography.labelMedium)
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
            NoteLiveEditor(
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
                modifier        = Modifier.weight(1f),
            )
        }
    }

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
                        Text("This page")
                    }
                    TextButton(onClick = { viewModel.submit(null); showSubmitDialog = false }) {
                        Text("All pages")
                    }
                } else {
                    FilledTonalButton(onClick = { viewModel.submit(null); showSubmitDialog = false }) {
                        Text("Submit")
                    }
                }
            },
            dismissButton    = { TextButton(onClick = { showSubmitDialog = false }) { Text("Cancel") } },
        )
    }

    // ── History: everything is logged — show it. The Submits view pairs each
    // boundary row (manual submit or period reset, which is an automatic
    // submit) with the content that stood at it; All edits is every version.
    if (showHistory) {
        val history by viewModel.history.collectAsStateWithLifecycle()
        var showSubmits by remember { mutableStateOf(true) }
        var openText by remember { mutableStateOf<Pair<String, String>?>(null) }
        AlertDialog(
            onDismissRequest = { showHistory = false },
            title            = { Text("History") },
            text             = {
                Column {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = showSubmits,
                            onClick  = { showSubmits = true },
                            label    = { Text("Submits") },
                        )
                        FilterChip(
                            selected = !showSubmits,
                            onClick  = { showSubmits = false },
                            label    = { Text("All edits") },
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    val entries = history
                    if (entries == null) {
                        Text("Loading…", style = MaterialTheme.typography.bodySmall)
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
                            Text(
                                text  = if (showSubmits)
                                    "No submits yet — the Submit button and period resets land here."
                                else "No saved versions yet.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                            items(rows, key = { it.first.id }) { (entry, rowLabel, content) ->
                                val dateStr = formatAtRecordedOffset(entry.timestamp, entry.tzOffsetMin)
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            openText = (if (rowLabel.isBlank()) dateStr
                                                        else "$rowLabel · $dateStr") to content
                                        }
                                        .padding(vertical = 6.dp),
                                ) {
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
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
                                )
                            }
                        }
                    }
                }
            },
            confirmButton    = { TextButton(onClick = { showHistory = false }) { Text("Close") } },
        )
        openText?.let { (titleStr, content) ->
            AlertDialog(
                onDismissRequest = { openText = null },
                title            = { Text(titleStr, style = MaterialTheme.typography.titleSmall) },
                text             = {
                    // COPYABLE — every version is the person's own text.
                    androidx.compose.foundation.text.selection.SelectionContainer {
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
                    TextButton(
                        enabled = content.isNotBlank(),
                        onClick = { viewModel.restoreVersion(content); openText = null; showHistory = false },
                    ) { Text("Restore this version") }
                },
                dismissButton    = { TextButton(onClick = { openText = null }) { Text("Close") } },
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
                ) { Text("Add") }
            },
            dismissButton    = {
                TextButton(onClick = { showAddPageDialog = false }) { Text("Cancel") }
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

@Composable
private fun NoteLiveEditor(
    content: String,
    pageKey: Int,
    /** Identity for this device's fold state: the note's uid and page. */
    foldKey: String,
    showSource: Boolean,
    onContentChange: (String) -> Unit,
    contentLoaded: Boolean,
    onToggleTags: () -> Unit = {},
    /** Follow a [[wiki link]] by its target text. */
    onFollowWikiLink: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var fieldValue by remember(pageKey) { mutableStateOf(TextFieldValue(content)) }
    val history = remember(pageKey) { NoteEditHistory() }
    // Resync ONLY on genuinely external content changes (the async initial
    // load, mainly). Our own edits round-trip through the VM and arrive equal
    // to what we already hold, so typing is never clobbered.
    var lastSeenContent by remember(pageKey) { mutableStateOf(content) }
    if (content != lastSeenContent) {
        lastSeenContent = content
        if (content != fieldValue.text) {
            fieldValue = TextFieldValue(content, TextRange(content.length))
            history.clear()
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
    val transformation = remember(showSource, revealRange, caretRange, foldedKeys, colors.primary, colors.onSurface, colors.surfaceVariant) {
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
            ) { renderedRef.value = it }
        }
    }

    var layoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }
    val scrollState = rememberScrollState()
    val editorDensity = androidx.compose.ui.platform.LocalDensity.current
    var editorViewportPx by remember { mutableStateOf(0) }
    // Where the TEXT BOX sits on screen, and the scrolling column's own
    // coordinates — so a tap outside the field can be judged against the
    // text: beside a line, or below the last one.
    var textBoxInRoot by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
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
    // Opening a note (or switching pages) starts writing immediately: cursor
    // at the end of the existing text, keyboard up, and the end of the
    // document scrolled into view above the keyboard.
    var openedThisPage by remember(pageKey) { mutableStateOf(false) }
    var openPinActive  by remember(pageKey) { mutableStateOf(false) }
    val imeNowVisible  by rememberUpdatedState(WindowInsets.isImeVisible)
    LaunchedEffect(contentLoaded, pageKey) {
        if (!contentLoaded || openedThisPage) return@LaunchedEffect
        openedThisPage = true
        fieldValue = fieldValue.copy(selection = TextRange(fieldValue.text.length))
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
                // follower below.
                val pinTarget = layoutResult?.let { layout ->
                    val offset = fieldValue.selection.end
                        .coerceIn(0, layout.layoutInput.text.length)
                    runCatching { layout.getCursorRect(offset).bottom }.getOrNull()?.let { cursorBottom ->
                        with(editorDensity) {
                            (cursorBottom + 12.dp.toPx() + 48.dp.toPx() - editorViewportPx).toInt()
                        }
                    }
                } ?: scrollState.maxValue
                scrollState.scrollTo(pinTarget.coerceIn(0, scrollState.maxValue))
            }
            openPinActive = false
        }
    }

    // Cursor follower: as typing pushes the cursor toward the keyboard, ease
    // the scroll down line by line so the caret always stays comfortably above
    // it. Only ever scrolls DOWN in small animated steps — never fights a
    // manual scroll up to re-read, and stays out of the open-time pin's way.
    LaunchedEffect(fieldValue.selection, fieldValue.text, layoutResult, imeNowVisible) {
        if (openPinActive || !imeNowVisible || editorViewportPx <= 0) return@LaunchedEffect
        val layout = layoutResult ?: return@LaunchedEffect
        val offset = fieldValue.selection.end.coerceIn(0, layout.layoutInput.text.length)
        val cursorBottom = runCatching { layout.getCursorRect(offset).bottom }.getOrNull() ?: return@LaunchedEffect
        with(editorDensity) {
            val fieldTopPad = 12.dp.toPx()               // the field's vertical padding
            val cushion     = 48.dp.toPx()               // ~1½ lines of breathing room
            val target = (cursorBottom + fieldTopPad + cushion - editorViewportPx).toInt()
            if (target > scrollState.value) {
                scrollState.animateScrollTo(
                    target.coerceAtMost(scrollState.maxValue),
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
                        val box = textBoxInRoot
                        val coords = columnCoords
                        if (layout == null || box == null || coords == null) {
                            fieldValue = fieldValue.copy(selection = TextRange(fieldValue.text.length))
                            focusRequester.requestFocus()
                            keyboard?.show()
                            return@detectTapGestures
                        }
                        val root = coords.localToRoot(pos)
                        val local = androidx.compose.ui.geometry.Offset(root.x - box.left, root.y - box.top)
                        if (local.y > layout.size.height) {
                            fieldValue = fieldValue.copy(selection = TextRange(fieldValue.text.length))
                            focusRequester.requestFocus()
                            keyboard?.show()
                            return@detectTapGestures
                        }
                        val line = layout.getLineForVerticalPosition(local.y.coerceAtLeast(0f))
                        renderedRef.value?.let { rendered ->
                            foldUnder(layout, rendered, local.x, line)?.let { fold ->
                                toggleFoldAt(lineIndexOf(fold))
                                return@detectTapGestures
                            }
                        }
                        val t = layout.getOffsetForPosition(local)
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
                    onValueChange = { applyEdit(autoContinueList(fieldValue, it)) },
                    modifier      = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                        .focusRequester(focusRequester)
                        .onFocusChanged { isFocused = it.isFocused }
                        // Checkbox taps toggle in place instead of moving the
                        // cursor. Intercepted on the Initial pass so the text
                        // field never sees the tap (no cursor jump, no keyboard).
                        .onGloballyPositioned { textBoxInRoot = it.boundsInRoot() }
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
                    textStyle     = MaterialTheme.typography.bodyLarge.copy(
                        color = colors.onSurface,
                        // Per-line height must follow the font (headings render
                        // large in place); a fixed paragraph lineHeight clips them.
                        lineHeight = TextUnit.Unspecified,
                    ),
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
            Spacer(Modifier.weight(1f))
            // Standard undo/redo over the edit history (typing coalesces into
            // pause-sized steps; toolbar ops and checkbox taps are steps too).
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

@Composable
private fun ToolbarButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            imageVector        = icon,
            contentDescription = label,
            tint               = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
