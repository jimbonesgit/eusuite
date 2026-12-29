package com.eumeter.eureferences.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row as LayoutRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.eumeter.eureferences.Names
import com.eumeter.look.EuLabel
import com.eumeter.look.EuMenu
import com.eumeter.look.EuMenuItem
import androidx.compose.foundation.layout.widthIn
import kotlinx.coroutines.flow.first
import com.eumeter.look.EuSelection
import com.eumeter.look.EuSort
import com.eumeter.look.EuSortHead
import com.eumeter.look.euFocusRing
import java.io.File
import kotlin.math.roundToInt

// ── the works as a table, on a computer ──────────────────────────────────
//
// A table as a reference manager's is (Jim, 2026-12-23: the list felt "cartoonish or laggy", not "snappy smooth the
// way even zotero is"): rows of one height and one line, and ONE listener for the whole of it, not one per row. A press
// is a selection at once, on the press and not on the release; a double click or Enter opens the work's file; the arrow
// keys, Page Up and Down, Home and End move; typing goes to the work that starts so; Delete asks. Columns are sorted by
// their headings, dragged wider and narrower at their edges, and chosen from the list bar. Nothing moves by itself: no
// page slides in, nothing fades.

/** How wide a column starts, in dp. The title takes what is left. */
private val WIDTHS = mapOf(Col.AUTHOR to 170f, Col.YEAR to 58f, Col.WHERE to 190f, Col.TYPE to 108f, Col.ADDED to 88f, Col.MODIFIED to 88f, Col.PUBLISHER to 150f, Col.DOI to 150f, Col.TAGS to 140f, Col.NOTES to 64f, Col.FILE to 26f)
/** The columns that are narrow already: they keep their width when the others give way to the title, so their heading and its arrow are never cut. */
private val STIFF = setOf(Col.YEAR, Col.FILE, Col.NOTES, Col.ADDED, Col.MODIFIED)
/** The least the title is ever given, in dp, and how far the other columns narrow before one of them leaves instead. */
private const val TITLE_FLOOR = 160f
/** The most the title is given before the columns of words beside it widen with it, and the most it is ever given: past that the room stays empty at the right. */
private const val TITLE_MOST = 720f
private const val TITLE_CAP = 1080f
private const val SQUEEZE = 0.7f

/** What a cell says, as one line. */
internal fun cellText(r: Row, x: Col): String = when (x) {
    Col.AUTHOR -> names(r.work); Col.YEAR -> r.work.year?.toString() ?: ""; Col.WHERE -> r.work.container.ifEmpty { r.work.publisher }; Col.TITLE -> r.work.title.ifEmpty { "(no title)" }
    Col.TYPE -> com.eumeter.eureferences.Fields.kind(r.type).label; Col.ADDED -> r.item.added.take(10).replace('-', '/'); Col.MODIFIED -> r.modified.take(10).replace('-', '/')
    Col.PUBLISHER -> r.work.publisher; Col.DOI -> r.work.doi; Col.TAGS -> r.about.tags.joinToString(", ") { it.name }; Col.NOTES -> r.about.notes.size.let { if (it == 0) "" else "$it" }; Col.FILE -> ""
}
internal val TABLE_ROW = 26.dp

/** Where a drag from outside the window would land: on the work of row [onto], or between rows, above row [line]. */
private class Landing(val onto: Int = -1, val line: Int = -1)

