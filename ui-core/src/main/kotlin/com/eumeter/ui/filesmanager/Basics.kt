package com.eumeter.ui.filesmanager

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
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
data class Bookmark(val loc: Loc, val label: String, val isDir: Boolean = true,
                    /** The desktop's own ([FilesHost.systemBookmarks], [FilesHost.systemStarred]), kept there and never in eufiles' settings. */
                    val system: Boolean = false)

/**
 * One step that can be taken back (Ctrl+Z, or the Undo on the bar) and, once taken back, done again
 * ([redo]: Ctrl+Shift+Z; [UndoStack]). [reRegisters]: the redo runs the operation again, which registers
 * its own fresh step when it has finished.
 */
class Undo(val label: String, val at: Long = System.currentTimeMillis(), val redo: (() -> Unit)? = null,
           val reRegisters: Boolean = false, val run: () -> Unit)

/** The small choices eufiles remembers on this device, as Compose state, written through to the host. */
internal class UiPrefs(private val lib: FilesHost) {
    var sort by mutableStateOf(lib.pref("browse.sort") ?: "NAME"); private set
    var descending by mutableStateOf(lib.pref("browse.desc") == "1"); private set
    var showHidden by mutableStateOf(lib.pref("browse.hidden") == "1"); private set
    var grid by mutableStateOf(lib.pref("browse.view") == "grid"); private set
    private var ownBookmarks by mutableStateOf(readBookmarks("bookmarks"))
    /** eufiles' own, then the desktop's own (GNOME's), each place once. */
    val bookmarks: List<Bookmark> get() = joined(ownBookmarks, lib.systemBookmarks)
    private var ownStarred by mutableStateOf(readBookmarks("starred"))
    /** What is starred in GNOME's Files and was unstarred here (ids): GNOME keeps its star, eufiles stops showing it. */
    private var starsOff by mutableStateOf(readIds("stars.off").orEmpty().toSet())
    val starred: List<Bookmark> get() = joined(ownStarred, lib.systemStarred.filter { keyOf(it.loc) !in starsOff })
    private fun joined(own: List<Bookmark>, system: List<Bookmark>) =
        if (system.isEmpty()) own else own.mapTo(HashSet()) { it.loc }.let { there -> own + system.filter { it.loc !in there } }

    // ── ONE CLICK OR TWO (Jim, 2026-11-24), files and folders apart; a computer's. One click is the default. ──
    var twoForFiles by mutableStateOf(lib.pref("click.files") == "2"); private set
    var twoForFolders by mutableStateOf(lib.pref("click.folders") == "2"); private set
    fun chooseTwoForFiles(on: Boolean) { twoForFiles = on; lib.setPref("click.files", if (on) "2" else null) }
    /** Last time's tabs are opened again at the start (a computer's; off unless chosen: FilesHost.reopensTabs reads the same key). */
    var reopenTabs by mutableStateOf(lib.pref("tabs.reopen") == "1"); private set
    fun chooseReopenTabs(on: Boolean) { reopenTabs = on; lib.setPref("tabs.reopen", if (on) "1" else null) }
    fun chooseTwoForFolders(on: Boolean) { twoForFolders = on; lib.setPref("click.folders", if (on) "2" else null) }
    /** The window's clicks ([ClickRules]), shared by its screens: a double click's second half may land on the next one. */
    val clicks = ClickRules()
    /** What can be undone and redone, newest last; kept for this run of eufiles only ([UndoStack]). */
    val history = UndoStack(30)
    val undos get() = history.undos
    /**
     * A step done: [undo] takes it back; [redo] does it again once undone ([reRegisters]: the redo is the operation
     * run again, which calls this anew with [fromRedo] when it has finished, so what was undone before it is kept).
     */
    fun did(label: String, redo: (() -> Unit)? = null, reRegisters: Boolean = false, fromRedo: Boolean = false, undo: () -> Unit) {
        history.did(Undo(label, redo = redo, reRegisters = reRegisters, run = undo), fromRedo)
        if (!fromRedo) undone = null
    }
    /** The step just undone, while it can be done again (the chip offers Redo for it). */
    var undone by mutableStateOf<Undo?>(null); private set
    fun undoLast(): Boolean {
        val u = history.undo() ?: return false
        undone = u.takeIf { it.redo != null }
        if (undone == null) lib.lastNote = "Undone: " + u.label.replaceFirstChar { it.lowercase() }
        return true
    }
    fun redoLast(): Boolean {
        val r = history.redo() ?: return false
        undone = null
        lib.lastNote = "Done again: " + r.label.replaceFirstChar { it.lowercase() }
        return true
    }

