package com.eumeter.eureferences.shared

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row as LayoutRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FormatListBulleted
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.CircularProgressIndicator
import com.eumeter.look.EuMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed as ctrlHeld
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.eubooks.core.PdfMark
import com.eumeter.eubooks.core.PdfSource
import com.eumeter.eureferences.CslHand
import com.eumeter.eureferences.Letter
import com.eumeter.eureferences.Linked
import com.eumeter.eureferences.Mark
import com.eumeter.eureferences.MarkFile
import com.eumeter.eureferences.PageLabel
import com.eumeter.eureferences.PageText
import com.eumeter.look.EuConfirm
import com.eumeter.look.EuIconAction
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuMenuItem
import com.eumeter.look.EuOutlinedTextField
import com.eumeter.look.EuTopBar
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import kotlinx.coroutines.launch
import androidx.compose.foundation.gestures.scrollBy
import kotlin.math.abs

/**
 * A PDF OPEN TO READ (docs/EUREFERENCES.md "Reading a PDF"). The pages, their letters and the outline come from the
 * family's own PDF reading, eubooks' ([PdfSource]); nothing here draws a PDF. The file is touched on one thread of its
 * own ([aside]), what the screen reads is set on the window's ([ui]). What the person marks goes to `annotations.json`
 * through the [store]; the PDF itself is never written.
 */
class Reading internal constructor(private val store: Store, val id: String, val linked: Linked, private val source: PdfSource, private val aside: Executor, private val ui: Executor) {
    enum class Tool { SELECT, AREA, NOTE }
    class Sel(val page: Int, val a: Int, val b: Int, val boxes: List<List<Float>>, val text: String)
    class Hit(val page: Int, val boxes: List<List<Float>>, val around: String)
    class Jump(val page: Int, val y: Float)

    val key: String = MarkFile.key(linked)
    val count: Int = source.pageCount
    var outline by mutableStateOf<List<PdfMark>>(emptyList()); private set
    /** Each page's width and height in points, once it was read. */
    val shapes = mutableStateMapOf<Int, Pair<Float, Float>>()
    val pictures = mutableStateMapOf<Int, ImageBitmap>()
    val texts = mutableStateMapOf<Int, PageText>()
    private val drawn = HashMap<Int, Int>(); private val asked = HashMap<Int, Int>()
    var marks by mutableStateOf<List<Mark>>(emptyList()); private set
    /** 1 fills the width there is. */
    var zoom by mutableStateOf(1f); private set
    var tool by mutableStateOf(Tool.SELECT)
    var selection by mutableStateOf<Sel?>(null)
    var editing by mutableStateOf<Mark?>(null)
    var query by mutableStateOf(""); private set
    var hits by mutableStateOf<List<Hit>>(emptyList()); private set
    var hitAt by mutableStateOf(-1); private set
    var searching by mutableStateOf(false); private set
    var jump by mutableStateOf<Jump?>(null)
    /** The first page that shows. */
    var page by mutableStateOf(store.kept(place()).toIntOrNull()?.coerceIn(0, (count - 1).coerceAtLeast(0)) ?: 0); private set
    @Volatile private var near = page
    @Volatile private var closed = false
    @Volatile private var finding = 0

    init {
        store.marks(id, key) { marks = it }
        aside.execute { val o = runCatching { source.outline }.getOrDefault(emptyList()); ui.execute { outline = o } }
    }
    private fun place() = "read." + Integer.toHexString((id + "\n" + key).hashCode())

    /** The number printed on page [i], as far as the work's own pages tell; else the page counted from 1. */
    fun label(i: Int): String = PageLabel.of(store.row(id)?.work?.pages.orEmpty(), i, count)
    fun label(m: Mark): String = m.label.ifEmpty { label(m.page) }

    fun at(i: Int) { page = i; near = i }
    fun go(p: Int, y: Float = 0f) { jump = Jump(p.coerceIn(0, (count - 1).coerceAtLeast(0)), y) }
    fun zoomBy(f: Float) { zoom = (zoom * f).coerceIn(0.5f, 5f) }
    fun fit() { zoom = 1f }

    // ── the keyboard ─────────────────────────────────────────────────────

