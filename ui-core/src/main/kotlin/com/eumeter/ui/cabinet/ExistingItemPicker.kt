package com.eumeter.ui.cabinet

import com.eumeter.look.EuLabel
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** One thing that can be picked: a metric, a note, a cabinet (for a door) or a room. */
data class PickItem(
    val key: String,
    val name: String,
    val kind: String,
    val where: String = "",
    val isNote: Boolean = false,
    /** A cabinet: picking it puts a DOOR to it here — a window onto the
     *  cabinet, the same act as a window onto a metric. */
    val isCabinet: Boolean = false,
    /** A room: picking it puts its door out here. */
    val isRoom: Boolean = false,
    /** Housed on THIS surface with no panel or door on it yet — the top of
     *  the list (Jim, 2026-11-07: "things with no existing door at the
     *  top … add another door for the others below"). */
    val noPanelHere: Boolean = false,
) {
    /** A metric or a note — something that can be archived. */
    val isArchivable: Boolean get() = !isCabinet && !isRoom
}

/**
 * PICK SOMETHING YOU ALREADY HAVE — folded (Jim, 2026-11-07: "think
 * about a big library user … have things collapsed until requested").
 *
 * - a search field first, matching name, kind and place; typing opens
 *   whatever matches;
 * - HERE, NO PANEL YET first: whatever is housed on this surface with no
 *   panel or door on it — cabinets, rooms, then metrics by kind, notes;
 * - ANOTHER WINDOW below: cabinets BY PLACE (home's, then each chain in
 *   tree order), metrics by kind, notes by the cabinet they are filed in;
 * - every group is a closed drop-down with its count until tapped. Only a
 *   list of one short group shows open (FoldedGroups).
 * - the archive box on a metric or note, with its ask (Jim: "users might
 *   see things they had wanted to delete listed … quickly archive them so
 *   not in the way"), when the host passes [onArchive].
 */
@Composable
fun ExistingItemPicker(
    choices: List<PickItem>,
    onPick: (PickItem) -> Unit,
    modifier: Modifier = Modifier,
    maxHeight: Dp = 420.dp,
    onArchive: ((PickItem) -> Unit)? = null,
) {
    var query by remember { mutableStateOf("") }
    val q = query.trim()
    val groups = remember(choices, q) { pickGroups(choices, q) }
    var askArchive by remember { mutableStateOf<PickItem?>(null) }
    Column(modifier.fillMaxWidth()) {
        FoldSearchField(query, { query = it })
        Spacer(Modifier.height(6.dp))
        FoldedGroups(
            groups = groups, query = q, itemKey = { it.key }, maxHeight = maxHeight,
            emptyText = "Nothing to pick from yet.", noMatchText = "Nothing matches “$q”.",
        ) { item ->
            FoldRow(
                name = item.name,
                // The group already names a metric's kind; a note's row says note or to-do.
                detail = if (item.isNote) item.kind else "",
                onClick = { onPick(item) },
            ) {
                if (onArchive != null && item.isArchivable) com.eumeter.ui.note.LabelTooltip("Archive") {
                    IconButton(onClick = { askArchive = item }) {
                        Icon(Icons.Outlined.Archive, contentDescription = "Archive")
                    }
                }
            }
        }
    }
    askArchive?.let { item -> ArchiveAsk(item, onConfirm = { askArchive = null; onArchive?.invoke(item) }, onDismiss = { askArchive = null }) }
}

/** THE ASK before anything is archived (Jim: "any time something is
 *  deleted or archived it should confirm"), saying where it comes back from. */
