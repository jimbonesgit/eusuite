package com.eumeter.ui.files

import com.eumeter.look.*

import androidx.compose.material3.FilledTonalButton
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * EDITING A TEXT FILE (text, code, data, markdown source) — only where the
 * host can write ([FilePlatform.save]) and only a file read whole. Sleek
 * until asked: one "Edit" chip beside the viewer's own; the editor is the
 * text and a Save. Typing is never lost: a failed save keeps the editor and
 * says why; leaving with changes asks first.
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
) {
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
    /** A quiet line beside the buttons: "Saved", or why a save failed. */
    var note by mutableStateOf<String?>(null)
    var noteIsError by mutableStateOf(false)
    var asking by mutableStateOf(false)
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
        editing = true
    }

    fun end() {
        editing = false
        asking = false
        draft = ""
        base = ""
        if (noteIsError) note = null
    }
}

@Composable
internal fun rememberEditState(source: FileSource, loaded: Loaded, startEditing: Boolean, onSaved: (Long) -> Unit = {}): EditState {
    val platform = LocalFilePlatform.current
    val offered = platform.save != null && platform.canSave(source)
    val state = remember(source, loaded, offered) {
        EditState(
            source, loaded.text, offered,
            if (!offered) null else TextEdit.refusal(loaded.bytes, loaded.truncated, loaded.failed),
            onDisk = loaded.bytes.takeIf { !loaded.truncated && !loaded.failed },
        )
    }
    LaunchedEffect(state) { if (startEditing && state.offered && state.refusal == null && state.text != null) state.begin() }
    val told = rememberUpdatedState(onSaved)
    LaunchedEffect(state, state.savedSize) { state.savedSize?.let { told.value(it) } }
    return state
}

/**
 * The viewer's Edit chip, or why it can't edit (quietly), or nothing when the
 * host can't write. [caretAt]: where the reader is looking, asked at the tap.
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
        return
    }
    ToolIcon(EuIcons.Edit, "Edit") { state.begin(caretAt()) }
    state.note?.takeIf { !state.noteIsError }?.let {
        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
    }
    FadeSaved(state)
}

/** "Saved" shows for a moment, then goes. */
@Composable
private fun FadeSaved(state: EditState) {
    LaunchedEffect(state.note) {
        if (state.note == SAVED && !state.noteIsError) {
            delay(1800)
            if (state.note == SAVED) state.note = null
        }
    }
}

private const val SAVED = "Saved"

/**
 * The editor: a bar (a quiet note, Cancel/Done, Save) over a full-height
 * scrolling text field. [closeAfterSave]: markdown goes back to the
 * rendered page once saved; text stays in the editor.
 */
@Composable
internal fun TextEditor(state: EditState, mono: Boolean, closeAfterSave: Boolean) {
    val platform = LocalFilePlatform.current
    val save = platform.save ?: return
    val scope = rememberCoroutineScope()
    val dirty = state.dirty
    val leave = {
        if (!state.saving) { if (state.dirty) state.asking = true else state.end() }
    }
    platform.backHandler?.invoke(true, leave)
    val tell = rememberUpdatedState(platform.onUnsavedChange)
    LaunchedEffect(dirty) { tell.value?.invoke(dirty) }
    DisposableEffect(Unit) { onDispose { tell.value?.invoke(false) } }
    FadeSaved(state)

    // ENTERING THE EDITOR IS READY TO TYPE: the caret where the reader was
    // (or at the end), the field focused, the keyboard up — no second tap.
    var field by remember(state) {
        val at = (state.caret ?: state.draft.length).coerceIn(0, state.draft.length)
        mutableStateOf(TextFieldValue(state.draft, TextRange(at)))
    }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(state) { runCatching { focus.requestFocus() }; keyboard?.show() }

    val prefs = LocalFileViewerPrefs.current
    val style = (if (mono) MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp)
                 else MaterialTheme.typography.bodyLarge).scaled(prefs.textScale)
        .copy(color = MaterialTheme.colorScheme.onSurface, fontFamily = if (mono) FontFamily.Monospace else null)

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                state.note ?: "",
                style = MaterialTheme.typography.bodySmall,
                color = if (state.noteIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f).padding(start = 4.dp),
            )
            TextButton(onClick = leave, enabled = !state.saving) { EuLabel(if (dirty) "Cancel" else "Done") }
            // A SAVE THAT FAILED (the file was lent read-only, the place went away): the typed text can still be
            // kept, as a new file the person names and places (the host's save-as). Only after a failure.
            val copy = platform.saveCopy
            if (copy != null && dirty && state.noteIsError && !state.saving) TextButton(onClick = {
                copy(state.source.name, state.source.mime ?: "text/plain", TextEdit.encode(state.draft, state.form))
            }) { EuLabel("Save a copy…") }
            FilledTonalButton(
                enabled = dirty && !state.saving,
                onClick = {
                    val text = state.draft
                    val form = state.form
                    state.saving = true
                    state.note = null
                    state.noteIsError = false
                    scope.launch {
                        val bytes = TextEdit.encode(text, form)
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
                            state.saved = String(bytes, Charsets.UTF_8)
                            state.savedSize = bytes.size.toLong()
                            state.base = text.replace("\r\n", "\n")
                            state.note = SAVED
                            if (closeAfterSave && !state.dirty) state.end()
                        }.onFailure {
                            // The typed text stays exactly as it is.
                            state.note = it.message?.takeIf { m -> m.isNotBlank() } ?: "Couldn't save."
                            state.noteIsError = true
                        }
                    }
                },
            ) { EuLabel(if (state.saving) "Saving…" else "Save") }
        }
        HorizontalDivider()
        BasicTextField(
            value = field,
            onValueChange = { field = it; state.draft = it.text },
            textStyle = style,
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = if (mono) KeyboardOptions(autoCorrectEnabled = false) else KeyboardOptions.Default,
            // Bounded height: the field scrolls itself.
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).focusRequester(focus),
        )
    }
    if (state.asking) AlertDialog(
        onDismissRequest = { state.asking = false },
        title = { Text("Discard changes?") },
        confirmButton = { TextButton(onClick = { state.end() }) { EuLabel("Discard", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { state.asking = false }) { EuLabel("Keep editing") } },
    )
}