    /** The row that finds is open; [findAsked] counts each asking, so the keyboard goes to its field again. */
    var findOpen by mutableStateOf(false); private set
    var findAsked by mutableStateOf(0); private set
    fun find(open: Boolean) { findOpen = open; if (open) findAsked++ else search("") }
    /** "Go to a page" is asked. */
    var goOpen by mutableStateOf(false)
    /** Whether [typed] names a page of this file, counted from 1: the button and Enter ask the same. */
    fun pageTyped(typed: String): Int? = typed.toIntOrNull()?.takeIf { it in 1..count }
    /** Set by the pages while they show: moves them by parts of what is seen, down and across. */
    internal var scroller: ((down: Float, across: Float) -> Unit)? = null
    /** The field that finds is being typed in: Space and the letters are its own. */
    internal var typing = false
    /**
     * THE READER'S KEYS, as every reader of pages has them (and as eubooks' PDF reader does, eubooks/…/shared/PdfReader.kt):
     * Page Down, Space and the arrows move the pages, Home and End are the first and last page, Ctrl+F finds, Ctrl+G asks
     * for a page, Ctrl with + - 0 is the size. Heard from the pages, which have the keyboard when the file opens, and
     * from the window when nothing has it ([windowKey]). A field being typed in answers its own keys first.
     */
    fun key(e: KeyEvent): Boolean {
        if (e.type != KeyEventType.KeyDown || e.isAltPressed || editing != null || goOpen) return false
        val ctrl = e.isCtrlPressed || e.isMetaPressed
        if (ctrl) return when (e.key) {
            Key.F -> { find(true); true }
            Key.G -> { goOpen = true; true }
            Key.Equals, Key.Plus, Key.NumPadAdd -> { zoomBy(1.25f); true }
            Key.Minus, Key.NumPadSubtract -> { zoomBy(1 / 1.25f); true }
            Key.Zero, Key.NumPad0 -> { fit(); true }
            Key.MoveHome -> { go(0); true }
            Key.MoveEnd -> { go(count - 1); true }
            else -> false
        }
        val s = scroller
        if (typing) return when (e.key) { Key.PageDown -> { s?.invoke(0.9f, 0f); true }; Key.PageUp -> { s?.invoke(-0.9f, 0f); true }; else -> false }
        return when (e.key) {
            Key.PageDown -> { s?.invoke(0.9f, 0f); true }
            Key.PageUp -> { s?.invoke(-0.9f, 0f); true }
            Key.Spacebar -> { s?.invoke(if (e.isShiftPressed) -0.9f else 0.9f, 0f); true }
            Key.DirectionDown -> { s?.invoke(0.12f, 0f); true }
            Key.DirectionUp -> { s?.invoke(-0.12f, 0f); true }
            // sideways: across a page that is wider than the room, else the page before and the next
            Key.DirectionRight -> { if (zoom > 1f) s?.invoke(0f, 0.2f) else go(page + 1); true }
            Key.DirectionLeft -> { if (zoom > 1f) s?.invoke(0f, -0.2f) else go(page - 1); true }
            Key.MoveHome -> { go(0); true }
            Key.MoveEnd -> { go(count - 1); true }
            else -> false
        }
    }

    /** Page [i] is on the screen [px] wide: it is drawn that wide, and its letters read, unless that was done. */
    fun want(i: Int, px: Int) {
        val w = px.coerceIn(200, if (store.side.phone) 2400 else 3200)
        if (drawn[i] == w || asked[i] == w) return
        asked[i] = w; val read = i !in texts
        aside.execute {
            if (closed || abs(i - near) > 8) { ui.execute { asked.remove(i) }; return@execute }
            val t = if (read) runCatching { source.page(i) }.getOrNull()?.let { p -> PageText(p.width, p.height, p.glyphs.map { Letter(it.text, it.x, it.y, it.w, it.size) }) } else null
            val pic = runCatching { source.picture(i, w) }.getOrNull()?.let { store.side.picture(it) }
            ui.execute {
                asked.remove(i)
                if (t != null) { texts[i] = t; shapes[i] = t.width to t.height }
                if (pic != null) { pictures[i] = pic; drawn[i] = w }
                // pages far from the one that shows are let go
                for (k in pictures.keys.toList()) if (abs(k - page) > 6) { pictures.remove(k); drawn.remove(k); texts.remove(k) }
            }
        }
    }

    // ── selecting, and marking ───────────────────────────────────────────

    /** Where the drag began: one letter, or the first and last of the word that was held. */
    private var from = -1; private var fromEnd = -1
    /** A drag begins at a point of page [p] (in points); [word]: the whole word under it is taken at once. */
    fun selectFrom(p: Int, x: Float, y: Float, word: Boolean = false) {
        val t = texts[p]; val i = t?.at(x, y) ?: -1
        if (t == null || i < 0 || !t.on(x, y)) { from = -1; selection = null; return }
        if (word) { val (a, b) = t.word(i); from = a; fromEnd = b; selection = Sel(p, a, b, t.boxes(a, b), t.words(a, b)) } else { from = i; fromEnd = i; selection = null }
    }
    fun selectTo(p: Int, x: Float, y: Float) {
        val t = texts[p] ?: return; if (from < 0) return; val to = t.at(x, y); if (to < 0) return
        val a = minOf(from, to); val b = maxOf(fromEnd, to)
        selection = Sel(p, a, b, t.boxes(a, b), t.words(a, b))
    }
    fun word(p: Int, x: Float, y: Float) { val t = texts[p] ?: return; if (!t.on(x, y)) return; val (a, b) = t.word(t.at(x, y)); selection = Sel(p, a, b, t.boxes(a, b), t.words(a, b)) }

    /** A press on page [p]: the mark under it opens, else what was selected is let go. */
    fun tap(p: Int, x: Float, y: Float) {
        val h = shapes[p]?.second ?: return
        val m = marks.lastOrNull { it.page == p && it.boxes(h).any { r -> x >= r[0] - 2 && x <= r[0] + r[2] + 2 && y >= r[1] - 2 && y <= r[1] + r[3] + 2 } }
        if (m != null) { selection = null; editing = m } else selection = null
    }

