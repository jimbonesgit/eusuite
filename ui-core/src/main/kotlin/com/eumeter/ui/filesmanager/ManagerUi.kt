package com.eumeter.ui.filesmanager

import com.eumeter.look.EuTopBar
import androidx.compose.material3.Button
import androidx.compose.foundation.layout.heightIn
import com.eumeter.look.EuLabel
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.absoluteOffset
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.Star
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.ui.focus.focusRequester
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.MeetingRoom
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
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
import com.eumeter.look.EuSwitch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import com.eumeter.ui.grid.arrangeOnHold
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
import com.eumeter.ui.files.counted
import com.eumeter.ui.files.humanSize
import kotlinx.coroutines.launch
import com.eumeter.look.EuShapes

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
    /**
     * A folder. [anchor]: where the jump that led here landed (the drawer's Pictures, a bookmark,
     * a link) — its crumbs start there ("Pictures › 2024"), the path above folded behind "…";
     * null = the whole path. Carried down into sub-folders.
     */
    data class Browse(val loc: Loc, val anchor: Loc? = null) : Screen
    data object Trash : Screen
    data class Archive(val item: Item) : Screen
    data object Duplicates : Screen
    data object Recent : Screen
    data object Starred : Screen
    /** eumeter's record, by eumeter's own model (RecordScreen, RecordNav places). */
    data class Record(val place: String) : Screen
}

/**
 * One pane's visit history ([NavStack]: every move is a step, Back undoes
 * the last one), and where each screen in it was scrolled to, so returning
 * to a folder finds it as it was left.
 */
private class Pane(start: List<Screen>) : NavStack<Screen>(start) {
    val id = nextPane++
    /** What the screen on top has to put away before Back goes to the history (NavStack.kt, ScreenBack). */
    val layer = BackLayer()
    private val memory = HashMap<Screen, IntArray>()
    /** Where [s] was scrolled to (list index, offset, grid index, offset); zeros for a screen entered afresh. */
    fun memoryOf(s: Screen): IntArray = memory.getOrPut(s) { IntArray(4) }
    override fun forget(s: Screen) { memory.remove(s) }
    /** Moves each time the screen on top reports where it is scrolled to (read by the kept tabs, so they are written again). */
    var moved by androidx.compose.runtime.mutableIntStateOf(0)
    /** Where the screen on top stands, as the kept tabs carry it ("@at:" list index, offset, grid scroll, grid page). */
    fun keptAt(): String? { moved; return memory[top]?.takeIf { m -> m.any { it != 0 } }?.joinToString(",", prefix = KEPT_AT) }
    fun home() = go(Screen.Home)
    /** A fresh pane at the same place (a new tab, the other half of a split). */
    fun twin() = Pane(if (top == Screen.Home) listOf(Screen.Home) else listOf(Screen.Home, top))
    companion object Jump {
        const val KEPT_AT = "@at:"
        var nextPane = 0
        /**
         * A jump to [loc] (the drawer, a bookmark, a link, Recent): the place's crumbs start there.
         * One of eufiles' own screens can be named the same way ([Places]: a launcher shortcut's "Recent").
         */
        fun jump(loc: Loc): Screen = when (loc) {
            Places.RECENT -> Screen.Recent; Places.STARRED -> Screen.Starred; Places.TRASH -> Screen.Trash
            else -> Screen.Browse(loc, loc)
        }
    }
}

/**
 * A SCREEN AS TEXT, for the system's saved state: where the person was is found again when Android ends eufiles in
 * the background and they come back (U65). A chooser, an open archive, a recovery are finished with by then (null):
 * the history is kept up to the screen under them.
 */
private fun Screen.keep(): String? = when (this) {
    Screen.Home -> "home"; Screen.Recent -> "recent"; Screen.Starred -> "starred"; Screen.Trash -> "trash"
    Screen.Duplicates -> "duplicates"; Screen.Settings -> "settings"; Screen.Marks -> "marks"; Screen.Phone -> "phone"
    is Screen.Browse -> org.json.JSONObject().put("k", "browse").put("at", Kept.loc(loc)).apply { anchor?.let { put("from", Kept.loc(it)) } }.toString()
    is Screen.Record -> org.json.JSONObject().put("k", "record").put("place", place).toString()
    is Screen.Folder -> org.json.JSONObject().put("k", "folder").put("dev", deviceId).put("uid", uid).put("dir", dir).toString()
    is Screen.Report -> org.json.JSONObject().put("k", "report").put("dev", deviceId).toString()
    is Screen.Pick, is Screen.Archive, is Screen.Recover -> null
}

private fun screenOf(s: String): Screen? = runCatching {
    when (s) {
        "home" -> Screen.Home; "recent" -> Screen.Recent; "starred" -> Screen.Starred; "trash" -> Screen.Trash
        "duplicates" -> Screen.Duplicates; "settings" -> Screen.Settings; "marks" -> Screen.Marks; "phone" -> Screen.Phone
        else -> org.json.JSONObject(s).let { o -> when (o.getString("k")) {
            "browse" -> Screen.Browse(Kept.loc(o.getJSONObject("at")), o.optJSONObject("from")?.let { Kept.loc(it) })
            "record" -> Screen.Record(o.getString("place"))
            "folder" -> Screen.Folder(o.getString("dev"), o.getString("uid"), o.optString("dir"))
            "report" -> Screen.Report(o.getString("dev"))
            else -> null
        } }
    }
}.getOrNull()

/** Every tab's history (its pane in view), as one string — and back. The last 40 steps of each are enough to find one's way. */
private val tabsSaver = androidx.compose.runtime.saveable.Saver<androidx.compose.runtime.snapshots.SnapshotStateList<Tab>, Any>(
    save = { tabs -> tabsText(tabs) },
    restore = { v -> tabsOf(v as String)?.let { l -> androidx.compose.runtime.mutableStateListOf<Tab>().apply { addAll(l) } } },
)

// WHERE EACH TAB STOOD comes back with it after a restart (Jim, 2026-11-27): the screen on top's scroll rides at the
// end of its history as "@at:…", which a build without it reads past (it is no screen) and an old history lacks.
private fun tabsText(tabs: List<Tab>): String = org.json.JSONArray().apply { tabs.forEach { t ->
    put(org.json.JSONArray().apply {
        val kept = t.pane.stack.map { it.keep() }.takeWhile { it != null }.takeLast(40)
        kept.forEach { put(it) }
        if (kept.size == t.pane.stack.size) t.pane.keptAt()?.let { put(it) }
    }) } }.toString()
private fun tabsOf(text: String): List<Tab>? = runCatching {
    val a = org.json.JSONArray(text)
    (0 until a.length()).mapNotNull { i ->
        val st = a.getJSONArray(i)
        val raw = (0 until st.length()).map { st.getString(it) }
        raw.filter { !it.startsWith(Pane.KEPT_AT) }.mapNotNull { screenOf(it) }.takeIf { it.isNotEmpty() }?.let { screens ->
            Tab(Pane(screens)).also { t ->
                raw.lastOrNull { it.startsWith(Pane.KEPT_AT) }?.removePrefix(Pane.KEPT_AT)?.split(',')?.mapNotNull { it.toIntOrNull() }
                    ?.takeIf { it.size == 4 }?.forEachIndexed { k, v -> t.pane.memoryOf(t.pane.top)[k] = v.coerceAtLeast(0) }
            }
        } }
        .takeIf { it.isNotEmpty() }
}.getOrNull()

/** The open tabs as a computer keeps them ([FilesHost.keepsTabs]): which one was in view, then each one's history. */
private fun keptTabs(lib: FilesHost): Pair<Int, List<Tab>>? = lib.pref("tabs")?.let { t ->
    tabsOf(t.substringAfter('|'))?.let { l -> (t.substringBefore('|').toIntOrNull() ?: 0).coerceIn(0, l.lastIndex) to l } }

/** A tab: one pane, or two side by side (split view, F3). */
private class Tab(first: Pane) {
    val id = first.id
    val panes = androidx.compose.runtime.mutableStateListOf(first)
    var active by mutableStateOf(0)
    val pane: Pane get() = panes[active.coerceIn(0, panes.lastIndex)]
}

/** A copy or move waiting for its destination. */
private data class Op(val move: Boolean, val fromUid: String, val entry: InvEntry, val fromDevice: String? = null) {
    /** From a backup in the eumeter folder (another device's, or a deleted file's) — always a copy. */
    val fromBackup: Boolean get() = fromDevice != null
}

// ── the app ─────────────────────────────────────────────────────────────────

/**
 * The whole of eufiles: tabs of one or two panes, each a stack of screens,
 * over one [FilesHost]. Tabs (Ctrl+T / Ctrl+W / Ctrl+Tab, middle-click a
 * folder), split view (F3, on a wide window), undo (Ctrl+Z, or the bar),
 * and the sidebar — what the desktop's file managers have (2026-11-15).
 */
@Composable
fun FilesManager(lib: FilesHost, start: Loc? = null, open: Loc? = null, onOpened: () -> Unit = {},
                 /** A place handed in while open gets a tab of its own (desktop); false = a step in the pane in view (phone). */
                 openInTab: Boolean = true) {
    // every list and scrolling page inside gets this device's bar at its edge (EdgeBars.kt): the family's on a computer, none on a phone
    androidx.compose.runtime.CompositionLocalProvider(LocalEdgeBars provides lib.edgeBars) { FilesManagerBody(lib, start, open, onOpened, openInTab) }
}

