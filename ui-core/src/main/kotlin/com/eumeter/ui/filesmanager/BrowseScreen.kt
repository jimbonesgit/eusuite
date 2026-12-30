package com.eumeter.ui.filesmanager

import androidx.compose.foundation.layout.heightIn
import com.eumeter.look.EuDeleteIcon
import com.eumeter.look.EuLabel
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.zIndex
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.foundation.interaction.collectIsHoveredAsState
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.automirrored.outlined.NoteAdd
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.DashboardCustomize
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Menu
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuShapes
import com.eumeter.ui.grid.freeRightClick
import com.eumeter.ui.files.FileKinds
import com.eumeter.ui.files.counted
import com.eumeter.ui.files.humanSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What Copy / Cut picked up, waiting to be pasted. */
data class Clip(val items: List<Item>, val move: Boolean)


/** A place's contents, whichever kind of place it is. */
/** The last few folders' listings, shown at once when one is come back to (then read afresh). */
internal object LastListings {
    private data class K(val loc: Loc, val hidden: Boolean, val version: Int)
    /** At most this many things over all the folders kept (a folder of 20,000 files was kept whole, eight times over). */
    private const val ITEMS = 25_000
    private val kept = LinkedHashMap<K, List<Item>>(8, 0.75f, true)
    @Synchronized fun of(loc: Loc, hidden: Boolean, version: Int): Result<List<Item>>? = kept[K(loc, hidden, version)]?.let { Result.success(it) }
    @Synchronized fun keep(loc: Loc, hidden: Boolean, version: Int, items: List<Item>) {
        kept.keys.removeAll { it.loc == loc && (it.hidden != hidden || it.version != version) }
        kept[K(loc, hidden, version)] = items
        // the oldest go first, never the one just kept; eight folders at most
        var total = kept.values.sumOf { it.size }
        val it = kept.entries.iterator()
        while ((total > ITEMS || kept.size > 8) && kept.size > 1 && it.hasNext()) { val e = it.next(); if (e.value === items) continue; total -= e.value.size; it.remove() }
    }
}

