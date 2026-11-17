package com.eumeter.ui.filesmanager

import com.eumeter.ui.files.EuLabel
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.eumeter.ui.files.core.Catalog
import com.eumeter.ui.files.core.FolderLink
import com.eumeter.ui.files.core.InvEntry
import com.eumeter.ui.files.core.Inventory
import com.eumeter.ui.files.core.Tree
import com.eumeter.ui.files.counted
import com.eumeter.ui.files.humanSize

/*
 * A CABINET THAT SHOWS A FOLDER (Jim, 2026-11-13) — the eumeter side of the
 * cabinet's folderLink, shared by eumeter's phone and desktop apps. eumeter
 * only LISTS: the folder lists come from eufiles (in the eumeter folder), and
 * opening a file is handed to eufiles. No file access, no new permission.
 */

/** The linked folder's inventory, if any device lists it. */
fun Catalog.inventoryOf(link: FolderLink): Inventory? =
    inventories.firstOrNull { it.source.deviceId == link.deviceId && it.source.uid == link.folderUid }

/** Choose which folder this cabinet shows — any device's tracked folder — or none. */
@Composable
fun FolderLinkPicker(catalog: Catalog, current: FolderLink?, onPick: (FolderLink?) -> Unit, onDismiss: () -> Unit,
                     title: String = "Show a folder's files here") {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = {
        Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
            if (catalog.devices.isEmpty()) Text(
                "No folders yet. Folders appear here once eufiles keeps track of them — on any device, with its eumeter folder connected.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            catalog.devices.forEach { dev ->
                Text(dev.name, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
                dev.sources.forEach { inv ->
                    val s = inv.source
                    val on = current?.deviceId == s.deviceId && current.folderUid == s.uid
                    Row(Modifier.fillMaxWidth().clickable { onPick(FolderLink(s.deviceId, s.uid, s.name)) }
                        .background(if (on) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface, RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Folder, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(s.name, style = MaterialTheme.typography.bodyLarge)
                            Text("${s.provider} · ${counted(inv.fileCount, "file")} · ${humanSize(inv.totalBytes)}",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        FolderMarks(s)
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
        dismissButton = { if (current != null) TextButton(onClick = { onPick(null) }) { EuLabel("No folder") } })
}

/** Under the cabinet's bar: the folder it shows, with its keeping marks. */
@Composable
fun LinkedFolderStrip(catalog: Catalog, link: FolderLink, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val inv = catalog.inventoryOf(link)
    Row(modifier.fillMaxWidth().clickable(onClick = onClick).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
        .padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.Folder, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(link.name.ifEmpty { "Folder" }, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(inv?.let { "${it.source.deviceName} · ${counted(it.fileCount, "file")} · ${humanSize(it.totalBytes)}" }
                ?: "not listed yet — eusync may still be carrying it", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        inv?.let { FolderMarks(it.source) }
    }
}

/**
 * The linked folder, browsable (full screen): folders and files with their
 * marks. A file tap is handed to [onOpenFile] (the app passes it to eufiles).
 */
@Composable
fun LinkedFolderPanel(catalog: Catalog, link: FolderLink, onOpenFile: (Inventory, InvEntry) -> Unit, onDismiss: () -> Unit) {
    var dir by remember { mutableStateOf("") }
    val inv = catalog.inventoryOf(link)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { if (dir.isEmpty()) onDismiss() else dir = dir.substringBeforeLast('/', "") }) {
                        if (dir.isEmpty()) Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") else Icon(com.eumeter.ui.files.EuIcons.Up, "Up to the folder above")
                    }
                    Column(Modifier.weight(1f)) {
                        Text(link.name.ifEmpty { "Folder" }, style = MaterialTheme.typography.titleLarge, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        inv?.let { Text("${it.source.deviceName} · ${it.source.provider} · as of ${ago(it.source.indexedAt)}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "Close") }
                }
                if (dir.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
                    TextButton(onClick = { dir = "" }) { EuLabel(link.name.ifEmpty { "Folder" }) }
                    Tree.crumbs(dir).forEach { (n, p) -> Text("›", modifier = Modifier.align(Alignment.CenterVertically)); TextButton(onClick = { dir = p }) { EuLabel(n) } }
                }
                HorizontalDivider()
                if (inv == null) { Quiet("This folder isn't listed on this device yet — eusync may still be carrying its list."); return@Column }
                val nodes = remember(inv, dir) { Tree.children(inv, dir) }
                LazyColumn(Modifier.fillMaxSize()) {
                    items(nodes, key = { it.entry.path }) { n ->
                        val e = n.entry
                        Row(Modifier.fillMaxWidth().clickable { if (e.isDir) dir = e.path else onOpenFile(inv, e) }
                            .padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(itemIcon(Item(Loc("", ""), e.name, e.isDir, mime = e.mime)), null,
                                tint = if (e.isDir) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.width(16.dp))
                            Column(Modifier.weight(1f)) {
                                Text(e.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(if (e.isDir) counted(n.fileCount, "file") + " · " + humanSize(n.bytes)
                                    else listOfNotNull(humanSize(e.size), e.modified.takeIf { it > 0 }?.let { date(it) }).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (!e.isDir) FileMarks(catalog.locations(inv, e), inv.source)
                        }
                    }
                }
            }
        }
    }
}


/** The search row key for a file in a device's folder. */
object EFileKey {
    fun of(deviceId: String, folderUid: String, path: String) = "efile:$deviceId:$folderUid:$path"
    /** (device, folder, path) — or null when [key] isn't a file row. */
    fun parse(key: String): Triple<String, String, String>? {
        if (!key.startsWith("efile:")) return null
        val p = key.removePrefix("efile:").split(':', limit = 3)
        return if (p.size == 3) Triple(p[0], p[1], p[2]) else null
    }
}


/**
 * "+ › A FILE…": pick any file on any of your devices — first its folder,
 * then the file — to make a panel for it (a FILE widget).
 */
@Composable
fun FilePickerFlow(catalog: Catalog, onPick: (Inventory, InvEntry) -> Unit, onDismiss: () -> Unit) {
    var folder by remember { mutableStateOf<FolderLink?>(null) }
    val f = folder
    if (f == null) FolderLinkPicker(catalog, null, onPick = { it?.let { l -> folder = l } ?: onDismiss() }, onDismiss = onDismiss,
        title = "A file — which folder?")
    else LinkedFolderPanel(catalog, f, onOpenFile = onPick, onDismiss = { folder = null })
}

