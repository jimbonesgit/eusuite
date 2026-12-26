package com.eumeter.eubooks

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.eubooks.core.Annotation
import com.eumeter.eubooks.core.Fold
import com.eumeter.eubooks.core.KindleSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The note being written: on [row], which is made when the note is kept where it is [fresh], [joins] then becoming one with it. [text]: what stands in the box at first. */
internal class Noting(val row: Annotation, val fresh: Boolean = false, val joins: List<Annotation> = emptyList(), val text: String = row.note, /** The notes that were shown when the box was opened, of the highlights that become one too. */ val over: List<String> = if (fresh) joins.flatMap { it.heads } else row.heads)

/** The note that was being typed in [book] when eubooks was closed or ended, to go on with; null when none was. */
internal fun Store.halfTyped(book: String): Noting? = draft(book)?.let { d ->
    val joins = d.joins.mapNotNull { mark(it) }
    // (kept half typed by the eubooks before, which did not say which notes it had shown: those that stand in the note it began with)
    val over = if (d.fresh && d.over.isEmpty()) joins.filter { j -> j.note.isNotBlank() && d.row.note.contains(j.note.trim()) }.flatMap { it.heads } else d.over
    Noting(if (d.fresh) d.row else mark(d.row.uid) ?: d.row, d.fresh, joins, d.text, over) }

/**
 * THE NOTE'S BOX, one for a book and for a PDF. What is typed is kept while it is typed ([Draft]). WHAT WAS TYPED IS
 * NEVER LOST BY A PRESS BESIDE THE BOX, OR BY BACK (the second walk): those keep the note as Keep does, and say so. Only
 * Cancel, which says what it does, lets typed words go. With nothing typed (or a note emptied, which may be a slip) they
 * leave all as it was. The box says the note and nothing else of the highlight, and the note takes the place of the one
 * that stood when the box was opened: one that came from another device meanwhile is kept with it (Store.note).
 * [onKept]: the highlight as it stands with its note, and whether that was by leaving the box.
 */
@Composable
internal fun NoteBox(n: Noting, book: String, store: Store, onLeave: () -> Unit, onKept: (Annotation, Boolean) -> Unit) {
    val a = n.row; val host = LocalHost.current; val colors = MaterialTheme.colorScheme
    var field by remember(n) { mutableStateOf(fieldOf(n.text)) }
    // every letter is held at once, and on the disk a moment after the last
    fun typed(f: androidx.compose.ui.text.input.TextFieldValue) {
        val new = f.text != field.text; field = f
        if (new) store.typing(Draft(book, a, f.text, n.over, n.fresh, n.joins.map { it.uid }))
    }
    LaunchedEffect(field.text) { if (field.text != n.text) { kotlinx.coroutines.delay(400); withContext(Dispatchers.IO) { store.keepDrafts() } } }
    fun leave() { store.typed(book); onLeave() }
    fun keep(by: Boolean) {
        val text = field.text.trim()
        if (n.fresh) { store.make(a.copy(note = text), n.joins, merged = a.note, over = n.over); store.chooseMark(Mark.of(a.colour)) }
        // (only a note that was changed is said: the same words said again would bring back an old note over a newer one)
        else if (text != a.note.trim()) store.note(a, text, n.over)
        store.typed(book); onKept(store.mark(a.uid) ?: a.copy(note = text), by)
    }
    fun dismiss() { if (field.text.isNotBlank() && field.text.trim() != a.note.trim()) keep(true) else leave() }
    host.Back(true) { dismiss() }
    // WHERE THERE IS LITTLE HEIGHT (a phone on its side with its keyboard up leaves some 150 dp) the box is the field and
    // its two buttons: no name over it, one line to begin with, and what is over it scrolls, so Keep and Cancel stay in sight
    // (the page this stands over is what the keyboard leaves)
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) { val low = maxHeight < 320.dp
    AlertDialog(onDismissRequest = { dismiss() },
        title = if (low) null else ({ Text(if (a.note.isBlank()) "Note" else "Edit note") }),
        text = { Column(Modifier.verticalScroll(rememberScrollState(), reverseScrolling = low)) {
            val focus = LocalFocusManager.current
            // the words the note is about
            Text("“" + a.words.replace('\n', ' ').trim() + "”", Modifier.padding(bottom = 10.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
            if (a.apart) Text(APART, Modifier.padding(bottom = 10.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            // the field has the keys the moment it is there, and what was typed before they landed (Keys.kt)
            OutlinedTextField(field, { typed(it) }, Modifier.fillMaxWidth().onPreviewKeyEvent { e ->
                // Tab goes on to Cancel and Keep, as in any box; it wrote a tab, and the buttons could not be reached by keys
                if (e.key == Key.Tab) { if (e.type == KeyEventType.KeyDown) focus.moveFocus(if (e.isShiftPressed) FocusDirection.Previous else FocusDirection.Next); true } else false
            }.typedAtOnce { typed(field.typed(it)) }, minLines = if (low) 1 else 3, placeholder = { Text("Your note") })
        } },
        confirmButton = { FilledTonalButton(onClick = { keep(false) }) { Text("Keep") } },
        dismissButton = { TextButton(onClick = { leave() }) { Text("Cancel") } })
    }
}

/** Said under a note that two devices wrote apart (core Marks). */
internal const val APART = "Written on two devices at once: both are here, one under the other."
/** Said of a highlight removed on one device while its note was being written on another. */
internal const val RESCUED = "Removed on another device before this note reached it. Kept for the note."

/** Kindle's own words, where the highlight stands on others (its place given by hand, or found nearly): they are never out of sight. Null when they are the same. */
internal fun kindleWords(a: Annotation): String? = a.quote.takeIf { KindleSource.isKindle(a.source) && it.isNotBlank() && a.anchor?.exact?.isNotBlank() == true && Fold.key(it).removeSuffix("...").trim() !in Fold.key(a.anchor!!.exact) && Fold.key(a.anchor!!.exact) !in Fold.key(it) }

/** What stands under a highlight's words in every list of them: its note, whole; what is to be known of it. */
@Composable
internal fun UnderMark(a: Annotation) {
    val colors = MaterialTheme.colorScheme
    if (a.note.isNotBlank()) Text(a.note, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic)
    val small = MaterialTheme.typography.labelSmall
    if (a.apart) Text(APART, color = colors.onSurfaceVariant, style = small)
    if (a.rescued) Text(RESCUED, color = colors.onSurfaceVariant, style = small)
    kindleWords(a)?.let { Text("Kindle's words: “" + it.replace('\n', ' ').trim() + "”", color = colors.onSurfaceVariant, style = small, maxLines = 4, overflow = TextOverflow.Ellipsis) }
}

/** A highlight's note, read right where the highlight was pressed; a long one scrolls. */
@Composable
internal fun NoteShown(note: String) = SelectionContainer {
    Text(note, Modifier.heightIn(max = 160.dp).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium)
}