@Composable
fun ArchiveAsk(item: PickItem, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Archive “${item.name}”?") },
        text = {
            Text(
                if (item.isNote) "Every word and every version is kept, and Manage › Archived brings it back to where it was."
                else "Its history is kept, and Manage › Archived brings it back.",
            )
        },
        confirmButton = { TextButton(onClick = onConfirm) { EuLabel("Archive") } },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

/**
 * The ask before a DELETE from the "No panel here" list (Jim,
 * 2026-11-08: "should have a delete as well as the add to grid"). A row
 * going always asks; the archive is named as the way that keeps it.
 */
@Composable
fun DeleteAsk(item: PickItem, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete “${item.name}”?") },
        text = {
            Text(
                when {
                    item.isCabinet -> "The cabinet goes, with any cabinets inside it and every cabinet door to them. " +
                        "Its notes are archived, not deleted — Manage › Archived brings them back."
                    item.isNote -> "Every word and every version goes, for good. Archive keeps it instead."
                    else -> "Every entry goes, for good. Archive keeps its history instead."
                },
            )
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Delete", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) } },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

/** The groups of the "Something you have" picker, filtered by [q], in reading order. */
internal fun pickGroups(choices: List<PickItem>, q: String): List<FoldGroup<PickItem>> {
    val shown = if (q.isBlank()) choices else choices.filter { foldMatches(q, it.name, it.kind, it.where) }
    val byName = compareBy<PickItem> { it.name.lowercase() }
    val out = ArrayList<FoldGroup<PickItem>>()
    // HERE, NO PANEL YET: cabinets, rooms, each kind, notes.
    val here = shown.filter { it.noPanelHere }
    if (here.isNotEmpty()) {
        val section = "Here, no tile yet"
        here.groupBy {
            when { it.isCabinet -> "Cabinets"; it.isRoom -> "Rooms"; it.isNote -> "Notes and to-dos"; else -> it.kind }
        }.toSortedMap(compareBy<String> { when (it) { "Cabinets" -> 0; "Rooms" -> 1; "Notes and to-dos" -> 3; else -> 2 } }.thenBy { it.lowercase() })
            .forEach { (title, list) -> out += FoldGroup("p:$title", title, list.sortedWith(byName), section) }
    }
    val rest = shown.filter { !it.noPanelHere && !it.isRoom }
    val section = if (here.isNotEmpty()) "Another window" else null
    // CABINETS AS A TREE (Jim, 2026-11-09: "navigation … collapsed
    // entries, pursue through, filters" — never "a massive list"): home's
    // cabinets as one group, each deeper chain nested under its cabinet.
    out += placeTree("c", "Cabinets at home", "Cabinets in", rest.filter { it.isCabinet }, byName, section)
    // Metrics by kind (FoldedGroups previews a long kind).
    rest.filter { !it.isNote && !it.isCabinet }.groupBy { it.kind }.toSortedMap(compareBy { it.lowercase() }).forEach { (kind, list) ->
        out += FoldGroup("m:$kind", kind, list.sortedWith(byName), section)
    }
    // Notes as the cabinet tree they are filed in: a cabinet, its drawers under it, each closed until opened.
    out += placeTree("n", "Notes not in a cabinet", "Notes in", rest.filter { it.isNote }, byName, section)
    return out
}

/**
 * Items keyed by a place path ("Work \u203a Projects \u203a 2026") as nested
 * groups: one root per top-level place, drawers nested under it in path
 * order, the items of each place at its own level. Blank place = [rootTitle].
 */
private fun placeTree(
    prefix: String, rootTitle: String, inTitle: String,
    items: List<PickItem>, byName: Comparator<PickItem>, section: String?,
): List<FoldGroup<PickItem>> {
    val sep = " \u203a "
    class Node(val title: String, val key: String) {
        val items = ArrayList<PickItem>(); val kids = LinkedHashMap<String, Node>()
        fun group(): FoldGroup<PickItem> = FoldGroup(key, title, items.sortedWith(byName), section,
            kids.values.sortedBy { it.title.lowercase() }.map { it.group() })
    }
    val roots = LinkedHashMap<String, Node>()
    items.sortedWith(byName).forEach { item ->
        val path = item.where.split(sep).map { it.trim() }.filter { it.isNotEmpty() }
        if (path.isEmpty()) { roots.getOrPut("") { Node(rootTitle, "$prefix:") }.items += item; return@forEach }
        var node = roots.getOrPut(path[0]) { Node("$inTitle ${path[0]}", "$prefix:${path[0]}") }
        var key = "$prefix:${path[0]}"
        path.drop(1).forEach { seg -> key += sep + seg; node = node.kids.getOrPut(seg) { Node(seg, key) } }
        node.items += item
    }
    return roots.entries.sortedWith(compareBy<Map.Entry<String, Node>> { it.key.isNotBlank() }.thenBy { it.key.lowercase() })
        .map { it.value.group() }
}

/**
 * NO PANEL HERE (Jim, 2026-11-07): what is housed on this surface with
 * nothing on the grid for it, folded the same way. A tap opens a note or
 * metric, or puts a cabinet's or room's door back; the + puts a panel
 * back; the archive box (with its ask) is the explicit act the removal no
 * longer performs.
 */
@Composable
fun NoPanelList(
    items: List<PickItem>,
    onOpen: (PickItem) -> Unit,
    onPut: (PickItem) -> Unit,
    onArchive: (PickItem) -> Unit,
    /** Delete for good (a metric, a note, a cabinet), after its ask; null hides the bin. */
    onDelete: ((PickItem) -> Unit)? = null,
    maxHeight: Dp = 440.dp,
) {
    var query by remember { mutableStateOf("") }
    val q = query.trim()
    val groups = remember(items, q) {
        val shown = if (q.isBlank()) items else items.filter { foldMatches(q, it.name, it.kind) }
        shown.groupBy {
            when { it.isCabinet -> "Cabinets"; it.isRoom -> "Rooms"; it.isNote -> "Notes and to-dos"; else -> it.kind }
        }.toSortedMap(compareBy<String> { when (it) { "Cabinets" -> 0; "Rooms" -> 1; "Notes and to-dos" -> 3; else -> 2 } }.thenBy { it.lowercase() })
            .map { (title, list) -> FoldGroup("np:$title", title, list.sortedBy { it.name.lowercase() }) }
    }
    var askArchive by remember { mutableStateOf<PickItem?>(null) }
    var askDelete by remember { mutableStateOf<PickItem?>(null) }
    Column(Modifier.fillMaxWidth()) {
        if (items.size > OPEN_ALONE_UP_TO) {
            FoldSearchField(query, { query = it }, placeholder = "Find by name or kind")
            Spacer(Modifier.height(6.dp))
        }
        FoldedGroups(groups = groups, query = q, itemKey = { it.key }, maxHeight = maxHeight) { item ->
            FoldRow(
                name = item.name,
                detail = if (item.isCabinet || item.isRoom) "" else item.kind,
                onClick = { if (item.isCabinet || item.isRoom) onPut(item) else onOpen(item) },
            ) {
                com.eumeter.ui.note.LabelTooltip("Put here") {
                    IconButton(onClick = { onPut(item) }) {
                        Icon(Icons.Outlined.Add, contentDescription = "Put here")
                    }
                }
                if (item.isArchivable) com.eumeter.ui.note.LabelTooltip("Archive") {
                    IconButton(onClick = { askArchive = item }) {
                        Icon(Icons.Outlined.Archive, contentDescription = "Archive")
                    }
                }
                // DELETE beside the archive (Jim, 2026-11-08) — never on a
                // room, which has its own settings for that.
                if (onDelete != null && !item.isRoom) com.eumeter.ui.note.LabelTooltip("Delete") {
                    IconButton(onClick = { askDelete = item }) {
                        Icon(Icons.Outlined.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
    askArchive?.let { item -> ArchiveAsk(item, onConfirm = { askArchive = null; onArchive(item) }, onDismiss = { askArchive = null }) }
    askDelete?.let { item -> DeleteAsk(item, onConfirm = { askDelete = null; onDelete?.invoke(item) }, onDismiss = { askDelete = null }) }
}

/** A panel that left a grid — drawer, cabinet door, room door, window or metric panel — kept so it can come back whole. [kind] is LayoutDiff.shownKind. */
data class RemovedPanelItem(val id: String, val name: String, val kind: String, val count: Int, val removedAt: Long)

/**
 * REMOVED PANELS (Jim, 2026-11-09): every panel that left a grid with
 * content, whichever device did it or noticed it — the list is a synced
 * table of the record — newest first; Restore puts one back as it was,
 * contents, order and nesting included.
 */
@Composable
fun RemovedPanelsList(
    items: List<RemovedPanelItem>,
    onRestore: (RemovedPanelItem) -> Unit,
    maxHeight: Dp = 440.dp,
) {
    val clockHidden = com.eumeter.look.EuClock.hidden
    val fmt = remember(clockHidden) { java.text.SimpleDateFormat(if (clockHidden) "yyyy/MM/dd" else "yyyy/MM/dd HH:mm", java.util.Locale.getDefault()) }
    Column(
        Modifier.fillMaxWidth().heightIn(max = maxHeight)
            .verticalScroll(androidx.compose.foundation.rememberScrollState()),
    ) {
        items.forEach { item ->
            val what = when (item.kind) {
                "drawer" -> "drawer \u00b7 ${item.count} thing${if (item.count == 1) "" else "s"}"
                "cabinet door", "room door" -> item.kind
                else -> "tile"
            }
            FoldRow(
                name = item.name,
                detail = "$what \u00b7 ${fmt.format(java.util.Date(item.removedAt))}",
                onClick = { onRestore(item) },
            ) {
                TextButton(onClick = { onRestore(item) }) { EuLabel("Restore") }
            }
        }
    }
}
