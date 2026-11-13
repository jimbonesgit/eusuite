package com.eumeter.ui.filesmanager

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.SdStorage
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.ui.files.FileKind
import com.eumeter.ui.files.FileKinds
import com.eumeter.ui.files.humanSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What Copy / Cut picked up, waiting to be pasted. */
data class Clip(val items: List<Item>, val move: Boolean)

private enum class SortBy(val label: String) { NAME("Name"), DATE("Date modified"), SIZE("Size"), KIND("Kind") }

/**
 * BROWSE — any folder, live: the file manager's main screen. Sort, hidden
 * files, multi-select (long-press, then tap), copy / cut / paste across
 * folders, new folder, rename, delete-to-trash, share, details — and, inside
 * a tracked folder, the marks saying where each file is kept.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BrowseScreen(lib: FilesHost, loc: Loc, clip: Clip?, onClip: (Clip?) -> Unit, onBack: () -> Unit,
                          onOpen: (Loc) -> Unit, onJump: (Loc) -> Unit) {
    var showHidden by remember { mutableStateOf(false) }
    var sort by remember { mutableStateOf(SortBy.NAME) }
    var descending by remember { mutableStateOf(false) }
    var selected by remember(loc) { mutableStateOf(setOf<String>()) }
    var sortMenu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf<String?>(null) }      // "new", "rename", "delete", "details"
    val listing by produceState<Result<List<Item>>?>(null, loc, showHidden, lib.browseVersion) {
        value = withContext(Dispatchers.IO) { runCatching { lib.list(loc, showHidden) } }
    }
    val items = remember(listing, sort, descending) {
        val l = listing?.getOrNull().orEmpty()
        val by: Comparator<Item> = when (sort) {
            SortBy.NAME -> compareBy { it.name.lowercase() }
            SortBy.DATE -> compareBy { it.modified }
            SortBy.SIZE -> compareBy { it.size }
            SortBy.KIND -> compareBy({ FileKinds.of(it.name, it.mime).ordinal }, { it.name.lowercase() })
        }
        // folders always first; the chosen order within each
        l.sortedWith(compareBy<Item> { !it.isDir }.then(if (descending) by.reversed() else by))
    }
    val chosen = items.filter { it.name in selected }
    // the marks, inside a tracked folder
    val spot = lib.trackedSpot(loc)
    val inv = spot?.let { lib.localInventory(it.first) }
    val byPath = remember(inv) { inv?.entries?.associateBy { it.path }.orEmpty() }
    fun entryOf(i: Item) = spot?.let { (_, rel) -> byPath[if (rel.isEmpty()) i.name else "$rel/${i.name}"] }

    Column(Modifier.fillMaxSize()) {
        if (selected.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { selected = emptySet() }) { Icon(Icons.Outlined.Close, "Done selecting") }
                Text("${selected.size} selected", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = { selected = items.map { it.name }.toSet() }) { Icon(Icons.Outlined.SelectAll, "Select all") }
                IconButton(onClick = { onClip(Clip(chosen, move = false)); selected = emptySet() }) { Icon(Icons.Outlined.ContentCopy, "Copy") }
                IconButton(onClick = { onClip(Clip(chosen, move = true)); selected = emptySet() }) { Icon(Icons.Outlined.ContentCut, "Cut") }
                if (lib.canShare && chosen.none { it.isDir }) IconButton(onClick = { lib.shareItems(chosen) }) { Icon(Icons.Outlined.Share, "Share") }
                IconButton(onClick = { asking = "delete" }) { Icon(Icons.Outlined.Delete, "Delete") }
                IconButton(onClick = { moreMenu = true }) { Icon(Icons.Outlined.MoreVert, "More") }
                DropdownMenu(expanded = moreMenu, onDismissRequest = { moreMenu = false }) {
                    if (chosen.size == 1) DropdownMenuItem(text = { Text("Rename") }, leadingIcon = { Icon(Icons.Outlined.DriveFileRenameOutline, null) },
                        onClick = { moreMenu = false; asking = "rename" })
                    if (chosen.size == 1 && !chosen[0].isDir) DropdownMenuItem(text = { Text("Open with…") }, onClick = { moreMenu = false; lib.openItemWith(chosen[0]); selected = emptySet() })
                    if (chosen.size == 1) DropdownMenuItem(text = { Text("Details") }, leadingIcon = { Icon(Icons.Outlined.Info, null) },
                        onClick = { moreMenu = false; asking = "details" })
                    if (chosen.size == 1 && chosen[0].isDir && lib.canTrack && lib.trackedSpot(chosen[0].loc) == null)
                        DropdownMenuItem(text = { Text("Keep track of this folder") }, onClick = { moreMenu = false; lib.track(chosen[0].loc); selected = emptySet() })
                }
            }
        } else {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
                Column(Modifier.weight(1f)) {
                    Text(lib.label(loc), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    listing?.getOrNull()?.let { l ->
                        Text("%,d items".format(l.size) + (spot?.let { " · tracked" } ?: ""), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                IconButton(onClick = { asking = "new" }) { Icon(Icons.Outlined.CreateNewFolder, "New folder") }
                Box {
                    IconButton(onClick = { sortMenu = true }) { Icon(Icons.AutoMirrored.Outlined.Sort, "Sort") }
                    DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                        SortBy.entries.forEach { s ->
                            DropdownMenuItem(text = { Text(s.label + if (s == sort) (if (descending) "  ↓" else "  ↑") else "") },
                                onClick = { if (sort == s) descending = !descending else { sort = s; descending = s == SortBy.DATE || s == SortBy.SIZE }; sortMenu = false })
                        }
                    }
                }
                Box {
                    IconButton(onClick = { moreMenu = true }) { Icon(Icons.Outlined.MoreVert, "More") }
                    DropdownMenu(expanded = moreMenu, onDismissRequest = { moreMenu = false }) {
                        DropdownMenuItem(text = { Text("Show hidden files") }, trailingIcon = { Checkbox(checked = showHidden, onCheckedChange = null) },
                            onClick = { showHidden = !showHidden; moreMenu = false })
                        if (lib.canTrack && spot == null) DropdownMenuItem(text = { Text("Keep track of this folder") },
                            onClick = { moreMenu = false; lib.track(loc) })
                    }
                }
            }
        }
        val crumbs = lib.crumbs(loc)
        if (crumbs.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            crumbs.forEachIndexed { i, (name, l) ->
                if (i > 0) Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { if (l != loc) onJump(l) }) { Text(name, maxLines = 1) }
            }
        }
        clip?.let { c ->
            val intoItself = c.items.any { it.isDir && (loc == it.loc || loc.root == it.loc.root && loc.path.startsWith(it.loc.path + "/")) }
            val sameFolder = c.move && c.items.all { parentOf(it.loc) == loc }
            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text((if (c.move) "Moving " else "Copying ") + if (c.items.size == 1) "“${c.items[0].name}”" else "%,d items".format(c.items.size),
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                TextButton(onClick = { onClip(null) }) { Text("Cancel") }
                FilledTonalButton(enabled = !intoItself && !sameFolder, onClick = {
                    lib.paste(c.items, loc, c.move); if (c.move) onClip(null)
                }) { Text(when { intoItself -> "Not into itself"; sameFolder -> "Already here"; else -> "Paste here" }) }
            }
        }
        HorizontalDivider()
        when {
            listing == null -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp))
            listing!!.isFailure -> Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(listing!!.exceptionOrNull()?.message ?: "This folder can't be read.", color = MaterialTheme.colorScheme.error)
                if (lib.fullAccess == false) TextButton(onClick = { lib.requestFullAccess() }) { Text("Allow access to all files") }
            }
            else -> LazyColumn(Modifier.fillMaxSize()) {
                if (items.isEmpty()) item { Quiet(if (showHidden) "Empty." else "Empty (hidden files aren't shown).") }
                items(items, key = { it.name }) { i ->
                    val sel = i.name in selected
                    val e = entryOf(i)
                    Row(Modifier.fillMaxWidth()
                        .background(if (sel) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.background)
                        .combinedClickable(
                            onClick = {
                                when {
                                    selected.isNotEmpty() -> selected = if (sel) selected - i.name else selected + i.name
                                    i.isDir -> onOpen(i.loc)
                                    lib.picking -> lib.pick(i)
                                    else -> lib.openItem(i)
                                }
                            },
                            onLongClick = { selected = if (sel) selected - i.name else selected + i.name },
                        ).padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(itemIcon(i), null, tint = if (i.isDir) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(i.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(listOfNotNull(
                                if (i.isDir) i.children?.let { "%,d items".format(it) } else humanSize(i.size),
                                i.modified.takeIf { it > 0 }?.let { date(it) },
                            ).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (e != null && inv != null && !e.isDir) FileMarks(lib.catalog.locations(inv, e))
                    }
                }
                item { Spacer(Modifier.height(48.dp)) }
            }
        }
    }

    when (asking) {
        "new" -> {
            var name by remember { mutableStateOf("") }
            AlertDialog(onDismissRequest = { asking = null }, title = { Text("New folder") },
                text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, placeholder = { Text("Name") }) },
                confirmButton = { TextButton(enabled = name.isNotBlank() && '/' !in name, onClick = { asking = null; lib.newFolder(loc, name.trim()) }) { Text("Make") } },
                dismissButton = { TextButton(onClick = { asking = null }) { Text("Cancel") } })
        }
        "rename" -> chosen.singleOrNull()?.let { it0 ->
            var name by remember(it0) { mutableStateOf(it0.name) }
            AlertDialog(onDismissRequest = { asking = null }, title = { Text("Rename") },
                text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true) },
                confirmButton = { TextButton(enabled = name.isNotBlank() && name != it0.name && '/' !in name,
                    onClick = { asking = null; selected = emptySet(); lib.renameItem(it0, name.trim()) }) { Text("Rename") } },
                dismissButton = { TextButton(onClick = { asking = null }) { Text("Cancel") } })
        } ?: run { asking = null }
        "delete" -> {
            val what = if (chosen.size == 1) "“${chosen[0].name}”" else "%,d items".format(chosen.size)
            AlertDialog(onDismissRequest = { asking = null }, title = { Text("Delete $what?") },
                text = { Text(lib.deleteWords(chosen)) },
                confirmButton = { TextButton(onClick = { asking = null; val c = chosen; selected = emptySet(); lib.trashItems(c) }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error) } },
                dismissButton = { TextButton(onClick = { asking = null }) { Text("Cancel") } })
        }
        "details" -> chosen.singleOrNull()?.let { i ->
            val e = entryOf(i)
            AlertDialog(onDismissRequest = { asking = null }, title = { Text(i.name) }, text = {
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(lib.crumbs(i.loc).joinToString(" › ") { it.first }.ifEmpty { lib.label(i.loc) })
                        Text(listOfNotNull(if (i.isDir) "Folder" else FileKinds.of(i.name, i.mime).label,
                            if (i.isDir) null else humanSize(i.size), i.modified.takeIf { it > 0 }?.let { date(it) }).joinToString(" · "),
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (e != null && inv != null && !e.isDir) {
                            val locs = lib.catalog.locations(inv, e)
                            if (locs.isEmpty()) Text("Only here — not kept anywhere else.", color = MaterialTheme.colorScheme.error)
                            locs.forEach { l -> Text(when (l) {
                                is com.eumeter.ui.files.core.Catalog.Location.Cloud -> "Kept in ${l.provider}"
                                is com.eumeter.ui.files.core.Catalog.Location.Backup -> "In your eumeter backup"
                                is com.eumeter.ui.files.core.Catalog.Location.Device -> "Also on ${l.name}"
                            }) }
                        } else if (spot == null && !i.isDir) Text("Not in a tracked folder, so eufiles doesn't know of other copies.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }, confirmButton = { TextButton(onClick = { asking = null }) { Text("Done") } })
        } ?: run { asking = null }
    }
}

/** The folder a location sits in (same root), or null at the top. */
internal fun parentOf(l: Loc): Loc? = if (l.path.isEmpty() || l.path == "/") null
    else Loc(l.root, l.path.substringBeforeLast('/', "").let { if (it.isEmpty() && l.path.startsWith("/")) "/" else it })