@Composable
private fun FilesManagerBody(lib: FilesHost, start: Loc?, open: Loc?, onOpened: () -> Unit, openInTab: Boolean) {
    StartMarks.once("manager")
    val prefs = remember(lib) { UiPrefs(lib) }
    // OPENED ON A PLACE (a folder tile on eumeter's home, the bookmarks widget, another app's "open folder"): eufiles'
    // top with that place on it, so Back goes to the top, then leaves (2026-11-21). It was the ONLY screen — the
    // first Back left the app, which is what Jim met ("back button closing the app instead of going up a level").
    // KEPT WHEN THE SYSTEM ENDS EUFILES IN THE BACKGROUND (rememberSaveable; a rotation no longer rebuilds the window at
    // all — the phone's manifest): the tabs' histories and which one is in front, so coming back is to the same folder.
    val tabs = androidx.compose.runtime.saveable.rememberSaveable(saver = tabsSaver) {
        val kept = if (lib.keepsTabs && lib.reopensTabs) keptTabs(lib)?.second.orEmpty() else emptyList()
        // where the person asked for it (FilesHost.reopensTabs) a computer reopens the tabs that were open; a place it was started on is one more, in front
        if (kept.isEmpty()) androidx.compose.runtime.mutableStateListOf(Tab(Pane(listOfNotNull(Screen.Home, start?.let { Pane.jump(it) }))))
        else androidx.compose.runtime.mutableStateListOf<Tab>().apply { addAll(kept); if (start != null) add(Tab(Pane(listOf(Screen.Home, Pane.jump(start))))) }
    }
    var current by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(
        if (!lib.keepsTabs || !lib.reopensTabs) 0 else if (start != null) tabs.lastIndex else keptTabs(lib)?.first?.coerceIn(0, tabs.lastIndex) ?: 0) }
    if (lib.keepsTabs) LaunchedEffect(Unit) {
        androidx.compose.runtime.snapshotFlow { "${current.coerceIn(0, tabs.lastIndex)}|${tabsText(tabs)}" }.collect { lib.setPref("tabs", it) }
    }
    val tab = tabs[current.coerceIn(0, tabs.lastIndex)]
    val pane = tab.pane
    // EACH TAB'S SCREEN IS KEPT AS IT WAS LEFT (Jim, 2026-11-27: "jumping between tabs … jumps between scroll
    // levels"): only the tab in front is composed, so a switch used to rebuild the other's screen from nothing —
    // selection, search, folds and scroll gone (the scroll came back a frame late, a jump). Each pane's screen now
    // keeps its saved state under the pane's own key, Android's way of keeping a screen that is not shown.
    // (Pane numbers start again in a new process, so the key carries this run's mark: never another tab's state.)
    val paneStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val run = remember { java.util.UUID.randomUUID().toString().take(8) }
    fun paneKey(p: Pane) = "pane:$run:${p.id}"
    // THE CLIPBOARD: what Copy / Cut picked up, carried between folders, panes and tabs until pasted.
    // On a computer it is the system's own, so files go to and come from other programs (FilesHost.systemClip).
    var kept by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = Kept.clipSaver) { mutableStateOf<Clip?>(null) }
    val systemClip = lib.systemClip
    val clip = if (systemClip != null) systemClip.now else kept
    val setClip: (Clip?) -> Unit = { if (systemClip != null) systemClip.put(it) else kept = it }
    // PUTTING THINGS SOMEWHERE (Paster): paste, paste into, drops on a folder, a tab or a place — one way, one ask, one Undo
    val pasteScope = androidx.compose.runtime.rememberCoroutineScope()
    val paster = remember(lib) { Paster(lib, prefs, pasteScope) }
    paster.onClip = setClip
    /** Things dropped on a place outside the folder in view (a tab, the side list's places): put there by the drop's rules. */
    fun dropInto(d: Dropped, into: Loc): Boolean {
        if (Virtual.isVirtual(into) || into.root.startsWith("cat:") || RecordRoles.closedFolder(lib, into)) { lib.lastNote = "Nothing can be put there"; return false }
        val act = DropRules.decide(d.items, into, d.fromEufiles, d.keys, d.items.all { lib.sameDrive(it.loc, into) })
        act.refused?.let { lib.lastNote = it; return false }
        if (act.move && d.items.any { RecordRoles.eumeters(lib, it) }) { lib.problem = "eumeter's own files can't be moved. Copy them instead (Ctrl while dropping)."; return false }
        paster.paste(Clip(d.items, act.move), into, fromClipboard = false)
        return true
    }
    fun newTab(from: Pane = pane) { tabs.add(current + 1, Tab(from.twin())); current += 1 }
    fun newTabAt(loc: Loc) { tabs.add(current + 1, Tab(Pane(listOf(Screen.Home, Pane.jump(loc))))) }
    // A place handed in while open (a family link from eumeter's home, the widget): its own tab in front (desktop),
    // or a step in the pane in view (phone) — never a second eufiles stacked under (the phone is singleTop now).
    androidx.compose.runtime.LaunchedEffect(open) {
        if (open != null) { if (openInTab) { newTabAt(open); current += 1 } else pane.go(Pane.jump(open)); onOpened() }
    }
    // closed tabs, newest last, for Ctrl+Shift+T (this run only): the window's one stack where it has a family strip
    // (eu-look ClosedTabs in StripExtras, shared with other apps' tabs shown in it), one of its own elsewhere (a phone)
    val strip = com.eumeter.look.LocalStripExtras.current
    val closedTabs = strip?.closed ?: remember { com.eumeter.look.ClosedTabs() }
    // (a closed tab the stack lets go of: its panes' kept screens go with it)
    androidx.compose.runtime.SideEffect { closedTabs.dropped = { e -> ((e as? com.eumeter.look.ClosedTabs.Own)?.what as? Tab)?.panes?.forEach { paneStates.removeState(paneKey(it)) } } }
    fun closeTab(i: Int, keep: Boolean = true) {
        // the last tab's ✕ closes the window, as the window's own close does (desktop); the phone keeps it
        if (tabs.size < 2) { lib.closeWindow?.invoke(); return }
        val t = tabs.removeAt(i)
        // (a tab that only went to another app's strip is not a closed one: bringing it "back" would show it twice)
        if (keep) closedTabs.push(com.eumeter.look.ClosedTabs.Own(i, t)) else t.panes.forEach { paneStates.removeState(paneKey(it)) }
        if (i < current) current--; current = current.coerceIn(0, tabs.lastIndex)
    }
    /** A closed tab back at its old place, as it was (its panes and their kept screens), and in front. */
    fun reopenOwn(e: com.eumeter.look.ClosedTabs.Own): Boolean {
        val t = e.what as? Tab ?: return false
        val at = e.at.coerceIn(0, tabs.size)
        tabs.add(at, t); current = at
        return true
    }
    strip?.let { x -> androidx.compose.runtime.SideEffect { x.ownReopen = ::reopenOwn } }
    fun reopenTab(): Boolean {
        if (strip != null) return strip.reopenClosed()
        while (true) { val e = closedTabs.pop() ?: return false; if (e is com.eumeter.look.ClosedTabs.Own && reopenOwn(e)) return true }
    }
    // A TAB'S OWN MENU (a computer's right click on a tab; TabActs): a twin beside it, close it, close the others.
    // Closed tabs come back one at a time with Ctrl+Shift+T, as after a ✕, and the note says so.
    lib.tabActs?.let { acts -> androidx.compose.runtime.SideEffect {
        acts.count = { tabs.size }
        acts.duplicate = { i -> if (i in tabs.indices) { tabs.add(i + 1, Tab(tabs[i].pane.twin())); current = i + 1 } }
        acts.close = { i -> if (i in tabs.indices) closeTab(i) }
        acts.closeOthers = { keep ->
            val going = TabActs.others(tabs.size, keep)
            going.forEach { closeTab(it) }
            if (going.isNotEmpty()) lib.lastNote = TabActs.closedNote(going.size)
        }
    } }
    // THE NAVIGATION DRAWER on a narrow window (its state here: Back closes it first)
    val drawer = androidx.compose.material3.rememberDrawerState(androidx.compose.material3.DrawerValue.Closed)
    val drawerScope = androidx.compose.runtime.rememberCoroutineScope()
    // BACK, ONE HANDLER, ONE CHAIN (NavStack.kt, docs/EUFILES_RECORD_OPS.md §7.2). Until 2026-11-21 the drawer, home,
    // each folder and the record each registered a handler of their own, and which one Android asked first was the
    // order they happened to compose in. Now screens only say what they hold (ScreenBack → the pane's BackLayer) and
    // this is the only handler: the drawer, then what the screen holds (overlay, selection, search), then the
    // history, then an extra tab. Disabled only at the chain's end, so Android leaves the app only at eufiles' top.
    val layer = pane.layer
    val local = layer.step
    val step = backStep(overlay = drawer.isOpen || local == BackStep.CLOSE_OVERLAY, selecting = local == BackStep.LEAVE_SELECTION,
        searching = local == BackStep.LEAVE_SEARCH, canPop = pane.canBack, extraTab = tabs.size > 1)
    lib.BackHandler(enabled = step != BackStep.LEAVE_APP) {
        when (step) {
            BackStep.CLOSE_OVERLAY -> if (drawer.isOpen) drawerScope.launch { drawer.close() } else layer.act()
            BackStep.LEAVE_SELECTION, BackStep.LEAVE_SEARCH -> layer.act()
            BackStep.PREVIOUS_SCREEN -> pane.back()
            // a tab at its first screen: close it and return to the tab it was opened from (the one before it)
            BackStep.CLOSE_TAB -> { val i = current.coerceIn(0, tabs.lastIndex); closeTab(i); current = (i - 1).coerceIn(0, tabs.lastIndex) }
            BackStep.LEAVE_APP -> {}
        }
    }
    fun openRoot(r: BrowseRoot, p: Pane) { if (r.mounted) p.go(Pane.jump(r.loc)) else lib.mount(r) { p.go(Pane.jump(it)) } }
    val rootFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    // the keys (Ctrl+T, Ctrl+W…) need the focus somewhere: a folder takes it itself, every other screen leaves it here
    // (it was asked for once, and went with the first folder left: from then on no key worked on Home)
    LaunchedEffect(tab.id, pane.top) { if (pane.top !is Screen.Browse) runCatching { rootFocus.requestFocus() } }

    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()
        .onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) false
            else if (e.isAltPressed) when (e.key) { Key.DirectionLeft -> { pane.back(); true }; Key.DirectionRight -> { pane.forward(); true }; Key.Home -> { pane.home(); true }
                // Alt+1…9: that tab (GNOME's Files, every browser)
                else -> TAB_KEYS.indexOf(e.key).let { i -> if (i in tabs.indices && tabs.size > 1) { current = i; true } else false } }
            // Ctrl+Shift+PageUp / PageDown: the tab in view moves one place along (GNOME's Files)
            else if (e.isCtrlPressed && e.isShiftPressed && (e.key == Key.PageDown || e.key == Key.PageUp)) {
                val to = current + if (e.key == Key.PageUp) -1 else 1
                if (to in tabs.indices) { tabs.add(to, tabs.removeAt(current)); current = to }
                true
            }
            else if (e.isCtrlPressed && (e.key == Key.Tab || e.key == Key.PageDown || e.key == Key.PageUp)) {
                val back = e.isShiftPressed || e.key == Key.PageUp
                if (tabs.size > 1) current = (current + if (back) tabs.size - 1 else 1) % tabs.size; tabs.size > 1
            }
            else false
        }
        .onKeyEvent { e ->
            // what a focused field didn't take
            if (e.type != KeyEventType.KeyDown || !e.isCtrlPressed) false
            else when (e.key) {
                // Ctrl+Shift+T: the tab closed last comes back
                Key.T -> { if (e.isShiftPressed) reopenTab() else newTab(); true }
                Key.W -> { if (tabs.size > 1) { closeTab(current); true } else false }
                // Ctrl+Z takes back, Ctrl+Shift+Z (or Ctrl+Y) does it again (GNOME's Files)
                Key.Z -> if (e.isShiftPressed) prefs.redoLast() else prefs.undoLast()
                Key.Y -> prefs.redoLast()
                else -> false
            }
        }
        .focusRequester(rootFocus).focusable()) {
    val wide = maxWidth >= 840.dp
    // F3: split (wide windows only — two panes don't fit a phone)
    fun toggleSplit() {
        if (tab.panes.size > 1) { val keep = tab.pane; tab.panes.filter { it !== keep }.forEach { paneStates.removeState(paneKey(it)) }; tab.panes.removeAll { it !== keep }; tab.active = 0 }
        else if (wide) { tab.panes.add(pane.twin()); tab.active = 1 }
    }
    Row(Modifier.fillMaxSize().onPreviewKeyEvent { e -> if (e.type == KeyEventType.KeyDown && e.key == Key.F3) { toggleSplit(); true } else false }) {
    // THE SIDEBAR on a wide window (Nautilus, Dolphin): places, bookmarks, trash, always one click away
    if (wide) {
        Sidebar(lib, prefs, here = (pane.top as? Screen.Browse)?.loc, atHome = pane.top == Screen.Home,
            onHome = pane::home, onRecent = { pane.go(Screen.Recent) }, onBrowse = { pane.go(Pane.jump(it)) }, onTrash = { pane.go(Screen.Trash) },
            onStarred = { pane.go(Screen.Starred) }, onRoot = { openRoot(it, pane) },
            onRecord = { pane.go(Screen.Record(com.eumeter.ui.files.core.RecordNav.TOP)) }, inRecord = pane.top is Screen.Record,
            at = sideAt(pane.top), onNewTab = ::newTabAt, onDropInto = ::dropInto)
        androidx.compose.material3.VerticalDivider()
    }
    Column(Modifier.weight(1f).fillMaxSize()) {
        if (lib.picking) Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primaryContainer).padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            // what the asking app said it wants (U67): "Choose a picture…", "Choose pictures…" when it takes several
            Text("Choose ${lib.pickWants} to send back" + if (lib.pickMultiple) ": tap each, then Send" else "", color = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.weight(1f))
            TextButton(onClick = { lib.cancelPick() }) { EuLabel("Cancel") }
        }
        lib.massChange?.let { m ->
            AlertDialog(onDismissRequest = { lib.skipMassChange() },
                title = { Text("Lots changed in “${m.name}”") },
                text = { Text("%,d files changed at once. That usually means a restore, a big re-sync or a branch switch. Back them all up (keeping the earlier copies as versions), or skip it this time?".format(m.count)) },
                // filled (FAMILY_UI §10): the last press before a whole batch of files is copied
                confirmButton = { Button(onClick = { lib.allowMassChange(m.uid) }) { EuLabel("Back them up") } },
                dismissButton = { TextButton(onClick = { lib.skipMassChange() }) { EuLabel("Skip this time") } })
        }
        // TABS — on a phone the strip shows only once there are two; on a computer always, with its + (Jim: "no tabs?")
        // A DRAG OVER A TAB brings that tab forward after a moment (GNOME's Files), so the drop can land in one of its folders;
        // dropped on the tab itself, things go into the folder it shows
        var tabHover by remember { mutableStateOf<Int?>(null) }
        LaunchedEffect(tabHover) { val h = tabHover ?: return@LaunchedEffect; kotlinx.coroutines.delay(600); if (tabHover == h && h in tabs.indices) current = h }
        // TABS THAT MAY GO TO ANOTHER FAMILY APP (docs/SHARED_TABS.md): a folder's tab as its family link, and closing it
        com.eumeter.look.LocalStripExtras.current?.let { x -> androidx.compose.runtime.SideEffect {
            x.ownLink = { i -> (tabs.getOrNull(i)?.pane?.top as? Screen.Browse)?.loc?.let { l -> val t = screenTitle(lib, tabs[i].pane.top); FolderLinks.of(l, t).format() to t } }
            x.ownClose = { i -> if (tabs.size > 1) closeTab(i, keep = false) }
        } }
        if (lib.keepsTabs || tabs.size > 1) TabStrip(tabs.map { t -> com.eumeter.look.TabItem("t${t.id}", screenTitle(lib, t.pane.top), screenIcon(t.pane.top)) }, current, onPick = { current = it }, onClose = { closeTab(it) }, onNew = { newTab() }, closeLast = lib.closeWindow != null,
            tabModifier = { i -> (tabs.getOrNull(i)?.pane?.top as? Screen.Browse)?.loc?.let { l ->
                lib.dropTarget(l, onHover = { on -> tabHover = if (on) i else if (tabHover == i) null else tabHover }) { d -> tabHover = null; dropInto(d, l) } } ?: Modifier },
            // dragged past a neighbour: the two swap, and the tab in view stays the one in view
            onMove = { from, to -> if (from in tabs.indices && to in tabs.indices) { tabs.add(to, tabs.removeAt(from)); current = when (current) { from -> to; to -> from; else -> current } } })
        // THE NAVIGATION DRAWER on a narrow window (Jim, 2026-11-20: "a hamburger menu top left the way standard file
        // explorers have"): the wide window's sidebar, slid in — eumeter's record, Recent, Starred, places, folders, Trash.
        fun closeThen(f: () -> Unit) { f(); drawerScope.launch { drawer.close() } }
        val openMenu: (() -> Unit)? = if (wide) null else ({ drawerScope.launch { drawer.open() } })
        androidx.compose.material3.ModalNavigationDrawer(drawerState = drawer, gesturesEnabled = !wide && (drawer.isOpen || pane.top == Screen.Home),
            modifier = Modifier.weight(1f).fillMaxWidth(),
            drawerContent = { if (!wide) androidx.compose.material3.ModalDrawerSheet(Modifier.width(280.dp)) {
                Sidebar(lib, prefs, here = (pane.top as? Screen.Browse)?.loc, atHome = pane.top == Screen.Home,
                    onHome = { closeThen(pane::home) }, onRecent = { closeThen { pane.go(Screen.Recent) } },
                    onBrowse = { l -> closeThen { pane.go(Pane.jump(l)) } }, onTrash = { closeThen { pane.go(Screen.Trash) } },
                    onStarred = { closeThen { pane.go(Screen.Starred) } }, onRoot = { r -> closeThen { openRoot(r, pane) } },
                    onRecord = { closeThen { pane.go(Screen.Record(com.eumeter.ui.files.core.RecordNav.TOP)) } }, inRecord = pane.top is Screen.Record,
                    at = sideAt(pane.top), onNewTab = if (openInTab) ({ l -> closeThen { newTabAt(l) } }) else null)
            } }) {
        Box(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxSize()) {
            tab.panes.forEachIndexed { i, p ->
                if (i > 0) androidx.compose.material3.VerticalDivider()
                Box(Modifier.weight(1f).fillMaxHeight().pointerInput(tab, i) {
                    // a press makes this pane the active one; the mouse's back/forward buttons work on it
                    awaitPointerEventScope {
                        while (true) {
                            val e = awaitPointerEvent(PointerEventPass.Initial)
                            if (e.type == PointerEventType.Press) {
                                tab.active = i
                                // (which button is back is the host's to say: a sideways push is not one, MouseNav)
                                when (lib.mouseNav(e)) { -1 -> p.back(); 1 -> p.forward() }
                            }
                        }
                    }
                }) {
                    paneStates.SaveableStateProvider(paneKey(p)) {
                        androidx.compose.runtime.CompositionLocalProvider(LocalBackLayer provides p.layer) {
                        PaneView(lib, prefs, p, wide, clip, onClip = setClip, onNewTab = ::newTabAt, openRoot = { openRoot(it, p) }, paster = paster,
                            split = if (wide) ::toggleSplit else null, splitOn = tab.panes.size > 1, active = i == tab.active || tab.panes.size == 1,
                            onMenu = openMenu)
                        }
                    }
                    if (tab.panes.size > 1 && i == tab.active) Box(Modifier.fillMaxWidth().height(2.dp).background(MaterialTheme.colorScheme.primary))
                }
            }
        }
        StatusBars(lib, prefs, Modifier.align(Alignment.BottomCenter))
        PasteAsks(paster)
        }
        }
    }
    }
    }
}