@Composable
internal fun WorksTable(store: Store, shown: List<Row>, selection: EuSelection<String>, openId: String?, open: (Page) -> Unit, ask: (Ask) -> Unit, columns: List<Col>, sort: EuSort<SortBy>, onSort: (EuSort<SortBy>) -> Unit, focus: FocusRequester, keysOut: androidx.compose.runtime.MutableState<((androidx.compose.ui.input.key.KeyEvent) -> Boolean)?>? = null) {
    // (where the list stands is the library's to keep, place by place: a page visited and left again finds it where it was)
    val c = MaterialTheme.colorScheme; val state = store.listState("table." + store.place.slot); val picked = pickedGround()
    val rows by rememberUpdatedState(shown); val openNow by rememberUpdatedState(openId); val opens by rememberUpdatedState(open); val asks by rememberUpdatedState(ask)
    // where the open work stands in what is shown; -1 when it is not among them
    val at = remember(shown, openId) { if (openId == null) -1 else shown.indexOfFirst { it.id == openId } }
    val atNow by rememberUpdatedState(at)
    var anchor by remember { mutableStateOf(-1) }; var lead by remember { mutableStateOf(-1) }
    var pressed by remember { mutableStateOf(-1) }
    var menu by remember { mutableStateOf<Pair<Int, Offset>?>(null) }
    var landing by remember { mutableStateOf<Landing?>(null) }
    var corner by remember { mutableStateOf(Offset.Zero) }
    // a new order starts at its top, in the same pass that draws it (asked of the list itself, not scrolled to afterwards)
    val sortTo: (EuSort<SortBy>) -> Unit = { onSort(it); state.requestScrollToItem(0) }
    LaunchedEffect(openId) { lead = -1 }
    // where the keys stand: set the moment a work is picked, so that keys coming faster than the window draws (a held arrow) each go one further
    var cur by remember { mutableStateOf(-1) }
    LaunchedEffect(shown, openId) { cur = at }
    // the widths as they are dragged; kept when the drag ends
    val widths = remember(store.columnsTurn) { mutableStateMapOf<Col, Float>().apply { for (x in Col.entries) put(x, store.width(x).takeIf { it >= 20f } ?: WIDTHS[x] ?: 0f) } }

    fun rowAt(y: Float): Int? = state.layoutInfo.visibleItemsInfo.firstOrNull { y >= it.offset && y < it.offset + it.size }?.index?.takeIf { it < rows.size }
    fun see(i: Int) { val l = state.layoutInfo; val v = l.visibleItemsInfo; if (v.isEmpty()) return
        val whole = v.filter { it.offset >= 0 && it.offset + it.size <= l.viewportEndOffset }
        if (whole.none { it.index == i }) state.requestScrollToItem(if (i <= (whole.firstOrNull()?.index ?: 0)) i else (i - whole.size + 1).coerceAtLeast(0)) }
    /** Row [i] in the middle of what is seen, when it is not seen whole already. */
    fun centre(i: Int) { val l = state.layoutInfo; val v = l.visibleItemsInfo; if (v.isEmpty()) return
        val whole = v.filter { it.offset >= 0 && it.offset + it.size <= l.viewportEndOffset }
        if (whole.none { it.index == i } || whole.last().index == i || whole.first().index == i) state.requestScrollToItem((i - whole.size / 2).coerceAtLeast(0)) }
    fun pick(i: Int, middle: Boolean = false) { if (i !in rows.indices) return; anchor = i; cur = i; selection.clear(); if (rows[i].id != openNow) opens(Page.Work(rows[i].id)); lead = -1; if (middle) centre(i) else see(i) }
    // back from another page (Edit, Bring in, Settings…): the open work is in view, in the middle if it had gone out of sight
    LaunchedEffect(Unit) { androidx.compose.runtime.snapshotFlow { state.layoutInfo.visibleItemsInfo.isNotEmpty() }.first { it }; val i = atNow; if (i >= 0 && state.layoutInfo.visibleItemsInfo.none { it.index == i }) centre(i) }
    fun range(i: Int) { if (i !in rows.indices) return; val a = (if (anchor in rows.indices) anchor else atNow.takeIf { it >= 0 } ?: i).also { anchor = it }
        selection.selectAll(rows.subList(minOf(a, i), maxOf(a, i) + 1).map { it.id }); lead = i; see(i) }
    fun toggle(i: Int) { val id = rows[i].id; val o = openNow; if (!selection.active && o != null && o != id && atNow >= 0) selection.toggle(o); selection.toggle(id); anchor = i; lead = -1 }
    /** What an act on row [i] is about: everything selected when it is one of them, else that one. */
    fun meant(i: Int): Set<String> = rows.getOrNull(i)?.id?.let { if (it in selection) selection.keys else setOf(it) } ?: emptySet()
    fun land(p: Offset?): Landing? { if (p == null) return null; val y = p.y - corner.y
        val it = state.layoutInfo.visibleItemsInfo.firstOrNull { y >= it.offset && y < it.offset + it.size } ?: return Landing(line = rows.size)
        val part = (y - it.offset) / it.size
        return if (part < 0.2f) Landing(line = it.index) else if (part > 0.8f) Landing(line = it.index + 1) else Landing(onto = it.index) }

    var typed by remember { mutableStateOf("") }; var typedAt by remember { mutableStateOf(0L) }
    fun typeAhead(ch: Char): Boolean {
        val now = System.currentTimeMillis(); if (now - typedAt > 900) typed = ""
        if (typed.isEmpty() && ch == ' ') return false
        typed += ch; typedAt = now
        val want = Names.fold(typed); if (want.isEmpty()) return true
        val by: (Row) -> String = when (sort.key) { SortBy.AUTHOR -> { r -> r.who }; SortBy.WHERE -> { r -> r.where }; else -> { r -> r.titled } }
        val i = rows.indexOfFirst { by(it).startsWith(want) }
        // (what was typed for is put in the middle of the list, not on its last line)
        if (i >= 0) pick(i, middle = true)
        return true
    }

    // the keys of the list; the window hands the arrows here too when another part of it has the keyboard ([keysOut])
    val onKey: (androidx.compose.ui.input.key.KeyEvent) -> Boolean = fun(e: androidx.compose.ui.input.key.KeyEvent): Boolean {
        if (e.type != KeyEventType.KeyDown || rows.isEmpty()) return false
        val on = if (cur in rows.indices) cur else atNow; val here = if (lead >= 0) lead else on
        val page = (state.layoutInfo.visibleItemsInfo.size - 1).coerceAtLeast(1)
        val to = when (e.key) {
            Key.DirectionDown -> (here + 1).coerceAtMost(rows.size - 1); Key.DirectionUp -> (here - 1).coerceAtLeast(0)
            Key.PageDown -> (here + page).coerceAtMost(rows.size - 1); Key.PageUp -> (here - page).coerceAtLeast(0)
            Key.MoveHome -> 0; Key.MoveEnd -> rows.size - 1; else -> -1
        }
        return when {
            to >= 0 -> { if (e.isShiftPressed) range(to) else pick(to); true }
            // Enter is the work's file, in the reader here (as a double click and the button on the work are)
            e.key == Key.Enter || e.key == Key.NumPadEnter -> { rows.getOrNull(on)?.let { store.openMain(it) { p -> opens(p) } }; on >= 0 }
            // the menu key, or Shift+F10: what the right button opens, at the row the keys stand on
            menuKey(e) -> { if (here in rows.indices) { see(here); val y = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == here }?.let { it.offset + it.size / 2f } ?: 0f; menu = here to Offset(60f, y) }; here in rows.indices }
            e.key == Key.Delete -> { val ids = if (selection.active) selection.keys else meant(on); if (ids.isNotEmpty()) asks(Ask.Delete(ids)); ids.isNotEmpty() }
            e.isCtrlPressed && e.key == Key.A -> { selection.selectAll(rows.map { it.id }); true }
            e.isCtrlPressed && e.key == Key.C -> { val ids = if (selection.active) selection.keys else meant(on); if (ids.isNotEmpty()) store.copyCitation(rows.filter { it.id in ids }.map { it.work }); ids.isNotEmpty() }
            e.isCtrlPressed || e.isAltPressed -> false
            else -> e.utf16CodePoint.takeIf { it in 32..0xFFFF }?.toChar()?.takeIf { it.isLetterOrDigit() || it == ' ' }?.let { typeAhead(it) } ?: false
        }
    }
    androidx.compose.runtime.SideEffect { keysOut?.value = onKey }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { keysOut?.value = null } }

    val chosen = columns; val chosenNow by rememberUpdatedState(columns)
    BoxWithConstraints(Modifier.fillMaxSize()) {
    // The title is what a work is known by, so it never gives way: it keeps TITLE_FLOOR at the least. Where there is not the room (a work
    // open beside the list, a window on half a screen, a column dragged wide) the others first narrow a little, never below their own heading,
    // and then leave: what was added last goes first, then the file's mark, then the year; the creator and the title are never taken away.
    // They are back the moment there is room, and what was chosen is not changed by it.
    val headStyle = MaterialTheme.typography.labelMedium; val headMeasurer = androidx.compose.ui.text.rememberTextMeasurer(); val dens = LocalDensity.current.density
    val headMin = remember(dens, headStyle) { Col.entries.associateWith { if (it == Col.FILE) 22f else headMeasurer.measure(it.label, headStyle, maxLines = 1).size.width / dens + 28f } }
    fun keeps(x: Col) = x in STIFF || (x != Col.TAGS && x.sort == sort.key)
    fun wide(x: Col) = maxOf(widths[x] ?: 60f, headMin[x] ?: 0f)
    val room = maxWidth.value - 24f
    // (the creator, dragged wide, gives more than the others where room is short: down to three tenths of the table, so the title is not
    // left at its floor beside a creator's column that is half empty)
    fun at(x: Col, g: Float): Float = when {
        keeps(x) -> wide(x)
        x == Col.AUTHOR -> { val low = maxOf(headMin[x] ?: 0f, minOf(wide(x) * SQUEEZE, room * 0.30f)); maxOf(headMin[x] ?: 0f, wide(x) + (low - wide(x)) * ((1f - g) / (1f - SQUEEZE)).coerceIn(0f, 1f)) }
        else -> maxOf(headMin[x] ?: 0f, wide(x) * g)
    }
    fun left(l: List<Col>, g: Float) = room - l.filter { it != Col.TITLE }.sumOf { (at(it, g) + 7f).toDouble() }.toFloat()
    val columns = run {
        var l = chosen
        if (Col.TITLE in l) while (left(l, SQUEEZE) < TITLE_FLOOR) {
            val go = l.lastOrNull { it != Col.TITLE && it != Col.AUTHOR && it != Col.YEAR && it != Col.FILE && it.sort != sort.key } ?: l.firstOrNull { it == Col.FILE }
                ?: l.lastOrNull { it != Col.TITLE && it != Col.AUTHOR && it != Col.YEAR } ?: l.firstOrNull { it == Col.YEAR } ?: break
            l = l - go }
        l
    }
    val give = run { var g = 1f; if (Col.TITLE in columns) { val want = maxOf(200f, room * 0.42f); while (g > SQUEEZE + 0.001f && left(columns, g) < want) g -= 0.05f }; g.coerceAtLeast(SQUEEZE) }
    // (with the creator and the title alone and still no room, the creator gives the title its floor)
    val base = columns.filter { it != Col.TITLE }.associateWith { x -> if (x == Col.AUTHOR && Col.TITLE in columns && left(columns, give) < TITLE_FLOOR) (at(x, give) - (TITLE_FLOOR - left(columns, give))).coerceAtLeast(headMin[x] ?: 0f) else at(x, give) }
    // In a very wide window the title does not take all the room there is (a walk of 2026-12-25: at 3200 across it was 2,300 wide, the eye
    // crossing all of it to reach the year). Past TITLE_MOST the columns that hold words widen with it, to twice their width at the most; the
    // title then goes on to TITLE_CAP; and what is left stays empty at the right. The title has a width in [drawn] only then: else it takes the rest.
    val spare = if (Col.TITLE in columns) left(columns, give) - TITLE_MOST else 0f
    val drawn: Map<Col, Float> = if (spare <= 0f) base else { val soft = columns.filter { it != Col.TITLE && !keeps(it) }; val sum = soft.sumOf { (base[it] ?: 0f).toDouble() }.toFloat(); val grow = minOf(spare, sum)
        base.mapValues { (x, w) -> if (x in soft && sum > 0f) w + grow * w / sum else w } + (Col.TITLE to minOf(TITLE_MOST + spare - grow, TITLE_CAP)) }
    // what is ticked and has no room now is said beside the columns' button, and in their list
    val hidden = chosen.filter { it !in columns }
    androidx.compose.runtime.SideEffect { if (store.hiddenCols != hidden) store.hiddenCols = hidden }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { store.hiddenCols = emptyList() } }
    // (read as a state by the rows, so a row drawn before the table narrowed never keeps the old widths)
    val drawnNow = rememberUpdatedState(drawn); val sortNow = rememberUpdatedState(sort.key)
    // where each heading stands across the table: a heading dragged onto another takes its place, and a cell knows how wide it is
    val heads = remember { HashMap<Col, Pair<Float, Float>>() }
    var moving by remember { mutableStateOf<Col?>(null) }; var movingAt by remember { mutableStateOf(0f) }
    val columnsNow by rememberUpdatedState(columns)
    fun under(x: Float): Col? = heads.entries.firstOrNull { (k, r) -> k in columnsNow && x >= r.first && x < r.second }?.key
    // the whole of a cell that is cut short, after the pointer rests on it (the family's rule for a mouse: 700 ms, never at once)
    var hover by remember { mutableStateOf<Pair<Int, Col>?>(null) }; var hoverAt by remember { mutableStateOf(Offset.Zero) }; var whole by remember { mutableStateOf<String?>(null) }
    val measurer = androidx.compose.ui.text.rememberTextMeasurer(); val cellStyle = MaterialTheme.typography.bodySmall; val density = LocalDensity.current
    LaunchedEffect(hover) { whole = null; val h = hover ?: return@LaunchedEffect; kotlinx.coroutines.delay(com.eumeter.look.EU_TOOLTIP_HOVER_MS)
        val r = rows.getOrNull(h.first) ?: return@LaunchedEffect; val text = cellText(r, h.second); val span = heads[h.second] ?: return@LaunchedEffect
        if (text.isNotEmpty() && measurer.measure(text, cellStyle, maxLines = 1).size.width > span.second - span.first - with(density) { 10.dp.toPx() }) whole = text }
    Column(Modifier.fillMaxSize()) {
        // the headings: a press sorts, the edge between two is dragged
        LayoutRow(Modifier.fillMaxWidth().height(28.dp).padding(start = 12.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            val titleAt = columns.indexOf(Col.TITLE)
            for ((n, x) in columns.withIndex()) {
                // (no stops for Tab, one by one, between the search and the list: a heading is pressed with the mouse, and "Sort" in the bar above is the keyboard's way)
                val m = (if (x == Col.TITLE && drawn[x] == null) Modifier.weight(1f) else Modifier.width((drawn[x] ?: 60f).dp)).noStop(store)
                    .onGloballyPositioned { val p = it.positionInRoot().x; heads[x] = p to p + it.size.width }
                    .background(if (moving != null && moving != x && under(movingAt) == x) c.primary.copy(alpha = 0.28f) else Color.Transparent)
                    // held and dragged sideways, a heading goes where it is let go: before the column it is dropped on the left half of, after it on the right half
                    .pointerInput(x) { detectDragGestures(onDragStart = { moving = x; movingAt = (heads[x]?.first ?: 0f) + it.x }, onDragCancel = { moving = null }, onDragEnd = {
                        val t = under(movingAt); val span = t?.let { heads[it] }
                        if (t != null && span != null && t != x) { val l = chosenNow.filter { it != x }.toMutableList(); l.add(l.indexOf(t) + (if (movingAt > (span.first + span.second) / 2) 1 else 0), x); store.takeColumns(store.place, l) }
                        moving = null }) { ch, by -> ch.consume(); movingAt += by.x } }
                // a column before the title is dragged at its right edge, one after it at its left
                if (x != Col.TITLE && n > titleAt && titleAt >= 0) Edge(store, x, widths, -1f)
                when (x) {
                    Col.TAGS -> EuLabel("Tags", m.padding(horizontal = 4.dp), color = c.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                    Col.FILE -> Box(m.fillMaxHeight().clickable(onClickLabel = "Sort by whether there is a file") { sortTo(if (sort.key == SortBy.FILE) EuSort(SortBy.FILE, !sort.ascending) else EuSort(SortBy.FILE, true)) }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.AttachFile, "File", Modifier.size(14.dp), tint = if (sort.key == SortBy.FILE) c.onSurface else c.onSurfaceVariant) }
                    else -> EuSortHead(SORTS.first { it.key == x.sort }, sort, sortTo, m.padding(horizontal = 4.dp))
                }
                if (x != Col.TITLE && (n < titleAt || titleAt < 0)) Edge(store, x, widths, 1f)
            }
            if (drawn[Col.TITLE] != null) Spacer(Modifier.weight(1f))
        }
        HorizontalDivider()
        Box(Modifier.fillMaxSize().testTag("works").onGloballyPositioned { corner = it.positionInRoot() }
            .euFocusRing().focusRequester(focus).focusable()
            .onKeyEvent { e -> onKey(e) }
            // which cell the pointer is over, for the whole of a cut one; anything but a rest of the pointer takes it away
            .pointerInput(Unit) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial); val p = e.changes.firstOrNull()?.position
                if (p == null || e.type != androidx.compose.ui.input.pointer.PointerEventType.Move || e.changes.any { it.pressed } || p.x < 0f || p.y < 0f || p.x > size.width || p.y > size.height) { if (hover != null) hover = null }
                else { val h = rowAt(p.y)?.let { i -> under(p.x + corner.x)?.takeIf { it != Col.FILE }?.let { i to it } }; if (h != hover) { hoverAt = p; hover = h } } } } }
            .pointerInput(Unit) {
                var lastRow = -1; var lastAt = 0L
                awaitEachGesture {
                    // (not awaitFirstDown: on a computer that one waits for the left button only, and the right one opens the menu)
                    var e: androidx.compose.ui.input.pointer.PointerEvent
                    do { e = awaitPointerEvent() } while (!e.changes.all { it.changedToDownIgnoreConsumed() })
                    val down = e.changes[0]; val i = rowAt(down.position.y)
                    runCatching { focus.requestFocus() }
                    if (i == null) { pressed = -1; return@awaitEachGesture }
                    pressed = i
                    if (e.buttons.isSecondaryPressed) { if (rows[i].id !in selection && rows[i].id != openNow) pick(i); menu = i to down.position; return@awaitEachGesture }
                    if (down.type != PointerType.Mouse) {
                        // a finger: a tap picks, a hold selects; a press that moves is the list being scrolled
                        val up = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { waitForUpOrCancellation() }
                        if (up == null) { if (currentEvent.changes.all { it.pressed && !it.isConsumed && (it.position - down.position).getDistance() < viewConfiguration.touchSlop }) toggle(i) } else if (selection.active) toggle(i) else pick(i)
                        return@awaitEachGesture
                    }
                    val twice = i == lastRow && down.uptimeMillis - lastAt < viewConfiguration.doubleTapTimeoutMillis
                    lastRow = i; lastAt = down.uptimeMillis
                    when {
                        e.keyboardModifiers.isCtrlPressed -> toggle(i)
                        e.keyboardModifiers.isShiftPressed -> range(i)
                        twice -> { lastRow = -1; store.openMain(rows[i]) { p -> opens(p) } }
                        // one of several selected: they may be about to be dragged together, so the press alone changes nothing
                        rows[i].id in selection -> { if (waitForUpOrCancellation() != null) pick(i) }
                        else -> pick(i)
                    }
                }
            }
            // out of the window: the citation of what is held, as the style writes it; onto a folder at the side: filed there
            .worksOut(store) { meant(pressed).let { ids -> rows.filter { it.id in ids } } }
            .drops(DropSpot(hover = { p -> landing = land(p) }, files = { files, p ->
                val l = land(p); landing = null
                if (l != null && l.onto in rows.indices) store.dropOn(rows[l.onto].id, files) else store.dropNew(files, (store.place as? Place.In)?.folder)
                true
            }))
            .drawWithContent { drawContent()
                val l = landing ?: return@drawWithContent
                if (l.line >= 0) { val v = state.layoutInfo.visibleItemsInfo; val y = (v.firstOrNull { it.index == l.line }?.offset ?: v.lastOrNull()?.let { it.offset + it.size } ?: 0).toFloat()
                    drawRect(c.primary, Offset(0f, y - 1f), Size(size.width, 2.dp.toPx())) } },
        ) {
            LazyColumn(Modifier.fillMaxSize(), state) {
                items(shown.size, key = { shown[it].id }, contentType = { 0 }) { i ->
                    val r = shown[i]
                    val on = r.id in selection
                    LayoutRow(Modifier.fillMaxWidth().height(TABLE_ROW)
                        // what is picked is plain to see: the open work and every selected one stand on the same clear ground
                        .background(if (landing?.onto == i) c.primary.copy(alpha = 0.28f) else if (on || (r.id == openId && !selection.active)) picked else Color.Transparent)
                        .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        for (x in columns) Box((if (x == Col.TITLE) (drawnNow.value[x]?.let { Modifier.width(it.dp) } ?: Modifier.weight(1f)) else Modifier.width((drawnNow.value[x] ?: 60f).dp + 7.dp)).padding(horizontal = 4.dp), contentAlignment = if (x == Col.FILE) Alignment.Center else Alignment.CenterStart) { when (x) {
                            Col.TITLE -> LayoutRow(verticalAlignment = Alignment.CenterVertically) { TagDots(store, r); TableCell(cellText(r, x)) }
                            Col.FILE -> FileMark(store, r)
                            else -> TableCell(cellText(r, x), quiet = x != Col.AUTHOR && x != Col.YEAR)
                        } }
                        if (drawnNow.value[Col.TITLE] != null) Spacer(Modifier.weight(1f))
                    }
                }
            }
            SideBar(state)
            whole?.let { text -> androidx.compose.ui.window.Popup(offset = IntOffset(hoverAt.x.roundToInt(), hoverAt.y.roundToInt() + with(density) { 18.dp.roundToPx() }), properties = androidx.compose.ui.window.PopupProperties(focusable = false)) {
                androidx.compose.material3.Surface(Modifier.testTag("whole"), shape = com.eumeter.look.EuShapes.Small, color = c.inverseSurface, shadowElevation = 3.dp) { Text(text, Modifier.padding(horizontal = 8.dp, vertical = 4.dp).widthIn(max = 520.dp), style = cellStyle, color = c.inverseOnSurface) } } }
            menu?.let { (i, p) -> Box(Modifier.offset { IntOffset(p.x.roundToInt(), p.y.roundToInt()) }) { RowMenu(store, shown, meant(i), shown.getOrNull(i), { menu = null }, selection, open, ask) } }
        }
    }
    }
}