    // ── ZOOM, one for the list and one for the grid (GNOME keeps one per view; [Zoom]) ──
    fun zoom(grid: Boolean): Int { folderVersion; return Zoom.decode(lib.pref(if (grid) "zoom.grid" else "zoom.list"), grid) }
    fun chooseZoom(grid: Boolean, level: Int) { lib.setPref(if (grid) "zoom.grid" else "zoom.list", Zoom.encode(level, grid)); folderVersion++ }

    // ── THE LIST'S COLUMNS: their widths, kept on this device ([ListColumns]) ──
    var columnWidths by mutableStateOf(ListColumns.decode(lib.pref("list.columns"))); private set
    fun chooseColumnWidths(w: Map<ListColumns.Col, Int>) { columnWidths = w; lib.setPref("list.columns", ListColumns.encode(w)) }

    fun isStarred(loc: Loc) = starred.any { it.loc == loc }
    fun toggleStar(i: Item) {
        val on = isStarred(i.loc)
        val k = keyOf(i.loc)
        val system = lib.systemStarred.any { it.loc == i.loc }
        if (system) { starsOff = if (on) starsOff + k else starsOff - k; lib.setPref("stars.off", JSONArray(starsOff.toList()).toString().takeIf { starsOff.isNotEmpty() }) }
        val own = if (on) ownStarred.filter { it.loc != i.loc } else if (system) ownStarred else ownStarred + Bookmark(i.loc, i.name, i.isDir)
        if (own != ownStarred) { ownStarred = own; write("starred", own) }
    }

    /** The order of eumeter's places ("HOME:asc" — FileSort.currentFor); null = home's order. */
    var recordSort by mutableStateOf(lib.pref("record.sort")); private set
    fun sortRecord(encoded: String) { recordSort = encoded; lib.setPref("record.sort", encoded) }
    /** The order of a gathered list (Gathered), each its own; null = the one it starts in. */
    fun placeSort(loc: Loc): String? { folderVersion; return lib.pref("sort:" + keyOf(loc)) }
    fun sortPlace(loc: Loc, encoded: String) { lib.setPref("sort:" + keyOf(loc), encoded); folderVersion++ }
    /** The record navigator as a grid (true) or a list; null = eufiles' usual view ([grid]). */
    var recordGrid by mutableStateOf(when (lib.pref("record.view")) { "grid" -> true; "list" -> false; else -> null }); private set
    fun chooseRecordGrid(on: Boolean) { recordGrid = on; lib.setPref("record.view", if (on) "grid" else "list") }

    fun sortBy(key: String, desc: Boolean) { sort = key; descending = desc; lib.setPref("browse.sort", key); lib.setPref("browse.desc", if (desc) "1" else "0") }
    fun chooseHidden(on: Boolean) { showHidden = on; lib.setPref("browse.hidden", if (on) "1" else "0") }
    fun chooseGrid(on: Boolean) { grid = on; lib.setPref("browse.view", if (on) "grid" else "list") }

