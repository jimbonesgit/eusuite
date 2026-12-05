package com.eumeter.ui.files

import com.eumeter.look.*

import androidx.compose.material3.FilledTonalButton
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.charset.Charset

/**
 * EDITING A TEXT FILE (text, code, data, markdown source) — only where the
 * host can write ([FilePlatform.save]) and only a file read whole. Sleek
 * until asked: one "Edit text" beside the viewer's own tools; the editor is
 * the text, Undo/Redo and a Save, the rest (find and replace, a copy,
 * another app) in its ⋮. Typing is never lost: a failed save keeps the
 * editor and says why; leaving with changes asks first; and what was typed
 * is PARKED by the host ([FilePlatform.drafts]) a moment after each change
 * and as the window stops showing, to be put back when the file opens again.
 */
internal class EditState(
    val source: FileSource,
    private val loadedText: String?,
    /** The host can write this source at all (else: no chip, nothing said). */
    val offered: Boolean,
    /** Why this file can't be edited (said quietly in place of the chip), or null. */
    val refusal: String?,
    /** The file's bytes as last read or written here: a save first checks the file still holds exactly these. */
    var onDisk: ByteArray? = null,
    /** The encoding the file was read in: a save writes it back the same way. */
    charset: Charset = Charsets.UTF_8,
    /** The host can write over this very file; false = lent to read, changes go to a copy. */
    val writable: Boolean = true,
) {
    /** The encoding a save writes ("Save as UTF-8" changes it when a typed character doesn't exist in the file's own). */
    var charset by mutableStateOf(charset)
    /** The file was found changed underneath and the person was told: the next Save writes over it. */
    var overwriteTold = false
    /** What the last save wrote, shown in place of what was first read. */
    var saved by mutableStateOf<String?>(null)
    /** How many bytes the last save wrote — the header's size follows it. */
    var savedSize by mutableStateOf<Long?>(null)
    val text: String? get() = saved ?: loadedText
    var editing by mutableStateOf(false)
        private set
    /** What editing began from (or last saved), in the editor's form. */
    var base by mutableStateOf("")
    var draft by mutableStateOf("")
    var form = TextFileForm(crlf = false, finalNewline = false, bom = false)
    var saving by mutableStateOf(false)
    /** A quiet line under the buttons: "Saved", or why a save failed. */
    var note by mutableStateOf<String?>(null)
    var noteIsError by mutableStateOf(false)
    var asking by mutableStateOf(false)
    /** The editor opened with a parked draft put back (said once, with Discard). */
    var restored by mutableStateOf(false)
    val dirty: Boolean get() = editing && TextEdit.changed(base, draft)
    /** Where the caret starts in the editor (an offset in [base]); null = at the end. */
    var caret: Int? = null
        private set

    /** [at]: where the reader was looking (an offset in the editable text), so the caret lands there. */
    fun begin(at: Int? = null) {
        val t = text ?: return
        form = TextEdit.formOf(t)
        base = TextEdit.editable(t)
        draft = base
        caret = at?.coerceIn(0, base.length)
        note = null
        restored = false
        editing = true
    }

    fun end() {
        editing = false
        asking = false
        restored = false
        draft = ""
        base = ""
        if (noteIsError) note = null
    }
}

/** The kind of work the text editor parks under ([DraftKeeper]). */
internal const val DRAFT_TEXT = "text"

@Composable
internal fun rememberEditState(source: FileSource, loaded: Loaded, startEditing: Boolean, onSaved: (Long) -> Unit = {}): EditState {
    val platform = LocalFilePlatform.current
    val offered = platform.save != null && platform.canSave(source)
    val state = remember(source, loaded, offered) {
        EditState(
            source, loaded.text, offered,
            if (!offered) null else TextEdit.refusal(loaded.bytes, loaded.truncated, loaded.failed),
            onDisk = loaded.bytes.takeIf { !loaded.truncated && !loaded.failed },
            charset = loaded.charset,
            writable = offered && platform.writable(source),
        )
    }
    LaunchedEffect(state) {
        if (!state.offered || state.refusal != null) return@LaunchedEffect
        val text = state.text ?: return@LaunchedEffect
        // WHAT WAS TYPED AND NOT SAVED LAST TIME IS BACK: the editor opens with it, and says so (with Discard).
        val drafts = platform.drafts
        val parked = drafts?.let { d -> withContext(Dispatchers.IO) { runCatching { d.load(source, DRAFT_TEXT)?.let(TextEdit::readDraft) }.getOrNull() } }
        if (parked != null && drafts != null) {
            if (!TextEdit.changed(TextEdit.editable(text), parked.text)) runCatching { drafts.park(source, DRAFT_TEXT, null) }   // the file already says it
            else if (!state.editing) {
                state.begin()
                state.draft = parked.text
                state.restored = true
                // typed over a file that has changed since: said, so the Save that writes over it is a decision
                if (parked.baseMark != TextEdit.mark(state.onDisk)) {
                    state.note = "The file has changed since you typed this: Save writes your text over what is there now."
                    state.noteIsError = true
                }
                return@LaunchedEffect
            }
        }
        if (startEditing && !state.editing) state.begin()
    }
    val told = rememberUpdatedState(onSaved)
    LaunchedEffect(state, state.savedSize) { state.savedSize?.let { told.value(it) } }
    return state
}

