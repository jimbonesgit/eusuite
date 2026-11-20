package com.eumeter.ui.filesmanager

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Eject
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.SdStorage
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.eumeter.ui.files.FileKind
import com.eumeter.ui.files.FileKinds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

// THE BASICS every file manager has (2026-11-15, checked against Nautilus /
// Dolphin on the desktop and Files by Google / Material Files on Android):
// remembered sort and view, bookmarks, thumbnails, and — on a wide window —
// the places sidebar.

/** A folder pinned to the sidebar / home (or, starred, any file). */
data class Bookmark(val loc: Loc, val label: String, val isDir: Boolean = true)

/** One step that can be taken back (Ctrl+Z, or the Undo on the bar). */
class Undo(val label: String, val at: Long = System.currentTimeMillis(), val run: () -> Unit)

/** The small choices eufiles remembers on this device, as Compose state, written through to the host. */
internal class UiPrefs(private val lib: FilesHost) {
    var sort by mutableStateOf(lib.pref("browse.sort") ?: "NAME"); private set
    var descending by mutableStateOf(lib.pref("browse.desc") == "1"); private set
    var showHidden by mutableStateOf(lib.pref("browse.hidden") == "1"); private set
    var grid by mutableStateOf(lib.pref("browse.view") == "grid"); private set
    var bookmarks by mutableStateOf(readBookmarks("bookmarks")); private set
    var starred by mutableStateOf(readBookmarks("starred")); private set
    /** What can be undone, newest last; kept for this run of eufiles only. */
    val undos = androidx.compose.runtime.mutableStateListOf<Undo>()
    fun did(label: String, undo: () -> Unit) { undos += Undo(label, run = undo); if (undos.size > 30) undos.removeAt(0) }
    fun undoLast(): Boolean { val u = undos.removeLastOrNull() ?: return false; u.run(); lib.lastNote = "Undone: " + u.label.replaceFirstChar { it.lowercase() }; return true }

    fun isStarred(loc: Loc) = starred.any { it.loc == loc }
    fun toggleStar(i: Item) {
        starred = if (isStarred(i.loc)) starred.filter { it.loc != i.loc } else starred + Bookmark(i.loc, i.name, i.isDir)
        write("starred", starred)
    }

    /** The order of eumeter's places ("HOME:asc" — FileSort.currentFor); null = home's order. */
    var recordSort by mutableStateOf(lib.pref("record.sort")); private set
    fun sortRecord(encoded: String) { recordSort = encoded; lib.setPref("record.sort", encoded) }
    /** The record navigator as a grid (true) or a list; null = eufiles' usual view ([grid]). */
    var recordGrid by mutableStateOf(when (lib.pref("record.view")) { "grid" -> true; "list" -> false; else -> null }); private set
    fun chooseRecordGrid(on: Boolean) { recordGrid = on; lib.setPref("record.view", if (on) "grid" else "list") }

    fun sortBy(key: String, desc: Boolean) { sort = key; descending = desc; lib.setPref("browse.sort", key); lib.setPref("browse.desc", if (desc) "1" else "0") }
    fun chooseHidden(on: Boolean) { showHidden = on; lib.setPref("browse.hidden", if (on) "1" else "0") }
    fun chooseGrid(on: Boolean) { grid = on; lib.setPref("browse.view", if (on) "grid" else "list") }

    // ── PER FOLDER (2026-11-18): list or grid, and the grid's arrangement. Stored only for a
    // folder someone changed; every other folder follows [grid] and flows in the sort order.
    private fun keyOf(loc: Loc) = loc.root + "|" + loc.path
    /** Bumped on every per-folder write, so screens reading these follow. */
    var folderVersion by mutableStateOf(0); private set
    fun gridFor(loc: Loc): Boolean { folderVersion; return when (lib.pref("view:" + keyOf(loc))) { "grid" -> true; "list" -> false; else -> grid } }
    fun chooseGridFor(loc: Loc, on: Boolean) {
        lib.setPref("view:" + keyOf(loc), if (on == grid) null else if (on) "grid" else "list"); folderVersion++
    }
    fun arrangementOf(loc: Loc): Map<String, FolderLayout.Cell> { folderVersion; return FolderLayout.decode(lib.pref("arr:" + keyOf(loc))) }
    fun arrange(loc: Loc, m: Map<String, FolderLayout.Cell>) { lib.setPref("arr:" + keyOf(loc), FolderLayout.encode(m)); folderVersion++ }