/** The edge between two headings: dragged, the column [x] grows or shrinks; [way] is 1 when dragging right widens it. */
@Composable
private fun Edge(store: Store, x: Col, widths: MutableMap<Col, Float>, way: Float) {
    val d = LocalDensity.current.density
    Box(Modifier.width(7.dp).fillMaxHeight().edgeCursor().pointerInput(x) {
        detectDragGestures(onDragEnd = { store.takeWidth(x, widths[x] ?: 0f) }) { ch, by -> ch.consume(); widths[x] = ((widths[x] ?: 60f) + way * by.x / d).coerceIn(if (x == Col.FILE) 22f else 44f, 600f) }
    }, contentAlignment = Alignment.Center) { Box(Modifier.width(1.dp).height(14.dp).background(MaterialTheme.colorScheme.outlineVariant)) }
}

@Composable
private fun TableCell(text: String, quiet: Boolean = false) = Text(text, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall.byContent(), color = if (quiet) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)

/**
 * Words that may be in a writing that runs from right to left (a Hebrew or Arabic title): laid out by what they are, so
 * such a line starts at the right of its cell and is cut at its end, the left, where a line of Latin letters stays as it was.
 */
internal fun androidx.compose.ui.text.TextStyle.byContent(): androidx.compose.ui.text.TextStyle = copy(textDirection = androidx.compose.ui.text.style.TextDirection.Content)