/**
 * WHAT JUST HAPPENED — progress, a problem, the last change with its Undo, a
 * one-line note. They lie OVER the bottom of the screen and take no room of
 * their own: as rows at the top they pushed everything down while they showed
 * and let it spring back after, so a tap landed on whatever had moved under
 * the finger (first phone run, 2026-11-16).
 */
@Composable
private fun StatusBars(lib: FilesHost, prefs: UiPrefs, modifier: Modifier = Modifier) {
    @Composable fun bar(color: Color, content: @Composable () -> Unit) =
        Surface(color = color, shape = MaterialTheme.shapes.medium, shadowElevation = 6.dp, modifier = Modifier.fillMaxWidth(), content = content)
    Column(modifier.widthIn(max = 640.dp).fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        lib.busy?.let { msg ->
            bar(MaterialTheme.colorScheme.surfaceContainerHigh) {
                Column {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(msg, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 16.dp, vertical = 8.dp))
                        // A LONG COPY OR MOVE CAN BE STOPPED (U65): what was done stays done and is said; nothing is left half-written
                        if (lib.canCancelBusy) TextButton(onClick = { lib.cancelBusy() }, modifier = Modifier.padding(end = 4.dp)) { EuLabel("Cancel") }
                    }
                }
            }
        }
        lib.problem?.let { msg ->
            bar(MaterialTheme.colorScheme.errorContainer) {
                Row(Modifier.padding(start = 16.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.foundation.layout.Box(Modifier.weight(1f), propagateMinConstraints = true) { SelectionContainer {
                        Text(msg, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium)
                    } }
                    IconButton(onClick = { lib.problem = null }) { Icon(Icons.Outlined.Close, "Dismiss", tint = MaterialTheme.colorScheme.onErrorContainer) }
                }
            }
        }
        // UNDO: the last change, offered for ten seconds (Ctrl+Z works for the last thirty)
        var shownUndo by remember { mutableStateOf<Undo?>(null) }
        val newest = prefs.undos.lastOrNull()
        var undoSince by remember { mutableStateOf(0L) }
        LaunchedEffect(newest) { shownUndo = newest; undoSince = System.currentTimeMillis(); if (newest != null) { kotlinx.coroutines.delay(10_000); if (shownUndo === newest) shownUndo = null } }
        // a word that comes LATER than that change (a name that could not be taken, say) is the newer
        // news and is shown; one that comes with the change itself stays behind its Undo, as before
        LaunchedEffect(lib.lastNote) { if (lib.lastNote != null && shownUndo != null && System.currentTimeMillis() - undoSince > 700) shownUndo = null }
        val u = shownUndo
        // THE FAMILY'S CHIP (eu-look EuChip, docs/FAMILY_UI.md §14): the last change with its Undo,
        // or the one-line result, as a recorded metric's word is drawn in eumeter.
        // REDO: the step just undone, offered for ten seconds (Ctrl+Shift+Z works for the rest)
        var shownRedo by remember { mutableStateOf<Undo?>(null) }
        val undone = prefs.undone
        LaunchedEffect(undone) { shownRedo = undone; if (undone != null) { kotlinx.coroutines.delay(10_000); if (shownRedo === undone) shownRedo = null } }
        val r = shownRedo
        // just undone: Redo first (the older step's Undo waits behind it)
        if (r != null && r === undone) androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            com.eumeter.look.EuChip(
                text = "Undone: " + r.label.replaceFirstChar { it.lowercase() }, onDismiss = { shownRedo = null },
                action = "Redo", onAction = { shownRedo = null; prefs.redoLast() },
            )
        } else if (u != null && u === newest) androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            com.eumeter.look.EuChip(
                text = u.label, onDismiss = { shownUndo = null },
                action = "Undo", onAction = { shownUndo = null; prefs.undoLast() },
            )
        } else lib.lastNote?.let { note ->
            LaunchedEffect(note) { kotlinx.coroutines.delay(3000); if (lib.lastNote == note) lib.lastNote = null }
            androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                com.eumeter.look.EuChip(text = note, onDismiss = { lib.lastNote = null }, onText = { lib.lastNote = null })
            }
        }
    }
}

private val TAB_KEYS = listOf(Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine)

/** Which of the side list's own rows the screen in view is (its highlight). */
private fun sideAt(s: Screen): String? = when (s) { Screen.Recent -> "recent"; Screen.Starred -> "starred"; Screen.Trash -> "trash"; else -> null }

private fun screenTitle(lib: FilesHost, s: Screen): String = when (s) {
    is Screen.Browse -> if (Virtual.isVirtual(s.loc)) Virtual.label(lib, s.loc) else lib.label(s.loc)
    Screen.Home -> "eufiles"; Screen.Trash -> "Trash"; Screen.Recent -> "Recent"; Screen.Starred -> "Starred"
    Screen.Duplicates -> "Duplicates"; is Screen.Archive -> s.item.name; Screen.Settings -> "Settings"
    is Screen.Record -> com.eumeter.ui.files.core.RecordNav.title(com.eumeter.ui.files.core.RecordMap.last, s.place)
    else -> "eufiles"
}

private fun screenIcon(s: Screen): ImageVector = when (s) {
    is Screen.Browse, is Screen.Folder -> Icons.Outlined.Folder
    Screen.Trash -> Icons.Outlined.Delete; Screen.Starred -> Icons.Outlined.Star; Screen.Settings -> Icons.Outlined.Settings
    else -> Icons.Outlined.Home
}

/** The family's tab strip (eu-look FamilyTabs, docs/FAMILY_UI.md §16): the same tabs as eumeter's desktop window. */
@Composable
private fun TabStrip(tabs: List<com.eumeter.look.TabItem>, current: Int, onPick: (Int) -> Unit, onClose: (Int) -> Unit, onNew: () -> Unit, onMove: (Int, Int) -> Unit,
                     tabModifier: @Composable (Int) -> Modifier = { Modifier }, closeLast: Boolean = true) =
    com.eumeter.look.FamilyTabs(tabs, current, onSelect = onPick, onClose = onClose, onNew = onNew, onMove = onMove, tabModifier = tabModifier, closeLast = closeLast)

