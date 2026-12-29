package com.eumeter.eureferences.shared

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row as LayoutRow
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FilterNone
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.ManageSearch
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material.icons.outlined.StickyNote2
import androidx.compose.material.icons.outlined.ViewColumn
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.UnfoldLess
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.foundation.focusable
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.nativeKeyCode
import com.eumeter.eureferences.Finding
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.eumeter.eureferences.Find
import com.eumeter.eureferences.Folder
import com.eumeter.eureferences.Json
import com.eumeter.eureferences.Note
import com.eumeter.eureferences.Placed
import com.eumeter.look.euFocusRing
import com.eumeter.eureferences.Work
import com.eumeter.look.EuConfirm
import com.eumeter.look.EuGearMenu
import com.eumeter.look.EuIconAction
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuListBar
import com.eumeter.look.EuMenu
import com.eumeter.look.EuMenuItem
import com.eumeter.look.EuOutlinedTextField
import com.eumeter.look.EuSelection
import com.eumeter.look.EuSelectionBar
import com.eumeter.look.EuShapes
import com.eumeter.look.EuSort
import com.eumeter.look.EuSortHead
import com.eumeter.look.EuSortKey
import com.eumeter.look.EuTopBar
import com.eumeter.look.rememberEuSort
import kotlin.math.roundToInt
import com.eumeter.look.EuSearchField

internal val SORTS = listOf(
    EuSortKey(SortBy.ADDED, "Added", startsAscending = false), EuSortKey(SortBy.YEAR, "Year", startsAscending = false),
    EuSortKey(SortBy.AUTHOR, "Creator"), EuSortKey(SortBy.TITLE, "Title"), EuSortKey(SortBy.WHERE, "Publication"), EuSortKey(SortBy.TYPE, "Item type"), EuSortKey(SortBy.FILE, "Has a file"),
    EuSortKey(SortBy.MODIFIED, "Modified", startsAscending = false), EuSortKey(SortBy.PUBLISHER, "Publisher"), EuSortKey(SortBy.DOI, "DOI"), EuSortKey(SortBy.NOTES, "Notes", startsAscending = false),
)

/** The ground of what is picked: a row of the list, a place at the side. Plainly lighter than the ground under the pointer, and not the accent, which is kept for news. */
@Composable
internal fun pickedGround(): Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.17f)

/** What is asked of the person over the library; one at a time. */
internal sealed interface Ask {
    data class NewFolder(val parent: String, val works: Set<String> = emptySet()) : Ask
    data class Rename(val folder: Folder) : Ask
    data class MoveFolder(val folder: Folder) : Ask
    data class DeleteFolder(val folder: Folder) : Ask
    data class Search(val folder: Folder?, val find: Find) : Ask
    data class Folders(val ids: Set<String>) : Ask
    data class MoveTo(val ids: Set<String>, val from: String) : Ask
    data class Tags(val ids: Set<String>) : Ask
    data class Export(val ids: Set<String>?, val name: String?) : Ask
    data class Delete(val ids: Set<String>) : Ask
    data class RenameTag(val tag: String) : Ask
    data class DeleteTag(val tag: String) : Ask
    data class MergeTag(val tag: String) : Ask
    /** A new note on the work [id]. */
    /** Works that are no longer in Zotero go to the bin here too. */
    data class RemoveGone(val ids: Set<String>) : Ask
    /** Works that do not look like one work are about to be made one: [into] is kept, [why] says what differs. */
    data class Merge(val into: String, val ids: Set<String>, val why: String) : Ask
}

/**
 * "Merge into one" on what is selected, wherever it is pressed: at once where the works are known to be one work that is
 * certainly here twice ([Store.doubles]); else asked first, with what differs between them (a walk of 2026-12-25: two unrelated
 * works were made one on a single press, the selection gone with it).
 */
internal fun mergeAsked(store: Store, rows: List<Row>, selection: EuSelection<String>, ask: (Ask) -> Unit) {
    if (rows.size < 2) return
    val ids = rows.map { it.id }.toSet(); val best = rows.maxBy { it.item.csl.size }
    if (store.doubles.any { g -> g.sure && g.rows.size >= ids.size && g.rows.map { it.id }.containsAll(ids) }) { store.merge(best.id, ids - best.id); selection.clear(); return }
    val titles = rows.map { it.titled }.distinct().size; val years = rows.map { it.work.year }.distinct().size; val firsts = rows.map { it.work.authors.firstOrNull()?.family.orEmpty().lowercase() }.distinct().size
    ask(Ask.Merge(best.id, ids, listOfNotNull(if (titles > 1) "$titles different titles" else null, if (years > 1) "$years different years" else null, if (firsts > 1) "$firsts different first authors" else null).joinToString(", ").ifEmpty { "nothing says they are one work that is here twice" }))
}

/** Not a stop of the Tab key on a computer: the list it is in is one stop, walked by the arrows. */
/** The key beside the right Ctrl that opens a menu (a computer's keyboard sends it as code 525, which Compose has no name for there), or Shift+F10. */
internal fun menuKey(e: androidx.compose.ui.input.key.KeyEvent): Boolean = e.key == Key.Menu || e.key.nativeKeyCode == 525 || (e.key == Key.F10 && e.isShiftPressed)

internal fun Modifier.noStop(store: Store, stop: Boolean = false): Modifier = if (store.side.phone || stop) this else focusProperties { canFocus = false }

// ── dragging, with a mouse ───────────────────────────────────────────────

/** Works, or a folder, held by the mouse over the side list. */
internal class Dragging {
    var works by mutableStateOf<Set<String>>(emptySet())
    var folder by mutableStateOf<String?>(null)
    var at by mutableStateOf(Offset.Zero)
    var shift by mutableStateOf(false)
    val on: Boolean get() = works.isNotEmpty() || folder != null
    val targets = mutableStateMapOf<String, Rect>()
    /** The folder under the pointer, and for a dragged folder whether it lands before (-1), in (0) or after it (1). */
    val over: Pair<String, Int>? get() {
        val (id, r) = targets.entries.firstOrNull { (_, r) -> r.contains(at) } ?: return null
        val y = (at.y - r.top) / r.height
        return id to if (folder == null) 0 else if (y < 0.28f) -1 else if (y > 0.72f) 1 else 0
    }
    fun drop(store: Store, done: () -> Unit) {
        val o = over; val a = store.arrangement
        if (o != null) {
            val f = folder; val t = a.folder(o.first)
            if (f != null && t != null) when (o.second) {
                0 -> if (t.find == null) store.moveFolder(f, t.id)
                -1 -> store.moveFolder(f, t.parent, t.id)
                else -> a.inside(t.parent).let { l -> store.moveFolder(f, t.parent, l.getOrNull(l.indexOfFirst { it.id == t.id } + 1)?.id) }
            } else if (t != null && t.find == null && works.isNotEmpty()) store.file(works, t.id, out = (store.place as? Place.In)?.folder?.takeIf { shift && it != t.id && a.folder(it)?.find == null })
            done()
        }
        works = emptySet(); folder = null
    }
}

// ── the library ──────────────────────────────────────────────────────────

/**
 * The library: folders and views at the side, the works in the middle, the one that is open beside them. Where there is
 * no room for that (a phone), the first page is the folders, and [listOpen] the works of the one that was pressed.
 */