    private fun fresh(kind: String, p: Int, rects: List<List<Float>>, text: String, colour: String, comment: String = ""): Mark {
        val now = store.stamp()
        return Mark(generateSequence { "m-" + java.util.UUID.randomUUID().toString().take(8) }.first { i -> marks.none { it.id == i } }, kind, p, rects, text, comment, colour, now, now, label(p))
    }
    private fun gone(m: Mark) { marks = marks.filter { it.id != m.id }; store.dropMark(id, key, m.id); if (editing?.id == m.id) editing = null }
    private fun put(m: Mark) { marks = (if (marks.any { it.id == m.id }) marks.map { if (it.id == m.id) m else it } else marks + m).sortedWith(compareBy({ it.page }, { it.boxes(shapes[it.page]?.second ?: 0f).firstOrNull()?.get(1) ?: 0f })); store.keepMark(id, key, m) }

    /** What is selected becomes a highlight; [then] gets it (to write about it at once). */
    fun highlight(colour: String = lastColour, then: (Mark) -> Unit = {}) {
        val s = selection ?: return; if (s.boxes.isEmpty()) return
        lastColour = colour; val m = fresh("highlight", s.page, s.boxes, s.text, colour); put(m); selection = null; then(m)
        // (no word for it: the highlight is there to be seen; the keyboard's Undo takes it off again)
        store.chips.keep("The highlight on page ${label(m)}") { gone(m) }
    }
    var lastColour by mutableStateOf(store.kept("read.colour").ifEmpty { Mark.YELLOW }); private set
    fun area(p: Int, x: Float, y: Float, w: Float, h: Float) { tool = Tool.SELECT; if (w < 6 || h < 6) return; val m = fresh("area", p, listOf(listOf(x, y, w, h)), "", lastColour); put(m); editing = m; store.chips.keep("The area marked on page ${label(m)}") { gone(m) } }
    fun noteAt(p: Int, x: Float, y: Float) { tool = Tool.SELECT; val m = fresh("note", p, listOf(listOf(x - 7, y - 7, 14f, 14f)), "", lastColour); put(m); editing = m; store.chips.keep("The note put on page ${label(m)}") { gone(m) } }
    fun change(m: Mark, comment: String, colour: String) { if (m.theirs) return; if (colour != m.colour) lastColour = colour; if (comment.trim() == m.comment && colour == m.colour) return
        val next = m.copy(comment = comment.trim(), colour = colour, changed = store.stamp())
        store.keepComment(id, key, m, next) { other -> store.marks(id, key) { marks = it }; if (other != null) { editing = other; store.commenting = Store.Commenting(id, linked.path, m.id, next.comment, m.comment); clash = other } else store.chips.keep("The change to the mark on page ${label(m)}") { put(m) } } }
    /** The mark as another device wrote on it while something was being written here: both are shown. */
    var clash by mutableStateOf<Mark?>(null)
    fun delete(m: Mark) {
        if (m.theirs) return
        marks = marks.filter { it.id != m.id }; store.dropMark(id, key, m.id)
        store.chips.offer("Mark deleted") { put(m) }
    }

    /** Words with where they stand, "“…” (Okafor et al., 2019, p. 51)", ready to paste, in the style that is chosen. */
    fun copyQuote(text: String, p: Int, label: String = label(p)) {
        val r = store.row(id) ?: return store.copy(text, "Quotation")
        val c = store.cited(listOf(CslHand.Said(r.work, place = label)))
        fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        store.side.copy("“$text” ${c.text}".trim(), "“${esc(text)}” ${c.html()}"); store.chips.say("Quotation copied with its citation")
    }
    /** Every mark with words or a comment, as one note on the work. */
    fun marksToNote() {
        val text = MarkFile.asNote(marks) { label(it) }
        if (text.isBlank()) store.chips.say("There is nothing marked with words yet") else { store.note(id, null, "From ${linked.name}\n\n$text"); store.chips.say("Kept as a note on this work") }
    }

    // ── finding ──────────────────────────────────────────────────────────

    fun search(q: String) {
        query = q.trim(); val turn = ++finding; hits = emptyList(); hitAt = -1
        if (query.isEmpty()) { searching = false; return }
        searching = true; letters = 0; step(turn, 0, query, ArrayList())
    }
    /** The file was read through and has no letters at all: a scan, pictures of pages. */
    var wordless by mutableStateOf(false); private set
    @Volatile private var letters = 0L
    private fun step(turn: Int, p: Int, q: String, found: ArrayList<Hit>): Unit = aside.execute {
        if (closed || turn != finding) return@execute
        val end = minOf(count, p + 4)
        for (i in p until end) {
            val t = runCatching { source.page(i) }.getOrNull()?.let { x -> PageText(x.width, x.height, x.glyphs.map { Letter(it.text, it.x, it.y, it.w, it.size) }) } ?: continue
            letters += t.letters.size
            for (h in t.find(q)) found += Hit(i, t.boxes(h.first, h.second), t.around(h))
        }
        val now = ArrayList(found)
        ui.execute {
            if (turn != finding) return@execute
            hits = now
            if (end < count) step(turn, end, q, found) else { searching = false; wordless = letters == 0L; if (now.isNotEmpty()) show(now.indexOfFirst { it.page >= page }.coerceAtLeast(0)) }
        }
    }
    fun show(i: Int) { if (hits.isEmpty()) return; hitAt = ((i % hits.size) + hits.size) % hits.size; val h = hits[hitAt]; go(h.page, (h.boxes.firstOrNull()?.get(1) ?: 0f)) }