/** One pane: whatever screen is on top of its stack. */
@Composable
private fun PaneView(lib: FilesHost, prefs: UiPrefs, p: Pane, wide: Boolean, clip: Clip?, onClip: (Clip?) -> Unit, onNewTab: (Loc) -> Unit, paster: Paster? = null,
                     openRoot: (BrowseRoot) -> Unit, split: (() -> Unit)?, splitOn: Boolean, active: Boolean = true,
                     /** Opens the navigation drawer (narrow windows; null where the sidebar shows). */
                     onMenu: (() -> Unit)? = null) {
    val back: () -> Unit = { p.back() }
    when (val s = p.top) {
        // keyed by the place: each folder is its own screen, with its own selection, search and scroll
        is Screen.Browse -> androidx.compose.runtime.key(s) {
            BrowseScreen(lib, prefs, s.loc, clip, onClip = onClip,
                // a crumb, Alt+Up: back to it when it is in the history, else a step (NavStack.upTo)
                onUp = { above -> p.upTo(above?.let { Screen.Browse(it, s.anchor) } ?: Screen.Home) },
                // HOME IS A STEP (2026-12-01): Back from home returns to this folder, Forward to home again
                onBack = back, onHome = { p.home() }, onForward = { p.forward() }.takeIf { p.ahead.isNotEmpty() }, landing = s.anchor,
                onOpen = { p.go(Screen.Browse(it, s.anchor)) }, onArchive = { p.go(Screen.Archive(it)) },
                onNewTab = onNewTab, split = split, splitOn = splitOn, memory = p.memoryOf(s), onMoved = { p.moved++ }, active = active, onMenu = onMenu, paster = paster)
        }
        is Screen.Archive -> ArchiveScreen(lib, s.item, onBack = back)
        is Screen.Record -> androidx.compose.runtime.key(s) {
            RecordScreen(lib, prefs, s.place, onGo = { p.go(Screen.Record(it)) }, onUp = { up -> p.upTo(up?.let { Screen.Record(it) } ?: Screen.Home) },
                onFiles = recordFilesLoc(lib)?.let { l -> { p.go(Pane.jump(l)) } }, active = active,
                onBack = back, onHome = { p.home() }, memory = p.memoryOf(s))
        }
        Screen.Duplicates -> DuplicatesScreen(lib, prefs, onBack = back, onFolder = { p.go(Pane.jump(it)) })
        // gathered lists, each shown by the screen a folder is (Gathered)
        Screen.Trash, Screen.Recent, Screen.Starred -> androidx.compose.runtime.key(s) {
            val host = remember(lib, prefs) { GatheredHost(lib, prefs) }
            BrowseScreen(host, prefs, when (s) { Screen.Trash -> Gathered.TRASH; Screen.Recent -> Gathered.RECENT; else -> Gathered.STARRED }, clip, onClip = onClip,
                onUp = { above -> if (above == null) p.home() else p.go(Pane.jump(above)) }, onBack = back, onHome = { p.home() },
                onForward = { p.forward() }.takeIf { p.ahead.isNotEmpty() }, onOpen = { p.go(Pane.jump(it)) }, onArchive = { p.go(Screen.Archive(it)) },
                onNewTab = onNewTab, split = split, splitOn = splitOn, memory = p.memoryOf(s), onMoved = { p.moved++ }, active = active, onMenu = onMenu,
                paster = paster, special = if (s == Screen.Trash) trashActs(lib) else null)
        }
        Screen.Home -> HomeScreen(lib, prefs, wide, memory = p.memoryOf(Screen.Home), onRecent = { p.go(Screen.Recent) }, onOpenFolder = { d, u ->
                val live = if (d == lib.deviceId) lib.locOfTracked(u) else null
                p.go(if (live != null) Pane.jump(live) else Screen.Folder(d, u, "")) },
            onBrowse = { p.go(Pane.jump(it)) }, onTrash = { p.go(Screen.Trash) }, onDuplicates = { p.go(Screen.Duplicates) },
            onMarks = { p.go(Screen.Marks) },
            onPlace = { pl -> p.go(Screen.Folder(pl.source.deviceId, pl.source.uid, if (pl.entry.isDir) pl.entry.path else pl.entry.parent)) },
            onReport = { p.go(Screen.Report(it)) }, onSettings = { p.go(Screen.Settings) },
            onLink = { lib.link(null) }, onConnectRecord = { lib.connectRecordEasily() },
            onPhone = { p.go(Screen.Phone) }, onRoot = openRoot, onStarred = { p.go(Screen.Starred) },
            onRecord = { p.go(Screen.Record(com.eumeter.ui.files.core.RecordNav.TOP)) }, onMenu = onMenu, onNewTab = onNewTab,
            onBack = back.takeIf { p.canBack }, onForward = { p.forward() }.takeIf { p.ahead.isNotEmpty() })
        is Screen.Folder -> androidx.compose.runtime.key(s) { FolderScreen(lib, prefs, s, onBack = back, onDir = { p.go(s.copy(dir = it)) },
            onUp = { p.up(s.copy(dir = it)) }, memory = p.memoryOf(s),
            onCopyMove = { op -> p.go(Screen.Pick(op)) }, onRecover = { p.go(Screen.Recover(s.deviceId, s.uid)) },
            onConnectRecord = { lib.connectRecordEasily() }) }
        Screen.Phone -> PhoneScreen(lib, onBack = back)
        is Screen.Recover -> RecoverScreen(lib, s, onBack = back, onRestore = { op -> p.go(Screen.Pick(op)) })
        Screen.Marks -> MarksScreen(eusync = lib.eusyncHere, onBack = back)
        is Screen.Report -> ReportScreen(lib, s.deviceId, onBack = back,
            onFile = { inv, e -> p.go(Screen.Folder(inv.source.deviceId, inv.source.uid, e.parent)) })
        Screen.Settings -> SettingsScreen(lib, prefs, onBack = back, onConnectRecord = { lib.connectRecord() },
            onLink = { lib.link(null) }, onMarks = { p.go(Screen.Marks) })
        is Screen.Pick -> PickScreen(lib, s, onBack = back, onNavigate = { p.go(it) }, onUp = { p.up(it) },
            onDone = { p.finish { it is Screen.Pick } })
    }
}

/** The bar's Back and Forward (the pane's history): each dimmed while it has nowhere to go. */
@Composable
internal fun HistoryArrows(onBack: (() -> Unit)?, onForward: (() -> Unit)?) {
    IconButton(onClick = { onBack?.invoke() }, enabled = onBack != null) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
    IconButton(onClick = { onForward?.invoke() }, enabled = onForward != null) { Icon(Icons.AutoMirrored.Outlined.ArrowForward, "Forward") }
}

@Composable
internal fun TopBar(title: String, subtitle: String? = null, onBack: (() -> Unit)? = null, up: Boolean = false, actions: @Composable () -> Unit = {}) {
    // THE FAMILY'S BAR ITSELF (eu-look EuTopBar; A2, 2026-12-21): it was a copy drawn here for the line under the title
    EuTopBar(title, onBack = onBack, sub = subtitle, up = up) { actions() }
}

// ── home: everything, every device ──────────────────────────────────────────

/**
 * HOME, the eumeter way (Jim, 2026-11-14: "sleek nice usable elegant,
 * eumeter is a great model"): the title and two quiet icons; search only
 * when asked; this device first (where things are, then what's tracked),
 * eumeter's cabinets and rooms, then each other device; the tools behind ⋮.
 */