    // ── PER FOLDER (2026-11-18): list or grid, and the grid's arrangement. Stored only for a
    // folder someone changed; every other folder follows [grid] and flows in the sort order.
    private fun keyOf(loc: Loc) = loc.root + "|" + loc.path
    private fun readIds(key: String): List<String>? = lib.pref(key)?.let { runCatching { JSONArray(it).let { a -> (0 until a.length()).map { i -> a.getString(i) } } }.getOrNull() }
    /** Bumped on every per-folder write, so screens reading these follow. */
    var folderVersion by mutableStateOf(0); private set
    fun gridFor(loc: Loc): Boolean { folderVersion; return when (lib.pref("view:" + keyOf(loc))) { "grid" -> true; "list" -> false; else -> usualGrid(loc) } }
    /** A gathered list (Recent, Starred, the trash) starts as the list, with its columns, whatever a folder's usual view is. */
    private fun usualGrid(loc: Loc) = grid && !Gathered.isOne(loc)
    fun chooseGridFor(loc: Loc, on: Boolean) {
        lib.setPref("view:" + keyOf(loc), if (on == usualGrid(loc)) null else if (on) "grid" else "list"); folderVersion++
    }
    fun arrangementOf(loc: Loc): Map<String, FolderLayout.Cell> { folderVersion; return FolderLayout.decode(lib.pref("arr:" + keyOf(loc))) }
    /** Storing an arrangement shows it: a change made while arranging is always to the Custom order. */
    fun arrange(loc: Loc, m: Map<String, FolderLayout.Cell>) {
        val text = FolderLayout.encode(m)
        lib.setPref("arr:" + keyOf(loc), text); if (text != null) lib.setPref("order:" + keyOf(loc), null); folderVersion++
    }
    /**
     * CUSTOM OR SORTED (FileSort, SortBy.CUSTOM): is this folder's own arrangement the order shown? True for an
     * arranged folder until a sort is chosen there; the arrangement stays stored either way ("order:" = "sorted"
     * only says it isn't the one shown), so choosing Custom again brings it back exactly.
     */
    fun customShown(loc: Loc): Boolean { folderVersion; return lib.pref("arr:" + keyOf(loc)) != null && lib.pref("order:" + keyOf(loc)) != "sorted" }
    fun showCustom(loc: Loc, on: Boolean) {
        if (lib.pref("arr:" + keyOf(loc)) == null || on == customShown(loc)) return
        lib.setPref("order:" + keyOf(loc), if (on) null else "sorted"); folderVersion++
    }

    // ── HOME, ARRANGED (HomeLayout, HomeGrid.kt; 2026-11-23): nothing is kept while home is the suggested one,
    // so the suggestion can still be bettered for whoever never arranged. Kept on this device, as one value.

    /** What is kept of home: the cells, the parts the person took off, and the shortcuts (a folder or file each). */
    class HomeKept(val cells: Map<String, FolderLayout.Cell>, val off: Set<String>, val pins: List<Bookmark>)
    var homeKept by mutableStateOf(readHome()); private set
    /** The parts of home this device has: "By kind" where the host has kinds (the phone), eumeter's record once its folder is connected. */
    fun homeParts(): List<HomeLayout.Part> = HomeLayout.Part.entries.filter { when (it) {
        HomeLayout.Part.KINDS -> lib.categories.isNotEmpty()
        HomeLayout.Part.RECORD -> lib.recordAccess != null
        else -> true
    } }
    /** Home's tiles and where each stands. */
    val homeCells: Map<String, FolderLayout.Cell> get() = HomeLayout.cells(homeKept?.cells, homeKept?.off.orEmpty(), homeParts())
    val homePins: List<Bookmark> get() = homeKept?.pins.orEmpty()
    fun isOnHome(loc: Loc) = homePins.any { it.loc == loc }
    /** Home arranged as [cells] (an arranging step): shortcuts no longer on it are forgotten, parts no longer on it are remembered as taken off. */
    fun keepHome(cells: Map<String, FolderLayout.Cell>, pins: List<Bookmark> = homePins) {
        val parts = homeParts()
        val kept = pins.filter { HomeLayout.pinKey(it.loc) in cells }.distinctBy { it.loc }
        // parts this device hasn't just now (eumeter's folder unplugged) keep whatever was said of them
        val off = parts.map { it.key }.filter { it !in cells }.toSet() + homeKept?.off.orEmpty().filter { k -> parts.none { it.key == k } }
        restoreHome(if (kept.isEmpty() && cells == HomeLayout.suggested(parts)) null else HomeKept(cells, off, kept))
    }
    /** Home as it was kept at some moment (an undo), or null: the suggested arrangement. */
    fun restoreHome(kept: HomeKept?) {
        homeKept = kept
        lib.setPref("home", kept?.let { k -> JSONObject().put("arr", FolderLayout.encode(k.cells) ?: "-").put("off", JSONArray(k.off.toList()))
            .put("pins", bookmarksJson(k.pins)).toString() })
    }
    /** A tile for [loc] on home, or — when it has one — that tile taken off again. True when it is on home afterwards. */
    fun toggleHomePin(loc: Loc, label: String, isDir: Boolean): Boolean {
        val parts = homeParts(); val key = HomeLayout.pinKey(loc)
        return if (isOnHome(loc)) { keepHome(HomeLayout.removed(homeCells, parts, key)); false }
        else { keepHome(HomeLayout.added(homeCells, parts, key), homePins + Bookmark(loc, label, isDir)); true }
    }
    private fun readHome(): HomeKept? = runCatching {
        val o = JSONObject(lib.pref("home") ?: return@runCatching null)
        val off = o.optJSONArray("off")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty().toSet()
        HomeKept(o.optString("arr").let { if (it == "-") emptyMap() else FolderLayout.decode(it) }, off, bookmarksOf(o.optJSONArray("pins") ?: JSONArray()))
    }.getOrNull()

