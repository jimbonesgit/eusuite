package com.eumeter.desktop.ui

import com.eumeter.look.EuLabel
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.model.T
import com.eumeter.desktop.store.CabinetOps
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.ui.cabinet.DrawerListItem
import com.eumeter.ui.cabinet.DrawerListView
import com.eumeter.ui.cabinet.RowAction
import org.json.JSONObject

/**
 * EVERY CABINET IN THE RECORD, in one list — including the empty ones.
 *
 * A cabinet lived only behind its door panel on the home grid, so a
 * cabinet whose door had gone was invisible: nothing to open, nothing to
 * delete (Jim, 2026-09-23: "can't find the dead/empty old cabinets to
 * delete"). This is the rail's own view of the filing: one row per
 * cabinet, nested under its parent, what it holds, and the row menu the
 * home's list view already has — open, open in a new tab, rename, delete.
 */
@Composable
fun CabinetsScreen(
    store: DesktopStore,
    onEnterDrawer: (uid: String) -> Unit,
    onEnterDrawerAside: (uid: String, name: String) -> Unit,
) {
    val revision by store.revision.collectAsState()
    val drawers = remember(revision) { CabinetOps.drawersLive(store) }
    val byParent = remember(drawers) { drawers.groupBy { it.optString("parentUid").ifBlank { null } } }
    // Depth-first, parents before children, each level alphabetical —
    // the tree flattened, with the depth shown in the name's indent.
    val items = remember(drawers) {
        buildList {
            fun walk(parent: String?, depth: Int) {
                byParent[parent].orEmpty().sortedBy { it.optString("name").lowercase() }.forEach { d ->
                    val uid = d.optString("uid")
                    val n = CabinetOps.drawerContents(store, uid)
                    add(DrawerListItem(
                        key = "drawer:$uid",
                        kind = if (depth == 0) DrawerListItem.Kind.CABINET else DrawerListItem.Kind.DRAWER,
                        name = " ".repeat(depth) + d.optString("name").ifBlank { "Unnamed" },
                        detail = if (n == 0) "empty" else "$n item" + (if (n == 1) "" else "s"),
                        modifiedAt = d.optLong("updatedAt").takeIf { it > 0L },
                        count = n,
                    ))
                    walk(uid, depth + 1)
                }
            }
            walk(null, 0)
        }
    }
    val order = com.eumeter.look.rememberEuSort(
        "cabinets", com.eumeter.ui.cabinet.DrawerSort.keys,
        com.eumeter.look.EuSort(com.eumeter.ui.cabinet.DrawerSort.NAME, true),
        com.eumeter.desktop.store.Prefs.listMemory,
    )
    var renameItem by remember { mutableStateOf<DrawerListItem?>(null) }
    var deleteItem by remember { mutableStateOf<DrawerListItem?>(null) }
    fun uidOf(item: DrawerListItem) = item.key.removePrefix("drawer:")
    fun rowOf(item: DrawerListItem): JSONObject? = drawers.firstOrNull { it.optString("uid") == uidOf(item) }
    fun actions(item: DrawerListItem): List<RowAction> = buildList {
        add(RowAction("Open") { onEnterDrawer(uidOf(item)) })
        add(RowAction("Open in new tab") { onEnterDrawerAside(uidOf(item), item.name.trim()) })
        add(RowAction("Rename…") { renameItem = item })
        val row = rowOf(item)
        val system = row != null && com.eumeter.app.domain.sync.SyncStamp.isUnsortedUid(
            uidOf(item), row.optString("roomUid").takeIf { it.isNotBlank() },
        )
        if (!system) {
            add(RowAction("Delete", destructive = true) {
                // Empty: gone at once. Anything inside: asked first.
                if (CabinetOps.drawerContents(store, uidOf(item)) == 0) CabinetOps.deleteDrawer(store, uidOf(item))
                else deleteItem = item
            })
        }
    }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("Cabinets", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
        Text(
            "Every cabinet in the record, empty ones included. Right-click a row for rename and delete.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            DrawerListView(
                items = items,
                onOpen = { onEnterDrawer(uidOf(it)) },
                actionsFor = ::actions,
                onAltOpen = { onEnterDrawerAside(uidOf(it), it.name.trim()) },
                // The items ARE the tree, parents before children; a flat
                // re-sort by name floated deep drawers up between cabinets.
                keepOrder = true,
                // The header used to draw sortable but did nothing on a click;
                // it sorts now, remembered like every family list.
                sort = order.value.key,
                ascending = order.value.ascending,
                onSortChange = { col, asc -> order.set(com.eumeter.look.EuSort(col, asc)) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    renameItem?.let { item ->
        var name by remember(item.key) { mutableStateOf(rowOf(item)?.optString("name").orEmpty()) }
        com.eumeter.look.EuFieldBox(
            onDismissRequest = { renameItem = null },
            title = "Rename cabinet",
            content = { _ ->
                com.eumeter.look.EuOutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().onEnterKey {
                        CabinetOps.renameDrawer(store, uidOf(item), name); renameItem = null
                    })
            },
            confirmButton = {
                TextButton(onClick = { CabinetOps.renameDrawer(store, uidOf(item), name); renameItem = null }) { EuLabel("Rename") }
            },
            dismissButton = { TextButton(onClick = { renameItem = null }) { EuLabel("Cancel") } },
        )
    }
    deleteItem?.let { item ->
        val n = CabinetOps.drawerContents(store, uidOf(item))
        AlertDialog(
            onDismissRequest = { deleteItem = null },
            title = { Text("Delete ${item.name.trim()}?") },
            text = {
                Text("It holds $n item" + (if (n == 1) "" else "s") + ". Notes inside are archived (their history is kept); " +
                    "cabinets inside go with it, and every cabinet door to it leaves the home.")
            },
            confirmButton = {
                TextButton(onClick = { CabinetOps.deleteDrawer(store, uidOf(item)); deleteItem = null }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
            },
            dismissButton = { TextButton(onClick = { deleteItem = null }) { EuLabel("Cancel") } },
        )
    }
}