internal suspend fun listAny(lib: FilesHost, loc: Loc, showHidden: Boolean): List<Item> =
    if (Virtual.isVirtual(loc)) Virtual.list(lib, loc)
    else lib.list(loc, showHidden).let { if (showHidden) it else RecordRoles.withoutGone(lib, loc, it) }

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
                          /** Forward through the pane's history, beside Back (null: nothing ahead). */
                          onForward: (() -> Unit)? = null,
                          /** Where the jump that led here landed: the crumbs start there ("Pictures › 2024"). */
                          landing: Loc? = null,
                          /** Into a folder: a step forward. */
                          onOpen: (Loc) -> Unit, onArchive: (Item) -> Unit = {},
                          onNewTab: ((Loc) -> Unit)? = null, split: (() -> Unit)? = null, splitOn: Boolean = false,
                          /** Where this folder was scrolled to when it was left (list index, offset, grid index, offset). */
                          memory: IntArray = IntArray(4),
                          /** Told each time [memory] follows the scroll (the kept tabs write it down for the next start). */
                          onMoved: () -> Unit = {},
                          /** The pane Back speaks to (the other half of a split leaves it alone). */
                          active: Boolean = true,
                          /** Opens the places drawer (narrow windows): the hamburger is in every folder's bar, not only on Home (U120). */
                          onMenu: (() -> Unit)? = null,
                          /** The window's way of putting things somewhere (paste, paste into, drops), with its asks and Undo. */
                          paster: Paster? = null,
                          /** A place with ways of its own (the trash: Gathered). */
                          special: PlaceActs? = null) {
    // THE SCREEN'S OWN STATES LIVE IN ONE HOLDER (BrowseParts), read here as its members: as some sixty locals of this one
    // function they took it past what Android's verifier accepts (over 330 registers; eufiles on the phone stopped at
    // every start, 2026-12-13). A new holder each time, so the two halves drawn from it (BrowseTop, BrowseContents)
    // are drawn again whenever this is; the states in it are the remembered ones.
    val parts = BrowseParts()
    with(parts) {
    // eumeter's places sort by HOME'S ORDER unless the person chose otherwise (FileSort.currentFor)
    val sortNow = FileSort.currentFor(prefs, loc)
    // CUSTOM (2026-11-23): the person's arrangement is the order shown; what it doesn't place flows in the folder's sort
    val custom = sortNow.key == SortBy.CUSTOM
    val flow = if (custom) FileSort.flowFor(prefs, loc) else sortNow
    val sort = flow.key
    val descending = !flow.ascending
    val showHidden = prefs.showHidden
    // WHAT THE PERSON WAS IN THE MIDDLE OF is kept when the system ends eufiles in the background (rememberSaveable;
    // rotation no longer rebuilds the window at all): the selection, the search, an open ask and the name typed in it.
    parts.selectedS = rememberSaveable(loc, stateSaver = Kept.keysSaver) { mutableStateOf(setOf<String>()) }
    // SELECTING, entered by its own visible door ("Select" on the strip, a row's ⋮) as well as by a long press (U64)
    parts.selectModeS = rememberSaveable(loc) { mutableStateOf(false) }
    val selecting = selected.isNotEmpty() || selectMode
    // ONE THING SELECTED BY A PLAIN CLICK (a computer where opening takes two): it is only "the one", not several being picked
    // (kept with the selection: a tab come back to still holds "the one", not several being picked)
    parts.plainS = rememberSaveable(loc) { mutableStateOf(false) }
    val picking = selecting && !plain
    fun leaveSelection() { selected = emptySet(); selectMode = false; plain = false }
    val computer = lib.deviceNoun != "phone"
    parts.anchorS = rememberSaveable(loc) { mutableStateOf<String?>(null) }
    parts.cursorS = rememberSaveable(loc) { mutableIntStateOf(-1) }
    parts.kbdS = remember { mutableStateOf(false) }
    parts.ctxS = remember { mutableStateOf<Ctx?>(null) }
    val ctxGone = remember { LongArray(1) }
    parts.pressAtS = remember { mutableStateOf(Offset.Zero) }
    val mods = remember { BooleanArray(2) }     // ctrl, shift — at the last press
    val acts = remember { RowActs() }
    parts.acts = acts
    parts.special = special
    parts.foundSortS = remember(loc) { mutableStateOf<com.eumeter.look.EuSort<SortBy>?>(null) }
    var sortMenu by remember { mutableStateOf(false) }
    parts.moreMenuS = remember { mutableStateOf(false) }
    var asking by rememberSaveable { mutableStateOf<String?>(null) }
    var targets by rememberSaveable(stateSaver = Kept.itemsSaver) { mutableStateOf<List<Item>>(emptyList()) }
    parts.searchingS = rememberSaveable(loc) { mutableStateOf(false) }
    parts.queryS = rememberSaveable(loc) { mutableStateOf("") }
    // a search looks in the subfolders too unless told not to (U63: "this folder only" hid most finds behind a chip)
    parts.deepS = rememberSaveable(loc) { mutableStateOf(!loc.root.startsWith("cat:")) }
    // the window's paster (one per window); a screen shown on its own makes its own
    val ownScope = rememberCoroutineScope()
    val put = paster ?: remember(lib) { Paster(lib, prefs, ownScope) }.also { it.onClip = onClip }
    // RUBBER BAND (RubberBand): where each thing is drawn, the box being drawn, and the selection it started from
    val thingAt = remember(loc) { HashMap<String, androidx.compose.ui.layout.LayoutCoordinates>() }
    val boxRef = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
    parts.bandS = remember { mutableStateOf<RubberBand.Box?>(null) }
    // DRAG AND DROP: the folder (its key) a drag is over, lit up; "" = this folder's own space
    parts.dropOverS = remember { mutableStateOf<String?>(null) }
    parts.editingPathS = remember(loc) { mutableStateOf(false) }
    // what typing "/" or "~" in the folder started the typed path with (GNOME's Files); null = the whole path, picked
    parts.pathSeedS = remember(loc) { mutableStateOf<String?>(null) }
    // the path bar's right-click menu: the place it was for (a crumb's, or this folder's)
    parts.barMenuS = remember(loc) { mutableStateOf<Loc?>(null) }
    parts.tickS = remember { mutableIntStateOf(0) }
    var typed by remember { mutableStateOf("") }
    var typedAt by remember { mutableStateOf(0L) }
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    // STARTS WHERE IT WAS LEFT (memory: a tab switched back to, Back, a restart's kept tabs): a lazy list keeps the
    // index it was made with until it first has rows, so the rows arrive already there — no frame at the top, then a
    // jump down (Jim, 2026-11-27: "jumping between tabs … jumps between scroll levels")
    val listState = rememberLazyListState(memory[0], memory[1])
    // the arranged grid's pages, each with its own scroll (ArrangedGrid: eumeter's pages), and its undo chip
    val gridScrolls = remember { com.eumeter.ui.grid.TileGridScrolls().startAt(memory[3], memory[2]) }
    parts.gridPageS = remember { mutableIntStateOf(memory[3]) }
    val gridUndo = com.eumeter.ui.grid.rememberGridUndo()
    val density = androidx.compose.ui.platform.LocalDensity.current
    // LIST OR GRID, PER FOLDER (2026-11-18), and the grid's arrangement: stored only once someone changes them
    val gridOn = prefs.gridFor(loc)
    parts.arrangingS = remember(loc) { mutableStateOf(false) }
    // ZOOM, one for the list and one for the grid (Zoom): the grid's tile size, the list's picture size
    val zoom = prefs.zoom(gridOn)
    val (zoomSpan, zoomRows) = Zoom.GRID[prefs.zoom(true)]
    val listThumb = Zoom.LIST[prefs.zoom(false)].dp
    fun zoomBy(step: Int) { if (step == 0) prefs.chooseZoom(gridOn, Zoom.usual(gridOn)) else prefs.chooseZoom(gridOn, Zoom.stepped(zoom, gridOn, step)) }

    // the listing — reloads keep the old one on screen until the new one is in
    // A FOLDER SEEN A MOMENT AGO (the tab switched back to, Back) shows its last listing at once, at its scroll, while
    // the fresh one is read; a blank bar and a jump on every tab switch was the old way
    var listing by remember(loc, showHidden) { mutableStateOf(LastListings.of(loc, showHidden, lib.browseVersion)) }
    // (a star given or taken, a file taken out of Recent, changes those lists)
    val mine = if (Gathered.isOne(loc)) prefs.starred.hashCode() * 31 + prefs.recentHidden.size else 0
    LaunchedEffect(loc, showHidden, lib.browseVersion, tick, mine, if (Gathered.isOne(loc)) lib.fullAccess else null) {
        StartMarks.once("asked " + loc.path)
        listing = withContext(Dispatchers.IO) { runCatching { listAny(lib, loc, showHidden) } }
        StartMarks.once("listed " + loc.path)
        listing?.getOrNull()?.let { LastListings.keep(loc, showHidden, lib.browseVersion, it) }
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
    // ...and keeps saying where it is, so a tab switch, a closed window or a restart finds it there
    LaunchedEffect(restored) {
        if (!restored) return@LaunchedEffect
        androidx.compose.runtime.snapshotFlow {
            listOf(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset, gridScrolls.of(gridPage).value, gridPage)
        }.collect { m -> m.forEachIndexed { k, v -> memory[k] = v }; onMoved() }
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            if (restored) {
                memory[0] = listState.firstVisibleItemIndex; memory[1] = listState.firstVisibleItemScrollOffset
                memory[2] = gridScrolls.of(gridPage).value; memory[3] = gridPage
            }
        }
    }
    // changes made elsewhere (a download landing, another app saving): look again — at once where the host is told of
    // them (FilesHost.watch: no looking at all while nothing changes), else by a look every two seconds
    LaunchedEffect(loc) {
        val told = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
        val watch = withContext(Dispatchers.IO) { runCatching { lib.watch(loc) { told.trySend(Unit) } }.getOrNull() }
        if (watch != null) {
            try {
                // a burst (a copy of many files, a download being written) is one look a little after it, at most one a second
                for (x in told) { delay(300); told.tryReceive(); tick++; delay(700) }
            } finally { withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { runCatching { watch.close() } } }
            return@LaunchedEffect
        }
        var last = withContext(Dispatchers.IO) { runCatching { lib.changeStamp(loc) }.getOrNull() } ?: return@LaunchedEffect
        while (true) {
            delay(2000)
            val now = withContext(Dispatchers.IO) { runCatching { lib.changeStamp(loc) }.getOrNull() }
            if (now != null && now != last) { last = now; tick++ }
        }
    }
    // EUMETER'S THINGS FOLLOW EUMETER (Jim, 2026-12-17: a yes there, and the row goes here, with nothing pressed): its record
    // changes in data.json and the journals, which are not this folder, so they are looked at (sizes and times, nothing read)
    LaunchedEffect(loc) {
        val a = lib.recordAccess?.takeIf { RecordRoles.inRecord(lib, loc) } ?: return@LaunchedEffect
        var last = withContext(Dispatchers.IO) { runCatching { com.eumeter.ui.files.core.RecordMap.stampNow(a) }.getOrNull() }
        while (true) {
            delay(2000)
            val now = withContext(Dispatchers.IO) { runCatching { com.eumeter.ui.files.core.RecordMap.stampNow(a) }.getOrNull() } ?: continue
            if (now != last) { last = now; tick++ }
        }
    }
    // eumeter's cabinets/rooms and other devices' folders are shown, never changed here
    val virtual = Virtual.isVirtual(loc)
    val readOnly = virtual || special != null
    // a COLLECTION (every image on the phone…): its files can be acted on, but it isn't a folder to put things in
    val collection = loc.root.startsWith("cat:")
    // ...and eumeter's parts of its folder take nothing new (its cabinet folders and the folder's top do)
    val fixed = readOnly || collection || RecordRoles.closedFolder(lib, loc)
    // where this folder sits: the crumbs, and the folder above it (none above a top folder: there the arrow leads Home)
    val crumbs = if (virtual) Virtual.crumbs(lib, loc) else lib.crumbs(loc)
    parts.wholePathS = remember(loc) { mutableStateOf(false) }
    val shownCrumbs = anchoredCrumbs<Loc>(crumbs, landing, wholePath)

    // BACK, by the rule (NavStack.kt): what lies over the screen, then the selection, then the search —
    // and only then (not handled here) the screen before this one.
    // (a name being edited in its line is the first thing Back puts away: the name stays as it was, as with Escape)
    // (whether the path is being typed is read by the bar and by these small parts, never here: read here, one click on
    // the path drew the whole folder again before the text came up; Jim, 2026-12-29: "surprisingly slow")
    val typingPath = parts.editingPathS
    BrowseBack(typingPath, overlay = acts.renaming != null || arranging, selecting = selecting, searching = searching, active = active) { step ->
        when (step) {
            BackStep.CLOSE_OVERLAY -> if (acts.renaming != null) acts.renaming = null else { editingPath = false; arranging = false }
            BackStep.LEAVE_SELECTION -> leaveSelection()
            BackStep.LEAVE_SEARCH -> { searching = false; query = "" }
            else -> {}
        }
    }
    val arranged = remember(loc, prefs.folderVersion) { prefs.arrangementOf(loc) }
    val items = remember(listing, sort, descending, custom, gridOn, arranged) {
        val l = listing?.getOrNull().orEmpty()
        // folders first, the chosen order within each; HOME'S ORDER is the listing's own (ListColumns.ordered)
        val sorted = ListColumns.ordered(l, sort, descending)
        // CUSTOM AS A LIST: the arrangement read as a page is read — page, row, column (the grid places its own tiles)
        if (custom && !gridOn) FolderLayout.place(sorted.map { it.name }, arranged).let { cells ->
            sorted.sortedWith(compareBy({ cells[it.name]?.page ?: Int.MAX_VALUE }, { cells[it.name]?.row ?: 0 }, { cells[it.name]?.col ?: 0 }))
        } else sorted
    }

    // SEARCH: this folder as you type; with "Include subfolders", everything below it
    val q = query.trim()
    var deepHits by remember(loc) { mutableStateOf<List<Item>>(emptyList()) }
    var deepNote by remember(loc) { mutableStateOf<String?>(null) }
    var deepRunning by remember(loc) { mutableStateOf(false) }
    // SEARCH INSIDE FILES (GNOME's full-text search), with its own switch; it walks off the main thread like the search below
    parts.insideS = rememberSaveable(loc) { mutableStateOf(false) }
    val insideOn = inside && lib.canReadText && !Virtual.isVirtual(loc)
    // NARROWED BY KIND AND BY DATE (SearchNarrow): the chips under the field. Nothing chosen = the search as it always was.
    parts.narrowKindsS = rememberSaveable(loc) { mutableStateOf("") }
    parts.narrowSpanS = rememberSaveable(loc) { mutableStateOf("") }
    parts.narrowFromS = rememberSaveable(loc) { mutableStateOf("") }
    parts.narrowToS = rememberSaveable(loc) { mutableStateOf("") }
    val narrow = remember(narrowKinds, narrowSpan, narrowFrom, narrowTo) {
        SearchNarrow.Choice(
            kinds = narrowKinds.split(',').mapNotNull { k -> SearchNarrow.Kind.entries.firstOrNull { it.name == k } }.toSet(),
            span = SearchNarrow.Span.entries.firstOrNull { it.name == narrowSpan },
            from = SearchNarrow.parseDay(narrowFrom), to = SearchNarrow.parseDay(narrowTo),
        )
    }
    val narrowOn = searching && narrow.on
    // (the span is worked out when the choice changes: "today" is today's while the search stands)
    val narrowRange = remember(narrow) { SearchNarrow.range(narrow, System.currentTimeMillis(), java.time.ZoneId.systemDefault(),
        com.eumeter.common.FamilyDay.weekStart) }   // (never the language's: English (United States) begins its week on Sunday)
    // with a kind or a time chosen, the walk needs no words: "every picture changed today, here and below"
    val deepOn = searching && (deep || insideOn) && (q.length >= 2 || (narrowOn && deep))
    LaunchedEffect(q, deepOn, showHidden, insideOn, deep, narrow) {
        deepHits = emptyList(); deepNote = null; deepRunning = deepOn
        if (!deepOn) return@LaunchedEffect
        delay(250)
        // what is in this folder shows at once; the folders below arrive as they are read
        deepNote = "Looking…"
        withContext(Dispatchers.IO) {
            val contents: (suspend (Item, List<String>) -> Boolean)? = if (!insideOn) null else { i, terms ->
                ContentSearch.readable(i.name, i.mime, i.size) && (lib.readText(i, ContentSearch.MAX_BYTES)?.let { ContentSearch.matches(it, terms) } ?: false)
            }
            val end = NameSearch.run(listOf(loc), q, list = { listAny(lib, it, showHidden) }, skip = { lib.searchSkips(it) }, maxFolders = 20_000,
                below = deep, contents = contents,
                only = if (narrowOn) ({ i -> SearchNarrow.matches(i, narrow.kinds, narrowRange) }) else null) { st ->
                deepHits = st.hits; if (!st.done) deepNote = st.note()
            }
            deepHits = end.hits; deepNote = end.note(); deepRunning = false
        }
    }
    val shown = when {
        // in the order they are found, until a heading is clicked: that sorts these and no folder
        deepOn -> foundSort?.let { ListColumns.ordered(deepHits, it.key, !it.ascending) } ?: deepHits
        searching && (q.isNotEmpty() || narrowOn) -> items.filter {
            (q.isEmpty() || it.name.contains(q, ignoreCase = true)) && (!narrowOn || SearchNarrow.matches(it, narrow.kinds, narrowRange)) }
        else -> items
    }
    val chosen = shown.filter { keyOf(it) in selected }

    // THE ARRANGEMENT (FolderLayout): arranged tiles at their cells, the rest flowing in the sort order. A search
    // (or a collection, or a search below) shows only some things, so it flows plainly and can't be arranged.
    val canArrange = gridOn && !searching && !collection
    // (only the grid is placed: a list of thousands used to be laid out as tiles as well, for nothing)
    val placed = remember(shown, arranged, canArrange, custom, zoomSpan, zoomRows, gridOn) {
        if (!gridOn) emptyMap() else FolderLayout.place(shown.map { it.name }, if (canArrange && custom) arranged else emptyMap(), zoomSpan, zoomRows) }
    if (!canArrange && arranging) arranging = false
    /** Into eumeter's edit mode. Arranging is always of the Custom order: a folder showing a sort goes back to its arrangement first. */
    fun startArranging() { if (!canArrange) return; leaveSelection(); prefs.showCustom(loc, true); arranging = true }
    /** "Arrange" in the bar: from a list too, which becomes the grid it is arranged in (and stays so: what is arranged is seen there). */
    fun arrangeHere() {
        if (gridOn) return startArranging()
        prefs.chooseGridFor(loc, true); leaveSelection(); prefs.showCustom(loc, true); arranging = true
    }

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
            " eumeter's: moving it would break eumeter's record. Copy it instead, or change it in eumeter."
        return bad.isEmpty()
    }
    fun editInEumeter(n: com.eumeter.ui.files.core.RecordRefs.NoteRef) = lib.openInEumeter(com.eumeter.ui.files.core.EumeterAsks.noteLink(n.uid, n.name))

    // the marks, inside a tracked folder
    val spot = if (virtual) null else lib.trackedSpot(loc)
    val vspot = if (virtual) Virtual.spot(lib, loc) else null
    val inv = vspot?.first ?: spot?.let { lib.localInventory(it.first) }
    val relHere = vspot?.second ?: spot?.second
    val byPath = remember(inv) { inv?.entries?.associateBy { it.path }.orEmpty() }
    fun entryOf(i: Item) = if (parentOf(i.loc) != loc && !virtual) null else relHere?.let { rel -> byPath[if (rel.isEmpty()) i.name else "$rel/${i.name}"] }

    // ── what the actions do ──
    fun openIt(i: Item) = when {
        special != null -> special.open(i)
        i.isDir -> onOpen(i.loc)
        readOnly -> Virtual.open(lib, i)
        lib.picking -> pickOrSay(lib, i)
        // A BOOK OPENS AS A BOOK: an .epub is a zip underneath, and a tap used to list its insides
        // (META-INF, OEBPS, mimetype) although the viewer reads it. Its menu still has "Look inside".
        lib.canOpenArchive(i) && !i.name.endsWith(".epub", ignoreCase = true) -> onArchive(i)
        else -> lib.openItem(i)
    }
    fun pasteBlock(c: Clip): String? = put.block(c, loc)
    /** Ctrl+V, the bar's Paste here: the clipboard into this folder (its names already here are asked about, U117). */
    fun pasteHere() {
        val c = clip ?: return; if (fixed || pasteBlock(c) != null) return
        put.paste(c, loc, here = items.map { it.name })
    }
    /** A folder that takes nothing (eumeter's parts, a collection, what is shown read-only). */
    fun closed(dir: Loc) = Virtual.isVirtual(dir) || dir.root.startsWith("cat:") || RecordRoles.closedFolder(lib, dir)
    /** A folder's ⋮ › Paste into folder: the clipboard into [dir]. */
    fun pasteInto(dir: Loc) { val c = clip ?: return; if (!closed(dir)) put.paste(c, dir) }
    /**
     * A DROP (DropRules): things dragged onto [dir] — this folder's space, a folder's tile or row, a crumb. From eufiles,
     * moved on the same drive and copied to another (Ctrl copies, Shift moves); from another app, copied.
     */
    fun dropped(d: Dropped, dir: Loc): Boolean {
        dropOver = null
        if (closed(dir)) { lib.lastNote = "Nothing can be put there"; return false }
        val act = DropRules.decide(d.items, dir, d.fromEufiles, d.keys, d.items.all { lib.sameDrive(it.loc, dir) })
        // a thing dropped back on itself (a drag that went nowhere) says nothing
        act.refused?.let { if (d.items.none { it.loc == dir }) lib.lastNote = it; return false }
        if (act.move && !cutOk(d.items)) return false
        put.paste(Clip(d.items, act.move), dir, here = if (dir == loc) items.map { it.name } else null, fromClipboard = false)
        return true
    }
    /** This place as somewhere to drop: lit while a drag is over it ([key]: what is lit). */
    @Composable fun Modifier.dropInto(dir: Loc, key: String): Modifier =
        if (closed(dir)) this else this.then(lib.dropTarget(dir, onHover = { on -> dropOver = if (on) key else if (dropOver == key) null else dropOver }) { d -> dropped(d, dir) })
    // files go to the trash at once, with Undo; for good only when asked (Deleter). eumeter's things: one ask of eumeter
    val deleter = rememberDeleter(lib, prefs)
    ForGoodDialog(deleter)
    /**
     * DELETE ONE OR MANY (Jim, 2026-12-17: gentle, and at most one question a press). The person's own files go to the
     * trash. eumeter's go in ONE ask, which eumeter answers with its own prompt (archive, or delete for good). A question
     * here only where eufiles has something to say first: a file that others refer to, or a thing that can't go.
     */
    fun delete(t: List<Item>, forGood: Boolean = false) {
        if (t.isEmpty()) return
        if (special != null) { special.delete(t); return }
        val (theirs, own) = t.partition { eumeters(it) }
        val asked = theirs.mapNotNull { roles[keyOf(it)]?.item }
        val stuck = asked.size < theirs.size || theirs.isNotEmpty() && com.eumeter.ui.files.core.RecordAsk.DELETE !in offers
        // in eumeter's folder a file of the person's own may be filed in a cabinet, and its going travels: said first
        val told = own.any { i -> RecordRoles.whereOf(lib, i)?.let { w -> com.eumeter.ui.files.core.RecordParts.rawDeleteWords(w, null, lib.eusyncHere) }?.isNotEmpty() == true }
        if (stuck || told && theirs.isEmpty() && !forGood) { targets = t; asking = "delete"; return }
        if (own.isEmpty()) leaveSelection() else if (forGood) deleter.forGood(own) { leaveSelection() } else deleter.delete(own) { leaveSelection() }
        if (asked.isNotEmpty()) scope.launch { askDelete(lib, asked) { tick++ } }
    }
    fun ask(what: String, t: List<Item>) = when {
        special != null && what == "details" -> t.firstOrNull()?.let(special.open).let {}
        what == "delete" -> delete(t)
        what == "delete-forever" -> delete(t, forGood = true)
        // this folder itself (a room's, a cabinet's): eumeter asks, or it is said why it stays
        what == "delete-here" && folderRole?.item != null && com.eumeter.ui.files.core.RecordAsk.DELETE in offers ->
            folderRole?.item?.let { i -> scope.launch { askDelete(lib, listOf(i)) { tick++ } } }.let {}
        // RENAME ONE THING: in its own line (RenameInPlace), wherever it is shown
        what == "rename" && t.size == 1 && shown.any { keyOf(it) == keyOf(t[0]) } -> acts.renaming = keyOf(t[0])
        t.isNotEmpty() || what == "new" || what == "newfile" || what == "delete-here" || what == "match" || what == "templates" -> { targets = t; asking = what }
        else -> {}
    }
    /** A new folder or empty file; the Undo once the host says it MADE it, only where undoing (which deletes) keeps it in a trash. */
    fun makeNew(n: String, file: Boolean, fromRedo: Boolean = false) {
        // A dot-name may be hidden from this listing, so its being new can't be known: no Undo for it.
        val made: (Boolean) -> Unit = { ok ->
            if (ok && !n.startsWith(".") && lib.trashKeeps(loc)) prefs.did("Made “$n”", redo = { makeNew(n, file, fromRedo = true) }, reRegisters = true, fromRedo = fromRedo) {
                lib.trashItems(listOf(Item(childLoc(loc, n), n, !file))) }
        }
        if (file) lib.newFile(loc, n, made) else lib.newFolder(loc, n, made)
    }
    /** A rename; the Undo only once it has happened (a refused one would "undo" onto whatever holds that name). */
    fun renameWithUndo(it0: Item, n: String, fromRedo: Boolean = false) {
        lib.renameItem(it0, n) { ok ->
            if (ok) prefs.did("Renamed to “$n”", redo = { renameWithUndo(it0, n, fromRedo = true) }, reRegisters = true, fromRedo = fromRedo) {
                lib.renameItem(it0.copy(loc = childLoc(parentOf(it0.loc) ?: loc, n), name = n), it0.name) }
        }
    }
    /** Several renames (BatchRename): one Undo for the lot, made of the renames that really happened, once the last has answered. */
    fun renameManyWithUndo(pairs: List<Pair<Item, String>>, fromRedo: Boolean = false) {
        val done = java.util.Collections.synchronizedList(ArrayList<Pair<Item, String>>())
        val left = java.util.concurrent.atomic.AtomicInteger(pairs.size)
        pairs.forEach { (it0, n) ->
            lib.renameItem(it0, n) { ok ->
                if (ok) done += it0 to n
                if (left.decrementAndGet() == 0 && done.isNotEmpty()) {
                    val l = done.toList()
                    prefs.did("Renamed " + counted(l.size, "item"), redo = { renameManyWithUndo(l, fromRedo = true) }, reRegisters = true, fromRedo = fromRedo) {
                        l.forEach { (o, to) -> lib.renameItem(o.copy(loc = childLoc(parentOf(o.loc) ?: loc, to), name = to), o.name) }
                    }
                }
            }
        }
    }
    /** A LINK to [target] here (Ctrl+M, GNOME's "Make link"): "Link to name"; its Undo removes the link (never what it points to). */
    fun makeLink(target: Item, fromRedo: Boolean = false) {
        if (!lib.canLink || fixed) return
        val name = CollisionAsk.freeName("Link to " + target.name, items.map { it.name })
        lib.makeLink(target, loc, name) { made ->
            if (made != null) prefs.did("Made a link to “${target.name}”", redo = { makeLink(target, fromRedo = true) }, reRegisters = true, fromRedo = fromRedo) {
                lib.deleteForever(listOf(made)) {} }
        }
    }
    /** A file from the templates folder, copied here and then named (GNOME's "New Document"). */
    fun fromTemplate(t: Item) {
        if (fixed) return
        put.paste(Clip(listOf(t), move = false), loc, here = items.map { it.name }, fromClipboard = false) { d ->
            // named where it lands, in its own line, once the folder shows it
            d.landed.singleOrNull()?.second?.let { landed -> acts.renaming = keyOf(landed) }
        }
    }
    fun rename(t: List<Item>) { if (t.isNotEmpty() && cutOk(t)) ask(if (t.size == 1) "rename" else "rename-many", t) }
    /** A place's location to the clipboard: one quiet note, nothing on the screen moves. */
    fun copyLocation(l: Loc) { lib.pathOf(l)?.let { clipboard.setText(AnnotatedString(it)); lib.lastNote = "Location copied" } }
    fun copyPaths(t: List<Item>) { t.mapNotNull { lib.pathOf(it.loc) }.takeIf { it.isNotEmpty() }?.let { clipboard.setText(AnnotatedString(it.joinToString("\n"))); lib.lastNote = if (it.size == 1) "Path copied" else counted(it.size, "path") + " copied" } }
    fun toggle(i: Item) { val k = keyOf(i); plain = false; selected = if (k in selected) selected - k else selected + k; anchor = k }
    fun click(i: Item) {
        cursor = shown.indexOf(i)
        // the keys are the folder's again (a click gives them to the row): Enter after the arrows opens what they went to
        if (computer) runCatching { focus.requestFocus() }
        val (ctrl, shift) = mods[0] to mods[1]
        when {
            ctrl -> toggle(i)
            shift && (anchor != null || cursor >= 0) -> {
                val a = shown.indexOfFirst { keyOf(it) == anchor }.takeIf { it >= 0 } ?: cursor
                if (anchor == null) anchor = keyOf(i)
                plain = false
                selected = selected + shown.subList(minOf(a, cursor), maxOf(a, cursor) + 1).map(::keyOf)
            }
            // another app wants several: a tap on a file adds it to what is sent back (folders are still entered)
            lib.picking && lib.pickMultiple && !i.isDir && !readOnly -> if (lib.pickAccepts(i)) toggle(i) else pickOrSay(lib, i)
            // THE LEFT SIDE TICKS (Jim, 2026-12-20: "tick multiple select withot a forced "select" button first - just make the
            // area on the left tickable instead of click to open"): a row up to its picture's end, a tile's circle; phone and
            // computer alike. From there Ctrl and Shift go on as anywhere: the branches above.
            !lib.picking && acts.onTick(i, pressAt) -> toggle(i)
            // A COMPUTER'S CLICKS (ClickRules): one opens or two do, as chosen; a double click always opens, and only once.
            // That is a click on the name or the picture; ONE ANYWHERE ELSE ON THE ROW OR TILE ONLY SELECTS IT (Jim,
            // 2026-12-17: "there should be somewhere to click once that doesnt open as select, like anormal file browser").
            // There it alone is picked, even where several were by Ctrl; with "Select" on, it is ticked as before.
            computer && !lib.picking -> { val beside = !acts.onName(i, pressAt); when (prefs.clicks.click(keyOf(i), i.isDir,
                beside || twoFor(prefs, i), if (beside) selectMode else picking, System.currentTimeMillis())) {
                ClickRules.Act.OPEN -> { if (picking && !selectMode) leaveSelection(); openIt(i) }
                ClickRules.Act.CHOOSE -> { selected = setOf(keyOf(i)); anchor = keyOf(i); plain = true }
                ClickRules.Act.TOGGLE -> toggle(i)
                ClickRules.Act.NOTHING -> {}
            } }
            selecting -> toggle(i)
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
    // THE NAME TYPED IN ITS LINE: its row is brought into view; what was typed is taken or left (RenameInPlace)
    acts.renameProblem = { i, n -> renameProblem(i, n, listing?.getOrNull().orEmpty()) }
    acts.renameDone = { i, n ->
        acts.renaming = null
        if (n != null) { leaveSelection(); renameWithUndo(i, n) }
        runCatching { focus.requestFocus() }
    }
    acts.renamePopup = { i -> acts.renaming = null; targets = listOf(i); asking = "rename" }
    acts.say = { lib.lastNote = it }
    androidx.compose.runtime.LaunchedEffect(acts.renaming, shown) {
        val k = acts.renaming ?: return@LaunchedEffect
        val idx = shown.indexOfFirst { keyOf(it) == k }
        if (idx >= 0) { cursor = idx; bringIntoView(idx) }
    }
    LaunchedEffect(loc) { acts.renaming = null }
    // A FILE ANOTHER PROGRAM ASKED TO SEE ("Show in folder"): picked as by one click, and brought into view
    androidx.compose.runtime.LaunchedEffect(Reveal.wanted, shown) {
        val w = Reveal.wanted ?: return@LaunchedEffect
        if (w.root != loc.root || w.path.substringBeforeLast('/', "") != loc.path) return@LaunchedEffect
        val idx = shown.indexOfFirst { it.loc == w }
        if (idx < 0) return@LaunchedEffect
        Reveal.wanted = null
        selected = setOf(keyOf(shown[idx])); anchor = keyOf(shown[idx]); plain = true; cursor = idx; bringIntoView(idx).join()
        StartMarks.once("revealed " + w.path)
    }
    fun columns(): Int = if (!gridOn) 1 else (com.eumeter.ui.grid.GRID_COLUMNS / zoomSpan).coerceAtLeast(1)
    // what the pointer handlers read now (they are started once, so they read these rather than what was there then)
    val shownNow by androidx.compose.runtime.rememberUpdatedState(shown)
    parts.zoomStepS = androidx.compose.runtime.rememberUpdatedState<(Int) -> Unit> { zoomBy(it) }
    /** Where each thing in view is drawn, in the contents' own pixels (for the rubber band). */
    fun measured(box: androidx.compose.ui.layout.LayoutCoordinates): Map<String, RubberBand.Box> {
        if (!box.isAttached) return emptyMap()
        val keys = shownNow.mapTo(HashSet(), ::keyOf)
        return thingAt.filter { (k, c) -> k in keys && c.isAttached }.mapValues { (_, c) ->
            box.localBoundingBoxOf(c, clipBounds = true).let { r -> RubberBand.Box(r.left, r.top, r.right, r.bottom) } }
    }

    LaunchedEffect(loc, asking, searching) { androidx.compose.runtime.snapshotFlow { typingPath.value }.collect { typing ->
        if (asking == null && !searching && !typing) runCatching { focus.requestFocus() } } }

    // the screen and the path bar where they are drawn: a press anywhere but the bar puts a typed path away (PathBar)
    val screenAt = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(2) }
    val editingNow by androidx.compose.runtime.rememberUpdatedState(typingPath)
    // everything the two halves of the screen read and do, in one holder (BrowseParts)
    parts.lib = lib; parts.prefs = prefs; parts.loc = loc; parts.clip = clip; parts.onClip = onClip; parts.onOpen = onOpen;
    parts.onArchive = onArchive; parts.onNewTab = onNewTab; parts.put = put; parts.computer = computer; parts.readOnly = readOnly;
    parts.collection = collection; parts.fixed = fixed; parts.q = q; parts.deepOn = deepOn; parts.deepRunning = deepRunning; parts.insideOn = insideOn;
    parts.narrowOn = narrowOn; parts.narrow = narrow; parts.showHidden = showHidden; parts.gridOn = gridOn; parts.canArrange = canArrange;
    parts.zoom = zoom; parts.picking = picking; parts.items = items; parts.shown = shown; parts.chosen = chosen; parts.placed = placed;
    parts.arranged = arranged; parts.sortNow = sortNow; parts.listState = listState; parts.listThumb = listThumb; parts.gridScrolls = gridScrolls;
    parts.gridUndo = gridUndo; parts.density = density; parts.inv = inv; parts.spot = spot; parts.roles = roles; parts.folderRole = folderRole;
    parts.offers = offers; parts.thingAt = thingAt; parts.boxRef = boxRef; parts.ctxGone = ctxGone; parts.mods = mods; 
    
    
    
    
    
    parts.selecting = selecting; parts.inRecord = inRecord; parts.custom = custom; parts.deepNote = deepNote;
    parts.count = listing?.getOrNull()?.size; parts.shownCrumbs = shownCrumbs; parts.screenAt = screenAt; parts.onBack = onBack;
    parts.onForward = onForward; parts.onMenu = onMenu; parts.onHome = onHome; parts.onUp = onUp; parts.split = split; parts.splitOn = splitOn;
    parts.zoomSpan = zoomSpan; parts.zoomRows = zoomRows; parts.click = ::click; parts.toggle = ::toggle; parts.dropped = ::dropped;
    parts.closed = ::closed; parts.rename = ::rename; parts.editInEumeter = { editInEumeter(it) }; parts.ask = ::ask;
    parts.startArranging = ::startArranging; parts.arrangeHere = ::arrangeHere; parts.entryOf = { entryOf(it) }; parts.pasteBlock = ::pasteBlock; parts.pasteHere = ::pasteHere;
    parts.copyLocation = ::copyLocation; parts.zoomBy = ::zoomBy; parts.openIt = { openIt(it) }; parts.cutOk = ::cutOk;
    parts.copyPaths = { copyPaths(it) }; parts.leaveSelection = ::leaveSelection; parts.pasteInto = ::pasteInto; parts.makeLink = { makeLink(it) };
    parts.measured = ::measured; parts.shownNow = { shownNow }; parts.dropInto = { dir, key -> dropInto(dir, key) }
    Column(Modifier.fillMaxSize().onGloballyPositioned { screenAt[0] = it }.pointerInput(Unit) {
        // A CLICK ELSEWHERE AND THE PATH GOES BACK TO ITS CRUMBS (Jim, 2026-11-30): a click on a folder with nothing
        // focusable under it (an empty folder, the space beside the rows) left the typed path standing
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                if (e.type != PointerEventType.Press) continue
                // A PRESS ELSEWHERE WHILE A NAME IS BEING TYPED takes the name, and is that press's one thing
                if (acts.renaming != null) {
                    val me = screenAt[0]; val field = acts.renameAt
                    val at = e.changes.firstOrNull()?.position
                    val inField = me != null && field != null && at != null && me.isAttached && field.isAttached && me.localBoundingBoxOf(field).contains(at)
                    if (!inField) { e.changes.forEach { it.consume() }; acts.renameAway?.invoke() ?: run { acts.renaming = null } }
                    continue
                }
                if (!editingNow.value) continue
                val me = screenAt[0]; val bar = screenAt[1]
                val p = e.changes.firstOrNull()?.position ?: continue
                val inBar = me != null && bar != null && me.isAttached && bar.isAttached && me.localBoundingBoxOf(bar).contains(p)
                if (!inBar) editingPath = false
            }
        }
    }.focusRequester(focus).focusable().onKeyEvent { e ->
        if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
        // (a name is being typed in its line: the keys are the field's)
        if (acts.renaming != null) return@onKeyEvent false
        val ctrl = e.isCtrlPressed || e.isMetaPressed; val shift = e.isShiftPressed; val alt = e.isAltPressed
        val cur = shown.getOrNull(cursor)
        val t = if (selected.isNotEmpty()) chosen else listOfNotNull(cur)
        fun move(to: Int) { if (shown.isEmpty()) return; kbd = true; cursor = to.coerceIn(0, shown.lastIndex)
            if (shift) { plain = false; selected = selected + keyOf(shown[cursor]) }
            // the one thing selected goes with the arrows
            else if (plain && selected.size == 1) { selected = setOf(keyOf(shown[cursor])); anchor = keyOf(shown[cursor]) }
            bringIntoView(cursor) }
        when {
            (alt && e.key == Key.DirectionUp) || (e.key == Key.Backspace && !ctrl) -> { parentOf(loc)?.let { onUp(it) }; parentOf(loc) != null }
            alt && (e.key == Key.Enter || e.key == Key.NumPadEnter) -> { if (t.size == 1) ask("details", t); true }
            alt && e.key == Key.DirectionDown -> { cur?.takeIf { it.isDir }?.let(::openIt); cur?.isDir == true }
            alt -> false
            e.key == Key.DirectionDown -> { move(if (cursor < 0) 0 else cursor + columns()); true }
            e.key == Key.DirectionUp -> { move(if (cursor < 0) 0 else cursor - columns()); true }
            e.key == Key.DirectionRight && gridOn -> { move(cursor + 1); true }
            e.key == Key.DirectionLeft && gridOn -> { move(cursor - 1); true }
            e.key == Key.MoveHome -> { move(0); true }
            e.key == Key.MoveEnd -> { move(shown.lastIndex); true }
            e.key == Key.PageDown -> { move(cursor + 10 * columns()); true }
            e.key == Key.PageUp -> { move(cursor - 10 * columns()); true }
            // CTRL+ENTER: the folder at the cursor in a new tab (GNOME's Files)
            ctrl && (e.key == Key.Enter || e.key == Key.NumPadEnter) && onNewTab != null -> { cur?.takeIf { it.isDir }?.let { onNewTab(it.loc) }; cur?.isDir == true }
            e.key == Key.Enter || e.key == Key.NumPadEnter -> { cur?.let(::openIt); cur != null }
            e.key == Key.Spacebar && cur != null && !ctrl -> { toggle(cur); true }
            e.key == Key.Escape && ctx != null -> { ctx = null; true }
            e.key == Key.Escape -> when { arranging -> { arranging = false; true }; selecting -> { leaveSelection(); true }; searching -> { searching = false; query = ""; true }; else -> false }
            ctrl && e.key == Key.A -> { plain = false; selected = shown.map(::keyOf).toSet(); true }
            // CTRL+SHIFT+C: this folder's location to the clipboard, nothing else changing on the screen (GNOME's Copy Location)
            ctrl && shift && e.key == Key.C -> { copyLocation(loc); true }
            ctrl && e.key == Key.C && !readOnly -> { if (t.isNotEmpty()) { onClip(Clip(t, false)); lib.lastNote = "Copied. Paste where it should go" }; true }
            ctrl && e.key == Key.X && !readOnly -> { if (t.isNotEmpty() && cutOk(t)) { onClip(Clip(t, true)); lib.lastNote = "Cut. Paste where it should go" }; true }
            ctrl && e.key == Key.V -> { pasteHere(); true }
            // SHIFT+DELETE: gone at once, never to the trash — asked first, in words that say so (GNOME's Files)
            e.key == Key.Delete && shift && !readOnly && lib.canDeleteForever -> { delete(t, forGood = true); true }
            e.key == Key.Delete && (!readOnly || inRecord || special != null) -> { delete(t); true }
            ctrl && e.key == Key.M && !readOnly -> { t.singleOrNull()?.let { makeLink(it) }; true }
            // ZOOM: Ctrl and + / − / 0, kept for the list and the grid apart (Zoom)
            ctrl && (e.key == Key.Equals || e.key == Key.Plus || e.key == Key.NumPadAdd) -> { zoomBy(1); true }
            ctrl && (e.key == Key.Minus || e.key == Key.NumPadSubtract) -> { zoomBy(-1); true }
            ctrl && (e.key == Key.Zero || e.key == Key.NumPad0) -> { zoomBy(0); true }
            e.key == Key.F3 && split != null -> { split(); true }
            e.key == Key.F2 && !readOnly -> {
                // several picked: rename them together (GNOME's F2 on a selection)
                rename(t)
                true
            }
            // GNOME's Ctrl+S (select what matches a pattern) and Ctrl+Shift+I (the selection turned inside out)
            ctrl && e.key == Key.S -> { ask("match", emptyList()); true }
            ctrl && shift && e.key == Key.I -> { selected = shown.map(::keyOf).toSet() - selected; true }
            ctrl && shift && e.key == Key.N && !fixed -> { ask("new", emptyList()); true }
            ctrl && e.key == Key.H -> { prefs.chooseHidden(!showHidden); true }
            ctrl && e.key == Key.F -> { searching = true; true }
            ctrl && e.key == Key.L -> { pathSeed = null; editingPath = lib.pathOf(loc) != null; true }
            // "/" or "~" typed in a folder: the path bar, to type a path from there (GNOME's Files)
            !ctrl && (e.utf16CodePoint == '/'.code || e.utf16CodePoint == '~'.code) && lib.pathOf(loc) != null -> {
                pathSeed = if (e.utf16CodePoint == '/'.code) "/" else "~/"; editingPath = true; true }
            // SHIFT+F10 or the Menu key: the menu of what is picked, under the cursor's row (GNOME's Files)
            (shift && e.key == Key.F10) || e.key == Key.Menu -> {
                val at = cur?.let { thingAt[keyOf(it)] }?.takeIf { it.isAttached }?.let { c -> boxRef[0]?.takeIf { b -> b.isAttached }?.localBoundingBoxOf(c, clipBounds = false) }
                ctx = Ctx(cur, at?.let { Offset(it.left + 24f, it.bottom) } ?: Offset(24f, 24f)); true }
            e.key == Key.F5 || (ctrl && e.key == Key.R) -> { tick++; true }
            // CTRL+.: a terminal here (GNOME's "Open in Console")
            ctrl && e.key == Key.Period && lib.canTerminal && !readOnly && !collection -> { lib.openTerminal(loc); true }
            ctrl && e.key == Key.D && !Gathered.isOne(loc) -> { prefs.toggleBookmark(loc, lib.label(loc)); true }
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
        BrowseTop(parts)

        // ── the contents ──
        val r = listing
        when {
            r == null -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp))
            r.isFailure -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(r.exceptionOrNull()?.message ?: "This folder can't be read.", color = MaterialTheme.colorScheme.error)
                if (lib.fullAccess == false) FilledTonalButton(onClick = { lib.requestFullAccess() }) { EuLabel("Allow access to all files") }
            }
            else -> BrowseContents(parts)
        }
    }

    // ── the asks ──
    BrowseAsks(lib, prefs, loc, asking, { asking = it }, targets, listing?.getOrNull(), shown, selected, { selected = it },
        roles, folderRole, offers, scope, readOnly, inv, tracked = spot != null, put = put, onOpen = onOpen,
        leaveSelection = { leaveSelection() }, makeNew = { n, file -> makeNew(n, file) }, renameWithUndo = { i, n -> renameWithUndo(i, n) },
        renameManyWithUndo = { pairs -> renameManyWithUndo(pairs) }, eumeters = { eumeters(it) }, deleter = deleter,
        fromTemplate = { t -> fromTemplate(t) }, closed = { closed(it) }, cutOk = { cutOk(it) },
        entryOf = { entryOf(it) }, copyPaths = { copyPaths(it) })

    // (a name already taken where a paste lands is asked by the window's paster: PasteAsks)
    if (paster == null) PasteAsks(put)
    }
}

