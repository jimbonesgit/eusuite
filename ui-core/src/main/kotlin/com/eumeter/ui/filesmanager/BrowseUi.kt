package com.eumeter.ui.filesmanager

import androidx.compose.foundation.layout.heightIn
import com.eumeter.look.EuDeleteIcon
import com.eumeter.look.EuLabel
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
import androidx.compose.material.icons.outlined.Eject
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
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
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
import com.eumeter.ui.files.counted
import com.eumeter.ui.files.humanSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The folder a location sits in (same root), or null at the top. */
internal fun parentOf(l: Loc): Loc? = if (l.path.isEmpty() || l.path == "/") null
    else Loc(l.root, l.path.substringBeforeLast('/', "").let { if (it.isEmpty() && l.path.startsWith("/")) "/" else it })

/** The icon eufiles shows for [i] (a desktop host draws it in its drag picture). */
fun itemIconOf(i: Item): ImageVector = itemIcon(i)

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
internal fun RootRow(r: BrowseRoot, onEject: (() -> Unit)? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(rootIcon(r.kind), null, tint = if (r.mounted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(r.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val space = if (r.freeBytes != null && r.totalBytes != null && r.totalBytes > 0) "${humanSize(r.freeBytes)} free of ${humanSize(r.totalBytes)}" else null
            listOfNotNull(r.note.ifEmpty { null }, space).joinToString(" · ").takeIf { it.isNotEmpty() }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (r.ejectable && onEject != null) IconButton(onClick = onEject) {
            Icon(androidx.compose.material.icons.Icons.Outlined.Eject, "Eject", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** THE TRASH — everything deleted through eufiles (and, on desktop, the system Trash), restorable. */
@Composable
internal fun TrashScreen(lib: FilesHost, onBack: () -> Unit, onMenu: (() -> Unit)? = null) {
    val bin = lib.trash
    // a trash that can't be read says so (it used to look empty, which reads as "everything is gone")
    val read by produceState<Result<List<com.eumeter.ui.files.core.TrashItem>>?>(null, lib.browseVersion) {
        value = withContext(Dispatchers.IO) { runCatching { bin?.list().orEmpty() } }
    }
    val items = read?.getOrNull().orEmpty()
    var chosen by remember { mutableStateOf<com.eumeter.ui.files.core.TrashItem?>(null) }
    var forever by remember { mutableStateOf<com.eumeter.ui.files.core.TrashItem?>(null) }
    var emptying by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize()) {
        item { TopBar("Trash", if (lib.deviceNoun == "phone") "Emptied after 30 days" else "Your system's Trash", onBack = onBack) {
            if (items.isNotEmpty()) TextButton(onClick = { emptying = true }) { EuLabel("Empty", color = MaterialTheme.colorScheme.error) }
            MenuDoor(onMenu)
        } }
        val r = read
        if (r == null) item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp)) }
        else if (r.isFailure) item { Text("The trash can't be read: ${r.exceptionOrNull()?.message ?: "no reason given"}. Nothing in it has been removed.",
            color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp)) }
        else if (items.isEmpty()) item { Quiet(if (lib.deviceNoun == "phone") "Nothing in the trash. What you delete on this phone's storage waits here for 30 days."
            else "Nothing in the Trash.") }
        items(items, key = { it.id }) { t ->
            var menu by remember { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth().onRightClick { menu = true }.clickable { chosen = t }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(itemIcon(Item(Loc("", ""), t.name, t.isDir)), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(t.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("deleted ${ago(t.deletedAt)} · from ${t.originalPath.substringBeforeLast('/')}", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                // the same two acts as a tap, as words behind the row's ⋮ (and a right click)
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "More for ${t.name}", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        com.eumeter.look.EuMenuItem(text = { Text("Put back") }, onClick = { menu = false; lib.restoreFromTrash(t.id) })
                        com.eumeter.look.EuMenuItem(text = { Text("Delete forever…", color = MaterialTheme.colorScheme.error) }, onClick = { menu = false; forever = t })
                    }
                }
            }
        }
        item { Spacer(Modifier.height(32.dp)) }
    }
    // A tap used to offer "Put back" or "Delete forever" and nothing else (U118): the only way out was to tap beside
    // the dialog. Now there is a Cancel, and "Delete forever" is asked once more before it can't be taken back.
    chosen?.let { t ->
        AlertDialog(onDismissRequest = { chosen = null }, title = { Text(t.name) },
            text = { Text("Deleted ${ago(t.deletedAt)} from ${t.originalPath}.") },
            confirmButton = { TextButton(onClick = { chosen = null; lib.restoreFromTrash(t.id) }) { EuLabel("Put back") } },
            dismissButton = {
                TextButton(onClick = { chosen = null; forever = t }) { EuLabel("Delete forever…", color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = { chosen = null }) { EuLabel("Cancel") }
            })
    }
    forever?.let { t ->
        AlertDialog(onDismissRequest = { forever = null }, title = { Text("Delete “${t.name}” forever?") },
            text = { Text("It leaves the trash and can't be put back after this.") },
            confirmButton = { TextButton(onClick = { forever = null; lib.deleteFromTrash(t.id) }) { EuLabel("Delete forever", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { forever = null }) { EuLabel("Cancel") } })
    }
    if (emptying) AlertDialog(onDismissRequest = { emptying = false }, title = { Text("Empty the trash?") },
        text = { Text(counted(items.size, "item") + (if (items.size == 1) " is deleted for good. It" else " are deleted for good. They") + " can't be put back after this.") },
        confirmButton = { TextButton(onClick = { emptying = false; lib.emptyTrash() }) { EuLabel("Empty", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { emptying = false }) { EuLabel("Cancel") } })
}


// ── inside an archive ───────────────────────────────────────────────────────

/**
 * An archive, browsed like a folder. A TAP OPENS: a folder is entered, a file
 * is shown in the viewer (read-only, the archive untouched —
 * [FilesHost.openArchiveEntry]). Taking something OUT is the row's menu (the
 * ⋮, a long press, a right click): "Extract…", next to the archive; all of
 * it is "Extract all" in the bar. A tap used to offer only the extraction.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ArchiveScreen(lib: FilesHost, archive: Item, onBack: () -> Unit) {
    var dir by remember { mutableStateOf("") }
    var askFor by remember { mutableStateOf<com.eumeter.ui.files.core.Archives.Entry?>(null) }
    var menuFor by remember { mutableStateOf<String?>(null) }
    val entries by produceState<Result<List<com.eumeter.ui.files.core.Archives.Entry>>?>(null, archive) {
        value = withContext(Dispatchers.IO) { runCatching { lib.archiveEntries(archive) } }
    }
    val here = parentOf(archive.loc) ?: archive.loc
    // a folder inside the archive is put away first, as an overlay is (the app's one back chain, NavStack.kt)
    ScreenBack(if (dir.isNotEmpty()) BackStep.CLOSE_OVERLAY else null) { dir = dir.substringBeforeLast('/', "") }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (dir.isEmpty()) onBack() else dir = dir.substringBeforeLast('/', "") }) {
                if (dir.isEmpty()) Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") else Icon(com.eumeter.look.EuIcons.Up, "Up to the folder above")
            }
            Column(Modifier.weight(1f)) {
                Text(archive.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                entries?.getOrNull()?.let { e ->
                    Text(counted(e.count { !it.isDir }, "file") + " · ${humanSize(e.sumOf { it.size })} unpacked",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            FilledTonalButton(onClick = { lib.extract(archive, here); onBack() }, modifier = Modifier.padding(end = 8.dp)) { EuLabel("Extract all") }
        }
        if (dir.isNotEmpty()) Text(dir.replace("/", " › "), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))
        HorizontalDivider()
        val r = entries
        when {
            r == null -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp))
            r.isFailure -> Text(r.exceptionOrNull()?.message ?: "This archive can't be read.", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
            else -> LazyColumn(Modifier.fillMaxSize()) {
                val kids = com.eumeter.ui.files.core.Archives.children(r.getOrThrow(), dir)
                items(kids, key = { it.path }) { e ->
                    val open = { if (e.isDir) dir = e.path else lib.openArchiveEntry(archive, e) }
                    Row(Modifier.fillMaxWidth().combinedClickable(onClick = open, onLongClick = { menuFor = e.path })
                        .pointerInput(e.path) {                      // a right click is the menu too
                            awaitPointerEventScope {
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    if (ev.type == PointerEventType.Press && ev.buttons.isSecondaryPressed) { ev.changes.forEach { it.consume() }; menuFor = e.path }
                                }
                            }
                        }
                        .padding(start = 16.dp, top = 4.dp, bottom = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(itemIcon(Item(Loc("", ""), e.name, e.isDir)), null,
                            tint = if (e.isDir) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(e.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (!e.isDir) Text(humanSize(e.size) + (e.modified.takeIf { it > 0 }?.let { " · " + date(it) } ?: ""),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Box {
                            IconButton(onClick = { menuFor = e.path }) { Icon(Icons.Outlined.MoreVert, "More", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                            DropdownMenu(expanded = menuFor == e.path, onDismissRequest = { menuFor = null }) {
                                com.eumeter.look.EuMenuItem(text = { EuLabel("Open") }, onClick = { menuFor = null; open() })
                                com.eumeter.look.EuMenuItem(text = { EuLabel("Extract…") }, onClick = { menuFor = null; askFor = e })
                            }
                        }
                    }
                }
            }
        }
    }
    askFor?.let { e ->
        AlertDialog(onDismissRequest = { askFor = null }, title = { Text(e.name) },
            text = { Text("Extract ${if (e.isDir) "this folder" else "this file"} next to the archive, into a new folder named after it.") },
            confirmButton = { TextButton(onClick = { askFor = null; lib.extract(archive, here, setOf(e.path)) }) { EuLabel("Extract") } },
            dismissButton = { TextButton(onClick = { askFor = null }) { EuLabel("Cancel") } })
    }
}

// ── duplicates ──────────────────────────────────────────────────────────────

/** Identical files in this device's tracked folders: see where each copy is, open one, delete the spares. */
@Composable
internal fun DuplicatesScreen(lib: FilesHost, onBack: () -> Unit, onFolder: (Loc) -> Unit) {
    var progress by remember { mutableStateOf("Looking for files of the same size…") }
    // a comparison that failed says so: it used to read as "No identical files", which is a different thing
    var failed by remember { mutableStateOf<String?>(null) }
    val groups by produceState<List<com.eumeter.ui.files.core.Duplicates.Group>?>(null, lib.browseVersion) {
        value = withContext(Dispatchers.IO) { runCatching { lib.duplicates { progress = it } }
            .onSuccess { failed = null }.getOrElse { failed = "Couldn't compare the files: ${it.message ?: "reading them failed"}."; emptyList() } }
    }
    var deleting by remember { mutableStateOf<Item?>(null) }
    LazyColumn(Modifier.fillMaxSize()) {
        item { TopBar("Duplicates", groups?.let { g -> if (g.isEmpty()) "in your tracked folders" else "%s could be freed".format(humanSize(g.sumOf { it.spare })) }, onBack = onBack) }
        val g = groups
        if (g == null) { item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp)) }; item { Quiet(progress) } }
        else if (failed != null) item { Text(failed!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp)) }
        else if (g.isEmpty()) item { Quiet("No identical files in your tracked folders on this ${lib.deviceNoun}. (Only tracked folders are compared — use “Keep track of this folder” to include one.)") }
        else for (grp in g) {
            item {
                Text(counted(grp.places.size, "copy", "copies") + " · ${humanSize(grp.size)} each", style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 2.dp))
            }
            items(grp.places, key = { grp.hash + it.source.uid + it.entry.path }) { p ->
                val item = lib.itemOf(p)
                Row(Modifier.fillMaxWidth().clickable(enabled = item != null) { item?.let { lib.openItem(it) } }.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(itemIcon(Item(Loc("", ""), p.entry.name, false, mime = p.entry.mime)), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.entry.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${p.source.name}${if (p.entry.parent.isNotEmpty()) " › " + p.entry.parent.replace("/", " › ") else ""}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (item != null) {
                        IconButton(onClick = { parentOf(item.loc)?.let(onFolder) }) { Icon(Icons.Outlined.Folder, "Show in its folder") }
                        IconButton(onClick = { deleting = item }) { EuDeleteIcon("Delete this copy") }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(32.dp)) }
    }
    deleting?.let { i ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Delete this copy of “${i.name}”?") },
            text = { Text("The other copies stay. " + lib.deleteWords(listOf(i))) },
            confirmButton = { TextButton(onClick = { deleting = null; lib.trashItems(listOf(i)) }) { EuLabel("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { EuLabel("Cancel") } })
    }
}
