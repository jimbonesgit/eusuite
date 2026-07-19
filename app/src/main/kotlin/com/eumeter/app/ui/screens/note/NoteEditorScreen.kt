@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)
package com.eumeter.app.ui.screens.note

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DataObject
import androidx.compose.material.icons.outlined.FormatBold
import androidx.compose.material.icons.outlined.FormatItalic
import androidx.compose.material.icons.outlined.Title
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eumeter.app.ui.util.label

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
    viewModel: NoteEditorViewModel = hiltViewModel(),
) {
    val metric        by viewModel.metric.collectAsStateWithLifecycle()
    val pages         by viewModel.pages.collectAsStateWithLifecycle()
    val contentLoaded by viewModel.contentLoaded.collectAsStateWithLifecycle()
    val selectedIndex by viewModel.selectedPageIndex.collectAsStateWithLifecycle()

    var showAddPageDialog by remember { mutableStateOf(false) }
    var showSource        by remember { mutableStateOf(false) }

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
                IconButton(onClick = { viewModel.saveIfDirty(); onBack() }) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back (saves)")
                }
                Text(
                    text       = metric?.label() ?: "",
                    style      = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier   = Modifier.weight(1f).padding(horizontal = 4.dp),
                    maxLines   = 1,
                    overflow   = TextOverflow.Ellipsis,
                )
                IconButton(onClick = { showSource = !showSource }) {
                    Icon(
                        imageVector        = Icons.Outlined.DataObject,
                        contentDescription = if (showSource) "Rendered view" else "View source",
                        tint               = if (showSource) MaterialTheme.colorScheme.primary
                                             else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { showAddPageDialog = true }) {
                    Icon(Icons.Outlined.Add, contentDescription = "Add page")
                }
                FilledTonalButton(onClick = { viewModel.saveIfDirty(); onBack() }) {
                    Text("Save")
                }
            }

            HorizontalDivider()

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

            // ── The document ─────────────────────────────────────────────────
            val currentPage = pages.getOrNull(selectedIndex) ?: NotePage("", "")
            NoteLiveEditor(
                content         = currentPage.content,
                pageKey         = selectedIndex,
                showSource      = showSource,
                onContentChange = viewModel::updateCurrentPage,
                // Don't grab focus until the page content has actually loaded —
                // focusing against the placeholder page skipped the
                // scroll-to-end entirely (empty text at effect time).
                contentLoaded   = contentLoaded,
                modifier        = Modifier.weight(1f),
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

@Composable
private fun NoteLiveEditor(
    content: String,
    pageKey: Int,
    showSource: Boolean,
    onContentChange: (String) -> Unit,
    contentLoaded: Boolean,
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


    // Obsidian-style reveal: the line(s) the cursor touches show raw syntax.
    val revealRange: IntRange? = if (isFocused && !showSource) {
        val text = fieldValue.text
        val sel = fieldValue.selection
        val start = if (sel.min == 0) 0 else text.lastIndexOf('\n', sel.min - 1) + 1
        val end = text.indexOf('\n', sel.max).let { if (it == -1) text.length else it }
        start..end
    } else null

    val renderedRef = remember { RenderedMarkdownRef() }
    val transformation = remember(showSource, revealRange, colors.primary, colors.onSurface, colors.surfaceVariant) {
        if (showSource) {
            renderedRef.value = null
            MarkdownTransformation(colors.primary, colors.onSurface, colors.surfaceVariant)
        } else {
            LiveMarkdownTransformation(colors.primary, colors.onSurface, colors.surfaceVariant, revealRange) {
                renderedRef.value = it
            }
        }
    }

    var layoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }
    val scrollState = rememberScrollState()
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
                scrollState.scrollTo(scrollState.maxValue)
            }
            openPinActive = false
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
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown(pass = PointerEventPass.Initial)
                                val rendered = renderedRef.value ?: return@awaitEachGesture
                                val layout = layoutResult ?: return@awaitEachGesture
                                val tapped = layout.getOffsetForPosition(down.position)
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