    fun close() {
        closed = true; finding++
        store.keep(place(), page.toString()); store.keep("read.colour", lastColour)
        aside.execute { runCatching { source.close() }; (aside as? ExecutorService)?.shutdown() }
    }
}

// ── the screen ───────────────────────────────────────────────────────────

@Composable
internal fun ReaderScreen(store: Store, p: Page.Read, back: () -> Unit) {
    val r = store.reading
    var panel by remember { mutableStateOf(false) }; var more by remember { mutableStateOf(false) }
    val finding = r?.findOpen == true; val goTo = r?.goOpen == true
    // Escape: the field that finds is emptied first (its own), then the row is closed, and only then the reader is left
    if (finding) { val backs = LocalBacks.current; if (com.eumeter.look.EuDesk.active || backs == null) com.eumeter.look.EuClosesOnBack { r?.find(false) } else backs.Register(true) { r?.find(false) } }
    Column(Modifier.fillMaxSize().onKeyEvent { e -> r?.key(e) == true }) {
        EuTopBar(r?.linked?.name ?: "Reading", back) {
            if (r != null) {
                // (where the reading stands is no news: the text's own tone, as every figure that only says where one is)
                TextButton({ r.goOpen = true }, contentPadding = PaddingValues(horizontal = 8.dp), colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)) { EuLabel("${r.page + 1} of ${r.count}") }
                EuIconAction(EuIcons.Search, "Find in this file", { r.find(!finding) }, tooltip = tip(store))
                EuIconAction(Icons.Outlined.FormatListBulleted, "Contents and marks", { panel = !panel }, tooltip = tip(store))
                if (!store.side.phone) { EuIconAction(Icons.Outlined.Remove, "Smaller", { r.zoomBy(1 / 1.25f) }, tooltip = tip(store))
                    // (the size it is at, where it is changed; pressed, the width is fitted again)
                    if (r.zoom != 1f) TextButton({ r.fit() }, contentPadding = PaddingValues(horizontal = 4.dp), colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)) { EuLabel("${(r.zoom * 100).toInt()}%") }
                    EuIconAction(EuIcons.Add, "Larger", { r.zoomBy(1.25f) }, tooltip = tip(store)) }
                Box {
                    EuIconAction(EuIcons.More, "More", { more = true }, tooltip = tip(store))
                    EuMenu(more, { more = false }) {
                        @Composable fun m(words: String, act: () -> Unit) = EuMenuItem(text = { EuLabel(words) }, onClick = { more = false; act() })
                        m("Mark an area of a page") { r.selection = null; r.tool = Reading.Tool.AREA }
                        m("Put a note on a page") { r.selection = null; r.tool = Reading.Tool.NOTE }
                        m("Copy the marks into a note") { r.marksToNote() }
                        HorizontalDivider()
                        if (store.side.phone) { m("Larger") { r.zoomBy(1.25f) }; m("Smaller") { r.zoomBy(1 / 1.25f) } }
                        m("Fit the width") { r.fit() }
                        m("Go to a page…") { r.goOpen = true }
                        HorizontalDivider()
                        m("Open with my default program") { if (!store.side.openFile(r.linked.path)) store.chips.say("It is not there any more: ${r.linked.path}") }
                    }
                }
            }
        }
        Now(store, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        if (r == null) return@Column
        if (finding) FindRow(store, r) { r.find(false) }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val narrow = maxWidth < 720.dp
            if (panel && narrow) Panel(store, r, Modifier.fillMaxSize()) { panel = false }
            else LayoutRow(Modifier.fillMaxSize()) {
                if (panel) { Panel(store, r, Modifier.width(300.dp).fillMaxHeight(), null); VerticalDivider() }
                Pages(store, r, Modifier.weight(1f).fillMaxHeight())
            }
        }
        Below(store, r)
    }
    // half a comment from before the program ended: its mark is open again
    if (r != null) LaunchedEffect(r, r.marks) { val h = store.commenting; if (h != null && r.editing == null && h.work == r.id && h.path == r.linked.path) r.marks.firstOrNull { it.id == h.mark }?.let { r.editing = it } }
    r?.editing?.let { m -> MarkAsk(store, r, m) }
    if (goTo && r != null) {
        // (the button and Enter ask the same: a number that is no page of the file goes nowhere, and the ask stays)
        var n by remember { mutableStateOf("") }; val go = { r.pageTyped(n)?.let { r.go(it - 1); r.goOpen = false }; Unit }
        Small("Go to a page", "Go", go, { r.goOpen = false }, enabled = r.pageTyped(n) != null) { Line(n, { x -> n = x.filter { it.isDigit() }.take(6) }, "Page, 1 to ${r.count}", go); Quiet(if (n.isNotEmpty() && r.pageTyped(n) == null) (if (r.count == 1) "This file has 1 page." else "This file has ${r.count} pages.") else "Counted from the first page of the file.") }
    }
}