/** THE BAR WHILE SELECTING of a folder's screen. */
@Composable
private fun BrowseSelectionBar(lib: FilesHost, prefs: UiPrefs, loc: Loc, selectedCount: Int, shown: List<Item>, chosen: List<Item>, readOnly: Boolean,
                               computer: Boolean, inRecord: Boolean, roles: Map<String, RecordRole>, offers: Set<String>, spot: Pair<String, String>?,
                               moreMenu: Boolean, onMore: (Boolean) -> Unit, select: (Set<String>) -> Unit, leaveSelection: () -> Unit,
                               onClip: (Clip?) -> Unit, cutOk: (List<Item>) -> Boolean, rename: (List<Item>) -> Unit, ask: (String, List<Item>) -> Unit,
                               openIt: (Item) -> Unit, onOpen: (Loc) -> Unit, onArchive: (Item) -> Unit, copyPaths: (List<Item>) -> Unit,
                               special: PlaceActs? = null) {
    // On a phone six icons squeezed the title into three lines ("1 / selec / ted"). A narrow bar now keeps the
    // three everyone looks for — Select all, Share, Delete — and the ⋮, where Copy and Move are WORDS (U64:
    // Share and Select all used to be the ones buried); the title never wraps.
    BoxWithConstraints(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer)) {
    val roomy = maxWidth >= 520.dp
    val selectAll = { select(shown.filter { !lib.picking || (!it.isDir && lib.pickAccepts(it)) }.map(::keyOf).toSet()) }
    val shareable = !readOnly && lib.canShare && chosen.isNotEmpty() && chosen.none { it.isDir }
    // the family's selection bar (eu-look EuSelectionBar): Close, "3 selected", the size picked, the actions
    com.eumeter.look.EuSelectionBar(selectedCount, onClose = { leaveSelection() },
        subtitle = chosen.filter { !it.isDir }.sumOf { it.size }.takeIf { it > 0 }?.let { humanSize(it) }) {
        IconButton(onClick = selectAll) { Icon(Icons.Outlined.SelectAll, "Select all") }
        if (special != null) special.picked(chosen, leaveSelection)
        else if (lib.picking) {
            // CHOOSING FOR ANOTHER APP: the one act is handing them back
            FilledTonalButton(enabled = chosen.any { !it.isDir }, onClick = { lib.pick(chosen.filter { !it.isDir }) }, modifier = Modifier.padding(end = 8.dp)) {
                EuLabel(if (chosen.size > 1) "Send ${chosen.size}" else "Send") }
        } else {
        if (!readOnly) {
            if (roomy) {
                IconButton(enabled = chosen.isNotEmpty(), onClick = { onClip(Clip(chosen, move = false)); leaveSelection() }) { Icon(Icons.Outlined.ContentCopy, "Copy") }
                IconButton(enabled = chosen.isNotEmpty(), onClick = { if (cutOk(chosen)) { onClip(Clip(chosen, move = true)); leaveSelection() } }) { Icon(Icons.Outlined.ContentCut, "Cut") }
            }
            // RENAME, ONE CLICK (Jim: "my f2 key is used for brightness"): one thing, or several together
            if (roomy) com.eumeter.look.EuIconAction(Icons.Outlined.DriveFileRenameOutline, "Rename", enabled = chosen.isNotEmpty(),
                tooltip = if (computer) com.eumeter.look.EuMouseTooltip else null, onClick = { rename(chosen) })
            if (shareable) IconButton(onClick = { lib.shareItems(chosen) }) { Icon(Icons.Outlined.Share, "Share") }
            IconButton(enabled = chosen.isNotEmpty(), onClick = { ask("delete", chosen) }) { EuDeleteIcon("Delete") }
        } else if (inRecord && chosen.isNotEmpty() && chosen.any { roles[keyOf(it)]?.item != null }) {
            IconButton(onClick = { ask("delete", chosen) }) { EuDeleteIcon("Delete in eumeter") }
        }
        if (chosen.isNotEmpty()) Box {
            IconButton(onClick = { onMore(true) }) { Icon(Icons.Outlined.MoreVert, "More") }
            DropdownMenu(expanded = moreMenu, onDismissRequest = { onMore(false) }) {
                ItemMenu(lib, prefs, loc, chosen, readOnly, basics = false, spot = spot, roles = roles, offers = offers, close = { onMore(false) },
                    open = openIt, onOpen = onOpen, onArchive = { leaveSelection(); onArchive(it) },
                    ask = { w, t -> ask(w, t) }, clip = { c -> if (!c.move || cutOk(c.items)) { onClip(c); leaveSelection() } }, copyPaths = copyPaths,
                    done = { leaveSelection() }, clipWords = !roomy, deleteForever = { x -> ask("delete-forever", x) })
            }
        }
        }
    }
    }
}

/** THE SEARCH of a folder's screen: the field, Subfolders / Contents, the chips of kind and time, the note of a search below. */
@Composable
private fun BrowseSearch(lib: FilesHost, query: String, onQuery: (String) -> Unit, insideOn: Boolean, deep: Boolean, onDeep: (Boolean) -> Unit,
                         collection: Boolean, readOnly: Boolean, inside: Boolean, onInside: (Boolean) -> Unit, narrow: SearchNarrow.Choice,
                         onKinds: (String) -> Unit, onSpan: (String) -> Unit, narrowFrom: String, onFrom: (String) -> Unit,
                         narrowTo: String, onTo: (String) -> Unit, deepNote: String?, deepOn: Boolean) {
    val sf = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { sf.requestFocus() } }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        com.eumeter.look.EuSearchField(query, onQuery, Modifier.weight(1f).focusRequester(sf), placeholder = (if (insideOn) "Names and contents, " else "Search ") + if (deep) "here and below" else "this folder")
        Spacer(Modifier.width(8.dp))
        if (!collection) FilterChip(selected = deep, onClick = { onDeep(!deep) }, label = { EuLabel("Subfolders") })
        if (lib.canReadText && !readOnly) { Spacer(Modifier.width(8.dp)); FilterChip(selected = inside, onClick = { onInside(!inside) }, label = { EuLabel("Contents") }) }
    }
    // WHAT AND WHEN: one quiet row of chips that scrolls sideways (a phone's width holds four); any of the kinds, one span
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        SearchNarrow.Kind.entries.forEach { k ->
            FilterChip(selected = k in narrow.kinds, onClick = { onKinds(narrow.toggled(k).kinds.joinToString(",") { it.name }) }, label = { EuLabel(k.label) })
        }
        Box(Modifier.padding(horizontal = 2.dp).width(1.dp).height(20.dp).background(MaterialTheme.colorScheme.outlineVariant))
        SearchNarrow.Span.entries.forEach { s ->
            FilterChip(selected = narrow.span == s, onClick = { onSpan(narrow.toggled(s).span?.name.orEmpty()) }, label = { EuLabel(s.label) })
        }
    }
    if (narrow.span == SearchNarrow.Span.CUSTOM) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        @Composable fun day(label: String, value: String, set: (String) -> Unit) = com.eumeter.look.EuOutlinedTextField(value = value, onValueChange = set, singleLine = true,
            label = { Text(label) }, placeholder = { Text("2026-12-06") }, isError = value.isNotBlank() && SearchNarrow.parseDay(value) == null, modifier = Modifier.weight(1f))
        day("From", narrowFrom, onFrom)
        day("To", narrowTo, onTo)
    }
    deepNote?.takeIf { deepOn }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)) }
}

/** What a folder holds, for its details: what is straight in it, and with everything inside, told apart (Jim, 2026-12-17: "just straight"). */
internal class Inside(val here: Int, val all: Int, val bytes: Long) {
    fun words() = (if (here == 0 && all == 0) "empty" else "%,d here".format(here) + if (all > here) ", %,d with everything inside".format(all) else "") +
        if (bytes > 0) " · " + humanSize(bytes) else ""
}

/**
 * THE ASKS of a folder's screen (new, rename, delete, templates, compress, move/copy to, details): what [asking] names,
 * about [targets]. Its own function since 2026-12-13: as part of [BrowseScreen] that one function grew past what
 * Android's verifier takes (over 330 registers), and eufiles on the phone stopped at every start.
 */