    fun isBookmarked(loc: Loc) = bookmarks.any { it.loc == loc }
    fun toggleBookmark(loc: Loc, label: String) {
        bookmarks = if (isBookmarked(loc)) bookmarks.filter { it.loc != loc } else bookmarks + Bookmark(loc, label)
        write("bookmarks", bookmarks)
    }

    private fun write(key: String, l: List<Bookmark>) = lib.setPref(key, JSONArray().apply {
        l.forEach { b -> put(JSONObject().put("root", b.loc.root).put("path", b.loc.path).put("label", b.label).put("dir", b.isDir)) } }.toString())

    private fun readBookmarks(key: String): List<Bookmark> = runCatching {
        val a = JSONArray(lib.pref(key) ?: "[]")
        (0 until a.length()).map { i -> a.getJSONObject(i).let { Bookmark(Loc(it.getString("root"), it.getString("path")), it.optString("label"), it.optBoolean("dir", true)) } }
    }.getOrDefault(emptyList())
}

// ── thumbnails ──────────────────────────────────────────────────────────────

/** Decoded pictures, newest kept; a few decodes at a time so scrolling stays smooth. */
private object Thumbs {
    private val cache = object : LinkedHashMap<String, ImageBitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?) = size > 240
    }
    private val none = HashSet<String>()
    val gate = Semaphore(3)
    @Synchronized fun get(k: String) = cache[k]
    @Synchronized fun put(k: String, b: ImageBitmap?) { if (b == null) none += k else cache[k] = b }
    @Synchronized fun known(k: String) = cache.containsKey(k) || k in none
}

internal fun hasThumb(i: Item) = !i.isDir && FileKinds.of(i.name, i.mime).let { it == FileKind.IMAGE || it == FileKind.VIDEO || it == FileKind.PDF || it == FileKind.AUDIO }