@Composable
private fun HomeScreen(lib: FilesHost, prefs: UiPrefs, wide: Boolean,
                       /** Where home was scrolled to when it was left — Back from a room lands where the room's row was, not at the top. */
                       memory: IntArray = IntArray(4), onRecent: () -> Unit, onOpenFolder: (String, String) -> Unit, onPlace: (Catalog.Place) -> Unit,
                       onReport: (String) -> Unit, onSettings: () -> Unit, onLink: () -> Unit, onConnectRecord: () -> Unit,
                       onPhone: () -> Unit, onBrowse: (Loc) -> Unit = {}, onTrash: () -> Unit = {}, onDuplicates: () -> Unit = {},
                       onMarks: () -> Unit = {}, onRoot: (BrowseRoot) -> Unit = { onBrowse(it.loc) }, onStarred: () -> Unit = {},
                       onRecord: () -> Unit = {}, onMenu: (() -> Unit)? = null,
                       /** A middle click on a folder's shortcut: that folder in a new tab (where there are tabs). */
                       onNewTab: ((Loc) -> Unit)? = null,
                       /** Back and Forward through this pane's visit history (Jim, 2026-12-01: "a back button for like last page if navigated
                        *  to home from somewhere, so can jump between them quick"): null where there is nothing that way. */
                       onBack: (() -> Unit)? = null, onForward: (() -> Unit)? = null) {
    // the search and what was typed in it are kept when the system ends eufiles in the background
    var searching by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var more by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    // HOME IS THE PERSON'S TO ARRANGE (2026-11-23, HomeGrid.kt): eumeter's edit mode over home's tiles, and its undo
    var arranging by remember { mutableStateOf(false) }
    val homeUndo = com.eumeter.ui.grid.rememberGridUndo()
    val cat = lib.catalog
    val me = lib.deviceId
    ScreenBack(if (arranging) BackStep.CLOSE_OVERLAY else if (searching) BackStep.LEAVE_SEARCH else null) {
        if (arranging) arranging = false else { searching = false; query = "" }
    }
    // home's own menu: the ⋮'s, and (a computer) a right click's where nothing under the pointer took it
    // Arrange tiles is the gear's line; a right click, which has no gear, names it too (the sweep's B3, 2026-12-20)
    val homeMenu: @Composable (rightClick: Boolean, close: () -> Unit) -> Unit = { rightClick, close ->
        com.eumeter.look.EuMenuItem(text = { Text("Look again") }, onClick = { close(); lib.refresh() })
        if (rightClick) com.eumeter.look.EuMenuItem(text = { Text("Arrange tiles") }, onClick = { close(); searching = false; query = ""; arranging = true })
        if (lib.folders.isNotEmpty()) com.eumeter.look.EuMenuItem(text = { Text("Find duplicates") }, onClick = { close(); onDuplicates() })
        if (lib.trash != null) com.eumeter.look.EuMenuItem(text = { Text("Trash") }, onClick = { close(); onTrash() })
        com.eumeter.look.EuMenuItem(text = { Text("If this ${lib.deviceNoun} were lost…") }, onClick = { close(); onReport(me) })
        com.eumeter.look.EuMenuItem(text = { Text("What the marks mean") }, onClick = { close(); onMarks() })
    }
    var menuAt by remember { mutableStateOf<androidx.compose.ui.geometry.Offset?>(null) }
    Column(Modifier.fillMaxSize()) {
        // a phone has its own Back; there only the arrow back shows, a computer gets both (GNOME's Files)
        val computer = lib.deviceNoun != "phone"
        val history = onBack != null || (computer && onForward != null)
        // THE FAMILY'S BAR (eu-look EuTopBar; A2, 2026-12-21). The name, and under it the family's line for it (eumeter's is
        // "know thyself"; Jim, 2026-11-26). No rule under it: the search field and the tiles follow, as they did.
        EuTopBar("eufiles", sub = com.eumeter.common.EuApps.EUFILES.motto, divider = false,
            // a phone has its own Back; there only the arrow back shows
            onBack = if (history && !computer) ({ onBack?.invoke(); Unit }) else null,
            lead = if (onMenu != null || (history && computer)) ({
                // the drawer's door, top left, where every file explorer keeps it
                if (onMenu != null) IconButton(onClick = onMenu) { Icon(Icons.Outlined.Menu, "Places", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                // BACK AND FORWARD, as in a folder's bar: home came from somewhere (or was left by Back), so the way there is one
                // click (Alt+Left/Right and the mouse's side buttons do the same). Both stand while either has somewhere to go.
                if (history && computer) HistoryArrows(onBack, onForward)
            }) else null,
        ) {
            val tint = MaterialTheme.colorScheme.onSurfaceVariant
            // while arranging, the bar's icons give way to eumeter's Done (the same component)
            if (arranging) com.eumeter.ui.grid.EditDoneButton(onDone = { arranging = false }, modifier = Modifier.padding(end = 8.dp)) else {
            IconButton(onClick = { searching = !searching; if (!searching) query = "" }) {
                Icon(if (searching) Icons.Outlined.Close else Icons.Outlined.Search, if (searching) "Close search" else "Find a file", tint = tint)
            }
            Box {
                IconButton(onClick = { more = true }) { Icon(Icons.Outlined.MoreVert, "More", tint = tint) }
                DropdownMenu(expanded = more, onDismissRequest = { more = false }) { homeMenu(false) { more = false } }
            }
            // The family's gear, last in the bar: how folders are shown, then the full settings.
            com.eumeter.look.EuGearMenu(onOpenSettings = onSettings, tint = tint) {
                Switch("Show hidden files", prefs.showHidden) { prefs.chooseHidden(it) }
                // the family's view and order (FileSort → eu-look): the glyphs and the arrow, never the words
                View(listView = !prefs.grid) { list -> prefs.chooseGrid(!list) }
                Sort(FileSort.current(prefs), FileSort.KEYS) { FileSort.choose(prefs, it) }
                // ARRANGE, FINDABLE (Jim, 2026-12-01: "not clear how to enter arrange mode"): in the gear, where eumeter's
                // home ("Arrange tiles"), eutime and euweather name it; also a right-click and a hold on empty space
                Divider()
                Action("Arrange tiles") { searching = false; query = ""; arranging = true }
            }
            }
        }
        if (searching) {
            val focus = remember { androidx.compose.ui.focus.FocusRequester() }
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            com.eumeter.look.EuSearchField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).focusRequester(focus), placeholder = "Find a file by name")
        }
        if (searching && query.isNotBlank()) {
            // FIND A FILE = ON THIS DEVICE FIRST (U63). It used to look only through the lists of TRACKED folders, so
            // on a phone with nothing tracked every search said "Nothing called that, anywhere". Now the device's own
            // storage is walked by name (off the main thread, each find shown as it turns up, a Stop beside the
            // count), and the other devices' lists follow.
            val q = query.trim()
            val roots = lib.searchRoots
            var walk by remember { mutableStateOf<NameSearch.State?>(null) }
            var stoppedFor by remember { mutableStateOf<String?>(null) }
            val halted = stoppedFor == q
            val walking = roots.isNotEmpty() && q.length >= 2
            LaunchedEffect(q, roots, prefs.showHidden, halted) {
                if (halted) return@LaunchedEffect
                walk = null
                if (!walking) return@LaunchedEffect
                kotlinx.coroutines.delay(300)
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val end = NameSearch.run(roots, q, list = { listAny(lib, it, prefs.showHidden) }, skip = { lib.searchSkips(it) }) { walk = it }
                    walk = end
                }
            }
            val here = walk?.hits.orEmpty()
            // this device's own tracked folders are in the walk already: the lists add the other devices
            val lists = remember(query, cat, walking) { cat.search(query).filter { !walking || it.source.deviceId != me } }
            val running = walking && !halted && walk?.done != true
            BarLazyColumn(Modifier.fillMaxSize()) {
                if (walking) item {
                    Column {
                        if (running) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(when {
                                halted -> "Stopped after %,d folders.".format(walk?.folders ?: 0)
                                running -> walk?.note() ?: "Looking on this ${lib.deviceNoun}…"
                                else -> walk?.note() ?: (counted(here.size, "find") + " on this ${lib.deviceNoun}")
                            }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                            if (running) TextButton(onClick = { stoppedFor = q }) { EuLabel("Stop") }
                            else if (halted) TextButton(onClick = { stoppedFor = null }) { EuLabel("Search again") }
                        }
                    }
                }
                items(here, key = { "w" + it.loc.root + "|" + it.loc.path }) { i ->
                    val parent = parentOf(i.loc)
                    Row(Modifier.fillMaxWidth().then(lib.dragSource(copyOnly = false) { listOf(i) }).clickable { if (i.isDir) onBrowse(i.loc) else openOrPick(lib, i) }
                        .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        ItemThumb(lib, i, 40.dp)
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(i.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(listOfNotNull(parent?.let { lib.pathOf(it) ?: lib.label(it) }, if (i.isDir) null else humanSize(i.size)).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (parent != null && !i.isDir) IconButton(onClick = { onBrowse(parent) }) {
                            Icon(Icons.Outlined.Folder, "Show in its folder", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
                if (lists.isNotEmpty() && walking) item { Section("In your devices' folder lists") }
                items(lists, key = { it.source.deviceId + it.source.uid + it.entry.path }) { p ->
                    EntryRow(p.entry, sub = "${p.source.deviceName} · ${p.source.name}${if (p.entry.parent.isNotEmpty()) " › " + p.entry.parent.replace("/", " › ") else ""}",
                        onClick = { onPlace(p) })
                }
                if (here.isEmpty() && lists.isEmpty() && !running) item {
                    Quiet(when {
                        walking && q.length >= 2 -> "Nothing called that on this ${lib.deviceNoun}" + (if (lib.recordConnected) ", nor in your other devices' folder lists." else ".")
                        roots.isNotEmpty() -> "Type one more letter to search this ${lib.deviceNoun}."
                        else -> "Nothing called that in your tracked folders."
                    })
                }
                // limited mode is said where it bites: the search could only look in the folders that were added
                if (lib.fullAccess == false && !running) item {
                    Column {
                        Quiet(if (roots.isEmpty()) "eufiles can only search folders you've added, and none is added yet."
                            else "Only the folders you added were searched: eufiles can't see the rest of this ${lib.deviceNoun} without all-files access.")
                        TextButton(onClick = { lib.requestFullAccess() }, modifier = Modifier.padding(horizontal = 8.dp)) { EuLabel("Allow access to all files") }
                    }
                }
                item { Spacer(Modifier.height(32.dp)) }
            }
            return@Column
        }
        // starting from what was there last time, so a return home lays out as it was left before the fresh look lands
        val recent by produceState(lastRecent, lib.browseVersion, lib.fullAccess) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { lib.recent(12) }.getOrDefault(emptyList()) }
            lastRecent = value
        }
        // RETURNING HOME (Back from a room, a folder) finds it where it was left (Jim, 2026-11-18: "back again snaps to top of eufiles home")
        // — the same scroll while home is arranged, so what was on screen stays on screen
        val homeScroll = rememberScrollState(memory[0])
        androidx.compose.runtime.DisposableEffect(Unit) { onDispose { memory[0] = homeScroll.value } }
        // how tall each tile stands as drawn: arranging shows the tiles at that very size (HomeGrid.kt)
        val homeHeights = remember { androidx.compose.runtime.mutableStateMapOf<String, Int>() }
        // HOME'S TILES (HomeLayout): the parts below in this order, each the full width, are the SUGGESTED arrangement —
        // home as it has always been. The person moves, resizes and removes them, and adds a tile for any folder or file.
        val cells = prefs.homeCells
        // one tile's content, drawn the same whether home is looked at or arranged
        val homeFace: @Composable (String, FolderLayout.Cell) -> Unit = { key, cell -> when (HomeLayout.Part.of(key)) {
            // ── recent: the files you were just in (Files by Google's first strip) ──
            HomeLayout.Part.RECENT -> if (recent.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { Section("Recent") }
                    TextButton(onClick = onRecent, modifier = Modifier.padding(top = 12.dp, end = 8.dp)) { EuLabel("See all") }
                }
                // while another app is choosing, a tap on a recent file hands it back (U67)
                RecentStrip(lib, recent) { openOrPick(lib, it) }
            }
            // ── this device: where things are, then what's tracked ──
            HomeLayout.Part.DEVICE -> {
            Section((if (lib.deviceNoun == "phone") "This phone" else "This computer") + " · " + lib.deviceName)
            // WITHOUT ALL-FILES ACCESS, SAID PLAINLY (U69): what the one permission buys and what the limited mode is —
            // not a single row that read like an optional extra while Recent, Downloads and the trash were silently absent.
            if (lib.fullAccess == false) {
                Card {
                    Text(if (lib.folders.isEmpty()) "eufiles can't see your files yet" else "Limited: only the folders you added",
                        style = MaterialTheme.typography.titleMedium)
                    Text("Android shows an app only what it is allowed to see. With all-files access eufiles is a whole file manager: " +
                        "Downloads, pictures and documents, Recent, and search across the ${lib.deviceNoun}.",
                        style = MaterialTheme.typography.bodyMedium)
                    Text("Without it, eufiles shows only folders you add one by one: no Recent, no Downloads. " +
                        "Either way eufiles has no internet.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    // the second button goes under the first where both do not fit: it was cut at a phone's width
                    @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { lib.requestFullAccess() }) { EuLabel("Allow access to all files") }
                        TextButton(onClick = { if (lib.usualPlaces.isEmpty()) onLink() else adding = true }) { EuLabel(if (lib.folders.isEmpty()) "Add one folder instead" else "Add a folder") }
                    }
                }
            }
            // the usual folders as tiles (Downloads, Pictures…) — the sidebar has them on a wide window
            // HOME FOLLOWS THE VIEW TOO (Jim, 2026-11-20: "the list/grid button does nothing on home"): tiles, or rows
            if (!wide && lib.quickPlaces.isNotEmpty()) PlacesAs(prefs.grid, lib.quickPlaces, onBrowse)
            lib.browseRoots.forEach { r -> androidx.compose.runtime.key("root" + r.loc + r.device) { RootRow(r, onEject = { lib.unmount(r) }) { onRoot(r) } } }
            val mine = lib.folders.map { f -> lib.localInventory(f.uid) ?: Inventory(
                com.eumeter.ui.files.core.InvSource(f.uid, f.name, me, lib.deviceName, f.provider, f.cloud, backup = f.backup, backedUpAt = f.backedUpAt), emptyList()) }
            mine.forEach { inv -> androidx.compose.runtime.key("me" + inv.source.uid) { SourceRow(inv) { onOpenFolder(me, inv.source.uid) } } }
            Box {
                NavRow(Icons.Outlined.Add, "Add a folder", null, accent = true) {
                    if (lib.usualPlaces.isEmpty()) onLink() else adding = true
                }
                DropdownMenu(expanded = adding, onDismissRequest = { adding = false }) {
                    com.eumeter.look.EuMenuItem(text = { Text("Your ${lib.deviceNoun}'s usual folders") }, onClick = { adding = false; onPhone() })
                    com.eumeter.look.EuMenuItem(text = { Text("Any folder…") }, onClick = { adding = false; onLink() })
                }
            }
            }
            // ── every file of a kind (Files by Google's categories) ──
            HomeLayout.Part.KINDS -> if (!wide && lib.categories.isNotEmpty()) { Section("By kind"); PlacesAs(prefs.grid, lib.categories, onBrowse) }
            // ── starred ── (the side list has it on a wide window)
            HomeLayout.Part.STARRED -> if (!wide && prefs.starred.isNotEmpty()) NavRow(Icons.Outlined.Star, "Starred", "%,d".format(prefs.starred.size), onClick = onStarred)
            // ── bookmarks ──
            HomeLayout.Part.BOOKMARKS -> if (!wide && prefs.bookmarks.isNotEmpty()) {
                Section("Bookmarks")
                prefs.bookmarks.forEach { b -> androidx.compose.runtime.key("bm" + b.loc) { NavRow(Icons.Outlined.Bookmark, b.label, null) { onBrowse(b.loc) } } }
            }
            // ── eumeter: its RECORD, as eumeter models it (RecordScreen) — home, cabinets, rooms, tidy up ──
            HomeLayout.Part.RECORD -> if (lib.recordAccess != null) {
                val m by produceState(com.eumeter.ui.files.core.RecordMap.last, lib.browseVersion, lib.recordConnected) {
                    value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        lib.recordAccess?.let { a -> runCatching { com.eumeter.ui.files.core.RecordMap.load(a) }.getOrNull() } } ?: value
                }
                Column {
                    Section("eumeter")
                    NavRow(Icons.Outlined.Inventory2, "Your record",
                        // what stands on home itself, not all that is buried below it (its page's details have the whole)
                        m?.let { r -> com.eumeter.ui.files.core.RecordNav.holds(r, com.eumeter.ui.files.core.RecordNav.TOP).words() } ?: "Home, cabinets, rooms: everything in it",
                        onClick = onRecord)
                }
            }
            // ── every other device ──
            HomeLayout.Part.OTHERS -> {
            for (dev in cat.devices.filter { it.id != me }) androidx.compose.runtime.key(dev.id) {
                DeviceHeader(dev.name, "seen ${ago(dev.lastSeen)}", onReport = { onReport(dev.id) })
                dev.sources.forEach { inv -> androidx.compose.runtime.key(inv.source.uid) { SourceRow(inv) { onOpenFolder(dev.id, inv.source.uid) } } }
            }
            if (!lib.recordConnected) {
                Section("Your other devices")
                // eumeter on this device: one row, one consent (it says where its folder is). Otherwise: find the folder by hand.
                if (lib.eumeterHere) NavRow(Icons.Outlined.Devices, "Connect eumeter's folder",
                    "eumeter is on this ${lib.deviceNoun}: allow once, and each device lists its folders there", accent = true, onClick = onConnectRecord)
                else NavRow(Icons.Outlined.Devices, "Connect your eumeter folder",
                    "Each device lists its folders there (names and sizes, never contents), so you see what's where", accent = true, onClick = onConnectRecord)
            }
            }
            // ── a shortcut: a folder or file the person put here ──
            null -> prefs.homePins.firstOrNull { HomeLayout.pinKey(it.loc) == key }?.let { pin -> HomePin(lib, pin, cell.rowSpan, onBrowse, onNewTab) }
            } }
        // HOME BEING ARRANGED: home itself, every tile where and as large as it is, in eumeter's edit mode (HomeGrid.kt)
        if (arranging) { ArrangeHome(lib, prefs, homeUndo, onDone = { arranging = false }, heights = homeHeights, scroll = homeScroll, face = homeFace); return@Column }
        Box(Modifier.fillMaxSize()) {
        // A HOLD ARRANGES wherever home has no other use for it (ui-core arrangeOnHold; docs/GRID_PRINCIPLE.md): the
        // space under and between the tiles, headings, a tile's own padding — not a row, a chip or a button (they take the press)
        // (a right click nothing on it takes: home's own menu, on a computer)
        menuAt?.let { at -> Box(Modifier.absoluteOffset { androidx.compose.ui.unit.IntOffset(at.x.toInt(), at.y.toInt()) }) {
            DropdownMenu(expanded = true, onDismissRequest = { menuAt = null }) { homeMenu(true) { menuAt = null } } } }
        Column(Modifier.fillMaxSize().onRightClick { if (lib.deviceNoun != "phone") menuAt = it }.verticalScroll(homeScroll).arrangeOnHold(rightClick = lib.deviceNoun == "phone") { searching = false; query = ""; arranging = true }) {
            HomeTiles(cells, homeHeights, homeFace)
            Spacer(Modifier.fillMaxWidth().height(160.dp))
        }
        EdgeBar(homeScroll)
        // an arranging step can still be taken back after Done (ten seconds, eumeter's chip)
        homeUndo.current?.let { u -> Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp)) {
            com.eumeter.ui.grid.UndoChip(u.label, onClick = { homeUndo.take() }, onDismiss = { homeUndo.dismiss() }) } }
        }
    }
}

