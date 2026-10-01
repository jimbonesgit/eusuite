package com.eumeter.ui.cabinet

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * One thing that can be given a new window or panel: a metric, or a note.
 * [kind] is what it is ("Counter", "Yes / no", "note", "to-do"); [where] is
 * the cabinet chain a note is filed in ("Work › Projects"), blank for none.
 */
data class PickItem(
    val key: String,
    val name: String,
    val kind: String,
    val where: String = "",
    val isNote: Boolean = false,
    /** A cabinet: picking it puts a DOOR to it here — a window onto the
     *  cabinet, the same act as a window onto a metric. */
    val isCabinet: Boolean = false,
)

/**
 * PICK SOMETHING YOU ALREADY HAVE — with a way to find it.
 *
 * The chooser used to be one raw run of every metric and every note in
 * the record, in storage order, as a column of buttons (Jim, 2026-09-23:
 * "just a raw list of all files, no navigation help or visual
 * organisation"). Now: a find field first, then metrics grouped by kind,
 * then notes grouped by the cabinet they live in, each group alphabetical
 * — the same order a file manager or a launcher would give them. Shared by
 * both apps, so the two choosers cannot drift.
 *
 * Scrolls by itself (bounded by [maxHeight]); the caller must not wrap it
 * in another vertical scroll.
 */
@Composable
fun ExistingItemPicker(
    choices: List<PickItem>,
    onPick: (PickItem) -> Unit,
    modifier: Modifier = Modifier,
    maxHeight: Dp = 420.dp,
) {
    var query by remember { mutableStateOf("") }
    val q = query.trim()
    val shown = remember(choices, q) {
        if (q.isBlank()) choices
        else choices.filter {
            it.name.contains(q, ignoreCase = true) || it.kind.contains(q, ignoreCase = true) ||
                it.where.contains(q, ignoreCase = true)
        }
    }
    val cabinets = remember(shown) { shown.filter { it.isCabinet } }
    val metricGroups = remember(shown) {
        shown.filter { !it.isNote && !it.isCabinet }.groupBy { it.kind }.toSortedMap(compareBy { it.lowercase() })
    }
    val noteGroups = remember(shown) {
        shown.filter { it.isNote }.groupBy { it.where }
            .toSortedMap(compareBy<String> { it.isNotBlank() }.thenBy { it.lowercase() })
    }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            placeholder = { Text("Find by name") },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, tint = muted) },
            trailingIcon = if (query.isNotEmpty()) {
                { IconButton(onClick = { query = "" }) { Icon(Icons.Outlined.Close, contentDescription = "Clear") } }
            } else null,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(6.dp))
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = maxHeight)) {
            fun header(text: String, top: Dp) {
                item(key = "h:$text") {
                    Text(
                        text, style = MaterialTheme.typography.labelMedium, color = muted,
                        modifier = Modifier.padding(top = top, bottom = 2.dp),
                    )
                }
            }
            fun rows(list: List<PickItem>, detail: (PickItem) -> String) {
                items(list.sortedBy { it.name.lowercase() }, key = { it.key }) { it ->
                    Column(
                        Modifier.fillMaxWidth()
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable { onPick(it) }
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        Text(it.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val d = detail(it)
                        if (d.isNotBlank()) Text(d, style = MaterialTheme.typography.labelSmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (cabinets.isNotEmpty()) {
                header("Cabinets", 8.dp)
                rows(cabinets) { it.where }
            }
            metricGroups.forEach { (kind, list) ->
                header(kind, 8.dp)
                rows(list) { "" }
            }
            if (noteGroups.isNotEmpty()) {
                header("Notes and to-dos", 14.dp)
                noteGroups.forEach { (where, list) ->
                    if (noteGroups.size > 1 || where.isNotBlank()) {
                        item(key = "w:$where") {
                            Text(
                                where.ifBlank { "Not in a cabinet" },
                                style = MaterialTheme.typography.labelSmall, color = muted,
                                modifier = Modifier.padding(start = 8.dp, top = 6.dp),
                            )
                        }
                    }
                    rows(list) { it.kind }
                }
            }
            if (shown.isEmpty()) {
                item(key = "empty") {
                    Text(
                        if (q.isBlank()) "Nothing to pick from yet." else "Nothing matches “$q”.",
                        style = MaterialTheme.typography.bodySmall, color = muted,
                        modifier = Modifier.padding(8.dp),
                    )
                }
            }
        }
    }
}