@Composable
private fun BrowseAsks(lib: FilesHost, prefs: UiPrefs, loc: Loc, asking: String?, setAsking: (String?) -> Unit, targets: List<Item>,
                       /** What the folder holds, once listed. */
                       here: List<Item>?, shown: List<Item>, selected: Set<String>, select: (Set<String>) -> Unit,
                       roles: Map<String, RecordRole>, folderRole: RecordRole?, offers: Set<String>, scope: kotlinx.coroutines.CoroutineScope,
                       readOnly: Boolean, inv: com.eumeter.ui.files.core.Inventory?, tracked: Boolean, put: Paster, onOpen: (Loc) -> Unit,
                       leaveSelection: () -> Unit, makeNew: (String, Boolean) -> Unit, renameWithUndo: (Item, String) -> Unit,
                       renameManyWithUndo: (List<Pair<Item, String>>) -> Unit, eumeters: (Item) -> Boolean, deleter: Deleter,
                       fromTemplate: (Item) -> Unit, closed: (Loc) -> Boolean, cutOk: (List<Item>) -> Boolean,
                       entryOf: (Item) -> com.eumeter.ui.files.core.InvEntry?, copyPaths: (List<Item>) -> Unit) {
    when (asking) {
        "new", "newfile" -> {
            val file = asking == "newfile"
            var name by rememberSaveable(asking, stateSaver = TextFieldValue.Saver) { mutableStateOf(if (file) TextFieldValue("New document.txt", TextRange(0, 12)) else TextFieldValue("")) }
            NameDialog(if (file) "New file" else "New folder", name, { name = it }, if (file) "Make" else "Make",
                ok = name.text.isNotBlank() && '/' !in name.text, onDismiss = { setAsking(null) }) {
                setAsking(null); val n = name.text.trim()
                // A name already here makes nothing — and an Undo offered for it would bin what was there before
                // (a linked folder hands back the existing one without a word). So: said, and nothing registered.
                val there = here.orEmpty().firstOrNull { it.name.equals(n, ignoreCase = true) }
                if (there != null) lib.problem = "“${there.name}” is already here."
                else {
                    // The Undo is registered when the host says it MADE it (not when it was asked to), and only where
                    // undoing — which deletes — keeps the thing in a trash: by then the folder may hold something.
                    // A dot-name may be hidden from this listing, so its being new can't be known: no Undo for it.
                    makeNew(n, file)
                }
            }
        }
        "rename" -> targets.singleOrNull()?.let { it0 ->
            // the name selected up to its extension, as file managers do
            val stem = stemEnd(it0.name, it0.isDir)
            var name by rememberSaveable(it0, stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(it0.name, TextRange(0, stem))) }
            NameDialog("Rename", name, { name = it }, "Rename", ok = name.text.isNotBlank() && name.text != it0.name && '/' !in name.text,
                onDismiss = { setAsking(null) }) {
                setAsking(null); leaveSelection(); val n = name.text.trim()
                // a taken name renames nothing: said, and no Undo that would act on the other file
                val taken = here.orEmpty().firstOrNull { it.loc != it0.loc && it.name.equals(n, ignoreCase = true) }
                if (taken != null) lib.problem = "“${taken.name}” is already here."
                // the Undo only once the rename has happened (a refused one would "undo" onto whatever holds that name)
                else renameWithUndo(it0, n)
            }
        } ?: run { setAsking(null) }
        // SEVERAL AT ONCE (BatchRename): find and replace, or one name and a number each
        "rename-many" -> RenameManyDialog(targets, others = here.orEmpty().filter { o -> targets.none { it.loc == o.loc } }.map { it.name },
            ignoreCase = lib.deviceNoun == "phone", onDismiss = { setAsking(null) }) { pairs ->
            setAsking(null); leaveSelection()
            renameManyWithUndo(pairs)
        }
        // SELECT WHAT MATCHES ("*.png"): added to what is already picked
        "match" -> {
            var pattern by rememberSaveable(asking, stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
            val hits = shown.filter { NamePattern.matches(pattern.text, it.name) }
            NameDialog("Select matching", pattern, { pattern = it }, if (pattern.text.isBlank()) "Select" else "Select ${hits.size}", ok = hits.isNotEmpty(),
                onDismiss = { setAsking(null) }, hint = "*.png, or part of a name") {
                setAsking(null); select(selected + hits.map(::keyOf))
            }
        }
        "delete" -> {
            // what can't simply go: something of eumeter's that isn't deleted from here (the dialog says why), or files of the
            // person's own in eumeter's folder (what refers to them, and that the deletion travels)
            val own = targets.filter { !eumeters(it) }
            val theirs = targets.filter { eumeters(it) }
            val extra = own.mapNotNull { i -> RecordRoles.whereOf(lib, i)?.let { w ->
                com.eumeter.ui.files.core.RecordParts.rawDeleteWords(w, roles[keyOf(i)]?.cabinetName, lib.eusyncHere) } }.filter { it.isNotEmpty() }.distinct()
            when {
                targets.isEmpty() -> setAsking(null)
                targets.size == 1 && theirs.size == 1 -> EumeterStaysDialog(lib, targets[0], roles[keyOf(targets[0])], onDone = { setAsking(null); leaveSelection() })
                else -> AlertDialog(onDismissRequest = { setAsking(null) },
                    title = { Text(when { theirs.size == 1 -> "“${theirs[0].name}” is eumeter's"; theirs.isNotEmpty() -> counted(theirs.size, "item") + " are eumeter's"
                        own.size == 1 -> "Delete “${own[0].name}”?"; else -> "Delete ${counted(own.size, "item")}?" }) },
                    text = { Text(listOfNotNull(
                        if (theirs.isEmpty()) null else "eumeter keeps " + (if (theirs.size == 1) "it" else "them") + " in its record, and not everything chosen can be asked of it from here. " +
                            (if (own.isEmpty()) "Choose one at a time." else "The other ${counted(own.size, "item")} can go."),
                        if (own.isEmpty()) null else lib.deleteWords(own)).plus(extra).joinToString("\n\n")) },
                    confirmButton = { if (own.isNotEmpty()) TextButton(onClick = { setAsking(null); deleter.delete(own) { leaveSelection() } }) {
                        EuLabel(if (theirs.isEmpty()) "Move to the trash" else "Move the other ${own.size} to the trash") } },
                    dismissButton = { TextButton(onClick = { setAsking(null) }) { EuLabel(if (own.isEmpty()) "OK" else "Cancel") } })
            }
        }
        // NEW FROM A TEMPLATE (GNOME's "New Document"): the templates folder's files; the one chosen is copied here and named
        "templates" -> {
            val tl = lib.templatesLoc
            val list by produceState<List<Item>?>(null, tl) {
                value = if (tl == null) emptyList() else withContext(Dispatchers.IO) {
                    runCatching { listAny(lib, tl, false).filter { !it.isDir }.sortedWith(NaturalNames.ITEMS) }.getOrDefault(emptyList()) }
            }
            AlertDialog(onDismissRequest = { setAsking(null) }, title = { Text("New from a template") }, text = {
                BarColumn(Modifier.heightIn(max = 360.dp)) {
                    val l = list
                    when {
                        l == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                        l.isEmpty() -> SelectionContainer { Text("Files put in " + (tl?.let { lib.pathOf(it) ?: lib.label(it) } ?: "the templates folder") +
                            " are offered here: each new one starts as a copy of it.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        else -> l.forEach { t ->
                            Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { setAsking(null); fromTemplate(t) }.padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                ItemThumb(lib, t, 32.dp); Spacer(Modifier.width(12.dp))
                                Text(t.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }, confirmButton = { if (tl != null && list?.isEmpty() == true) TextButton(onClick = { setAsking(null); onOpen(tl) }) { EuLabel("Open the templates folder") } },
                dismissButton = { TextButton(onClick = { setAsking(null) }) { EuLabel("Cancel") } })
        }
        // this folder itself (a room's, a cabinet's): eumeter is asked
        "delete-here" -> EumeterStaysDialog(lib, Item(loc, if (Virtual.isVirtual(loc)) Virtual.label(lib, loc) else lib.label(loc), true), folderRole, onDone = { setAsking(null) })
        "zip" -> {
            val t = targets
            var name by remember { mutableStateOf(TextFieldValue((if (t.size == 1) t[0].name.substringBeforeLast('.').ifEmpty { t[0].name } else lib.label(loc)) + ".zip")) }
            NameDialog("Compress " + if (t.size == 1) "“${t[0].name}”" else counted(t.size, "item"), name, { name = it }, "Compress",
                ok = name.text.isNotBlank() && '/' !in name.text, onDismiss = { setAsking(null) }) {
                setAsking(null); leaveSelection(); val n = name.text.trim(); lib.compress(t, loc, if (n.endsWith(".zip", true)) n else "$n.zip")
            }
        }
        "move-to", "copy-to" -> {
            val move = asking == "move-to"
            val t = targets
            // eumeter's own are never moved as files (cutOk says why); a copy of them is fine
            if (t.isEmpty() || (move && !cutOk(t))) setAsking(null)
            else FolderChooser(lib, prefs, t, move, here = loc, closed = closed, onDismiss = { setAsking(null) }) { c, into ->
                setAsking(null); leaveSelection()
                // not the clipboard's paste: whatever waits there to be pasted still waits
                put.paste(c, into, here = if (into == loc) here?.map { it.name } else null, fromClipboard = false)
            }
        }
        "details" -> targets.singleOrNull()?.let { i ->
            val e = entryOf(i)
            val path = lib.pathOf(i.loc)
            // a folder's size is worth the walk, off the main thread
            val inside by produceState<Inside?>(null, i) {
                if (i.isDir) value = withContext(Dispatchers.IO) {
                    var things = 0; var bytes = 0L; var dirs = 0
                    // what is straight in it, as its row counts and its page lists (hidden files only where they are shown)
                    val straight = i.children ?: runCatching { listAny(lib, i.loc, prefs.showHidden).size }.getOrDefault(0)
                    val queue = ArrayDeque(listOf(i.loc))
                    while (queue.isNotEmpty() && dirs < 20_000) {
                        val d = queue.removeFirst(); dirs++
                        for (k in runCatching { listAny(lib, d, true) }.getOrDefault(emptyList())) { things++; if (k.isDir) queue += k.loc else bytes += k.size }
                    }
                    Inside(straight, things, bytes)
                }
            }
            AlertDialog(onDismissRequest = { setAsking(null) }, title = { Text(i.name) }, text = {
                BarColumn {
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(path ?: lib.crumbs(i.loc).joinToString(" › ") { it.first }.ifEmpty { lib.label(i.loc) })
                        i.link?.let { Text("Link to $it", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        Text(listOfNotNull(if (i.isDir) "Folder" else FileKinds.of(i.name, i.mime).label,
                            if (i.isDir) inside?.let { it.words() } ?: "counting…" else humanSize(i.size),
                            i.modified.takeIf { it > 0 }?.let { "changed " + dateTime(it) }).joinToString(" · "),
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        i.mime?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        if (e != null && inv != null && !e.isDir) {
                            val locs = lib.catalog.locations(inv, e)
                            if (locs.isEmpty()) Text("Only here, not kept anywhere else.")
                            locs.forEach { l -> Text(when (l) {
                                is com.eumeter.ui.files.core.Catalog.Location.Cloud -> "Kept in ${l.provider}"
                                is com.eumeter.ui.files.core.Catalog.Location.Backup -> "In your eumeter backup"
                                is com.eumeter.ui.files.core.Catalog.Location.Device -> "Also on ${l.name}"
                            }) }
                        } else if (!tracked && !i.isDir && !readOnly) Text("Not in a tracked folder, so eufiles doesn't know of other copies.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                // WHO MAY DO WHAT (GNOME's Properties › Permissions), where the host has them (a computer)
                if (!readOnly) PermsBlock(lib, prefs, i)
                }
            }, confirmButton = { TextButton(onClick = { setAsking(null) }) { EuLabel("Done") } },
                dismissButton = { if (path != null) TextButton(onClick = { copyPaths(listOf(i)) }) { EuLabel("Copy path") } })
        } ?: run { setAsking(null) }
    }
}

/** While another app is choosing: hand [i] back when it is of a kind that app asked for, else say why it can't be chosen. */
internal fun pickOrSay(lib: FilesHost, i: Item) {
    if (lib.pickAccepts(i)) lib.pick(i) else lib.problem = "“${i.name}” isn't ${lib.pickWants}: the app that asked only takes ${lib.pickWants}."
}

/** A tap on a file outside a folder listing (Recent, Starred, a search hit): opens it — or, while another app is choosing, hands it back (U67). */
internal fun openOrPick(lib: FilesHost, i: Item) {
    if (lib.picking) pickOrSay(lib, i) else if (Virtual.isVirtual(i.loc)) Virtual.open(lib, i) else lib.openItem(i)
}

/** Asks eumeter to delete [items] of its record: its one prompt offers archiving, and deleting for good beside it. Nothing is asked here first. */
internal suspend fun askDelete(lib: FilesHost, items: List<com.eumeter.ui.files.core.RecordAsk.Item>, again: () -> Unit) {
    val req = com.eumeter.ui.files.core.RecordAsk.Request(com.eumeter.ui.files.core.RecordAsk.DELETE, items.distinctBy { it.kind to it.uid })
    val why = withContext(Dispatchers.IO) {
        runCatching { lib.askEumeter(req.op, com.eumeter.ui.files.core.RecordAsk.args(req)) }.getOrElse { it.message ?: "eumeter didn't answer." } }
    sayAsked(lib, why, items.map { it.uid }, again)
}

/**
 * A THING OF EUMETER'S THAT CAN'T BE DELETED FROM HERE: eumeter's machinery, something it has deleted already, or an eumeter
 * that can't be asked now. Why it stays, and where it is done instead.
 */
@Composable
private fun EumeterStaysDialog(lib: FilesHost, item: Item, role: RecordRole?, onDone: () -> Unit) {
    val where = role?.where ?: RecordRoles.whereOf(lib, item)
    val why = when {
        role?.gone == true && where?.part == com.eumeter.ui.files.core.RecordParts.Part.ROOM ->
            "eumeter has deleted this room already. It keeps the folder, with everything recorded in it, so that Deleted rooms can bring it back."
        role?.gone == true -> "eumeter has deleted or archived this note already. This is an old copy, which the phone clears away when it next writes."
        role?.item != null -> "eumeter keeps it in its record, so eumeter does the deleting. " +
            (if (lib.recordConnected) "It can't be asked from here right now" + (if (lib.deviceNoun == "computer") " (is it running?)" else "") + ": delete it in eumeter."
            else "Delete it in eumeter.")
        where != null -> com.eumeter.ui.files.core.RecordParts.whyNot(where, lib.eusyncHere).ifEmpty { "eumeter keeps this." }
        else -> "eumeter keeps this in its record. Change it in eumeter."
    }
    AlertDialog(onDismissRequest = onDone, title = { Text("“${item.name}” stays") }, text = { Text(why) },
        confirmButton = { TextButton(onClick = onDone) { EuLabel("OK") } })
}

@Composable
private fun NameDialog(title: String, value: TextFieldValue, onValue: (TextFieldValue) -> Unit, verb: String, ok: Boolean, onDismiss: () -> Unit,
                       hint: String = "Name", onOk: () -> Unit) {
    val f = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { f.requestFocus() } }
    com.eumeter.look.EuFieldBox(onDismissRequest = onDismiss, title = title,
        content = { _ -> com.eumeter.look.EuOutlinedTextField(value = value, onValueChange = onValue, singleLine = true, placeholder = { Text(hint) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { if (ok) onOk() }),
            modifier = Modifier.focusRequester(f).onKeyEvent { e -> if (e.type == KeyEventType.KeyDown && (e.key == Key.Enter || e.key == Key.NumPadEnter) && ok) { onOk(); true } else false }) },
        confirmButton = { TextButton(enabled = ok, onClick = onOk) { EuLabel(verb) } },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } })
}

/**
 * RENAME SEVERAL (GNOME's Files: F2 on a selection): find a piece of text in every name and replace it, or give
 * them one name and a number each. What each will be called is shown before anything is done, and a set of names
 * that can't be used says why ([BatchRename.problem]). [onRename]: the ones that change, with their new names.
 */
@Composable
private fun RenameManyDialog(items: List<Item>, others: List<String>, ignoreCase: Boolean, onDismiss: () -> Unit, onRename: (List<Pair<Item, String>>) -> Unit) {
    var numbering by rememberSaveable { mutableStateOf(false) }
    var find by rememberSaveable { mutableStateOf("") }
    var with by rememberSaveable { mutableStateOf("") }
    var base by rememberSaveable { mutableStateOf("") }
    val old = items.map { it.name }
    val new = if (numbering) (if (base.isBlank()) old else BatchRename.numbered(old, items.map { it.isDir }, base)) else BatchRename.replaced(old, find, with)
    val changing = items.zip(new).filter { it.first.name != it.second }
    val problem = if (changing.isEmpty()) null else BatchRename.problem(old, new, others, ignoreCase)
    val f = remember { FocusRequester() }
    LaunchedEffect(numbering) { runCatching { f.requestFocus() } }
    com.eumeter.look.EuFieldBox(onDismissRequest = onDismiss, title = "Rename " + counted(items.size, "item"),
        content = { _ ->
            // the names can be many: they scroll with their bar, in a place of their own inside the box (which scrolls itself where it is low)
            BarColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !numbering, onClick = { numbering = false }, label = { EuLabel("Find and replace") })
                    FilterChip(selected = numbering, onClick = { numbering = true }, label = { EuLabel("Name and number") })
                }
                if (numbering) com.eumeter.look.EuOutlinedTextField(value = base, onValueChange = { base = it }, singleLine = true, label = { Text("Name") }, modifier = Modifier.fillMaxWidth().focusRequester(f))
                else {
                    com.eumeter.look.EuOutlinedTextField(value = find, onValueChange = { find = it }, singleLine = true, label = { Text("Find") }, modifier = Modifier.fillMaxWidth().focusRequester(f))
                    com.eumeter.look.EuOutlinedTextField(value = with, onValueChange = { with = it }, singleLine = true, label = { Text("Replace with") }, modifier = Modifier.fillMaxWidth())
                }
                if (problem != null) Text(problem, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                else if (changing.isEmpty()) Text(if (numbering) "Type the name they share: each gets it and a number." else "Type what to find in the names.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SelectionContainer { Column {
                    changing.take(50).forEach { (i, n) -> Text(i.name + "  →  " + n, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    if (changing.size > 50) Text("… and %,d more".format(changing.size - 50), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } }
            }
        },
        confirmButton = { TextButton(enabled = changing.isNotEmpty() && problem == null, onClick = { onRename(changing) }) {
            EuLabel(if (changing.isEmpty()) "Rename" else "Rename ${changing.size}") } },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } })
}

/** What a row or a tile of a folder does. One for the whole folder, filled afresh as the screen is drawn; only read when something happens. */
@androidx.compose.runtime.Stable
private class RowActs {
    var computer = false
    /** The contents' box, and in it where each thing's name and picture are: what opens it, the rest of its row selects it. */
    var box: Array<androidx.compose.ui.layout.LayoutCoordinates?> = arrayOfNulls(1)
    val nameAt = HashMap<Pair<String, Int>, androidx.compose.ui.layout.LayoutCoordinates>()
    /** A pointer pressed since the last click (a click without one is a key's); and something on the row took it. */
    var pressed = false; var taken = false
    /** One click on its name opens it: it says so under the pointer. */
    var opensAtOnce: (Item) -> Boolean = { false }
    /** Is [p] (in the contents' box) on [i]'s name or picture? */
    fun onName(i: Item, p: Offset): Boolean {
        if (!computer || !pressed) return true
        val b = box[0]?.takeIf { it.isAttached } ?: return true
        val at = (0..1).mapNotNull { n -> nameAt[keyOf(i) to n]?.takeIf { it.isAttached } }
        return at.isEmpty() || at.any { b.localBoundingBoxOf(it).contains(p) }
    }
    /** Where each thing is ticked: a row's whole left side up to its picture's end ([Boolean] true), a tile's own small circle (false). */
    val tickAt = HashMap<String, Pair<androidx.compose.ui.layout.LayoutCoordinates, Boolean>>()
    /** Is [p] (in the contents' box) where [i] is ticked? */
    fun onTick(i: Item, p: Offset): Boolean {
        if (!pressed) return false
        val b = box[0]?.takeIf { it.isAttached } ?: return false
        val (c, side) = tickAt[keyOf(i)]?.takeIf { it.first.isAttached } ?: return false
        val at = b.localBoundingBoxOf(c)
        return if (side) p.x <= at.right else at.contains(p)
    }
    var thingAt: HashMap<String, androidx.compose.ui.layout.LayoutCoordinates> = HashMap()
    var click: (Item) -> Unit = {}
    var toggle: (Item) -> Unit = {}
    /** Its menu, where the pointer is (null: where it was last pressed). */
    var menu: (Item, Offset?) -> Unit = { _, _ -> }
    var newTab: ((Loc) -> Unit)? = null
    var dragged: (Item) -> List<Item> = { listOf(it) }
    var hover: (String, Boolean) -> Unit = { _, _ -> }
    var drop: (Dropped, Loc) -> Boolean = { _, _ -> false }
    var closed: (Loc) -> Boolean = { true }
    var rename: (Item) -> Unit = {}
    /** THE NAME BEING TYPED IN ITS OWN LINE ([RenameInPlace]): that thing's key, or null. */
    var renaming by mutableStateOf<String?>(null)
    /** The typed name is taken (a new name), or left as it was (null). */
    var renameDone: (Item, String?) -> Unit = { _, _ -> }
    /** Why [Item] can't be called that, in a few words; null when it can. */
    var renameProblem: (Item, String) -> String? = { _, _ -> null }
    /** Where the name can't be typed in its line (a tile too small to show a name): the dialog. */
    var renamePopup: (Item) -> Unit = {}
    /** A quiet word (why a name typed and then left was not taken). */
    var say: (String) -> Unit = {}
    /** The field, while it is up: where it is, and what a press anywhere else does (the name is taken, as the family's editors keep what was typed). */
    var renameAt: androidx.compose.ui.layout.LayoutCoordinates? = null
    var renameAway: (() -> Unit)? = null
    var unstar: (Item) -> Unit = {}
    var editNote: (com.eumeter.ui.files.core.RecordRefs.NoteRef) -> Unit = {}
}

/** Does [i] open with two clicks (eufiles' gear), so that one on its name selects it? */
private fun twoFor(prefs: UiPrefs, i: Item) = if (i.isDir) prefs.twoForFolders else prefs.twoForFiles

/** Part [n] of what opens [i] with a click: its picture, its name. Under the pointer it says so ([over]: the name is underlined). */
@Composable
private fun Modifier.opens(acts: RowActs, i: Item, n: Int, over: androidx.compose.foundation.interaction.MutableInteractionSource): Modifier =
    if (!acts.computer) this else onGloballyPositioned { acts.nameAt[keyOf(i) to n] = it }.hoverable(over)
        .then(if (acts.opensAtOnce(i)) Modifier.pointerHoverIcon(androidx.compose.ui.input.pointer.PointerIcon.Hand) else Modifier)

/** What ticks [i] instead of opening it ([side]: with everything left of it). */
@Composable
private fun Modifier.ticks(acts: RowActs, i: Item, side: Boolean, over: androidx.compose.foundation.interaction.MutableInteractionSource): Modifier =
    onGloballyPositioned { acts.tickAt[keyOf(i)] = it to side }.hoverable(over)

/**
 * WHERE A THING IS TICKED, ALWAYS TO BE SEEN (Jim, 2026-12-21: "the tickbox area to select items needs to be visibly
 * there. i found it, but there no visual to tell me i can do that"): an empty circle on every row and tile before
 * anything is ticked, quiet (the muted ink, thin); firmer under the pointer ([hot]) and while several are being ticked
 * ([firm]); filled in the accent with its tick only once the thing is ticked ([ticked]). Phone and computer alike.
 */
@Composable
private fun TickCircle(name: String, hot: Boolean, modifier: Modifier = Modifier, ticked: Boolean = false, firm: Boolean = false) {
    val round = EuShapes.Pill
    if (ticked) Box(modifier.size(TICK_SIZE).clip(round).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
        Icon(Icons.Outlined.Check, "Selected", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(14.dp))
    }
    else Box(modifier.size(TICK_SIZE).semantics { contentDescription = "Select $name" }.clip(round).background(MaterialTheme.colorScheme.surface.copy(alpha = if (hot || firm) 0.6f else 0.25f))
        .border(if (hot) 2.dp else 1.5.dp, when { hot -> MaterialTheme.colorScheme.onSurface; firm -> MaterialTheme.colorScheme.onSurfaceVariant
            else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f) }, round))
}
private val TICK_SIZE = 20.dp
/** A row's left edge, where its circle stands: as wide as the row's old margin and the circle together. */
internal val TICK_GUTTER = 34.dp

/**
 * RENAME, IN THE LINE (Jim, 2026-12-21: "rename should be in place in the line not a pop up"): the thing's name becomes
 * a field where it stands, in a row and on a tile alike, the name picked without its extension ([stemEnd]). Enter takes
 * the name; Escape (the phone's Back) leaves it as it was; a press anywhere else takes it too, as the family's editors
 * keep what was typed. A name that can't be used says why under the field and the field stays; left by a press elsewhere
 * with such a name, the old name stays and the reason is said quietly. Never a dialog.
 */
@Composable
private fun RenameInPlace(acts: RowActs, i: Item, style: androidx.compose.ui.text.TextStyle, center: Boolean, modifier: Modifier = Modifier) {
    var name by remember(i.loc) { mutableStateOf(TextFieldValue(i.name, TextRange(0, stemEnd(i.name, i.isDir)))) }
    var said by remember(i.loc) { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    var had by remember { mutableStateOf(false) }
    val over = remember { BooleanArray(1) }
    fun finish(save: Boolean, away: Boolean) {
        if (over[0]) return
        val n = name.text.trim()
        if (!save || n == i.name || (away && n.isEmpty())) { over[0] = true; acts.renameDone(i, null); return }
        val why = acts.renameProblem(i, n)
        if (why == null) { over[0] = true; acts.renameDone(i, n) }
        else if (away) { over[0] = true; acts.renameDone(i, null); acts.say(why) }
        else said = why
    }
    androidx.compose.runtime.DisposableEffect(i.loc) {
        acts.renameAway = { finish(save = true, away = true) }
        onDispose { acts.renameAt = null; acts.renameAway = null }
    }
    LaunchedEffect(i.loc) { runCatching { focus.requestFocus() } }
    val ink = MaterialTheme.colorScheme.onSurface
    val shape = EuShapes.Small
    Column(modifier, horizontalAlignment = if (center) Alignment.CenterHorizontally else Alignment.Start) {
        androidx.compose.foundation.text.BasicTextField(value = name, onValueChange = { name = it; said = null }, singleLine = true,
            textStyle = style.copy(color = ink, textAlign = if (center) TextAlign.Center else TextAlign.Start,
                textDecoration = androidx.compose.ui.text.style.TextDecoration.None),
            cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { finish(save = true, away = false) }),
            modifier = Modifier.fillMaxWidth().onGloballyPositioned { acts.renameAt = it }
                .background(MaterialTheme.colorScheme.surfaceContainerHighest, shape)
                .border(1.dp, if (said != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline, shape)
                .focusRequester(focus)
                .onFocusChanged { if (it.isFocused) had = true else if (had) finish(save = true, away = true) }
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) false
                    else when (e.key) {
                        Key.Escape -> { finish(save = false, away = false); true }
                        Key.Enter, Key.NumPadEnter -> { finish(save = true, away = false); true }
                        else -> false
                    }
                }
                .padding(horizontal = 6.dp, vertical = 3.dp))
        said?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error, maxLines = 2, overflow = TextOverflow.Ellipsis,
            textAlign = if (center) TextAlign.Center else TextAlign.Start) }
    }
}