    /** The side list's order as the person left it (row ids, [SideOrder]); null = the suggested order. */
    var sideOrder by mutableStateOf(readIds("side.order")); private set
    // ── LEFT OUT OF RECENT, here only ([RecentHidden]): the system's list and the files stay as they are ──
    var recentHidden by mutableStateOf(RecentHidden.decode(lib.pref("recent.hidden"))); private set
    private fun keepRecentHidden(l: List<String>) { recentHidden = l; lib.setPref("recent.hidden", RecentHidden.encode(l)) }
    /** [i] no longer shows in Recent; Undo (and Ctrl+Z) shows it again. */
    fun hideFromRecent(i: Item) {
        keepRecentHidden(RecentHidden.hide(recentHidden, i))
        did("Removed “${i.name}” from Recent (the file stays where it is)", redo = { keepRecentHidden(RecentHidden.hide(recentHidden, i)) }) { keepRecentHidden(RecentHidden.show(recentHidden, i)) }
    }
    fun orderSide(ids: List<String>?) { sideOrder = ids; lib.setPref("side.order", ids?.let { JSONArray(it).toString() }) }

    fun isBookmarked(loc: Loc) = bookmarks.any { it.loc == loc }
    fun toggleBookmark(loc: Loc, label: String) =
        restoreBookmarks(if (isBookmarked(loc)) bookmarks.filter { it.loc != loc } else bookmarks + Bookmark(loc, label))
    /** A bookmark's own name (GNOME's "Rename…" on a sidebar row); the folder keeps its name. */
    fun renameBookmark(loc: Loc, label: String) = restoreBookmarks(bookmarks.map { if (it.loc == loc) it.copy(label = label) else it })
    /** Bookmarks exactly as [l] (an undo): each kept where it is kept, eufiles' own here and the desktop's own there. */
    fun restoreBookmarks(l: List<Bookmark>) {
        val (theirs, own) = l.partition { it.system }
        // one that is in both lists goes from both
        val shadowed = lib.systemBookmarks.filter { s -> s.loc in l.map { it.loc } && theirs.none { it.loc == s.loc } }
        // an undo may put one back: then the order is the one it had
        val system = if (theirs.any { t -> lib.systemBookmarks.none { it.loc == t.loc } }) theirs + shadowed
            else lib.systemBookmarks.mapNotNull { s -> theirs.firstOrNull { it.loc == s.loc } ?: s.takeIf { it in shadowed } }
        if (own != ownBookmarks) { ownBookmarks = own; write("bookmarks", own) }
        if (system != lib.systemBookmarks) lib.editSystemBookmarks(system)
    }

    private fun bookmarksJson(l: List<Bookmark>) = JSONArray().apply {
        l.forEach { b -> put(JSONObject().put("root", b.loc.root).put("path", b.loc.path).put("label", b.label).put("dir", b.isDir)) } }
    private fun bookmarksOf(a: JSONArray): List<Bookmark> =
        (0 until a.length()).map { i -> a.getJSONObject(i).let { Bookmark(Loc(it.getString("root"), it.getString("path")), it.optString("label"), it.optBoolean("dir", true)) } }

    private fun write(key: String, l: List<Bookmark>) = lib.setPref(key, bookmarksJson(l).toString())

    private fun readBookmarks(key: String): List<Bookmark> = runCatching { bookmarksOf(JSONArray(lib.pref(key) ?: "[]")) }.getOrDefault(emptyList())
}

// ── thumbnails ──────────────────────────────────────────────────────────────

