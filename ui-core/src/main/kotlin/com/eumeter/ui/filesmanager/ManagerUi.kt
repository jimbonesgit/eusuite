package com.eumeter.ui.filesmanager

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.ui.files.FileKind
import com.eumeter.ui.files.FileKinds
import com.eumeter.ui.files.core.Catalog
import com.eumeter.ui.files.core.InvEntry
import com.eumeter.ui.files.core.Inventory
import com.eumeter.ui.files.core.Tree
import com.eumeter.ui.files.humanSize
import kotlinx.coroutines.launch

// THE EUFILES SCREENS — shared by the phone app (eufiles/) and the desktop
// app (eufiles-desktop/) through [FilesHost]. Moved here from the Android
// activity unchanged in look and behaviour (2026-11-13).

/** Where the person is in eufiles. A stack; Back pops it. */
private sealed interface Screen {
    data object Home : Screen
    data class Folder(val deviceId: String, val uid: String, val dir: String) : Screen
    data class Report(val deviceId: String) : Screen
    data object Settings : Screen
    data class Pick(val op: Op, val uid: String? = null, val dir: String = "") : Screen
    data object Phone : Screen
    data class Recover(val deviceId: String, val uid: String) : Screen
    data object Marks : Screen
    data class Browse(val loc: Loc) : Screen
    data object Trash : Screen
}

/** A copy or move waiting for its destination. */
private data class Op(val move: Boolean, val fromUid: String, val entry: InvEntry, val fromDevice: String? = null) {
    /** From a backup in the eumeter folder (another device's, or a deleted file's) — always a copy. */
    val fromBackup: Boolean get() = fromDevice != null
}

// ── the app ─────────────────────────────────────────────────────────────────

/** The whole of eufiles: a stack of screens over one [FilesHost]. */
@Composable
fun FilesManager(lib: FilesHost, start: Loc? = null) {
    var stack by remember { mutableStateOf(listOfNotNull<Screen>(Screen.Home, start?.let { Screen.Browse(it) })) }
    fun go(s: Screen) { stack = stack + s }
    fun back() { if (stack.size > 1) stack = stack.dropLast(1) }
    fun replace(s: Screen) { stack = stack.dropLast(1) + s }
    lib.BackHandler(enabled = stack.size > 1) { back() }
    // THE CLIPBOARD: what Copy / Cut picked up, carried between folders until pasted.
    var clip by remember { mutableStateOf<Clip?>(null) }

    Column(Modifier.fillMaxSize()) {
        if (lib.picking) Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primaryContainer).padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("Choose a file to send back", color = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.weight(1f))
            TextButton(onClick = { lib.cancelPick() }) { Text("Cancel") }
        }
        lib.busy?.let { msg ->
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(msg, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        }
        lib.problem?.let { msg ->
            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(msg, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = { lib.problem = null }) { Icon(Icons.Outlined.Close, "Dismiss", tint = MaterialTheme.colorScheme.onErrorContainer) }
            }
        }
        lib.lastNote?.let { note ->
            LaunchedEffect(note) { kotlinx.coroutines.delay(3000); if (lib.lastNote == note) lib.lastNote = null }
            Text(note, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        }
        lib.massChange?.let { m ->
            AlertDialog(onDismissRequest = { lib.skipMassChange() },
                title = { Text("Lots changed in “${m.name}”") },
                text = { Text("%,d files changed at once — that usually means a restore, a big re-sync or a branch switch. Back them all up (keeping the earlier copies as versions), or skip it this time?".format(m.count)) },
                confirmButton = { TextButton(onClick = { lib.allowMassChange(m.uid) }) { Text("Back them up") } },
                dismissButton = { TextButton(onClick = { lib.skipMassChange() }) { Text("Skip this time") } })
        }
        Box(Modifier.weight(1f)) {
            when (val s = stack.last()) {
                is Screen.Browse -> BrowseScreen(lib, s.loc, clip, onClip = { clip = it }, onBack = ::back,
                    onOpen = { go(Screen.Browse(it)) }, onJump = { replace(Screen.Browse(it)) })
                Screen.Trash -> TrashScreen(lib, onBack = ::back)
                Screen.Home -> HomeScreen(lib, onOpenFolder = { d, u ->
                        val live = if (d == lib.deviceId) lib.locOfTracked(u) else null
                        go(if (live != null) Screen.Browse(live) else Screen.Folder(d, u, "")) },
                    onBrowse = { go(Screen.Browse(it)) }, onTrash = { go(Screen.Trash) },
                    onPlace = { p -> go(Screen.Folder(p.source.deviceId, p.source.uid, if (p.entry.isDir) p.entry.path else p.entry.parent)) },
                    onReport = { go(Screen.Report(it)) }, onSettings = { go(Screen.Settings) },
                    onLink = { lib.link(null) }, onConnectRecord = { lib.connectRecord() },
                    onPhone = { go(Screen.Phone) })
                is Screen.Folder -> FolderScreen(lib, s, onBack = ::back, onDir = { replace(s.copy(dir = it)) },
                    onCopyMove = { op -> go(Screen.Pick(op)) }, onRecover = { go(Screen.Recover(s.deviceId, s.uid)) },
                    onConnectRecord = { lib.connectRecord() })
                Screen.Phone -> PhoneScreen(lib, onBack = ::back)
                is Screen.Recover -> RecoverScreen(lib, s, onBack = ::back, onRestore = { op -> go(Screen.Pick(op)) })
                Screen.Marks -> MarksScreen(onBack = ::back)
                is Screen.Report -> ReportScreen(lib, s.deviceId, onBack = ::back,
                    onFile = { inv, e -> go(Screen.Folder(inv.source.deviceId, inv.source.uid, e.parent)) })
                Screen.Settings -> SettingsScreen(lib, onBack = ::back, onConnectRecord = { lib.connectRecord() },
                    onLink = { lib.link(null) }, onMarks = { go(Screen.Marks) })
                is Screen.Pick -> PickScreen(lib, s, onBack = ::back, onNavigate = { replace(it) },
                    onDone = { stack = stack.dropLast(1) })
            }
        }
    }
}