/** The item's picture when it has one, else its kind's icon — the same footprint either way. */
@Composable
internal fun ItemThumb(lib: FilesHost, i: Item, size: Dp, selected: Boolean = false, iconSize: Dp = 24.dp) {
    if (selected) {
        Box(Modifier.size(size), contentAlignment = Alignment.Center) {
            Box(Modifier.size(minOf(size, 32.dp)).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Check, "Selected", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
            }
        }
        return
    }
    val px = with(LocalDensity.current) { size.roundToPx() }.coerceAtLeast(48)
    val key = "${i.loc.root}|${i.loc.path}|${i.modified}|$px"
    val pic by produceState(Thumbs.get(key), key) {
        if (value == null && hasThumb(i) && !Thumbs.known(key) && !Virtual.isVirtual(i.loc)) {
            value = withContext(Dispatchers.IO) { Thumbs.gate.withPermit { runCatching { lib.thumbnail(i, px) }.getOrNull() } }
                .also { Thumbs.put(key, it) }
        }
    }
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        val p = pic
        if (p != null) Image(p, null, contentScale = ContentScale.Crop, modifier = Modifier.size(size).clip(RoundedCornerShape(if (size > 48.dp) 12.dp else 6.dp)))
        else Icon(itemIcon(i), null, modifier = Modifier.size(iconSize),
            tint = if (i.isDir) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

internal fun rootIcon(k: RootKind): ImageVector = when (k) {
    RootKind.STORAGE -> Icons.Outlined.Storage; RootKind.CARD -> Icons.Outlined.SdStorage; RootKind.HOME -> Icons.Outlined.Home
    RootKind.COMPUTER -> Icons.Outlined.Computer; RootKind.DRIVE -> Icons.Outlined.Usb; RootKind.LINKED -> Icons.Outlined.Folder
    RootKind.DESKTOP -> Icons.Outlined.DesktopWindows; RootKind.DOCUMENTS -> Icons.Outlined.Description
    RootKind.DOWNLOADS -> Icons.Outlined.Download; RootKind.PICTURES -> Icons.Outlined.Image; RootKind.CAMERA -> Icons.Outlined.CameraAlt
    RootKind.MUSIC -> Icons.Outlined.LibraryMusic; RootKind.VIDEOS -> Icons.Outlined.Movie
    RootKind.NETWORK -> Icons.Outlined.Dns; RootKind.APPS -> Icons.Outlined.Android
}

// ── the sidebar (wide windows) ──────────────────────────────────────────────

/** Where the sidebar can take you; [here] is the folder being browsed, for the highlight. */
@Composable
internal fun Sidebar(lib: FilesHost, prefs: UiPrefs, here: Loc?, atHome: Boolean, onHome: () -> Unit, onRecent: () -> Unit,
                     onBrowse: (Loc) -> Unit, onTrash: () -> Unit, onStarred: () -> Unit = {}, onRoot: (BrowseRoot) -> Unit = { onBrowse(it.loc) },
                     /** eumeter's record (RecordScreen), when its folder is connected. */
                     onRecord: (() -> Unit)? = null, inRecord: Boolean = false) {
    Column(Modifier.width(232.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surface)
        .verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
        SideRow(Icons.Outlined.Home, "eufiles", atHome, bold = true, onClick = onHome)
        SideRow(Icons.Outlined.Schedule, "Recent", false, onClick = onRecent)
        if (prefs.starred.isNotEmpty()) SideRow(Icons.Outlined.Star, "Starred", false, onClick = onStarred)
        if (onRecord != null && lib.recordAccess != null) SideRow(Icons.Outlined.Inventory2, "eumeter", inRecord, onClick = onRecord)
        val places = lib.quickPlaces + lib.browseRoots
        if (places.isNotEmpty()) SideHead("Places")
        places.forEach { r ->
            SideRow(rootIcon(r.kind), r.label, r.loc == here, dim = !r.mounted,
                eject = if (r.ejectable) ({ lib.unmount(r) }) else null) { onRoot(r) }
        }
        if (lib.categories.isNotEmpty()) SideHead("By kind")
        lib.categories.forEach { r -> SideRow(rootIcon(r.kind), r.label, r.loc == here) { onBrowse(r.loc) } }
        val tracked = lib.folders.mapNotNull { f -> lib.locOfTracked(f.uid)?.let { f.name to it } }
            .filter { (_, l) -> places.none { it.loc == l } }
        if (prefs.bookmarks.isNotEmpty() || tracked.isNotEmpty()) SideHead("Bookmarks")
        prefs.bookmarks.forEach { b -> SideRow(Icons.Outlined.Bookmark, b.label, b.loc == here) { onBrowse(b.loc) } }
        tracked.forEach { (name, l) -> SideRow(Icons.Outlined.Folder, name, l == here) { onBrowse(l) } }
        if (lib.trash != null) { Spacer(Modifier.height(8.dp)); SideRow(Icons.Outlined.Delete, "Trash", false, onClick = onTrash) }
    }
}

@Composable
private fun SideHead(t: String) = Text(t, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp))

@Composable
private fun SideRow(icon: ImageVector, label: String, on: Boolean, bold: Boolean = false, dim: Boolean = false,
                    eject: (() -> Unit)? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(10.dp))
        .background(if (on) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
        .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, modifier = Modifier.size(20.dp), tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontWeight = if (bold) FontWeight.SemiBold else null, modifier = Modifier.weight(1f),
            color = if (dim) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified)
        if (eject != null) Icon(Icons.Outlined.Eject, "Eject", tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(28.dp).clip(RoundedCornerShape(50)).clickable(onClick = eject).padding(5.dp))
    }
}

// ── home: the usual places as tiles, the recent strip ───────────────────────

/** The standard folders as a tidy grid of tiles (Files by Google's "Downloads, Images, …"). */
@Composable
internal fun PlaceTiles(places: List<BrowseRoot>, onBrowse: (Loc) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        places.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { r ->
                    Column(Modifier.weight(1f).padding(4.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable { onBrowse(r.loc) }.padding(vertical = 12.dp, horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(rootIcon(r.kind), null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(6.dp))
                        Text(r.label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** The last few files touched, as a strip of pictures; "See all" opens the list. */
@Composable
internal fun RecentStrip(lib: FilesHost, items: List<Item>, onOpen: (Item) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScrollable().padding(horizontal = 16.dp, vertical = 4.dp)) {
        items.forEach { i ->
            Column(Modifier.width(96.dp).padding(4.dp).clip(RoundedCornerShape(12.dp)).clickable { onOpen(i) }.padding(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(80.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                    ItemThumb(lib, i, 80.dp, iconSize = 32.dp)
                }
                Spacer(Modifier.height(4.dp))
                Text(i.name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun Modifier.horizontalScrollable(): Modifier = this.then(Modifier.horizontalScroll(rememberScrollState()))