/** Why [i] can't be called [n] in a folder holding [here]; null when it can. Said in the line, never in a dialog. */
internal fun renameProblem(i: Item, n: String, here: List<Item>): String? = when {
    n.isBlank() -> "A name is needed."
    '/' in n -> "A name can't have / in it."
    n == "." || n == ".." -> "That name can't be used."
    else -> here.firstOrNull { it.loc != i.loc && it.name.equals(n, ignoreCase = true) }?.let { "“${it.name}” is already here." }
}

/** The name's style while the pointer is on what opens it. */
private fun androidx.compose.ui.text.TextStyle.opening(on: Boolean) = if (on) copy(textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline) else this

/** A thing's clicks, menu, dragging and dropping: the same for a row and a tile. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Modifier.itemInput(lib: FilesHost, acts: RowActs, i: Item, readOnly: Boolean): Modifier {
    val k = keyOf(i)
    // (what is dragged is asked when a drag starts, so it is the selection as it is then)
    val now by androidx.compose.runtime.rememberUpdatedState(i)
    return this
        .pointerInput(i.loc) {
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    if (e.type == PointerEventType.Press && e.buttons.isTertiaryPressed && now.isDir && acts.newTab != null) {
                        e.changes.forEach { it.consume() }; acts.newTab?.invoke(now.loc)
                    } else if (e.type == PointerEventType.Press && e.buttons.isSecondaryPressed) {
                        e.changes.forEach { it.consume() }
                        acts.menu(now, null)
                    }
                }
            }
        }
        .onGloballyPositioned { acts.thingAt[k] = it }
        // EVERY FILE SHOWN CAN BE DRAGGED OUT (Jim, 2026-12-18: "it should work for any normal drag and drop file operations"):
        // from a place never changed here (the Trash, eumeter's places) as a copy only
        .then(lib.dragSource(copyOnly = readOnly) { acts.dragged(now) })
        // a folder takes what is dropped on it (DropRules)
        .then(if (i.isDir && !readOnly && !acts.closed(i.loc)) lib.dropTarget(i.loc, onHover = { on -> acts.hover(k, on) }) { d -> acts.drop(d, i.loc) } else Modifier)
        // A HELD MOUSE BUTTON IS NOT A HOLD (Jim, 2026-12-17: "mouse clicks or taps being taken as more than one thing"): on a
        // computer a press that rested half a second before it was dragged ticked the file instead. A finger's hold still ticks.
        .then(if (acts.computer) Modifier.pointerInput(i.loc) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (down.type != androidx.compose.ui.input.pointer.PointerType.Touch) return@awaitEachGesture
                val still = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    while (true) { val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                        if (c == null || !c.pressed || (c.position - down.position).getDistance() > viewConfiguration.touchSlop) break }
                }
                if (still != null || acts.taken) return@awaitEachGesture
                acts.toggle(now)
                do { val e = awaitPointerEvent(PointerEventPass.Initial); e.changes.forEach { it.consume() } } while (e.changes.any { it.pressed })
            }
        } else Modifier)
        .combinedClickable(onClick = { acts.click(now); acts.pressed = false }, onLongClick = if (acts.computer) null else ({ acts.toggle(now) }))
        // what stands on the row (its star, its ⋮, rename) has taken the press by now: then it is not the row's as well
        .pointerInput(i.loc) {
            awaitPointerEventScope {
                while (true) { val e = awaitPointerEvent(PointerEventPass.Main); if (e.type == PointerEventType.Press) acts.taken = e.changes.any { it.isConsumed } }
            }
        }
}

/** ONE ROW of a folder's list: in columns on a wide window, in two lines on a phone or a narrow one. */
@Composable
private fun BrowseRow(lib: FilesHost, acts: RowActs, i: Item, inv: com.eumeter.ui.files.core.Inventory?, e: com.eumeter.ui.files.core.InvEntry?,
                      sel: Boolean, lit: Boolean, dropLit: Boolean, cols: ColumnsDrawn?, thumb: androidx.compose.ui.unit.Dp,
                      starred: Boolean, where: String?, note: com.eumeter.ui.files.core.RecordRefs.NoteRef?, picking: Boolean, readOnly: Boolean) {
    val pad = if (thumb <= 32.dp) 4.dp else 8.dp
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val ground = when { dropLit -> MaterialTheme.colorScheme.primaryContainer; sel -> MaterialTheme.colorScheme.secondaryContainer; lit -> MaterialTheme.colorScheme.surfaceVariant; else -> MaterialTheme.colorScheme.background }
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val over by source.collectIsHoveredAsState()
    // on a computer: over the name or picture it says "opens" (the hand, the underline), over the rest "selects" (its ground tints)
    val nameSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val onName by nameSource.collectIsHoveredAsState()
    val opening = onName && acts.opensAtOnce(i)
    val tint = acts.computer && over && !opening && !sel && !dropLit
    val turnedDown = lib.picking && !i.isDir && !lib.pickAccepts(i)
    val renaming = acts.renaming == keyOf(i)
    Row(Modifier.fillMaxWidth().background(ground).then(if (tint) Modifier.background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f)) else Modifier)
        .then(if (cols != null || acts.computer) Modifier.hoverable(source) else Modifier)
        // (with columns the row's own margins are inside the name's part: as tall as the row, so there is no edge to miss it by)
        .then(if (renaming) Modifier else Modifier.itemInput(lib, acts, i, readOnly)).padding(end = 4.dp, top = if (cols != null) 0.dp else pad, bottom = if (cols != null) 0.dp else pad),
        verticalAlignment = Alignment.CenterVertically) {
        val tickSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
        val onTick by tickSource.collectIsHoveredAsState()
        // ITS CIRCLE, at the row's left edge, there before anything is ticked (TickCircle); the picture beside it ticks too,
        // as before. While another program is choosing a file there are no ticks: the picture says what is chosen, as it did.
        Box(Modifier.width(TICK_GUTTER).then(if (lib.picking) Modifier else Modifier.hoverable(tickSource)), contentAlignment = Alignment.Center) {
            if (!lib.picking) TickCircle(i.name, hot = acts.computer && (onTick || over) && !sel, ticked = sel, firm = picking)
        }
        @Composable fun picture() = Box(if (lib.picking) Modifier else Modifier.ticks(acts, i, side = true, tickSource)) {
            ItemThumb(lib, i, thumb, sel && lib.picking); if (i.link != null) LinkMark(Modifier.align(Alignment.BottomEnd))
        }
        if (cols == null) { picture(); Spacer(Modifier.width(16.dp)) }
        if (cols != null) {
            Row(Modifier.width(thumb + 12.dp + cols.of(ListColumns.Col.NAME).dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.heightIn(min = 40.dp + pad * 2).padding(vertical = pad), contentAlignment = Alignment.Center) { picture() }
                if (renaming) RenameInPlace(acts, i, MaterialTheme.typography.bodyMedium, center = false, modifier = Modifier.weight(1f).padding(start = 6.dp, top = pad, bottom = pad))
                else Row(Modifier.weight(1f, fill = false).opens(acts, i, 0, nameSource).heightIn(min = 40.dp + pad * 2).padding(start = 12.dp, top = pad, bottom = pad), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f, fill = false)) {
                    Text(i.name, style = MaterialTheme.typography.bodyMedium.opening(opening), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    listOfNotNull(where.takeIf { ListColumns.Col.WHERE !in cols.cols }, i.link?.let { "→ $it" }).joinToString(" · ").takeIf { it.isNotEmpty() }?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                }
                note?.let { n -> IconButton(onClick = { acts.editNote(n) }) { Icon(Icons.Outlined.Edit, "Edit in eumeter", tint = muted) } }
                if (e != null && inv != null && !e.isDir) FileMarks(lib.catalog.locations(inv, e), inv.source)
                if (turnedDown) Text("not asked for", style = MaterialTheme.typography.labelSmall, color = muted, modifier = Modifier.padding(start = 8.dp))
            }
            @Composable fun cell(t: String, width: Int, end: Boolean = false) = Text(t, style = MaterialTheme.typography.bodySmall, color = muted,
                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = if (end) TextAlign.End else TextAlign.Start,
                modifier = Modifier.width(width.dp).padding(horizontal = 8.dp))
            for (c in cols.cols) when (c) {
                ListColumns.Col.NAME -> {}
                ListColumns.Col.WHERE -> cell(whereOf(lib, i), cols.of(c))
                ListColumns.Col.USED -> cell(i.used.takeIf { it > 0 }?.let { dateTime(it) }.orEmpty(), cols.of(c))
                ListColumns.Col.SIZE -> cell(if (i.isDir) i.children?.let { counted(it, "item") }.orEmpty() else humanSize(i.size), cols.of(c), end = true)
                ListColumns.Col.KIND -> cell(if (i.isDir) "Folder" else FileKinds.of(i.name, i.mime).label, cols.of(c))
                ListColumns.Col.DATE -> cell(i.modified.takeIf { it > 0 }?.let { dateTime(it) }.orEmpty(), cols.of(c))
            }
            // RENAME, ONE CLICK, on the row under the pointer (its place is kept, so nothing moves as the pointer passes)
            Box(Modifier.width(36.dp)) {
                if (over && !picking && !readOnly && !lib.picking && !renaming) IconButton(onClick = { acts.rename(i) }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Outlined.DriveFileRenameOutline, "Rename ${i.name}", tint = muted, modifier = Modifier.size(20.dp)) }
            }
        } else Column(Modifier.weight(1f)) {
            if (renaming) RenameInPlace(acts, i, MaterialTheme.typography.bodyLarge, center = false)
            else Text(i.name, style = MaterialTheme.typography.bodyLarge.opening(opening), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.opens(acts, i, 1, nameSource))
            Text(listOfNotNull(
                where,
                i.link?.let { "→ $it" },
                if (i.isDir) i.children?.let { counted(it, "item") } else humanSize(i.size),
                // (a list that goes by when things were used says that: "2 h ago")
                if (i.used > 0) ago(i.used) else i.modified.takeIf { it > 0 }?.let { if (lib.deviceNoun == "phone") date(it) else dateTime(it) },
            ).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        // the star is its own switch: a tap takes it off again (GNOME's star column); with columns its place is kept
        if (starred) Icon(Icons.Outlined.Star, "Starred. Tap to unstar", tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 4.dp).size(28.dp).clip(EuShapes.Pill).clickable { acts.unstar(i) }.padding(6.dp))
        else if (cols != null) Spacer(Modifier.width(32.dp))
        if (cols == null) {
            // while another app is choosing, a file of a kind it didn't ask for says so instead of looking pickable
            if (turnedDown) Text("not asked for", style = MaterialTheme.typography.labelSmall, color = muted, modifier = Modifier.padding(start = 8.dp))
            // a note's copy: straight to the note, in eumeter
            note?.let { n -> IconButton(onClick = { acts.editNote(n) }) { Icon(Icons.Outlined.Edit, "Edit in eumeter", tint = muted) } }
            if (e != null && inv != null && !e.isDir) FileMarks(lib.catalog.locations(inv, e), inv.source)
        }
        // THE ROW'S ⋮ (docs/FAMILY_UI.md §11; U64): everything a long press or a right click reaches, behind
        // a door that can be seen — Open with…, Rename, Share, Details, Copy, Move, Delete
        if (!picking && !lib.picking) IconButton(onClick = { acts.menu(i, null) }, modifier = Modifier.padding(start = 4.dp).size(40.dp)) {
            Icon(Icons.Outlined.MoreVert, "More for ${i.name}", tint = muted)
        }
        else if (cols != null) Spacer(Modifier.width(44.dp))
    }
}