@Composable
internal fun TopBar(title: String, subtitle: String? = null, onBack: (() -> Unit)? = null, actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
        else Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        actions()
    }
}

// ── home: everything, every device ──────────────────────────────────────────

@Composable
private fun HomeScreen(lib: FilesHost, onOpenFolder: (String, String) -> Unit, onPlace: (Catalog.Place) -> Unit,
                       onReport: (String) -> Unit, onSettings: () -> Unit, onLink: () -> Unit, onConnectRecord: () -> Unit,
                       onPhone: () -> Unit, onBrowse: (Loc) -> Unit = {}, onTrash: () -> Unit = {}) {
    var query by remember { mutableStateOf("") }
    val cat = lib.catalog
    val me = lib.deviceId
    Column(Modifier.fillMaxSize()) {
        TopBar("eufiles") {
            IconButton(onClick = { lib.refresh() }) { Icon(Icons.Outlined.Refresh, "Refresh") }
            IconButton(onClick = onSettings) { Icon(Icons.Outlined.Settings, "Settings") }
        }
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            placeholder = { Text("Find a file on any device") },
            leadingIcon = { Icon(Icons.Outlined.Search, null) },
            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Outlined.Close, "Clear") } },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        )
        if (query.isNotBlank()) {
            val hits = remember(query, cat) { cat.search(query) }
            LazyColumn(Modifier.fillMaxSize()) {
                if (hits.isEmpty()) item { Quiet("Nothing called that, anywhere.") }
                items(hits, key = { it.source.deviceId + it.source.uid + it.entry.path }) { p ->
                    EntryRow(p.entry, sub = "${p.source.deviceName} · ${p.source.name}${if (p.entry.parent.isNotEmpty()) " › " + p.entry.parent.replace("/", " › ") else ""}",
                        onClick = { onPlace(p) })
                }
            }
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize()) {
            // BROWSE: the whole device, live — eufiles as the file manager.
            if (lib.fullAccess == false) item {
                Card {
                    Text("Use eufiles as your file manager", style = MaterialTheme.typography.titleSmall)
                    Text("To browse everything on this ${lib.deviceNoun} — every folder, not only the ones you link — Android asks you to allow eufiles “All files access”. " +
                        "eufiles still has no internet; it only lists, opens and moves what you ask.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { lib.requestFullAccess() }) { Text("Allow access to all files") }
                }
            }
            if (lib.browseRoots.isNotEmpty()) {
                item { Section("Browse") }
                items(lib.browseRoots, key = { "root" + it.loc }) { r -> RootRow(r) { onBrowse(r.loc) } }
                if (lib.trash != null) item {
                    Row(Modifier.fillMaxWidth().clickable(onClick = onTrash).padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Delete, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(16.dp))
                        Text("Trash", style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
            if (!lib.recordConnected) item {
                Card {
                    Text("See every device's folders here", style = MaterialTheme.typography.titleSmall)
                    Text("Connect your eumeter folder and each device lists its folders there — names and sizes only — so " +
                        "any device can see what's where, even files that aren't backed up.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = onConnectRecord) { Text("Connect eumeter folder") }
                }
            }
            item { DeviceHeader(lib.deviceName + " (this device)", if (lib.deviceNoun == "phone") Icons.Outlined.PhoneAndroid else Icons.Outlined.Computer, null, onReport = { onReport(me) }) }
            val mine = lib.folders.map { f -> lib.localInventory(f.uid) ?: Inventory(
                com.eumeter.ui.files.core.InvSource(f.uid, f.name, me, lib.deviceName, f.provider, f.cloud, backup = f.backup, backedUpAt = f.backedUpAt), emptyList()) }
            if (mine.isEmpty()) item { Quiet("Link a folder — anything on this phone, or a Dropbox, Drive or server folder its own app keeps in sync.") }
            items(mine, key = { "me" + it.source.uid }) { inv -> SourceRow(inv) { onOpenFolder(me, inv.source.uid) } }
            item {
                Row(Modifier.fillMaxWidth().clickable(onClick = onPhone).padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.PhoneAndroid, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text("Your ${lib.deviceNoun}'s folders", color = MaterialTheme.colorScheme.primary)
                        Text(lib.usualPlaces.take(3).joinToString(", ") { it.label } + "… one tap each", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Row(Modifier.fillMaxWidth().clickable(onClick = onLink).padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Add, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(16.dp))
                    Text("Link any folder", color = MaterialTheme.colorScheme.primary)
                }
            }
            for (dev in cat.devices.filter { it.id != me }) {
                item { DeviceHeader(dev.name, Icons.Outlined.Computer, "seen ${ago(dev.lastSeen)}", onReport = { onReport(dev.id) }) }
                items(dev.sources, key = { dev.id + it.source.uid }) { inv -> SourceRow(inv) { onOpenFolder(dev.id, inv.source.uid) } }
            }
            item { Spacer(Modifier.height(32.dp)) }
        }
    }
}

@Composable
internal fun Card(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(16.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(16.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }
}

@Composable
internal fun Quiet(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))

@Composable
private fun DeviceHeader(name: String, icon: ImageVector, sub: String?, onReport: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 18.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            sub?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        TextButton(onClick = onReport) { Text("If lost…") }
    }
}

@Composable
private fun SourceRow(inv: Inventory, onClick: () -> Unit) {
    val s = inv.source
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (s.cloudBacked) Icons.Outlined.Cloud else Icons.Outlined.Folder, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(s.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOf(s.provider, "%,d files".format(inv.fileCount), humanSize(inv.totalBytes)).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FolderMarks(s)
    }
}

/** A folder's keeping, at a glance: its provider's cloud, the eumeter backup, or the warning. */
@Composable
internal fun FolderMarks(s: com.eumeter.ui.files.core.InvSource) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (s.cloudBacked) Mark(MarkKind.CLOUD, s.provider)
        if (s.backup) Mark(if (s.backedUpAt > 0) MarkKind.BACKUP else MarkKind.BACKUP_PENDING, null)
        if (!s.cloudBacked && !s.backup) Mark(MarkKind.ONLY_HERE, null)
    }
}

internal enum class MarkKind { CLOUD, BACKUP, BACKUP_PENDING, DEVICE, ONLY_HERE }

/** THE MARKS — one small icon per place a thing is kept (several can show). See MarksScreen. */
@Composable
internal fun Mark(kind: MarkKind, label: String?) {
    val (icon, tint, desc) = when (kind) {
        MarkKind.CLOUD -> Triple(Icons.Outlined.Cloud, MaterialTheme.colorScheme.secondary, "Kept in ${label ?: "the cloud"}")
        MarkKind.BACKUP -> Triple(Icons.Outlined.Backup, MaterialTheme.colorScheme.primary, "In your eumeter backup")
        MarkKind.BACKUP_PENDING -> Triple(Icons.Outlined.Backup, MaterialTheme.colorScheme.onSurfaceVariant, "Backup not finished yet")
        MarkKind.DEVICE -> Triple(Icons.Outlined.Devices, MaterialTheme.colorScheme.tertiary, "Also on ${label ?: "another device"}")
        MarkKind.ONLY_HERE -> Triple(Icons.Outlined.ErrorOutline, MaterialTheme.colorScheme.error, "Only here — not kept anywhere else")
    }
    Icon(icon, contentDescription = desc, tint = tint, modifier = Modifier.size(16.dp))
}

// ── one folder (any device) ─────────────────────────────────────────────────

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun FolderScreen(lib: FilesHost, s: Screen.Folder, onBack: () -> Unit, onDir: (String) -> Unit,
                         onCopyMove: (Op) -> Unit, onRecover: () -> Unit, onConnectRecord: () -> Unit) {
    val local = if (s.deviceId == lib.deviceId) lib.localInventory(s.uid) else null
    val inv = local ?: lib.catalog.inventories.firstOrNull { it.source.deviceId == s.deviceId && it.source.uid == s.uid }
    if (inv == null) { TopBar("Folder", onBack = onBack); Quiet("This folder isn't listed any more."); return }
    val nodes = remember(inv, s.dir) { Tree.children(inv, s.dir) }
    val conflicts = remember(inv) { com.eumeter.ui.files.core.ConflictCopies.inInventory(inv) }
    var sheetFor by remember { mutableStateOf<InvEntry?>(null) }
    var infoFor by remember { mutableStateOf<InvEntry?>(null) }
    var renaming by remember { mutableStateOf<InvEntry?>(null) }
    var deleting by remember { mutableStateOf<InvEntry?>(null) }
    var backupSheet by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val removed by produceState(emptyList<KeptCopy>(), inv.source.uid, inv.source.backedUpAt) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { lib.removedInBackup(s.deviceId, s.uid) }.getOrDefault(emptyList()) }
    }
    fun openBackup(e: InvEntry) = lib.openBackup(s.deviceId, s.uid, e)
    Column(Modifier.fillMaxSize()) {
        TopBar(inv.source.name, "${inv.source.deviceName} · ${inv.source.provider}" + if (local == null) " · as of ${ago(inv.source.indexedAt)}" else "", onBack = onBack)
        KeptStrip(inv.source, isLocal = local != null) { if (local != null) backupSheet = true }
        if (removed.isNotEmpty()) Text("%,d deleted files are still in the backup — recover…".format(removed.size),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.fillMaxWidth().clickable(onClick = onRecover).padding(horizontal = 20.dp, vertical = 8.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { onDir("") }) { Text(inv.source.name) }
            for ((name, path) in Tree.crumbs(s.dir)) { Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant); TextButton(onClick = { onDir(path) }) { Text(name) } }
        }
        HorizontalDivider()
        LazyColumn(Modifier.fillMaxSize()) {
            if (nodes.isEmpty()) item { Quiet(if (inv.entries.isEmpty() && local != null) "Still reading this folder…" else "Empty.") }
            items(nodes, key = { it.entry.path }) { n ->
                val e = n.entry
                val locs = if (e.isDir) emptyList() else lib.catalog.locations(inv, e)
                val conflictOf = conflicts[e.path]
                val excluded = inv.source.backup && inv.source.excluded(e.path)
                val sub = if (e.isDir) "%,d files · %s".format(n.fileCount, humanSize(n.bytes)) + if (excluded && inv.source.backupExcluded.contains(e.path)) " · not backed up" else ""
                    else listOfNotNull(humanSize(e.size), e.modified.takeIf { it > 0 }?.let { date(it) },
                        conflictOf?.let { "conflict copy of ${it.substringAfterLast('/')}" }).joinToString(" · ")
                EntryRow(e, sub, marks = { if (!e.isDir) FileMarks(locs) }, onClick = {
                    when {
                        e.isDir -> onDir(e.path)
                        local != null -> if (lib.isReady(s.uid)) lib.open(s.uid, e) else lib.problem = "Still reading this folder — try again in a moment."
                        Catalog.isBackedUp(inv, e) -> openBackup(e)
                        else -> infoFor = e
                    }
                }, onLongClick = { sheetFor = e })
            }
            item { Spacer(Modifier.height(32.dp)) }
        }
    }
    sheetFor?.takeIf { local == null }?.let { e ->
        // ANOTHER DEVICE'S file: look, and — when it's in the eumeter backup — open or restore a copy here.
        val inBackup = e.isDir && inv.source.backup || Catalog.isBackedUp(inv, e)
        ModalBottomSheet(onDismissRequest = { sheetFor = null }) {
            Text(e.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            @Composable fun action(label: String, run: () -> Unit) = Text(label, style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.fillMaxWidth().clickable { sheetFor = null; run() }.padding(horizontal = 24.dp, vertical = 14.dp))
            if (inBackup && !e.isDir) action("Open the backup copy") { openBackup(e) }
            if (inBackup) action("Restore a copy to this device…") { onCopyMove(Op(false, s.uid, e, fromDevice = s.deviceId)) }
            if (!e.isDir) action("Where is it kept?") { infoFor = e }
            if (!inBackup) Text("Only its name and size are known here — it isn't backed up with eusync, so there's no copy to open.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            Spacer(Modifier.height(24.dp))
        }
    }
    sheetFor?.takeIf { local != null }?.let { e ->
        val ready = lib.isReady(s.uid)
        ModalBottomSheet(onDismissRequest = { sheetFor = null }) {
            Text(e.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            @Composable fun action(label: String, enabled: Boolean = true, run: () -> Unit) =
                Text(label, style = MaterialTheme.typography.bodyLarge,
                    color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                    modifier = Modifier.fillMaxWidth().clickable(enabled = enabled) { sheetFor = null; run() }.padding(horizontal = 24.dp, vertical = 14.dp))
            if (!e.isDir) action("Open with…", ready) { lib.openWith(s.uid, e) }
            if (!e.isDir && lib.canShare) action("Share", ready) { lib.share(s.uid, e) }
            action("Copy to…", ready) { onCopyMove(Op(false, s.uid, e)) }
            action("Move to…", ready) { onCopyMove(Op(true, s.uid, e)) }
            action("Rename", ready) { renaming = e }
            if (e.isDir && inv.source.backup) {
                val out = e.path in inv.source.backupExcluded
                action(if (out) "Back up this folder again" else "Don't back up this folder") { lib.toggleExcluded(s.uid, e.path) }
            }
            if (!e.isDir) action("Where is it kept?") { infoFor = e }
            action("Delete", ready) { deleting = e }
            Spacer(Modifier.height(24.dp))
        }
    }
    infoFor?.let { e -> InfoDialog(lib, inv, e) { infoFor = null } }
    if (backupSheet && local != null) BackupSheet(lib, local, onConnectRecord) { backupSheet = false }
    renaming?.let { e ->
        var name by remember(e) { mutableStateOf(e.name) }
        AlertDialog(onDismissRequest = { renaming = null }, title = { Text("Rename") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true) },
            confirmButton = { TextButton(enabled = name.isNotBlank() && name != e.name, onClick = {
                renaming = null
                lib.rename(s.uid, e, name.trim())
            }) { Text("Rename") } },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } })
    }
    deleting?.let { e ->
        val count = if (e.isDir) inv.entries.count { !it.isDir && it.path.startsWith(e.path + "/") } else 0
        // SAY EXACTLY WHAT IS RECOVERABLE (Jim: "abundantly clear effects and consequences").
        val inBackup = inv.source.backup && inv.source.backedUpAt > 0 && (e.isDir || Catalog.isBackedUp(inv, e))
        val where = buildString {
            if (inv.source.cloudBacked) append("It's removed from ${inv.source.provider} on all your devices (${inv.source.provider} may keep it in its own deleted files for a while). ")
            else if (lib.deletesToTrash) append("It goes to the Trash. ")
            else append("It's removed from this ${lib.deviceNoun}. ")
            if (inBackup) append("A copy stays in your eumeter backup — you can recover it from this folder.")
            else if (!inv.source.cloudBacked && !lib.deletesToTrash) append("It isn't kept anywhere else, so this can't be undone.")
        }
        AlertDialog(onDismissRequest = { deleting = null },
            title = { Text("Delete “${e.name}”?") },
            text = { Text((if (e.isDir) "The folder and the %,d files in it. ".format(count) else "") + where) },
            confirmButton = { TextButton(onClick = {
                deleting = null
                lib.delete(s.uid, e)
            }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } })
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EntryRow(e: InvEntry, sub: String, onClick: () -> Unit, onLongClick: (() -> Unit)? = null, marks: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(iconFor(e), null, tint = if (e.isDir) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(e.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        marks()
    }
}

/** A file's marks: one per place it's kept; the warning when that's nowhere but here. */
@Composable
internal fun FileMarks(locs: List<Catalog.Location>) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (locs.isEmpty()) Mark(MarkKind.ONLY_HERE, null)
        locs.forEach { l -> when (l) {
            is Catalog.Location.Cloud -> Mark(MarkKind.CLOUD, l.provider)
            is Catalog.Location.Backup -> Mark(MarkKind.BACKUP, null)
            is Catalog.Location.Device -> Mark(MarkKind.DEVICE, l.name)
        } }
    }
}

