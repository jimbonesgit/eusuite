package com.eumeter.ui.cabinet

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import com.eumeter.ui.files.EuLabel
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Somewhere a WINDOW can be placed, or a note filed: the record's home, a
 * drawer or cabinet surface, or a room (where a window onto a general note
 * is a super-room window — the note stays general). The host names them;
 * [key] is its own handle back.
 *
 * The destinations form a TREE (FILING_CABINET_SPEC.md §16: "Home, then
 * Unsorted, then the other cabinets, each with its drawers beneath").
 * [label] is the node's OWN name — never a joined chain — and [parentKey]
 * links it to the node above; the picker draws the nesting, collapsed
 * until you go looking (things in drawers are findable AND out of sight).
 */
data class WindowDestination(
    val key: String,
    val label: String,
    val detail: String = "",
    /** The node above this one; null = top level (Home, Unsorted, a cabinet, a room). */
    val parentKey: String? = null,
    /**
     * Where the thing already is. Shown in its place and expanded so the
     * tree opens on it, greyed and not pickable — filing something where it
     * is means nothing — except as the parent of a NEW drawer.
     */
    val current: Boolean = false,
    /**
     * A recently used destination (File-in's device-local ledger): a copy
     * of a tree row, lifted into the small group above the tree. Its tree
     * row stays where it belongs, so the tree never has holes.
     */
    val recent: Boolean = false,
    /** FILE-IN: the names of the notes already filed here, shown greyed
     *  under the row when it is opened — for reference while choosing
     *  (Jim, 2026-10-22). Empty for the window picker. */
    val contents: List<String> = emptyList(),
)

/** "Work › Invoices" — the labels down the chain to [key]; null if [key] is not here. */
fun List<WindowDestination>.pathLabel(key: String): String? {
    val byKey = filter { !it.recent }.associateBy { it.key }
    var cur = byKey[key] ?: firstOrNull { it.key == key } ?: return null
    val parts = ArrayDeque<String>()
    var hops = 0
    while (true) {
        parts.addFirst(cur.label)
        val p = cur.parentKey ?: break
        if (hops++ >= 32) break
        cur = byKey[p] ?: break
    }
    return parts.joinToString(" › ")
}

/** The keys of every node above [key] (nearest first), for opening the path to it. */
internal fun List<WindowDestination>.ancestorKeys(key: String): List<String> {
    val byKey = filter { !it.recent }.associateBy { it.key }
    val out = mutableListOf<String>()
    var cur = byKey[key]?.parentKey
    var hops = 0
    while (cur != null && hops++ < 32) { out += cur; cur = byKey[cur]?.parentKey }
    return out
}

/**
 * "Add a window" — from the note itself (Jim): pick where the window
 * goes, and it lands at the next free spot there, to be arranged in edit
 * mode like any panel. Shared by both platforms; the host builds the
 * destinations and adds the panel.
 */
@Composable
fun WindowDestinationDialog(
    title: String,
    destinations: List<WindowDestination>,
    onPick: (WindowDestination) -> Unit,
    onDismiss: () -> Unit,
    /** The one-line explainer above the list; the window one by default. */
    blurb: String = "A window is another panel onto the same thing — same data, one more place to use it. " +
        "It lands at the next free spot; move it in edit mode.",
    /**
     * FILE-IN ONLY: a name field above the list. With a name typed, tapping
     * a destination makes a NEW drawer of that name inside it and files
     * there — one flow, not two screens. Null hides the field.
     */
    newDrawerHint: String? = null,
    onPickNewDrawer: ((parent: WindowDestination, name: String) -> Unit)? = null,
    /**
     * FILE-IN, AN UNTITLED NOTE: a name field at the top, so filing it is
     * also the moment to name it (Jim, 2026-10-22). [onRename] runs with
     * the typed name just before the pick; left blank, the note keeps
     * naming itself from its text as before. Null hides the field.
     */
    onRename: ((String) -> Unit)? = null,
) {
    val renameState = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
    val newNameState = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
    val newName = newNameState.value
    val making = newDrawerHint != null && onPickNewDrawer != null && newName.isNotBlank()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                if (onRename != null) {
                    androidx.compose.material3.OutlinedTextField(
                        value = renameState.value,
                        onValueChange = { v -> renameState.value = v },
                        singleLine = true,
                        label = { Text("Name") },
                        placeholder = { Text("untitled — named from its text") },
                        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    )
                }
                Text(
                    blurb,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (newDrawerHint != null && onPickNewDrawer != null) {
                    androidx.compose.material3.OutlinedTextField(
                        value = newName,
                        onValueChange = { v -> newNameState.value = v },
                        singleLine = true,
                        label = { Text("New cabinet") },
                        placeholder = { Text(newDrawerHint) },
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp),
                    )
                    if (making) {
                        Text(
                            "Tap where the new cabinet goes.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                // The tree: top-level rows (Home, Unsorted, rooms, cabinets)
                // with their drawers folded beneath — closed until opened,
                // except the path to where the thing is now and to the
                // recent picks, so the current place is in view at once.
                val tree = remember(destinations) { destinations.filter { !it.recent } }
                val recents = remember(destinations) { destinations.filter { it.recent } }
                val treeKeys = remember(tree) { tree.map { it.key }.toSet() }
                val children = remember(tree) { tree.groupBy { it.parentKey } }
                val roots = remember(tree) { tree.filter { it.parentKey == null || it.parentKey !in treeKeys } }
                var expanded by remember(destinations) {
                    mutableStateOf(
                        buildSet {
                            tree.filter { it.current }.forEach { addAll(destinations.ancestorKeys(it.key)) }
                            recents.forEach { addAll(destinations.ancestorKeys(it.key)) }
                        },
                    )
                }
                // SEARCH (a big library's tree): only once there is enough to
                // search; typing keeps the rows whose name matches plus the
                // chain above each, opened so the match is in view. Clearing
                // gives the folded tree back exactly as it was.
                var query by remember(destinations) { mutableStateOf("") }
                val q = query.trim()
                val visible: Set<String>? = remember(tree, q) {
                    if (q.isBlank()) null
                    else buildSet {
                        tree.filter { foldMatches(q, it.label) }.forEach { add(it.key); addAll(destinations.ancestorKeys(it.key)) }
                    }
                }
                var searchOpen by remember(visible) { mutableStateOf(visible.orEmpty()) }
                if (destinations.size > SEARCH_FROM) {
                    FoldSearchField(query, { query = it }, Modifier.padding(top = 6.dp, bottom = 2.dp), placeholder = "Find by name")
                }
                fun choose(d: WindowDestination) {
                    renameState.value.trim().takeIf { it.isNotEmpty() }?.let { onRename?.invoke(it) }
                    if (making) onPickNewDrawer!!(d, newName.trim()) else onPick(d)
                }

                @Composable
                fun DestinationRow(d: WindowDestination, depth: Int, kids: Int, open: Boolean, subtitle: String) {
                    val pickable = making || !d.current
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (pickable) Modifier.clickable { choose(d) } else Modifier)
                            .padding(start = (depth * 16).dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                    ) {
                        // The fold: a chevron only where there is something beneath.
                        if (kids > 0) {
                            androidx.compose.material3.Icon(
                                if (open) androidx.compose.material.icons.Icons.Outlined.KeyboardArrowUp else androidx.compose.material.icons.Icons.Outlined.KeyboardArrowDown,
                                contentDescription = if (open) "Collapse" else "Expand",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .clickable {
                                        if (visible != null) searchOpen = if (open) searchOpen - d.key else searchOpen + d.key
                                        else expanded = if (open) expanded - d.key else expanded + d.key
                                    }
                                    .padding(horizontal = 3.dp)
                                    .size(18.dp),
                            )
                        } else {
                            Spacer(Modifier.width(24.dp))
                        }
                        // COPYABLE — a tap still chooses; a long-press (touch)
                        // or drag (mouse) selects the name instead.
                        androidx.compose.foundation.layout.Box(Modifier.weight(1f), propagateMinConstraints = true) { SelectionContainer {
                            Column(Modifier.fillMaxWidth()) {
                                Text(
                                    if (making) "${d.label}  ›  ${newName.trim()}" else d.label,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (pickable) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                                if (subtitle.isNotBlank()) {
                                    Text(
                                        subtitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        } }
                    }
                }

                @Composable
                fun Node(d: WindowDestination, depth: Int) {
                    if (visible != null && d.key !in visible) return
                    val kids = children[d.key].orEmpty().filter { visible == null || it.key in visible }
                    val open = if (visible != null) d.key in searchOpen else d.key in expanded
                    DestinationRow(
                        d, depth, kids.size + d.contents.size, open,
                        subtitle = if (d.current) listOf("here now", d.detail).filter { it.isNotBlank() }.joinToString(" · ")
                                   else d.detail,
                    )
                    if (open) {
                        kids.forEach { Node(it, depth + 1) }
                        // What is already filed here: names only, quiet,
                        // not choosable — a glance, not a second list.
                        d.contents.forEach { name ->
                            Text(
                                name,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(start = ((depth + 1) * 16 + 24).dp, top = 2.dp, bottom = 2.dp),
                            )
                        }
                    }
                }

                if (recents.isNotEmpty() && visible == null) {
                    Text(
                        "Recent",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                    )
                    recents.forEach { r ->
                        // Its place in the tree, so "Invoices" reads as "Work › Invoices".
                        val path = destinations.pathLabel(r.key)
                        val where = path?.takeIf { it != r.label } ?: r.detail
                        DestinationRow(r, depth = 0, kids = 0, open = false, subtitle = where)
                    }
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                        modifier = Modifier.padding(vertical = 4.dp),
                    )
                }
                Box(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth()) {
                        if (visible != null && visible.isEmpty()) {
                            Text(
                                "Nothing matches.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(8.dp),
                            )
                        }
                        roots.forEach { Node(it, depth = 0) }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

/** A destination tree with more rows than this gets a search field. */
private const val SEARCH_FROM = 8
