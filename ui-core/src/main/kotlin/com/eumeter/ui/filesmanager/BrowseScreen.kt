package com.eumeter.ui.filesmanager

import androidx.compose.foundation.layout.heightIn
import com.eumeter.look.EuDeleteIcon
import com.eumeter.look.EuLabel
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.eumeter.ui.files.FileKinds
import com.eumeter.ui.files.counted
import com.eumeter.ui.files.humanSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What Copy / Cut picked up, waiting to be pasted. */
data class Clip(val items: List<Item>, val move: Boolean)


/** A place's contents, whichever kind of place it is. */
internal suspend fun listAny(lib: FilesHost, loc: Loc, showHidden: Boolean): List<Item> =
    if (Virtual.isVirtual(loc)) Virtual.list(lib, loc) else lib.list(loc, showHidden)

private fun keyOf(i: Item) = i.loc.root + "|" + i.loc.path

/** [name] inside the folder [dir], in the folder's own kind of path. */
internal fun childLoc(dir: Loc, name: String) = Loc(dir.root, if (dir.path.isEmpty()) name else dir.path.trimEnd('/') + "/" + name)

/** A right-click: on an item (or the empty space), where the pointer was. */
private data class Ctx(val item: Item?, val at: Offset)

/**
 * BROWSE — any folder, live: the file manager's main screen. Checked
 * 2026-11-15 against the usual file managers (Nautilus, Dolphin; Files by
 * Google, Material Files) so the expected things are where people reach:
 * list or grid with pictures, sort, hidden files, search here and below,
 * right-click menus, Ctrl/Shift-click, the keyboard (arrows, Enter, F2,
 * Delete, Ctrl+C/X/V/A, Ctrl+L to type a path, Alt+Up/Backspace for the
 * folder above, typing a name jumps to it), new folder / new file, rename,
 * delete to trash, copy path, bookmarks, terminal here — and, inside a
 * tracked folder, the marks saying where each file is kept. Follows changes
 * made elsewhere while open.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BrowseScreen(lib: FilesHost, prefs: UiPrefs, loc: Loc, clip: Clip?, onClip: (Clip?) -> Unit,
                          /** A crumb, Alt+Up, Backspace: UP to that folder (back to it when it is in the history). */
                          onUp: (Loc?) -> Unit,
                          /** The bar's arrow: BACK, the history (docs/EUFILES_RECORD_OPS.md §7.2). */
                          onBack: () -> Unit = {},
                          /** The first crumb: eufiles' top, one tap from anywhere. */
                          onHome: () -> Unit = {},
                          /** Where the jump that led here landed: the crumbs start there ("Pictures › 2024"). */
                          landing: Loc? = null,
                          /** Into a folder: a step forward. */
                          onOpen: (Loc) -> Unit, onArchive: (Item) -> Unit = {},
                          onNewTab: ((Loc) -> Unit)? = null, split: (() -> Unit)? = null, splitOn: Boolean = false,
                          /** Where this folder was scrolled to when it was left (list index, offset, grid index, offset). */
                          memory: IntArray = IntArray(4),
                          /** The pane Back speaks to (the other half of a split leaves it alone). */
                          active: Boolean = true) {
    // eumeter's places sort by HOME'S ORDER unless the person chose otherwise (FileSort.currentFor)
    val sortNow = FileSort.currentFor(prefs, loc)
    val sort = sortNow.key
    val descending = !sortNow.ascending
    val showHidden = prefs.showHidden
    var selected by remember(loc) { mutableStateOf(setOf<String>()) }
    var anchor by remember(loc) { mutableStateOf<String?>(null) }
    var cursor by remember(loc) { mutableIntStateOf(-1) }
    var kbd by remember { mutableStateOf(false) }
    var ctx by remember { mutableStateOf<Ctx?>(null) }
    var pressAt by remember { mutableStateOf(Offset.Zero) }
    val mods = remember { BooleanArray(2) }     // ctrl, shift — at the last press
    var sortMenu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf<String?>(null) }
    var targets by remember { mutableStateOf<List<Item>>(emptyList()) }
    var searching by remember(loc) { mutableStateOf(false) }
    var query by remember(loc) { mutableStateOf("") }
    var deep by remember(loc) { mutableStateOf(false) }
    var editingPath by remember(loc) { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    var typed by remember { mutableStateOf("") }
    var typedAt by remember { mutableStateOf(0L) }
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val listState = rememberLazyListState()
    // the arranged grid's pages, each with its own scroll (ArrangedGrid: eumeter's pages), and its undo chip
    val gridScrolls = com.eumeter.ui.grid.rememberTileGridScrolls()
    var gridPage by remember { mutableIntStateOf(memory[3]) }
    val gridUndo = com.eumeter.ui.grid.rememberGridUndo()
    val density = androidx.compose.ui.platform.LocalDensity.current
    // LIST OR GRID, PER FOLDER (2026-11-18), and the grid's arrangement: stored only once someone changes them
    val gridOn = prefs.gridFor(loc)
    var arranging by remember(loc) { mutableStateOf(false) }

    // the listing — reloads keep the old one on screen until the new one is in
    var listing by remember(loc, showHidden) { mutableStateOf<Result<List<Item>>?>(null) }
    LaunchedEffect(loc, showHidden, lib.browseVersion, tick) {
        listing = withContext(Dispatchers.IO) { runCatching { listAny(lib, loc, showHidden) } }
    }
    // RETURNING TO A FOLDER (Back, or up to the one you came from) finds it where it was left
    var restored by remember { mutableStateOf(false) }
    LaunchedEffect(listing) {
        if (!restored && listing?.getOrNull() != null) {
            restored = true
            if (memory[0] > 0 || memory[1] > 0) runCatching { listState.scrollToItem(memory[0], memory[1]) }
            if (memory[2] > 0) runCatching { gridScrolls.of(memory[3]).scrollTo(memory[2]) }
        }
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            if (restored) {
                memory[0] = listState.firstVisibleItemIndex; memory[1] = listState.firstVisibleItemScrollOffset
                memory[2] = gridScrolls.of(gridPage).value; memory[3] = gridPage
            }
        }
    }
    // changes made elsewhere (a download landing, another app saving): look again
    LaunchedEffect(loc) {
        var last = withContext(Dispatchers.IO) { runCatching { lib.changeStamp(loc) }.getOrNull() } ?: return@LaunchedEffect
        while (true) {
            delay(2000)
            val now = withContext(Dispatchers.IO) { runCatching { lib.changeStamp(loc) }.getOrNull() }
            if (now != null && now != last) { last = now; tick++ }
        }
    }
    // eumeter's cabinets/rooms and other devices' folders are shown, never changed here
    val readOnly = Virtual.isVirtual(loc)
    // a COLLECTION (every image on the phone…): its files can be acted on, but it isn't a folder to put things in
    val collection = loc.root.startsWith("cat:")
    // ...and eumeter's parts of its folder take nothing new (its cabinet folders and the folder's top do)
    val fixed = readOnly || collection || RecordRoles.closedFolder(lib, loc)
    // where this folder sits: the crumbs, and the folder above it (none above a top folder: there the arrow leads Home)
    val crumbs = if (readOnly) Virtual.crumbs(lib, loc) else lib.crumbs(loc)
    var wholePath by remember(loc) { mutableStateOf(false) }
    val shownCrumbs = anchoredCrumbs<Loc>(crumbs, landing, wholePath)

    // BACK, by the rule (NavStack.kt): what lies over the screen, then the selection, then the search —
    // and only then (not handled here) the screen before this one.
    val step = backStep(overlay = editingPath || arranging, selecting = selected.isNotEmpty(), searching = searching)
    ScreenBack(step, active) {
        when (step) {
            BackStep.CLOSE_OVERLAY -> { editingPath = false; arranging = false }
            BackStep.LEAVE_SELECTION -> selected = emptySet()
            BackStep.LEAVE_SEARCH -> { searching = false; query = "" }
            else -> {}
        }
    }
    val items = remember(listing, sort, descending) {
        val l = listing?.getOrNull().orEmpty()
        val by: Comparator<Item> = when (sort) {
            SortBy.NAME -> compareBy { it.name.lowercase() }
            SortBy.DATE -> compareBy { it.modified }
            SortBy.SIZE -> compareBy { it.size }
            SortBy.KIND -> compareBy({ FileKinds.of(it.name, it.mime).ordinal }, { it.name.lowercase() })
            SortBy.HOME -> compareBy { 0 }
        }
        // HOME'S ORDER is the listing's own (Virtual.homeOrder): things, cabinets and rooms mixed as home mixes them
        if (sort == SortBy.HOME) (if (descending) l.reversed() else l)
        // folders always first; the chosen order within each
        else l.sortedWith(compareBy<Item> { !it.isDir }.then(if (descending) by.reversed() else by))
    }

    // SEARCH: this folder as you type; with "Include subfolders", everything below it
    val q = query.trim()
    var deepHits by remember(loc) { mutableStateOf<List<Item>>(emptyList()) }
    var deepNote by remember(loc) { mutableStateOf<String?>(null) }
    val deepOn = searching && deep && q.length >= 2
    LaunchedEffect(q, deepOn, showHidden) {
        deepHits = emptyList(); deepNote = null
        if (!deepOn) return@LaunchedEffect
        delay(250)
        deepNote = "Looking…"
        withContext(Dispatchers.IO) {
            val queue = ArrayDeque(listOf(loc)); val found = mutableListOf<Item>(); var dirs = 0
            while (queue.isNotEmpty() && dirs < 20_000 && found.size < 500) {
                ensureActive()
                val d = queue.removeFirst(); dirs++
                for (k in runCatching { listAny(lib, d, showHidden) }.getOrDefault(emptyList())) {
                    if (k.name.contains(q, ignoreCase = true)) found += k
                    if (k.isDir) queue += k.loc
                }
                if (dirs % 25 == 0) { deepHits = found.toList(); deepNote = "Looked in %,d folders…".format(dirs) }
            }
            deepHits = found.toList()
            deepNote = if (queue.isEmpty()) null else "Stopped after %,d folders — search from a folder further down for more.".format(dirs)
        }
    }
    val shown = when {
        deepOn -> deepHits
        searching && q.isNotEmpty() -> items.filter { it.name.contains(q, ignoreCase = true) }
        else -> items
    }
    val chosen = shown.filter { keyOf(it) in selected }

    // THE ARRANGEMENT (FolderLayout): arranged tiles at their cells, the rest flowing in the sort order. A search
    // (or a collection, or a search below) shows only some things, so it flows plainly and can't be arranged.
    val canArrange = gridOn && !searching && !collection
    val arranged = remember(loc, prefs.folderVersion) { prefs.arrangementOf(loc) }
    val placed = remember(shown, arranged, canArrange) { FolderLayout.place(shown.map { it.name }, if (canArrange) arranged else emptyMap()) }
    if (!canArrange && arranging) arranging = false

    // EUMETER'S PARTS (RecordRoles, docs/EUFILES_RECORD_OPS.md): inside eumeter's folder, or its own view of cabinets and
    // rooms, each thing's role — what eumeter knows it as, and so what eufiles may do to it or ask eumeter to do.
    val inRecord = RecordRoles.inRecord(lib, loc)
    val roles by produceState(emptyMap<String, RecordRole>(), listing, inRecord) {
        value = if (!inRecord) emptyMap() else withContext(Dispatchers.IO) {
            runCatching { RecordRoles.of(lib, loc, listing?.getOrNull().orEmpty()) }.getOrDefault(emptyMap()) }
    }
    val folderRole by produceState<RecordRole?>(null, loc, listing, inRecord) {
        value = if (!inRecord) null else withContext(Dispatchers.IO) { runCatching { RecordRoles.ofFolder(lib, loc) }.getOrNull() }
    }
    // what this eumeter takes from eufiles (asked only here, never for an ordinary folder)
    val offers by produceState(emptySet<String>(), loc, inRecord) {
        value = if (!inRecord) emptySet() else withContext(Dispatchers.IO) { runCatching { lib.eumeterOffers() }.getOrDefault(emptySet()) }
    }
    fun eumeters(i: Item) = RecordRoles.eumeters(lib, i)
    /** Cut moves files away: never eumeter's (copying them elsewhere is harmless). */
    fun cutOk(t: List<Item>): Boolean {
        val bad = t.filter(::eumeters)
        if (bad.isNotEmpty()) lib.problem = (if (bad.size == 1) "“${bad[0].name}” is" else counted(bad.size, "item") + " are") +
            " eumeter's — moving it would break eumeter's record. Copy it instead, or change it in eumeter."
        return bad.isEmpty()
    }
    fun editInEumeter(n: com.eumeter.ui.files.core.RecordRefs.NoteRef) = lib.openInEumeter(com.eumeter.ui.files.core.EumeterAsks.noteLink(n.uid, n.name))

    // the marks, inside a tracked folder
    val spot = if (readOnly) null else lib.trackedSpot(loc)
    val vspot = if (readOnly) Virtual.spot(lib, loc) else null
    val inv = vspot?.first ?: spot?.let { lib.localInventory(it.first) }
    val relHere = vspot?.second ?: spot?.second
    val byPath = remember(inv) { inv?.entries?.associateBy { it.path }.orEmpty() }
    fun entryOf(i: Item) = if (parentOf(i.loc) != loc && !readOnly) null else relHere?.let { rel -> byPath[if (rel.isEmpty()) i.name else "$rel/${i.name}"] }

    // ── what the actions do ──
    fun openIt(i: Item) = when {
        i.isDir -> onOpen(i.loc)
        readOnly -> Virtual.open(lib, i)
        lib.picking -> lib.pick(i)
        // A BOOK OPENS AS A BOOK: an .epub is a zip underneath, and a tap used to list its insides
        // (META-INF, OEBPS, mimetype) although the viewer reads it. Its menu still has "Look inside".
        lib.canOpenArchive(i) && !i.name.endsWith(".epub", ignoreCase = true) -> onArchive(i)
        else -> lib.openItem(i)
    }
    fun ask(what: String, t: List<Item>) { if (t.isNotEmpty() || what == "new" || what == "newfile" || what == "delete-here") { targets = t; asking = what } }
    fun pasteBlock(c: Clip): String? = when {
        c.items.any { it.isDir && (loc == it.loc || loc.root == it.loc.root && loc.path.startsWith(it.loc.path + "/")) } -> "Not into itself"
        c.move && c.items.all { parentOf(it.loc) == loc } -> "Already here"
        else -> null
    }
    fun pasteHere() {
        val c = clip ?: return; if (fixed || pasteBlock(c) != null) return
        // pasted = done with: the bar goes for a copy as for a move (the Undo bar is the answer; a stale "Copying…" bar read as unfinished)
        lib.paste(c.items, loc, c.move); onClip(null)
        // undoable when nothing here had the same name (else the copies were renamed and can't be told apart)
        val here = items.map { it.name }.toSet()
        if (c.items.none { it.name in here }) {
            val landed = c.items.map { it.copy(loc = childLoc(loc, it.name)) }
            val what = if (c.items.size == 1) "“${c.items[0].name}”" else counted(c.items.size, "item")
            if (c.move) prefs.did("Moved $what") { c.items.zip(landed).groupBy({ parentOf(it.first.loc) }, { it.second }).forEach { (from, l) -> if (from != null) lib.paste(l, from, true) } }
            else prefs.did("Copied $what") { lib.trashItems(landed) }
        }
    }
    fun trashWithUndo(t: List<Item>) {
        lib.trashItems(t)
        val bin = lib.trash
        if (bin != null && t.all { lib.pathOf(it.loc) != null }) prefs.did("Deleted " + if (t.size == 1) "“${t[0].name}”" else counted(t.size, "item")) {
            kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                val l = runCatching { bin.list() }.getOrDefault(emptyList())
                t.forEach { i -> l.filter { it.originalPath == i.loc.path }.maxByOrNull { it.deletedAt }?.let { lib.restoreFromTrash(it.id) } }
            }
        }
    }
    fun copyPaths(t: List<Item>) { t.mapNotNull { lib.pathOf(it.loc) }.takeIf { it.isNotEmpty() }?.let { clipboard.setText(AnnotatedString(it.joinToString("\n"))); lib.lastNote = if (it.size == 1) "Path copied" else counted(it.size, "path") + " copied" } }
    fun toggle(i: Item) { val k = keyOf(i); selected = if (k in selected) selected - k else selected + k; anchor = k }
    fun click(i: Item) {
        cursor = shown.indexOf(i)
        val (ctrl, shift) = mods[0] to mods[1]
        when {
            ctrl -> toggle(i)
            shift && anchor != null -> {
                val a = shown.indexOfFirst { keyOf(it) == anchor }.takeIf { it >= 0 } ?: cursor
                selected = selected + shown.subList(minOf(a, cursor), maxOf(a, cursor) + 1).map(::keyOf)
            }
            selected.isNotEmpty() -> toggle(i)
            else -> openIt(i)
        }
    }
    fun bringIntoView(i: Int) = scope.launch {
        if (gridOn) { shown.getOrNull(i)?.let { placed[it.name] }?.let { c ->
            if (c.page != gridPage) gridPage = c.page
            val sc = gridScrolls.of(c.page)
            val stride = with(density) { (GRID_ROW + GRID_GAP).toPx() }
            val top = (c.row * stride).toInt(); val bottom = ((c.row + c.rowSpan) * stride).toInt()
            if (top < sc.value || bottom > sc.value + sc.viewportSize) sc.scrollTo(maxOf(0, top - stride.toInt())) } }
        else { val v = listState.layoutInfo.visibleItemsInfo; if (v.size < 3 || i <= v.first().index || i >= v.last().index) listState.scrollToItem(maxOf(0, i - 2)) }
    }
    fun columns(): Int = if (!gridOn) 1 else FolderLayout.PER_ROW

    LaunchedEffect(loc, asking, searching, editingPath) { if (asking == null && !searching && !editingPath) runCatching { focus.requestFocus() } }

    Column(Modifier.fillMaxSize().focusRequester(focus).focusable().onKeyEvent { e ->
        if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
        val ctrl = e.isCtrlPressed || e.isMetaPressed; val shift = e.isShiftPressed; val alt = e.isAltPressed
        val cur = shown.getOrNull(cursor)
        val t = if (selected.isNotEmpty()) chosen else listOfNotNull(cur)
        fun move(to: Int) { if (shown.isEmpty()) return; kbd = true; cursor = to.coerceIn(0, shown.lastIndex)
            if (shift) selected = selected + keyOf(shown[cursor]); bringIntoView(cursor) }
        when {
            (alt && e.key == Key.DirectionUp) || (e.key == Key.Backspace && !ctrl) -> { parentOf(loc)?.let { onUp(it) }; parentOf(loc) != null }
            alt -> false
            e.key == Key.DirectionDown -> { move(if (cursor < 0) 0 else cursor + columns()); true }
            e.key == Key.DirectionUp -> { move(if (cursor < 0) 0 else cursor - columns()); true }
            e.key == Key.DirectionRight && gridOn -> { move(cursor + 1); true }
            e.key == Key.DirectionLeft && gridOn -> { move(cursor - 1); true }
            e.key == Key.MoveHome -> { move(0); true }
            e.key == Key.MoveEnd -> { move(shown.lastIndex); true }
            e.key == Key.PageDown -> { move(cursor + 10 * columns()); true }
            e.key == Key.PageUp -> { move(cursor - 10 * columns()); true }
            e.key == Key.Enter || e.key == Key.NumPadEnter -> { cur?.let(::openIt); cur != null }
            e.key == Key.Spacebar && cur != null && !ctrl -> { toggle(cur); true }
            e.key == Key.Escape -> when { arranging -> { arranging = false; true }; selected.isNotEmpty() -> { selected = emptySet(); true }; searching -> { searching = false; query = ""; true }; else -> false }
            ctrl && e.key == Key.A -> { selected = shown.map(::keyOf).toSet(); true }
            ctrl && e.key == Key.C && !readOnly -> { if (t.isNotEmpty()) { onClip(Clip(t, false)); lib.lastNote = "Copied — paste where it should go" }; true }
            ctrl && e.key == Key.X && !readOnly -> { if (t.isNotEmpty() && cutOk(t)) { onClip(Clip(t, true)); lib.lastNote = "Cut — paste where it should go" }; true }
            ctrl && e.key == Key.V -> { pasteHere(); true }
            e.key == Key.Delete && (!readOnly || inRecord) -> { ask("delete", t); true }
            e.key == Key.F3 && split != null -> { split(); true }
            e.key == Key.F2 && !readOnly -> { t.singleOrNull()?.let { if (eumeters(it)) cutOk(listOf(it)) else ask("rename", listOf(it)) }; true }
            ctrl && shift && e.key == Key.N && !fixed -> { ask("new", emptyList()); true }
            ctrl && e.key == Key.H -> { prefs.chooseHidden(!showHidden); true }
            ctrl && e.key == Key.F -> { searching = true; true }
            ctrl && e.key == Key.L -> { editingPath = lib.pathOf(loc) != null; true }
            e.key == Key.F5 || (ctrl && e.key == Key.R) -> { tick++; true }
            ctrl && e.key == Key.D -> { prefs.toggleBookmark(loc, lib.label(loc)); true }
            ctrl && e.key == Key.One -> { prefs.chooseGridFor(loc, false); arranging = false; true }
            ctrl && e.key == Key.Two -> { prefs.chooseGridFor(loc, true); true }
            ctrl && e.key == Key.I -> { if (t.size == 1) ask("details", t); true }
            !ctrl -> {
                // type a name to jump to it
                val c = e.utf16CodePoint
                if (c <= 32 || c == 127) false else {
                    val now = System.currentTimeMillis()
                    typed = (if (now - typedAt > 1000) "" else typed) + c.toChar(); typedAt = now
                    val at = shown.indexOfFirst { it.name.startsWith(typed, ignoreCase = true) }
                    if (at >= 0) { kbd = true; cursor = at; bringIntoView(at) }
                    true
                }
            }
            else -> false
        }
    }) {
        // ── the bar ──
        if (selected.isNotEmpty()) {
            // On a phone six icons squeezed the title into three lines ("1 / selec / ted"): a narrow bar keeps
            // Copy, Cut, Delete and ⋮, and Select all and Share move into the ⋮; the title never wraps.
            BoxWithConstraints(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer)) {
            val roomy = maxWidth >= 520.dp
            val selectAll = { selected = shown.map(::keyOf).toSet() }
            // the family's selection bar (eu-look EuSelectionBar): Close, "3 selected", the size picked, the actions
            com.eumeter.look.EuSelectionBar(selected.size, onClose = { selected = emptySet() },
                subtitle = chosen.filter { !it.isDir }.sumOf { it.size }.takeIf { it > 0 }?.let { humanSize(it) }) {
                if (roomy) IconButton(onClick = selectAll) { Icon(Icons.Outlined.SelectAll, "Select all") }
                if (!readOnly) {
                    IconButton(onClick = { onClip(Clip(chosen, move = false)); selected = emptySet() }) { Icon(Icons.Outlined.ContentCopy, "Copy") }
                    IconButton(onClick = { if (cutOk(chosen)) { onClip(Clip(chosen, move = true)); selected = emptySet() } }) { Icon(Icons.Outlined.ContentCut, "Cut") }
                    if (roomy && lib.canShare && chosen.none { it.isDir }) IconButton(onClick = { lib.shareItems(chosen) }) { Icon(Icons.Outlined.Share, "Share") }
                    IconButton(onClick = { ask("delete", chosen) }) { EuDeleteIcon("Delete") }
                } else if (inRecord && chosen.size == 1 && roles[keyOf(chosen[0])]?.ask?.first in offers) {
                    IconButton(onClick = { ask("delete", chosen) }) { EuDeleteIcon("Delete in eumeter") }
                }
                Box {
                    IconButton(onClick = { moreMenu = true }) { Icon(Icons.Outlined.MoreVert, "More") }
                    DropdownMenu(expanded = moreMenu, onDismissRequest = { moreMenu = false }) {
                        ItemMenu(lib, prefs, loc, chosen, readOnly, basics = false, spot = spot, roles = roles, offers = offers, close = { moreMenu = false },
                            open = ::openIt, onOpen = onOpen, onArchive = { selected = emptySet(); onArchive(it) },
                            ask = { w, t -> ask(w, t) }, clip = { c -> onClip(c); selected = emptySet() }, copyPaths = ::copyPaths,
                            done = { selected = emptySet() }, selectAll = selectAll.takeIf { !roomy }, share = !roomy)
                    }
                }
            }
            }
        } else {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                // THE BAR'S ARROW IS BACK, the history, as the system's Back is (2026-11-21): from the
                // drawer's Pictures it returns to where you jumped from, never up through storage › 0 › …;
                // going up is the crumbs' job
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
                Column(Modifier.weight(1f)) {
                    Text(if (readOnly) Virtual.label(lib, loc) else lib.label(loc), style = MaterialTheme.typography.titleLarge, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    listing?.getOrNull()?.let { l ->
                        Text(counted(l.size, "item") + (spot?.let { " · tracked" } ?: ""), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                val tint = MaterialTheme.colorScheme.onSurfaceVariant
                IconButton(onClick = { searching = !searching; if (!searching) query = "" }) {
                    Icon(if (searching) Icons.Outlined.Close else Icons.Outlined.Search, if (searching) "Close search" else "Search", tint = tint)
                }
                Box {
                    IconButton(onClick = { moreMenu = true }) { Icon(Icons.Outlined.MoreVert, "More", tint = tint) }
                    DropdownMenu(expanded = moreMenu, onDismissRequest = { moreMenu = false }) {
                        FolderMenu(lib, prefs, loc, fixed, spot, clip, ::pasteBlock, close = { moreMenu = false },
                            eumeterAsk = folderRole?.ask?.takeIf { it.first in offers }?.let { { ask("delete-here", emptyList()) } },
                            ask = { w -> ask(w, emptyList()) }, paste = ::pasteHere, selectAll = { selected = shown.map(::keyOf).toSet() },
                            refresh = { tick++ }, typePath = { editingPath = true }, copyPath = { lib.pathOf(loc)?.let { clipboard.setText(AnnotatedString(it)); lib.lastNote = "Path copied" } },
                            split = split, splitOn = splitOn, newTab = onNewTab?.let { f -> { f(loc) } },
                            arrange = if (canArrange && !arranging) ({ selected = emptySet(); arranging = true }) else null)
                    }
                }
            }
        }

        // ── where you are: crumbs, or a typed path ──
        if (editingPath) {
            var text by remember(loc) { mutableStateOf(TextFieldValue(lib.pathOf(loc).orEmpty(), TextRange(0, lib.pathOf(loc).orEmpty().length))) }
            val pf = remember { FocusRequester() }
            LaunchedEffect(Unit) { runCatching { pf.requestFocus() } }
            fun go() { val l = lib.locOfPath(text.text.trim()); if (l == null) lib.problem = "There's no folder at “${text.text.trim()}”." else { editingPath = false; if (l != loc) onOpen(l) } }
            OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true, label = { Text("Go to") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { go() }),
                trailingIcon = { IconButton(onClick = { editingPath = false }) { Icon(Icons.Outlined.Close, "Cancel") } },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).focusRequester(pf).onKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) false
                    else if (e.key == Key.Enter || e.key == Key.NumPadEnter) { go(); true }
                    else if (e.key == Key.Escape) { editingPath = false; true } else false
                })
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                CrumbRow<Loc>(shownCrumbs, here = loc, onTop = onHome, onMore = { wholePath = true }, onCrumb = { l -> onUp(l) },
                    modifier = Modifier.weight(1f, fill = false))
                // the empty end of the path is where you click to type one (as the desktop's file managers do)
                Spacer(Modifier.weight(1f).height(40.dp).then(if (lib.pathOf(loc) != null) Modifier.clickable { editingPath = true } else Modifier))
            }
        }
        if (readOnly && loc.root.startsWith("eumeter:")) Text("From eumeter — notes here are readable copies; “Edit in eumeter” opens the note itself.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))

        // ── search ──
        if (searching) {
            val sf = remember { FocusRequester() }
            LaunchedEffect(Unit) { runCatching { sf.requestFocus() } }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(value = query, onValueChange = { query = it }, singleLine = true,
                    placeholder = { Text(if (deep) "Search here and below" else "Search this folder") },
                    modifier = Modifier.weight(1f).focusRequester(sf))
                Spacer(Modifier.width(8.dp))
                FilterChip(selected = deep, onClick = { deep = !deep }, label = { EuLabel("Subfolders") })
            }
            deepNote?.takeIf { deepOn }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)) }
        } else {
            // ── sort and view: one quiet strip — the family's controls (FileSort → eu-look EuListControls) ──
            com.eumeter.look.EuListBar(sort = sortNow, keys = FileSort.keysFor(loc), onSort = { FileSort.chooseFor(prefs, loc, it) },
                modifier = Modifier.padding(horizontal = 8.dp),
                // list or grid, for THIS folder (the gear on eufiles' home sets what every other folder shows): its icon, never the word
                listView = !gridOn, onListView = { list -> prefs.chooseGridFor(loc, !list); arranging = false }) {
                // ARRANGING: eumeter's edit mode for this folder's grid, left by eumeter's Done (entered by a hold on
                // empty space, or ⋮ › Arrange tiles — eumeter's gear › Arrange tiles)
                if (canArrange && arranging) {
                    if (arranged.isNotEmpty()) TextButton(onClick = {
                        val before = arranged
                        prefs.arrange(loc, emptyMap()); prefs.did("Put back in order") { prefs.arrange(loc, before) }
                    }) { EuLabel("Put back in order", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    // eumeter's Done (HomeHeader's, the same component)
                    com.eumeter.ui.grid.EditDoneButton(onDone = { arranging = false })
                }
            }
        }

        // ── the clipboard, waiting to be pasted ──
        clip?.takeIf { !fixed }?.let { c ->
            val block = pasteBlock(c)
            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text((if (c.move) "Moving " else "Copying ") + if (c.items.size == 1) "“${c.items[0].name}”" else counted(c.items.size, "item"),
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                TextButton(onClick = { onClip(null) }) { EuLabel("Cancel") }
                FilledTonalButton(enabled = block == null, onClick = ::pasteHere) { EuLabel(block ?: "Paste here") }
            }
        }
        HorizontalDivider()

        // ── the contents ──
        val r = listing
        when {
            r == null -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp))
            r.isFailure -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(r.exceptionOrNull()?.message ?: "This folder can't be read.", color = MaterialTheme.colorScheme.error)
                if (lib.fullAccess == false) FilledTonalButton(onClick = { lib.requestFullAccess() }) { EuLabel("Allow access to all files") }
            }
            else -> Box(Modifier.fillMaxSize()
                .pointerInput(Unit) {
                    // every press: where (for a right-click menu) and with which keys held (Ctrl/Shift-click)
                    awaitPointerEventScope {
                        while (true) {
                            val e = awaitPointerEvent(PointerEventPass.Initial)
                            if (e.type == PointerEventType.Press) {
                                pressAt = e.changes.first().position
                                mods[0] = e.keyboardModifiers.isCtrlPressed || e.keyboardModifiers.isMetaPressed
                                mods[1] = e.keyboardModifiers.isShiftPressed
                                kbd = false
                            }
                        }
                    }
                }
                .pointerInput(Unit) {
                    // a right-click no item took: the folder's own menu
                    awaitPointerEventScope {
                        while (true) {
                            val e = awaitPointerEvent(PointerEventPass.Main)
                            if (e.type == PointerEventType.Press && e.buttons.isSecondaryPressed && e.changes.none { it.isConsumed }) {
                                e.changes.forEach { it.consume() }; ctx = Ctx(null, pressAt)
                            }
                        }
                    }
                }
                .then(if (fixed) Modifier else lib.dropTarget(loc))) {

                @Composable
                fun Modifier.itemInput(i: Item): Modifier = this
                    .pointerInput(i.loc) {
                        awaitPointerEventScope {
                            while (true) {
                                val e = awaitPointerEvent(PointerEventPass.Initial)
                                if (e.type == PointerEventType.Press && e.buttons.isTertiaryPressed && i.isDir && onNewTab != null) {
                                    e.changes.forEach { it.consume() }; onNewTab(i.loc)
                                } else if (e.type == PointerEventType.Press && e.buttons.isSecondaryPressed) {
                                    e.changes.forEach { it.consume() }
                                    if (keyOf(i) !in selected) selected = emptySet()
                                    cursor = shown.indexOf(i)
                                    ctx = Ctx(i, pressAt)
                                }
                            }
                        }
                    }
                    .then(if (readOnly) Modifier else lib.dragSource { if (keyOf(i) in selected) chosen else listOf(i) })
                    .combinedClickable(onClick = { click(i) }, onLongClick = { toggle(i) })

                val where: (Item) -> String? = { i -> when {
                    collection -> parentOf(i.loc)?.let { lib.label(it) }
                    !deepOn -> null
                    else -> parentOf(i.loc)?.let { p -> p.path.removePrefix(loc.path).trim('/').replace("/", " › ").ifEmpty { null } }
                } }
                if (shown.isEmpty() && searching && q.isNotEmpty() && deepNote == null) Quiet("Nothing called that " + if (deepOn) "here or below." else "in this folder.")
                if (gridOn) Column(Modifier.fillMaxSize()) {
                    ArrangedGrid(shown, ::keyOf, nameOf = { it.name }, placed = placed, arranging = arranging,
                        scrolls = gridScrolls, page = gridPage, onPage = { gridPage = it }, undo = gridUndo,
                        onPhone = lib.deviceNoun == "phone",
                        onArrange = { if (canArrange) { selected = emptySet(); arranging = true } },
                        onDone = { arranging = false },
                        onTileMenu = { i -> selected = emptySet(); cursor = shown.indexOf(i); ctx = Ctx(i, pressAt) },
                        onChange = { now, what, undoLabel ->
                            val before = arranged
                            // A MOVE IS WHAT THE GRID SHOWS CHANGING (Jim, 2026-11-20: "says moved when you didn't move it"):
                            // dropped back where it stood, the stored map may differ (the folder pinned as it stands) but
                            // nothing on screen does — then nothing is written and nothing is said.
                            if (FolderLayout.changes(shown.map { it.name }, before, now)) {
                                prefs.arrange(loc, now); prefs.did(what) { prefs.arrange(loc, before) }
                                // the same undo on eumeter's chip while arranging: it takes this change back, once
                                val mine = prefs.undos.lastOrNull()
                                gridUndo.offer(undoLabel) { if (mine != null && prefs.undos.lastOrNull() === mine) prefs.undoLast() }
                            }
                        }) { i ->
                        val idx = shown.indexOf(i)
                        val sel = keyOf(i) in selected
                        // a tile, as eumeter's: its own rounded ground on the grid
                        BoxWithConstraints(Modifier.fillMaxSize().clip(MaterialTheme.shapes.medium)
                            .background(when { sel -> MaterialTheme.colorScheme.secondaryContainer; kbd && idx == cursor -> MaterialTheme.colorScheme.surfaceVariant; else -> MaterialTheme.colorScheme.surfaceContainerHigh })
                            .then(if (arranging) Modifier else Modifier.itemInput(i)).padding(6.dp), contentAlignment = Alignment.Center) {
                            val small = maxHeight < 72.dp
                            val thumb = (if (small) minOf(maxHeight, maxWidth) else minOf(maxHeight - 34.dp, maxWidth)).coerceIn(16.dp, 96.dp)
                            if (small && maxWidth >= maxHeight * 2) Row(verticalAlignment = Alignment.CenterVertically) {
                                ItemThumb(lib, i, thumb, sel, iconSize = thumb * 0.6f)
                                Spacer(Modifier.width(6.dp))
                                Text(i.name, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            } else if (small) ItemThumb(lib, i, thumb, sel, iconSize = thumb * 0.6f)
                            else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                ItemThumb(lib, i, thumb, sel, iconSize = thumb * 0.6f)
                                Spacer(Modifier.height(4.dp))
                                Text(i.name, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                                where(i)?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            }
                        }
                    }
                } else LazyColumn(Modifier.fillMaxSize(), state = listState) {
                    itemsIndexed(shown, key = { _, i -> keyOf(i) }) { idx, i ->
                        val sel = keyOf(i) in selected
                        val e = entryOf(i)
                        Row(Modifier.fillMaxWidth()
                            .background(when { sel -> MaterialTheme.colorScheme.secondaryContainer; kbd && idx == cursor -> MaterialTheme.colorScheme.surfaceVariant; else -> MaterialTheme.colorScheme.background })
                            .itemInput(i).padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            ItemThumb(lib, i, 40.dp, sel)
                            Spacer(Modifier.width(16.dp))
                            Column(Modifier.weight(1f)) {
                                Text(i.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(listOfNotNull(
                                    where(i),
                                    if (i.isDir) i.children?.let { counted(it, "item") } else humanSize(i.size),
                                    i.modified.takeIf { it > 0 }?.let { date(it) },
                                ).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (prefs.isStarred(i.loc)) Icon(Icons.Outlined.Star, "Starred", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 8.dp).size(16.dp))
                            // a note's copy: straight to the note, in eumeter
                            roles[keyOf(i)]?.note?.takeIf { lib.canOpenInEumeter }?.let { n ->
                                IconButton(onClick = { editInEumeter(n) }) { Icon(Icons.Outlined.Edit, "Edit in eumeter", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                            }
                            if (e != null && inv != null && !e.isDir) FileMarks(lib.catalog.locations(inv, e), inv.source)
                        }
                    }
                    item { Spacer(Modifier.height(48.dp)) }
                }

                // the right-click menu, where the pointer was
                ctx?.let { c ->
                    Box(Modifier.offset { IntOffset(c.at.x.toInt(), c.at.y.toInt()) }) {
                        DropdownMenu(expanded = true, onDismissRequest = { ctx = null }) {
                            if (c.item == null) FolderMenu(lib, prefs, loc, fixed, spot, clip, ::pasteBlock, close = { ctx = null },
                                eumeterAsk = folderRole?.ask?.takeIf { it.first in offers }?.let { { ask("delete-here", emptyList()) } },
                                ask = { w -> ask(w, emptyList()) }, paste = ::pasteHere, selectAll = { selected = shown.map(::keyOf).toSet() },
                                refresh = { tick++ }, typePath = { editingPath = true },
                                copyPath = { lib.pathOf(loc)?.let { clipboard.setText(AnnotatedString(it)); lib.lastNote = "Path copied" } },
                                arrange = if (canArrange && !arranging) ({ selected = emptySet(); arranging = true }) else null)
                            else ItemMenu(lib, prefs, loc, if (keyOf(c.item) in selected) chosen else listOf(c.item), readOnly, basics = true, spot = spot,
                                roles = roles, offers = offers,
                                close = { ctx = null }, open = ::openIt, onOpen = onOpen, onArchive = onArchive, ask = { w, t -> ask(w, t) },
                                clip = { cl -> onClip(cl); selected = emptySet() }, copyPaths = ::copyPaths, done = { selected = emptySet() }, onNewTab = onNewTab)
                        }
                    }
                }
            }
        }
    }

    // ── the asks ──
    when (asking) {
        "new", "newfile" -> {
            val file = asking == "newfile"
            var name by remember(asking) { mutableStateOf(if (file) TextFieldValue("New document.txt", TextRange(0, 12)) else TextFieldValue("")) }
            NameDialog(if (file) "New file" else "New folder", name, { name = it }, if (file) "Make" else "Make",
                ok = name.text.isNotBlank() && '/' !in name.text, onDismiss = { asking = null }) {
                asking = null; val n = name.text.trim()
                // A name already here makes nothing — and an Undo offered for it would bin what was there before
                // (a linked folder hands back the existing one without a word). So: said, and nothing registered.
                val there = listing?.getOrNull().orEmpty().firstOrNull { it.name.equals(n, ignoreCase = true) }
                if (there != null) lib.problem = "“${there.name}” is already here."
                else {
                    if (file) lib.newFile(loc, n) else lib.newFolder(loc, n)
                    // a dot-name may be hidden from this listing, so its being new can't be known: no Undo for it
                    if (!n.startsWith(".")) prefs.did("Made “$n”") { lib.trashItems(listOf(Item(childLoc(loc, n), n, !file))) }
                }
            }
        }
        "rename" -> targets.singleOrNull()?.let { it0 ->
            // the name selected up to its extension, as file managers do
            val stem = if (it0.isDir) it0.name.length else it0.name.lastIndexOf('.').takeIf { it > 0 } ?: it0.name.length
            var name by remember(it0) { mutableStateOf(TextFieldValue(it0.name, TextRange(0, stem))) }
            NameDialog("Rename", name, { name = it }, "Rename", ok = name.text.isNotBlank() && name.text != it0.name && '/' !in name.text,
                onDismiss = { asking = null }) {
                asking = null; selected = emptySet(); val n = name.text.trim()
                // a taken name renames nothing: said, and no Undo that would act on the other file
                val taken = listing?.getOrNull().orEmpty().firstOrNull { it.loc != it0.loc && it.name.equals(n, ignoreCase = true) }
                if (taken != null) lib.problem = "“${taken.name}” is already here."
                else {
                    lib.renameItem(it0, n)
                    prefs.did("Renamed to “$n”") { lib.renameItem(it0.copy(loc = childLoc(parentOf(it0.loc) ?: loc, n), name = n), it0.name) }
                }
            }
        } ?: run { asking = null }
        "delete" -> {
            // EUMETER'S THINGS ARE NEVER DELETED AS FILES (docs/EUFILES_RECORD_OPS.md): a note, a cabinet, a room is
            // asked of eumeter; its machinery stays, and the dialog says why. The person's own files go as files.
            val own = targets.filter { !eumeters(it) }
            val theirs = targets.filter { eumeters(it) }
            when {
                theirs.isEmpty() -> {
                    val what = if (targets.size == 1) "“${targets[0].name}”" else counted(targets.size, "item")
                    // in eumeter's folder: what refers to it, and that the deletion travels
                    val extra = targets.mapNotNull { i -> RecordRoles.whereOf(lib, i)?.let { w ->
                        com.eumeter.ui.files.core.RecordParts.rawDeleteWords(w, roles[keyOf(i)]?.cabinetName, lib.eusyncHere) } }.filter { it.isNotEmpty() }.distinct()
                    AlertDialog(onDismissRequest = { asking = null }, title = { Text("Delete $what?") },
                        text = { Text((listOf(lib.deleteWords(targets)) + extra).joinToString("\n\n")) },
                        confirmButton = { TextButton(onClick = { asking = null; val c = targets; selected = emptySet(); trashWithUndo(c) }) {
                            EuLabel("Delete", color = MaterialTheme.colorScheme.error) } },
                        dismissButton = { TextButton(onClick = { asking = null }) { EuLabel("Cancel") } })
                }
                targets.size == 1 -> EumeterDeleteDialog(lib, targets[0], roles[keyOf(targets[0])], offers, scope, onDone = { asking = null; selected = emptySet() })
                else -> AlertDialog(onDismissRequest = { asking = null },
                    title = { Text(if (theirs.size == 1) "“${theirs[0].name}” is eumeter's" else counted(theirs.size, "item") + " are eumeter's") },
                    text = { Text("eumeter keeps " + (if (theirs.size == 1) "it" else "them") + " in its record, so eufiles doesn't delete " +
                        (if (theirs.size == 1) "it" else "them") + " as files" + (if (own.isEmpty()) " — choose one at a time to ask eumeter." else
                        ". The other " + counted(own.size, "item") + " can go: " + lib.deleteWords(own))) },
                    confirmButton = { if (own.isNotEmpty()) TextButton(onClick = { asking = null; selected = emptySet(); trashWithUndo(own) }) {
                        EuLabel("Delete the other " + own.size, color = MaterialTheme.colorScheme.error) } },
                    dismissButton = { TextButton(onClick = { asking = null }) { EuLabel(if (own.isEmpty()) "OK" else "Cancel") } })
            }
        }
        // this folder itself (a room's, a cabinet's): eumeter is asked
        "delete-here" -> EumeterDeleteDialog(lib, Item(loc, if (readOnly) Virtual.label(lib, loc) else lib.label(loc), true), folderRole, offers, scope,
            onDone = { asking = null })
        "zip" -> {
            val t = targets
            var name by remember { mutableStateOf(TextFieldValue((if (t.size == 1) t[0].name.substringBeforeLast('.').ifEmpty { t[0].name } else lib.label(loc)) + ".zip")) }
            NameDialog("Compress " + if (t.size == 1) "“${t[0].name}”" else counted(t.size, "item"), name, { name = it }, "Compress",
                ok = name.text.isNotBlank() && '/' !in name.text, onDismiss = { asking = null }) {
                asking = null; selected = emptySet(); val n = name.text.trim(); lib.compress(t, loc, if (n.endsWith(".zip", true)) n else "$n.zip")
            }
        }
        "details" -> targets.singleOrNull()?.let { i ->
            val e = entryOf(i)
            val path = lib.pathOf(i.loc)
            // a folder's size is worth the walk, off the main thread
            val inside by produceState<Pair<Int, Long>?>(null, i) {
                if (i.isDir) value = withContext(Dispatchers.IO) {
                    var files = 0; var bytes = 0L; var dirs = 0
                    val queue = ArrayDeque(listOf(i.loc))
                    while (queue.isNotEmpty() && dirs < 20_000) {
                        val d = queue.removeFirst(); dirs++
                        for (k in runCatching { listAny(lib, d, true) }.getOrDefault(emptyList())) { if (k.isDir) queue += k.loc else { files++; bytes += k.size } }
                    }
                    files to bytes
                }
            }
            AlertDialog(onDismissRequest = { asking = null }, title = { Text(i.name) }, text = {
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(path ?: lib.crumbs(i.loc).joinToString(" › ") { it.first }.ifEmpty { lib.label(i.loc) })
                        Text(listOfNotNull(if (i.isDir) "Folder" else FileKinds.of(i.name, i.mime).label,
                            if (i.isDir) inside?.let { (n, b) -> counted(n, "file") + " · " + humanSize(b) } ?: "counting…" else humanSize(i.size),
                            i.modified.takeIf { it > 0 }?.let { "changed " + date(it) }).joinToString(" · "),
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        i.mime?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        if (e != null && inv != null && !e.isDir) {
                            val locs = lib.catalog.locations(inv, e)
                            if (locs.isEmpty()) Text("Only here — not kept anywhere else.")
                            locs.forEach { l -> Text(when (l) {
                                is com.eumeter.ui.files.core.Catalog.Location.Cloud -> "Kept in ${l.provider}"
                                is com.eumeter.ui.files.core.Catalog.Location.Backup -> "In your eumeter backup"
                                is com.eumeter.ui.files.core.Catalog.Location.Device -> "Also on ${l.name}"
                            }) }
                        } else if (spot == null && !i.isDir && !readOnly) Text("Not in a tracked folder, so eufiles doesn't know of other copies.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }, confirmButton = { TextButton(onClick = { asking = null }) { EuLabel("Done") } },
                dismissButton = { if (path != null) TextButton(onClick = { copyPaths(listOf(i)) }) { EuLabel("Copy path") } })
        } ?: run { asking = null }
    }
}

/**
 * DELETE ONE OF EUMETER'S THINGS — eufiles never does it as files. A note, a
 * cabinet, a room: eumeter is asked ([FilesHost.askEumeter]) and comes forward
 * with its own confirmation. eumeter's machinery, or an eumeter that can't be
 * asked yet: the dialog says why it stays and where it is done instead.
 */
@Composable
private fun EumeterDeleteDialog(lib: FilesHost, item: Item, role: RecordRole?, offers: Set<String>, scope: kotlinx.coroutines.CoroutineScope, onDone: () -> Unit) {
    val ask = role?.ask
    val where = role?.where ?: RecordRoles.whereOf(lib, item)
    val what = when {
        role?.note != null -> "the note “${role.note.name}”"
        role?.cabinet != null -> "the cabinet “${role.cabinet.name}”"
        role?.roomUid != null -> "the room “${role.roomName ?: item.name}”"
        else -> "“${item.name}”"
    }
    if (ask != null && ask.first in offers) {
        val room = ask.first == com.eumeter.ui.files.core.EumeterAsks.DELETE_ROOM
        AlertDialog(onDismissRequest = onDone, title = { Text("Delete $what?") },
            text = { Text("eumeter keeps " + (if (room) "this room's whole record" else "this") + " in its record, so eumeter does the deleting — " +
                "it comes forward and asks you there, then removes it on every device the proper way." +
                if (room) "\n\nA room someone shared with you is left, not deleted." else "") },
            // filled (FAMILY_UI §10)? No: this press only asks eumeter; eumeter's own confirmation is the irreversible one
            confirmButton = { FilledTonalButton(onClick = {
                onDone()
                scope.launch {
                    val why = withContext(Dispatchers.IO) { runCatching { lib.askEumeter(ask.first, ask.second) }.getOrElse { it.message ?: "eumeter didn't answer." } }
                    if (why != null) lib.problem = why else lib.lastNote = "Asked eumeter — confirm there"
                }
            }) { EuLabel("Ask eumeter") } },
            dismissButton = { TextButton(onClick = onDone) { EuLabel("Cancel") } })
    } else {
        val why = when {
            ask != null -> "eumeter keeps $what in its record, so eumeter does the deleting. " +
                (if (lib.recordConnected) "This eumeter can't be asked from eufiles yet" + (if (lib.deviceNoun == "computer") " (or isn't running)" else "") +
                    " — delete it in eumeter." else "Delete it in eumeter.")
            where != null -> com.eumeter.ui.files.core.RecordParts.whyNot(where, lib.eusyncHere).ifEmpty { "eumeter keeps this." }
            else -> "eumeter keeps this in its record — change it in eumeter."
        }
        AlertDialog(onDismissRequest = onDone, title = { Text("“${item.name}” stays") }, text = { Text(why) },
            confirmButton = { TextButton(onClick = onDone) { EuLabel("OK") } })
    }
}

@Composable
private fun NameDialog(title: String, value: TextFieldValue, onValue: (TextFieldValue) -> Unit, verb: String, ok: Boolean, onDismiss: () -> Unit, onOk: () -> Unit) {
    val f = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { f.requestFocus() } }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) },
        text = { OutlinedTextField(value = value, onValueChange = onValue, singleLine = true, placeholder = { Text("Name") },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { if (ok) onOk() }),
            modifier = Modifier.focusRequester(f).onKeyEvent { e -> if (e.type == KeyEventType.KeyDown && (e.key == Key.Enter || e.key == Key.NumPadEnter) && ok) { onOk(); true } else false }) },
        confirmButton = { TextButton(enabled = ok, onClick = onOk) { EuLabel(verb) } },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } })
}

