package com.eumeter.ui.cabinet

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * EVERY CHOOSER'S SHAPE (Jim, 2026-11-07: "think about a big library
 * user … use drop downs and have things collapsed until requested. Here
 * and elsewhere, all choosers should be not monotonous endless lists"):
 * rows in named GROUPS, every group CLOSED until it is opened, a count on
 * each header, and a search that opens whatever matches. The groups come
 * in the host's order (place, kind, tree) — never one alphabetical run.
 *
 * The one exception is a list too small to fold: a single group of a few
 * rows is shown open, since a header over four rows is only a tap in the
 * way. Several groups always fold.
 */
class FoldGroup<T>(
    val key: String,
    val title: String,
    val items: List<T>,
    /** A heading over a run of groups ("Here, no panel yet"); printed when it changes. */
    val section: String? = null,
    /** NESTED GROUPS (Jim, 2026-11-09: "navigation … collapsed entries,
     *  pursue through"): a cabinet's drawers under the cabinet, each closed
     *  until opened, so a big library is walked, never scrolled. */
    val children: List<FoldGroup<T>> = emptyList(),
    /** STARTS OPEN (a chooser's "Home", where the person usually is): shown
     *  open until its header is tapped, like any group after a first tap. */
    val startsOpen: Boolean = false,
) {
    val totalCount: Int get() = items.size + children.sumOf { it.totalCount }
}

/** A group longer than this shows this many rows and a "… n more" row; never a wall. */
const val FOLD_PREVIEW = 8

/** The search field every folded chooser carries. */
@Composable
fun FoldSearchField(query: String, onQueryChange: (String) -> Unit, modifier: Modifier = Modifier, placeholder: String = "Find by name or place") {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    com.eumeter.look.EuOutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        placeholder = { Text(placeholder) },
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, tint = muted) },
        trailingIcon = if (query.isNotEmpty()) {
            { IconButton(onClick = { onQueryChange("") }) { Icon(Icons.Outlined.Close, contentDescription = "Clear") } }
        } else null,
        modifier = modifier.fillMaxWidth(),
    )
}

/** Case-blind match of [q] against a row's words; blank matches everything. */
fun foldMatches(q: String, vararg fields: String): Boolean =
    q.isBlank() || fields.any { it.contains(q, ignoreCase = true) }

@Composable
fun <T> FoldedGroups(
    groups: List<FoldGroup<T>>,
    /** The search text: non-blank opens every (already filtered) group. */
    query: String,
    itemKey: (T) -> String,
    modifier: Modifier = Modifier,
    maxHeight: Dp = 420.dp,
    emptyText: String = "Nothing here.",
    noMatchText: String = "Nothing matches.",
    row: @Composable (T) -> Unit,
) {
    val shown = groups.filter { it.totalCount > 0 }
    val total = shown.sumOf { it.totalCount }
    val folding = query.isBlank() && !(shown.size == 1 && total <= OPEN_ALONE_UP_TO)
    /** Groups whose header was tapped: each flips from how it started. */
    var flipped by remember { mutableStateOf(setOf<String>()) }
    /** Groups whose "… n more" was pressed: shown whole. */
    var full by remember { mutableStateOf(setOf<String>()) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    LazyColumn(modifier.fillMaxWidth().heightIn(max = maxHeight)) {
        if (shown.isEmpty()) {
            item(key = "empty") {
                Text(
                    if (query.isBlank()) emptyText else noMatchText,
                    style = MaterialTheme.typography.bodySmall, color = muted, modifier = Modifier.padding(8.dp),
                )
            }
            return@LazyColumn
        }
        var lastSection: String? = null
        var first = true
        shown.forEach { g ->
            if (g.section != null && g.section != lastSection) {
                lastSection = g.section
                val top = if (first) 8.dp else 14.dp
                item(key = "s:${g.section}") {
                    Text(
                        g.section, style = MaterialTheme.typography.labelMedium, color = muted,
                        modifier = Modifier.padding(top = top, bottom = 2.dp),
                    )
                }
            }
            first = false
            fun emit(g: FoldGroup<T>, depth: Int) {
                val isOpen = !folding || (g.startsOpen != (g.key in flipped))
                item(key = "h:${g.key}") {
                    com.eumeter.look.EuFoldHeader(g.title, g.totalCount, isOpen, folding, depth) { flipped = if (g.key in flipped) flipped - g.key else flipped + g.key }
                }
                if (!isOpen) return
                // Drawers before loose rows: the way deeper first, then what is here.
                g.children.filter { it.totalCount > 0 }.forEach { emit(it, depth + 1) }
                val previewing = folding && g.key !in full && g.items.size > FOLD_PREVIEW + 2
                val rows = if (previewing) g.items.take(FOLD_PREVIEW) else g.items
                items(rows, key = { "r:" + itemKey(it) }) {
                    Box(Modifier.padding(start = (depth * 14).dp)) { row(it) }
                }
                if (previewing) item(key = "more:${g.key}") {
                    Text(
                        "\u2026 ${g.items.size - FOLD_PREVIEW} more",
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.fillMaxWidth().pointerHoverIcon(PointerIcon.Hand)
                            .clickable { full = full + g.key }
                            .padding(start = (depth * 14 + 8).dp, top = 6.dp, bottom = 6.dp),
                    )
                }
            }
            emit(g, 0)
        }
    }
}

/** A plain row in a folded chooser: name, a small detail line, trailing controls. */
@Composable
fun FoldRow(
    name: String,
    detail: String = "",
    onClick: () -> Unit,
    trailing: @Composable () -> Unit = {},
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .padding(start = 8.dp, top = 6.dp, bottom = 6.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.labelSmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing()
    }
}

/** A lone group up to this many rows shows open: nothing worth a fold. */
const val OPEN_ALONE_UP_TO = 6

/**
 * A METRIC PICKER'S GROUPS, BY WHERE THINGS LIVE (Jim: never A–Z). [places]
 * is the host's ordered "id → place" list — home page by page and tile by
 * tile, then cabinets, then "No tile" (the phone's RoutineCatalog.choices,
 * the desktop's DesktopRoutines.choices) — and each place becomes a group,
 * its rows in that order. What the list does not hold (a room's metrics) is
 * one last group, oldest first by [ageOf]; a name breaks no tie but the last.
 */
fun <T, K> placedMetricGroups(
    items: List<T>,
    places: List<Pair<K, String>>,
    idOf: (T) -> K,
    nameOf: (T) -> String,
    ageOf: (T) -> Long = { 0L },
    elsewhere: String = "In rooms",
): List<FoldGroup<T>> {
    val rank = HashMap<K, Int>(places.size * 2)
    val placeOf = HashMap<K, String>(places.size * 2)
    places.forEachIndexed { i, (id, place) -> if (id !in rank) { rank[id] = i; placeOf[id] = place } }
    val (placed, rest) = items.partition { idOf(it) in rank }
    val groups = LinkedHashMap<String, MutableList<T>>()
    placed.sortedBy { rank.getValue(idOf(it)) }.forEach { groups.getOrPut(placeOf.getValue(idOf(it))) { mutableListOf() }.add(it) }
    val out = groups.map { (place, rows) -> FoldGroup("p:$place", place, rows.toList()) }.toMutableList()
    if (rest.isNotEmpty()) out += FoldGroup(
        "p:\u0000elsewhere", elsewhere,
        rest.sortedWith(compareBy<T>(ageOf).thenBy { nameOf(it).lowercase() }),
    )
    return out
}