/** Under a folder's title: where its files are kept, in words, with the marks. Tap (this device) to change backup. */
@Composable
private fun KeptStrip(s: com.eumeter.ui.files.core.InvSource, isLocal: Boolean, onTap: () -> Unit) {
    val words = buildList {
        if (s.cloudBacked) add("kept in ${s.provider}")
        if (s.backup) add(if (s.backedUpAt > 0) "backed up with eusync ${ago(s.backedUpAt)}" else "backup starting")
        if (isEmpty()) add(if (isLocal) "only on this device — not backed up" else "only on ${s.deviceName} — not backed up")
    }
    Row(Modifier.fillMaxWidth().clickable(enabled = isLocal, onClick = onTap).padding(horizontal = 20.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        FolderMarks(s)
        Spacer(Modifier.width(8.dp))
        Text(words.joinToString(" · ").replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodySmall,
            color = if (!s.cloudBacked && !s.backup) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f))
        if (isLocal) Text("Backup…", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
}

/**
 * BACK UP WITH EUSYNC, for one folder — the explanation changes with the
 * folder, so the choice is clear: a Dropbox/Drive folder is already kept
 * (back up only to have it where that app isn't); a folder only on this
 * device survives losing it only this way.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BackupSheet(lib: FilesHost, l: Inventory, onConnectRecord: () -> Unit, onDismiss: () -> Unit) {
    val f = lib.folders.firstOrNull { it.uid == l.source.uid } ?: return
    var confirming by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Back up “${f.name}” with eusync", style = MaterialTheme.typography.titleMedium)
            Text(if (f.cloud)
                "${f.provider} already keeps these files — they survive losing this ${lib.deviceNoun}, and they're on every device where ${f.provider} is set up. " +
                    "Back up with eusync only if you want them on a device without ${f.provider}."
            else
                "These files are only on this ${lib.deviceNoun}. If it's lost or broken, they're gone. Backing up keeps a copy in your eumeter folder, " +
                    "and eusync carries it to your other devices.",
                style = MaterialTheme.typography.bodyMedium)
            Text("%,d files · %s".format(l.fileCount, humanSize(l.totalBytes)) +
                if (f.backup) " · ${if (f.backedUpAt > 0) "last backed up ${ago(f.backedUpAt)}" else "first backup not finished"}" else "",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!lib.recordConnected) {
                Text("Connect your eumeter folder first — that's where the copy goes.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { onDismiss(); onConnectRecord() }) { Text("Connect eumeter folder") }
            } else Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Back up with eusync", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Switch(checked = f.backup, onCheckedChange = { on -> if (on) confirming = true else lib.setBackup(f.uid, false) })
            }
            if (f.backup) {
                Text("New and changed files are copied each time eufiles looks. A changed file keeps its previous copy; a deleted file's copy is never removed, so you can recover it.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { onDismiss(); lib.refresh() }) { Text("Back up now") }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    if (confirming) AlertDialog(onDismissRequest = { confirming = false },
        title = { Text("Back up %s?".format(humanSize(l.totalBytes))) },
        text = { Text("eufiles copies %,d files into your eumeter folder. They take that much space there, in your eusync storage, and on each device eusync carries the eumeter folder to. Turning it off later keeps what was already copied.".format(l.fileCount)) },
        confirmButton = { TextButton(onClick = { confirming = false; lib.setBackup(f.uid, true) }) { Text("Back up") } },
        dismissButton = { TextButton(onClick = { confirming = false }) { Text("Cancel") } })
}

private fun iconFor(e: InvEntry): ImageVector = if (e.isDir) Icons.Outlined.Folder else when (FileKinds.of(e.name, e.mime)) {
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
private fun InfoDialog(lib: FilesHost, inv: Inventory, e: InvEntry, onDismiss: () -> Unit) {
    val also = lib.catalog.elsewhere(inv, e)
    AlertDialog(onDismissRequest = onDismiss, title = { Text(e.name) }, text = {
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${inv.source.deviceName} · ${inv.source.name}${if (e.parent.isNotEmpty()) " › " + e.parent.replace("/", " › ") else ""}")
                Text(listOfNotNull(humanSize(e.size), e.modified.takeIf { it > 0 }?.let { date(it) }).joinToString(" · "),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                com.eumeter.ui.files.core.ConflictCopies.match(e.name)?.takeIf { com.eumeter.ui.files.core.ConflictCopies.inInventory(inv).containsKey(e.path) }?.let { m ->
                    Text("A conflict copy: ${m.by} kept both versions when two devices changed “${m.original}”. Open both, keep what you want, delete the other.",
                        color = MaterialTheme.colorScheme.tertiary)
                }
                val locs = lib.catalog.locations(inv, e)
                if (locs.isEmpty()) Text("Only here — not kept anywhere else.", color = MaterialTheme.colorScheme.error)
                locs.forEach { l -> Row(verticalAlignment = Alignment.CenterVertically) {
                    when (l) {
                        is Catalog.Location.Cloud -> { Mark(MarkKind.CLOUD, l.provider); Text("  Kept in ${l.provider}") }
                        is Catalog.Location.Backup -> { Mark(MarkKind.BACKUP, null); Text("  In your eumeter backup" + if (l.at > 0) " (${ago(l.at)})" else "") }
                        is Catalog.Location.Device -> { Mark(MarkKind.DEVICE, l.name); Text("  Also on ${l.name}") }
                    }
                } }
                if (also.isNotEmpty()) {
                    Text("Also at:", fontWeight = FontWeight.SemiBold)
                    also.take(8).forEach { p -> Text("• ${p.source.deviceName} · ${p.source.name} › ${p.entry.path.replace("/", " › ")}") }
                    if (also.size > 8) Text("…and ${also.size - 8} more")
                }
                if (inv.source.deviceId != lib.deviceId) Text("It's on ${inv.source.deviceName}, not this device.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } })
}

// ── if this device were lost ────────────────────────────────────────────────

@Composable
private fun ReportScreen(lib: FilesHost, deviceId: String, onBack: () -> Unit, onFile: (Inventory, InvEntry) -> Unit) {
    val r = remember(lib.catalog, deviceId) { lib.catalog.report(deviceId) }
    if (r == null) { TopBar("If lost", onBack = onBack); Quiet("Nothing is listed for this device yet."); return }
    LazyColumn(Modifier.fillMaxSize()) {
        item { TopBar("If ${r.device.name} were lost", "listed ${ago(r.device.lastSeen)}", onBack = onBack) }
        item {
            Card {
                Text("%,d files · %s would be safe".format(r.safeFiles, humanSize(r.safeBytes)), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                Text("kept by a cloud service, in your eumeter backup, or found on another device", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Text("%,d files · %s only there".format(r.onlyHereFiles, humanSize(r.onlyHereBytes)), style = MaterialTheme.typography.titleMedium,
                    color = if (r.onlyHereFiles > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                Text(if (r.onlyHereFiles > 0) "these exist nowhere else that eufiles can see" else "nothing would be lost",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        for (sr in r.sources) {
            item {
                val s = sr.inventory.source
                Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                    Text(s.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(buildList {
                        if (sr.inCloudFiles > 0) add("%,d in %s".format(sr.inCloudFiles, s.provider))
                        if (sr.inBackupFiles > 0) add("%,d in the eumeter backup".format(sr.inBackupFiles))
                        if (sr.elsewhereFiles > 0) add("%,d on other devices".format(sr.elsewhereFiles))
                        add("%,d only here (%s)".format(sr.onlyHere.size, humanSize(sr.onlyHereBytes)))
                    }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(sr.onlyHere.take(200), key = { sr.inventory.source.uid + it.path }) { e ->
                EntryRow(e, "${humanSize(e.size)} · ${e.parent.ifEmpty { sr.inventory.source.name }.replace("/", " › ")}", onClick = { onFile(sr.inventory, e) })
            }
            if (sr.onlyHere.size > 200) item { Quiet("…and %,d more, smaller.".format(sr.onlyHere.size - 200)) }
        }
        item { Spacer(Modifier.height(32.dp)) }
    }
}

// ── copy / move: choose where ───────────────────────────────────────────────

@Composable
private fun PickScreen(lib: FilesHost, s: Screen.Pick, onBack: () -> Unit, onNavigate: (Screen.Pick) -> Unit, onDone: () -> Unit) {
    val verb = if (s.op.move) "Move" else if (s.op.fromBackup) "Restore" else "Copy"
    Column(Modifier.fillMaxSize()) {
        TopBar("$verb “${s.op.entry.name}”", if (s.uid == null) "Choose a folder on this device" else lib.folders.firstOrNull { it.uid == s.uid }?.name, onBack = {
            if (s.uid == null) onBack() else if (s.dir.isEmpty()) onNavigate(s.copy(uid = null)) else onNavigate(s.copy(dir = s.dir.substringBeforeLast('/', "")))
        })
        if (s.uid == null) {
            LazyColumn(Modifier.weight(1f)) {
                items(lib.folders.mapNotNull { lib.localInventory(it.uid) }, key = { it.source.uid }) { l -> SourceRow(l) { onNavigate(s.copy(uid = l.source.uid, dir = "")) } }
            }
            return@Column
        }
        val target = lib.localInventory(s.uid) ?: return@Column
        val dirs = remember(target, s.dir) { Tree.children(target, s.dir).filter { it.entry.isDir } }
        if (s.dir.isNotEmpty()) Text(s.dir.replace("/", " › "), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp))
        LazyColumn(Modifier.weight(1f)) {
            if (dirs.isEmpty()) item { Quiet("No folders inside — this is the place, or go back.") }
            items(dirs, key = { it.entry.path }) { n -> EntryRow(n.entry, "%,d files".format(n.fileCount), onClick = { onNavigate(s.copy(dir = n.entry.path)) }) }
        }
        val src = s.op
        val intoItself = !src.fromBackup && src.entry.isDir && s.uid == src.fromUid && (s.dir == src.entry.path || s.dir.startsWith(src.entry.path + "/"))
        val sameSpot = !src.fromBackup && s.uid == src.fromUid && s.dir == src.entry.parent
        FilledTonalButton(
            enabled = !intoItself && !(src.move && sameSpot),
            onClick = {
                onDone()
                lib.transfer(src.fromDevice, src.fromUid, src.entry, s.uid, s.dir, src.move)
            },
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        ) { Text(when { intoItself -> "Can't put a folder inside itself"; src.move && sameSpot -> "It's already here"; else -> "$verb here" }) }
    }
}

// ── settings ────────────────────────────────────────────────────────────────

@Composable
private fun SettingsScreen(lib: FilesHost, onBack: () -> Unit, onConnectRecord: () -> Unit, onLink: () -> Unit, onMarks: () -> Unit) {
    var name by remember { mutableStateOf(lib.deviceName) }
    var removing by remember { mutableStateOf<FolderInfo?>(null) }
    var renaming by remember { mutableStateOf<FolderInfo?>(null) }
    LazyColumn(Modifier.fillMaxSize()) {
        item { TopBar("Settings", onBack = onBack) }
        item { Section("This device") }
        item {
            Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("Shown on your other devices as") }, modifier = Modifier.weight(1f))
                TextButton(enabled = name.isNotBlank() && name != lib.deviceName, onClick = { lib.renameDevice(name) }) { Text("Save") }
            }
        }
        item { Section("eumeter folder") }
        item {
            Column(Modifier.padding(horizontal = 20.dp)) {
                Text(if (!lib.recordConnected) "Not connected — this device's folders are listed only here."
                    else "Connected — each device lists its folders there, and eusync carries the lists.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = onConnectRecord) { Text(if (!lib.recordConnected) "Connect" else "Change") }
            }
        }
        item { Section("Linked folders") }
        items(lib.folders, key = { it.uid }) { f ->
            Column(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable { renaming = f }) {
                        Text(f.name, style = MaterialTheme.typography.bodyLarge)
                        Text(f.provider, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = { removing = f }) { Text("Unlink") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Kept in the cloud by its app", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Switch(checked = f.cloud, onCheckedChange = { c -> lib.editFolder(f.uid) { it.copy(cloud = c) } })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Back up with eusync", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text(if (f.backup) "On" else "Off", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Show hidden files", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Switch(checked = f.showHidden, onCheckedChange = { c -> lib.editFolder(f.uid) { it.copy(showHidden = c) } })
                }
            }
        }
        item { TextButton(onClick = onLink, modifier = Modifier.padding(horizontal = 12.dp)) { Text("Link a folder") } }
        item { TextButton(onClick = onMarks, modifier = Modifier.padding(horizontal = 12.dp)) { Text("What the marks mean") } }
        item {
            Text("eufiles has no internet access. Dropbox, Drive and servers reach it as folders their own apps keep in sync; " +
                "the lists of what's where travel with your eumeter folder through eusync. Files themselves never leave their folder unless you copy or move them.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(20.dp))
        }
    }
    removing?.let { f ->
        AlertDialog(onDismissRequest = { removing = null }, title = { Text("Unlink “${f.name}”?") },
            text = { Text("eufiles stops listing it, here and on your other devices. The folder and its files stay exactly where they are.") },
            confirmButton = { TextButton(onClick = { removing = null; lib.unlink(f.uid) }) { Text("Unlink") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } })
    }
    renaming?.let { f ->
        var n by remember(f) { mutableStateOf(f.name) }
        AlertDialog(onDismissRequest = { renaming = null }, title = { Text("Name this folder") },
            text = { OutlinedTextField(value = n, onValueChange = { n = it }, singleLine = true) },
            confirmButton = { TextButton(enabled = n.isNotBlank(), onClick = { renaming = null; lib.editFolder(f.uid) { it.copy(name = n.trim()) } }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } })
    }
}

@Composable
internal fun Section(title: String) = Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
    modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 6.dp))

// ── words for times ─────────────────────────────────────────────────────────

internal fun ago(ms: Long): String {
    if (ms <= 0) return "never"
    val d = System.currentTimeMillis() - ms
    return when {
        d < 90_000 -> "just now"
        d < 3_600_000 -> "${d / 60_000} min ago"
        d < 86_400_000 -> "${d / 3_600_000} h ago"
        d < 14 * 86_400_000L -> "${d / 86_400_000} days ago"
        else -> date(ms)
    }
}

internal fun date(ms: Long): String = java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.getDefault()).format(java.util.Date(ms))

val EufilesDark = darkColorScheme(
    primary = Color(0xFFFD5F3A), secondary = Color(0xFFFBB82E),
    background = Color(0xFF0D0A08), surface = Color(0xFF14110E),
    surfaceVariant = Color(0xFF2A241F), onSurfaceVariant = Color(0xFFB8AC9F),
)
val EufilesLight = lightColorScheme(
    primary = Color(0xFFC8431F), secondary = Color(0xFFB57F0A),
    background = Color(0xFFFBF7F2), surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFEFE7DD), onSurfaceVariant = Color(0xFF5E544A),
)

// ── your phone, one tap per folder ──────────────────────────────────────────

/**
 * THE WHOLE PHONE, EASILY (Jim: "as easy as possible to know about the
 * whole android device — all files that are surface, not the hidden
 * technical stuff, or only what one selects"). Android lets an app see a
 * folder only when the person picks it, and won't let anyone pick the top
 * of the phone's storage or the Download folder itself — so eufiles lists
 * the usual places, each opening the system picker right on it: one tap,
 * "Use this folder". Hidden clutter inside is skipped automatically.
 */
@Composable
private fun PhoneScreen(lib: FilesHost, onBack: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize()) {
        item { TopBar("Your ${lib.deviceNoun}'s folders", "Link the ones you want eufiles to know about", onBack = onBack) }
        item { Quiet("Each opens the folder picker right on that folder — choose it and allow access. Only what you link is listed; hidden technical files are left out.") }
        items(lib.usualPlaces, key = { it.id }) { p ->
            val done = lib.isPlaceLinked(p)
            Row(Modifier.fillMaxWidth().clickable(enabled = !done) { lib.link(p) }.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Folder, null, tint = if (done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(p.label, style = MaterialTheme.typography.bodyLarge)
                    if (p.note.isNotEmpty()) Text(p.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(if (done) "Linked" else "Link", color = if (done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge)
            }
        }
        item {
            Row(Modifier.fillMaxWidth().clickable { lib.link(null) }.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Add, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text("Something else…", style = MaterialTheme.typography.bodyLarge)
                    Text(if (lib.deviceNoun == "phone") "an SD card, a folder inside Download, or a Dropbox / Drive folder" else "any folder — including your Dropbox or Drive folder",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (lib.deviceNoun == "phone") item { Quiet("Android doesn't let any app link the whole phone or the Download folder itself — link the folders inside Download you care about.") }
    }
}

// ── recover deleted files from the backup ───────────────────────────────────

@Composable
private fun RecoverScreen(lib: FilesHost, s: Screen.Recover, onBack: () -> Unit, onRestore: (Op) -> Unit) {
    val removed by produceState<List<KeptCopy>?>(null, s) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { lib.removedInBackup(s.deviceId, s.uid) }.getOrDefault(emptyList()) }
    }
    val name = lib.catalog.inventories.firstOrNull { it.source.deviceId == s.deviceId && it.source.uid == s.uid }?.source?.name ?: "this folder"
    LazyColumn(Modifier.fillMaxSize()) {
        item { TopBar("Deleted from $name", "Their last copies are still in the eumeter backup", onBack = onBack) }
        val list = removed
        if (list == null) item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(20.dp)) }
        else if (list.isEmpty()) item { Quiet("Nothing deleted is waiting here.") }
        else items(list, key = { it.path }) { k ->
            val e = InvEntry(k.path, false, k.size, k.modified)
            EntryRow(e, "deleted ${ago(k.removedAt)} · ${humanSize(k.size)}${if (e.parent.isNotEmpty()) " · " + e.parent.replace("/", " › ") else ""}",
                onClick = { onRestore(Op(false, s.uid, e, fromDevice = s.deviceId)) })
        }
        item { Quiet("Tap a file to restore a copy into any folder on this device.") }
        if (!list.isNullOrEmpty()) item {
            var asking by remember { mutableStateOf(false) }
            TextButton(onClick = { asking = true }, modifier = Modifier.padding(horizontal = 12.dp)) { Text("Clear these from the backup…", color = MaterialTheme.colorScheme.error) }
            if (asking) AlertDialog(onDismissRequest = { asking = false },
                title = { Text("Clear %,d deleted files?".format(list.size)) },
                text = { Text("Their last copies are removed from the eumeter backup on every device. They can't be recovered after this.") },
                confirmButton = { TextButton(onClick = { asking = false; lib.clearRemoved(s.deviceId, s.uid); onBack() }) { Text("Clear", color = MaterialTheme.colorScheme.error) } },
                dismissButton = { TextButton(onClick = { asking = false }) { Text("Keep them") } })
        }
    }
}

// ── what the marks mean ─────────────────────────────────────────────────────

@Composable
private fun MarksScreen(onBack: () -> Unit) {
    @Composable fun line(kind: MarkKind, title: String, body: String) = Row(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
        Box(Modifier.padding(top = 2.dp)) { Mark(kind, null) }
        Spacer(Modifier.width(14.dp))
        Column { Text(title, style = MaterialTheme.typography.bodyLarge); Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item { TopBar("What the marks mean", onBack = onBack) }
        item { Quiet("Every file and folder shows where it's kept — one mark per place, so a file can have several.") }
        item { line(MarkKind.CLOUD, "Kept by a cloud service", "Dropbox, Google Drive and the like keep it — it survives losing this device, and it's on every device where that app is set up. No eusync backup needed, unless you want it on a device without that app.") }
        item { line(MarkKind.BACKUP, "In your eumeter backup", "eufiles copied it into your eumeter folder and eusync carries it to your other devices. Deleted or changed files keep their earlier copies, so accidents can be undone.") }
        item { line(MarkKind.BACKUP_PENDING, "Backup not finished", "Backup is on, but the first copy hasn't completed yet.") }
        item { line(MarkKind.DEVICE, "Also on another device", "The same file (same name and size) is listed on another of your devices.") }
        item { line(MarkKind.ONLY_HERE, "Only here", "Not kept anywhere else eufiles can see. If this device is lost, so is this. Turn on “Back up with eusync” for its folder to keep a copy.") }
        item { Spacer(Modifier.height(32.dp)) }
    }
}