/** What can be done to [t] — the right-click menu, and the selection bar's ⋮ (where [basics] already sit as icons). */
@Composable
private fun ItemMenu(lib: FilesHost, prefs: UiPrefs, loc: Loc, t: List<Item>, readOnly: Boolean, basics: Boolean, spot: Pair<String, String>?,
                     /** What eumeter knows these as (RecordRoles), and what it takes from eufiles here. */
                     roles: Map<String, RecordRole> = emptyMap(), offers: Set<String> = emptySet(),
                     close: () -> Unit, open: (Item) -> Unit, onOpen: (Loc) -> Unit, onArchive: (Item) -> Unit, ask: (String, List<Item>) -> Unit,
                     clip: (Clip) -> Unit, copyPaths: (List<Item>) -> Unit, done: () -> Unit, onNewTab: ((Loc) -> Unit)? = null,
                     /** The selection bar on a narrow screen: what its icons had no room for. */
                     selectAll: (() -> Unit)? = null, share: Boolean = false) {
    @Composable fun entry(label: String, danger: Boolean = false, run: () -> Unit) = DropdownMenuItem(
        text = { Text(label, color = if (danger) MaterialTheme.colorScheme.error else Color.Unspecified) }, onClick = { close(); run() })
    val one = t.singleOrNull()
    // eumeter's own (its record, a note's copy, a room's folder): never renamed, moved or deleted as a file
    val eumeters = t.any { RecordRoles.eumeters(lib, it) }
    val role = one?.let { roles[it.loc.root + "|" + it.loc.path] }
    if (selectAll != null) entry("Select all", run = selectAll)
    if (share && !readOnly && lib.canShare && t.none { it.isDir }) entry("Share") { lib.shareItems(t) }
    if (selectAll != null || share) HorizontalDivider()
    if (one != null) entry("Open") { open(one) }
    // A NOTE'S COPY → THE NOTE (Jim, 2026-11-18: "link directly to eumeter note to edit it if wanted")
    role?.note?.let { n -> if (lib.canOpenInEumeter) entry("Edit in eumeter") { lib.openInEumeter(com.eumeter.ui.files.core.EumeterAsks.noteLink(n.uid, n.name)) } }
    if (one != null && one.isDir && onNewTab != null) entry("Open in new tab") { onNewTab(one.loc) }
    if (one != null && !one.isDir && !readOnly && lib.canOpenWith) entry("Open with…") { lib.openItemWith(one) }
    if (one != null && one.isDir && lib.canTerminal && !readOnly) entry("Open in terminal") { lib.openTerminal(one.loc) }
    if (one != null) parentOf(one.loc)?.takeIf { it != loc }?.let { p -> entry("Show in its folder") { onOpen(p) } }
    if (one != null && !readOnly && lib.canOpenArchive(one)) {
        entry("Look inside") { onArchive(one) }
        entry("Extract here") { done(); lib.extract(one, parentOf(one.loc) ?: loc) }
    }
    if (basics && !readOnly) {
        HorizontalDivider()
        if (!eumeters) entry("Cut") { clip(Clip(t, move = true)) }
        entry("Copy") { clip(Clip(t, move = false)) }
        if (lib.canShare && t.none { it.isDir }) entry("Share") { lib.shareItems(t); done() }
    }
    if (!readOnly) {
        if (one != null && !eumeters) entry("Rename…") { ask("rename", t) }
        if (lib.canCompress(t)) entry("Compress into a .zip…") { ask("zip", t) }
    }
    if (t.any { lib.pathOf(it.loc) != null }) entry(if (t.size == 1) "Copy path" else "Copy paths") { copyPaths(t) }
    if (one != null && !Virtual.isVirtual(one.loc)) entry(if (prefs.isStarred(one.loc)) "Unstar" else "Star") { prefs.toggleStar(one) }
    if (one != null && one.isDir) entry(if (prefs.isBookmarked(one.loc)) "Remove bookmark" else "Add to bookmarks") { prefs.toggleBookmark(one.loc, one.name) }
    if (one != null && one.isDir && lib.canPutOnHome) entry("Put on home") { lib.putOnHome(one.loc, one.name) }
    if (one != null && one.isDir && lib.canTrack && !readOnly && lib.trackedSpot(one.loc) == null) entry("Keep track of this folder") { lib.track(one.loc); done() }
    // BACKUP CHOICE, per file or folder, inside a tracked folder that's backed up
    val spotSel = spot?.let { (uid, rel) -> uid to t.map { c -> if (rel.isEmpty()) c.name else "$rel/${c.name}" } }
    val folderSel = spotSel?.let { (uid, _) -> lib.folders.firstOrNull { it.uid == uid } }
    if (spotSel != null && folderSel != null && folderSel.backup && t.all { parentOf(it.loc) == loc }) {
        val allOut = spotSel.second.all { it in folderSel.excluded }
        entry(if (allOut) "Back these up again" else "Don't back these up") {
            spotSel.second.filter { (it in folderSel.excluded) == allOut }.forEach { lib.toggleExcluded(spotSel.first, it) }; done()
        }
    }
    if (one != null) entry("Details") { ask("details", t) }
    // eumeter's thing: eumeter is asked, confirms in its own window, and does it properly; eumeter's machinery: the
    // confirmation says why it stays and where it is done instead (the action is never hidden)
    if (basics && (!readOnly || role?.ask != null)) {
        HorizontalDivider()
        entry(if (role?.ask?.first in offers) "Delete in eumeter…" else "Delete…", danger = true) { ask("delete", t) }
    }
}