/**
 * Decoded pictures, the last seen kept; a few decodes at a time so scrolling stays smooth.
 * KEPT BY WHAT THEY WEIGH, NOT HOW MANY (Jim, 2026-11-30: "idle uses too much memory"): 240 pictures of any size
 * could hold 60 MB or more of the program's memory after a big folder of photos had been looked at, for as long as
 * it ran. Now at most [BUDGET] bytes (a few screens of tiles at any zoom); the ones on screen are always the newest,
 * so nothing in view is dropped, and one scrolled back to is read again from the system's thumbnail cache.
 */
private object Thumbs {
    private const val BUDGET = 24L shl 20
    private var bytes = 0L
    private val cache = LinkedHashMap<String, ImageBitmap>(64, 0.75f, true)
    private val none = HashSet<String>()
    val gate = Semaphore(3)
    private fun weight(b: ImageBitmap) = b.width.toLong() * b.height * 4
    @Synchronized fun get(k: String) = cache[k]
    @Synchronized fun put(k: String, b: ImageBitmap?) {
        if (b == null) { if (none.size > 4096) none.clear(); none += k; return }
        cache.put(k, b)?.let { bytes -= weight(it) }
        bytes += weight(b)
        val it = cache.entries.iterator()
        while (bytes > BUDGET && cache.size > 1 && it.hasNext()) { val e = it.next(); if (e.key == k) continue; bytes -= weight(e.value); it.remove() }
    }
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
    // A ROW REUSED FOR ANOTHER FILE (a re-sort) starts from THAT file's picture: produceState keeps its old value when the key
    // changes, so without this line the previous file's picture stayed on the renamed row (testers, 2026-11-27)
    val pic by produceState(Thumbs.get(key), key) {
        value = Thumbs.get(key)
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

/** One row of the side list: [id] is what its place in the person's order is kept by ([SideOrder]). */
internal class SideEntry(val id: String, val icon: ImageVector, val label: String, val on: Boolean, val bold: Boolean = false,
                         val dim: Boolean = false,
                         /** The heading it stands under while the list is in the suggested order ("" = a gap above it). */
                         val head: String? = null,
                         /** The folder it leads to, when it is one: a middle click opens it in a new tab. */
                         val loc: Loc? = null, val bookmark: Bookmark? = null, val eject: (() -> Unit)? = null,
                         /** A starred folder's row: takes the star off. */
                         val unstar: (() -> Unit)? = null, val go: () -> Unit)

/**
 * Where the sidebar can take you; [here] is the folder being browsed, for the highlight.
 *
 * THE ORDER IS THE PERSON'S (Jim, 2026-11-23): it starts as the suggested
 * one — Home at the top, as GNOME's Files has it (it stood third from the
 * bottom) — and a hold or a right click on a row offers "Arrange this list":
 * the family's drag list (eu-look EuDragColumn), kept on this device
 * ([UiPrefs.sideOrder]), with the way back to the suggested order.
 */
@Composable
internal fun Sidebar(lib: FilesHost, prefs: UiPrefs, here: Loc?, atHome: Boolean, onHome: () -> Unit, onRecent: () -> Unit,
                     onBrowse: (Loc) -> Unit, onTrash: () -> Unit, onStarred: () -> Unit = {}, onRoot: (BrowseRoot) -> Unit = { onBrowse(it.loc) },
                     /** eumeter's record (RecordScreen), when its folder is connected. */
                     onRecord: (() -> Unit)? = null, inRecord: Boolean = false,
                     /** Which of eufiles' own screens is in view ("recent", "starred", "trash"), for the highlight. */
                     at: String? = null,
                     /** A middle click, or the row's menu: the place in a new tab (where there are tabs). */
                     onNewTab: ((Loc) -> Unit)? = null,
                     /**
                      * DRAG AND DROP (desktop, GNOME's Files): things dropped on a place go into it; a folder dropped on the
                      * list anywhere else becomes a bookmark. Null where nothing can be dropped.
                      */
                     onDropInto: ((Dropped, Loc) -> Boolean)? = null) {
    fun idOf(l: Loc) = l.root + "|" + l.path
    val roots = lib.browseRoots
    val quick = lib.quickPlaces
    val entries = buildList {
        fun root(r: BrowseRoot, head: String?) = SideEntry("p:" + idOf(r.loc), rootIcon(r.kind), r.label, r.loc == here, dim = !r.mounted, head = head,
            loc = r.loc.takeIf { r.mounted }, eject = if (r.ejectable) ({ lib.unmount(r) }) else null) { onRoot(r) }
        add(SideEntry("app", Icons.Outlined.Apps, "eufiles", atHome, bold = true, go = onHome))
        // HOME FIRST, where every file manager keeps it
        roots.filter { it.kind == RootKind.HOME }.forEach { add(root(it, null)) }
        add(SideEntry("recent", Icons.Outlined.Schedule, "Recent", at == "recent", go = onRecent))
        // STARRED IS ALWAYS HERE (GNOME's Files): it used to show only once something was starred, so nobody found it
        add(SideEntry("starred", Icons.Outlined.Star, "Starred", at == "starred", go = onStarred))
        if (onRecord != null && lib.recordAccess != null) add(SideEntry("record", Icons.Outlined.Inventory2, "eumeter", inRecord, go = onRecord))
        // THE PERSON'S OWN BOOKMARKS COME BEFORE THE USUAL PLACES (Jim, 2026-11-27: "custom bookmarks are higher priority")
        val places = quick + roots.filter { it.kind != RootKind.HOME }
        val starredHere = prefs.starred.mapTo(HashSet()) { it.loc }
        prefs.bookmarks.filter { b -> b.loc !in starredHere && quick.none { it.loc == b.loc } }.forEach { b -> add(SideEntry("b:" + idOf(b.loc), Icons.Outlined.Bookmark, b.label, b.loc == here, head = "Bookmarks", loc = b.loc, bookmark = b) { onBrowse(b.loc) }) }
        lib.folders.mapNotNull { f -> lib.locOfTracked(f.uid)?.let { f.name to it } }
            .filter { (_, l) -> (quick + roots).none { it.loc == l } }
            .forEach { (name, l) -> add(SideEntry("t:" + idOf(l), Icons.Outlined.Folder, name, l == here, head = "Bookmarks", loc = l) { onBrowse(l) }) }
        places.forEach { add(root(it, "Places")) }
        // STARRED FOLDERS STAND BESIDE THE USUAL PLACES (Jim, 2026-11-24), a click away; "Starred" lists the starred files too
        prefs.starred.filter { s -> s.isDir && places.none { it.loc == s.loc } && roots.none { it.loc == s.loc } }.forEach { s ->
            add(SideEntry("s:" + idOf(s.loc), Icons.Outlined.Star, s.label, s.loc == here, head = "Places", loc = s.loc,
                unstar = { prefs.toggleStar(Item(s.loc, s.label, true)) }) { onBrowse(s.loc) }) }
        lib.categories.forEach { r -> add(SideEntry("p:" + idOf(r.loc), rootIcon(r.kind), r.label, r.loc == here, head = "By kind", loc = r.loc) { onBrowse(r.loc) }) }
        if (lib.trash != null) add(SideEntry("trash", Icons.Outlined.Delete, "Trash", at == "trash", head = "", go = onTrash))
    }.distinctBy { it.id }
    val stored = prefs.sideOrder
    val byId = entries.associateBy { it.id }
    val ordered = SideOrder.shown(entries.map { it.id }, stored).mapNotNull { byId[it] }
    var arranging by androidx.compose.runtime.remember { mutableStateOf(false) }
    // a right click on the list's empty space: its own menu, where the pointer is
    var emptyMenu by androidx.compose.runtime.remember { mutableStateOf<androidx.compose.ui.geometry.Offset?>(null) }
    // a bookmark being renamed (its row's menu › Rename…)
    var renaming by androidx.compose.runtime.remember { mutableStateOf<Bookmark?>(null) }
    // the row a drag is over ("" = the list itself: a folder dropped there is bookmarked)
    var over by androidx.compose.runtime.remember { mutableStateOf<String?>(null) }
    /** Folders dropped on the list (not on a place): each becomes a bookmark, with one Undo. */
    fun bookmarkDropped(d: Dropped): Boolean {
        over = null
        val dirs = d.items.filter { it.isDir && !prefs.isBookmarked(it.loc) }
        if (dirs.isEmpty()) { lib.lastNote = if (d.items.any { it.isDir }) "Already bookmarked" else "Only folders can be bookmarked"; return false }
        val before = prefs.bookmarks
        dirs.forEach { prefs.toggleBookmark(it.loc, it.name) }
        val after = prefs.bookmarks
        prefs.did(if (dirs.size == 1) "Bookmarked “${dirs[0].name}”" else "Bookmarked ${dirs.size} folders", redo = { prefs.restoreBookmarks(after) }) { prefs.restoreBookmarks(before) }
        return true
    }
    val listDrop = if (onDropInto == null || arranging) Modifier else lib.dropTarget(Loc("eufiles:", "bookmarks"),
        onHover = { on -> over = if (on) "" else if (over == "") null else over }) { d -> bookmarkDropped(d) }
    emptyMenu?.let { p ->
        Box(Modifier.offset { androidx.compose.ui.unit.IntOffset(p.x.toInt(), p.y.toInt()) }) {
            androidx.compose.material3.DropdownMenu(expanded = true, onDismissRequest = { emptyMenu = null }) {
                if (here != null) com.eumeter.look.EuMenuItem(text = { Text(if (prefs.isBookmarked(here)) "Remove this folder's bookmark" else "Bookmark this folder") },
                    onClick = { emptyMenu = null; prefs.toggleBookmark(here, if (Virtual.isVirtual(here)) Virtual.label(lib, here) else lib.label(here)) })
                com.eumeter.look.EuMenuItem(text = { Text("Arrange this list") }, onClick = { emptyMenu = null; arranging = true })
            }
        }
    }
    Column(Modifier.width(232.dp).fillMaxHeight().background(if (over == "") MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.4f) else MaterialTheme.colorScheme.surface)
        .then(listDrop)
        .onRightClick { emptyMenu = it }
        .verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
        if (arranging) {
            Box(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) { com.eumeter.ui.grid.EditDoneButton(onDone = { arranging = false }) }
            com.eumeter.look.EuDragColumn(ordered, onMove = { from, to -> prefs.orderSide(SideOrder.moved(ordered.map { it.id }, from, to, stored)) }) { e ->
                SideRow(e, onClick = {}, grip = { Handle() })
            }
            Spacer(Modifier.height(8.dp))
            if (stored != null) androidx.compose.material3.TextButton(onClick = { prefs.orderSide(null) }, modifier = Modifier.padding(horizontal = 8.dp)) {
                com.eumeter.look.EuLabel("Back to the suggested order", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            var head: String? = null
            ordered.forEach { e ->
                // the headings belong to the suggested order; a list the person ordered is simply theirs
                if (stored == null && e.head != head) { head = e.head; when { e.head == "" -> SideHead("Trash"); e.head != null -> SideHead(e.head) } }
                val target = e.loc
                SideRow(e, onClick = e.go, onNewTab = if (e.loc != null && onNewTab != null) ({ onNewTab(e.loc) }) else null,
                    onArrange = { arranging = true },
                    onUnpin = e.bookmark?.let { b -> { prefs.toggleBookmark(b.loc, b.label) } },
                    onRename = e.bookmark?.let { b -> { renaming = b } },
                    lit = over == e.id,
                    drop = if (onDropInto == null || target == null) Modifier else lib.dropTarget(target,
                        onHover = { on -> over = if (on) e.id else if (over == e.id) null else over }) { d -> over = null; onDropInto(d, target) })
            }
        }
    }
    renaming?.let { b ->
        RenameBookmark(b) { name ->
            renaming = null
            if (name != null) {
                val before = prefs.bookmarks
                prefs.renameBookmark(b.loc, name)
                val after = prefs.bookmarks
                prefs.did("Renamed the bookmark to “$name”", redo = { prefs.restoreBookmarks(after) }) { prefs.restoreBookmarks(before) }
            }
        }
    }
}

@Composable
private fun RenameBookmark(b: Bookmark, onDone: (String?) -> Unit) {
    var name by androidx.compose.runtime.remember(b) { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(b.label, androidx.compose.ui.text.TextRange(0, b.label.length))) }
    val f = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { f.requestFocus() } }
    val ok = name.text.isNotBlank() && name.text.trim() != b.label
    androidx.compose.material3.AlertDialog(onDismissRequest = { onDone(null) }, title = { Text("Rename bookmark") },
        text = { com.eumeter.look.EuOutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true,
            supportingText = { Text("The folder keeps its own name.") },
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { if (ok) onDone(name.text.trim()) }),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
            modifier = Modifier.focusRequester(f)) },
        confirmButton = { androidx.compose.material3.TextButton(enabled = ok, onClick = { onDone(name.text.trim()) }) { com.eumeter.look.EuLabel("Rename") } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { onDone(null) }) { com.eumeter.look.EuLabel("Cancel") } })
}