/** What can be done to [t] — the right-click menu, and the selection bar's ⋮ (where [basics] already sit as icons). */
@Composable
private fun ItemMenu(lib: FilesHost, prefs: UiPrefs, loc: Loc, t: List<Item>, readOnly: Boolean, basics: Boolean, spot: Pair<String, String>?,
                     /** What eumeter knows these as (RecordRoles), and what it takes from eufiles here. */
                     roles: Map<String, RecordRole> = emptyMap(), offers: Set<String> = emptySet(),
                     close: () -> Unit, open: (Item) -> Unit, onOpen: (Loc) -> Unit, onArchive: (Item) -> Unit, ask: (String, List<Item>) -> Unit,
                     clip: (Clip) -> Unit, copyPaths: (List<Item>) -> Unit, done: () -> Unit, onNewTab: ((Loc) -> Unit)? = null,
                     /** The selection bar on a narrow screen: Copy and Move as words (its icons are Select all, Share, Delete). */
                     clipWords: Boolean = false,
                     /** A row's own menu: start selecting with this one (the visible door beside the long press). */
                     select: ((Item) -> Unit)? = null,
                     /** The clipboard into a folder (GNOME's "Paste Into Folder"), and why it can't go there (null = it can). */
                     pasteInto: ((Loc) -> Unit)? = null, pasteIntoBlock: (Loc) -> String? = { null },
                     /** A link to the one thing, here (Ctrl+M). */
                     makeLink: ((Item) -> Unit)? = null,
                     /** Gone at once (Shift+Delete), asked first. */
                     deleteForever: ((List<Item>) -> Unit)? = null) {
    // A COMPUTER'S MENU IS SHORT (Jim, 2026-11-24: "buggy and weird"): rows for a pointer, what is reached for often, and
    // the rest behind one "More…" — it was twenty-five thumb-high rows, taller than the window. A phone's stays as it was.
    val tight = lib.deviceNoun != "phone"
    var more by remember { mutableStateOf(false) }
    @Composable fun entry(label: String, danger: Boolean = false, run: () -> Unit) = com.eumeter.look.EuMenuItem(
        text = { Text(label, color = if (danger) MaterialTheme.colorScheme.error else Color.Unspecified) }, onClick = { close(); run() }, modifier = tightRow(tight))
    val one = t.singleOrNull()
    // eumeter's own (its record, a note's copy, a room's folder): never renamed, moved or deleted as a file
    val eumeters = t.any { RecordRoles.eumeters(lib, it) }
    val role = one?.let { roles[it.loc.root + "|" + it.loc.path] }
    // on a phone the clipboard's two acts are named for what they do; a computer keeps Cut and Copy
    val moveWord = if (lib.deviceNoun == "phone") "Move…" else "Cut"
    val copyWord = if (lib.deviceNoun == "phone") "Copy…" else "Copy"
    if (clipWords && !readOnly) {
        entry(copyWord) { clip(Clip(t, move = false)) }
        if (!eumeters) entry(moveWord) { clip(Clip(t, move = true)) }
        if (basics) HorizontalDivider()
    }
    // the selection's own menu (its bar's ⋮, where the basics sit as icons): Move to… / Copy to… for everything chosen
    if (!basics && !readOnly) {
        if (!eumeters) entry("Move to…") { ask("move-to", t) }
        entry("Copy to…") { ask("copy-to", t) }
        HorizontalDivider()
    }
    if (one != null) entry("Open") { open(one) }
    // A NOTE'S COPY → THE NOTE (Jim, 2026-11-18: "link directly to eumeter note to edit it if wanted")
    role?.note?.let { n -> if (lib.canOpenInEumeter) entry("Edit in eumeter") { lib.openInEumeter(com.eumeter.ui.files.core.EumeterAsks.noteLink(n.uid, n.name)) } }
    if (one != null && one.isDir && onNewTab != null) entry("Open in new tab") { onNewTab(one.loc) }
    if (one != null && !one.isDir && !readOnly && lib.canOpenWith) entry("Open with…") { lib.openItemWith(one) }
    if (one != null && one.isDir && lib.canTerminal && !readOnly) entry("Open in terminal") { lib.openTerminal(one.loc) }
    if (one != null) parentOf(one.loc)?.takeIf { it != loc }?.let { p -> entry("Show in its folder") { onOpen(p) } }
    // the link's own target, where it points (GNOME's "Open Item Location" for a link)
    if (one?.link != null) parentOf(Loc(one.loc.root, one.link))?.let { p -> entry("Show what it links to") { onOpen(p) } }
    if (one != null && !readOnly && lib.canOpenArchive(one)) {
        entry("Look inside") { onArchive(one) }
        entry("Extract here") { done(); lib.extract(one, parentOf(one.loc) ?: loc) }
    }
    if (basics && !readOnly) {
        HorizontalDivider()
        if (!eumeters) entry(moveWord) { clip(Clip(t, move = true)) }
        entry(copyWord) { clip(Clip(t, move = false)) }
        // MOVE TO… / COPY TO… (GNOME's Files): a folder chosen in a small window, then put there as a paste is (MoveTo, Paster).
        // Beside Cut and Copy, which stay: the clipboard's way is the old one, this is one more.
        if (!eumeters) entry("Move to…") { ask("move-to", t) }
        entry("Copy to…") { ask("copy-to", t) }
        if (lib.canShare && t.none { it.isDir }) entry("Share") { lib.shareItems(t); done() }
        lib.sendAcrossLabel?.let { label -> if (t.none { it.isDir }) entry(label) { lib.sendAcross(t); done() } }
        if (select != null && one != null && !tight) entry("Select") { select(one) }
        if (pasteInto != null && one != null && one.isDir) {
            val why = pasteIntoBlock(one.loc)
            com.eumeter.look.EuMenuItem(text = { Text(why ?: "Paste into folder") }, enabled = why == null, onClick = { close(); pasteInto(one.loc) }, modifier = tightRow(tight))
        }
    }
    if (!readOnly) {
        if (one != null && !eumeters) entry("Rename…") { ask("rename", t) }
        else if (t.size > 1 && !eumeters) entry("Rename ${t.size}…") { ask("rename-many", t) }
        if (!tight && lib.canCompress(t)) entry("Compress into a .zip…") { ask("zip", t) }
        if (!tight && one != null && makeLink != null && lib.canLink) entry("Make a link") { makeLink(one) }
    }
    if (t.any { lib.pathOf(it.loc) != null }) entry(if (t.size == 1) "Copy path" else "Copy paths") { copyPaths(t) }
    // STAR: one or several at once (GNOME's Files); they wait under Starred in the side list
    t.filter { !Virtual.isVirtual(it.loc) }.takeIf { it.isNotEmpty() }?.let { s ->
        val all = s.all { prefs.isStarred(it.loc) }
        entry(if (all) "Unstar" else "Star") { s.filter { prefs.isStarred(it.loc) == all }.forEach { prefs.toggleStar(it) } }
    }
    // OUT OF RECENT (GNOME's Files): out of this list only, with Undo; the files are not touched, and the words say so
    if (loc == Gathered.RECENT) com.eumeter.look.EuMenuItem(text = { Column {
        Text("Remove from Recent")
        Text("Only from this list; the file stays", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    } }, onClick = { close(); t.forEach { prefs.hideFromRecent(it) }; done() })
    @Composable fun rest() {
        if (one != null && one.isDir) entry(if (prefs.isBookmarked(one.loc)) "Remove bookmark" else "Add to bookmarks") { prefs.toggleBookmark(one.loc, one.name) }
        // A TILE ON EUFILES' OWN HOME for this folder or file (2026-11-23, HomeLayout): it lands at the foot, to be moved from there
        if (one != null && !Virtual.isVirtual(one.loc)) entry(if (prefs.isOnHome(one.loc)) "Take off eufiles' home" else "Put on eufiles' home") {
            val before = prefs.homeKept
            val on = prefs.toggleHomePin(one.loc, one.name, one.isDir)
            val after = prefs.homeKept
            prefs.did(if (on) "Put “${one.name}” on eufiles' home" else "Took “${one.name}” off eufiles' home", redo = { prefs.restoreHome(after) }) { prefs.restoreHome(before) }
        }
        if (one != null && one.isDir) for (way in lib.homeWays) entry(way) { lib.putOnHome(one.loc, one.name, way) }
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
    }
    if (!tight) rest()
    if (one != null) entry("Details") { ask("details", t) }
    if (tight) {
        if (!more) com.eumeter.look.EuMenuItem(text = { Text("More…") }, onClick = { more = true }, modifier = tightRow(true))
        else {
            if (basics && !readOnly && select != null && one != null) entry("Select") { select(one) }
            if (!readOnly && lib.canCompress(t)) entry("Compress into a .zip…") { ask("zip", t) }
            if (!readOnly && one != null && makeLink != null && lib.canLink) entry("Make a link") { makeLink(one) }
            rest()
        }
    }
    // eumeter's thing: eumeter is asked, confirms in its own window, and does it properly; eumeter's machinery: the
    // confirmation says why it stays and where it is done instead (the action is never hidden)
    if (basics && (!readOnly || role?.item != null)) {
        HorizontalDivider()
        // gentle, so in no warning colour and with no dots: a file goes to the trash with Undo; eumeter's own thing is asked of eumeter
        entry(if (eumeters && role?.item != null) "Delete in eumeter…" else if (eumeters || t.all { lib.trashKeeps(it.loc) }) "Delete" else "Delete…") { ask("delete", t) }
        if (deleteForever != null && !readOnly && lib.canDeleteForever && !eumeters) entry("Delete for good…", danger = true) { deleteForever(t) }
    }
}

/** A menu's row as a pointer needs it (a computer), or Material's own height (a thumb's). */
private fun tightRow(on: Boolean): Modifier = if (on) Modifier.height(34.dp) else Modifier

/** What can be done here — the ⋮ in the bar, and a right-click on the empty space. */
@Composable
private fun FolderMenu(lib: FilesHost, prefs: UiPrefs, loc: Loc, readOnly: Boolean, spot: Pair<String, String>?, clip: Clip?,
                       pasteBlock: (Clip) -> String?, close: () -> Unit, ask: (String) -> Unit, paste: () -> Unit, selectAll: () -> Unit,
                       refresh: () -> Unit, typePath: () -> Unit, copyPath: () -> Unit,
                       /** This folder is a room or cabinet of eumeter's that eumeter can be asked to delete. */
                       eumeterAsk: (() -> Unit)? = null,
                       split: (() -> Unit)? = null, splitOn: Boolean = false, newTab: (() -> Unit)? = null,
                       /** Into eumeter's edit mode for this folder's grid (eumeter's gear › Arrange tiles). */
                       arrange: (() -> Unit)? = null,
                       /** Start selecting (taps then tick things). */
                       select: (() -> Unit)? = null,
                       /** New from a template (GNOME's "New Document"). */
                       templates: (() -> Unit)? = null,
                       /** Bigger / smaller (Ctrl + / −): null at that end, or where there is no zoom. */
                       zoomIn: (() -> Unit)? = null, zoomOut: (() -> Unit)? = null) {
    val tight = lib.deviceNoun != "phone"
    var more by remember { mutableStateOf(false) }
    @Composable fun entry(label: String, enabled: Boolean = true, trailing: (@Composable () -> Unit)? = null, run: () -> Unit) =
        com.eumeter.look.EuMenuItem(text = { Text(label) }, enabled = enabled, trailingIcon = trailing, onClick = { close(); run() }, modifier = tightRow(tight))
    if (!readOnly) {
        entry("New folder") { ask("new") }
        if (lib.canNewFile) entry("New file") { ask("newfile") }
        if (templates != null && lib.templatesLoc != null) entry("New from a template…", run = templates)
        if (clip != null) entry(if (clip.move) "Move here" else "Paste here", enabled = pasteBlock(clip) == null) { paste() }
        HorizontalDivider()
    }
    // RECENT, STARRED, THE TRASH are not folders: what can be done is about the list
    if (Gathered.isOne(loc)) {
        if (select != null) entry("Select", run = select)
        entry("Select all", run = selectAll)
        entry("Select matching…") { ask("match") }
        if (zoomIn != null || zoomOut != null) {
            entry("Bigger", enabled = zoomIn != null) { zoomIn?.invoke() }
            entry("Smaller", enabled = zoomOut != null) { zoomOut?.invoke() }
        }
        entry("Look again", run = refresh)
        if (split != null) entry(if (splitOn) "Close split view" else "Split view", run = split)
        return
    }
    // the folder itself: where it is, and where it is kept at hand
    @Composable fun keep() {
        if (!readOnly && lib.pathOf(loc) != null) {
            entry("Go to a path…", run = typePath)
            entry("Copy location", run = copyPath)
        }
        if (!readOnly && lib.canTerminal) entry("Open in terminal") { lib.openTerminal(loc) }
        entry(if (prefs.isBookmarked(loc)) "Remove bookmark" else "Add to bookmarks") { prefs.toggleBookmark(loc, if (Virtual.isVirtual(loc)) Virtual.label(lib, loc) else lib.label(loc)) }
        if (!Virtual.isVirtual(loc)) entry(if (prefs.isStarred(loc)) "Unstar this folder" else "Star this folder") { prefs.toggleStar(Item(loc, lib.label(loc), true)) }
        if (!Virtual.isVirtual(loc)) entry(if (prefs.isOnHome(loc)) "Take off eufiles' home" else "Put on eufiles' home") {
            val before = prefs.homeKept
            val on = prefs.toggleHomePin(loc, lib.label(loc), true)
            val after = prefs.homeKept
            prefs.did(if (on) "Put “${lib.label(loc)}” on eufiles' home" else "Took “${lib.label(loc)}” off eufiles' home", redo = { prefs.restoreHome(after) }) { prefs.restoreHome(before) }
        }
        for (way in lib.homeWays) entry(way) { lib.putOnHome(loc, if (Virtual.isVirtual(loc)) Virtual.label(lib, loc) else lib.label(loc), way) }
        if (lib.canTrack && spot == null && !readOnly) entry("Keep track of this folder") { lib.track(loc) }
    }
    if (!tight) {
        // A PHONE'S, IN GROUPS (2026-12-20: eighteen lines in one flat list): what is done with the things in it, how it is
        // shown, and the folder itself. One group is open at a time, so the menu never grows past the screen again.
        var group by remember { mutableStateOf("") }
        @Composable fun head(name: String) = com.eumeter.look.EuMenuItem(text = { Text(name) }, onClick = { group = if (group == name) "" else name },
            trailingIcon = { Icon(if (group == name) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, if (group == name) "Close" else "Open", tint = MaterialTheme.colorScheme.onSurfaceVariant) })
        if (arrange != null) entry("Arrange tiles", run = arrange)
        head("Select")
        if (group == "Select") Column(Modifier.padding(start = 12.dp)) {
            if (select != null) entry("One by one", run = select)
            entry("Select all", run = selectAll)
            entry("Select matching…") { ask("match") }
        }
        head("View")
        if (group == "View") Column(Modifier.padding(start = 12.dp)) {
            entry("Show hidden files", trailing = { Checkbox(checked = prefs.showHidden, onCheckedChange = null) }) { prefs.chooseHidden(!prefs.showHidden) }
            if (zoomIn != null || zoomOut != null) {
                entry("Bigger", enabled = zoomIn != null) { zoomIn?.invoke() }
                entry("Smaller", enabled = zoomOut != null) { zoomOut?.invoke() }
            }
            if (newTab != null) entry("Open in new tab", run = newTab)
            if (split != null) entry(if (splitOn) "Close split view" else "Split view", run = split)
            entry("Look again", run = refresh)
        }
        head("This folder")
        if (group == "This folder") Column(Modifier.padding(start = 12.dp)) { keep() }
    } else {
        // a computer's: the few reached for often, the rest behind "More…" — Copy location among them, one click
        // (Jim, 2026-11-30: "will need to do so much"; GNOME's folder menu has it in plain sight too)
        entry("Select all", run = selectAll)
        if (!readOnly && lib.canTerminal) entry("Open in terminal") { lib.openTerminal(loc) }
        if (!readOnly && lib.pathOf(loc) != null) entry("Copy location", trailing = { Text("Ctrl+Shift+C", color = MaterialTheme.colorScheme.onSurfaceVariant) }, run = copyPath)
        entry("Show hidden files", trailing = { Checkbox(checked = prefs.showHidden, onCheckedChange = null) }) { prefs.chooseHidden(!prefs.showHidden) }
        HorizontalDivider()
        if (!more) com.eumeter.look.EuMenuItem(text = { Text("More…") }, onClick = { more = true }, modifier = tightRow(true))
        else {
            if (arrange != null) entry("Arrange tiles", run = arrange)
            if (newTab != null) entry("Open in new tab", run = newTab)
            if (split != null) entry(if (splitOn) "Close split view" else "Split view", run = split)
            if (select != null) entry("Select", run = select)
            entry("Select matching…") { ask("match") }
            if (zoomIn != null || zoomOut != null) {
                entry("Bigger", enabled = zoomIn != null) { zoomIn?.invoke() }
                entry("Smaller", enabled = zoomOut != null) { zoomOut?.invoke() }
            }
            entry("Look again", run = refresh)
            if (!readOnly && lib.pathOf(loc) != null) entry("Go to a path…", trailing = { Text("Ctrl+L", color = MaterialTheme.colorScheme.onSurfaceVariant) }, run = typePath)
            entry(if (prefs.isBookmarked(loc)) "Remove bookmark" else "Add to bookmarks") { prefs.toggleBookmark(loc, if (Virtual.isVirtual(loc)) Virtual.label(lib, loc) else lib.label(loc)) }
            if (!Virtual.isVirtual(loc)) entry(if (prefs.isStarred(loc)) "Unstar this folder" else "Star this folder") { prefs.toggleStar(Item(loc, lib.label(loc), true)) }
            if (!Virtual.isVirtual(loc)) entry(if (prefs.isOnHome(loc)) "Take off eufiles' home" else "Put on eufiles' home") {
                val before = prefs.homeKept
                val on = prefs.toggleHomePin(loc, lib.label(loc), true)
                val after = prefs.homeKept
                prefs.did(if (on) "Put “${lib.label(loc)}” on eufiles' home" else "Took “${lib.label(loc)}” off eufiles' home", redo = { prefs.restoreHome(after) }) { prefs.restoreHome(before) }
            }
            for (way in lib.homeWays) entry(way) { lib.putOnHome(loc, if (Virtual.isVirtual(loc)) Virtual.label(lib, loc) else lib.label(loc), way) }
            if (lib.canTrack && spot == null && !readOnly) entry("Keep track of this folder") { lib.track(loc) }
        }
    }
    if (eumeterAsk != null) { HorizontalDivider(); com.eumeter.look.EuMenuItem(text = { Text("Delete in eumeter…", color = MaterialTheme.colorScheme.error) }, onClick = { close(); eumeterAsk() }) }
}

/** A right click nothing inside took. */
@Composable
internal fun Modifier.onRightClick(run: (Offset) -> Unit): Modifier = freeRightClick(run)

/** The places drawer's door for a screen under [TopBar] (narrow windows only). */
@Composable
internal fun MenuDoor(onMenu: (() -> Unit)?) {
    if (onMenu != null) IconButton(onClick = onMenu) { Icon(Icons.Outlined.Menu, "Places", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
}

/** THE BAR of a folder's screen when nothing is being selected: Back, Forward, the folder's name and count, Places, Search, ⋮ ([menu]). */
@Composable
private fun BrowseTitleBar(lib: FilesHost, loc: Loc, readOnly: Boolean, count: Int?, tracked: Boolean, onBack: () -> Unit, onForward: (() -> Unit)?,
                           onMenu: (() -> Unit)?, searching: Boolean, onSearch: () -> Unit, moreMenu: Boolean, onMore: (Boolean) -> Unit,
                           special: PlaceActs? = null,
                           /** The grid is being arranged: the bar's icons give way to Done, as on every home of the family. */
                           onDone: (() -> Unit)? = null,
                           menu: @Composable () -> Unit) {
    // THE FAMILY'S BAR (eu-look EuTopBar; A2, 2026-12-21); no rule under it, as before.
    // THE BAR'S ARROW IS BACK, the history, as the system's Back is (2026-11-21): from the
    // drawer's Pictures it returns to where you jumped from, never up through storage › 0 › …;
    // going up is the crumbs' job. Forward beside it once Back has left something behind
    // (home → Back → here → Forward → home)
    com.eumeter.look.EuTopBar(if (readOnly) Virtual.label(lib, loc) else lib.label(loc), onBack = onBack, onForward = onForward, divider = false, subLines = 2,
        sub = count?.let { n -> counted(n, "item") + (if (tracked) " · tracked" else "") + special?.note?.let { " · $it" }.orEmpty() }) {
        if (onDone != null) { com.eumeter.ui.grid.EditDoneButton(onDone = onDone, modifier = Modifier.padding(end = 8.dp)); return@EuTopBar }
        special?.bar?.invoke(count ?: 0)
        val tint = MaterialTheme.colorScheme.onSurfaceVariant
        // the places drawer's door, in every folder (U120: it used to exist only on Home)
        if (onMenu != null) IconButton(onClick = onMenu) { Icon(Icons.Outlined.Menu, "Places", tint = tint) }
        IconButton(onClick = onSearch) {
            Icon(if (searching) Icons.Outlined.Close else Icons.Outlined.Search, if (searching) "Close search" else "Search", tint = tint)
        }
        Box {
            IconButton(onClick = { onMore(true) }) { Icon(Icons.Outlined.MoreVert, "More", tint = tint) }
            DropdownMenu(expanded = moreMenu, onDismissRequest = { onMore(false) }) { menu() }
        }
    }
}

/** THE CLIPBOARD, waiting to be pasted into this folder ([block]: why it can't go here). */
@Composable
private fun BrowseClipStrip(c: Clip, block: String?, pasted: Boolean = false, onCancel: () -> Unit, onPaste: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        // (just pasted and still there to paste again: said more quietly)
        Text(if (pasted) "Pasted. Still on the clipboard" else (if (c.move) "Moving " else "Copying ") + if (c.items.size == 1) "“${c.items[0].name}”" else counted(c.items.size, "item"),
            style = MaterialTheme.typography.bodyMedium, color = if (pasted) MaterialTheme.colorScheme.onSurfaceVariant else androidx.compose.ui.graphics.Color.Unspecified, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        TextButton(onClick = onCancel) { EuLabel("Cancel") }
        FilledTonalButton(enabled = block == null, onClick = onPaste) { EuLabel(block ?: "Paste here") }
    }
}

/** ONE TILE of a folder's grid, as eumeter's: its own rounded ground, the picture, the name, where it is (a search below), its marks. */
@Composable
private fun BrowseTile(lib: FilesHost, acts: RowActs, i: Item, sel: Boolean, lit: Boolean, dropLit: Boolean, input: Modifier, starred: Boolean, where: String?, picking: Boolean = false) {
    // on a computer its picture and its name open it, its margin selects it, and each says so under the pointer (as a row does)
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val nameSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val over by source.collectIsHoveredAsState(); val onName by nameSource.collectIsHoveredAsState()
    val opening = onName && acts.opensAtOnce(i)
    val tint = acts.computer && over && !opening && !sel && !dropLit
    // a tile, as eumeter's: its own rounded ground on the grid
    BoxWithConstraints(Modifier.fillMaxSize().clip(MaterialTheme.shapes.medium)
        .background(when { dropLit -> MaterialTheme.colorScheme.primaryContainer; sel -> MaterialTheme.colorScheme.secondaryContainer; lit -> MaterialTheme.colorScheme.surfaceVariant; else -> MaterialTheme.colorScheme.surfaceContainerHigh })
        .then(if (tint) Modifier.background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f)) else Modifier)
        .then(if (acts.computer) Modifier.hoverable(source) else Modifier)
        .then(input).padding(6.dp), contentAlignment = Alignment.Center) {
        @Composable fun picture(size: androidx.compose.ui.unit.Dp) = Box(Modifier.opens(acts, i, 0, nameSource)) { ItemThumb(lib, i, size, sel && lib.picking, iconSize = size * 0.6f) }
        val words = MaterialTheme.typography.bodySmall.opening(opening)
        val small = maxHeight < 72.dp
        val renaming = acts.renaming == keyOf(i)
        // (a tile that shows its picture alone has no line to type in: the one place the dialog is still used)
        if (renaming && small && maxWidth < maxHeight * 2) LaunchedEffect(i.loc) { acts.renamePopup(i) }
        val thumb = (if (small) minOf(maxHeight, maxWidth) else minOf(maxHeight - 34.dp, maxWidth)).coerceIn(16.dp, 96.dp)
        if (small && maxWidth >= maxHeight * 2) Row(verticalAlignment = Alignment.CenterVertically) {
            picture(thumb)
            Spacer(Modifier.width(6.dp))
            if (renaming) RenameInPlace(acts, i, MaterialTheme.typography.bodySmall, center = false, modifier = Modifier.weight(1f))
            else Text(i.name, style = words, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.opens(acts, i, 1, nameSource))
        } else if (small) picture(thumb)
        else Column(horizontalAlignment = Alignment.CenterHorizontally) {
            picture(thumb)
            Spacer(Modifier.height(4.dp))
            if (renaming) RenameInPlace(acts, i, MaterialTheme.typography.bodySmall, center = true)
            else Text(i.name, style = words, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.opens(acts, i, 1, nameSource))
            where?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        // starred: the mark in the tile's corner, as the list's rows carry it
        if (starred) Icon(Icons.Outlined.Star, "Starred", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.align(Alignment.TopEnd).size(14.dp))
        if (i.link != null) LinkMark(Modifier.align(if (acts.computer) Alignment.BottomStart else Alignment.TopStart))
        // ITS CIRCLE, in the tile's corner, there before anything is ticked (TickCircle): a press there ticks, the rest of the tile is as it was
        if (!lib.picking) {
            val tickSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            val onTick by tickSource.collectIsHoveredAsState()
            Box(Modifier.align(Alignment.TopStart).size(26.dp).ticks(acts, i, side = false, tickSource)) { TickCircle(i.name, hot = acts.computer && (onTick || over) && !sel, ticked = sel, firm = picking) }
        }
    }
}

/**
 * THE LIST of a folder's screen: with columns on a wide window (GNOME's list view), two-line rows on a phone or a narrow one.
 * [lit]: the row the keyboard is on (-1: none).
 */
@Composable
private fun BrowseList(lib: FilesHost, prefs: UiPrefs, loc: Loc, acts: RowActs, shown: List<Item>, sortNow: com.eumeter.look.EuSort<SortBy>,
                       listState: androidx.compose.foundation.lazy.LazyListState, listThumb: androidx.compose.ui.unit.Dp,
                       inv: com.eumeter.ui.files.core.Inventory?, entryOf: (Item) -> com.eumeter.ui.files.core.InvEntry?, selected: Set<String>, lit: Int,
                       dropOver: String?, starredKeys: Set<Loc>, where: (Item) -> String?, roles: Map<String, RecordRole>, picking: Boolean,
                       readOnly: Boolean, columns: List<ListColumns.Col>, found: Boolean, foundSort: com.eumeter.look.EuSort<SortBy>?,
                       onAll: (Boolean) -> Unit, onSort: (ListColumns.Col) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
    // THE LIST WITH COLUMNS on a wide window (GNOME's list view: Name, Size, Type, Modified, each heading
    // sorts, each edge drags); the two-line rows on a phone or a narrow window
    val wide = maxWidth >= 640.dp && lib.deviceNoun != "phone"
    val lead = TICK_GUTTER + listThumb + 12.dp
    // while a column's edge is dragged the rows follow it; the widths are kept once it is let go
    var dragged by remember { mutableStateOf<Map<ListColumns.Col, Int>?>(null) }
    val widths = dragged ?: prefs.columnWidths
    val room = maxWidth.value.toInt() - lead.value.toInt() - ROW_TRAIL.value.toInt()
    val cols = if (wide) ColumnsDrawn(widths, room, columns) else null
    // (a row asks for them itself: opened maximised, the rows first drawn kept the narrow window's widths, 2026-12-29)
    val rowCols by androidx.compose.runtime.rememberUpdatedState(cols)
    // WIDER THAN THE WINDOW, once a column was dragged so (Jim, 2026-12-17: "cant resize column more than a limited amount"):
    // headings and rows go sideways together, with a bar under them (and Shift and the wheel)
    val side = rememberScrollState()
    val view = maxWidth
    val whole = if (cols == null) view else maxOf(view, lead + cols.sum.dp + ROW_TRAIL)
    Column(Modifier.fillMaxSize()) {
    Column(Modifier.weight(1f).then(if (cols != null) Modifier.horizontalScroll(side).width(whole) else Modifier)) {
    val all = shown.isNotEmpty() && shown.all { keyOf(it) in selected }
    // (an empty folder has nothing to sort: no headings, which lay over its "Nothing here" — GNOME's empty page)
    if (cols != null && shown.isNotEmpty()) ColumnHeads(if (found) foundSort ?: com.eumeter.look.EuSort(SortBy.HOME, true) else sortNow, widths, cols, room, lead,
        onSort = onSort, labelOf = { if (Gathered.isOne(loc)) Gathered.label(loc, it) else it.label },
        onLive = { dragged = it }, cursor = lib.widthCursor,
        // ALL OF THEM, over the column of circles (Jim, 2026-12-29); ticked, a second press lets them all go
        tickAll = { if (!lib.picking) Box(Modifier.size(28.dp).clip(EuShapes.Pill).clickable { onAll(!all) }, contentAlignment = Alignment.Center) {
            TickCircle("all", hot = false, ticked = all, firm = picking) } },
        onWidths = { prefs.chooseColumnWidths(it) })
    BarLazyColumn(Modifier.fillMaxSize(), state = listState) {
    itemsIndexed(shown, key = { _, i -> keyOf(i) }, contentType = { _, _ -> 0 }) { idx, i ->
        val k = keyOf(i)
        BrowseRow(lib, acts, i, inv, entryOf(i), sel = k in selected, lit = idx == lit, dropLit = dropOver == k, cols = rowCols,
            thumb = listThumb, starred = i.loc in starredKeys, where = where(i), note = roles[k]?.note?.takeIf { lib.canOpenInEumeter },
            picking = picking, readOnly = readOnly)
    }
    item { Spacer(Modifier.height(48.dp)) }
    }
    }
    if (whole > view) SidewaysBar(side)
    }
}
}

/**
 * What [BrowseContents] draws and does: [BrowseScreen]'s own values, states and acts, handed over whole. The two were one
 * function until 2026-12-13, and the names are the same on purpose: the contents read exactly as they did inside it.
 */
private class BrowseParts {
    lateinit var lib: FilesHost
    lateinit var acts: RowActs
    var special: PlaceActs? = null
    lateinit var foundSortS: androidx.compose.runtime.MutableState<com.eumeter.look.EuSort<SortBy>?>
    var foundSort: com.eumeter.look.EuSort<SortBy>? get() = foundSortS.value; set(v) { foundSortS.value = v }
    lateinit var prefs: UiPrefs
    lateinit var loc: Loc
    var clip: Clip? = null
    lateinit var onClip: (Clip?) -> Unit
    lateinit var onOpen: (Loc) -> Unit
    lateinit var onArchive: (Item) -> Unit
    var onNewTab: ((Loc) -> Unit)? = null
    lateinit var put: Paster
    var computer: Boolean = false
    var readOnly: Boolean = false
    var collection: Boolean = false
    var fixed: Boolean = false
    lateinit var q: String
    var deepOn: Boolean = false
    var deepRunning: Boolean = false
    var insideOn: Boolean = false
    var narrowOn: Boolean = false
    lateinit var narrow: SearchNarrow.Choice
    var showHidden: Boolean = false
    var gridOn: Boolean = false
    var canArrange: Boolean = false
    var zoom: Int = 0
    var picking: Boolean = false
    lateinit var items: List<Item>
    lateinit var shown: List<Item>
    lateinit var chosen: List<Item>
    lateinit var placed: Map<String, FolderLayout.Cell>
    lateinit var arranged: Map<String, FolderLayout.Cell>
    lateinit var sortNow: com.eumeter.look.EuSort<SortBy>
    lateinit var listState: androidx.compose.foundation.lazy.LazyListState
    var listThumb: androidx.compose.ui.unit.Dp = androidx.compose.ui.unit.Dp(0f)
    lateinit var gridScrolls: com.eumeter.ui.grid.TileGridScrolls
    lateinit var gridUndo: com.eumeter.ui.grid.GridUndoState
    lateinit var density: androidx.compose.ui.unit.Density
    var inv: com.eumeter.ui.files.core.Inventory? = null
    var spot: Pair<String, String>? = null
    lateinit var roles: Map<String, RecordRole>
    var folderRole: RecordRole? = null
    lateinit var offers: Set<String>
    lateinit var thingAt: HashMap<String, androidx.compose.ui.layout.LayoutCoordinates>
    lateinit var boxRef: Array<androidx.compose.ui.layout.LayoutCoordinates?>
    lateinit var ctxGone: LongArray
    lateinit var mods: BooleanArray
    lateinit var selectedS: androidx.compose.runtime.MutableState<Set<String>>
    lateinit var selectModeS: androidx.compose.runtime.MutableState<Boolean>
    lateinit var plainS: androidx.compose.runtime.MutableState<Boolean>
    lateinit var anchorS: androidx.compose.runtime.MutableState<String?>
    lateinit var cursorS: androidx.compose.runtime.MutableIntState
    lateinit var kbdS: androidx.compose.runtime.MutableState<Boolean>
    lateinit var ctxS: androidx.compose.runtime.MutableState<Ctx?>
    lateinit var pressAtS: androidx.compose.runtime.MutableState<Offset>
    lateinit var bandS: androidx.compose.runtime.MutableState<RubberBand.Box?>
    lateinit var dropOverS: androidx.compose.runtime.MutableState<String?>
    lateinit var editingPathS: androidx.compose.runtime.MutableState<Boolean>
    lateinit var pathSeedS: androidx.compose.runtime.MutableState<String?>
    lateinit var tickS: androidx.compose.runtime.MutableIntState
    lateinit var gridPageS: androidx.compose.runtime.MutableIntState
    lateinit var arrangingS: androidx.compose.runtime.MutableState<Boolean>
    lateinit var zoomStepS: androidx.compose.runtime.State<(Int) -> Unit>
    lateinit var moreMenuS: androidx.compose.runtime.MutableState<Boolean>
    lateinit var searchingS: androidx.compose.runtime.MutableState<Boolean>
    lateinit var queryS: androidx.compose.runtime.MutableState<String>
    lateinit var deepS: androidx.compose.runtime.MutableState<Boolean>
    lateinit var barMenuS: androidx.compose.runtime.MutableState<Loc?>
    lateinit var wholePathS: androidx.compose.runtime.MutableState<Boolean>
    lateinit var insideS: androidx.compose.runtime.MutableState<Boolean>
    lateinit var narrowKindsS: androidx.compose.runtime.MutableState<String>
    lateinit var narrowSpanS: androidx.compose.runtime.MutableState<String>
    lateinit var narrowFromS: androidx.compose.runtime.MutableState<String>
    lateinit var narrowToS: androidx.compose.runtime.MutableState<String>
    var selecting: Boolean = false
    var inRecord: Boolean = false
    var custom: Boolean = false
    var deepNote: String? = null
    var count: Int? = null
    lateinit var shownCrumbs: List<Crumb<Loc>>
    lateinit var screenAt: Array<androidx.compose.ui.layout.LayoutCoordinates?>
    lateinit var onBack: () -> Unit
    var onForward: (() -> Unit)? = null
    var onMenu: (() -> Unit)? = null
    lateinit var onHome: () -> Unit
    lateinit var onUp: (Loc?) -> Unit
    var split: (() -> Unit)? = null
    var splitOn: Boolean = false
    var zoomSpan: Int = 0
    var zoomRows: Int = 0
    lateinit var click: (Item) -> Unit
    lateinit var toggle: (Item) -> Unit
    lateinit var dropped: (Dropped, Loc) -> Boolean
    lateinit var closed: (Loc) -> Boolean
    lateinit var rename: (List<Item>) -> Unit
    lateinit var editInEumeter: (com.eumeter.ui.files.core.RecordRefs.NoteRef) -> Unit
    lateinit var ask: (String, List<Item>) -> Unit
    lateinit var startArranging: () -> Unit
    lateinit var arrangeHere: () -> Unit
    lateinit var entryOf: (Item) -> com.eumeter.ui.files.core.InvEntry?
    lateinit var pasteBlock: (Clip) -> String?
    lateinit var pasteHere: () -> Unit
    lateinit var copyLocation: (Loc) -> Unit
    lateinit var zoomBy: (Int) -> Unit
    lateinit var openIt: (Item) -> Unit
    lateinit var cutOk: (List<Item>) -> Boolean
    lateinit var copyPaths: (List<Item>) -> Unit
    lateinit var leaveSelection: () -> Unit
    lateinit var pasteInto: (Loc) -> Unit
    lateinit var makeLink: (Item) -> Unit
    lateinit var shownNow: () -> List<Item>
    lateinit var measured: (androidx.compose.ui.layout.LayoutCoordinates) -> Map<String, RubberBand.Box>
    lateinit var dropInto: @Composable Modifier.(Loc, String) -> Modifier

    var selected: Set<String> get() = selectedS.value; set(v) { selectedS.value = v }
    var selectMode: Boolean get() = selectModeS.value; set(v) { selectModeS.value = v }
    var plain: Boolean get() = plainS.value; set(v) { plainS.value = v }
    var anchor: String? get() = anchorS.value; set(v) { anchorS.value = v }
    var cursor: Int get() = cursorS.intValue; set(v) { cursorS.intValue = v }
    var kbd: Boolean get() = kbdS.value; set(v) { kbdS.value = v }
    var ctx: Ctx? get() = ctxS.value; set(v) { ctxS.value = v }
    var pressAt: Offset get() = pressAtS.value; set(v) { pressAtS.value = v }
    var band: RubberBand.Box? get() = bandS.value; set(v) { bandS.value = v }
    var dropOver: String? get() = dropOverS.value; set(v) { dropOverS.value = v }
    var editingPath: Boolean get() = editingPathS.value; set(v) { editingPathS.value = v }
    var pathSeed: String? get() = pathSeedS.value; set(v) { pathSeedS.value = v }
    var tick: Int get() = tickS.intValue; set(v) { tickS.intValue = v }
    var gridPage: Int get() = gridPageS.intValue; set(v) { gridPageS.intValue = v }
    var arranging: Boolean get() = arrangingS.value; set(v) { arrangingS.value = v }
    val zoomStep: (Int) -> Unit get() = zoomStepS.value
    var moreMenu: Boolean get() = moreMenuS.value; set(v) { moreMenuS.value = v }
    var searching: Boolean get() = searchingS.value; set(v) { searchingS.value = v }
    var query: String get() = queryS.value; set(v) { queryS.value = v }
    var deep: Boolean get() = deepS.value; set(v) { deepS.value = v }
    var barMenu: Loc? get() = barMenuS.value; set(v) { barMenuS.value = v }
    var wholePath: Boolean get() = wholePathS.value; set(v) { wholePathS.value = v }
    var inside: Boolean get() = insideS.value; set(v) { insideS.value = v }
    var narrowKinds: String get() = narrowKindsS.value; set(v) { narrowKindsS.value = v }
    var narrowSpan: String get() = narrowSpanS.value; set(v) { narrowSpanS.value = v }
    var narrowFrom: String get() = narrowFromS.value; set(v) { narrowFromS.value = v }
    var narrowTo: String get() = narrowToS.value; set(v) { narrowToS.value = v }
}

/** THE CONTENTS of a folder's screen: the grid or the list, the presses and the rubber band over them, the right-click menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BrowseContents(p: BrowseParts) { with(p) {
    // (the bar at the right edge, where there is one: a press on it scrolls and is no row's and no box's; EdgeBars.kt)
    val barWide = if (LocalEdgeBars.current != null) with(androidx.compose.ui.platform.LocalDensity.current) { EdgeBarWidth.toPx() } else 0f
    Box(Modifier.fillMaxSize()
        .pointerInput(Unit) {
            // every press: where (for a right-click menu) and with which keys held (Ctrl/Shift-click)
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    if (e.type == PointerEventType.Press && acts.renaming == null) {
                        // the click that puts a menu away does nothing to what is under it
                        if (computer && e.buttons.isPrimaryPressed && (ctx != null || System.currentTimeMillis() - ctxGone[0] < 60)) { e.changes.forEach { it.consume() }; ctx = null }
                        pressAt = e.changes.first().position
                        mods[0] = e.keyboardModifiers.isCtrlPressed || e.keyboardModifiers.isMetaPressed
                        mods[1] = e.keyboardModifiers.isShiftPressed
                        kbd = false
                        acts.pressed = true; acts.taken = false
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
        // ZOOM WITH THE WHEEL: Ctrl and the wheel, a step at a time (a touchpad's many small turns are one step each 150 ms)
        .pointerInput(Unit) {
            var last = 0L
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    if (e.type != PointerEventType.Scroll) continue
                    val k = e.keyboardModifiers
                    if (!(k.isCtrlPressed || k.isMetaPressed)) continue
                    val dy = e.changes.firstOrNull()?.scrollDelta?.y ?: continue
                    e.changes.forEach { it.consume() }
                    val now = System.currentTimeMillis()
                    if (dy != 0f && now - last > 150) { last = now; zoomStep(if (dy < 0) 1 else -1) }
                }
            }
        }
        // RUBBER BAND: with the mouse, a drag from empty space draws a box and picks what it touches (Ctrl turns
        // each over, Shift adds); a click on empty space puts the selection down. A press on a thing's name or picture,
        // or on a thing that is picked, is the thing's (open, drag it); from the rest of its row a drag draws the box, as
        // a click there selects. A hold that doesn't move is the grid's (arranging).
        .pointerInput(loc, arranging) {
            if (arranging) return@pointerInput
            awaitPointerEventScope {
                while (true) {
                    val down = awaitPointerEvent(PointerEventPass.Initial)
                    if (down.type != PointerEventType.Press || !down.buttons.isPrimaryPressed) continue
                    if (acts.renaming != null) continue
                    val ch = down.changes.firstOrNull() ?: continue
                    if (ch.type != androidx.compose.ui.input.pointer.PointerType.Mouse) continue
                    val box = boxRef[0] ?: continue
                    val start = ch.position
                    if (barWide > 0f && start.x >= box.size.width - barWide) continue
                    val key = measured(box).entries.firstOrNull { it.value.contains(start.x, start.y) }?.key
                    val on = key?.let { k -> shownNow().firstOrNull { keyOf(it) == k } }
                    val beside = on != null && computer && !lib.picking && keyOf(on) !in selected && !acts.onName(on, start) && !acts.onTick(on, start)
                    if (on != null && !beside) continue
                    // A PRESS IS ONE THING'S (Jim, 2026-12-17: dragging a column was "also holding left click like draggin a
                    // highlight box"): what is neither a row nor empty space (a column's edge or heading, the bar under the
                    // list, a page's dot, a menu being put away) has taken it by now, and then no box is drawn and nothing
                    // is put down. (This read the press before anything under it could take it.)
                    // (a row takes a press beside its name too, for the click it may become: it is told apart from a button on it)
                    if (awaitPointerEvent(PointerEventPass.Main).changes.any { it.id == ch.id && it.isConsumed } && (!beside || acts.taken)) continue
                    val slop = if (beside) minOf(viewConfiguration.touchSlop, 8.dp.toPx()) else viewConfiguration.touchSlop
                    val k = down.keyboardModifiers
                    val c = k.isCtrlPressed || k.isMetaPressed; val sh = k.isShiftPressed
                    val before = selected
                    var going = false
                    while (true) {
                        val e = awaitPointerEvent(PointerEventPass.Initial)
                        val p = e.changes.firstOrNull { it.id == ch.id } ?: break
                        if (!p.pressed) {
                            if (!going && !beside && !c && !sh && selected.isNotEmpty() && !selectMode) leaveSelection()
                            break
                        }
                        if (!going && RubberBand.started(p.position.x - start.x, p.position.y - start.y, slop)) going = true
                        if (going) {
                            plain = false
                            p.consume()
                            val b = RubberBand.box(start.x, start.y, p.position.x, p.position.y)
                            band = b
                            selected = RubberBand.selection(before, RubberBand.hits(b, measured(box)), c, sh)
                        }
                    }
                    band = null
                }
            }
        }
        .onGloballyPositioned { boxRef[0] = it }
        // (timed starts only: the moment this folder's rows were first drawn)
        .then(if (StartMarks.out == null) Modifier else Modifier.drawWithContent { drawContent(); if (shown.isNotEmpty()) StartMarks.once("rows " + loc.path) })
        // a drop on the folder's own space lands here; lit while a drag is over it
        .dropInto(loc, "")
        .then(if (dropOver == "") Modifier.border(2.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.medium) else Modifier)) {

        // what a row or tile does, in one holder that is the same for all of them: a row is drawn again only when
        // something of its own changed, not whenever anything on the screen did
        acts.thingAt = thingAt
        acts.box = boxRef
        acts.computer = computer
        acts.click = click
        acts.toggle = toggle
        acts.menu = { i, at ->
            if (keyOf(i) !in selected) { if (computer && twoFor(prefs, i)) { selected = setOf(keyOf(i)); anchor = keyOf(i); plain = true } else selected = emptySet() }
            cursor = shown.indexOf(i)
            ctx = Ctx(i, at ?: pressAt)
        }
        acts.newTab = onNewTab
        // (dragged by its name or picture, or with what is picked; from the rest of its row the drag is the box's, from a button nobody's)
        acts.dragged = { i -> if (acts.taken) emptyList() else if (keyOf(i) in selected) chosen else if (computer && !lib.picking && !acts.onName(i, pressAt) && !acts.onTick(i, pressAt)) emptyList() else listOf(i) }
        acts.opensAtOnce = { i -> computer && !lib.picking && !picking && !twoFor(prefs, i) }
        acts.hover = { k, on -> dropOver = if (on) k else if (dropOver == k) null else dropOver }
        acts.drop = dropped
        acts.closed = closed
        acts.rename = { i -> cursor = shown.indexOf(i); rename(listOf(i)) }
        acts.unstar = { i -> prefs.toggleStar(i) }
        acts.editNote = editInEumeter
        @Composable
        fun Modifier.itemInput(i: Item): Modifier = itemInput(lib, acts, i, readOnly)
        val starredNow = prefs.starred
        val starredKeys = remember(starredNow) { starredNow.mapTo(HashSet()) { it.loc } }

        val where: (Item) -> String? = { i -> when {
            i.where != null -> i.where
            collection -> parentOf(i.loc)?.let { lib.label(it) }
            !deepOn -> null
            else -> parentOf(i.loc)?.let { p -> p.path.removePrefix(loc.path).trim('/').replace("/", " › ").ifEmpty { null } }
        } }
        if (shown.isEmpty() && searching && (q.isNotEmpty() || narrowOn) && !(deepOn && deepRunning)) Quiet(
            (if (q.isEmpty()) "Nothing " else if (insideOn) "Nothing with that in its name or text " else "Nothing called that ") +
                (if (deep && deepOn) "here or below" else "in this folder") +
                // narrowed: what it was narrowed to is said, so an empty answer isn't read as "no such file"
                (if (narrowOn) " among " + SearchNarrow.words(narrow) else "") + ".")
        // AN EMPTY FOLDER SAYS SO, with what can be done next — it used to be a blank screen
        // (over the list or grid, which is drawn after it and fills the page: under it, the buttons here got no press)
        if (shown.isEmpty() && !searching && Gathered.isOne(loc)) {
            if (loc == Gathered.RECENT && lib.fullAccess == false) Box(Modifier.zIndex(1f)) { RecentNeedsAccess(lib) } else Quiet(Gathered.empty(loc, !computer))
        } else if (shown.isEmpty() && !searching) Column(Modifier.zIndex(1f).padding(bottom = 8.dp)) {
            Quiet(when {
                collection -> "No files of this kind on this ${lib.deviceNoun}."
                items.isEmpty() && !showHidden && !readOnly -> "Nothing here. (Hidden files aren't shown.)"
                else -> "Nothing here."
            })
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!fixed) FilledTonalButton(onClick = { ask("new", emptyList()) }) { EuLabel("New folder") }
                if (!readOnly && !collection && !showHidden) TextButton(onClick = { prefs.chooseHidden(true) }) { EuLabel("Show hidden files") }
            }
        }
        if (gridOn) Column(Modifier.fillMaxSize()) {
            ArrangedGrid(shown, ::keyOf, nameOf = { it.name }, placed = placed, arranging = arranging,
                scrolls = gridScrolls, page = gridPage, onPage = { gridPage = it }, undo = gridUndo,
                onPhone = lib.deviceNoun == "phone",
                onArrange = { startArranging() },
                onDone = { arranging = false },
                onTileMenu = { i -> selected = emptySet(); cursor = shown.indexOf(i); ctx = Ctx(i, pressAt) },
                onChange = { now, what, undoLabel ->
                    val before = arranged
                    // A MOVE IS WHAT THE GRID SHOWS CHANGING (Jim, 2026-11-20: "says moved when you didn't move it"):
                    // dropped back where it stood, the stored map may differ (the folder pinned as it stands) but
                    // nothing on screen does — then nothing is written and nothing is said.
                    if (FolderLayout.changes(shown.map { it.name }, before, now)) {
                        prefs.arrange(loc, now); prefs.did(what, redo = { prefs.arrange(loc, now) }) { prefs.arrange(loc, before) }
                        // the same undo on eumeter's chip while arranging: it takes this change back, once
                        val mine = prefs.undos.lastOrNull()
                        gridUndo.offer(undoLabel) { if (mine != null && prefs.undos.lastOrNull() === mine) prefs.undoLast() }
                    }
                }) { i ->
                val idx = shown.indexOf(i)
                BrowseTile(lib, acts, i, sel = keyOf(i) in selected, lit = kbd && idx == cursor, dropLit = dropOver == keyOf(i),
                    input = if (arranging || acts.renaming == keyOf(i)) Modifier else Modifier.itemInput(i), starred = i.loc in starredKeys, where = where(i), picking = picking && !arranging)
            }
        } else BrowseList(lib, prefs, loc, acts, shown, sortNow, listState, listThumb, inv, entryOf = { entryOf(it) }, selected = selected,
            lit = if (kbd) cursor else -1, dropOver = dropOver, starredKeys = starredKeys, where = where, roles = roles, picking = picking,
            readOnly = readOnly, columns = if (Gathered.isOne(loc)) Gathered.columns(loc) else if (collection || deepOn) ListColumns.FOUND else ListColumns.FOLDER,
            found = deepOn, foundSort = foundSort, onAll = { on -> if (on) { plain = false; selected = shown.map(::keyOf).toSet() } else leaveSelection() }, onSort = { c ->
                // what a search found is sorted on its own; a heading clicked anywhere else is the folder's order, kept
                if (deepOn) foundSort = ListColumns.clicked(foundSort ?: com.eumeter.look.EuSort(SortBy.HOME, true), c)
                else { FileSort.chooseFor(prefs, loc, ListColumns.clicked(sortNow, c)); arranging = false } })

        // the rubber band's box, while it is drawn
        band?.let { b ->
            val tint = MaterialTheme.colorScheme.primary
            Box(Modifier.offset { IntOffset(b.left.toInt(), b.top.toInt()) }
                .size(with(density) { (b.right - b.left).toDp() }, with(density) { (b.bottom - b.top).toDp() })
                .background(tint.copy(alpha = 0.12f)).border(1.dp, tint.copy(alpha = 0.6f)))
        }
        // the right-click menu, where the pointer was
        ctx?.let { c ->
            Box(Modifier.offset { IntOffset(c.at.x.toInt(), c.at.y.toInt()) }) {
                // on a computer it doesn't take the pointer: a right click elsewhere moves it there (as every file manager's
                // does; it only went away), and a left click anywhere else only puts it away
                DropdownMenu(expanded = true, onDismissRequest = { ctx = null; ctxGone[0] = System.currentTimeMillis() },
                    properties = androidx.compose.ui.window.PopupProperties(focusable = !computer)) {
                    if (c.item == null) FolderMenu(lib, prefs, loc, fixed, spot, clip, pasteBlock, close = { ctx = null },
                        eumeterAsk = folderRole?.item?.let { { ask("delete-here", emptyList()) } },
                        ask = { w -> ask(w, emptyList()) }, paste = pasteHere, selectAll = { selected = shown.map(::keyOf).toSet() },
                        select = { selectMode = true },
                        refresh = { tick++ }, typePath = { pathSeed = null; editingPath = true },
                        copyPath = { copyLocation(loc) },
                        arrange = if (canArrange && !arranging) startArranging else null, templates = { ask("templates", emptyList()) },
                    zoomIn = { zoomBy(1) }.takeIf { zoom < Zoom.levels(gridOn) - 1 }, zoomOut = { zoomBy(-1) }.takeIf { zoom > 0 })
                    else if (special != null) special!!.menu(if (keyOf(c.item) in selected) chosen else listOf(c.item)) { ctx = null }
                    else ItemMenu(lib, prefs, loc, if (keyOf(c.item) in selected) chosen else listOf(c.item), readOnly, basics = true, spot = spot,
                        roles = roles, offers = offers,
                        close = { ctx = null }, open = openIt, onOpen = onOpen, onArchive = onArchive, ask = { w, t -> ask(w, t) },
                        clip = { cl -> if (!cl.move || cutOk(cl.items)) { onClip(cl); leaveSelection() } }, copyPaths = copyPaths, done = { leaveSelection() }, onNewTab = onNewTab,
                        select = { x -> selectMode = true; plain = false; selected = selected + keyOf(x); anchor = keyOf(x) },
                        pasteInto = if (clip != null) pasteInto else null, pasteIntoBlock = { d -> clip?.let { put.block(it, d) } ?: if (closed(d)) "Nothing can go there" else null },
                        makeLink = { x -> makeLink(x) }, deleteForever = { x -> ask("delete-forever", x) })
                }
            }
        }
    }
} }

/** Back in a folder's screen, by the rule (NavStack.kt); its own part, so that a path being typed ([typing]) is read here and not by the whole screen. */
@Composable
private fun BrowseBack(typing: androidx.compose.runtime.State<Boolean>, overlay: Boolean, selecting: Boolean, searching: Boolean, active: Boolean, onStep: (BackStep?) -> Unit) {
    val step = backStep(overlay = overlay || typing.value, selecting = selecting, searching = searching)
    ScreenBack(step, active) { onStep(step) }
}

/** THE TOP of a folder's screen: the bar (or the selection's), where you are, the search or the sort strip, the clipboard waiting. */
@Composable
private fun BrowseTop(p: BrowseParts) { with(p) {
    val onNewTab = p.onNewTab
    // ── the bar ──
    if (selecting) {
        BrowseSelectionBar(lib, prefs, loc, selected.size, shown, chosen, readOnly, computer, inRecord, roles, offers, spot,
            moreMenu, { moreMenu = it }, select = { selected = it }, leaveSelection = { leaveSelection() }, onClip = onClip,
            cutOk = { cutOk(it) }, rename = { rename(it) }, ask = { w, t -> ask(w, t) }, openIt = { openIt(it) }, onOpen = onOpen,
            onArchive = onArchive, copyPaths = { copyPaths(it) }, special = special)
    } else {
        BrowseTitleBar(lib, loc, Virtual.isVirtual(loc), count, tracked = spot != null, special = special, onDone = if (canArrange && arranging) ({ arranging = false }) else null, onBack = onBack, onForward = onForward, onMenu = onMenu,
            searching = searching, onSearch = { searching = !searching; if (!searching) query = "" }, moreMenu = moreMenu, onMore = { moreMenu = it }) {
            FolderMenu(lib, prefs, loc, fixed, spot, clip, pasteBlock, close = { moreMenu = false },
                eumeterAsk = folderRole?.item?.let { { ask("delete-here", emptyList()) } },
                ask = { w -> ask(w, emptyList()) }, paste = pasteHere, selectAll = { selected = shown.map(::keyOf).toSet() },
                select = { selectMode = true },
                refresh = { tick++ }, typePath = { pathSeed = null; editingPath = true }, copyPath = { copyLocation(loc) },
                split = split, splitOn = splitOn, newTab = onNewTab?.let { f -> { f(loc) } },
                arrange = if (canArrange && !arranging) startArranging else null, templates = { ask("templates", emptyList()) },
                zoomIn = { zoomBy(1) }.takeIf { zoom < Zoom.levels(gridOn) - 1 }, zoomOut = { zoomBy(-1) }.takeIf { zoom > 0 })
        }
    }

    BrowsePath(p)
    if (readOnly && loc.root.startsWith("eumeter:")) Text("From eumeter: notes here are readable copies; “Edit in eumeter” opens the note itself.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))

    // ── search ──
    if (searching) {
        BrowseSearch(lib, query, { query = it }, insideOn, deep, { deep = it }, collection, readOnly, inside, { inside = it }, narrow,
            onKinds = { narrowKinds = it }, onSpan = { narrowSpan = it }, narrowFrom = narrowFrom, onFrom = { narrowFrom = it },
            narrowTo = narrowTo, onTo = { narrowTo = it }, deepNote = deepNote, deepOn = deepOn)
    } else {
        // ── sort and view: one quiet strip — the family's controls (FileSort → eu-look EuListControls) ──
        BoxWithConstraints {
        // (a narrow phone with large letters has no room for both words: there it is in the folder's ⋮)
        val roomy = maxWidth >= 360.dp * androidx.compose.ui.platform.LocalDensity.current.fontScale
        val wide = maxWidth >= 860.dp * androidx.compose.ui.platform.LocalDensity.current.fontScale
        com.eumeter.look.EuListBar(sort = sortNow,
            // "Custom" is one of the orders of a folder that can be arranged (the grid) or already is
            keys = FileSort.keysFor(loc, custom = !collection && (gridOn || arranged.isNotEmpty())),
            onSort = { s ->
                // Custom in a folder nobody arranged yet: it is pinned as it stands (every tile keeps the cell it
                // shows in), so from here on nothing moves by itself and it is the person's to drag
                if (s.key == SortBy.CUSTOM && arranged.isEmpty()) prefs.arrange(loc, FolderLayout.place(items.map { it.name }, emptyMap(), zoomSpan, zoomRows))
                else { FileSort.chooseFor(prefs, loc, s); if (s.key != SortBy.CUSTOM) arranging = false }
            },
            modifier = Modifier.padding(horizontal = 8.dp),
            // list or grid, for THIS folder (the gear on eufiles' home sets what every other folder shows): its icon, never the word
            listView = !gridOn, onListView = { list -> prefs.chooseGridFor(loc, !list); arranging = false }) {
            // ARRANGING: eumeter's edit mode for this folder's grid, left by eumeter's Done (entered by a hold on
            // empty space, or ⋮ › Arrange tiles — eumeter's gear › Arrange tiles)
            // ARRANGE, in plain sight beside it (Jim, 2026-12-17: "dont see an obvious "arrange" button as if like in grid mode to
            // visually sort and order"): it was a hold on empty space, or a line in a menu that only the grid had
            if (!arranging && !collection && !lib.picking && shown.isNotEmpty() && roomy)
                TextButton(onClick = arrangeHere) {
                    if (computer) { Icon(Icons.Outlined.DashboardCustomize, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.width(6.dp)) }
                    EuLabel("Arrange tiles", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            // SELECT, as a word in plain sight (U64): a long press still starts it, but is no longer the only way in
            if (!arranging && shown.isNotEmpty() && !(lib.picking && !lib.pickMultiple))
                TextButton(onClick = { selectMode = true }) { EuLabel("Select", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            // THE EVERYDAY ONES, where the row has room for their words (Jim, 2026-12-29: "quick convenience buttons near the top row
            // in otherwise dead space, like new folder"); on a narrower one they are in the folder's ⋮, as they were
            if (wide && !arranging && !lib.picking) {
                @Composable fun quick(icon: androidx.compose.ui.graphics.vector.ImageVector, word: String, run: () -> Unit) = TextButton(onClick = run) {
                    Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.width(6.dp))
                    EuLabel(word, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (!fixed) quick(Icons.Outlined.CreateNewFolder, "New folder") { ask("new", emptyList()) }
                if (!fixed && lib.canNewFile) quick(Icons.AutoMirrored.Outlined.NoteAdd, "New file") { ask("newfile", emptyList()) }
                if (lib.pathOf(loc) != null) quick(Icons.Outlined.ContentCopy, "Copy location") { copyLocation(loc) }
            }
            if (canArrange && arranging) {
                if (arranged.isNotEmpty()) TextButton(onClick = {
                    val before = arranged
                    prefs.arrange(loc, emptyMap()); prefs.did("Put back in order", redo = { prefs.arrange(loc, emptyMap()) }) { prefs.arrange(loc, before) }
                }) { EuLabel("Put back in order", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        }
    }

    // ── the clipboard, waiting to be pasted ──
    clip?.takeIf { !fixed && it !== put.barGone }?.let { c -> BrowseClipStrip(c, pasteBlock(c), pasted = c === put.pasted, onCancel = { onClip(null) }, onPaste = pasteHere) }
    HorizontalDivider()
} }

/** WHERE YOU ARE, in a folder's screen. A part of its own: a click on it draws this row again and nothing else. */
@Composable
private fun BrowsePath(p: BrowseParts) { with(p) {
    val onNewTab = p.onNewTab
    // ── where you are: crumbs, or the path as text — one quiet row either way (PathBar) ──
    val pathHere = lib.pathOf(loc)
    Box(Modifier.onGloballyPositioned { screenAt[1] = it }) {
        PathBar(pathHere.orEmpty(), editing = editingPath && pathHere != null, seed = pathSeed, onEditing = { editingPath = it },
            onGo = { typedPath ->
                val l = lib.locOfPath(typedPath)
                if (l == null) lib.problem = "There's no folder at “$typedPath”." else { editingPath = false; if (l != loc) onOpen(l) }
            },
            complete = { typedPath ->
                val cut = typedPath.lastIndexOf('/')
                val dir = if (cut < 0) null else lib.locOfPath(typedPath.substring(0, cut + 1).ifEmpty { "/" })
                if (dir == null) null else withContext(Dispatchers.IO) {
                    runCatching { listAny(lib, dir, true).filter { it.isDir }.map { it.name } }.getOrNull()?.let { completedPath(typedPath, it) } }
            },
            onMenu = { if (pathHere != null) barMenu = loc }) {
            // a click anywhere on the bar but a crumb above this place gives the path as text: its empty end, all of it (half of it
            // was dead), and the name of the place you are in
            val quiet = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            Box(Modifier.fillMaxSize().then(if (pathHere != null) Modifier.clickable(quiet, null) { pathSeed = null; editingPath = true } else Modifier),
                contentAlignment = Alignment.CenterStart) {
                CrumbRow<Loc>(shownCrumbs, here = loc, onTop = onHome, onMore = { wholePath = true }, onCrumb = { l -> onUp(l) },
                    // a crumb takes what is dropped on it (DropRules), lit while a drag is over it
                    crumbModifier = { l -> if (readOnly) Modifier else Modifier.dropInto(l, "crumb:" + keyOf(Item(l, "", true)))
                        .then(if (dropOver == "crumb:" + keyOf(Item(l, "", true))) Modifier.background(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.shapes.small) else Modifier) },
                    onCrumbMenu = { l -> if (lib.pathOf(l) != null) barMenu = l })
            }
        }
        // A RIGHT-CLICK ON THE PATH: its location copied in one click (GNOME's path bar menu), from a crumb or the bar
        DropdownMenu(expanded = barMenu != null, onDismissRequest = { barMenu = null }) {
            val at = barMenu
            if (at != null) {
                com.eumeter.look.EuMenuItem(text = { Text("Copy location") }, onClick = { barMenu = null; copyLocation(at) }, modifier = tightRow(computer))
                if (at != loc && onNewTab != null) com.eumeter.look.EuMenuItem(text = { Text("Open in new tab") }, onClick = { barMenu = null; onNewTab(at) }, modifier = tightRow(computer))
                if (at == loc) com.eumeter.look.EuMenuItem(text = { Text("Edit location") }, trailingIcon = { if (computer) Text("Ctrl+L", color = MaterialTheme.colorScheme.onSurfaceVariant) },
                    onClick = { barMenu = null; pathSeed = null; editingPath = true }, modifier = tightRow(computer))
            }
        }
    }
} }