@Composable
internal fun LibraryScreen(store: Store, selection: EuSelection<String>, query: String, onQuery: (String) -> Unit, openId: String?, open: (Page) -> Unit, close: () -> Unit, listOpen: Boolean, onList: (Boolean) -> Unit, onNarrow: (Boolean) -> Unit) {
    // (what is asked is read in [AsksOf] alone: a dialog opening does not draw the whole page again, which at 4,500 works was most of its tenth of a second)
    val asked = remember { mutableStateOf<Ask?>(null) }; var ask by asked
    val drag = remember { Dragging() }
    val place = store.place
    var origin by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(store.rows) { selection.keepOnly(store.rows.map { it.id }) }
    LaunchedEffect(place) { selection.clear() }
    val openRow = openId?.let { id -> store.row(id) }
    // the keyboard: the table has it once it is pressed; Ctrl+F goes to the search field from anywhere
    val keys = remember { FocusRequester() }; val search = remember { FocusRequester() }
    // the list's own keys, for an arrow pressed while a button of the open work has the keyboard: the list still moves
    val listKeys = remember { mutableStateOf<((androidx.compose.ui.input.key.KeyEvent) -> Boolean)?>(null) }
    var cameFrom by remember { mutableStateOf<Triple<Place, String, String>?>(null) }; val seenTurn = remember { intArrayOf(store.folderTurn) }
    LaunchedEffect(store.droppedNew) { store.droppedNew?.let { store.droppedNew = null; open(Page.Work(it)) } }
    // back from the reader or another page with a work open (a computer): the list has the keyboard again, so Enter and the arrows go on from that work
    LaunchedEffect(Unit) { if (!store.side.phone && openId != null) { androidx.compose.runtime.withFrameNanos { }; runCatching { keys.requestFocus() } } }
    // at the start (a computer): the list of works has the keyboard as soon as there is one, so the arrows, Enter and typing for a
    // work mean something before anything was pressed (the fourth walk: nothing had it, and Tab began in the side list)
    LaunchedEffect(store.ready, store.rows.isNotEmpty()) { if (!store.side.phone && openId == null && store.ready && store.rows.isNotEmpty()) for (i in 0 until 30) { androidx.compose.runtime.withFrameNanos { }; if (runCatching { keys.requestFocus() }.isSuccess) break } }
    LaunchedEffect(store.listAsked) { if (store.listAsked > 0) runCatching { keys.requestFocus() } }
    LaunchedEffect(store.searchAsked) { if (store.searchAsked > 0) runCatching { search.requestFocus() } }
    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }
        .onPreviewKeyEvent { e -> if (e.type == KeyEventType.KeyDown && e.isCtrlPressed && e.key == Key.F) { runCatching { search.requestFocus() }; true } else false }
        .onKeyEvent { e -> if (e.type == KeyEventType.KeyDown && (e.key == Key.DirectionDown || e.key == Key.DirectionUp || e.key == Key.PageDown || e.key == Key.PageUp) && listKeys.value?.invoke(e) == true) { runCatching { keys.requestFocus() }; true } else false }) {
        // from 760 dp the open work stands beside the list, so that going down the list never takes the list away
        val narrow = maxWidth < 640.dp; val roomy = maxWidth >= 760.dp; val wide = maxWidth >= 980.dp
        LaunchedEffect(narrow) { onNarrow(narrow) }
        // nothing to arrange yet: the empty page alone, with its ways in
        val bare = store.ready && store.rows.isEmpty() && store.arrangement.folders.isEmpty() && store.arrangement.loose.isEmpty() && store.bin.isEmpty()
        // (a phone: what was typed to find a folder has done its work once one is pressed, and is not still filtering the first page on the way back)
        val go: (Place) -> Unit = { p -> store.place = p; onList(true); if (openId != null) close(); if (narrow) store.folderFind = "" }
        val page: @Composable (Modifier, Boolean) -> Unit = { m, alone -> if (openRow != null) WorkPane(store, openRow, m, if (alone) close else null, open = open, close = close, ask = { ask = it }) }
        LaunchedEffect(openId) { if (openId != null) store.lastOpened = openId }
        // A folder gone to from a work's chip where the work has the whole page (a phone, a narrow window): the page gives way to the folder's
        // works, so the press is seen to have done something, and Back is that work again, in the place it was opened from.
        val alone = narrow || !roomy
        LaunchedEffect(store.folderTurn) { if (store.folderTurn != seenTurn[0]) { seenTurn[0] = store.folderTurn; val f = (store.place as? Place.In)?.folder
            if (alone && openId != null && f != null) { cameFrom = Triple(store.shownFrom, openId, f); onList(true); close() } } }
        // (the way back stands while that folder is shown and no other work was opened: two effects, since the one above closes the work a frame after it is read here)
        LaunchedEffect(store.place) { cameFrom?.let { if (store.place != Place.In(it.third)) cameFrom = null } }
        LaunchedEffect(openId) { if (openId != null) cameFrom = null }
        cameFrom?.let { (was, work, _) -> LocalBacks.current?.Register(openId == null) { cameFrom = null; store.place = was; if (store.row(work) != null) open(Page.Work(work)) } }
        // several picked: the pane says so and what can be done with them, never one stale work
        val several = selection.size > 1
        val width = maxWidth.value
        when {
            narrow && openRow != null -> page(Modifier.fillMaxSize(), true)
            narrow && !listOpen && !bare && query.isBlank() -> Column(Modifier.fillMaxSize()) {
                HomeBar(store, open, { ask = it }); Now(store, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                SearchField(query, { if (it.isNotBlank()) store.place = Place.All; onQuery(it) }, "Search everything", Modifier.padding(horizontal = 16.dp).padding(top = 10.dp))
                Places(store, null, go, { ask = it }, open, drag, Modifier.fillMaxSize())
            }
            narrow -> Middle(store, selection, query, onQuery, openId, open, { ask = it }, drag, true, if (bare) null else { { if (selection.active) selection.clear() else { onQuery(""); onList(false) } } }, Modifier.fillMaxSize(), keys, search, listKeys)
            else -> LayoutRow(Modifier.fillMaxSize()) {
                // the two edges are dragged, and stay where they were put; the list in the middle never gets narrower than it can be read
                // (where room is short it is the open work that narrows, before the list: 420 dp holds a creator, a title and a year)
                val side = (store.sideWidth.takeIf { it > 0f } ?: if (wide) 236f else 200f).coerceIn(140f, maxOf(140f, width * 0.4f))
                // one work picked by the keyboard alone (Shift and an arrow) is that work, shown, and never a bar that says "1 selected" beside nothing
                val oneRow = openRow ?: if (selection.size == 1) store.row(selection.keys.first()) else null
                val paneOn = roomy && (oneRow != null || several)
                val pane = (store.paneWidth.takeIf { it > 0f } ?: maxOf(300f, width * 0.34f)).coerceIn(240f, maxOf(240f, width - side - 420f))
                if (!bare) { Places(store, place, go, { ask = it }, open, drag, Modifier.width(side.dp).fillMaxHeight()); Splitter(store) { by -> store.sideWidth = (side + by).coerceIn(140f, maxOf(140f, width * 0.4f)) } }
                if (!roomy && openRow != null) page(Modifier.weight(1f).fillMaxHeight(), true)
                else Middle(store, selection, query, onQuery, openId, open, { ask = it }, drag, false, null, Modifier.weight(1f).fillMaxHeight(), keys, search, listKeys)
                if (paneOn) { Splitter(store) { by -> store.paneWidth = (pane - by).coerceIn(240f, maxOf(240f, width - side - 420f)) }
                    if (several) SeveralPane(store, selection, Modifier.width(pane.dp).fillMaxHeight(), open) { ask = it } else if (openRow != null) page(Modifier.width(pane.dp).fillMaxHeight(), false)
                    else if (oneRow != null) WorkPane(store, oneRow, Modifier.width(pane.dp).fillMaxHeight(), null, open = open, close = { selection.clear() }, ask = { ask = it }) }
            }
        }
        if (drag.on) {
            val t = drag.over?.let { store.arrangement.folder(it.first) }; val f = drag.folder?.let { store.arrangement.folder(it) }
            val what = if (f != null) "“${f.name}”" else if (drag.works.size == 1) "1 work" else "${drag.works.size} works"
            val words = when { t == null -> what; t.find != null && (f == null || drag.over!!.second == 0) -> "“${t.name}” is a saved search"; f != null -> if (drag.over!!.second == 0) "$what into “${t.name}”" else what
                drag.shift && store.place is Place.In -> "Move $what to “${t.name}”"; else -> "$what also in “${t.name}”" }
            Surface(Modifier.offset { IntOffset((drag.at.x - origin.x).roundToInt() + 14, (drag.at.y - origin.y).roundToInt() + 10) }, shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 4.dp) {
                EuLabel(words, Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
    AsksOf(store, asked, selection) { ids -> if (openId in ids) close(); selection.clear() }
}

/** The dialog that is open over the library, if one is: the one place that reads which. */
@Composable
private fun AsksOf(store: Store, asked: androidx.compose.runtime.MutableState<Ask?>, selection: EuSelection<String>, onDeleted: (Set<String>) -> Unit) {
    asked.value?.let { a -> Asks(store, a, { asked.value = it }, onDeleted = onDeleted, selection = selection) }
}

/** The edge between two parts of the window: dragged, the part beside it grows or shrinks ([by], in dp); where it is let go is remembered. */
@Composable
private fun Splitter(store: Store, moved: (Float) -> Unit) {
    val d = androidx.compose.ui.platform.LocalDensity.current.density; val move = rememberUpdatedState(moved)
    Box(Modifier.width(7.dp).fillMaxHeight().edgeCursor().testTag("splitter").pointerInput(Unit) { detectDragGestures(onDragEnd = { store.keepWidths() }) { ch, x -> ch.consume(); move.value(x.x / d) } }, contentAlignment = Alignment.Center) { VerticalDivider() }
}

/** Several works picked: how many, which, and what can be done with all of them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SeveralPane(store: Store, selection: EuSelection<String>, modifier: Modifier, open: (Page) -> Unit, ask: (Ask) -> Unit) {
    val ids = selection.keys; val rows = remember(ids, store.rows) { store.rows.filter { it.id in ids } }; val works = rows.map { it.work }
    val here = (store.place as? Place.In)?.folder?.let { store.arrangement.folder(it) }?.takeIf { it.find == null }
    Column(modifier) {
        EuTopBar("${ids.size} works selected", null) { EuIconAction(EuIcons.Close, "Clear the selection", { selection.clear() }, tooltip = tip(store)) }
        Sheet(8) {
            for (r in rows.take(12)) Text(listOf(names(r.work), r.work.year?.toString().orEmpty(), r.work.title).filter { it.isNotEmpty() }.dotted(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (rows.size > 12) Quiet("and ${rows.size - 12} more")
            HorizontalDivider()
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FilledTonalButton({ store.copyCitation(works) }) { EuLabel("Copy as one citation") }
                FilledTonalButton({ store.copyList(works) }) { EuLabel("Copy as a list") }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FilledTonalButton({ ask(Ask.Folders(ids)) }) { EuLabel("Folders…") }
                FilledTonalButton({ ask(Ask.Tags(ids)) }) { EuLabel("Tags…") }
                if (here != null) TextButton({ ask(Ask.MoveTo(ids, here.id)) }) { EuLabel("Move to…") }
                if (here != null) TextButton({ store.unfile(ids, here.id); selection.clear() }) { EuLabel("Take out of “${here.name}”") }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (ids.size <= 40) TextButton({ open(Page.Cite(rows.map { it.id })) }) { EuLabel("Cite with pages or other words…") }
                TextButton({ ask(Ask.Export(ids, null)) }) { EuLabel("Export…") }
                if (store.side.records.isNotEmpty() && ids.size <= 40) TextButton({ open(Page.Online(rows.map { it.id })) }) { EuLabel("Check online…") }
                TextButton({ mergeAsked(store, rows, selection, ask) }) { EuLabel("Merge into one") }
                TextButton({ store.relateAll(ids); if (ids.size <= Store.RELATE_MOST) selection.clear() }) { EuLabel("Mark as related") }
            }
            TextButton({ ask(Ask.Delete(ids)) }) { EuLabel("Delete…", color = MaterialTheme.colorScheme.error) }
            Quiet("Drag them onto a folder at the side to file them, or out of the window to attach their PDFs, or their entries where there is none.")
        }
    }
}

@Composable
private fun HomeBar(store: Store, open: (Page) -> Unit, ask: (Ask) -> Unit, title: String = "eureferences", onBack: (() -> Unit)? = null, more: @Composable RowScope.() -> Unit = {}) = EuTopBar(title, onBack = onBack) {
    more()
    EuIconAction(EuIcons.Add, "Add a work", { open(Page.Edit(null)) }, tooltip = tip(store))
    EuIconAction(Icons.Outlined.LibraryBooks, if (store.side.phone) "Bring in a library or a reference" else "Bring in from Zotero or a file", { open(Page.BringIn) }, tooltip = tip(store))
    EuIconAction(Icons.Outlined.Description, "A Word document", { open(Page.Document) }, tooltip = tip(store))
    EuGearMenu(onOpenSettings = { open(Page.Settings) }) {
        Action("Style: ${store.style.label}…") { open(Page.Styles) }
        Switch("Include subfolders", store.below) { store.showBelow(it) }
        Action("Export the library…", enabled = store.rows.isNotEmpty()) { ask(Ask.Export(null, null)) }
    }
}

@Composable
internal fun SearchField(query: String, onQuery: (String) -> Unit, hint: String, modifier: Modifier = Modifier) =
    FindField(query, onQuery, hint, modifier.testTag("search"))

// ── folders and views ────────────────────────────────────────────────────

/** A tag's colours to choose from: the family's own warm tones and quiet others that can be told apart on dark and light. */
internal val TAG_COLOURS = listOf("#D4860A", "#CF6A35", "#B85068", "#8E6BB0", "#4F82B8", "#3E9A94", "#6E9A3E", "#9A8878")
internal fun colour(hex: String?): Color? = hex?.removePrefix("#")?.toLongOrNull(16)?.let { Color(0xFF000000 or it) }

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun Places(store: Store, current: Place?, go: (Place) -> Unit, ask: (Ask) -> Unit, open: (Page) -> Unit, drag: Dragging, modifier: Modifier) {
    // (the list stands where it stood: its state is the library's, not this page's, so a page visited and left finds it again)
    val a = store.arrangement; val state = store.listState("side"); val c = MaterialTheme.colorScheme
    val parents = remember(a.folders) { a.folders.mapTo(HashSet()) { it.parent } }
    // typed: every folder whose name has all of it, each with where it is; else the tree, open as far as the person opened it
    val words = remember(store.folderFind) { Finding.words(store.folderFind) }
    val tree: List<Pair<Folder, Int>> = remember(a.folders, store.opened, words) {
        if (words.isEmpty()) a.tree { it.id in store.opened } else Finding.pick(a.tree().map { it.first }, words) { it.name }.map { it to 0 } }
    val firstGroup = remember(tree, store.groups) { tree.firstOrNull { it.second == 0 && it.first.id in store.groups }?.first?.id }
    val loose = remember(store.rows) { store.rows.count { it.about.folders.isEmpty() } }
    val views: List<Triple<Place, ImageVector, Int?>> = buildList {
        add(Triple(Place.All, Icons.Outlined.AutoStories, store.rows.size)); add(Triple(Place.Recent, Icons.Outlined.Schedule, null)); add(Triple(Place.Loose, Icons.Outlined.FolderOff, loose))
        add(Triple(Place.Notes, Icons.Outlined.StickyNote2, a.loose.size)); add(Triple(Place.Doubles, Icons.Outlined.FilterNone, store.doubles.size + store.corrections.size))
        // (nothing to ask about and nothing made one: not shown, as "No longer in Zotero" is not while it is empty)
        if (store.versionPairs.isNotEmpty() || store.folded.isNotEmpty() || store.preprintsHere || current == Place.Versions) add(Triple(Place.Versions, Icons.Outlined.Layers, store.versionPairs.size))
        if (store.gone.isNotEmpty() || current == Place.Gone) add(Triple(Place.Gone, Icons.Outlined.LinkOff, store.gone.size))
        add(Triple(Place.Bin, EuIcons.Delete, store.bin.size))
    }
    val finds = a.folders.size > 12 || store.folderFind.isNotEmpty()
    // the tags of what is shown, as Zotero's selector: those chosen, the coloured, then by how many works have them
    var tagFind by remember { mutableStateOf("") }; var allTags by remember { mutableStateOf(false) }
    val here = remember(store.rows, a, store.doubles, store.below, store.tags, store.autoTags, current) { store.tagsIn(current ?: Place.All) }
    // (the order is worked out once for the tags that are here, not again at every letter typed to find one)
    val order = remember(here, a.colours, store.tags) { (store.tags.toList() + a.colours.keys.filter { it in here } + here.entries.filter { it.key !in a.colours }.sortedByDescending { it.value }.map { it.key }).distinct() }
    val fits = remember(order, tagFind) { Finding.pick(order, Finding.words(tagFind)) { it } }
    val room = if (store.side.phone) 12 else 24
    val tags = if (allTags || tagFind.isNotBlank()) fits else fits.take(maxOf(room, store.tags.size + a.colours.size))
    // thousands of tags are drawn a handful of lines at a time, as the list comes to them (a walk of 2026-12-25: 7,000 chips laid out at once took three seconds)
    val tagLines = remember(tags) { tags.chunked(40) }
    // with more than a few, the tags are found by typing and are not each a stop of the Tab key; Enter in the field presses the first found
    val tagField = if (store.side.phone) fits.size > room || tagFind.isNotBlank() else order.size > 12 || tagFind.isNotBlank() || (store.tags.isNotEmpty() && store.uses.size > 12)
    val pressTag: (String) -> Unit = { t -> store.tags = if (t in store.tags) store.tags - t else store.tags + t; if (current == null) go(Place.All) }
    // the menu of a folder, opened by the mouse on its row or by the keyboard on the one that is picked
    var menuOf by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) { onDispose { drag.targets.clear() } }

    // the keyboard, once a place was pressed: Up and Down go from place to place, Right opens a folder (or goes into it), Left closes it (or goes to the one it is in)
    val focus = remember { FocusRequester() }
    val stops = views.map { it.first } + tree.map { Place.In(it.first.id) }
    val before = views.size + 1 + (if (finds) 1 else 0) + (if (tree.isEmpty()) 1 else 0)
    fun see(n: Int) { val i = if (n < views.size) n else before + (n - views.size); val l = state.layoutInfo; val whole = l.visibleItemsInfo.filter { it.offset >= 0 && it.offset + it.size <= l.viewportEndOffset }
        if (whole.isNotEmpty() && whole.none { it.index == i }) state.requestScrollToItem(if (i <= whole.first().index) i else (i - whole.size + 1).coerceAtLeast(0)) }
    fun to(n: Int) { stops.getOrNull(n)?.let { go(it); see(n) } }
    // the search for a folder emptied again: the folder that was pressed in it is in view in the tree, not somewhere below
    val seeNow by rememberUpdatedState { n: Int -> see(n) }; val stopsNow by rememberUpdatedState(stops); val currentNow by rememberUpdatedState(current)
    // (only then: coming back to this page from another leaves the side list where it was)
    val finding = remember { booleanArrayOf(words.isNotEmpty()) }
    LaunchedEffect(words.isEmpty()) { if (words.isEmpty() && finding[0]) { androidx.compose.runtime.withFrameNanos { }; stopsNow.indexOf(currentNow).takeIf { it >= 0 }?.let { seeNow(it) } }; finding[0] = words.isNotEmpty() }
    // gone to from a work's folder chip: the folder is brought into view here, once (its parents were opened by the store)
    LaunchedEffect(store.showing, tree) { val f = store.showing ?: return@LaunchedEffect; val n = stopsNow.indexOf(Place.In(f)); if (n < 0) return@LaunchedEffect
        androidx.compose.runtime.withFrameNanos { }; seeNow(n); store.showing = null }
    val pressed: (Place) -> Unit = { p -> runCatching { focus.requestFocus() }; go(p) }
    val onKey: (androidx.compose.ui.input.key.KeyEvent) -> Boolean = fun(e: androidx.compose.ui.input.key.KeyEvent): Boolean {
        if (e.type != KeyEventType.KeyDown || store.side.phone) return false
        val at = stops.indexOf(current); val f = (current as? Place.In)?.folder; val folder = f?.let { a.folder(it) }
        // Ctrl+N: a new folder; on a folder, F2 renames it, Delete asks to delete it, and the menu key (or Shift+F10) opens what the right button opens
        if (e.isCtrlPressed) return if (e.key == Key.N) { ask(Ask.NewFolder("")); true } else false
        if (menuKey(e)) { if (folder != null) { see(at); menuOf = folder.id }; return folder != null }
        return when (e.key) {
            Key.F2 -> { folder?.let { ask(Ask.Rename(it)) }; folder != null }
            Key.Delete -> { folder?.let { ask(Ask.DeleteFolder(it)) }; folder != null }
            Key.DirectionDown -> { to(if (at < 0) 0 else minOf(at + 1, stops.size - 1)); true }
            Key.DirectionUp -> { to(if (at < 0) 0 else maxOf(at - 1, 0)); true }
            Key.DirectionRight -> { if (f != null && f in parents && words.isEmpty()) { if (f !in store.opened) { store.fold(f); /* what it holds comes into view, where it was the last line seen */ see(at + 1) } else to(at + 1) }; true }
            Key.DirectionLeft -> { if (f != null && words.isEmpty()) { if (f in parents && f in store.opened) store.fold(f) else a.folder(f)?.parent?.takeIf { it.isNotEmpty() }?.let { p -> to(stops.indexOf(Place.In(p))) } }; true }
            Key.MoveHome -> { to(0); true }; Key.MoveEnd -> { to(stops.size - 1); true }
            else -> false
        }
    }
    Column(modifier) { Box(Modifier.weight(1f).euFocusRing().focusRequester(focus).onKeyEvent(onKey).focusable()) {
        LazyColumn(Modifier.fillMaxSize().testTag("side"), state, contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp)) {
            items(views, key = { it.first.slot }) { (p, icon, n) -> View(store, p, icon, n?.takeIf { p != Place.Recent }, current, pressed) }
            item("folders") { Head("Folders") {
                if (parents.size > 1) { val any = store.opened.isNotEmpty()
                    EuIconAction(if (any) Icons.Outlined.UnfoldLess else Icons.Outlined.UnfoldMore, if (any) "Collapse all folders" else "Expand all folders", { store.foldAll(!any) }, Modifier.size(32.dp), tooltip = tip(store)) }
                EuIconAction(Icons.Outlined.ManageSearch, "New saved search", { ask(Ask.Search(null, Find())) }, Modifier.size(32.dp), tooltip = tip(store))
                EuIconAction(Icons.Outlined.CreateNewFolder, "New folder", { ask(Ask.NewFolder("")) }, Modifier.size(32.dp), tooltip = tip(store)) } }
            if (finds) item("folderfind") { FindField(store.folderFind, { store.folderFind = it }, "Find a folder", Modifier.padding(horizontal = 12.dp).padding(bottom = 6.dp).testTag("folderfind"), small = true,
                onEnter = { tree.firstOrNull()?.takeIf { words.isNotEmpty() }?.let { (f, _) -> store.reveal(f.id); pressed(Place.In(f.id)) } }) }
            if (tree.isEmpty()) item("none") { Quiet(if (words.isNotEmpty()) "No folder is called that." else "None yet. A work can be in several folders at once.", Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
            items(tree, key = { it.first.id }) { (f, d) ->
                // Zotero's group libraries stand after the person's own folders, under their own word, as in Zotero's side pane
                if (f.id == firstGroup && words.isEmpty()) EuLabel("Group libraries", Modifier.padding(start = 16.dp, top = 10.dp, bottom = 2.dp), color = c.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                FolderRow(store, f, d, f.id in parents && words.isEmpty(), current == Place.In(f.id), { p -> if (words.isNotEmpty()) store.reveal(f.id); pressed(p) }, ask, drag, menuOf == f.id, { menuOf = if (it) f.id else null },
                    where = if (words.isEmpty()) null else a.path(f.id).dropLast(1).joinToString(" / "))
            }
            if (store.uses.isNotEmpty()) item("tags") { Head("Tags") {
                if (store.tags.isNotEmpty()) TextButton({ store.tags = emptySet() }, Modifier.height(32.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)) { EuLabel("Clear") }
                Box { var more by remember { mutableStateOf(false) }
                    EuIconAction(EuIcons.More, "What the tags here show", { more = true }, Modifier.size(32.dp), tooltip = tip(store))
                    EuMenu(more, { more = false }) {
                        EuMenuItem(text = { EuLabel("Tags that came from Zotero") }, trailingIcon = if (store.autoTags) { { Icon(EuIcons.Done, "shown") } } else null, onClick = { more = false; store.showAutoTags(!store.autoTags) })
                        EuMenuItem(text = { EuLabel("Rename, merge, colour: all ${store.uses.size} tags") }, onClick = { more = false; open(Page.Tags) })
                    } }
            } }
            if (store.uses.isNotEmpty() && tagField) item("tagfind") { FindField(tagFind, { tagFind = it }, "Find a tag", Modifier.padding(horizontal = 12.dp).padding(bottom = 6.dp).testTag("tagfind"), small = true,
                onEnter = { fits.firstOrNull()?.takeIf { tagFind.isNotBlank() }?.let(pressTag) }) }
            if (tags.isNotEmpty()) items(tagLines.size, key = { "tagflow$it" }, contentType = { "tags" }) { n ->
                FlowRow(Modifier.padding(horizontal = 12.dp).padding(top = if (n > 0) 6.dp else 0.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (t in tagLines[n]) TagChip(store, t, on = t in store.tags, count = here[t], stop = !tagField, onClick = { pressTag(t) })
                }
            }
            else if (store.uses.isNotEmpty()) item("notags") { Quiet(if (tagFind.isNotBlank()) "No tag here is called that." else "Nothing shown here has a tag.", Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
            if (fits.size > tags.size) item("moretags") { TextButton({ allTags = true }, Modifier.padding(horizontal = 4.dp)) { EuLabel("Show all ${fits.size} here") } }
            if (store.uses.isNotEmpty()) item("alltags") { TextButton({ open(Page.Tags) }, Modifier.padding(horizontal = 4.dp)) { EuLabel("All ${store.uses.size} tags") } }
        }
        SideBar(state)
    }
    CarryFoot(store, open); ZoteroFoot(store, open) }
}

/** The one library on the person's devices, at the foot of the folders: when something last came, and what has not left yet. Nothing while it is off. */
@Composable
private fun CarryFoot(store: Store, open: (Page) -> Unit) {
    val l = store.carryLine(); if (l.isEmpty()) return
    HorizontalDivider()
    Column(Modifier.fillMaxWidth().clickable(onClickLabel = "The same library on your devices, in Settings") { open(Page.Settings) }.padding(horizontal = 16.dp, vertical = 6.dp)) {
        EuLabel("One library on your devices", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        for (x in l) Text(x, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Zotero's line at the foot of the side list (a computer): when its folder was last read, and the button that reads it again. Nothing where there is no Zotero. */
@Composable
private fun ZoteroFoot(store: Store, open: (Page) -> Unit) {
    if (store.side.phone || !store.zoteroLooked || store.zoteroPlace == null) return
    val c = MaterialTheme.colorScheme; val read = store.zoteroReadAt.isNotEmpty()
    HorizontalDivider()
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp)) {
        LayoutRow(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable(onClickLabel = "What the last reading of Zotero came to") { open(Page.BringIn) }) {
                EuLabel(if (store.zoteroReading) "Reading Zotero…" else if (read) "Zotero read" else "Zotero is on this computer", style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
                // (the day and the time whole, on two lines where the side is narrow)
                if (read && !store.zoteroReading) Text(store.zoteroWhen(), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant, maxLines = 2)
            }
            if (read) TextButton({ store.readZotero() }, Modifier.height(32.dp), enabled = !store.zoteroReading && store.busy == null, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp)) { EuLabel("Read again") }
            else TextButton({ open(Page.BringIn) }, Modifier.height(32.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp)) { EuLabel("Bring it in…") }
        }
        // of what "All works" is made: each of Zotero's libraries and what is not Zotero's, each on the whole width (a group's name is long); the whole account is on Bring in
        if (read && !store.zoteroReading) for ((what, n) in store.zoteroHere) Text("$what: $n", Modifier.padding(end = 10.dp), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        store.zoteroProblem?.let { SelectionContainer { Text(it, style = MaterialTheme.typography.bodySmall, color = c.error, maxLines = 6, overflow = TextOverflow.Ellipsis) } }
    }
}

@Composable
private fun Head(words: String, more: @Composable RowScope.() -> Unit) = LayoutRow(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 2.dp).heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
    EuLabel(words, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge); more()
}

@Composable
private fun rowHeight(store: Store) = if (store.side.phone) 48.dp else 32.dp

@Composable
private fun View(store: Store, p: Place, icon: ImageVector, count: Int?, current: Place?, go: (Place) -> Unit) {
    val c = MaterialTheme.colorScheme; val on = p == current
    LayoutRow(Modifier.fillMaxWidth().padding(horizontal = 6.dp).background(if (on) pickedGround() else Color.Transparent, EuShapes.Small).noStop(store).clickable { go(p) }.heightIn(min = rowHeight(store)).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(18.dp), tint = if (on) c.onSurface else c.onSurfaceVariant); Spacer(Modifier.width(10.dp))
        // (at the side the long name of the preprints' page is its first word; the page itself keeps the whole of it)
        // (a name that has no room on one line takes a second: "Notes on their own" was cut to "Notes on their o…" at the side of a window 800 wide)
        Text(if (p == Place.Versions) "Preprints" else store.name(p), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = c.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (count != null && count > 0) { Spacer(Modifier.width(6.dp)); Quiet("$count") }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderRow(store: Store, f: Folder, depth: Int, holds: Boolean, on: Boolean, go: (Place) -> Unit, ask: (Ask) -> Unit, drag: Dragging, /** Its menu is open, and what opens and closes it (the mouse here, the keyboard from the list). */ menu: Boolean, setMenu: (Boolean) -> Unit, /** Where it is, said after its name when the folders are searched. */ where: String? = null) {
    val c = MaterialTheme.colorScheme; var corner by remember { mutableStateOf(Offset.Zero) }
    val over = drag.over?.takeIf { drag.on && it.first == f.id }; var hot by remember { mutableStateOf(false) }
    // works held by the system's own drag (the table's) land here; Shift moves them out of the folder that is open. Files from another program become works in it.
    val spot = if (f.find != null) DropSpot() else DropSpot(hover = { hot = it != null },
        works = { ids, shift -> store.file(ids, f.id, out = (store.place as? Place.In)?.folder?.takeIf { shift && it != f.id && store.arrangement.folder(it)?.find == null }); true },
        files = { files, _ -> store.dropNew(files, f.id); true })
    DisposableEffect(f.id) { onDispose { drag.targets.remove(f.id) } }
    Box {
        LayoutRow(
            Modifier.fillMaxWidth().onGloballyPositioned { drag.targets[f.id] = it.boundsInRoot(); corner = it.positionInRoot() }.padding(horizontal = 6.dp)
                .background(if ((hot || over?.second == 0) && f.find == null) c.primary.copy(alpha = 0.28f) else if (on) pickedGround() else Color.Transparent, EuShapes.Small)
                .drops(spot).secondary { setMenu(true) }
                .then(if (store.side.phone) Modifier else Modifier.pointerInput(f.id) { detectDragGestures(onDragStart = { drag.folder = f.id; drag.at = corner + it }, onDragEnd = { drag.drop(store) {} }, onDragCancel = { drag.folder = null }) { ch, _ -> ch.consume(); drag.at = corner + ch.position } })
                .noStop(store).combinedClickable(onLongClick = { setMenu(true) }) { go(Place.In(f.id)) }.heightIn(min = rowHeight(store)).padding(start = (4 + 14 * depth).dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(if (store.side.phone) 32.dp else 22.dp).then(if (holds) Modifier.noStop(store).clickable(onClickLabel = "Open or close") { store.fold(f.id) } else Modifier), contentAlignment = Alignment.Center) {
                // closed: it points at the name; open: it points down at what is inside
                if (holds) Icon(if (f.id in store.opened) Icons.Outlined.ExpandMore else Icons.Outlined.ChevronRight, if (f.id in store.opened) "Open" else "Closed", Modifier.size(18.dp), tint = c.onSurfaceVariant)
            }
            Icon(if (f.find != null) Icons.Outlined.ManageSearch else if (f.id in store.groups) Icons.Outlined.Groups else Icons.Outlined.Folder, if (f.id in store.groups) "A group library of Zotero's" else null, Modifier.size(18.dp), tint = if (on) c.onSurface else c.onSurfaceVariant); Spacer(Modifier.width(8.dp))
            // found by a search: the name whole on a line of its own, and under it, quieter, where it is (the nearest folder kept when that is long)
            if (where.isNullOrEmpty()) EuLabel(f.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = c.onSurface)
            else Column(Modifier.weight(1f).padding(vertical = 3.dp)) { EuLabel(f.name, style = MaterialTheme.typography.bodyMedium, color = c.onSurface); FolderWhere(where) }
            store.counts[f.id]?.let { if (it > 0) { Spacer(Modifier.width(6.dp)); Quiet("$it") } }
            if (store.side.phone || on) EuIconAction(EuIcons.More, "What can be done with this folder", { setMenu(true) }, Modifier.noStop(store).size(if (store.side.phone) 40.dp else 26.dp)) else Spacer(Modifier.width(8.dp))
        }
        if (over != null && over.second != 0) HorizontalDivider(Modifier.align(if (over.second < 0) Alignment.TopStart else Alignment.BottomStart).padding(start = (10 + 14 * depth).dp), thickness = 2.dp, color = c.primary)
        EuMenu(menu, { setMenu(false) }) {
            @Composable fun m(words: String, act: () -> Unit) = EuMenuItem(text = { EuLabel(words) }, onClick = { setMenu(false); act() })
            f.find?.let { q -> m("Change the search") { ask(Ask.Search(f, q)) } } ?: m("New folder inside") { ask(Ask.NewFolder(f.id)) }
            m("Rename") { ask(Ask.Rename(f)) }
            m("Move up") { store.nudge(f.id, down = false) }; m("Move down") { store.nudge(f.id, down = true) }
            m("Move to…") { ask(Ask.MoveFolder(f)) }
            m("Export…") { ask(Ask.Export(store.held(Place.In(f.id)).map { it.id }.toSet(), f.name)) }
            HorizontalDivider()
            EuMenuItem(text = { EuLabel("Delete…", color = c.error) }, onClick = { setMenu(false); ask(Ask.DeleteFolder(f)) })
        }
    }
}

/** The right mouse button, pressed on it. */
private fun Modifier.secondary(act: () -> Unit): Modifier = this.pointerInput(Unit) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(PointerEventPass.Initial); if (e.type == PointerEventType.Press && e.buttons.isSecondaryPressed) { e.changes.forEach { it.consume() }; act() } } } }

@Composable
internal fun TagChip(store: Store, name: String, on: Boolean, count: Int? = null, onRemove: (() -> Unit)? = null, /** A stop of the Tab key (not where there are many and a field finds them). */ stop: Boolean = true, onClick: (() -> Unit)? = null) {
    val c = MaterialTheme.colorScheme; val own = colour(store.arrangement.colours[name])
    LayoutRow(Modifier.background(if (on) c.primary.copy(alpha = 0.30f) else c.surfaceVariant, CircleShape).then(if (onClick != null) Modifier.noStop(store, stop).clickable(onClick = onClick) else Modifier).heightIn(min = if (store.side.phone) 36.dp else 26.dp).padding(start = 10.dp, end = if (onRemove != null) 2.dp else 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (own != null) { Box(Modifier.size(9.dp).background(own, CircleShape)); Spacer(Modifier.width(6.dp)) }
        EuLabel(name, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelLarge)
        if (count != null) { Spacer(Modifier.width(6.dp)); Quiet("$count") }
        if (onRemove != null) EuIconAction(EuIcons.Close, "Take “$name” off", onRemove, Modifier.size(24.dp).padding(4.dp))
    }
}

// ── the works ────────────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Middle(store: Store, selection: EuSelection<String>, query: String, onQuery: (String) -> Unit, openId: String?, open: (Page) -> Unit, ask: (Ask) -> Unit, drag: Dragging, narrow: Boolean, onBack: (() -> Unit)?, modifier: Modifier, keys: FocusRequester, search: FocusRequester, listKeys: androidx.compose.runtime.MutableState<((androidx.compose.ui.input.key.KeyEvent) -> Boolean)?>? = null) {
    val place = store.place
    key(place.slot) {
        // one order and one set of columns for every place, as in Zotero, unless the person set this one apart
        val slot = remember(place, store.columnsTurn) { store.sortSlot(place) }
        val sort = rememberEuSort(slot, SORTS, EuSort(SortBy.ADDED, false), store.memory) { it.name }
        val columns = remember(place, store.columnsTurn) { store.columns(place) }
        androidx.compose.runtime.LaunchedEffect(query, store.deep) { if (store.deep && query.isNotBlank()) { kotlinx.coroutines.delay(500); store.lookInside(query) } }
        val shown = remember(store.rows, store.arrangement, store.doubles, store.below, store.tags, place, query, sort.value, store.deep, store.deepHits, store.thenBy, store.gone) { store.shown(query, sort.value.key, sort.value.ascending, place) }
        val from = (place as? Place.In)?.folder?.let { store.arrangement.folder(it) }
        Column(modifier) {
            if (selection.active) {
                val picked = shown.filter { it.id in selection }.map { it.work }; val ids = selection.keys
                EuSelectionBar(selection.size, onClose = { selection.clear() }, tooltip = tip(store)) {
                    if (!narrow) EuIconAction(Icons.Outlined.FormatQuote, "Copy as one citation", { store.copyCitation(picked) }, tooltip = tip(store))
                    EuIconAction(Icons.Outlined.ContentCopy, "Copy as a list", { store.copyList(picked) }, tooltip = tip(store))
                    EuIconAction(Icons.Outlined.Folder, "Folders", { ask(Ask.Folders(ids)) }, tooltip = tip(store))
                    EuIconAction(Icons.Outlined.Sell, "Tags", { ask(Ask.Tags(ids)) }, tooltip = tip(store))
                    EuIconAction(EuIcons.Delete, "Delete", { ask(Ask.Delete(ids)) }, tint = MaterialTheme.colorScheme.error, tooltip = tip(store))
                    Box { var more by remember { mutableStateOf(false) }
                        EuIconAction(EuIcons.More, "More", { more = true }, tooltip = tip(store))
                        EuMenu(more, { more = false }) {
                            @Composable fun m(words: String, act: () -> Unit) = EuMenuItem(text = { EuLabel(words) }, onClick = { more = false; act() })
                            m("Select all ${shown.size}") { selection.selectAll(shown.map { it.id }) }
                            m("Copy as one citation") { store.copyCitation(picked) }
                            if (ids.size <= 40) m("Cite with pages or other words…") { open(Page.Cite(shown.filter { it.id in ids }.map { it.id })) }
                            if (from != null && from.find == null) { m("Move to…") { ask(Ask.MoveTo(ids, from.id)) }; m("Take out of “${from.name}”") { store.unfile(ids, from.id); selection.clear() } }
                            if (ids.size > 1) m("Merge into one") { mergeAsked(store, shown.filter { it.id in ids }, selection, ask) }
                            if (ids.size > 1) m("Mark as related") { store.relateAll(ids); if (ids.size <= Store.RELATE_MOST) selection.clear() }
                            if (store.side.records.isNotEmpty() && ids.size <= 40) m("Check online…") { open(Page.Online(shown.filter { it.id in ids }.map { it.id })) }
                            m("Export…") { ask(Ask.Export(ids, null)) }
                        } }
                }
            } else HomeBar(store, open, ask, if (narrow || place != Place.All) store.heading(place).ifEmpty { "All works" } else "eureferences", onBack)
            store.damaged?.let { SelectionContainer { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) } }
            Now(store, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            // (the quiet lines of these lists can be selected and copied, each by itself ([Quiet]); their titles are, each in its own)
            if (place == Place.Bin) { QuietSelects(true) { Column(Modifier.fillMaxSize()) { BinList(store) } }; return@Column }
            if (place == Place.Notes) { QuietSelects(true) { Column(Modifier.fillMaxSize()) { NotesList(store, query, onQuery) } }; return@Column }
            // (every work deleted: they are in the bin, and the page says so and how to get them back; it is not the first day again)
            if (store.ready && store.rows.isEmpty() && store.damaged == null) { if (store.bin.isNotEmpty()) AllBinned(store, open) else Empty(store, open); return@Column }
            if (store.rows.isEmpty()) return@Column
            if (place == Place.Versions) { VersionsList(store, open); return@Column }
            if (place == Place.Gone) GoneHead(store, selection, shown, ask)
            if (place != Place.Doubles) {
                SearchField(query, onQuery, if (place == Place.All) "Any word: names, titles, notes, tags" else "Search in “${store.name(place)}”", Modifier.padding(horizontal = 16.dp).padding(top = 10.dp).focusRequester(search).onFocusChanged { store.inSearch = it.hasFocus }
                    // Down from the field goes to the list: the first work, or the one after where it stood
                    .onPreviewKeyEvent { e -> if (e.type == KeyEventType.KeyDown && query.isEmpty() && !store.side.phone && e.isCtrlPressed && (e.key == Key.Z || e.key == Key.Y)) windowKey(store, e)     // (nothing typed here: Undo and Redo are the library's)
                        else if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionDown && listKeys?.value?.invoke(e) == true) { runCatching { keys.requestFocus() }; true } else false })
                if (store.tags.isNotEmpty()) FlowRow(Modifier.padding(horizontal = 16.dp).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { for (t in store.tags) TagChip(store, t, true, onRemove = { store.tags = store.tags - t }) }
                val all = store.held(place).size
                if (store.deep && query.isNotBlank() && store.deepSaid.isNotEmpty()) Quiet(store.deepSaid, Modifier.padding(horizontal = 16.dp).padding(top = 6.dp))
                // the bar keeps one height whatever is in it, so the list under it never jumps when a search is typed
                // (inside the PDFs: only where there are PDFs to look into; a phone has those it was asked to get)
                val inside = query.isNotBlank() && store.side.pdf != null && (!store.side.phone || store.pdfs.values.any { it is PdfAt.Here })
                val saves = query.isNotBlank() || store.tags.isNotEmpty()
                val extras: @Composable () -> Unit = {
                    val pad = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)
                    if (inside) TextButton({ store.searchDeep(!store.deep) }, Modifier.height(if (narrow) 40.dp else 30.dp), contentPadding = pad) { if (store.deep) { Icon(EuIcons.Done, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)) }; EuLabel("Also inside the PDFs") }
                    if (saves) TextButton({ ask(Ask.Search(null, Find(query.trim(), store.tags.toList(), folder = from?.takeIf { it.find == null }?.id.orEmpty()))) }, Modifier.height(if (narrow) 40.dp else 30.dp), contentPadding = pad) { EuLabel("Save this search") }
                }
                // the order is said here whenever no column says it: on a narrow screen, and when the column it goes by is not among those shown
                val says = narrow || columns.none { it != Col.TAGS && it.sort == sort.value.key }
                LayoutRow(Modifier.fillMaxWidth().padding(start = if (says) 6.dp else 16.dp, end = 12.dp).height(if (narrow) 44.dp else 34.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (says) com.eumeter.look.EuSortButton(sort.value, SORTS, { sort.set(it) })
                    Spacer(Modifier.weight(1f))
                    if (!narrow) extras()
                    Text(if (shown.size == all) (if (all == 1) "1 work" else "$all works") else "${shown.size} of $all", Modifier.padding(start = 8.dp).testTag("count"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                    // columns that are ticked and have no room at this width: said, and named on a press and in the columns' own list
                    if (!narrow && store.hiddenCols.isNotEmpty()) { val h = store.hiddenCols
                        Text(if (h.size == 1) "1 column not shown" else "${h.size} columns not shown", Modifier.padding(start = 10.dp).testTag("hidden-columns").clickable { store.chips.say("No room at this width for: ${h.joinToString(", ") { it.label }}. Widen the window, close the work beside the list, or drag a column narrower.") }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false) }
                    if (!narrow) { Spacer(Modifier.width(8.dp)); ColumnPick(store, place) }
                }
                if (narrow && (inside || saves)) FlowRow(Modifier.padding(horizontal = 8.dp)) { extras() }
            }
            // a folder's own folders, where the tree is not beside the list: at the top of its page
            val inner = if (narrow && from != null && from.find == null) store.arrangement.inside(from.id) else emptyList()
            when {
                place == Place.Doubles -> QuietSelects(true) { Column(Modifier.fillMaxSize()) { DoublesList(store, open) } }
                narrow && inner.isNotEmpty() && query.isBlank() && store.tags.isEmpty() -> Rows(store, shown, selection, openId, open, ask, drag, null, sort.value, inner, { sort.set(it) })
                shown.isEmpty() && place != Place.All && query.isNotBlank() -> Column(Modifier.padding(16.dp)) {
                    // looked for in one folder and not found: the way to the whole library is offered at once, with how many it has
                    val wide = remember(store.rows, query, store.tags) { store.shown(query, sort.value.key, sort.value.ascending, Place.All).size }
                    Quiet("Nothing in “${store.name(place)}” has all of that.")
                    if (wide > 0) TextButton({ store.place = Place.All }, Modifier.testTag("look-all")) { EuLabel(if (wide == 1) "Look in all works: 1 has it" else "Look in all works: $wide have it") }
                    else Quiet("Nothing in the whole library has it either.", Modifier.padding(top = 6.dp))
                }
                shown.isEmpty() -> Quiet(if (query.isNotBlank() || store.tags.isNotEmpty()) "Nothing here has all of that." else if (from?.find != null) "Nothing in your library fits this search yet." else if (from != null) (if (store.side.phone) "Nothing in this folder yet. Select works anywhere, then Folders." else "Nothing in this folder yet. Drag works onto it, or select them and press Folders.") else "Nothing here.", Modifier.padding(16.dp))
                narrow -> Rows(store, shown, selection, openId, open, ask, drag, null, sort.value, emptyList(), { sort.set(it) })
                else -> WorksTable(store, shown, selection, openId, open, ask, columns, sort.value, { sort.set(it) }, keys, listKeys)
            }
        }
    }
}

/** No longer in Zotero: what that means, said on the page, and the two things that can be done about it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GoneHead(store: Store, selection: EuSelection<String>, shown: List<Row>, ask: (Ask) -> Unit) {
    val picked = selection.keys.filter { it in store.gone }.toSet(); val ids = picked.ifEmpty { shown.map { it.id }.toSet() }
    val n = if (picked.isEmpty()) (if (ids.size == 1) "it" else "all ${ids.size}") else if (ids.size == 1) "the one selected" else "the ${ids.size} selected"
    Column(Modifier.padding(horizontal = 16.dp).padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SelectionContainer { Text(if (store.gone.isEmpty()) "Every work of Zotero's that is here is still in Zotero." else "These were in your Zotero library and are not any more: deleted there, or in its trash. Nothing is removed here by itself: each is still in All works and in its folders, exactly as it was, until you say what happens to it.", style = MaterialTheme.typography.bodyMedium) }
        if (ids.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton({ ask(Ask.RemoveGone(ids)) }, enabled = store.busy == null) { EuLabel("Remove $n here too…") }
            FilledTonalButton({ store.keepMine(ids); selection.clear() }, enabled = store.busy == null) { EuLabel("Keep $n as mine") }
        }
        if (ids.isNotEmpty()) Quiet("Removed, a work goes to the bin here, where it can be put back. Kept as yours, it stays as it is and is no longer listed here; should Zotero have it again, it follows Zotero again.")
    }
}

@Composable
private fun ColumnPick(store: Store, place: Place) = Box {
    var on by remember { mutableStateOf(false) }; var then by remember { mutableStateOf(false) }; val now = remember(place, store.columnsTurn) { store.columns(place) }
    val apart = remember(place, store.columnsTurn) { store.apart(place) }
    EuIconAction(Icons.Outlined.ViewColumn, "Columns and order", { on = true }, Modifier.size(32.dp), tooltip = tip(store))
    EuMenu(on, { on = false; then = false }) {
        for (x in Col.entries) EuMenuItem(text = { EuLabel(if (x in now && x in store.hiddenCols) x.label + ": no room at this width" else x.label) }, enabled = x != Col.TITLE, trailingIcon = if (x in now) { { Icon(EuIcons.Done, "shown") } } else null,
            onClick = { store.takeColumns(place, if (x in now) now - x else (now - Col.FILE) + x + now.filter { it == Col.FILE }) })
        HorizontalDivider()
        // works that stand level in the order: what they go by next
        val t = store.thenBy
        EuMenuItem(text = { EuLabel("Then by: " + (t?.let { (k, up) -> SORTS.first { it.key == k }.label + if (up) " ↑" else " ↓" } ?: "nothing")) }, onClick = { then = !then })
        if (then) { EuMenuItem(text = { EuLabel("   nothing") }, onClick = { store.takeThenBy(null); then = false })
            for (k in SORTS) if (k.key != SortBy.FILE) EuMenuItem(text = { EuLabel("   " + k.label) }, onClick = { store.takeThenBy(k.key, if (t?.first == k.key) !t.second else k.startsAscending) }, trailingIcon = if (t?.first == k.key) { { Icon(EuIcons.Done, "chosen") } } else null) }
        if (place != Place.Recent) { HorizontalDivider()
            EuMenuItem(text = { EuLabel("Own columns and order for “${store.name(place)}”") }, trailingIcon = if (apart) { { Icon(EuIcons.Done, "on") } } else null, onClick = { store.setApart(place, !apart) }) }
        Quiet(if (apart) "This one has its own. Drag a heading to move its column." else "The same everywhere. Drag a heading to move its column.", Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
    }
}

internal fun names(w: Work): String = w.authors.map { it.family }.let { if (it.size > 3) it.take(2).joinToString(", ") + " and ${it.size - 2} more" else it.joinToString(", ") }

private fun RowScope.cell(c: Col): Modifier = when (c) { Col.AUTHOR -> Modifier.weight(1.15f); Col.YEAR -> Modifier.width(52.dp); Col.TITLE -> Modifier.weight(2.4f); Col.WHERE -> Modifier.weight(1.2f); Col.TYPE -> Modifier.width(116.dp); Col.ADDED -> Modifier.width(84.dp); Col.TAGS -> Modifier.weight(0.9f); Col.FILE -> Modifier.width(24.dp); Col.MODIFIED -> Modifier.width(84.dp); Col.NOTES -> Modifier.width(44.dp); Col.PUBLISHER, Col.DOI -> Modifier.weight(0.9f) }

/** The works themselves: rows of columns under their headings with a mouse ([columns]), two lines each without. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Rows(store: Store, shown: List<Row>, selection: EuSelection<String>, openId: String?, open: (Page) -> Unit, ask: (Ask) -> Unit, drag: Dragging, columns: List<Col>?, sort: EuSort<SortBy>, /** Folders inside the one shown, at the top of its page. */ inner: List<Folder>, onSort: (EuSort<SortBy>) -> Unit) {
    // (where the list stood is the library's to keep: back from a work, it is where it was)
    val state = store.listState("rows." + store.place.slot); val c = MaterialTheme.colorScheme
    var anchor by remember { mutableStateOf(0) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(sort) { if (first) first = false else state.scrollToItem(0) }
    Column(Modifier.fillMaxSize()) {
        if (columns != null) {
            LayoutRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (x in columns) if (x == Col.TAGS || x == Col.FILE) EuLabel(if (x == Col.FILE) "" else "Tags", cell(x).padding(vertical = 6.dp), color = c.onSurfaceVariant, style = MaterialTheme.typography.labelMedium) else EuSortHead(SORTS.first { it.key == x.sort }, sort, onSort, cell(x))
            }
            HorizontalDivider()
        }
        Box(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), state) {
                items(inner, key = { "f/" + it.id }) { f ->
                    LayoutRow(Modifier.fillMaxWidth().clickable { store.place = Place.In(f.id) }.heightIn(min = 48.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (f.find != null) Icons.Outlined.ManageSearch else Icons.Outlined.Folder, null, Modifier.size(20.dp), tint = c.onSurfaceVariant); Spacer(Modifier.width(12.dp))
                        EuLabel(f.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium); store.counts[f.id]?.let { if (it > 0) Quiet("$it") }
                        Icon(Icons.Outlined.ChevronRight, null, Modifier.padding(start = 8.dp).size(18.dp), tint = c.onSurfaceVariant)
                    }
                    HorizontalDivider(color = c.outlineVariant.copy(alpha = 0.4f))
                }
                if (inner.isNotEmpty() && shown.isEmpty()) item("none") { Quiet("No works in this folder itself.", Modifier.padding(16.dp)) }
                itemsIndexed(shown, key = { _, r -> r.id }) { i, r ->
                    var ctrl by remember { mutableStateOf(false) }; var shift by remember { mutableStateOf(false) }; var menu by remember { mutableStateOf(false) }; var corner by remember { mutableStateOf(Offset.Zero) }
                    val on = r.id in selection; val rows by rememberUpdatedState(shown)
                    // what is meant by an act on this row: everything selected when it is one of them, else this one
                    val meant = { if (r.id in selection) selection.keys else setOf(r.id) }
                    Box {
                        Column(
                            Modifier.fillMaxWidth().background(if (on) pickedGround() else if (r.id == openId || (openId == null && r.id == store.lastOpened)) c.surfaceContainerHigh else c.background)
                                .onGloballyPositioned { corner = it.positionInRoot() }
                                .pointerInput(Unit) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(PointerEventPass.Initial)
                                    if (e.type == PointerEventType.Press) { ctrl = e.keyboardModifiers.isCtrlPressed; shift = e.keyboardModifiers.isShiftPressed; if (e.buttons.isSecondaryPressed) { e.changes.forEach { it.consume() }; menu = true } }
                                    if (drag.on) drag.shift = e.keyboardModifiers.isShiftPressed } } }
                                .then(if (store.side.phone) Modifier else Modifier.pointerInput(r.id) { detectDragGestures(onDragStart = { drag.works = meant(); drag.at = corner + it }, onDragEnd = { drag.drop(store) { selection.clear() } }, onDragCancel = { drag.works = emptySet() }) { ch, _ -> ch.consume(); drag.at = corner + ch.position } })
                                .combinedClickable(onLongClick = { selection.toggle(r.id); anchor = i }) {
                                    when {
                                        shift && !store.side.phone -> selection.selectAll(selection.keys + rows.subList(minOf(anchor, i).coerceIn(0, rows.size), (maxOf(anchor, i) + 1).coerceAtMost(rows.size)).map { it.id })
                                        selection.active || ctrl -> { selection.toggle(r.id); anchor = i }
                                        else -> { anchor = i; open(Page.Work(r.id)) }
                                    }
                                }.padding(horizontal = 16.dp, vertical = if (columns != null) 6.dp else 8.dp),
                        ) {
                            val w = r.work
                            if (columns == null) {
                                Text(w.title.ifEmpty { "(no title)" }, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium.byContent(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                LayoutRow(verticalAlignment = Alignment.CenterVertically) { Dots(store, r); Quiet(listOf(names(w), w.year?.toString() ?: "no date", w.container).filter { it.isNotEmpty() }.dotted(), Modifier.weight(1f, fill = false)); if (r.about.files.isNotEmpty()) { Spacer(Modifier.width(6.dp)); FileMark(store, r) } }
                            } else LayoutRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                for (x in columns) Box(cell(x)) { when (x) {
                                    Col.AUTHOR -> Cell(names(w)); Col.YEAR -> Cell(w.year?.toString() ?: ""); Col.WHERE -> Cell(w.container.ifEmpty { w.publisher }, quiet = true)
                                    Col.TITLE -> LayoutRow(verticalAlignment = Alignment.CenterVertically) { Dots(store, r); Cell(w.title.ifEmpty { "(no title)" }) }
                                    Col.TYPE -> Cell(com.eumeter.eureferences.Fields.kind(r.type).label, quiet = true); Col.ADDED -> Cell(r.item.added.take(10).replace('-', '/'), quiet = true); Col.TAGS -> Cell(r.about.tags.joinToString(", ") { it.name }, quiet = true); Col.FILE -> FileMark(store, r)
                                    else -> Cell(cellText(r, x), quiet = true)
                                } }
                            }
                        }
                        EuMenu(menu, { menu = false }) {
                            @Composable fun m(words: String, act: () -> Unit) = EuMenuItem(text = { EuLabel(words) }, onClick = { menu = false; act() })
                            val ids = meant(); val works = shown.filter { it.id in ids }.map { it.work }; val here = (store.place as? Place.In)?.folder?.takeIf { store.arrangement.folder(it)?.find == null }
                            m("Copy the citation") { store.copyCitation(works) }; if (ids.size <= 40) m("Cite with pages or other words…") { open(Page.Cite(shown.filter { it.id in ids }.map { it.id })) }; m(if (ids.size == 1) "Copy the entry" else "Copy as a list") { store.copyList(works) }
                            m("Folders…") { ask(Ask.Folders(ids)) }
                            if (here != null) { m("Move to…") { ask(Ask.MoveTo(ids, here)) }; m("Take out of this folder") { store.unfile(ids, here) } }
                            m("Tags…") { ask(Ask.Tags(ids)) }
                            if (ids.size == 1) { m("Add a note…") { store.noting = Store.Noting(r.id, Note("", "")) }; m("Edit") { open(Page.Edit(r.id)) }; m("Select this, to pick more") { selection.toggle(r.id) } }
                            if (store.side.records.isNotEmpty() && ids.size <= 40) m("Check online…") { open(Page.Online(shown.filter { it.id in ids }.map { it.id })) }
                            m("Export…") { ask(Ask.Export(ids, null)) }
                            HorizontalDivider(); EuMenuItem(text = { EuLabel("Delete…", color = c.error) }, onClick = { menu = false; ask(Ask.Delete(ids)) })
                        }
                    }
                    HorizontalDivider(color = c.outlineVariant.copy(alpha = 0.4f))
                }
            }
            SideBar(state)
        }
    }
}

@Composable
private fun Cell(text: String, quiet: Boolean = false) = Text(text, style = MaterialTheme.typography.bodyMedium, color = if (quiet) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)

/** A work's coloured tags as dots before its title. */
@Composable
private fun Dots(store: Store, r: Row) { for (t in r.about.tags) colour(store.arrangement.colours[t.name])?.let { Box(Modifier.size(8.dp).background(it, CircleShape)); Spacer(Modifier.width(4.dp)) } }

/** Nothing in the library, and works in the bin: where they are and how they come back, before anything about a first day. */
@Composable
private fun AllBinned(store: Store, open: (Page) -> Unit) = Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
    val n = store.bin.size
    Text("No works in the library now", style = MaterialTheme.typography.titleMedium)
    Quiet(if (n == 1) "The 1 work you deleted is in the bin, with its folders, tags and notes, until you empty it." else "The $n works you deleted are in the bin, with their folders, tags and notes, until you empty it.", Modifier.widthIn(max = 640.dp), centred = true)
    FilledTonalButton({ store.place = Place.Bin }) { EuLabel("Open the bin") }
    TextButton({ store.restore(store.bin.map { it.item.id }.toSet()) }, enabled = store.busy == null) { EuLabel(if (n == 1) "Put it back" else "Put all $n back") }
    TextButton({ open(Page.BringIn) }) { EuLabel("Bring in a library") }
    TextButton({ open(Page.Edit(null)) }) { EuLabel("Add a work by hand") }
}

@Composable
private fun Empty(store: Store, open: (Page) -> Unit) {
    LaunchedEffect(Unit) { store.askCarry() }
    val can = store.carryCan == ""; val phone = store.side.phone
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Your references, in one place", style = MaterialTheme.typography.titleMedium)
        when {
            // switched on and nothing here yet: said as it is, never as done
            store.carrying -> {
                Text("Waiting for eusync to bring your library", style = MaterialTheme.typography.bodyLarge)
                Quiet("Nothing has come yet. eureferences has no internet of its own: eusync brings the library at its next round. If nothing comes, open eusync${if (phone) " on this phone" else ""} and run a sync there, and see that “The same library on your devices” is on in eureferences on the device that has the library (Settings, Your library).", Modifier.widthIn(max = 640.dp), centred = true)
                if (store.carrySaid.isNotEmpty()) SelectionContainer { Quiet(store.carrySaid, Modifier.widthIn(max = 640.dp), centred = true) }
                TextButton({ store.carry(false) }) { EuLabel("Stop waiting") }
            }
            // a phone with eusync on it: the library is the computer's, seen here; a file is the other way, and named for what it is
            phone && can -> {
                Text("Your library is on your computer: see it here through eusync", style = MaterialTheme.typography.bodyLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                Quiet("One library on both: its folders, tags and notes are here as they are there, and what you change on either is on the other. The PDFs stay on the computer; each work says that it has one, and you can ask for one at a time. Turn “The same library on your devices” on in eureferences on the computer too (Settings, Your library).", Modifier.widthIn(max = 640.dp), centred = true)
                FilledTonalButton({ store.carry(true) }) { EuLabel("See my library here") }
                TextButton({ open(Page.BringIn) }) { EuLabel("Bring in a file instead: a copy made once") }
            }
            // a computer where Zotero keeps a library: found, shown, and read on one press (Jim, 2026-12-23: the guide was "not relevant" by then)
            !phone && store.zoteroPlace?.there == true -> {
                val z = store.zoteroPlace!!
                Text("Your Zotero library is on this computer", style = MaterialTheme.typography.bodyLarge)
                SelectionContainer { Quiet("In ${z.dir.path}, found as ${z.how}. eureferences reads it and changes nothing in it: your collections come as folders, nested as they are, with tags, notes and each work's PDFs, which stay where Zotero keeps them. Zotero can be open or closed.", Modifier.widthIn(max = 640.dp), centred = true) }
                store.zoteroProblem?.let { SelectionContainer { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, textAlign = androidx.compose.ui.text.style.TextAlign.Center) } }
                FilledTonalButton({ open(Page.BringIn); store.readZotero() }, enabled = !store.zoteroReading) { EuLabel("Read my Zotero library") }
                TextButton({ open(Page.BringIn) }) { EuLabel("Another folder, a file, or a pasted list") }
                TextButton({ store.carry(true) }) { EuLabel("My library is on another device: see it here through eusync") }
            }
            else -> {
                Quiet(if (phone) "Bring in a file from eureferences on your computer or from Zotero, with its folders, or paste a reference. A file is a copy made once: it does not follow what you change on the computer later. With eusync on this phone, the library on your computer is seen here instead, one library on both." else "Bring in your Zotero library with its collections, tags, notes and files, or a file from another program. Zotero itself is never changed.", Modifier.widthIn(max = 640.dp), centred = true)
                if (phone && !store.carryCan.isNullOrEmpty()) SelectionContainer { Quiet(store.carryCan!!, Modifier.widthIn(max = 640.dp), centred = true) }
                FilledTonalButton({ open(Page.BringIn) }) { EuLabel("Bring in your library") }
                if (!phone) TextButton({ store.carry(true) }) { EuLabel("My library is on another device: see it here through eusync") }
            }
        }
        TextButton({ open(Page.Edit(null)) }) { EuLabel("Add a work by hand") }
    }
}

// ── the bin, and works that are here twice ───────────────────────────────

/** Notes that stand alone: thoughts, plans, reading lists, of no work. */
@Composable
private fun NotesList(store: Store, query: String, onQuery: (String) -> Unit) {
    val a = store.arrangement; val c = MaterialTheme.colorScheme; val state = store.listState("notes")
    var giving by remember { mutableStateOf<String?>(null) }
    val shown = remember(a.loose, query) { store.notes(query) }
    LayoutRow(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Quiet(if (a.loose.isEmpty()) "A note here belongs to no work: a thought, a plan, a list of what to read." else if (shown.size == a.loose.size) (if (shown.size == 1) "1 note" else "${shown.size} notes") else "${shown.size} of ${a.loose.size}", Modifier.weight(1f))
        TextButton({ store.noting = Store.Noting("", Note("", "")) }, enabled = store.busy == null) { EuLabel("Add a note") }
    }
    if (a.loose.isNotEmpty()) SearchField(query, onQuery, "Any word of a note", Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp))
    if (a.loose.isNotEmpty() && shown.isEmpty()) Quiet("No note here has all of that.", Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(shown, key = { it.note.id }) { l -> val n = l.note
                Column(Modifier.fillMaxWidth().background(c.surfaceVariant, EuShapes.Card).padding(start = 12.dp, top = 8.dp, bottom = 4.dp, end = 4.dp)) {
                    SelectionContainer { Text(n.text, Modifier.padding(end = 8.dp), style = MaterialTheme.typography.bodyMedium) }
                    val where = listOf(if (n.from.startsWith("zotero/") || n.from.startsWith("rdf/")) "From Zotero" else "", n.changed.take(10).replace('-', '/'), l.folders.mapNotNull { f -> a.path(f).takeIf { it.isNotEmpty() }?.joinToString(" / ") }.joinToString(", "), l.tags.joinToString(", ")).filter { it.isNotEmpty() }.dotted()
                    if (where.isNotEmpty()) SelectionContainer { Quiet(where, Modifier.padding(top = 4.dp, end = 8.dp)) }
                    LayoutRow(verticalAlignment = Alignment.CenterVertically) {
                        Spacer(Modifier.weight(1f))
                        if (store.rows.isNotEmpty()) TextButton({ giving = n.id }) { EuLabel("Put with a work…") }
                        TextButton({ store.copy(n.text, "Note") }) { EuLabel("Copy") }; TextButton({ store.noting = Store.Noting("", n) }) { EuLabel("Change") }
                    }
                }
            }
        }
        SideBar(state)
    }
    giving?.let { g -> WorkPick(store, "A note of which work?", emptySet(), { giving = null }) { store.attachNote(g, it); giving = null } }
}

