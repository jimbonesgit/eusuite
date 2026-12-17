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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ShortText
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CropSquare
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DoorFront
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.MeetingRoom
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.MoveToInbox
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Numbers
import androidx.compose.material.icons.outlined.Poll
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.eumeter.common.EuApps
import com.eumeter.common.EuLink
import com.eumeter.look.EuDeleteIcon
import com.eumeter.look.EuLabel
import com.eumeter.ui.files.core.EumeterAsks
import com.eumeter.ui.files.core.RecordAsk
import com.eumeter.ui.files.core.RecordMap
import com.eumeter.ui.files.core.RecordNav
import com.eumeter.ui.files.core.RecordNav.Act
import com.eumeter.ui.files.core.RecordNav.Row
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * EUMETER'S RECORD, NAVIGATED (Jim, 2026-11-20: "we want to navigate whole
 * record, anything in it … long press on things to edit/move/delete …
 * clean up my record in this navigator"). Not the folder's files: the
 * record as eumeter models it ([RecordNav], [RecordMap]) — shown the way
 * home is: what home holds (things, each cabinet, each room) in home's
 * order, many cabinets or rooms folded into an inline section that opens in
 * place; entering one shows its contents the same way; and a Tidy up for
 * what was forgotten. The raw files stay
 * one quiet step away (⋮ › Files).
 *
 * eufiles changes nothing here itself. Every act is ASKED of eumeter
 * ([FilesHost.askEumeter] with a [RecordAsk]); eumeter comes forward,
 * confirms in its own words, and does it with its own operations.
 *
 * A tap opens a place, or a thing in eumeter. A long press selects (then
 * taps add to the selection); every row's ⋮ (and a right-click) has its
 * actions; the bar acts on a selection — one eumeter confirmation for all.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun RecordScreen(lib: FilesHost, prefs: UiPrefs, place: String, onGo: (String) -> Unit,
                          /** A crumb: up to that place (back to it when it is in the history). */
                          onUp: (String?) -> Unit, onFiles: (() -> Unit)?,
                          active: Boolean = true,
                          /** The bar's arrow: Back, the history. */
                          onBack: () -> Unit = {},
                          /** The first crumb: eufiles' top. */
                          onHome: () -> Unit = {},
                          /** Where this place was scrolled to when it was left (list index, offset). */
                          memory: IntArray = IntArray(4)) {
    val access = lib.recordAccess
    var tick by remember { mutableIntStateOf(0) }
    // a record that can't be read says so (with nothing read before, it used to be a progress bar that never ended)
    var unreadable by remember { mutableStateOf<String?>(null) }
    val model by produceState(RecordMap.last, access, lib.browseVersion, tick) {
        value = withContext(Dispatchers.IO) { access?.let { a -> runCatching { RecordMap.load(a) }
            .onSuccess { unreadable = null }.onFailure { unreadable = it.message ?: "it couldn't be read" }.getOrNull() } } ?: value
    }
    // what eumeter takes from eufiles (an older eumeter is never asked what it doesn't list)
    val offers by produceState(emptySet<String>(), tick) {
        value = withContext(Dispatchers.IO) { runCatching { lib.eumeterOffers() }.getOrDefault(emptySet()) }
    }
    // the record changes while this is open (eumeter did what was asked): look again
    LaunchedEffect(access) {
        while (true) { delay(2500); if (access != null) withContext(Dispatchers.IO) { runCatching { RecordMap.load(access) } }.getOrNull()?.let { if (it !== model) tick++ } }
    }
    var selected by remember(place) { mutableStateOf(setOf<String>()) }
    // the inline sections open here (many cabinets, rooms or drawers fold into one, opened in place)
    var openGroups by remember(place) { mutableStateOf(setOf<String>()) }
    var searching by remember(place) { mutableStateOf(false) }
    var query by remember(place) { mutableStateOf("") }
    var more by remember { mutableStateOf(false) }
    var selMenu by remember { mutableStateOf(false) }
    var rowMenu by remember { mutableStateOf<String?>(null) }
    var asking by remember { mutableStateOf<Pair<Act, List<Row>>?>(null) }
    val scope = rememberCoroutineScope()
    // RETURNING to a place finds it where it was left (the pane remembers, as for folders)
    val listState = rememberLazyListState(memory[0], memory[1])
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { memory[0] = listState.firstVisibleItemIndex; memory[1] = listState.firstVisibleItemScrollOffset } }

    ScreenBack(backStep(selecting = selected.isNotEmpty(), searching = searching), active) {
        if (selected.isNotEmpty()) selected = emptySet() else { searching = false; query = "" }
    }

    val m = model
    val q = query.trim()
    val rows: List<Row> = when {
        m == null -> emptyList()
        searching && q.length >= 2 -> searchAll(m, q)
        else -> RecordNav.rows(m, place)
    }
    val shown = RecordNav.visible(rows, openGroups)
    // the navigator's view: remembered for the whole navigator, else eufiles' usual view
    val gridOn = prefs.recordGrid ?: prefs.grid
    val chosen = rows.filter { it.key in selected }

    fun open(r: Row) {
        when {
            r.kind == RecordNav.RowKind.GROUP -> openGroups = if (r.key in openGroups) openGroups - r.key else openGroups + r.key
            r.opens != null -> onGo(r.opens)
            r.kind == RecordNav.RowKind.THING && r.item != null -> openInEumeter(lib, r)
            r.kind == RecordNav.RowKind.REMOVED -> lib.lastNote = "Restore it in eumeter: the gear › Removed tiles"
        }
    }
    fun toggle(r: Row) { if (r.item == null) return; selected = if (r.key in selected) selected - r.key else selected + r.key }
    fun acts(rs: List<Row>): List<Act> = if (m == null || rs.isEmpty() || rs.any { it.item == null }) emptyList() else RecordNav.acts(m, rs.map { it.item!! })

    /** Ask eumeter: it confirms there. Falls back to the older single delete asks for an eumeter that only knows those. */
    fun send(op: String, rs: List<Row>, to: String? = null) {
        val req = RecordAsk.Request(op, rs.mapNotNull { it.item }, to)
        selected = emptySet()
        scope.launch {
            val legacy = rs.singleOrNull()?.item?.takeIf { op == RecordAsk.DELETE && op !in offers }?.let { legacyDelete(m, it) }
            val why = withContext(Dispatchers.IO) {
                runCatching {
                    when {
                        op in offers -> lib.askEumeter(op, RecordAsk.args(req))
                        legacy != null && legacy.first in offers -> lib.askEumeter(legacy.first, legacy.second)
                        else -> "This eumeter can't be asked that yet — update eumeter, or do it there."
                    }
                }.getOrElse { it.message ?: "eumeter didn't answer." }
            }
            sayAsked(lib, why, rs.mapNotNull { it.item?.uid }) { tick++ }
        }
    }

    /** A row's or tile's own input: a tap opens (or, while selecting, selects), a hold selects, a right-click is its menu. */
    @Composable
    fun Modifier.rowInput(r: Row): Modifier = this
        .pointerInput(r.key) {
            // a right-click: the row's own menu
            awaitPointerEventScope { while (true) { val e = awaitPointerEvent(PointerEventPass.Initial)
                if (e.type == PointerEventType.Press && e.buttons.isSecondaryPressed) { e.changes.forEach { it.consume() }; rowMenu = r.key } } }
        }
        .combinedClickable(onClick = { if (selected.isNotEmpty()) toggle(r) else open(r) }, onLongClick = { toggle(r) })

    /** What can be done with [r]: the ⋮'s menu, and a right-click's (list row or tile). */
    @Composable
    fun RowMenu(r: Row) {
        val sel = r.key in selected
        DropdownMenu(expanded = rowMenu == r.key, onDismissRequest = { rowMenu = null }) {
            if (r.opens != null) com.eumeter.look.EuMenuItem(text = { Text("Open") }, onClick = { rowMenu = null; onGo(r.opens) })
            com.eumeter.look.EuMenuItem(text = { Text(if (sel) "Unselect" else "Select") }, onClick = { rowMenu = null; toggle(r) })
            HorizontalDivider()
            ActEntries(acts(listOf(r)), close = { rowMenu = null }) { act -> doAct(act, listOf(r), lib, { asking = it }, ::send) }
        }
    }

    /**
     * A row as a tile (the grid view): its picture over its name and first fact, on a tile's own
     * rounded ground as in eufiles' folder grid; a folded section's header is a full-width tile that
     * opens and closes it in place.
     */
    @Composable
    fun RecordTile(r: Row, sel: Boolean, all: List<Row>) {
        if (r.kind == RecordNav.RowKind.STATUS) { StatusLine(r, Modifier.fillMaxSize().padding(horizontal = 4.dp)); return }
        if (r.kind == RecordNav.RowKind.SECTION) {
            com.eumeter.look.EuFoldHeader(r.title, r.facts.firstOrNull()?.toIntOrNull() ?: 0, isOpen = true, folding = false,
                modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp)) {}
            return
        }
        if (r.kind == RecordNav.RowKind.GROUP) {
            com.eumeter.look.EuFoldHeader(r.title, all.count { it.group == r.key }, r.key in openGroups,
                modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp)) {
                openGroups = if (r.key in openGroups) openGroups - r.key else openGroups + r.key
            }
            return
        }
        val inside = remember(r, m) { if (m == null) emptyList() else RecordNav.inside(m, r) }
        Box(Modifier.fillMaxSize().clip(MaterialTheme.shapes.medium)
            .background(if (sel) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
            .rowInput(r).padding(10.dp)) {
            Column(Modifier.fillMaxSize()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RecordIcon(r, 36.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(r.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                        color = if (r.archived) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified)
                }
                Spacer(Modifier.height(6.dp))
                // a cabinet's or room's first things, by name: one look instead of a step inside
                inside.forEach { n ->
                    Text("· $n", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurface)
                }
                Spacer(Modifier.weight(1f))
                lineOf(r).takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
            if (r.item != null) Box(Modifier.align(Alignment.TopEnd)) { RowMenu(r) }
        }
    }

    Column(Modifier.fillMaxSize()) {
        // ── the bar ──
        if (selected.isNotEmpty()) {
            // the family's selection bar (eu-look EuSelectionBar)
            com.eumeter.look.EuSelectionBar(selected.size, onClose = { selected = emptySet() }) {
                IconButton(onClick = { selected = shown.filter { it.item != null }.map { it.key }.toSet() }) { Icon(Icons.Outlined.SelectAll, "Select all") }
                val a = acts(chosen)
                if (Act.DELETE in a) IconButton(onClick = { asking = Act.DELETE to chosen }) { EuDeleteIcon("Delete in eumeter") }
                Box {
                    IconButton(onClick = { selMenu = true }) { Icon(Icons.Outlined.MoreVert, "More") }
                    DropdownMenu(expanded = selMenu, onDismissRequest = { selMenu = false }) {
                        ActEntries(a.filter { it != Act.DELETE }, close = { selMenu = false }) { act -> doAct(act, chosen, lib, { asking = it }, ::send) }
                    }
                }
            }
        } else {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                // the bar's arrow is BACK, the history; up is the crumbs' job (docs/EUFILES_RECORD_OPS.md §7.2)
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
                Column(Modifier.weight(1f)) {
                    Text(RecordNav.title(m, place), style = MaterialTheme.typography.titleLarge, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    if (m != null) Text(when {
                            place == RecordNav.TOP -> "Your whole record, as eumeter keeps it"
                            // a room's sessions, one session, one thing's sessions: whose they are
                            else -> RecordNav.subtitle(m, place) ?: counted(rows.count { it.item != null }, "item")
                        },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                val tint = MaterialTheme.colorScheme.onSurfaceVariant
                // LIST OR GRID (FAMILY_UI §12): the family's one toggle; the grid is the family's one grid (§13)
                com.eumeter.look.EuViewToggle(listView = !gridOn, onChange = { list -> prefs.chooseRecordGrid(!list) }, tint = tint)
                IconButton(onClick = { searching = !searching; if (!searching) query = "" }) {
                    Icon(if (searching) Icons.Outlined.Close else Icons.Outlined.Search, if (searching) "Close search" else "Find anything in the record", tint = tint)
                }
                Box {
                    IconButton(onClick = { more = true }) { Icon(Icons.Outlined.MoreVert, "More", tint = tint) }
                    DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                        com.eumeter.look.EuMenuItem(text = { Text("Look again") }, onClick = { more = false; tick++ })
                        // THE RAW FILES, one quiet step away: what eumeter's folder holds, as files
                        if (onFiles != null) com.eumeter.look.EuMenuItem(text = { Text("Files") }, leadingIcon = { Icon(Icons.Outlined.FolderOpen, null) },
                            onClick = { more = false; onFiles() })
                    }
                }
            }
        }
        // ── where you are ──
        if (!searching) CrumbRow<String>(anchoredCrumbs<String>(RecordNav.crumbs(m, place), null, false), here = place, onTop = onHome, onMore = {},
            onCrumb = { p -> onUp(p) })
        if (searching) {
            val f = remember { FocusRequester() }
            LaunchedEffect(Unit) { runCatching { f.requestFocus() } }
            com.eumeter.look.EuOutlinedTextField(value = query, onValueChange = { query = it }, singleLine = true, placeholder = { Text("Find anything in the record") },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).focusRequester(f))
        }
        HorizontalDivider()
        when {
            access == null -> Quiet("Connect eumeter's folder to see its record here.")
            m == null && unreadable != null -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("eumeter's record can't be read from its folder: $unreadable.", color = MaterialTheme.colorScheme.error)
                Text("If the folder was moved, or eufiles lost its access to it, connect it again in eufiles' Settings.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                FilledTonalButton(onClick = { tick++ }) { EuLabel("Look again") }
            }
            m == null -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp))
            rows.isEmpty() -> Quiet(if (searching && q.length >= 2) "Nothing in the record is called that." else "Nothing here.")
            // THE GRID: the family's one grid (PagedTileGrid → PanelGridLayout), each row a tile in home's order;
            // eufiles arranges nothing of eumeter's here, so it never enters edit mode (eumeter arranges its home)
            gridOn -> {
                // THE HOUSE, WITH WHAT'S INSIDE (§7.4): the same kinds in the same order, as large tiles that show
                // what a row can't — a cabinet's first things, a room's door and what it holds
                val boxes = remember(shown) { recordGridBoxes(shown) }
                val tiles = remember(shown, boxes) { boxes.map { b -> com.eumeter.ui.grid.PagedTile(shown[b.id.toInt()], 0, b) } }
                com.eumeter.ui.grid.PagedTileGrid(
                    tiles = tiles, currentPage = 0, onPageChange = {},
                    editing = false, onEdit = {}, onDone = {},
                    face = { r -> RecordTile(r, r.key in selected, rows) },
                    editLook = { r -> com.eumeter.ui.grid.EditTileLook(label = r.title) },
                    onMove = { _, _, _ -> }, onResize = { _, _, _, _ -> }, onSizeAll = { _, _, _ -> }, onMoveToPage = null,
                    lazy = true,
                    compactDots = lib.deviceNoun == "phone",
                    modifier = Modifier.fillMaxSize(),
                )
            }
            else -> LazyColumn(Modifier.fillMaxSize(), state = listState) {
                items(shown, key = { it.key }) { r ->
                    // A LINE ABOUT THE PLACE ITSELF ("No session open now — …"): read, not acted on
                    if (r.kind == RecordNav.RowKind.STATUS) {
                        StatusLine(r, Modifier.fillMaxWidth().padding(start = if (r.group != null) 30.dp else 16.dp, end = 16.dp, top = 6.dp, bottom = 6.dp))
                        return@items
                    }
                    // A KIND'S HEADER (§7.3): the family's header, plain — always open
                    if (r.kind == RecordNav.RowKind.SECTION) {
                        com.eumeter.look.EuFoldHeader(r.title, r.facts.firstOrNull()?.toIntOrNull() ?: 0, isOpen = true, folding = false,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 2.dp)) {}
                        return@items
                    }
                    // an inline section's header: the family's fold (eu-look EuFoldHeader), opened in place
                    if (r.kind == RecordNav.RowKind.GROUP) {
                        com.eumeter.look.EuFoldHeader(r.title, rows.count { it.group == r.key }, r.key in openGroups,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp)) {
                            openGroups = if (r.key in openGroups) openGroups - r.key else openGroups + r.key
                        }
                        return@items
                    }
                    val sel = r.key in selected
                    Row(Modifier.fillMaxWidth()
                        .background(if (sel) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.background)
                        .rowInput(r)
                        .padding(start = if (r.group != null) 30.dp else 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        RecordIcon(r, 40.dp)
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(r.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = if (r.archived) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified)
                            val line = lineOf(r)
                            if (line.isNotEmpty()) Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        // every row's actions, one tap away (the same as a long press then ⋮)
                        if (r.item != null) Box {
                            IconButton(onClick = { rowMenu = r.key }) { Icon(Icons.Outlined.MoreVert, "What can be done with “${r.title}”", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                            RowMenu(r)
                        }
                    }
                }
                item { Spacer(Modifier.height(48.dp)) }
            }
        }
    }

    // ── the asks: what eufiles needs before it can ask eumeter ──
    when (val a = asking) {
        null -> {}
        else -> {
            val (act, rs) = a
            when (act) {
                Act.RENAME -> {
                    val r = rs.single()
                    var name by remember(r.key) { mutableStateOf(TextFieldValue(r.title, TextRange(0, r.title.length))) }
                    val f = remember { FocusRequester() }
                    LaunchedEffect(Unit) { runCatching { f.requestFocus() } }
                    val ok = name.text.isNotBlank() && name.text.trim() != r.title
                    AlertDialog(onDismissRequest = { asking = null }, title = { Text("Rename “${r.title}”") },
                        text = { com.eumeter.look.EuOutlinedTextField(name, { name = it }, singleLine = true, modifier = Modifier.focusRequester(f),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { if (ok) { asking = null; send(RecordAsk.RENAME, rs, name.text.trim()) } })) },
                        confirmButton = { TextButton(enabled = ok, onClick = { asking = null; send(RecordAsk.RENAME, rs, name.text.trim()) }) { EuLabel("Rename") } },
                        dismissButton = { TextButton(onClick = { asking = null }) { EuLabel("Cancel") } })
                }
                Act.MOVE -> {
                    val dests = if (m == null) emptyList() else RecordNav.destinations(m, rs.mapNotNull { it.item })
                    AlertDialog(onDismissRequest = { asking = null },
                        title = { Text("Move " + if (rs.size == 1) "“${rs[0].title}”" else counted(rs.size, "thing")) },
                        text = {
                            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                                dests.forEach { d ->
                                    Row(Modifier.fillMaxWidth().clickable { asking = null; send(RecordAsk.MOVE, rs, d.to) }
                                        .padding(start = (8 + 20 * d.depth).dp, top = 10.dp, bottom = 10.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(when (d.to) { RecordAsk.TO_HOME -> Icons.Outlined.Home; else -> if (d.label == "Unsorted" && d.depth == 0) Icons.Outlined.MoveToInbox else Icons.Outlined.Inventory2 },
                                            null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                                        Spacer(Modifier.width(12.dp))
                                        Text(d.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                // ROOMS ARE RECORDS: a move between them changes whose record it is — eumeter's own informed move
                                Text("Into another room: open it in eumeter and drop its tile on the room's door — eumeter explains what moving records means there.",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp))
                            }
                        },
                        confirmButton = { TextButton(onClick = { asking = null }) { EuLabel("Cancel") } })
                }
                Act.DELETE -> {
                    val what = if (rs.size == 1) "“${rs[0].title}”" else counted(rs.size, "thing")
                    AlertDialog(onDismissRequest = { asking = null }, title = { Text("Delete $what?") },
                        text = { Text("eumeter keeps " + (if (rs.size == 1) "it" else "them") + " in its record, so eumeter does the deleting: it comes forward, " +
                            "lists what goes and asks you there — then removes it on every device the proper way. A room shared with you is left, not deleted." +
                            (if (rs.size > 1) "\n\n" + rs.take(12).joinToString("\n") { "• " + it.title } + (if (rs.size > 12) "\n• and ${rs.size - 12} more" else "") else ""),
                            modifier = Modifier.verticalScroll(rememberScrollState())) },
                        // tonal (FAMILY_UI §10): this press only asks; eumeter's confirmation is the irreversible one
                        confirmButton = { FilledTonalButton(onClick = { asking = null; send(RecordAsk.DELETE, rs) }) { EuLabel("Ask eumeter") } },
                        dismissButton = { TextButton(onClick = { asking = null }) { EuLabel("Cancel") } })
                }
                else -> asking = null
            }
        }
    }
}

/** The actions as menu entries, in a fixed order; Delete last, in the warning colour. */
@Composable
private fun ActEntries(acts: List<Act>, close: () -> Unit, run: (Act) -> Unit) {
    acts.forEach { a ->
        val label = when (a) {
            Act.OPEN_IN_EUMETER -> "Open in eumeter"
            Act.VERSIONS -> "Versions"
            Act.RENAME -> "Rename…"
            Act.MOVE -> "Move to…"
            Act.ARCHIVE -> "Archive"
            Act.UNARCHIVE -> "Bring back from the archive"
            Act.DELETE -> "Delete in eumeter…"
        }
        if (a == Act.DELETE) HorizontalDivider()
        com.eumeter.look.EuMenuItem(text = { Text(label, color = if (a == Act.DELETE) MaterialTheme.colorScheme.error else Color.Unspecified) },
            onClick = { close(); run(a) })
    }
}

private fun doAct(a: Act, rs: List<Row>, lib: FilesHost, ask: (Pair<Act, List<Row>>) -> Unit, send: (String, List<Row>, String?) -> Unit) {
    when (a) {
        Act.OPEN_IN_EUMETER -> rs.singleOrNull()?.let { openInEumeter(lib, it) }
        Act.VERSIONS -> rs.singleOrNull()?.let { openInEumeter(lib, it, versions = true) }
        Act.ARCHIVE -> send(RecordAsk.ARCHIVE, rs, null)
        Act.UNARCHIVE -> send(RecordAsk.UNARCHIVE, rs, null)
        else -> ask(a to rs)
    }
}

/**
 * Opens [r] in eumeter: a note in its editor, or [versions] — its every version, in eumeter's log
 * (eu://eumeter/note/<uid>?do=versions). Opening is looking: nothing is written by opening.
 */
private fun openInEumeter(lib: FilesHost, r: Row, versions: Boolean = false) {
    val i = r.item ?: return
    if (!lib.canOpenInEumeter) { lib.problem = "eumeter isn't here to open it" + if (lib.deviceNoun == "computer") " — start eumeter, then try again." else "."; return }
    val note = r.type.equals("NOTE", true) || r.type.equals("TODO", true)
    val link = if (note) EumeterAsks.noteLink(i.uid, i.name) else EuLink(EuApps.EUMETER.name, "metric", i.uid, label = i.name)
    lib.openInEumeter(if (versions) link.copy(params = link.params + ("do" to "versions")) else link)
}

/**
 * WHAT EUFILES SAYS ONCE EUMETER HAS ANSWERED an ask about [uids] ([why]: [FilesHost.askEumeter]'s answer). While eumeter asks
 * the person there is nothing wrong to say. "Not found" is believed only as far as the record bears it out: a thing that is
 * gone just leaves the list ([again]), with no error for wanting gone what is gone (Jim, 2026-12-17: "if its gone it shouldnt
 * show"); one the record still holds is said to be there and not found.
 */
internal suspend fun sayAsked(lib: FilesHost, why: String?, uids: List<String>, again: () -> Unit) {
    if (why == null) { lib.lastNote = "eumeter is asking you now"; return }
    if (why != EumeterAsks.NOT_FOUND) { lib.problem = why; return }
    val still = withContext(Dispatchers.IO) { lib.recordAccess?.let { a -> runCatching { RecordMap.load(a) }.getOrNull() } }
        ?.let { m -> uids.any { it in m.thingBy || it in m.cabinetBy || m.roomBy[it]?.deleted == false } } == true
    again()
    if (still) lib.problem = "eumeter couldn't find it, though its folder still holds it. Open eumeter once so it reads its folder, then try again."
    else lib.lastNote = "It was already gone"
}

/** A row's quiet line: its facts, then when ("12 versions · edited 2 h ago", "Number · 340 entries · last today"). */
internal fun lineOf(r: Row): String = (r.facts + listOfNotNull(r.changed.takeIf { it > 0 }?.let { t ->
    ago(t).let { a -> r.whenWord?.let { "$it $a" } ?: a } })).joinToString(" · ")

/** A row's picture at a size a thumb finds: the kind's icon on a soft round ground. */
@Composable
private fun RecordIcon(r: Row, size: androidx.compose.ui.unit.Dp) {
    Box(Modifier.size(size).clip(androidx.compose.foundation.shape.CircleShape)
        .background(if (r.archived) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center) {
        Icon(iconOf(r), null, tint = if (r.archived) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.size(size * 0.55f))
    }
}

/**
 * A line about the place itself — whether a session is open now and what that means for what it shows
 * ("No session open now · its notes and counts are empty until the next one starts"): the kind's icon, the
 * words, on a quiet ground; nothing to tap. Selectable, as all shown text is.
 */
@Composable
private fun StatusLine(r: Row, modifier: Modifier) {
    Row(modifier.clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(iconOf(r), null, tint = if (r.glyph == RecordNav.Glyph.SESSION_OPEN) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        androidx.compose.foundation.text.selection.SelectionContainer {
            Column {
                Text(r.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val line = lineOf(r)
                if (line.isNotEmpty()) Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** The older single delete asks (delete-note / delete-room / delete-cabinet), for an eumeter that knows only those. */
private fun legacyDelete(m: RecordMap.Model?, i: RecordAsk.Item): Pair<String, Map<String, String>>? = when (i.kind) {
    RecordAsk.Kind.THING -> m?.thingBy?.get(i.uid)?.takeIf { it.type.equals("NOTE", true) || it.type.equals("TODO", true) }?.let {
        EumeterAsks.DELETE_NOTE to mapOf(EumeterAsks.ARG_NOTE to i.uid, EumeterAsks.ARG_ROOM to i.room.orEmpty(), EumeterAsks.ARG_NAME to i.name) }
    RecordAsk.Kind.CABINET -> EumeterAsks.DELETE_CABINET to mapOf(EumeterAsks.ARG_CABINET to i.uid, EumeterAsks.ARG_ROOM to i.room.orEmpty(), EumeterAsks.ARG_NAME to i.name)
    RecordAsk.Kind.ROOM -> EumeterAsks.DELETE_ROOM to mapOf(EumeterAsks.ARG_ROOM to i.uid, EumeterAsks.ARG_NAME to i.name)
}

/** Everything in the record whose name holds [q]: things, cabinets, rooms — each saying where it lives. */
private fun searchAll(m: RecordMap.Model, q: String): List<Row> {
    val hit = { s: String -> s.contains(q, ignoreCase = true) }
    val rooms = m.rooms.filter { !it.deleted && hit(it.name) }.flatMap { r -> RecordNav.homeRows(m, r.parentRoom.orEmpty()).filter { it.key == "r:" + r.uid }.map { it.copy(group = null) } }
    val cabs = m.cabinets.filter { hit(it.name) }.mapNotNull { c ->
        // a top cabinet (Unsorted too) shows on its record's home; a drawer in its cabinet
        val around = c.parentUid?.let { RecordNav.rows(m, RecordNav.cab(it)) } ?: RecordNav.homeRows(m, c.record)
        around.firstOrNull { it.key == "c:" + c.uid }
            ?.let { it.copy(group = null, facts = it.facts + m.whereOf(c.record, c.parentUid)) }
    }
    val things = m.things.filter { hit(it.name) }.sortedByDescending { it.changed }.take(300).map { t -> RecordNav.thingRow(m, t, where = true) }
    return rooms + cabs + things
}

private fun iconOf(r: Row): ImageVector = when (r.glyph) {
    RecordNav.Glyph.HOME -> Icons.Outlined.Home
    RecordNav.Glyph.CABINETS, RecordNav.Glyph.CABINET -> Icons.Outlined.Inventory2
    RecordNav.Glyph.UNSORTED -> Icons.Outlined.MoveToInbox
    RecordNav.Glyph.ROOMS, RecordNav.Glyph.ROOM -> Icons.Outlined.MeetingRoom
    RecordNav.Glyph.TIDY -> Icons.Outlined.CleaningServices
    RecordNav.Glyph.ARCHIVED -> Icons.Outlined.Archive
    RecordNav.Glyph.REMOVED -> Icons.Outlined.DeleteSweep
    RecordNav.Glyph.NOTILE -> Icons.Outlined.VisibilityOff
    RecordNav.Glyph.DOORLESS -> Icons.Outlined.DoorFront
    RecordNav.Glyph.EMPTY -> Icons.Outlined.CropSquare
    RecordNav.Glyph.LEFTOVER -> Icons.Outlined.History
    RecordNav.Glyph.SESSIONS -> Icons.Outlined.Event
    RecordNav.Glyph.SESSION -> Icons.Outlined.Schedule
    RecordNav.Glyph.SESSION_OPEN -> Icons.Outlined.PlayCircle
    RecordNav.Glyph.IDLE -> Icons.Outlined.PauseCircle
    null -> if (r.kind == RecordNav.RowKind.REMOVED) Icons.Outlined.DeleteSweep else when (r.type?.uppercase()) {
        "NOTE" -> Icons.Outlined.Description
        "TODO" -> Icons.Outlined.Checklist
        "BOOLEAN" -> Icons.Outlined.CheckBox
        "NUMERIC", "INTEGER" -> Icons.Outlined.Numbers
        "STRING" -> Icons.AutoMirrored.Outlined.ShortText
        "DURATION" -> Icons.Outlined.HourglassEmpty
        "ALARM" -> Icons.Outlined.Alarm
        "TIMER" -> Icons.Outlined.Timer
        "REMINDER" -> Icons.Outlined.NotificationsNone
        "WIDGET" -> Icons.Outlined.Apps
        "SURVEY", "MULTIPLE_CHOICE" -> Icons.Outlined.Poll
        else -> Icons.Outlined.Insights
    }
}

private fun counted(n: Int, one: String) = "%,d %s".format(n, if (n == 1) one else one + "s")

/**
 * THE NAVIGATOR'S GRID (docs/EUFILES_RECORD_OPS.md §7.4): [rows] flowing into eumeter's grid in
 * their order (by kind, home's order inside each). Large tiles, [TILE_SPAN] columns × [TILE_ROWS]
 * rows — two to a row — so a cabinet's tile can show what it holds; a kind's header (or a folded
 * section's) takes a row of its own, the grid's full width and one row tall. Box ids are the rows' indexes.
 */
internal fun recordGridBoxes(rows: List<Row>): List<com.eumeter.ui.grid.GridEdit.Box> {
    val cols = com.eumeter.ui.grid.GRID_COLUMNS
    val out = ArrayList<com.eumeter.ui.grid.GridEdit.Box>(rows.size)
    var col = 0; var row = 0
    rows.forEachIndexed { i, r ->
        if (r.kind == RecordNav.RowKind.GROUP || r.kind == RecordNav.RowKind.SECTION || r.kind == RecordNav.RowKind.STATUS) {
            if (col > 0) { row += TILE_ROWS; col = 0 }
            // a status line takes two rows: its words need a second line
            val h = if (r.kind == RecordNav.RowKind.STATUS) 2 else 1
            out += com.eumeter.ui.grid.GridEdit.Box(i.toLong(), 0, row, cols, h)
            row += h
        } else {
            if (col + TILE_SPAN > cols) { row += TILE_ROWS; col = 0 }
            out += com.eumeter.ui.grid.GridEdit.Box(i.toLong(), col, row, TILE_SPAN, TILE_ROWS)
            col += TILE_SPAN
        }
    }
    return out
}

/** The record's grid tile: half the grid wide, three rows tall. */
internal const val TILE_SPAN = 4
internal const val TILE_ROWS = 3
