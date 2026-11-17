package com.eumeter.app.ui.screens.settings

import com.eumeter.ui.files.EuLabel
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eumeter.app.data.local.entity.DrawerEntity

/**
 * EVERY CABINET IN THE RECORD — the empty ones included — with rename and
 * delete. A cabinet lived only behind its door on the home grid, so one
 * whose door had gone was invisible and undeletable (Jim, 2026-09-23).
 * Same door as Manage tags and Manage surveys in Settings; the desktop has
 * the same list in its rail.
 */
@Composable
fun ManageCabinetsScreen(onBack: () -> Unit, viewModel: ManageCabinetsViewModel = hiltViewModel()) {
    val drawers by viewModel.drawers.collectAsStateWithLifecycle()
    val byParent = remember(drawers) { drawers.groupBy { it.parentUid } }
    // Depth-first, parents before children, each level alphabetical.
    val ordered = remember(drawers) {
        buildList<Pair<DrawerEntity, Int>> {
            fun walk(parent: String?, depth: Int) {
                byParent[parent].orEmpty().sortedBy { it.name.lowercase() }.forEach { d ->
                    add(d to depth); walk(d.uid, depth + 1)
                }
            }
            walk(null, 0)
        }
    }
    var renaming by remember { mutableStateOf<DrawerEntity?>(null) }
    var deleting by remember { mutableStateOf<DrawerEntity?>(null) }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 8.dp)) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") }
            Text("Manage cabinets", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        }
        HorizontalDivider()
        if (ordered.isEmpty()) {
            Text(
                "No cabinets yet.", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp),
            )
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(ordered, key = { it.first.uid }) { (d, depth) ->
                var count by remember(d.uid, drawers) { mutableStateOf<Int?>(null) }
                LaunchedEffect(d.uid, drawers) { count = viewModel.contents(d.uid) }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp + 20.dp * depth, end = 4.dp),
                ) {
                    Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                        Text(d.name.ifBlank { "Unnamed" }, style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            when (count) { null -> ""; 0 -> "empty"; 1 -> "1 item"; else -> "$count items" },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { renaming = d }) { Icon(Icons.Outlined.Edit, contentDescription = "Rename") }
                    val system = com.eumeter.app.domain.sync.SyncStamp.isUnsortedUid(d.uid, d.roomUid)
                    if (!system) {
                        IconButton(onClick = { deleting = d }) {
                            Icon(Icons.Outlined.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error)
                        }
                    } else Spacer(Modifier.width(48.dp))
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            }
        }
    }
    renaming?.let { d ->
        var name by remember(d.uid) { mutableStateOf(d.name) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Rename cabinet") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
            confirmButton = { TextButton(onClick = { viewModel.rename(d.uid, name); renaming = null }) { EuLabel("Rename") } },
            dismissButton = { TextButton(onClick = { renaming = null }) { EuLabel("Cancel") } },
        )
    }
    deleting?.let { d ->
        var count by remember(d.uid) { mutableStateOf<Int?>(null) }
        LaunchedEffect(d.uid) { count = viewModel.contents(d.uid) }
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete \u201C${d.name}\u201D?") },
            text = {
                Text(
                    when (count) {
                        null -> "Checking what it holds\u2026"
                        0 -> "It is empty. Its cabinet door leaves the home."
                        else -> "It holds $count item" + (if (count == 1) "" else "s") + ". Notes inside are archived (their history is kept); " +
                            "cabinets inside go with it, and every cabinet door to it leaves the home."
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = { viewModel.delete(d.uid); deleting = null }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { EuLabel("Cancel") } },
        )
    }
}