/** How long after the last letter the reader looks for what was typed, in ms. */
internal const val FIND_PAUSE = 350L

@Composable
private fun FindRow(store: Store, r: Reading, close: () -> Unit) {
    var q by remember { mutableStateOf(r.query) }
    LayoutRow(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        // found as it is typed, a moment after the last letter (Jim, 2026-12-25); Enter is the next one, as the arrow beside it
        LaunchedEffect(q) { if (q.trim() != r.query) { kotlinx.coroutines.delay(FIND_PAUSE); r.search(q) } }
        val focus = remember { FocusRequester() }
        LaunchedEffect(r.findAsked) { runCatching { focus.requestFocus() } }
        androidx.compose.runtime.DisposableEffect(r) { onDispose { r.typing = false } }
        FindField(q, { q = it }, "Find in this file", Modifier.weight(1f).focusRequester(focus).onFocusChanged { r.typing = it.hasFocus }.testTag("line"), first = false, onEnter = { if (q.trim() != r.query) r.search(q) else if (r.hits.isNotEmpty()) r.show(r.hitAt + 1) })
        Spacer(Modifier.width(8.dp))
        Quiet(when { r.searching -> "Looking… ${r.hits.size}"; r.query.isEmpty() -> ""; r.hits.isEmpty() -> if (r.wordless) "A scanned file has no words to find" else "Not in this file"; else -> "${r.hitAt + 1} of ${r.hits.size}" })
        EuIconAction(EuIcons.Previous, "The one before", { r.show(r.hitAt - 1) }, enabled = r.hits.isNotEmpty(), tooltip = tip(store))
        EuIconAction(EuIcons.Next, "The next", { if (q.trim() != r.query) r.search(q) else r.show(r.hitAt + 1) }, tooltip = tip(store))
        EuIconAction(EuIcons.Close, "Stop finding", close, tooltip = tip(store))
    }
    HorizontalDivider()
}

/** The pages one under the other, as wide as the room there is times the zoom. */
@Composable
private fun Pages(store: Store, r: Reading, modifier: Modifier) {
    val state = rememberLazyListState(r.page); val density = LocalDensity.current; val across = rememberScrollState()
    LaunchedEffect(state) { snapshotFlow { state.firstVisibleItemIndex }.collect { r.at(it) } }
    // The pages have the keyboard when the file opens, after a press on them, and again when the row that finds closes.
    val focus = remember { FocusRequester() }; val scope = androidx.compose.runtime.rememberCoroutineScope()
    LaunchedEffect(r, r.findOpen) { if (!r.findOpen) for (i in 0 until 60) { if (runCatching { focus.requestFocus() }.isSuccess) break; androidx.compose.runtime.withFrameNanos { } } }
    androidx.compose.runtime.DisposableEffect(r) {
        r.scroller = { down, over -> scope.launch { if (down != 0f) state.scrollBy(down * state.layoutInfo.viewportSize.height); if (over != 0f) across.scrollBy(over * across.viewportSize) } }
        onDispose { r.scroller = null } }
    BoxWithConstraints(modifier.background(MaterialTheme.colorScheme.surfaceVariant).focusRequester(focus).focusable()
        .pointerInput(Unit) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(PointerEventPass.Initial); if (e.type == PointerEventType.Press) runCatching { focus.requestFocus() } } } }) {
        val view = constraints.maxWidth; val w = (view * r.zoom).toInt().coerceAtLeast(100)
        LaunchedEffect(r.jump) { r.jump?.let { j -> val k = r.shapes[j.page]?.let { w / it.first } ?: (w / 595f); state.scrollToItem(j.page, (j.y * k - 60 * density.density).toInt().coerceAtLeast(0)); r.jump = null } }
        Box(Modifier.fillMaxSize().horizontalScroll(across, enabled = r.zoom > 1f)
            // two fingers, or the wheel with Ctrl held: larger and smaller
            .pointerInput(r) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                do { val e = awaitPointerEvent(PointerEventPass.Initial); if (e.changes.count { it.pressed } >= 2) { val z = e.calculateZoom(); if (z != 1f) r.zoomBy(z); e.changes.forEach { it.consume() } } } while (e.changes.any { it.pressed }) } }
            .pointerInput(r) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(PointerEventPass.Initial); if (e.type == PointerEventType.Scroll && e.keyboardModifiers.ctrlHeld) { val d = e.changes.firstOrNull()?.scrollDelta?.y ?: 0f; if (d != 0f) r.zoomBy(if (d < 0) 1.1f else 1 / 1.1f); e.changes.forEach { it.consume() } } } } },
            contentAlignment = Alignment.TopCenter) {
            LazyColumn(Modifier.width(with(density) { w.toDp() }).fillMaxHeight().testTag("pages"), state, verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                items(r.count, key = { it }) { i -> PageBox(store, r, i, w) }
            }
        }
        SideBar(state)
        // (a page wider than the room: the bar that says where across it one is, and moves it)
        if (r.zoom > 1f) AcrossBar(across)
    }
}