/** What can be done here — the ⋮ in the bar, and a right-click on the empty space. */
@Composable
private fun FolderMenu(lib: FilesHost, prefs: UiPrefs, loc: Loc, readOnly: Boolean, spot: Pair<String, String>?, clip: Clip?,
                       pasteBlock: (Clip) -> String?, close: () -> Unit, ask: (String) -> Unit, paste: () -> Unit, selectAll: () -> Unit,
                       refresh: () -> Unit, typePath: () -> Unit, copyPath: () -> Unit,
                       /** This folder is a room or cabinet of eumeter's that eumeter can be asked to delete. */
                       eumeterAsk: (() -> Unit)? = null,
                       split: (() -> Unit)? = null, splitOn: Boolean = false, newTab: (() -> Unit)? = null,
                       /** Into eumeter's edit mode for this folder's grid (eumeter's gear › Arrange tiles). */
                       arrange: (() -> Unit)? = null) {
    @Composable fun entry(label: String, enabled: Boolean = true, trailing: (@Composable () -> Unit)? = null, run: () -> Unit) =
        DropdownMenuItem(text = { Text(label) }, enabled = enabled, trailingIcon = trailing, onClick = { close(); run() })
    if (!readOnly) {
        entry("New folder") { ask("new") }
        if (lib.canNewFile) entry("New file") { ask("newfile") }
        if (clip != null) entry(if (clip.move) "Move here" else "Paste here", enabled = pasteBlock(clip) == null) { paste() }
        HorizontalDivider()
    }
    if (arrange != null) entry("Arrange tiles", run = arrange)
    if (newTab != null) entry("Open in new tab", run = newTab)
    if (split != null) entry(if (splitOn) "Close split view" else "Split view", run = split)
    entry("Select all", run = selectAll)
    entry("Show hidden files", trailing = { Checkbox(checked = prefs.showHidden, onCheckedChange = null) }) { prefs.chooseHidden(!prefs.showHidden) }
    entry("Look again", run = refresh)
    if (!readOnly && lib.pathOf(loc) != null) {
        entry("Go to a path…", run = typePath)
        entry("Copy this folder's path", run = copyPath)
    }
    if (!readOnly && lib.canTerminal) entry("Open in terminal") { lib.openTerminal(loc) }
    entry(if (prefs.isBookmarked(loc)) "Remove bookmark" else "Add to bookmarks") { prefs.toggleBookmark(loc, if (Virtual.isVirtual(loc)) Virtual.label(lib, loc) else lib.label(loc)) }
    if (lib.canPutOnHome) entry("Put on home") { lib.putOnHome(loc, if (Virtual.isVirtual(loc)) Virtual.label(lib, loc) else lib.label(loc)) }
    if (lib.canTrack && spot == null && !readOnly) entry("Keep track of this folder") { lib.track(loc) }
    if (eumeterAsk != null) { HorizontalDivider(); DropdownMenuItem(text = { Text("Delete in eumeter…", color = MaterialTheme.colorScheme.error) }, onClick = { close(); eumeterAsk() }) }
}