internal fun itemIcon(i: Item): ImageVector = if (i.isDir) Icons.Outlined.Folder else when (FileKinds.of(i.name, i.mime)) {
    FileKind.IMAGE -> Icons.Outlined.Image
    FileKind.VIDEO -> Icons.Outlined.Movie
    FileKind.AUDIO -> Icons.Outlined.Audiotrack
    FileKind.PDF -> Icons.Outlined.PictureAsPdf
    FileKind.TABLE, FileKind.SPREADSHEET -> Icons.Outlined.TableChart
    FileKind.CODE, FileKind.JSON -> Icons.Outlined.Code
    FileKind.TEXT, FileKind.MARKDOWN, FileKind.DOCUMENT -> Icons.Outlined.Description
    FileKind.ARCHIVE -> Icons.Outlined.Inventory2
    else -> Icons.AutoMirrored.Outlined.InsertDriveFile
}

@Composable
internal fun RootRow(r: BrowseRoot, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(when (r.kind) {
            RootKind.STORAGE -> Icons.Outlined.Storage; RootKind.CARD -> Icons.Outlined.SdStorage; RootKind.HOME -> Icons.Outlined.Home
            RootKind.COMPUTER -> Icons.Outlined.Computer; RootKind.DRIVE -> Icons.Outlined.Usb; RootKind.LINKED -> Icons.Outlined.Folder
        }, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(r.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val space = if (r.freeBytes != null && r.totalBytes != null && r.totalBytes > 0) "${humanSize(r.freeBytes)} free of ${humanSize(r.totalBytes)}" else null
            listOfNotNull(r.note.ifEmpty { null }, space).joinToString(" · ").takeIf { it.isNotEmpty() }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** THE TRASH — everything deleted through eufiles (and, on desktop, the system Trash), restorable. */
@Composable
internal fun TrashScreen(lib: FilesHost, onBack: () -> Unit) {
    val bin = lib.trash
    val items by produceState(emptyList<com.eumeter.ui.files.core.TrashItem>(), lib.browseVersion) {
        value = withContext(Dispatchers.IO) { runCatching { bin?.list().orEmpty() }.getOrDefault(emptyList()) }
    }
    var chosen by remember { mutableStateOf<com.eumeter.ui.files.core.TrashItem?>(null) }
    var emptying by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize()) {
        item { TopBar("Trash", if (lib.deviceNoun == "phone") "Emptied after 30 days" else "Your system's Trash", onBack = onBack) {
            if (items.isNotEmpty()) TextButton(onClick = { emptying = true }) { Text("Empty", color = MaterialTheme.colorScheme.error) }
        } }
        if (items.isEmpty()) item { Quiet("Nothing in the trash.") }
        items(items, key = { it.id }) { t ->
            Row(Modifier.fillMaxWidth().clickable { chosen = t }.padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(itemIcon(Item(Loc("", ""), t.name, t.isDir)), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(t.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("deleted ${ago(t.deletedAt)} · from ${t.originalPath.substringBeforeLast('/')}", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    chosen?.let { t ->
        AlertDialog(onDismissRequest = { chosen = null }, title = { Text(t.name) },
            text = { Text("Deleted ${ago(t.deletedAt)} from ${t.originalPath}.") },
            confirmButton = { TextButton(onClick = { chosen = null; lib.restoreFromTrash(t.id) }) { Text("Put back") } },
            dismissButton = { TextButton(onClick = { chosen = null; lib.deleteFromTrash(t.id) }) { Text("Delete forever", color = MaterialTheme.colorScheme.error) } })
    }
    if (emptying) AlertDialog(onDismissRequest = { emptying = false }, title = { Text("Empty the trash?") },
        text = { Text("%,d items are deleted for good. They can't be put back after this.".format(items.size)) },
        confirmButton = { TextButton(onClick = { emptying = false; lib.emptyTrash() }) { Text("Empty", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { emptying = false }) { Text("Cancel") } })
}