/** Home's recent strip as last seen (this run), its first frame on a return. */
private var lastRecent: List<Item> = emptyList()

/** One row of a list that goes somewhere: icon, title, a quiet second line. */
@Composable
internal fun NavRow(icon: ImageVector, title: String, sub: String?, accent: Boolean = false, trailing: @Composable () -> Unit = {}, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = if (accent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (accent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            sub?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        trailing()
    }
}

@Composable
internal fun Card(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(16.dp).background(MaterialTheme.colorScheme.surfaceVariant, EuShapes.Card).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }
}

@Composable
internal fun Quiet(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))

@Composable
private fun DeviceHeader(name: String, sub: String?, onReport: () -> Unit) {
    // A device is a section like any other — its name as the head — with "if lost" a quiet word beside it.
    Column(Modifier.fillMaxWidth().padding(top = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(name + (sub?.let { "  ·  $it" } ?: ""), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            TextButton(onClick = onReport) { EuLabel("If lost…", style = MaterialTheme.typography.labelMedium) }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    }
}

@Composable
private fun SourceRow(inv: Inventory, onClick: () -> Unit) {
    val s = inv.source
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (s.cloudBacked) Icons.Outlined.Cloud else Icons.Outlined.Folder, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(s.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOf(s.provider, counted(inv.hereCount, "item"), humanSize(inv.totalBytes)).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FolderMarks(s)
    }
}

/** A folder's keeping, at a glance: its provider's cloud, the eumeter backup, or (quietly) that it's only here. */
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
        // distinct by SHAPE first, and by tone in eumeter's warm palette: cloud warm white, backup amber,
        // another device muted — never several yellows side by side. ONLY HERE IS MUTED TOO, NOT RED:
        // it is the ordinary state of most files on a phone, and an error-red "!" down every row
        // read as a list of faults. Red stays for the "If lost" report, where the loss is the subject.
        MarkKind.CLOUD -> Triple(Icons.Outlined.Cloud, MaterialTheme.colorScheme.onSurface, "Kept in ${label ?: "the cloud"}")
        MarkKind.BACKUP -> Triple(Icons.Outlined.Backup, MaterialTheme.colorScheme.primary, "In your eumeter backup")
        MarkKind.BACKUP_PENDING -> Triple(Icons.Outlined.Backup, MaterialTheme.colorScheme.onSurfaceVariant, "Backup not finished yet")
        MarkKind.DEVICE -> Triple(Icons.Outlined.Devices, MaterialTheme.colorScheme.onSurfaceVariant, "Also on ${label ?: "another device"}")
        MarkKind.ONLY_HERE -> Triple(Icons.Outlined.ErrorOutline, MaterialTheme.colorScheme.onSurfaceVariant, "Only here, not kept anywhere else")
    }
    Icon(icon, contentDescription = desc, tint = tint, modifier = Modifier.size(16.dp))
}