/**
 * The viewer's way into the editor, in words ("Edit text": the pencil alone
 * means three things across the viewers), or why it can't edit — with the
 * way on ("Open with…") beside the refusal. Nothing when the host can't
 * write. [caretAt]: where the reader is looking, asked at the tap.
 */
@Composable
internal fun EditChip(state: EditState, caretAt: () -> Int? = { null }) {
    if (!state.offered) return
    val refusal = state.refusal
    if (refusal != null) {
        Text(
            refusal,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val open = LocalFilePlatform.current.openWith
        if (open != null) TextButton(onClick = { open(state.source) }) { EuLabel("Open with…") }
        return
    }
    OnFileCommand(FileCommands.EDIT) { state.begin(caretAt()) }
    TextButton(onClick = { state.begin(caretAt()) }) {
        Icon(EuIcons.Edit, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
        EuLabel("Edit text")
    }
    state.note?.takeIf { !state.noteIsError }?.let {
        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
    }
    FadeSaved(state)
}

/** "Saved" shows for a moment, then goes. */
@Composable
private fun FadeSaved(state: EditState) {
    LaunchedEffect(state.note) {
        if ((state.note == SAVED || state.note == SAVED_COPY) && !state.noteIsError) {
            delay(1800)
            if (state.note == SAVED || state.note == SAVED_COPY) state.note = null
        }
    }
}

private const val SAVED = "Saved"
private const val SAVED_COPY = "Saved as a copy"
private const val BACK = "What you hadn't saved is back. Save to keep it."

/**
 * The editor: a bar (Cancel/Done, Undo, Redo, Save, ⋮) with a quiet line
 * under it when there is something to say, over a full-height scrolling
 * text field. [closeAfterSave]: markdown goes back to the rendered page
 * once saved; text stays in the editor.
 */
@Composable
internal fun TextEditor(state: EditState, mono: Boolean, closeAfterSave: Boolean) {
    val platform = LocalFilePlatform.current
    val save = platform.save ?: return
    val scope = rememberCoroutineScope()
    val drafts = platform.drafts
    val dirty = state.dirty
    /** Saved or thrown away: nothing is offered back next time. */
    val dropDraft: () -> Unit = { drafts?.let { d -> runCatching { d.park(state.source, DRAFT_TEXT, null) } } }
    val discard: () -> Unit = { dropDraft(); state.end() }
    val leave: () -> Unit = {
        if (!state.saving) { if (state.dirty) state.asking = true else { dropDraft(); state.end() } }
    }
    val tell = rememberUpdatedState(platform.onUnsavedChange)
    LaunchedEffect(dirty) { tell.value?.invoke(dirty) }
    DisposableEffect(Unit) { onDispose { tell.value?.invoke(false) } }
    FadeSaved(state)

    // PARKED AS IT IS TYPED (a beat after the last key) and once more as the window stops showing: switching to
    // another app, a font-size change or the system ending the process never costs the text.
    if (drafts != null) {
        val park = { text: String ->
            if (state.editing) runCatching { drafts.park(state.source, DRAFT_TEXT, TextEdit.draftBytes(text.replace("\r\n", "\n"), TextEdit.mark(state.onDisk))) }
        }
        LaunchedEffect(state) {
            snapshotFlow { state.draft to state.base }.collectLatest { (text, base) ->
                delay(700)
                if (!state.editing) return@collectLatest
                withContext(Dispatchers.IO) {
                    if (TextEdit.changed(base, text)) park(text) else runCatching { drafts.park(state.source, DRAFT_TEXT, null) }
                }
            }
        }
        DisposableEffect(state) {
            val off = drafts.onFlush { if (state.dirty) park(state.draft) }
            onDispose { off() }
        }
    }

    // ENTERING THE EDITOR IS READY TO TYPE: the caret where the reader was
    // (or at the end), the field focused, the keyboard up — no second tap.
    var field by remember(state) {
        val at = (state.caret ?: state.draft.length).coerceIn(0, state.draft.length)
        mutableStateOf(TextFieldValue(state.draft, TextRange(at)))
    }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(state) { runCatching { focus.requestFocus() }; keyboard?.show() }
    // a draft put back: said where the person looks, with the way to throw it away (the host's chip; else the line below)
    LaunchedEffect(state, state.restored) {
        if (!state.restored) return@LaunchedEffect
        val offer = platform.offer
        if (offer != null) offer(BACK, "Discard") { if (state.editing) discard() }
        else if (state.note == null) { state.note = BACK; state.noteIsError = false }
    }

    // UNDO / REDO: from the file's own text, so a draft put back can be undone to what the file says
    val history = remember(state) {
        EditHistory(state.base).also { if (state.draft != state.base) it.record(state.draft, state.draft.length, 0L, whole = true) }
    }
    var historyTick by remember(state) { mutableIntStateOf(0) }
    val canUndo = remember(historyTick, history) { history.canUndo }
    val canRedo = remember(historyTick, history) { history.canRedo }
    val put: (String, IntRange) -> Unit = { text, caret ->
        field = TextFieldValue(text, TextRange(caret.first.coerceIn(0, text.length), (caret.last + 1).coerceIn(0, text.length)))
        state.draft = text
    }
    val typed: (TextFieldValue) -> Unit = { v ->
        if (v.text != field.text) { history.record(v.text, v.selection.start, System.currentTimeMillis()); historyTick++ }
        field = v; state.draft = v.text
    }
    val step: (EditHistory.Step?) -> Unit = { s -> if (s != null) { put(s.text, s.caret until s.caret); historyTick++ } }

    // FIND AND REPLACE, over the text being edited
    val find = remember(state) { FindState() }
    var replacement by remember(state) { mutableStateOf("") }
    val matches = rememberMatches(remember(field.text) { listOf(field.text) }, if (find.open) find.query else "")
    val current = matches.getOrNull(find.current)
    val goTo: (Int) -> Unit = { i ->
        matches.getOrNull(i)?.let { m ->
            find.current = i
            // the match is selected in the text itself, which brings it into view
            field = field.copy(selection = TextRange(m.start.coerceAtMost(field.text.length), m.end.coerceAtMost(field.text.length)))
            runCatching { focus.requestFocus() }
        }
        Unit
    }
    platform.backHandler?.invoke(true, leave)
    // (composed after the editor's own Back, so while find is open Back closes it first)
    platform.backHandler?.invoke(find.open) { find.close() }

    val prefs = LocalFileViewerPrefs.current
    val style = (if (mono) MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp)
                 else MaterialTheme.typography.bodyLarge).scaled(prefs.textScale)
        .copy(color = MaterialTheme.colorScheme.onSurface, fontFamily = if (mono) FontFamily.Monospace else null)

    val copyThen = platform.saveCopyThen
    val copyPlain = platform.saveCopy
    val canCopy = copyThen != null || copyPlain != null
    /** The text as the file's bytes, or null (said) when a typed character doesn't exist in the file's encoding. */
    val bytesToWrite: () -> ByteArray? = {
        if (TextEdit.canEncode(state.draft, state.charset)) TextEdit.encode(state.draft, state.form, state.charset)
        else {
            state.note = "Some characters here don't exist in ${TextEdit.charsetLabel(state.charset)}, the encoding this file is in. ⋮ › Save as UTF-8 keeps them."
            state.noteIsError = true
            null
        }
    }
    val saveCopy: () -> Unit = {
        val text = state.draft
        bytesToWrite()?.let { bytes ->
            val name = state.source.name
            val mime = state.source.mime ?: "text/plain"
            if (copyThen != null) copyThen(name, mime, bytes) { ok ->
                // A SAVED COPY COUNTS AS SAVED: the text is kept (in the copy), so leaving no longer asks
                if (ok && state.editing && state.draft == text) {
                    state.base = text.replace("\r\n", "\n")
                    state.note = SAVED_COPY; state.noteIsError = false
                    dropDraft()
                }
            } else copyPlain?.invoke(name, mime, bytes)
        }
        Unit
    }
    val saveFile: () -> Unit = {
        val text = state.draft
        val bytes = bytesToWrite()
        if (bytes != null) {
            val charset = state.charset
            state.saving = true
            state.note = null
            state.noteIsError = false
            scope.launch {
                val r = withContext(Dispatchers.IO) {
                    runCatching {
                        // CHANGED UNDERNEATH? Another app (or a sync) may have written the file since it was
                        // opened; saving would silently put this text over that. Said once — the typed text
                        // stays, and a second Save is the person's decision to write over it.
                        val was = state.onDisk
                        if (was != null && !state.overwriteTold) {
                            val now = runCatching { state.source.read(was.size + 1) }.getOrNull()
                            if (now != null && !now.contentEquals(was)) {
                                state.overwriteTold = true
                                throw java.io.IOException("This file changed since it was opened. Copy your text if you need what's there now — Save again writes over it.")
                            }
                        }
                        save(state.source, bytes)
                    }
                }
                state.saving = false
                r.onSuccess {
                    state.onDisk = bytes
                    state.overwriteTold = false
                    state.saved = String(bytes, charset)
                    state.savedSize = bytes.size.toLong()
                    state.base = text.replace("\r\n", "\n")
                    state.note = SAVED
                    // (typing went on while it saved: that is parked again by the next beat)
                    if (!state.dirty) dropDraft()
                    if (closeAfterSave && !state.dirty) state.end()
                }.onFailure {
                    // The typed text stays exactly as it is.
                    state.note = it.message?.takeIf { m -> m.isNotBlank() } ?: "Couldn't save."
                    state.noteIsError = true
                }
            }
        }
    }

    // THE HOST'S KEYS (desktop: Ctrl+S, Ctrl+Shift+S, Ctrl+F, Ctrl+H, Ctrl+Z, Ctrl+Shift+Z) do what the buttons below do,
    // under the same conditions: nothing here is reachable by key alone, and no key does what its button wouldn't.
    OnFileCommand(FileCommands.SAVE, enabled = !state.saving) {
        if (state.writable) { if (state.dirty) saveFile() } else if (canCopy && state.dirty) saveCopy()
    }
    OnFileCommand(FileCommands.SAVE_COPY, enabled = canCopy && !state.saving) { saveCopy() }
    OnFileCommand(FileCommands.FIND) { find.open = true }
    OnFileCommand(FileCommands.REPLACE) { find.open = true }
    OnFileCommand(FileCommands.UNDO, enabled = !state.saving) { step(history.undo()) }
    OnFileCommand(FileCommands.REDO, enabled = !state.saving) { step(history.redo()) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            // what must never be squeezed out is on the right (Save, ⋮); the rest scrolls if a narrow phone with big type needs it
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = leave, enabled = !state.saving) { EuLabel(if (dirty) "Cancel" else "Done") }
                IconButton(onClick = { step(history.undo()) }, enabled = canUndo && !state.saving) { Icon(EditGlyphs.Undo, contentDescription = "Undo") }
                IconButton(onClick = { step(history.redo()) }, enabled = canRedo && !state.saving) { Icon(EditGlyphs.Redo, contentDescription = "Redo") }
            }
            // A FILE LENT TO READ keeps its changes as a copy: that is the button, from the start (never a Save that can only fail)
            if (state.writable) FilledTonalButton(enabled = dirty && !state.saving, onClick = saveFile) { EuLabel(if (state.saving) "Saving…" else "Save") }
            else if (canCopy) FilledTonalButton(enabled = dirty, onClick = saveCopy) { EuLabel("Save a copy…") }
            var menu by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { menu = true }) { Icon(EuIcons.More, contentDescription = "More") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    com.eumeter.look.EuMenuItem(text = { EuLabel("Find and replace") }, onClick = { menu = false; find.open = true })
                    com.eumeter.look.EuMenuItem(text = { EuLabel("Undo") }, enabled = canUndo, onClick = { step(history.undo()) })
                    com.eumeter.look.EuMenuItem(text = { EuLabel("Redo") }, enabled = canRedo, onClick = { step(history.redo()) })
                    if (canCopy && state.writable) com.eumeter.look.EuMenuItem(text = { EuLabel("Save a copy…") }, onClick = { menu = false; saveCopy() })
                    if (state.charset != Charsets.UTF_8) com.eumeter.look.EuMenuItem(
                        text = { EuLabel("Save as UTF-8 (now ${TextEdit.charsetLabel(state.charset)})") },
                        onClick = { menu = false; state.charset = Charsets.UTF_8; state.form = state.form.copy(bom = false); if (state.noteIsError) state.note = null },
                    )
                    platform.openWith?.let { open -> com.eumeter.look.EuMenuItem(text = { EuLabel("Open with…") }, onClick = { menu = false; open(state.source) }) }
                }
            }
        }
        // said on entering, before a word is typed: where the changes will go
        if (!state.writable) Text(
            if (canCopy) "Lent to read: your changes save as a copy." else "Lent to read: this file can't be changed here.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
        )
        state.note?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = if (state.noteIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
            )
        }
        if (find.open) {
            FindBar(find, matches.size, onStep = { goTo(it) })
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.weight(1f).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    if (replacement.isEmpty()) Text("Replace with", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    BasicTextField(
                        value = replacement, onValueChange = { replacement = it.replace("\n", "") }, singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                TextButton(enabled = current != null && !state.saving, onClick = {
                    current?.let { m ->
                        val t = field.text
                        if (m.end <= t.length) {
                            val next = t.replaceRange(m.start, m.end, replacement)
                            val at = m.start + replacement.length
                            history.record(next, at, System.currentTimeMillis(), whole = true); historyTick++
                            put(next, at until at)
                            // the matches after this one move up a place: the same index is the next one
                            if (find.current >= matches.size - 1) find.current = 0
                        }
                    }
                }) { EuLabel("Replace") }
                TextButton(enabled = matches.isNotEmpty() && !state.saving, onClick = {
                    val (next, n) = TextEdit.replaceAll(field.text, find.query, replacement)
                    if (n > 0) {
                        history.record(next, 0, System.currentTimeMillis(), whole = true); historyTick++
                        put(next, 0 until 0)
                        find.current = 0
                        state.note = "Replaced " + counted(n, "match", "matches") + ". Undo takes it back."
                        state.noteIsError = false
                    }
                }) { EuLabel("All") }
            }
        }
        HorizontalDivider()
        // every match marked in the text while find is open (a long file with thousands: the current one only)
        val hitBg = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
        val currentBg = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
        val marks = remember(matches, find.current, hitBg) {
            if (matches.isEmpty()) VisualTransformation.None else VisualTransformation { shown ->
                val cur = matches.getOrNull(find.current)?.let { it.start until it.end }
                val ranges = if (matches.size <= 800) matches.map { it.start until it.end } else listOfNotNull(cur)
                TransformedText(highlightMatches(AnnotatedString(shown.text), ranges.filter { it.last < shown.length }, cur, hitBg, currentBg), OffsetMapping.Identity)
            }
        }
        BasicTextField(
            value = field,
            onValueChange = { typed(it) },
            textStyle = style,
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = if (mono) KeyboardOptions(autoCorrectEnabled = false) else KeyboardOptions.Default,
            visualTransformation = marks,
            // Bounded height: the field scrolls itself.
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).focusRequester(focus),
        )
    }
    if (state.asking) AlertDialog(
        onDismissRequest = { state.asking = false },
        title = { Text("Discard changes?") },
        confirmButton = { TextButton(onClick = { discard() }) { EuLabel("Discard", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { state.asking = false }) { EuLabel("Keep editing") } },
    )
}

/** Undo and Redo: Material's core icons have neither; drawn in the family's outlined 24 dp style (2 px strokes). */
internal object EditGlyphs {
    private fun stroked(name: String, draw: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f, autoMirror = true).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round, pathBuilder = draw)
        }.build()

    /** An arrow turning back to the left. */
    val Undo: ImageVector by lazy {
        stroked("Undo") {
            moveTo(9f, 14f); lineTo(4f, 9f); lineTo(9f, 4f)
            moveTo(4f, 9f); lineTo(14.5f, 9f)
            arcTo(5.5f, 5.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = 14.5f, y1 = 20f)
            lineTo(11f, 20f)
        }
    }
    /** Its mirror: forward again. */
    val Redo: ImageVector by lazy {
        stroked("Redo") {
            moveTo(15f, 14f); lineTo(20f, 9f); lineTo(15f, 4f)
            moveTo(20f, 9f); lineTo(9.5f, 9f)
            arcTo(5.5f, 5.5f, 0f, isMoreThanHalf = true, isPositiveArc = false, x1 = 9.5f, y1 = 20f)
            lineTo(13f, 20f)
        }
    }
}
