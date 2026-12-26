package com.eumeter.ui.filesmanager

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuLabel
import com.eumeter.ui.files.counted
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * "MOVE TO… / COPY TO…" (docs/FILES_ROADMAP.md §9.2, GNOME's Files): the
 * things stay where they are while a folder is chosen in a small window,
 * then go there. The plain half: what the chooser's choice becomes.
 *
 * It becomes a PASTE, nothing else: a [Clip] handed to the window's
 * [Paster], so a name already there is asked about, the host's own progress
 * shows, and the Undo (and its redo) is made from what really landed,
 * exactly as for Ctrl+V and a drop. The clipboard is not touched: whatever
 * waits there to be pasted still waits.
 */
internal object MoveTo {
    /** "Move “a.txt” to…", "Copy 3 items to…". */
    fun title(items: List<Item>, move: Boolean): String =
        (if (move) "Move " else "Copy ") + (items.singleOrNull()?.let { "“${it.name}”" } ?: counted(items.size, "item")) + " to…"

    /** The button: the words a drop over a folder shows ([DropRules.words]). */
    fun verb(move: Boolean): String = if (move) "Move here" else "Copy here"

    /** Where the chooser opens: the folder the things are in (so one step up or down is near), else [here]. */
    fun start(items: List<Item>, here: Loc): Loc = items.firstOrNull()?.let { parentOf(it.loc) } ?: here

    /**
     * Why [items] can't go into [into] this way, or null when they can: the
     * refusals a paste and a drop give ([Paster.block], [DropRules.decide]).
     * [closed]: nothing can be put in [into] at all (a collection, eumeter's
     * own folders, a place that is a screen).
     */
    fun refused(items: List<Item>, move: Boolean, into: Loc, closed: Boolean): String? = when {
        items.isEmpty() -> "Nothing chosen"
        closed -> "Nothing can be put here"
        items.any { it.isDir && DropRules.inside(into, it.loc) } -> "Not into itself"
        move && items.all { parentOf(it.loc) == into } -> "Already here"
        else -> null
    }

    /** What is handed to the [Paster] for [into]; null when [refused]. */
    fun plan(items: List<Item>, move: Boolean, into: Loc, closed: Boolean): Clip? =
        if (refused(items, move, into, closed) != null) null else Clip(items, move)

    /** A place the chooser can jump to. [id] is the side list's own id for it ([SideOrder]). */
    data class Place(val id: String, val label: String, val loc: Loc)

    /**
     * THE PLACES TO JUMP TO, IN THE SIDE LIST'S ORDER: the suggested order
     * (home first, the person's bookmarks before the usual places, then
     * drives) re-ordered as the person dragged the side list ([stored],
     * [SideOrder.shown]). Never by name. Each place once.
     */
    fun places(home: List<Place>, bookmarks: List<Place>, usual: List<Place>, stored: List<String>?): List<Place> {
        val all = (home + bookmarks + usual).distinctBy { it.id }.distinctBy { it.loc }
        val byId = all.associateBy { it.id }
        return SideOrder.shown(all.map { it.id }, stored).mapNotNull { byId[it] }
    }
}

/**
 * The chooser itself: where it is (crumbs, each a step up), a "Places" list
 * to jump elsewhere, the folders here in the order this folder is sorted in,
 * and the one button. Folders only: a file is never a place to put things.
 */
@Composable
internal fun FolderChooser(lib: FilesHost, prefs: UiPrefs, items: List<Item>, move: Boolean, here: Loc,
                           closed: (Loc) -> Boolean, onDismiss: () -> Unit, onChosen: (Clip, Loc) -> Unit) {
    var at by remember(items, move) { mutableStateOf(MoveTo.start(items, here)) }
    val showHidden = prefs.showHidden
    val listing by produceState<Result<List<Item>>?>(null, at, showHidden, lib.browseVersion) {
        value = null
        value = withContext(Dispatchers.IO) { runCatching { listAny(lib, at, showHidden) } }
    }
    val sort = FileSort.flowFor(prefs, at)
    val folders = remember(listing, sort) { ListColumns.ordered(listing?.getOrNull().orEmpty().filter { it.isDir }, sort.key, !sort.ascending) }
    val places = remember(lib.browseRoots, lib.quickPlaces, prefs.bookmarks, prefs.sideOrder) {
        fun id(l: Loc) = l.root + "|" + l.path
        val roots = lib.browseRoots.filter { it.mounted }
        MoveTo.places(
            home = roots.filter { it.kind == RootKind.HOME }.map { MoveTo.Place("p:" + id(it.loc), it.label, it.loc) },
            bookmarks = prefs.bookmarks.filter { it.isDir }.map { MoveTo.Place("b:" + id(it.loc), it.label, it.loc) },
            usual = (lib.quickPlaces + roots.filter { it.kind != RootKind.HOME }).map { MoveTo.Place("p:" + id(it.loc), it.label, it.loc) },
            stored = prefs.sideOrder,
        )
    }
    val why = MoveTo.refused(items, move, at, closed(at))
    var placesOpen by remember { mutableStateOf(false) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(MoveTo.title(items, move), maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column {
                // WHERE THE CHOOSER IS: every step of the way there, each a tap back up; selectable like any path shown
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).horizontalScroll(rememberScrollState(Int.MAX_VALUE)), verticalAlignment = Alignment.CenterVertically) {
                        val crumbs = lib.crumbs(at).ifEmpty { listOf(lib.label(at) to at) }
                        crumbs.forEachIndexed { n, (label, loc) ->
                            if (n > 0) Text(" › ", color = muted, style = MaterialTheme.typography.bodyMedium)
                            val last = n == crumbs.lastIndex
                            Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                                color = if (last) MaterialTheme.colorScheme.onSurface else muted,
                                modifier = if (last) Modifier else Modifier.clickable { at = loc }.padding(vertical = 6.dp))
                        }
                    }
                    if (places.isNotEmpty()) Box {
                        TextButton(onClick = { placesOpen = true }) { EuLabel("Places") }
                        DropdownMenu(expanded = placesOpen, onDismissRequest = { placesOpen = false }) {
                            places.forEach { p -> com.eumeter.look.EuMenuItem(text = { EuLabel(p.label) }, onClick = { placesOpen = false; at = p.loc }) }
                        }
                    }
                }
                lib.pathOf(at)?.let { path ->
                    SelectionContainer { Text(path, style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                // the folders here; the list scrolls inside the window so the buttons below never leave it
                Box(Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 320.dp)) {
                    val l = listing
                    when {
                        l == null -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 12.dp))
                        l.isFailure -> Text("This folder can't be read: ${l.exceptionOrNull()?.message ?: "the ${lib.deviceNoun} didn't say why"}.",
                            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                        folders.isEmpty() -> Text("No folders in here.", color = muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 12.dp))
                        else -> BarLazyColumn(Modifier.fillMaxWidth()) {
                            items(folders, key = { it.loc.root + "|" + it.loc.path }) { f ->
                                // one of the things being put away can't take them: shown, quieter, and said why when entered
                                val self = items.any { it.isDir && it.loc == f.loc }
                                Row(Modifier.fillMaxWidth().clickable { at = f.loc }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Outlined.Folder, null, tint = muted, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(12.dp))
                                    Text(f.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        color = if (self) muted else MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
                if (why != null) Text(why, style = MaterialTheme.typography.bodySmall, color = muted, modifier = Modifier.padding(top = 4.dp))
            }
        },
        confirmButton = {
            FilledTonalButton(enabled = why == null, onClick = { MoveTo.plan(items, move, at, closed(at))?.let { onChosen(it, at) } }) { EuLabel(MoveTo.verb(move)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}