// ── recent ──────────────────────────────────────────────────────────────────

/** Files touched lately, newest first (the desktop's recent list; on the phone, its media index). */
@Composable
internal fun RecentScreen(lib: FilesHost, onBack: () -> Unit, onFolder: (Loc) -> Unit) {
    val items by produceState<List<Item>?>(null, lib.browseVersion) {
        value = withContext(Dispatchers.IO) { runCatching { lib.recent(200) }.getOrDefault(emptyList()) }
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item { TopBar("Recent", null, onBack = onBack) }
        val l = items
        if (l == null) item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp)) }
        else if (l.isEmpty()) item { Quiet(if (lib.fullAccess == false) "Recent files show once eufiles can see all files." else "Nothing touched lately.") }
        else itemsIndexed(l, key = { _, i -> keyOf(i) }) { _, i ->
            Row(Modifier.fillMaxWidth().clickable { lib.openItem(i) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                ItemThumb(lib, i, 40.dp)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(i.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(listOfNotNull(parentOf(i.loc)?.let { lib.label(it) }, humanSize(i.size), i.modified.takeIf { it > 0 }?.let { ago(it) }).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                parentOf(i.loc)?.let { p -> IconButton(onClick = { onFolder(p) }) { Icon(Icons.Outlined.Folder, "Show in its folder", tint = MaterialTheme.colorScheme.onSurfaceVariant) } }
            }
        }
        item { Spacer(Modifier.height(32.dp)) }
    }
}

// ── starred ─────────────────────────────────────────────────────────────────

/** Files and folders starred anywhere, in the order they were starred. */
@Composable
internal fun StarredScreen(lib: FilesHost, prefs: UiPrefs, onBack: () -> Unit, onFolder: (Loc) -> Unit) {
    LazyColumn(Modifier.fillMaxSize()) {
        item { TopBar("Starred", null, onBack = onBack) }
        itemsIndexed(prefs.starred.reversed(), key = { _, b -> b.loc.root + "|" + b.loc.path }) { _, b ->
            val i = Item(b.loc, b.label, b.isDir, mime = if (b.isDir) null else java.net.URLConnection.guessContentTypeFromName(b.label))
            Row(Modifier.fillMaxWidth().clickable {
                when { b.isDir -> onFolder(b.loc); Virtual.isVirtual(b.loc) -> Virtual.open(lib, i); else -> lib.openItem(i) }
            }.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                ItemThumb(lib, i, 40.dp)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(b.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    parentOf(b.loc)?.let { Text(lib.pathOf(it) ?: lib.label(it), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                if (!b.isDir) parentOf(b.loc)?.let { p -> IconButton(onClick = { onFolder(p) }) { Icon(Icons.Outlined.Folder, "Show in its folder", tint = MaterialTheme.colorScheme.onSurfaceVariant) } }
                IconButton(onClick = { prefs.toggleStar(i) }) { Icon(Icons.Outlined.Star, "Unstar", tint = MaterialTheme.colorScheme.primary) }
            }
        }
        item { Spacer(Modifier.height(32.dp)) }
    }
}