@Composable
private fun PageBox(store: Store, r: Reading, i: Int, w: Int) {
    val shape = r.shapes[i]; val first = r.shapes.values.firstOrNull()
    val ratio = (shape ?: first)?.let { it.first / it.second } ?: 0.707f
    val pic = r.pictures[i]
    // while it is being pinched the size changes many times: drawn once it rests
    LaunchedEffect(i, w) { if (r.pictures[i] != null) kotlinx.coroutines.delay(220); r.want(i, w) }
    var held by remember { mutableStateOf<Pair<Offset, Offset>?>(null) }
    val tool = r.tool; val phone = store.side.phone; val accent = MaterialTheme.colorScheme.primary
    // where the finger or the mouse went down: a drag is only known for one a few points later
    val down = remember { arrayOf(Offset.Zero) }
    Box(Modifier.fillMaxWidth().aspectRatio(ratio).background(Color.White).testTag("page$i")
        .pointerInput(i) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(PointerEventPass.Initial); if (e.type == PointerEventType.Press) e.changes.firstOrNull()?.let { down[0] = it.position } } } }
        .pointerInput(i, tool, shape) {
            val pw = shape?.first ?: return@pointerInput; val k = size.width / pw
            when (tool) {
                Reading.Tool.AREA -> detectDragGestures(onDragStart = { held = down[0] to it }, onDragCancel = { held = null }, onDragEnd = { held?.let { (a, b) -> r.area(i, minOf(a.x, b.x) / k, minOf(a.y, b.y) / k, abs(a.x - b.x) / k, abs(a.y - b.y) / k) }; held = null }) { ch, _ -> ch.consume(); held = held?.first?.let { it to ch.position } }
                Reading.Tool.NOTE -> detectTapGestures { r.noteAt(i, it.x / k, it.y / k) }
                Reading.Tool.SELECT -> if (phone) detectDragGesturesAfterLongPress(onDragStart = { r.selectFrom(i, it.x / k, it.y / k, word = true) }) { ch, _ -> ch.consume(); r.selectTo(i, ch.position.x / k, ch.position.y / k) }
                    else detectDragGestures(onDragStart = { r.selectFrom(i, down[0].x / k, down[0].y / k) }) { ch, _ -> ch.consume(); r.selectTo(i, ch.position.x / k, ch.position.y / k) }
            }
        }
        .pointerInput(i, tool, shape) { val pw = shape?.first ?: return@pointerInput; val k = size.width / pw; if (tool == Reading.Tool.SELECT) detectTapGestures(onDoubleTap = { r.word(i, it.x / k, it.y / k) }) { r.tap(i, it.x / k, it.y / k) } }) {
        if (pic != null) Image(pic, "Page ${i + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) else LayoutRow(Modifier.align(Alignment.TopCenter).padding(top = 40.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // (at the top of the page, where it is seen however tall the page is: the first file opened on a computer waits some seconds while the fonts on it are listed)
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color(0xFF6B6B6B)); Text("Drawing the page…", color = Color(0xFF5A5A5A), style = MaterialTheme.typography.bodyMedium) }
        val marks = r.marks; val sel = r.selection; val hits = r.hits; val at = r.hitAt
        Canvas(Modifier.fillMaxSize()) {
            val (pw, ph) = shape ?: return@Canvas; val k = size.width / pw
            fun box(b: List<Float>) = Offset(b[0] * k, b[1] * k) to Size(b[2] * k, b[3] * k)
            for (m in marks) if (m.page == i) { val c = colour(m.colour) ?: Color(0xFFE0B020)
                for (b in m.boxes(ph)) { val (o, s) = box(b)
                    when (m.kind) {
                        "area" -> { drawRect(c.copy(alpha = 0.10f), o, s); drawRect(c, o, s, style = Stroke(2.dp.toPx())) }
                        "underline" -> drawRect(c, Offset(o.x, o.y + s.height - 1.5.dp.toPx()), Size(s.width, 1.5.dp.toPx()))
                        "note" -> { val e = maxOf(s.width, 14f * k); drawRoundRect(c, o, Size(e, e), CornerRadius(e * 0.2f)); drawRoundRect(Color.Black.copy(alpha = 0.45f), o, Size(e, e), CornerRadius(e * 0.2f), style = Stroke(1.dp.toPx())) }
                        else -> { drawRect(c.copy(alpha = 0.38f), o, s); if (m.comment.isNotEmpty()) drawRect(c, Offset(o.x, o.y + s.height - 1.5.dp.toPx()), Size(s.width, 1.5.dp.toPx())) }
                    } } }
            for ((n, h) in hits.withIndex()) if (h.page == i) for (b in h.boxes) { val (o, s) = box(b); drawRect(accent.copy(alpha = if (n == at) 0.45f else 0.20f), o, s); if (n == at) drawRect(accent, o, s, style = Stroke(1.5.dp.toPx())) }
            if (sel != null && sel.page == i) for (b in sel.boxes) { val (o, s) = box(b); drawRect(Color(0xFF3B7BD8).copy(alpha = 0.30f), o, s) }
            held?.let { (a, b) -> drawRect(accent, Offset(minOf(a.x, b.x), minOf(a.y, b.y)), Size(abs(a.x - b.x), abs(a.y - b.y)), style = Stroke(2.dp.toPx())) }
        }
    }
}

