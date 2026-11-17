package com.eumeter.desktop.ui

import com.eumeter.ui.files.EuLabel
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.store.BrowserBookmarks
import com.eumeter.desktop.store.BrowserUseFiles
import com.eumeter.desktop.store.DesktopStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings › eubrowser: what of the person's own browsing eumeter keeps
 * (Jim, 2026-11-13). EVERYTHING STARTS OFF and nothing is kept unless
 * switched on here; each switch is one kind of data, and each kind becomes
 * an ordinary metric (archived until put on home). The basic level keeps a
 * site's name only; "addresses and titles" is the deeper one, asked for
 * separately. Shown only where there is an eubrowser to hand anything over.
 */
@Composable
fun EubrowserDataSection(store: DesktopStore) {
    // Main record only: a room is its own record and browsing never goes into one.
    if (store.roomMode || !remember { BrowserUseFiles.available() }) return
    val scope = rememberCoroutineScope()
    var c by remember { mutableStateOf(BrowserUseFiles.choice()) }
    fun set(next: BrowserUseFiles.Choice) {
        c = next
        scope.launch {
            withContext(Dispatchers.IO) {
                BrowserUseFiles.setChoice(next)
                BrowserUseFiles.ensureMetrics(store, next)
                BrowserUseFiles.sync(store)
            }
        }
    }
    val deep = listOf(c.visit, c.download, c.bookmark).any { it == "page" }
    fun level(on: Boolean) = if (!on) null else if (deep) "page" else "site"

    Spacer(Modifier.height(24.dp))
    Text("eubrowser", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
    Text(
        "Your own browsing, kept here as your data. Nothing is kept unless you switch it on; " +
            "each becomes a metric you can put on home.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Line("Pages visited", "One row for each page you open — the site's name.", c.visit != null) { set(c.copy(visit = level(it))) }
    Line("Downloads", "One row for each download.", c.download != null) { set(c.copy(download = level(it))) }
    Line("Bookmarks made", "One row for each bookmark you add.", c.bookmark != null) { set(c.copy(bookmark = level(it))) }
    if (c.visit != null || c.download != null || c.bookmark != null) {
        Line(
            "Addresses and titles too",
            "Keeps each page's full address and title, not just the site. Addresses can hold private details.",
            deep, indent = true,
        ) { on ->
            val l = if (on) "page" else "site"
            set(c.copy(visit = c.visit?.let { l }, download = c.download?.let { l }, bookmark = c.bookmark?.let { l }))
        }
    }
    Line("Time open", "How long eubrowser was open, each time.", c.session) { set(c.copy(session = it)) }
    Line("Trackers blocked", "The browser's own daily count of what it blocked.", c.blocked) { set(c.copy(blocked = it)) }

    // BOOKMARKS INTO A CABINET (BrowserBookmarks): asked for, never automatic.
    var folders by remember { mutableStateOf<List<BrowserBookmarks.Folder>?>(null) }
    var said by remember { mutableStateOf<String?>(null) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Bookmarks", style = MaterialTheme.typography.bodyMedium)
            Text(
                said ?: "Bring bookmark folders in as a cabinet of website tiles — each folder a drawer, in your own order.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = {
            scope.launch {
                val f = withContext(Dispatchers.IO) { BrowserBookmarks.read() }
                if (f.isEmpty()) said = "No bookmarks were found in eubrowser." else folders = f
            }
        }) { EuLabel("Bring in…") }
    }
    folders?.let { all ->
        BookmarkFoldersDialog(
            all,
            onImport = { chosen ->
                folders = null
                scope.launch {
                    val r = withContext(Dispatchers.IO) { BrowserBookmarks.import(store, chosen) }
                    said = if (r.tiles == 0) "Nothing new — those bookmarks are already here."
                    else "${r.tiles} bookmark${if (r.tiles == 1) "" else "s"} brought into the Bookmarks cabinet."
                }
            },
            onDismiss = { folders = null },
        )
    }
}

/** Which bookmark folders to bring in: every folder that holds links, in the person's order, none ticked for them. */
@Composable
private fun BookmarkFoldersDialog(
    folders: List<BrowserBookmarks.Folder>,
    onImport: (List<BrowserBookmarks.Folder>) -> Unit,
    onDismiss: () -> Unit,
) {
    var ticked by remember { mutableStateOf(setOf<Int>()) }
    val count = ticked.sumOf { folders[it].links.size }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Bring bookmarks in") },
        text = {
            // The list scrolls; the buttons stay in reach.
            Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                folders.forEachIndexed { i, f ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = i in ticked, onCheckedChange = { on -> ticked = if (on) ticked + i else ticked - i })
                        Column(Modifier.weight(1f)) {
                            Text(f.label, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "${f.links.size} bookmark${if (f.links.size == 1) "" else "s"}",
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(enabled = count > 0, onClick = { onImport(ticked.sorted().map { folders[it] }) }) {
                EuLabel(if (count > 0) "Bring in $count" else "Bring in")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

@Composable
private fun Line(title: String, says: String, on: Boolean, indent: Boolean = false, change: (Boolean) -> Unit) {
    Row(Modifier.padding(start = if (indent) 24.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(says, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = on, onCheckedChange = change)
    }
}