@Composable
private fun BinList(store: Store) {
    var emptying by remember { mutableStateOf(false) }; val state = store.listState("bin"); var q by remember { mutableStateOf("") }
    val shown = remember(store.bin, q) { val w = Finding.words(q); if (w.isEmpty()) store.bin else store.bin.filter { b -> Finding.has(b.item.work.title + " " + names(b.item.work) + " " + (b.item.work.year?.toString() ?: ""), w) } }
    LayoutRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Quiet(if (store.bin.isEmpty()) "The bin is empty. What you delete waits here until you empty it." else "Works you deleted, with their folders, tags and notes.", Modifier.weight(1f))
        // (all of them back on one press, or those that were looked for: never one row at a time for a hundred)
        if (store.bin.isNotEmpty() && shown.isNotEmpty()) TextButton({ store.restore(shown.map { it.item.id }.toSet()); q = "" }, enabled = store.busy == null) { EuLabel(if (shown.size == store.bin.size) (if (shown.size == 1) "Put it back" else "Put all ${shown.size} back") else "Put these ${shown.size} back") }
        if (store.bin.isNotEmpty()) TextButton({ emptying = true }, enabled = store.busy == null) { EuLabel("Empty the bin…", color = MaterialTheme.colorScheme.error) }
    }
    if (store.bin.size > 6 || q.isNotEmpty()) FindField(q, { q = it }, "Find in the bin: a title, a name, a year", Modifier.padding(horizontal = 16.dp).padding(bottom = 6.dp).testTag("binfind"))
    if (store.bin.isNotEmpty() && shown.isEmpty()) Quiet("Nothing in the bin has all of that.", Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state) {
            items(shown, key = { it.item.id }) { b ->
                LayoutRow(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { SelectionContainer { Text(b.item.work.title.ifEmpty { "(no title)" }, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                        Quiet(listOf(names(b.item.work), b.item.work.year?.toString() ?: "", if (b.item.id in store.arrangement.same) "merged into another" else "", if (b.at.length >= 10) "deleted ${b.at.take(10).replace('-', '/')}" else "").filter { it.isNotEmpty() }.dotted()) }
                    TextButton({ store.restore(setOf(b.item.id)) }, enabled = store.busy == null) { EuLabel("Put back") }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            }
        }
        SideBar(state)
    }
    if (emptying) EuConfirm("Empty the bin?", "Delete for good", { emptying = false; store.emptyBin() }, { emptying = false }, text = "${store.bin.size} ${if (store.bin.size == 1) "work goes" else "works go"} for good, with their notes. Your Zotero and the files they point to are not touched.", destructive = true)
}

@Composable
private fun DoublesList(store: Store, open: (Page) -> Unit) {
    val groups = store.doubles; val sure = groups.count { it.sure }; val state = store.listState("doubles"); var all by remember { mutableStateOf(false) }
    LayoutRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (groups.isEmpty() && store.corrections.isNotEmpty()) Spacer(Modifier.weight(1f)) else Quiet(if (groups.isEmpty()) "No work is here twice, as far as DOI, ISBN, title, name and year can tell." else "Merging keeps the one you choose and gives it what only the others know: fields, folders, tags, notes. The others go to the bin. A Word document that cites one of the others reads as the one you keep the next time its citations are written, and says so.", Modifier.weight(1f))
        if (sure > 1) TextButton({ all = true }, enabled = store.busy == null) { EuLabel("Merge all $sure…") }
    }
    // (the questions come back, by Undo of "Put right" or from another device: they stand first, with their buttons, and the list is brought to
    // them. It had stayed where the pairs were, the buttons scrolled out above; the eighth walk, 8)
    val asked = store.corrections.isNotEmpty(); var had by remember { mutableStateOf(asked) }
    androidx.compose.runtime.LaunchedEffect(asked) { if (asked && !had) state.scrollToItem(0); had = asked }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state) {
            // (what a file raised stands here until it is answered, whichever page it was first asked on)
            if (store.corrections.isNotEmpty()) item("asked") { Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { Corrections(store, few = if (groups.isEmpty()) 40 else 5); if (groups.isNotEmpty()) HorizontalDivider() } }
            itemsIndexed(groups, key = { _, g -> (if (g.sure) "sure " else "maybe ") + g.rows.joinToString(" ") { it.id } }) { i, g ->
                if (!g.sure && (i == 0 || groups[i - 1].sure)) Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp)) {
                    Text("May be the same work", style = MaterialTheme.typography.titleSmall)
                    Quiet("They are alike, and something is missing or differs: a letter in the title, the year, a volume only one of them names. Only you can say.")
                }
                // what the works of a group say otherwise than one another: said on each, by the field's name
                val differ = remember(g) { if (g.sure) emptyList() else { val keys = g.rows.flatMap { it.item.csl.keys }.distinct().filter { it != "id" && it != "custom" && it != "citation-key" && it != "abstract" }; keys.filter { k -> g.rows.map { r -> r.item.csl[k]?.let(com.eumeter.eureferences.Same::line).orEmpty() }.distinct().size > 1 }.take(8) } }
                Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, EuShapes.Card).padding(vertical = 6.dp)) {
                    for (r in g.rows) LayoutRow(Modifier.fillMaxWidth().clickable { open(Page.Work(r.id)) }.padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { SelectionContainer { Text(r.work.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                            // (what tells them apart is what is looked for here: the volume, the issue, the pages, the edition)
                            Quiet(listOf(names(r.work), r.work.year?.toString() ?: "no date", r.work.container, if (r.work.volume.isEmpty()) "" else "vol. ${r.work.volume}", if (r.work.issue.isEmpty()) "" else "no. ${r.work.issue}", if (r.work.pages.isEmpty()) "" else "pp. ${r.work.pages}", if (r.work.edition.isEmpty()) "" else "ed. ${r.work.edition}", "${r.item.csl.size - 2} fields", r.item.added.take(10).replace('-', '/')).filter { it.isNotEmpty() }.dotted())
                            if (differ.isNotEmpty()) SelectionContainer { Text("Differs: " + differ.joinToString("; ") { k -> com.eumeter.eureferences.Fields.label(r.type, k) + " " + (r.item.csl[k]?.let { v -> "“${com.eumeter.eureferences.Fields.show(k, v).replace('\n', ' ').take(80)}”" } ?: "not said") }, Modifier.testTag("differs"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface) } }
                        TextButton({ store.merge(r.id, g.rows.map { it.id }.toSet() - r.id) }, enabled = store.busy == null) { EuLabel("Keep this one") }
                    }
                    if (!g.sure) LayoutRow(Modifier.fillMaxWidth().padding(end = 6.dp)) { Spacer(Modifier.weight(1f)); TextButton({ store.different(g.rows.map { it.id }) }, enabled = store.busy == null) { EuLabel(if (g.rows.size == 2) "These are two works" else "These are ${g.rows.size} works") } }
                }
            }
        }
        SideBar(state)
    }
    if (all) EuConfirm("Merge all $sure groups?", "Merge", { all = false; store.mergeAll() }, { all = false }, text = "These are certainly the same work. In each group, the work with the most in it is kept and takes over what only the others know. The others go to the bin, and Undo takes all of it back.")
}