/** Under the pages: what can be done with what is selected, or what the tool in hand waits for. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Below(store: Store, r: Reading) {
    val s = r.selection; val tool = r.tool
    if (s == null && tool == Reading.Tool.SELECT) return
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 6.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (s == null) LayoutRow(verticalAlignment = Alignment.CenterVertically) {
                Quiet(if (tool == Reading.Tool.AREA) "Drag over the part of the page to mark." else "Press where the note goes.", Modifier.weight(1f)); TextButton({ r.tool = Reading.Tool.SELECT }) { EuLabel("Cancel") }
            } else {
                SelectionContainer { Text(s.text.ifEmpty { "(nothing to read here)" }, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.Center) {
                    for (c in Mark.COLOURS) Box(Modifier.size(if (store.side.phone) 44.dp else 34.dp).clickable(onClickLabel = "Highlight") { r.highlight(c) }, contentAlignment = Alignment.Center) { Box(Modifier.size(if (c == r.lastColour) 22.dp else 16.dp).background(colour(c)!!, CircleShape)) }
                    TextButton({ r.highlight() }) { EuLabel("Highlight") }
                    TextButton({ r.highlight { r.editing = it } }) { EuLabel("Highlight and write") }
                    TextButton({ store.copy(s.text, "Words") }) { EuLabel("Copy") }
                    TextButton({ r.copyQuote(s.text, s.page) }) { EuLabel("Copy with citation") }
                    TextButton({ r.selection = null }) { EuLabel("Cancel") }
                }
            }
        }
    }
}

/** One mark: its words, what was written about it, its colour. Zotero's are only shown. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MarkAsk(store: Store, r: Reading, m: Mark) {
    var text by remember(m.id) { mutableStateOf(store.commenting?.takeIf { it.mark == m.id }?.text ?: m.comment) }; var leave by remember { mutableStateOf(false) }; var c by remember(m.id) { mutableStateOf(m.colour) }
    // half written before, and the mark was written on since: that is the same as when it happens while it is open
    val since = r.clash?.takeIf { it.id == m.id } ?: store.commenting?.takeIf { it.mark == m.id && it.was != m.comment && it.text != m.comment }?.let { m }
    val close = { r.editing = null; r.clash = null; store.commenting = null }
    val what = when (m.kind) { "area" -> "Area"; "note" -> "Note"; "underline" -> "Underlined"; else -> "Highlight" } + ", page ${r.label(m).ifEmpty { "${m.page + 1}" }}"
    Small(what, if (m.theirs) null else "Keep", { close(); r.change(m, text, c) }, { if (text != m.comment && !m.theirs) leave = true else close() }, dismiss = if (m.theirs) "Close" else "Cancel") {
        if (m.text.isNotBlank()) SelectionContainer { Text("“${m.text}”", style = MaterialTheme.typography.bodyMedium) }
        if (m.theirs) { if (m.comment.isNotBlank()) SelectionContainer { Text(m.comment, style = MaterialTheme.typography.bodyMedium) }; Quiet("Marked in Zotero. It is shown here and changed there.") }
        else {
            EuOutlinedTextField(text, { text = it; store.commenting = if (it == m.comment) null else Store.Commenting(r.id, r.linked.path, m.id, it, m.comment) }, Modifier.fillMaxWidth().heightIn(min = 96.dp).testTag("comment"), minLines = 3, maxLines = 12, label = { Text("What you think of it") })
            if (since != null) { Quiet("It was changed on another device while you wrote. It says there:"); SelectionContainer { Text(m.comment.ifEmpty { "(nothing)" }, style = MaterialTheme.typography.bodyMedium) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) { TextButton({ text = (m.comment + "\n\n" + text).trim(); r.clash = null; store.commenting = Store.Commenting(r.id, r.linked.path, m.id, text, m.comment) }) { EuLabel("Put both together") }; TextButton({ close() }) { EuLabel("Leave that one") }; Quiet("Keep writes yours in its place.") } }
            LayoutRow(verticalAlignment = Alignment.CenterVertically) { for (x in Mark.COLOURS) Box(Modifier.size(if (store.side.phone) 44.dp else 34.dp).clickable(onClickLabel = "Colour") { c = x }, contentAlignment = Alignment.Center) { Box(Modifier.size(if (x == c) 22.dp else 16.dp).background(colour(x)!!, CircleShape)) } }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (m.text.isNotBlank()) TextButton({ r.copyQuote(m.text, m.page, r.label(m)) }) { EuLabel("Copy with citation") }
            if (!m.theirs) TextButton({ close(); r.delete(m) }) { EuLabel("Delete", color = MaterialTheme.colorScheme.error) }
        }
    }
    if (leave) com.eumeter.look.EuConfirm("Leave without keeping what you typed?", "Leave", { leave = false; close() }, { leave = false }, destructive = true, dismiss = "Stay")
}

/** Beside the pages: the file's own contents, what was marked, what was found. */
@Composable
private fun Panel(store: Store, r: Reading, modifier: Modifier, onPick: (() -> Unit)?) {
    var tab by remember { mutableStateOf(if (r.hits.isNotEmpty()) 2 else if (r.outline.isEmpty() && r.marks.isNotEmpty()) 1 else 0) }
    val go: (Int, Float) -> Unit = { p, y -> r.go(p, y); onPick?.invoke() }
    Column(modifier) {
        LayoutRow(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            for ((i, n) in listOf("Contents", "Marks" + if (r.marks.isEmpty()) "" else " ${r.marks.size}", "Found" + if (r.hits.isEmpty()) "" else " ${r.hits.size}").withIndex())
                TextButton({ tab = i }) { EuLabel(n, color = if (tab == i) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) }
            Spacer(Modifier.weight(1f)); if (onPick != null) EuIconAction(EuIcons.Close, "Back to the pages", onPick)
        }
        HorizontalDivider()
        val state = rememberLazyListState()
        Box(Modifier.fillMaxSize()) {
            // (a heading, a mark's words, what was found: selected and copied as everything shown; a press on a row still goes there)
            QuietSelects(true) { LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(vertical = 6.dp)) {
                when (tab) {
                    0 -> { if (r.outline.isEmpty()) item { Quiet("This file has no table of contents of its own.", Modifier.padding(16.dp)) }
                        itemsIndexed(r.outline) { _, o -> LayoutRow(Modifier.fillMaxWidth().clickable { go(o.page, o.y ?: 0f) }.heightIn(min = if (store.side.phone) 44.dp else 30.dp).padding(start = (16 + 14 * o.depth).dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            // (whole, however long: a heading cut at two lines could not be told from the next one of the same beginning)
                            Box(Modifier.weight(1f), propagateMinConstraints = true) { SelectionContainer { Text(o.title, Modifier.padding(vertical = 4.dp), style = MaterialTheme.typography.bodyMedium) } }; Spacer(Modifier.width(8.dp)); Quiet(r.label(o.page).ifEmpty { "${o.page + 1}" }) } } }
                    1 -> { if (r.marks.isEmpty()) item { Quiet(if (store.side.phone) "Nothing is marked yet. Hold a word and drag to select, then Highlight." else "Nothing is marked yet. Drag over words to select them, then Highlight.", Modifier.padding(16.dp)) }
                        else item { TextButton({ r.marksToNote() }, Modifier.padding(horizontal = 8.dp)) { EuLabel("Copy them into a note") } }
                        items(r.marks, key = { it.id }) { m -> LayoutRow(Modifier.fillMaxWidth().clickable { go(m.page, m.boxes(r.shapes[m.page]?.second ?: 842f).firstOrNull()?.get(1) ?: 0f) }.padding(horizontal = 16.dp, vertical = 6.dp)) {
                            Box(Modifier.padding(top = 5.dp).size(10.dp).background(colour(m.colour) ?: Color.Gray, CircleShape)); Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                if (m.text.isNotBlank()) Text("“${m.text}”", style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                if (m.comment.isNotBlank()) Text(m.comment, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                Quiet(listOf(when (m.kind) { "area" -> "Area"; "note" -> "Note"; "underline" -> "Underlined"; else -> "" }, "page ${r.label(m).ifEmpty { "${m.page + 1}" }}", if (m.theirs) "from Zotero" else "").filter { it.isNotEmpty() }.dotted())
                            }
                            EuIconAction(EuIcons.Edit, if (m.theirs) "Read it" else "Change it", { r.editing = m }, Modifier.size(32.dp))
                        } } }
                    else -> { if (r.hits.isEmpty()) item { Quiet(if (r.searching) "Looking…" else if (r.query.isEmpty()) "Press the magnifier above, or Ctrl+F, and type: what is found is listed here as you type." else if (r.wordless) "This file has no words to find: it is a scan, pictures of its pages." else "“${r.query}” is not in this file.", Modifier.padding(16.dp)) }
                        itemsIndexed(r.hits) { n, h -> Column(Modifier.fillMaxWidth().background(if (n == r.hitAt) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent).clickable { r.show(n); onPick?.invoke() }.padding(horizontal = 16.dp, vertical = 6.dp)) {
                            Text(h.around, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis); Quiet("page ${r.label(h.page).ifEmpty { "${h.page + 1}" }}") } } }
                }
            } }
            SideBar(state)
        }
    }
}