/** A work's coloured tags as dots before its title. */
@Composable
internal fun TagDots(store: Store, r: Row) { for (t in r.about.tags) colour(store.arrangement.colours[t.name])?.let { Box(Modifier.size(7.dp).background(it, CircleShape)); Spacer(Modifier.width(4.dp)) } }

/** The mark of a work that has a file: plain when the file is here, faint when it is not on this device. Nothing for a work with none. */
@Composable
internal fun FileMark(store: Store, r: Row) {
    val f = r.about.files.filter { !it.path.startsWith("http") }; if (f.isEmpty()) return
    val here = store.side.phone || f.any { it.path !in store.away }; val pdf = f.any { it.pdf }
    val words = (if (pdf) "Has a PDF" else "Has a file") + if (here) "" else ", not on this computer"
    Icon(Icons.Outlined.AttachFile, null, Modifier.size(14.dp).semantics { contentDescription = words }, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (here) 1f else 0.38f))
}

/** What can be done with the works [ids] ([r] the one under the pointer): the right mouse button's list. */
@Composable
internal fun RowMenu(store: Store, shown: List<Row>, ids: Set<String>, r: Row?, close: () -> Unit, selection: EuSelection<String>, open: (Page) -> Unit, ask: (Ask) -> Unit) {
    val c = MaterialTheme.colorScheme
    EuMenu(true, close) {
        @Composable fun m(words: String, act: () -> Unit) = EuMenuItem(text = { EuLabel(words) }, onClick = { close(); act() })
        val works = shown.filter { it.id in ids }.map { it.work }; val here = (store.place as? Place.In)?.folder?.takeIf { store.arrangement.folder(it)?.find == null }
        val file = r?.takeIf { ids.size == 1 }?.let { store.mainFile(it) }
        if (file != null) {
            // as the button on the work, Enter and a double click: in the reader here where it can be read here, and outside as the second way
            m(if (file.pdf) "Open the PDF" else "Open the file") { r?.let { store.openFile(it.id, file, open) } }
            if (store.readsHere(file)) m("Open outside") { store.openOwn(file) }
            if (!store.side.phone && store.whyAway(file) == null) m("Show in its folder") { store.side.showInFolder(file.path) }
        }
        val web = r?.takeIf { ids.size == 1 }?.work?.let { w -> if (w.doi.isNotEmpty()) "https://doi.org/${w.doi}" else w.url }?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        if (web != null) m("Open in the browser") { store.side.open(web) }
        if (file != null || web != null) HorizontalDivider()
        m("Copy the citation") { store.copyCitation(works) }; if (ids.size <= 40) m("Cite with pages or other words…") { open(Page.Cite(shown.filter { it.id in ids }.map { it.id })) }; m(if (ids.size == 1) "Copy the entry" else "Copy as a list") { store.copyList(works) }
        if (!store.side.phone) { val held = shown.filter { it.id in ids }; val n = held.count { h -> store.mainFile(h)?.let { it.pdf && it.path !in store.away } == true }
            if (n > 0) m(if (n == 1) "Copy the PDF" else "Copy $n PDFs") { store.copyPdfs(held) } }
        m("Folders…") { ask(Ask.Folders(ids)) }
        if (here != null) { m("Move to…") { ask(Ask.MoveTo(ids, here)) }; m("Take out of this folder") { store.unfile(ids, here) } }
        m("Tags…") { ask(Ask.Tags(ids)) }
        if (ids.size == 1 && r != null) { m("Add a note…") { store.noting = Store.Noting(r.id, com.eumeter.eureferences.Note("", "")) }; m("Edit") { open(Page.Edit(r.id)) }; m("Select this, to pick more") { selection.toggle(r.id) } }
        if (store.side.records.isNotEmpty() && ids.size <= 40) m("Check online…") { open(Page.Online(shown.filter { it.id in ids }.map { it.id })) }
        m("Export…") { ask(Ask.Export(ids, null)) }
        HorizontalDivider(); EuMenuItem(text = { EuLabel("Delete…", color = c.error) }, onClick = { close(); ask(Ask.Delete(ids)) })
    }
}

/** Somewhere a drag can be let go: [hover] hears where it is over this (in the window, null once it has left), [works] takes works of this window (and whether Shift moves them), [files] files from another program. */
internal class DropSpot(val hover: (Offset?) -> Unit = {}, val works: ((Set<String>, Boolean) -> Boolean)? = null, val files: ((List<File>, Offset) -> Boolean)? = null)