@Composable
// A GROUP IS PARTED BY A THIN LINE, NOT A LABEL (Jim, 2026-11-27, as GNOME's Files: the headings cost height); [t] names it
// for screen readers only
private fun SideHead(t: String) = androidx.compose.material3.HorizontalDivider(
    thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 6.dp)
        .semantics { contentDescription = t })

/**
 * A row of the side list. A tap goes there; a middle click opens it in a new
 * tab; a hold or a right click opens its few acts ([onNewTab], [onUnpin] for
 * a bookmark, [onArrange] the list). [grip]: the row while the list is being
 * arranged (the drag list's handle; taps do nothing).
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun SideRow(e: SideEntry, onClick: () -> Unit, onNewTab: (() -> Unit)? = null, onArrange: (() -> Unit)? = null,
                    onUnpin: (() -> Unit)? = null, grip: (@Composable () -> Unit)? = null,
                    /** A bookmark's own name. */
                    onRename: (() -> Unit)? = null,
                    /** Somewhere to drop things ([lit] while a drag is over it). */
                    drop: Modifier = Modifier, lit: Boolean = false) {
    var menu by androidx.compose.runtime.remember { mutableStateOf(false) }
    val newTab by androidx.compose.runtime.rememberUpdatedState(onNewTab)
    val canMenu = onArrange != null
    Box {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(10.dp))
        .background(if (lit) MaterialTheme.colorScheme.primaryContainer else if (e.on) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
        .then(drop)
        .then(if (grip != null) Modifier else Modifier
            .pointerInput(e.id, canMenu) {
                awaitPointerEventScope {
                    while (true) {
                        val ev = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                        if (ev.type != androidx.compose.ui.input.pointer.PointerEventType.Press) continue
                        if (ev.buttons.isTertiaryPressed && newTab != null) { ev.changes.forEach { it.consume() }; newTab?.invoke() }
                        else if (ev.buttons.isSecondaryPressed && canMenu) { ev.changes.forEach { it.consume() }; menu = true }
                    }
                }
            }
            .combinedClickable(onClick = onClick, onLongClick = if (canMenu) ({ menu = true }) else null))
        .padding(start = if (grip != null) 0.dp else 12.dp, end = 12.dp, top = if (grip != null) 0.dp else 8.dp, bottom = if (grip != null) 0.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        grip?.invoke()
        Icon(e.icon, null, modifier = Modifier.size(20.dp), tint = if (e.on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text(e.label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontWeight = if (e.bold) FontWeight.SemiBold else null, modifier = Modifier.weight(1f),
            color = if (e.dim) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified)
        if (e.eject != null && grip == null) Icon(Icons.Outlined.Eject, "Eject", tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(28.dp).clip(RoundedCornerShape(50)).clickable(onClick = e.eject).padding(5.dp))
    }
    androidx.compose.material3.DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
        @Composable fun entry(label: String, run: () -> Unit) = com.eumeter.look.EuMenuItem(text = { Text(label) }, onClick = { menu = false; run() })
        entry("Open", onClick)
        onNewTab?.let { entry("Open in new tab", it) }
        onRename?.let { entry("Rename…", it) }
        e.unstar?.let { entry("Unstar", it) }
        onUnpin?.let { entry("Remove bookmark", it) }
        onArrange?.let { entry("Arrange this list", it) }
    }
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
            // a recent file is dragged out from here as from its folder (attached to a message, put in a page…)
            Column(Modifier.width(96.dp).padding(4.dp).clip(RoundedCornerShape(12.dp)).then(lib.dragSource(copyOnly = false) { listOf(i) }).clickable { onOpen(i) }.padding(4.dp),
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