// ── one folder (any device) ─────────────────────────────────────────────────

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun FolderScreen(lib: FilesHost, prefs: UiPrefs, s: Screen.Folder, onBack: () -> Unit, onDir: (String) -> Unit, onUp: (String) -> Unit, memory: IntArray,
                         onCopyMove: (Op) -> Unit, onRecover: () -> Unit, onConnectRecord: () -> Unit) {
    val local = if (s.deviceId == lib.deviceId) lib.localInventory(s.uid) else null
    val inv = local ?: lib.catalog.inventories.firstOrNull { it.source.deviceId == s.deviceId && it.source.uid == s.uid }
    if (inv == null) { TopBar("Folder", onBack = onBack); Quiet("This folder isn't listed any more."); return }
    val nodes = remember(inv, s.dir) { Tree.children(inv, s.dir) }
    val conflicts = remember(inv) { com.eumeter.ui.files.core.ConflictCopies.inInventory(inv) }
    var sheetFor by remember { mutableStateOf<InvEntry?>(null) }
    var infoFor by remember { mutableStateOf<InvEntry?>(null) }
    var renaming by remember { mutableStateOf<InvEntry?>(null) }
    // to the trash with Undo, as everywhere (GentleDelete.kt); from a folder kept by a cloud it goes on every device, and comes back there too
    val deleter = rememberDeleter(lib, prefs)
    ForGoodDialog(deleter)
    var backupSheet by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val removed by produceState(emptyList<KeptCopy>(), inv.source.uid, inv.source.backedUpAt) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { lib.removedInBackup(s.deviceId, s.uid) }.getOrDefault(emptyList()) }
    }
    fun openBackup(e: InvEntry) = lib.openBackup(s.deviceId, s.uid, e)
    Column(Modifier.fillMaxSize()) {
        // the bar's arrow: up a folder; from the folder's top, back to where it was opened from
        TopBar(inv.source.name, "${inv.source.deviceName} · ${inv.source.provider}" + if (local == null) " · as of ${ago(inv.source.indexedAt)}" else "",
            onBack = { if (s.dir.isEmpty()) onBack() else onUp(s.dir.substringBeforeLast('/', "")) }, up = s.dir.isNotEmpty())
        // the backup is eusync's to carry: offered only with eusync here, or to a folder whose backup is already on (to turn it off)
        val offerBackup = local != null && (lib.eusyncHere || inv.source.backup)
        KeptStrip(inv.source, isLocal = local != null, offerBackup = offerBackup, eusync = lib.eusyncHere) { if (offerBackup) backupSheet = true }
        if (removed.isNotEmpty()) Text(counted(removed.size, "deleted file") + (if (removed.size == 1) " is" else " are") + " still in the backup: recover…",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.fillMaxWidth().clickable(onClick = onRecover).padding(horizontal = 16.dp, vertical = 8.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { if (s.dir.isNotEmpty()) onUp("") }) { EuLabel(inv.source.name) }
            for ((name, path) in Tree.crumbs(s.dir)) { Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant); TextButton(onClick = { if (path != s.dir) onUp(path) }) { EuLabel(name) } }
        }
        HorizontalDivider()
        // returning to this folder finds it where it was left
        val list = remember { androidx.compose.foundation.lazy.LazyListState(memory[0], memory[1]) }
        androidx.compose.runtime.DisposableEffect(Unit) { onDispose { memory[0] = list.firstVisibleItemIndex; memory[1] = list.firstVisibleItemScrollOffset } }
        BarLazyColumn(Modifier.fillMaxSize(), state = list) {
            if (nodes.isEmpty() && inv.entries.isEmpty() && local != null) item { Quiet("Still reading this folder…") }
            items(nodes, key = { it.entry.path }) { n ->
                val e = n.entry
                val locs = if (e.isDir) emptyList() else lib.catalog.locations(inv, e)
                val conflictOf = conflicts[e.path]
                val excluded = inv.source.backup && inv.source.excluded(e.path)
                val sub = if (e.isDir) counted(n.here, "item") + " · " + humanSize(n.bytes) + if (excluded && inv.source.backupExcluded.contains(e.path)) " · not backed up" else ""
                    else listOfNotNull(humanSize(e.size), e.modified.takeIf { it > 0 }?.let { date(it) },
                        conflictOf?.let { "conflict copy of ${it.substringAfterLast('/')}" }).joinToString(" · ")
                EntryRow(e, sub, marks = { if (!e.isDir) FileMarks(locs, inv.source) }, onClick = {
                    when {
                        e.isDir -> onDir(e.path)
                        local != null -> if (lib.isReady(s.uid)) lib.open(s.uid, e) else lib.problem = "Still reading this folder. Try again in a moment."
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
            if (!inBackup) Text("Only its name and size are known here: it isn't backed up" + (if (lib.eusyncHere) " with eusync" else "") + ", so there's no copy to open.",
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
            if (!e.isDir) action(if (lib.canOpenWith) "Open with…" else "Open", ready) { lib.openWith(s.uid, e) }
            if (!e.isDir && lib.canShare) action("Share", ready) { lib.share(s.uid, e) }
            action("Copy to…", ready) { onCopyMove(Op(false, s.uid, e)) }
            action("Move to…", ready) { onCopyMove(Op(true, s.uid, e)) }
            action("Rename", ready) { renaming = e }
            if (inv.source.backup && (e.path in inv.source.backupExcluded || !inv.source.excluded(e.path))) {
                // per folder AND per file (Jim: choices down to the single file)
                val out = e.path in inv.source.backupExcluded
                val what = if (e.isDir) "folder" else "file"
                action(if (out) "Back up this $what again" else "Don't back up this $what") { lib.toggleExcluded(s.uid, e.path) }
            }
            if (!e.isDir) action("Where is it kept?") { infoFor = e }
            action("Delete", ready) { lib.itemOf(Catalog.Place(inv, e))?.let { deleter.delete(listOf(it.copy(isDir = e.isDir))) } ?: run { lib.problem = "“${e.name}” isn't there any more." } }
            Spacer(Modifier.height(24.dp))
        }
    }
    infoFor?.let { e -> InfoDialog(lib, inv, e) { infoFor = null } }
    if (backupSheet && local != null) BackupSheet(lib, local, onConnectRecord) { backupSheet = false }
    renaming?.let { e ->
        var name by remember(e) { mutableStateOf(e.name) }
        com.eumeter.look.EuFieldBox(onDismissRequest = { renaming = null }, title = "Rename",
            content = { _ -> com.eumeter.look.EuOutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true) },
            confirmButton = { TextButton(enabled = name.isNotBlank() && name != e.name, onClick = {
                renaming = null
                lib.rename(s.uid, e, name.trim())
            }) { EuLabel("Rename") } },
            dismissButton = { TextButton(onClick = { renaming = null }) { EuLabel("Cancel") } })
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EntryRow(e: InvEntry, sub: String, onClick: () -> Unit, onLongClick: (() -> Unit)? = null, marks: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick)
        .padding(start = 16.dp, end = if (onLongClick != null) 4.dp else 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(iconFor(e), null, tint = if (e.isDir) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(e.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        marks()
        // THE ROW'S ⋮ (FAMILY_UI §11; U64): what the long press opens, behind a door that can be seen
        if (onLongClick != null) IconButton(onClick = onLongClick, modifier = Modifier.padding(start = 4.dp).size(40.dp)) {
            Icon(Icons.Outlined.MoreVert, "More for ${e.name}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * A file's marks: one per place it's kept. "Only here" shows only where it
 * says something — a file left out of a folder that IS kept (backed up, or in
 * a cloud). In a folder kept nowhere every file is only here: that is the
 * folder's fact, said once on the folder, and its rows stay plain.
 */
@Composable
internal fun FileMarks(locs: List<Catalog.Location>, folder: com.eumeter.ui.files.core.InvSource) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (locs.isEmpty() && (folder.backup || folder.cloudBacked)) Mark(MarkKind.ONLY_HERE, null)
        locs.forEach { l -> when (l) {
            is Catalog.Location.Cloud -> Mark(MarkKind.CLOUD, l.provider)
            is Catalog.Location.Backup -> Mark(MarkKind.BACKUP, null)
            is Catalog.Location.Device -> Mark(MarkKind.DEVICE, l.name)
        } }
    }
}

/** Under a folder's title: where its files are kept, in words, with the marks. Tap (this device) to change backup. */
@Composable
private fun KeptStrip(s: com.eumeter.ui.files.core.InvSource, isLocal: Boolean, offerBackup: Boolean, eusync: Boolean, onTap: () -> Unit) {
    val words = buildList {
        if (s.cloudBacked) add("kept in ${s.provider}")
        if (s.backup) add(if (s.backedUpAt > 0) "backed up${if (eusync) " with eusync" else ""} ${ago(s.backedUpAt)}" else "backup starting")
        if (isEmpty()) add(if (isLocal) "only on this device, not backed up" else "only on ${s.deviceName}, not backed up")
    }
    Row(Modifier.fillMaxWidth().clickable(enabled = offerBackup, onClick = onTap).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        FolderMarks(s)
        Spacer(Modifier.width(8.dp))
        Text(words.joinToString(" · ").replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        if (offerBackup) Text("Backup…", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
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
                "${f.provider} already keeps these files: they survive losing this ${lib.deviceNoun}, and they're on every device where ${f.provider} is set up. " +
                    "Back up with eusync only if you want them on a device without ${f.provider}."
            else
                "These files are only on this ${lib.deviceNoun}. If it's lost or broken, they're gone. Backing up keeps a copy in your eumeter folder, " +
                    "and eusync carries it to your other devices.",
                style = MaterialTheme.typography.bodyMedium)
            Text(counted(l.fileCount, "file") + " · " + humanSize(l.totalBytes) +
                if (f.backup) " · ${if (f.backedUpAt > 0) "last backed up ${ago(f.backedUpAt)}" else "first backup not finished"}" else "",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!lib.recordConnected) {
                Text("Connect your eumeter folder first: that's where the copy goes.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                FilledTonalButton(onClick = { onDismiss(); onConnectRecord() }) { EuLabel("Connect eumeter folder") }
            } else Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Back up with eusync", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                EuSwitch(checked = f.backup, onCheckedChange = { on -> if (on) confirming = true else lib.setBackup(f.uid, false) })
            }
            if (f.backup) {
                Text("New and changed files are copied each time eufiles looks. A changed file keeps its previous copy; a deleted file's copy is never removed, so you can recover it.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FilledTonalButton(onClick = { onDismiss(); lib.refresh() }) { EuLabel("Back up now") }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    if (confirming) AlertDialog(onDismissRequest = { confirming = false },
        title = { Text("Back up %s?".format(humanSize(l.totalBytes))) },
        text = { Text("eufiles copies ${counted(l.fileCount, "file")} into your eumeter folder. ${if (l.fileCount == 1) "It takes" else "They take"} that much space there, in your eusync storage, and on each device eusync carries the eumeter folder to. Turning it off later keeps what was already copied.") },
        // filled (FAMILY_UI §10): the last press before a whole folder is copied into the eumeter folder
        confirmButton = { Button(onClick = { confirming = false; lib.setBackup(f.uid, true) }) { EuLabel("Back up") } },
        dismissButton = { TextButton(onClick = { confirming = false }) { EuLabel("Cancel") } })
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
                if (locs.isEmpty()) Text("Only here, not kept anywhere else.")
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
    }, confirmButton = { TextButton(onClick = onDismiss) { EuLabel("Done") } })
}

// ── if this device were lost ────────────────────────────────────────────────

@Composable
private fun ReportScreen(lib: FilesHost, deviceId: String, onBack: () -> Unit, onFile: (Inventory, InvEntry) -> Unit) {
    val r = remember(lib.catalog, deviceId) { lib.catalog.report(deviceId) }
    if (r == null) { TopBar("If lost", onBack = onBack); Quiet("Nothing is listed for this device yet."); return }
    BarLazyColumn(Modifier.fillMaxSize()) {
        item { TopBar("If ${r.device.name} were lost", "listed ${ago(r.device.lastSeen)}", onBack = onBack) }
        item {
            Card {
                Text(counted(r.safeFiles, "file") + " · ${humanSize(r.safeBytes)} would be safe", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                Text("kept by a cloud service, in your eumeter backup, or found on another device", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Text(counted(r.onlyHereFiles, "file") + " · ${humanSize(r.onlyHereBytes)} only there", style = MaterialTheme.typography.titleMedium,
                    color = if (r.onlyHereFiles > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                Text(if (r.onlyHereFiles == 1) "this exists nowhere else that eufiles can see" else if (r.onlyHereFiles > 0) "these exist nowhere else that eufiles can see" else "nothing would be lost",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        for (sr in r.sources) {
            item {
                val s = sr.inventory.source
                Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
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
private fun PickScreen(lib: FilesHost, s: Screen.Pick, onBack: () -> Unit, onNavigate: (Screen.Pick) -> Unit, onUp: (Screen.Pick) -> Unit, onDone: () -> Unit) {
    val verb = if (s.op.move) "Move" else if (s.op.fromBackup) "Restore" else "Copy"
    Column(Modifier.fillMaxSize()) {
        TopBar("$verb “${s.op.entry.name}”", if (s.uid == null) "Choose a folder on this device" else lib.folders.firstOrNull { it.uid == s.uid }?.name, onBack = {
            if (s.uid == null) onBack() else if (s.dir.isEmpty()) onUp(s.copy(uid = null)) else onUp(s.copy(dir = s.dir.substringBeforeLast('/', "")))
        }, up = s.uid != null && s.dir.isNotEmpty())
        if (s.uid == null) {
            BarLazyColumn(Modifier.weight(1f)) {
                items(lib.folders.mapNotNull { lib.localInventory(it.uid) }, key = { it.source.uid }) { l -> SourceRow(l) { onNavigate(s.copy(uid = l.source.uid, dir = "")) } }
            }
            return@Column
        }
        val target = lib.localInventory(s.uid) ?: return@Column
        val dirs = remember(target, s.dir) { Tree.children(target, s.dir).filter { it.entry.isDir } }
        if (s.dir.isNotEmpty()) Text(s.dir.replace("/", " › "), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))
        BarLazyColumn(Modifier.weight(1f)) {
            if (dirs.isEmpty()) item { Quiet("No folders inside: this is the place, or go back.") }
            items(dirs, key = { it.entry.path }) { n -> EntryRow(n.entry, counted(n.here, "item"), onClick = { onNavigate(s.copy(dir = n.entry.path)) }) }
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
        ) { EuLabel(when { intoItself -> "Can't put a folder inside itself"; src.move && sameSpot -> "It's already here"; else -> "$verb here" }) }
    }
}

// ── settings ────────────────────────────────────────────────────────────────

@Composable
private fun SettingsScreen(lib: FilesHost, prefs: UiPrefs, onBack: () -> Unit, onConnectRecord: () -> Unit, onLink: () -> Unit, onMarks: () -> Unit) {
    var name by remember { mutableStateOf(lib.deviceName) }
    var removing by remember { mutableStateOf<FolderInfo?>(null) }
    var renaming by remember { mutableStateOf<FolderInfo?>(null) }
    // SETTINGS, ORGANISED (FAM-6, eu-look EuSettings): two groups under a search, each its own page. Every section and
    // row is the one that stood in the single column before: none removed, none renamed. Back asks the pages first.
    val pages = com.eumeter.look.rememberEuSettingsState()
    ScreenBack(if (pages.open != null) BackStep.CLOSE_OVERLAY else if (pages.query.isNotEmpty()) BackStep.LEAVE_SEARCH else null) { pages.back() }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val gap = @Composable { androidx.compose.foundation.layout.Spacer(Modifier.height(20.dp)) }
    val groups = listOf(
        com.eumeter.look.EuSettingsGroup(
            "folders", "Folders and devices", "Linked folders, the eumeter folder, this device's name.", Icons.Outlined.Folder,
            listOf(
                com.eumeter.look.EuSetting("Linked folders", "cloud unlink rename back up eusync hidden"),
                com.eumeter.look.EuSetting("Link a folder", "add"),
                com.eumeter.look.EuSetting("What the marks mean", "icons"),
                com.eumeter.look.EuSetting("eumeter folder", "record connect change"),
                com.eumeter.look.EuSetting("This device", "name shown on your other devices"),
            ),
        ) {
            com.eumeter.look.EuSettingAnchor("Linked folders", "Link a folder", "What the marks mean") {
                com.eumeter.look.EuSection("Linked folders")
                for (f in lib.folders) androidx.compose.runtime.key(f.uid) {
                    Column(Modifier.padding(vertical = 6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).clickable { renaming = f }) {
                                Text(f.name, style = MaterialTheme.typography.bodyLarge)
                                Text(f.provider, style = MaterialTheme.typography.bodySmall, color = muted)
                            }
                            TextButton(onClick = { removing = f }) { EuLabel("Unlink") }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Kept in the cloud by its app", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            EuSwitch(checked = f.cloud, onCheckedChange = { c -> lib.editFolder(f.uid) { it.copy(cloud = c) } })
                        }
                        if (lib.eusyncHere || f.backup) Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Back up with eusync", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            Text(if (f.backup) "On" else "Off", style = MaterialTheme.typography.bodyMedium, color = muted)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Show hidden files", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            EuSwitch(checked = f.showHidden, onCheckedChange = { c -> lib.editFolder(f.uid) { it.copy(showHidden = c) } })
                        }
                    }
                }
                FilledTonalButton(onClick = onLink, modifier = Modifier.padding(vertical = 4.dp)) { EuLabel("Link a folder") }
                TextButton(onClick = onMarks, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) { EuLabel("What the marks mean") }
            }
            gap()
            com.eumeter.look.EuSettingAnchor("eumeter folder") {
                com.eumeter.look.EuSection("eumeter folder")
                Text(if (!lib.recordConnected) "Not connected: this device's folders are listed only here."
                    else if (lib.eusyncHere) "Connected: each device lists its folders there, and eusync carries the lists."
                    else "Connected: this device lists its folders there.",
                    style = MaterialTheme.typography.bodyMedium, color = muted)
                // eumeter on this device: its own folder in one step; any other folder stays possible
                // the section's act while nothing is connected (tonal); once connected, changing it is the lesser act (FAMILY_UI §10)
                if (lib.eumeterHere) {
                    if (!lib.recordConnected) FilledTonalButton(onClick = { lib.connectEumeter() }) { EuLabel("Connect eumeter's folder") }
                    else TextButton(onClick = { lib.connectEumeter() }) { EuLabel("Connect eumeter's folder again") }
                    TextButton(onClick = onConnectRecord) { EuLabel("Choose another folder…") }
                } else if (!lib.recordConnected) FilledTonalButton(onClick = onConnectRecord) { EuLabel("Connect") }
                else TextButton(onClick = onConnectRecord) { EuLabel("Change") }
            }
            gap()
            com.eumeter.look.EuSettingAnchor("This device") {
                com.eumeter.look.EuSection("This device")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    com.eumeter.look.EuOutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("Shown on your other devices as") }, modifier = Modifier.weight(1f))
                    TextButton(enabled = name.isNotBlank() && name != lib.deviceName, onClick = { lib.renameDevice(name) }) { EuLabel("Save") }
                }
            }
            gap()
            Text("eufiles has no internet access. Dropbox, Drive and servers reach it as folders their own apps keep in sync; " +
                (if (lib.eusyncHere) "the lists of what's where travel with your eumeter folder through eusync. "
                else "the lists of what's where are kept in your eumeter folder. ") +
                "Files themselves never leave their folder unless you copy or move them.",
                style = MaterialTheme.typography.bodySmall, color = muted)
        },
        com.eumeter.look.EuSettingsGroup(
            "browsing", "Appearance and browsing", "Theme and tones, hidden files, list or grid, the order.", Icons.Outlined.Image,
            listOf(
                com.eumeter.look.EuSetting("Theme", "dark light appearance"),
                com.eumeter.look.EuSetting(com.eumeter.look.EuTones.LABEL, "colour day seasons"),
                com.eumeter.look.EuSetting("Show hidden files", "dot"),
                com.eumeter.look.EuSetting("View", "list grid icons"),
                *(if (lib.deviceNoun == "phone") emptyArray() else arrayOf(
                    com.eumeter.look.EuSetting("Open files with a double click", "single one two mouse"),
                    com.eumeter.look.EuSetting("Open folders with a double click", "single one two mouse"),
                    com.eumeter.look.EuSetting("Reopen last time's tabs", "remember restore start"))),
                com.eumeter.look.EuSetting("Sort by", "order name date size"),
            ),
        ) {
            // this app's own tones switch (eu-look EuTones; kept per app, eumeter may set it for all)
            com.eumeter.look.EuSettingAnchor("Theme", com.eumeter.look.EuTones.LABEL) {
                com.eumeter.look.EuSection("Appearance")
                com.eumeter.look.EuThemeRow(device = lib.deviceNoun)
                com.eumeter.look.EuTonesRow()
            }
            gap()
            // ONE CLICK OR TWO, files and folders apart (ClickRules); a computer's. A double click always opens, either way.
            if (lib.deviceNoun != "phone") {
                com.eumeter.look.EuSettingAnchor("Open files with a double click", "Open folders with a double click", "Reopen last time's tabs") {
                    com.eumeter.look.EuSection("Opening")
                    com.eumeter.look.EuSwitchRow("Open files with a double click", prefs.twoForFiles, { prefs.chooseTwoForFiles(it) }, about = "Off: one click opens a file. On: one click selects it")
                    com.eumeter.look.EuSwitchRow("Open folders with a double click", prefs.twoForFolders, { prefs.chooseTwoForFolders(it) }, about = "Off: one click opens a folder. On: one click selects it")
                    // LAST TIME'S TABS: not opened again unless asked for here (Jim, 2026-12-21)
                    if (lib.keepsTabs) com.eumeter.look.EuSwitchRow("Reopen last time's tabs", prefs.reopenTabs, { prefs.chooseReopenTabs(it) }, about = "Off: eufiles starts on the folder asked for, or on its home")
                }
                gap()
            }
            // IN GNOME FILES' PLACE: off until turned on, and back as it was when turned off
            lib.systemRole?.let { role ->
                var on by remember { mutableStateOf(role.on) }
                var said by remember { mutableStateOf("") }
                com.eumeter.look.EuSettingAnchor("This computer's file manager") {
                    com.eumeter.look.EuSection("This computer's file manager")
                    val roleScope = androidx.compose.runtime.rememberCoroutineScope()
                    var busy by remember { mutableStateOf(false) }
                    com.eumeter.look.EuSwitchRow("Open folders for other programs", on, { want -> busy = true; on = want
                        roleScope.launch { val w = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { role.turn(want) }; said = w; on = role.on; busy = false } },
                        enabled = !busy,
                        about = "Folders other programs open, and their “Show in folder”, come to eufiles instead of GNOME's Files. Off puts GNOME's Files back")
                    if (said.isNotEmpty()) SelectionContainer { Text(said, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp)) }
                    // THE FILE CHOOSER OF OTHER PROGRAMS (Jim, 2026-12-27: "attach window opened by some apps still
                    // brings up nautilus"): a switch of its own, needing nothing of the one above
                    lib.chooserRole?.let { chooser ->
                        var chooserOn by remember { mutableStateOf(chooser.on) }
                        var chooserSaid by remember { mutableStateOf("") }
                        var chooserBusy by remember { mutableStateOf(false) }
                        com.eumeter.look.EuSwitchRow("Choose files for other programs", chooserOn, { want -> chooserBusy = true; chooserOn = want
                            roleScope.launch { val w = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { chooser.turn(want) }; chooserSaid = w; chooserOn = chooser.on; chooserBusy = false } },
                            enabled = !chooserBusy,
                            about = "A browser's upload or another program's attach, when it asks the desktop for a file, opens eufiles' chooser instead of GNOME's. From the next login. Off puts GNOME's back")
                        if (chooserSaid.isNotEmpty()) SelectionContainer { Text(chooserSaid, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp)) }
                    }
                }
                gap()
            }
            // HOW FOLDERS ARE SHOWN — the same choices the gear on Home and a folder's own strip change
            com.eumeter.look.EuSettingAnchor("Show hidden files", "View", "Sort by") {
                com.eumeter.look.EuSection("Browsing")
                com.eumeter.look.EuSwitchRow("Show hidden files", prefs.showHidden, { prefs.chooseHidden(it) }, about = "Names that start with a dot")
                // the family's settings rows (FileSort → eu-look): the view's glyphs, the order with its arrow — never the words
                com.eumeter.look.EuViewRow(listView = !prefs.grid, onChange = { list -> prefs.chooseGrid(!list) }, about = "For every folder you haven't set yourself")
                com.eumeter.look.EuSortRow(FileSort.current(prefs), FileSort.KEYS, onSort = { FileSort.choose(prefs, it) })
            }
        },
    )
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().onPreviewKeyEvent { e ->
        e.type == KeyEventType.KeyDown && e.key == Key.Escape && pages.back()
    }) {
        com.eumeter.look.EuSettingsPages(groups, pages, onBack)
    }
    removing?.let { f ->
        AlertDialog(onDismissRequest = { removing = null }, title = { Text("Unlink “${f.name}”?") },
            text = { Text("eufiles stops listing it, here and on your other devices. The folder and its files stay exactly where they are.") },
            confirmButton = { TextButton(onClick = { removing = null; lib.unlink(f.uid) }) { EuLabel("Unlink") } },
            dismissButton = { TextButton(onClick = { removing = null }) { EuLabel("Cancel") } })
    }
    renaming?.let { f ->
        var n by remember(f) { mutableStateOf(f.name) }
        com.eumeter.look.EuFieldBox(onDismissRequest = { renaming = null }, title = "Name this folder",
            content = { _ -> com.eumeter.look.EuOutlinedTextField(value = n, onValueChange = { n = it }, singleLine = true) },
            confirmButton = { TextButton(enabled = n.isNotBlank(), onClick = { renaming = null; lib.editFolder(f.uid) { it.copy(name = n.trim()) } }) { EuLabel("Save") } },
            dismissButton = { TextButton(onClick = { renaming = null }) { EuLabel("Cancel") } })
    }
}

@Composable
internal fun Section(title: String) = Column(Modifier.fillMaxWidth().padding(top = 16.dp)) {
    // eumeter's section head: small, bold, muted, over a hairline (CabinetSearchView.SectionHead)
    Text(title, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
}

// ── words for times ─────────────────────────────────────────────────────────

internal fun ago(ms: Long): String {
    if (ms <= 0) return "never"
    val d = System.currentTimeMillis() - ms
    // the clock hidden (EuClock): under a day, an age is the hour; "today" stands for it
    if (d < 86_400_000 && com.eumeter.look.EuClock.hidden) return "today"
    return when {
        d < 90_000 -> "just now"
        d < 3_600_000 -> "${d / 60_000} min ago"
        d < 86_400_000 -> "${d / 3_600_000} h ago"
        d < 2 * 86_400_000L -> "1 day ago"
        d < 14 * 86_400_000L -> "${d / 86_400_000} days ago"
        else -> date(ms)
    }
}

internal fun date(ms: Long): String = com.eumeter.common.EuDate.date(ms)
/** A date with its time of day ("2026/11/24 14:05"); the date alone while the family hides the clock. */
internal fun dateTime(ms: Long): String = com.eumeter.look.EuClock.fullDate(ms, timeFmt.format(java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault())))
private val timeFmt = java.time.format.DateTimeFormatter.ofPattern("HH:mm")

/** eufiles wears the family look — see com.eumeter.look.EuFamilyTheme. */
val EufilesDark get() = com.eumeter.look.EuFamilyTheme.dark
val EufilesLight get() = com.eumeter.look.EuFamilyTheme.light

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
    // A LINK MUST SHOW. One of the listed places turns to "Linked" in its row.
    // Any other folder (Something else…, or the picker walked elsewhere) has
    // no row here to show it — so go back home, where the new folder is.
    val count = lib.folders.size
    val listed = lib.usualPlaces.count { lib.isPlaceLinked(it) }
    val before = remember { intArrayOf(count, listed) }
    LaunchedEffect(count, listed) {
        val elsewhere = count > before[0] && listed == before[1]
        before[0] = count; before[1] = listed
        if (elsewhere) onBack()
    }
    BarLazyColumn(Modifier.fillMaxSize()) {
        item { TopBar("Your ${lib.deviceNoun}'s folders", "Link the ones you want eufiles to know about", onBack = onBack) }
        item { Quiet("Each opens the folder picker right on that folder: choose it and allow access. Only what you link is listed; hidden technical files are left out.") }
        items(lib.usualPlaces, key = { it.id }) { p ->
            val done = lib.isPlaceLinked(p)
            Row(Modifier.fillMaxWidth().clickable(enabled = !done) { lib.link(p) }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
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
            Row(Modifier.fillMaxWidth().clickable { lib.link(null) }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Add, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text("Something else…", style = MaterialTheme.typography.bodyLarge)
                    Text(if (lib.deviceNoun == "phone") "an SD card, a folder inside Download, or a Dropbox / Drive folder" else "any folder, including your Dropbox or Drive folder",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (lib.deviceNoun == "phone") item { Quiet("Android doesn't let any app link the whole phone or the Download folder itself: link the folders inside Download you care about.") }
    }
}

// ── recover deleted files from the backup ───────────────────────────────────

@Composable
private fun RecoverScreen(lib: FilesHost, s: Screen.Recover, onBack: () -> Unit, onRestore: (Op) -> Unit) {
    val removed by produceState<List<KeptCopy>?>(null, s) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { lib.removedInBackup(s.deviceId, s.uid) }.getOrDefault(emptyList()) }
    }
    val name = lib.catalog.inventories.firstOrNull { it.source.deviceId == s.deviceId && it.source.uid == s.uid }?.source?.name ?: "this folder"
    BarLazyColumn(Modifier.fillMaxSize()) {
        item { TopBar("Deleted from $name", "Their last copies are still in the eumeter backup", onBack = onBack) }
        val list = removed
        if (list == null) item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp)) }
        else if (list.isEmpty()) item { Quiet("Nothing deleted is waiting here.") }
        else items(list, key = { it.path }) { k ->
            val e = InvEntry(k.path, false, k.size, k.modified)
            EntryRow(e, "deleted ${ago(k.removedAt)} · ${humanSize(k.size)}${if (e.parent.isNotEmpty()) " · " + e.parent.replace("/", " › ") else ""}",
                onClick = { onRestore(Op(false, s.uid, e, fromDevice = s.deviceId)) })
        }
        item { Quiet("Tap a file to restore a copy into any folder on this device.") }
        if (!list.isNullOrEmpty()) item {
            var asking by remember { mutableStateOf(false) }
            TextButton(onClick = { asking = true }, modifier = Modifier.padding(horizontal = 12.dp)) { EuLabel("Clear these from the backup…", color = MaterialTheme.colorScheme.error) }
            if (asking) AlertDialog(onDismissRequest = { asking = false },
                title = { Text("Clear ${counted(list.size, "deleted file")}?") },
                text = { Text(if (list.size == 1) "Its last copy is removed from the eumeter backup on every device. It can't be recovered after this."
                    else "Their last copies are removed from the eumeter backup on every device. They can't be recovered after this.") },
                confirmButton = { TextButton(onClick = { asking = false; lib.clearRemoved(s.deviceId, s.uid); onBack() }) { EuLabel("Clear", color = MaterialTheme.colorScheme.error) } },
                dismissButton = { TextButton(onClick = { asking = false }) { EuLabel("Keep them") } })
        }
    }
}

// ── what the marks mean ─────────────────────────────────────────────────────

@Composable
private fun MarksScreen(eusync: Boolean, onBack: () -> Unit) {
    @Composable fun line(kind: MarkKind, title: String, body: String) = Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
        Box(Modifier.padding(top = 2.dp)) { Mark(kind, null) }
        Spacer(Modifier.width(14.dp))
        Column { Text(title, style = MaterialTheme.typography.bodyLarge); Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    BarLazyColumn(Modifier.fillMaxSize()) {
        item { TopBar("What the marks mean", onBack = onBack) }
        item { Quiet("Every file and folder shows where it's kept: one mark per place, so a file can have several.") }
        item { line(MarkKind.CLOUD, "Kept by a cloud service", "Dropbox, Google Drive and the like keep it: it survives losing this device, and it's on every device where that app is set up." + (if (eusync) " No eusync backup needed, unless you want it on a device without that app." else "")) }
        item { line(MarkKind.BACKUP, "In your eumeter backup", "eufiles copied it into your eumeter folder" + (if (eusync) " and eusync carries it to your other devices" else "") + ". Deleted or changed files keep their earlier copies, so accidents can be undone.") }
        item { line(MarkKind.BACKUP_PENDING, "Backup not finished", "Backup is on, but the first copy hasn't completed yet.") }
        item { line(MarkKind.DEVICE, "Also on another device", "The same file (same name and size) is listed on another of your devices.") }
        item { line(MarkKind.ONLY_HERE, "Only here", "Not kept anywhere else eufiles can see. If this device is lost, so is this." + (if (eusync) " Turn on “Back up with eusync” for its folder to keep a copy." else "") + " Shown on a folder kept nowhere else, and on a file left out of a folder that is kept, not on every file of a folder that is only here.") }
        item { Spacer(Modifier.height(32.dp)) }
    }
}

/**
 * eumeter's folder as FILES — the raw view behind the record navigator's ⋮ ›
 * Files: the folder by path where eufiles can reach it that way (so every
 * file's role is known, RecordParts), else eumeter's readable-copies view.
 */
internal fun recordFilesLoc(lib: FilesHost): Loc? = when {
    lib.recordAccess == null -> null
    lib.recordPath != null -> Loc("fs", lib.recordPath!!)
    else -> Loc("eumeter:", "")
}

/** Home's usual places and kinds: as tiles in the grid view, as rows in the list view. */
@Composable
private fun PlacesAs(grid: Boolean, places: List<BrowseRoot>, onBrowse: (Loc) -> Unit) {
    if (grid) PlaceTiles(places, onBrowse)
    else Column { places.forEach { r -> NavRow(rootIcon(r.kind), r.label, r.note.ifBlank { null }) { onBrowse(r.loc) } } }
}
