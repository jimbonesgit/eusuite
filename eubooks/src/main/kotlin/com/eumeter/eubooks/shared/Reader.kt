package com.eumeter.eubooks

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eumeter.eubooks.core.Anchor
import com.eumeter.eubooks.core.Book
import com.eumeter.eubooks.core.Picture
import com.eumeter.eubooks.core.PrintedPages
import com.eumeter.eubooks.core.Annotation
import com.eumeter.eubooks.core.Epub
import com.eumeter.eubooks.core.Kind
import com.eumeter.eubooks.core.Placement
import com.eumeter.look.EuIconAction
import com.eumeter.look.EuIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/** One open book: its pages per chapter (for the current page size and text size), laid out as needed. */
internal class OpenBook(val book: Book, val id: String, /** The same book set as text, whose places are what is kept; [book] itself unless a PDF's own pages are shown. */ val base: Book = book) {
    /** Pages that are pictures and nothing else: shown edge to edge, only the ones near the open one held. */
    val pictures = book is PrintedPages || book.fixed && book.chapters.let { c -> c.isNotEmpty() && (0 until minOf(c.size, 5)).all { i -> c[i].blocks.let { b -> b.isNotEmpty() && b.all { it is Picture } } } }
    private val printed get() = base !== book
    /** A place in the book's text → the printed page it is on, and back. */
    fun fromBase(c: Int, o: Int): Pair<Int, Int> = if (!printed) c.coerceIn(0, (book.chapters.size - 1).coerceAtLeast(0)) to o
        else ((base.pages.firstOrNull { it.chapter == c && it.offset == o } ?: base.pages.lastOrNull { it.chapter < c || it.chapter == c && it.offset <= o })?.label?.toIntOrNull()?.minus(1) ?: 0).coerceIn(0, (book.chapters.size - 1).coerceAtLeast(0)) to 0
    fun toBase(c: Int, o: Int): Pair<Int, Int> = if (!printed) c to o else base.pages.firstOrNull { it.label == "${c + 1}" }?.let { it.chapter to it.offset } ?: (0 to 0)
    /** The printed page a place is on, as the book numbers it; null when it has none. */
    fun pageLabel(c: Int, o: Int): String? = if (pictures) "${c + 1}" else book.pages.lastOrNull { it.chapter < c || it.chapter == c && it.offset <= o }?.label
    val pages = mutableStateMapOf<Int, ChapterPages>()
    var specKey: PageSpec? = null
    val lengths: IntArray by lazy { IntArray(book.chapters.size) { book.chapters[it].text.length } }
    val total: Int by lazy { lengths.sum().coerceAtLeast(1) }
    fun percent(ch: Int, off: Int): Int = ((lengths.take(ch).sum() + off).toLong() * 100 / total).toInt().coerceIn(0, 100)
    /**
     * HOW FAR A PAGE IS (2026-12-08, second pass): where it starts, but THE BOOK'S LAST PAGE IS 100%. A page
     * was only ever counted by its start, so a book read to its last page stood at 97% or so on the shelf and
     * in the reader for good: a figure that said "not finished" of a finished book.
     */
    fun percent(page: Page): Int {
        val lastOfChapter = pages[page.chapter]?.pages?.let { page.index >= it.lastIndex } ?: false
        val nothingAfter = (page.chapter + 1 until lengths.size).all { lengths[it] == 0 }
        return if (lastOfChapter && nothingAfter) 100 else percent(page.chapter, page.start)
    }
    val images = HashMap<String, androidx.compose.ui.graphics.ImageBitmap?>()
}

private data class Pos(val chapter: Int, val page: Int)

@Composable
fun ReaderScreen(shelved: Shelved, store: Store, at: Pair<Int, Int>? = null, onNotes: Boolean = false, onAbout: () -> Unit = {}, onClose: () -> Unit) {
    val host = LocalHost.current
    // A PDF IS ITS PAGES (PdfReader.kt): shown as its author made it, unless the person asked for its words as flowing text
    val pdfPrefs = remember { PdfPrefs.of(host.dataDir) }
    val pdfFile = remember(shelved) { pdfOf(shelved) }
    if (pdfFile != null && host.pdf != null && !pdfPrefs.flow(shelved.id)) { PdfReading(shelved, pdfFile, store, pdfPrefs, at, onNotes, onAbout, onClose); return }
    var opened by remember { mutableStateOf<OpenBook?>(null) }
    var failed by remember { mutableStateOf<String?>(null) }
    var own by remember { mutableStateOf(false) }
    var both by remember { mutableStateOf(false) }
    LaunchedEffect(shelved.id, own) {
        failed = null; opened = null
        runCatching { withContext(Dispatchers.IO) {
            val b = store.ready(shelved)
            b.trouble?.let { throw com.eumeter.eubooks.core.BookException(it) }
            val set = Epub.open(b.read!!); set.pages; set.toc   // the printed pages' numbers and the contents (made from headings where the book has none), read here and not while drawing
            if (b.pdf != null) PdfFlow.arrive(store, b.id, set)
            val pdf = b.pdf; val by = host.pdf
            both = !set.fixed && pdf != null && by != null
            val pages = if (pdf != null && by != null && (set.fixed || own)) PrintedPages(by.open(pdf)) else null
            OpenBook(pages ?: set, b.id, if (set.fixed || pages == null) pages ?: set else set)
        } }.onSuccess { opened = it }.onFailure { failed = it.message ?: "This book couldn't be opened." }
    }
    androidx.compose.runtime.DisposableEffect(opened) { val o = opened; onDispose { (o?.book as? PrintedPages)?.close() } }
    if (opened == null) host.Back(true, onClose)
    val ob = opened
    when {
        failed != null -> Box(Modifier.fillMaxSize().padding(24.dp), Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                SelectionContainer { Text(failed!!, color = MaterialTheme.colorScheme.onBackground) }
                Spacer(Modifier.height(12.dp)); FilledTonalButton(onClick = onClose) { Text("Back to the library") }
            }
        }
        ob == null -> Box(Modifier.fillMaxSize(), Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator()
                if (shelved.read == null) { Spacer(Modifier.height(16.dp)); Text("Making this book ready. A long PDF takes a minute, once.", Modifier.padding(horizontal = 24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
            }
        }
        else -> Box(Modifier.fillMaxSize()) { androidx.compose.runtime.key(ob) { Reading(ob, store, at, onNotes, onClose,
            ownPages = if (both) own else null, onOwnPages = { if (it) pdfPrefs.chooseFlow(shelved.id, false) }, moves = shelved.kind == com.eumeter.eubooks.core.BookKind.PDF, title = shelved.title, onAbout = onAbout) }
            if (both) FlowingNote(Modifier.align(Alignment.TopCenter)) { pdfPrefs.chooseFlow(shelved.id, false) }
            else if (ob.book.fixed && !ob.pictures) FixedPagesNote(Modifier.align(Alignment.TopCenter)) }
    }
}

@Composable
private fun Reading(ob: OpenBook, store: Store, at: Pair<Int, Int>?, onNotes: Boolean, close: () -> Unit,
    /** A PDF set as a book: whether its own pages are shown instead; null for any other book. */ ownPages: Boolean? = null, onOwnPages: (Boolean) -> Unit = {},
    /** Highlights are looked for by their words (core Refind): this book's text was made on this device. */ moves: Boolean = false,
    /** The book's name as the shelf shows it (the person's own correction included). */ title: String = ob.book.title, onAbout: () -> Unit = {}) {
    val host = LocalHost.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val fonts = LocalFontFamilyResolver.current
    val dir = LocalLayoutDirection.current
    // the book is laid out off the main thread with a measurer of its own; the foot's few words use a cached one
    val measurer = remember(fonts, density, dir) { TextMeasurer(fonts, density, dir, cacheSize = 0) }
    val footMeasurer = androidx.compose.ui.text.rememberTextMeasurer()
    val colors = MaterialTheme.colorScheme
    // the page's own paper and ink (View): eubooks' theme unless the person chose another
    val view = store.view
    val look = view.look(colors)
    val dark = look.paper.luminance() < 0.4f
    val faces = remember { host.typefaces() }
    // the screen while a book is open: kept on, and as bright as asked, only where the device lets its own window say so
    androidx.compose.runtime.DisposableEffect(view.keepAwake) { if (view.keepAwake) host.keepAwake(true); onDispose { host.keepAwake(false) } }
    androidx.compose.runtime.DisposableEffect(view.brightness) { if (host.ownsBrightness) host.brightness(view.brightness); onDispose { if (host.ownsBrightness) host.brightness(-1f) } }
    // the time and the battery in the margin are read once a minute, and only while they are shown
    var minute by remember { mutableStateOf(0) }
    LaunchedEffect(view.showClock, view.showBattery) { while (view.showClock || view.showBattery) { kotlinx.coroutines.delay(20_000); minute++ } }
    val battery = remember(minute, view.showBattery) { if (view.showBattery) host.battery() else null }
    // when each page was turned onward in this sitting: how long a page takes this reader, now
    val turnTimes = remember { ArrayList<Long>() }

    // where we are: this device's own place, never another's unasked
    val start = remember { store.myPlace(ob.id) }
    var pos by remember { mutableStateOf<Pos?>(null) }
    var pendingOffset by remember { mutableStateOf<Pair<Int, Int>?>((at ?: start?.let { it.chapter to it.offset })?.let { (c, o) -> ob.fromBase(c, o) } ?: (0 to 0)) }
    // The very place read at. Laying the book out again (the keyboard over Find, another text size, the phone turned) keeps THIS,
    // not the start of whichever page it fell on: that start lies a little earlier each time, so the book slipped back a page.
    var kept by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    // where the person was before a jump (a link, the contents, a search, the slider): one tap, or Back, returns there
    var cameFrom by remember { mutableStateOf(start?.takeIf { at != null && (it.chapter to it.offset) != at }?.let { ob.fromBase(it.chapter, it.offset) }) }
    var turnsSince by remember { mutableStateOf(0) }
    // THIS SITTING: pages turned onward and since when the book is open. Opening a book is not yet reading it (core Reading)
    var turnsOn by remember { mutableStateOf(0) }
    val openedAt = remember { System.currentTimeMillis() }
    remember(ob.id) { store.opened(ob.id) }
    fun turnedOn() { turnTimes += System.currentTimeMillis(); if (turnTimes.size > 40) turnTimes.removeAt(0); turnsOn++; if (com.eumeter.eubooks.core.Reading.counts(turnsOn, System.currentTimeMillis() - openedAt)) store.reading(ob.id) }
    // opened only to look at one place (a highlight found from the library): closed again without reading on, the place in the book stays what it was
    var looking by remember { mutableStateOf(at != null && start != null) }
    val finder = remember { com.eumeter.eubooks.core.BookFind(ob.base.chapters.indices.map { i -> { ob.base.chapters[i].text } }) }
    var words by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<com.eumeter.eubooks.core.BookFind.Hit?>(null) }
    // THE READER'S BAR: shown when a book opens and whenever the pointer moves, fading while one reads; a tap or a click
    // in the middle of the page shows it to stay ([pinned]) or puts it away
    var chrome by remember { mutableStateOf(true) }
    var pinned by remember { mutableStateOf(false) }
    var stir by remember { mutableStateOf(0) }
    // when the pointer's own movement last brought the bar: a click that follows at once means "the bar", so it stays
    val movedIn = remember { longArrayOf(0L) }
    var overBars by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf(!store.hinted) }
    var dragging by remember { mutableStateOf(false) }
    var removed by remember { mutableStateOf<List<Annotation>>(emptyList()) }
    var meaning by remember { mutableStateOf<Pair<String, String>?>(null) }
    var limit by remember { mutableStateOf<Dir?>(null) }
    var goingTo by remember { mutableStateOf(false) }
    var said by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(said) { if (said != null) { kotlinx.coroutines.delay(5000); said = null } }
    val rtl = ob.book.rtl
    var other by remember { mutableStateOf(store.otherPlace(ob.id)) }
    var notes by remember { mutableStateOf(store.notes(ob.id)) }
    LaunchedEffect(store.notesVersion) { notes = withContext(Dispatchers.IO) { store.notes(ob.id).map { a -> if (moves && a.anchor != null) a.copy(anchor = com.eumeter.eubooks.core.Refind.at(a.anchor!!, ob.base.chapters)) else a } } }
    var large by remember { mutableStateOf<String?>(null) }
    var selection by remember { mutableStateOf<IntRange?>(null) }
    var selAnchor by remember { mutableStateOf<IntRange?>(null) }
    // the words first chosen: Shift and a click reach from them
    var selBase by remember { mutableStateOf<IntRange?>(null) }
    var selChapter by remember { mutableStateOf(-1) }
    var active by remember { mutableStateOf<Annotation?>(null) }
    var noteFor by remember { mutableStateOf<Annotation?>(null) }
    var sheet by remember { mutableStateOf(if (onNotes) "notes" else null) }   // "contents" | "notes" | "look" | "find"
    val onClose = { if (looking && start != null) store.savePlace(ob.id, start.chapter, start.offset, start.percent); close() }
    host.Back(true, onClose)
    // Escape (Back on the phone) first lets go of what is chosen, with nothing made
    host.Back(selection != null || active != null) { selection = null; active = null }
    LaunchedEffect(chrome, pinned, stir) { if (chrome && !pinned) { kotlinx.coroutines.delay(if (stir == 0) 3500 else 2600); if (!overBars) chrome = false } }
    LaunchedEffect(removed) { if (removed.isNotEmpty()) { kotlinx.coroutines.delay(9000); removed = emptyList() } }
    LaunchedEffect(limit) { if (limit == Dir.PREV) { kotlinx.coroutines.delay(2600); limit = null } }
    val turn = remember { TurnState() }
    val focus = remember { FocusRequester() }

    BoxWithConstraints(Modifier.fillMaxSize().background(look.paper)) {
        val wPx = constraints.maxWidth; val hPx = constraints.maxHeight
        val scroll = store.turn == TurnStyle.SCROLL
        val spec = PageSpec(wPx, hPx, store.textSize, look.ink, look.muted, colors.primary, density.density, flow = scroll,
            sans = store.sans, line = store.leading.em, margins = store.sides.times, justify = store.justify, full = ob.pictures,
            face = view.family(faces), weight = view.weight.weight, paraGap = view.paraGap.times, indentEm = view.indent.em,
            maxText = view.measure.dp * density.density, hyphens = view.hyphens && host.hyphenates, language = ob.book.language)

        // a new page size, text size or way of reading lays the book out again, keeping the place
        LaunchedEffect(spec) {
            if (ob.specKey == spec) return@LaunchedEffect
            val keepAt = pos?.let { p -> kept?.takeIf { it.first == p.chapter } ?: ob.pages[p.chapter]?.pages?.getOrNull(p.page)?.let { p.chapter to it.start } }
            ob.specKey = spec; ob.pages.clear()
            if (keepAt != null) pendingOffset = keepAt
            pos = null
        }

        suspend fun ensure(ch: Int): ChapterPages? {
            if (ch < 0 || ch >= ob.book.chapters.size) return null
            ob.pages[ch]?.let { return it }
            val laid = withContext(Dispatchers.Default) {
                Paginator.layout(ob.book.chapters[ch], ch, spec, measurer) { src ->
                    if (ob.pictures) ob.book.resource(src)?.let { host.decodeImage(it) }
                    else synchronized(ob.images) { ob.images.getOrPut(src) { ob.book.resource(src)?.let { host.decodeImage(it) } } }
                }
            }
            if (ob.specKey == spec) {
                ob.pages[ch] = laid
                // a page is some ten megabytes of picture: only those around the open one are held
                if (ob.pictures) { val at0 = pos?.chapter ?: ch; ob.pages.keys.filter { kotlin.math.abs(it - ch) > 2 && kotlin.math.abs(it - at0) > 2 }.forEach { ob.pages.remove(it) } }
            }
            return laid
        }

        // the place asked for becomes a page once its chapter is laid out
        LaunchedEffect(pendingOffset, spec) {
            val (ch, off) = pendingOffset ?: return@LaunchedEffect
            val cp = ensure(ch) ?: return@LaunchedEffect
            kept = ch to off; pos = Pos(ch, cp.pageOf(off)); pendingOffset = null
        }
        // neighbours ready before they're needed: the first frame of a turn already has both pages
        LaunchedEffect(pos?.chapter, spec) { pos?.let { p -> ensure(p.chapter + 1); ensure(p.chapter - 1) } }
        // the place is kept as the person reads
        LaunchedEffect(pos) {
            val p = pos ?: return@LaunchedEffect
            val page = ob.pages[p.chapter]?.pages?.getOrNull(p.page) ?: return@LaunchedEffect
            val k = kept?.takeIf { it.first == p.chapter && ob.pages[p.chapter]?.pageOf(it.second) == p.page } ?: (p.chapter to page.start).also { kept = it }
            withContext(Dispatchers.IO) { ob.toBase(k.first, k.second).let { (c, o) -> store.savePlace(ob.id, c, o, ob.percent(page)) } }
        }
        // the keys stay the book's: when a button that had them goes (the end's "Mark as read", the bar, a menu, a sheet),
        // they come back to the page, or the arrows would do nothing until the page was clicked
        LaunchedEffect(limit, sheet, noteFor, meaning, goingTo, large, active == null, selection == null, chrome, removed.isEmpty()) {
            if (sheet == null && noteFor == null && meaning == null && !goingTo && large == null) runCatching { focus.requestFocus() }
        }

        fun pageAt(rel: Int): Page? {
            val p = pos ?: return null
            val cur = ob.pages[p.chapter] ?: return null
            return when {
                rel == 0 -> cur.pages.getOrNull(p.page)
                rel > 0 && p.page + 1 < cur.pages.size -> cur.pages[p.page + 1]
                rel > 0 -> ob.pages[p.chapter + 1]?.pages?.firstOrNull()
                p.page > 0 -> cur.pages[p.page - 1]
                else -> ob.pages[p.chapter - 1]?.pages?.lastOrNull()
            }
        }
        fun step(d: Dir) {
            val p = pos ?: return
            val cur = ob.pages[p.chapter] ?: return
            pos = when (d) {
                Dir.NEXT -> if (p.page + 1 < cur.pages.size) p.copy(page = p.page + 1) else if (ob.pages[p.chapter + 1] != null) Pos(p.chapter + 1, 0) else p
                Dir.PREV -> if (p.page > 0) p.copy(page = p.page - 1) else ob.pages[p.chapter - 1]?.let { Pos(p.chapter - 1, it.pages.size - 1) } ?: p
            }
            selection = null; active = null; found = null; looking = false; limit = null
            if (d == Dir.NEXT && pos != p) turnedOn()
            // read on for a few pages: the place left behind is no longer a place to go back to
            if (cameFrom != null && ++turnsSince >= 6) cameFrom = null
        }
        fun here(): Pair<Int, Int>? = pos?.let { p -> ob.pages[p.chapter]?.pages?.getOrNull(p.page)?.let { p.chapter to it.start } }
        fun jump(ch: Int, off: Int, keep: Boolean = true) {
            // several jumps in a row go back to where the reading was, not to the jump before
            if (keep) { if (cameFrom == null) cameFrom = here(); turnsSince = 0; looking = false } else cameFrom = null
            turn.finishNow(); pendingOffset = ch to off; pos = null; selection = null; active = null; sheet = null }

        fun marksIn(ch: Int): List<Marked> = if (ob.base !== ob.book) emptyList() else notes.filter { it.kind == Kind.HIGHLIGHT && it.placement != Placement.UNPLACED && it.anchor?.chapter == ch }
            .map { Marked(it.anchor!!.start, it.anchor!!.end, Color(Mark.of(it.colour).argb).copy(alpha = if (dark) 0.36f else 0.42f)) } +
            listOfNotNull(found?.takeIf { it.chapter == ch }?.let { Marked(it.start, it.end, colors.primary.copy(alpha = 0.45f)) })

        // a bookmark is a row as a highlight is (core/Annotation): a place with no words, the page's first words kept to know it by
        fun bookmarkHere(): Annotation? = pos?.let { p -> ob.pages[p.chapter]?.pages?.getOrNull(p.page) }?.let { pg ->
            notes.lastOrNull { it.kind == Kind.BOOKMARK && it.anchor?.let { a -> ob.fromBase(a.chapter, a.start) }?.let { (c, o) -> c == pg.chapter && o >= pg.start && (o < pg.end || o == pg.start) } == true }
        }
        fun toggleBookmark() {
            val had = bookmarkHere()
            if (had != null) { store.write(had.copy(deleted = true)); notes = notes.filter { it.uid != had.uid }; return }
            val (c, o) = here()?.let { (c, o) -> ob.toBase(c, o) } ?: return
            val text = ob.base.chapters[c].text
            val a = Annotation(uid = UUID.randomUUID().toString(), book = ob.id, kind = Kind.BOOKMARK, anchor = Anchor("", chapter = c, start = o, end = o),
                placement = Placement.PLACED, quote = text.substring(o.coerceIn(0, text.length), (o + 90).coerceAtMost(text.length)).replace('\n', ' ').replace("\uFFFC", "").trim().ifEmpty { ob.pageLabel(here()!!.first, here()!!.second)?.let { "Page $it" }.orEmpty() }, source = "eubooks")
            store.write(a); notes = notes + a
        }
        host.Back(cameFrom != null) { cameFrom?.let { (c, o) -> jump(c, o, keep = false) } }

        val footStyle = TextStyle(color = look.muted, fontSize = 11.sp)
        // HOW LONG A PAGE TAKES, from this sitting only: the middle one of the times between pages turned onward, leaving
        // out a page flicked past (under 4 s) and a pause (over 8 min). Said only once five such pages have been read.
        fun secondsAPage(): Long? = turnTimes.zipWithNext { a, b -> b - a }.filter { it in 4_000L..480_000L }.sorted().takeIf { it.size >= 5 }?.let { it[it.size / 2] / 1000 }
        fun chapterNameAt(pg: Page): String? = ob.book.toc.filter { it.chapter < pg.chapter || (it.chapter == pg.chapter && it.offset <= pg.start) }.maxWithOrNull(compareBy({ it.chapter }, { it.offset }))?.title?.ifBlank { null }
        /** The foot of a page: only what the person switched on (View › Shown while reading), and never "0%". */
        fun foot(page: Page?): androidx.compose.ui.text.TextLayoutResult? = page?.let {
            val pagesHere = ob.pages[it.chapter]?.pages?.size
            val words = listOfNotNull(
                ob.pageLabel(it.chapter, it.start)?.takeIf { view.showPrinted }?.let { n -> "p. $n" },
                pagesHere?.takeIf { view.showPageOf && !ob.pictures }?.let { n -> "${it.index + 1} of $n" },
                ob.percent(it).takeIf { n -> view.showPercent && n > 0 }?.let { n -> "$n%" },
                pagesHere?.takeIf { view.showTimeLeft && !ob.pictures }?.let { n -> secondsAPage()?.let { s -> ((n - 1 - it.index) * s / 60).let { m -> if (m < 1) "under a minute left in the chapter" else "$m min left in the chapter" } } }).joinToString(" · ")
            if (words.isEmpty()) null else footMeasurer.measure(AnnotatedString(words), footStyle)
        }
        fun head(page: Page?): androidx.compose.ui.text.TextLayoutResult? = page?.takeIf { view.showChapter && !ob.pictures }?.let { chapterNameAt(it) }
            ?.let { footMeasurer.measure(AnnotatedString(it), footStyle, overflow = TextOverflow.Ellipsis, maxLines = 1, constraints = androidx.compose.ui.unit.Constraints(maxWidth = (wPx * 0.6f).toInt())) }
        fun headEnd(page: Page?): androidx.compose.ui.text.TextLayoutResult? = page?.takeIf { !ob.pictures }?.let {
            minute  // read, so the margin follows the clock
            val words = listOfNotNull(
                if (view.showClock && !com.eumeter.look.EuClock.hidden) java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofLocalizedTime(java.time.format.FormatStyle.SHORT)) else null,
                battery?.let { b -> "$b%" }).joinToString("  ")
            if (words.isEmpty()) null else footMeasurer.measure(AnnotatedString(words), footStyle)
        }

        fun highlightAt(page: Page, p: Offset): Annotation? {
            val o = page.offsetAt(p) ?: return null
            return notes.lastOrNull { it.kind == Kind.HIGHLIGHT && it.anchor?.chapter == page.chapter && o >= it.anchor!!.start && o < it.anchor!!.end }
        }
        // the pages there are to turn to: laid out and ready, and whether the book itself goes on
        fun more(d: Dir): Boolean {
            val p = pos ?: return false
            val cur = ob.pages[p.chapter] ?: return false
            return if (d == Dir.NEXT) p.page + 1 < cur.pages.size || p.chapter + 1 < ob.book.chapters.size else p.page > 0 || p.chapter > 0
        }
        fun go(d: Dir) = turn.launchTurn(scope, d, store.turn)
        fun showBar(stay: Boolean) { chrome = true; pinned = stay; stir++ }

        /**
         * A CLICK OR A TAP, and all it ever does: lets go of a selection; follows a link; opens the highlight under it;
         * at the page's edges turns the page; in the middle shows or hides the bar. It never selects and never highlights.
         */
        fun tapOn(page: Page?, p: Offset, width: Float, paged: Boolean, shift: Boolean = false) {
            found = null
            if (hint) { hint = false; store.chooseHinted(); return }
            // Shift and a click: the selection reaches to there
            if (shift && selection != null && page != null && page.chapter == selChapter) {
                val o = page.offsetAt(p, nearest = true); val base = selBase
                if (o != null && base != null) { val w = page.wordAt(o) ?: (o..o); selection = minOf(base.first, w.first)..maxOf(base.last, w.last) }
                return
            }
            if (selection != null || active != null) { selection = null; active = null; return }
            if (page != null) {
                page.linkAt(p)?.let { href ->
                    if (href.startsWith("http://") || href.startsWith("https://") || href.startsWith("mailto:")) host.openOutside(href)
                    else ob.book.locate(href)?.let { (c, o) -> jump(c, o) }
                    return
                }
                highlightAt(page, p)?.let { active = it; chrome = false; return }
            }
            // the outer fifth of a window, the outer quarter of a phone's page
            val e = if (host.pointer) 0.2f else 0.25f
            when {
                paged && p.x < width * e -> go(if (rtl) Dir.NEXT else Dir.PREV)
                paged && p.x > width * (1 - e) -> go(if (rtl) Dir.PREV else Dir.NEXT)
                // moving the mouse to click for the bar had already brought it: that click keeps it, it does not put it away
                chrome && !pinned && System.currentTimeMillis() - movedIn[0] < 1500 -> { pinned = true; stir++ }
                chrome -> { chrome = false; pinned = false }
                else -> showBar(stay = true)
            }
        }
        // SELECTING: a drag over words with a mouse, a long press with a finger. It chooses words and makes nothing.
        fun choose(page: Page, w: IntRange) { selAnchor = w; selBase = w; selection = w; selChapter = page.chapter; active = null; chrome = false; pinned = false }
        fun pressStart(page: Page?, p: Offset) {
            page ?: return
            if (hint) { hint = false; store.chooseHinted() }
            page.pictureAt(p)?.let { large = it; return }     // a picture held: seen large
            val o = page.offsetAt(p) ?: return
            choose(page, page.wordAt(o) ?: (o..o)); dragging = true
        }
        fun pressMove(page: Page?, p: Offset) {
            page ?: return; val a = selAnchor ?: return
            if (page.chapter != selChapter) return
            val o = page.offsetAt(p, nearest = true) ?: return
            val w = page.wordAt(o) ?: (o..o)
            selection = minOf(a.first, w.first)..maxOf(a.last, w.last)
        }
        /** The words chosen, as they stand in the book; null when nothing (or only space) is chosen. */
        fun chosenWords(): Triple<Int, Int, String>? {
            val sel = selection ?: return null
            val text = ob.book.chapters.getOrNull(selChapter)?.text ?: return null
            val s = sel.first.coerceIn(0, text.length); val e = (sel.last + 1).coerceIn(s, text.length)
            return if (e - s < 1 || text.substring(s, e).isBlank()) null else Triple(s, e, text.substring(s, e))
        }
        // the drag ends: the words stay chosen, with their small menu. NOTHING is highlighted until the person says so
        fun pressEnd() { dragging = false; selAnchor = null; if (chosenWords() == null) selection = null }
        fun selectWord(page: Page?, p: Offset) {
            page ?: return
            page.pictureAt(p)?.let { large = it; return }
            val o = page.offsetAt(p) ?: return
            page.wordAt(o)?.let { choose(page, it); selAnchor = null }
        }
        fun selectParagraph(page: Page?, p: Offset) {
            page ?: return
            val o = page.offsetAt(p) ?: return
            val ch = ob.book.chapters[page.chapter]
            val i = ch.blockAt(o); if (i < 0) return
            val s = ch.starts[i]; val e = s + ch.blocks[i].text.length
            if (e > s) { choose(page, s until e); selAnchor = null }
        }
        /** A press on one of the selection's two handles takes hold of that end. */
        fun grab(page: Page?, p: Offset): Boolean {
            page ?: return false; val sel = selection ?: return false
            if (page.chapter != selChapter) return false
            val near = 26f * density.density
            val a = page.boxOf(sel.first)?.let { Offset(it.left, it.bottom) }; val b = page.boxOf(sel.last)?.let { Offset(it.right, it.bottom) }
            return when {
                b != null && (p - b).getDistance() < near -> { selAnchor = sel.first..sel.first; dragging = true; true }
                a != null && (p - a).getDistance() < near -> { selAnchor = sel.last..sel.last; dragging = true; true }
                else -> false
            }
        }
        /** THE ONLY WAY A HIGHLIGHT IS MADE: the person chose words and then chose Highlight (a colour), or Note. */
        fun highlightChosen(m: Mark, note: Boolean = false) {
            val (s, e, words) = chosenWords() ?: return
            val a = Annotation(uid = UUID.randomUUID().toString(), book = ob.id, kind = Kind.HIGHLIGHT,
                anchor = Anchor.of(selChapter, ob.book.chapters[selChapter].text, s, e), placement = Placement.PLACED, quote = words,
                colour = m.key, source = "eubooks")
            store.write(a); store.chooseMark(m)
            notes = notes + a
            selection = null; active = a
            if (note) noteFor = a
        }
        /** Removed at once, with a way back for a few seconds; kept across restarts and carried as every row is. */
        fun remove(list: List<Annotation>) {
            if (list.isEmpty()) return
            list.forEach { store.write(it.copy(deleted = true)) }
            notes = notes.filter { n -> list.none { it.uid == n.uid } }
            active = null; removed = list
        }
        fun undoRemove() { removed.forEach { store.write(it.copy(deleted = false)) }; notes = notes + removed; removed = emptyList() }
        fun lookUp(words: String) {
            val w = words.trim()
            scope.launch { withContext(Dispatchers.IO) { runCatching { host.lookUp(w) }.getOrDefault("The dictionary could not be asked.") }?.let { meaning = w to it } }
        }
        fun toPercent(pct: Float) {
            var acc = 0L; val target = (ob.total.toLong() * pct / 100).toLong()
            var ch = 0
            while (ch < ob.lengths.size - 1 && acc + ob.lengths[ch] < target) { acc += ob.lengths[ch]; ch++ }
            jump(ch, (target - acc).toInt().coerceIn(0, (ob.lengths.getOrElse(ch) { 1 } - 1).coerceAtLeast(0)))
        }
        fun toEnd() { val c = (ob.lengths.indices.lastOrNull { ob.lengths[it] > 0 } ?: 0); jump(c, (ob.lengths.getOrElse(c) { 1 } - 1).coerceAtLeast(0)) }

        Box(host.pageEdges(Modifier.fillMaxSize()).focusRequester(focus).focusable().onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown || large != null || sheet != null || noteFor != null || meaning != null || goingTo) return@onPreviewKeyEvent false
            val ctrl = e.isCtrlPressed || e.isMetaPressed
            if (hint) { hint = false; store.chooseHinted() }
            when {
                e.key == Key.F && ctrl -> { sheet = "find"; return@onPreviewKeyEvent true }
                e.key == Key.L && ctrl -> { sheet = "contents"; return@onPreviewKeyEvent true }
                e.key == Key.C && ctrl -> { chosenWords()?.let { host.copy(it.third) } ?: active?.let { host.copy(it.anchor?.exact ?: it.quote) }; return@onPreviewKeyEvent true }
                e.key == Key.D && ctrl -> { toggleBookmark(); return@onPreviewKeyEvent true }
                e.key == Key.F1 || (e.key == Key.Slash && e.isShiftPressed) -> { sheet = "keys"; return@onPreviewKeyEvent true }
                e.key == Key.F11 -> { host.fullScreen?.invoke(); return@onPreviewKeyEvent host.fullScreen != null }
                e.key == Key.G && ctrl -> { goingTo = true; return@onPreviewKeyEvent true }
                e.key == Key.MoveHome -> { jump(0, 0); return@onPreviewKeyEvent true }
                e.key == Key.MoveEnd -> { toEnd(); return@onPreviewKeyEvent true }
            }
            if (scroll) return@onPreviewKeyEvent false
            when (e.key) {
                Key.DirectionRight -> { go(if (rtl) Dir.PREV else Dir.NEXT); true }
                Key.DirectionLeft -> { go(if (rtl) Dir.NEXT else Dir.PREV); true }
                Key.PageDown, Key.DirectionDown -> { go(Dir.NEXT); true }
                Key.PageUp, Key.DirectionUp -> { go(Dir.PREV); true }
                Key.Spacebar -> { go(if (e.isShiftPressed) Dir.PREV else Dir.NEXT); true }
                // any other key brings the bar, as a move of the pointer does
                else -> { if (!ctrl && !e.isAltPressed && e.key != Key.Escape && e.key != Key.ShiftLeft && e.key != Key.ShiftRight && e.key != Key.CtrlLeft && e.key != Key.CtrlRight && e.key != Key.AltLeft && e.key != Key.AltRight) showBar(stay = false); false }
            }
        }.pointerInput(Unit) {
            // THE POINTER BRINGS THE BAR when it goes to the top or the foot of the window, where the bar is, or when it moves
            // after having rested: not at every move, or the bar would lie over the page's last lines each time one reaches
            // for the edge to turn the page
            awaitPointerEventScope {
                var last = Offset.Unspecified; var busy = System.currentTimeMillis()
                while (true) {
                    val ev = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    val c = ev.changes.firstOrNull() ?: continue
                    if (c.type != androidx.compose.ui.input.pointer.PointerType.Mouse) continue
                    val now = System.currentTimeMillis()
                    if (ev.type == PointerEventType.Move && !c.pressed) {
                        overBars = c.position.y < 64 * density.density || c.position.y > size.height - 132 * density.density
                        val far = last == Offset.Unspecified || (c.position - last).getDistance() > 24 * density.density
                        if ((overBars || (far && now - busy > BAR_REST_MS)) && !hint && selection == null && active == null) { if (!chrome) { pinned = false; movedIn[0] = now }; chrome = true; stir++ }
                        if (far) { last = c.position; busy = now }
                    } else if (ev.type != PointerEventType.Enter && ev.type != PointerEventType.Exit) busy = now
                }
            }
        }) {
            if (pos == null) Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            else if (scroll && ob.pictures) {
                PictureScroll(ob, pos!!.chapter, onTap = { if (chrome) { chrome = false; pinned = false } else showBar(stay = true) }, onLarge = { large = it }, onPlace = { c ->
                    // the place is a page here: kept without laying anything out
                    if (pos?.chapter != c) { kept = c to 0; pos = Pos(c, 0); scope.launch { ensure(c) } }
                })
            } else if (scroll) {
                ScrollReading(ob, pos!!, ::marksIn, look, selection, selChapter, colors.primary.copy(alpha = 0.3f),
                    ensure = { ensure(it) },
                    onTap = { page, p, w -> tapOn(page, p, w, false) },
                    onPress = { page, p -> pressStart(page, p) }, onMove = { page, p -> pressMove(page, p) },
                    onEnd = { pressEnd() },
                    onPlace = { c, pg -> if (pos != Pos(c, pg)) { val was = pos; pos = Pos(c, pg); if (was != null && (c > was.chapter || c == was.chapter && pg > was.page)) turnedOn() } })
            } else {
                val cur = pageAt(0)
                PageTurner(
                    state = turn, style = store.turn,
                    canNext = pageAt(1) != null, canPrev = pageAt(-1) != null, look = look,
                    atEnd = !more(Dir.NEXT), atStart = !more(Dir.PREV), onLimit = { limit = it; chrome = false },
                    rtl = rtl,
                    drawPage = { rel ->
                        val pg = pageAt(rel)
                        drawPage(pg, look, pg?.let { marksIn(it.chapter) } ?: emptyList(), if (rel == 0 && pg?.chapter == selChapter) selection else null,
                            colors.primary.copy(alpha = 0.3f), foot(pg), head(pg), headEnd(pg))
                    },
                    onTurned = { step(it) },
                    onTap = { p, shift -> tapOn(cur, p, wPx.toFloat(), true, shift) },
                    onWords = { p -> cur?.onWords(p) == true },
                    onDouble = { p -> selectWord(cur, p) }, onTriple = { p -> selectParagraph(cur, p) },
                    onGrab = { p -> grab(cur, p) },
                    onPress = { p -> pressStart(cur, p) }, onPressMove = { p -> pressMove(cur, p) },
                    onPressEnd = { pressEnd() },
                    modifier = Modifier.fillMaxSize().pointerInput(Unit) {
                        // THE WHEEL: ONE PUSH, ONE PAGE (the family's rule: a push is a burst of events, and a touchpad's runs on
                        // after the fingers have left). The first event of a burst turns; the rest of it, until the wheel has
                        // been still for a moment or is pushed the other way, turns nothing more.
                        awaitPointerEventScope {
                            var last = 0L; var way = 0
                            while (true) {
                                val e = awaitPointerEvent()
                                if (e.type != PointerEventType.Scroll) continue
                                val dy = e.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                                val now = e.changes.firstOrNull()?.uptimeMillis ?: 0L
                                val w = if (dy > 0) 1 else if (dy < 0) -1 else 0
                                if (w != 0 && (now - last > WHEEL_STILL_MS || w != way)) go(if (w > 0) Dir.NEXT else Dir.PREV)
                                if (w != 0) { last = now; way = w }
                                e.changes.forEach { it.consume() }
                            }
                        }
                    },
                )
                // the two ends of what is chosen, to take hold of and move
                val sel = selection
                if (sel != null && cur != null && cur.chapter == selChapter && turn.dir == null) Canvas(Modifier.fillMaxSize()) {
                    cur.boxOf(sel.first)?.let { drawCircle(colors.primary, 6f * density.density, Offset(it.left, it.bottom + 5f * density.density)) }
                    cur.boxOf(sel.last)?.let { drawCircle(colors.primary, 6f * density.density, Offset(it.right, it.bottom + 5f * density.density)) }
                }
            }

            // the page dimmed and warmed (View): drawn over it by eubooks, under the bar; it takes no click
            if (view.warmth > 0f) Canvas(Modifier.fillMaxSize()) { drawRect(WARM_LIGHT, alpha = view.warmth, blendMode = androidx.compose.ui.graphics.BlendMode.Multiply) }
            if (view.dim > 0f) Canvas(Modifier.fillMaxSize()) { drawRect(Color.Black, alpha = view.dim) }

            // another device's place, shown plainly; the person chooses (docs/EUBOOKS.md §5½)
            other?.let { o ->
                Surface(Modifier.align(Alignment.TopCenter).padding(top = 60.dp, start = 12.dp, end = 12.dp), shape = MaterialTheme.shapes.medium, tonalElevation = 3.dp) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${o.deviceName.ifBlank { "Another device" }}: ${if (o.percent > 0) "${o.percent}%" else "at the beginning"}", color = colors.onSurface)
                        Spacer(Modifier.width(12.dp))
                        TextButton(onClick = { other = null; ob.fromBase(o.chapter, o.offset).let { (c, p) -> jump(c, p) } }) { Text("Go there") }
                        TextButton(onClick = { other = null }) { Text("Stay") }
                    }
                }
            }

            // the way back after a jump
            if (!chrome && active == null && selection == null && removed.isEmpty() && limit == null) cameFrom?.let { (c, o) ->
                com.eumeter.look.EuChip(ob.percent(c, o).let { if (it > 0) "Back to $it%" else "Back to the beginning" }, onDismiss = { cameFrom = null }, onText = { jump(c, o, keep = false) },
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp))
            }

            // the book's two ends, said quietly; never a turn
            limit?.let { d ->
                Surface(Modifier.align(Alignment.BottomCenter).padding(bottom = 44.dp, start = 16.dp, end = 16.dp), shape = MaterialTheme.shapes.extraLarge, color = colors.surfaceVariant, tonalElevation = 4.dp) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (d == Dir.PREV) "The beginning of the book" else "The end of the book", Modifier.padding(vertical = 8.dp), color = colors.onSurface)
                        if (d == Dir.NEXT) {
                            Spacer(Modifier.width(8.dp))
                            if (store.stateOf(ob.id)[com.eumeter.eubooks.core.BookState.READ]?.value != "read")
                                TextButton(onClick = { store.say(ob.id, com.eumeter.eubooks.core.BookState.READ, "read"); limit = null }) { com.eumeter.look.EuLabel("Mark as read") }
                            TextButton(onClick = onClose) { com.eumeter.look.EuLabel("Back to the shelf") }
                        }
                    }
                }
            }

            androidx.compose.animation.AnimatedVisibility(chrome && !hint, enter = androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.fadeOut()) {
                ReaderBars(ob, title, pos, onLarge = if (ob.pictures) ({ pos?.let { large = (ob.book.chapters[it.chapter].blocks.firstOrNull() as? Picture)?.src } }) else null, marked = bookmarkHere() != null, onMark = { toggleBookmark() }, onClose = onClose,
                    onSheet = { sheet = it; chrome = false; pinned = false }, onAbout = { if (looking && start != null) store.savePlace(ob.id, start.chapter, start.offset, start.percent); onAbout() },
                    onGoTo = { goingTo = true },
                    // a page that holds a picture can give the book its cover
                    onCover = (if (scroll) null else pageAt(0))?.pieces?.filterIsInstance<PicturePiece>()?.firstOrNull { it.src.isNotEmpty() }?.takeIf { ob.base === ob.book }?.let { pic -> { store.say(ob.id, com.eumeter.eubooks.core.BookState.COVER, pic.src); said = "This picture is the book's cover now." } },
                    onPercent = { pct -> toPercent(pct.toFloat()) })
            }

            // the small menus stand by the words they are about: above them where there is room, else under them
            val curPage = if (scroll) null else pageAt(0)
            fun by(first: Int, last: Int, chapter: Int, lines: Int = 1): Modifier {
                val top = curPage?.takeIf { it.chapter == chapter }?.boxOf(first.coerceAtLeast(curPage.start))
                val bottom = curPage?.takeIf { it.chapter == chapter }?.boxOf(last.coerceAtMost((curPage.end - 1).coerceAtLeast(curPage.start)))
                if (top == null && bottom == null) return Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp)
                val barH = (if (lines == 2 && wPx < 524 * density.density) 112 else 64) * density.density     // two lines on a phone's width (SelectionBar)
                val y = if (top != null && top.top > barH + 8 * density.density) top.top - barH else ((bottom ?: top)!!.bottom + 14 * density.density).coerceAtMost(hPx - barH)
                return Modifier.align(Alignment.TopCenter).offset { androidx.compose.ui.unit.IntOffset(0, y.toInt()) }
            }
            val chosen = if (dragging) null else chosenWords()
            if (chosen != null && active == null) SelectionBar(by(chosen.first, chosen.second - 1, selChapter, lines = 2),
                onHighlight = { m -> highlightChosen(m) }, last = store.lastMark,
                onNote = { highlightChosen(store.lastMark, note = true) },
                onCopy = { host.copy(chosen.third); selection = null },
                onLookUp = { lookUp(chosen.third) },
                onSearch = { words = chosen.third.replace('\n', ' ').trim().take(80); selection = null; sheet = "find" })

            active?.let { a ->
                HighlightBar(a, a.anchor?.takeIf { ob.base === ob.book }?.let { by(it.start, it.end - 1, it.chapter) } ?: Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp),
                    onColour = { m -> val n = a.copy(colour = m.key); store.write(n); store.chooseMark(m); notes = notes.map { if (it.uid == n.uid) n else it }; active = n },
                    onNote = { noteFor = a },
                    onCopy = { host.copy(a.anchor?.exact ?: a.quote); active = null },
                    onRemove = { remove(listOf(a)) })
            }

            // a highlight just removed can be brought back
            if (removed.isNotEmpty()) com.eumeter.look.EuChip(if (removed.size == 1) "Highlight removed" else "${removed.size} removed", onDismiss = { removed = emptyList() },
                action = "Undo", onAction = { undoRemove() }, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp))

            said?.let { com.eumeter.look.EuChip(it, onDismiss = { said = null }, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp)) }

            // the first time a book is opened, once: where a tap does what
            if (hint && pos != null && !scroll) ZonesHint(if (host.pointer) 0.2f else 0.25f, host.pointer, rtl) { hint = false; store.chooseHinted() }
        }

        meaning?.let { (w, text) ->
            AlertDialog(onDismissRequest = { meaning = null }, title = { Text(w) },
                text = { SelectionContainer { Text(text, Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) } },
                confirmButton = { TextButton(onClick = { meaning = null }) { Text("Close") } })
        }
        large?.let { src -> LargePicture(ob.book, src) { large = null } }
        noteFor?.let { a ->
            var text by remember(a.uid) { mutableStateOf(a.note) }
            AlertDialog(onDismissRequest = { noteFor = null },
                title = { Text("Note") },
                text = { OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), minLines = 3) },
                confirmButton = { FilledTonalButton(onClick = {
                    val n = a.copy(note = text.trim()); store.write(n); active = n; noteFor = null
                }) { Text("Keep") } },
                dismissButton = { TextButton(onClick = { noteFor = null }) { Text("Cancel") } })
        }

        if (goingTo) {
            // A PLACE BY ITS NUMBER: a printed page where the book has them, or how far through ("40%")
            var text by remember { mutableStateOf("") }
            val printed = remember { ob.base.pages.isNotEmpty() || ob.pictures }
            fun there(): Boolean {
                val t = text.trim()
                val pct = t.removeSuffix("%").trim().toFloatOrNull()?.takeIf { t.endsWith("%") || !printed }
                if (pct != null) { toPercent(pct.coerceIn(0f, 100f)); return true }
                if (ob.pictures) { t.toIntOrNull()?.let { n -> jump((n - 1).coerceIn(0, ob.book.chapters.size - 1), 0); return true }; return false }
                val pg = ob.base.pages.firstOrNull { it.label.equals(t, true) } ?: return false
                ob.fromBase(pg.chapter, pg.offset).let { (c, o) -> jump(c, o) }; return true
            }
            var wrong by remember { mutableStateOf(false) }
            AlertDialog(onDismissRequest = { goingTo = false }, title = { Text("Go to a page") },
                text = { Column {
                    OutlinedTextField(text, { text = it; wrong = false }, Modifier.fillMaxWidth(), singleLine = true, isError = wrong,
                        label = { Text(if (printed) "A page's number, or 40%" else "How far through, as in 40") },
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { if (there()) goingTo = false else wrong = true }),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done))
                    Text(when { wrong && printed -> "This book has no page with that number."; wrong -> "A number from 0 to 100."
                        ob.pictures -> "1 to ${ob.book.chapters.size}."
                        printed -> "The page numbers are the printed book's, ${ob.base.pages.first().label} to ${ob.base.pages.last().label}."
                        else -> "This book has no page numbers of its own." }, color = if (wrong) colors.error else colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                } },
                confirmButton = { FilledTonalButton(onClick = { if (there()) goingTo = false else wrong = true }) { com.eumeter.look.EuLabel("Go") } },
                dismissButton = { TextButton(onClick = { goingTo = false }) { com.eumeter.look.EuLabel("Cancel") } })
        }

        when (sheet) {
            "contents" -> {
                // where one is now is marked, and the list opens there
                val hereAt = here()
                val current = hereAt?.let { (c, o) -> ob.book.toc.indices.filter { i -> ob.book.toc[i].let { it.chapter < c || (it.chapter == c && it.offset <= o) } }.maxWithOrNull(compareBy({ ob.book.toc[it].chapter }, { ob.book.toc[it].offset })) } ?: -1
                ListSheet("Contents", onClose = { sheet = null }, state = rememberLazyListState((current - 3).coerceAtLeast(0))) {
                    items(ob.book.toc.size) { i ->
                        val t = ob.book.toc[i]
                        Row(Modifier.fillMaxWidth().clickable { jump(t.chapter, t.offset) }.padding(start = (16 + 18 * t.depth).dp, end = 16.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(t.title, Modifier.weight(1f), color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                fontWeight = if (i == current) androidx.compose.ui.text.font.FontWeight.SemiBold else null)
                            if (i == current) Text("You are here", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                            else ob.percent(t.chapter, t.offset).takeIf { it > 0 }?.let { Text("$it%", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall) }
                        }
                    }
                    if (ob.book.tocMade) item { Text("This book brings no list of contents: these are its parts' headings.", Modifier.padding(horizontal = 16.dp, vertical = 10.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall) }
                    if (ob.book.toc.isEmpty()) item { Text("This book has no list of contents. The line at the foot of the bar moves through it, and Go to a page takes a percent.", Modifier.padding(16.dp), color = colors.onSurfaceVariant) }
                }
            }
            "notes" -> {
                val picked = com.eumeter.look.rememberEuSelection<String>()
                ListSheet("Highlights, notes and bookmarks", onClose = { if (picked.active) picked.clear() else sheet = null },
                    bar = if (picked.active) ({
                        com.eumeter.look.EuSelectionBar(picked.size, onClose = { picked.clear() }) {
                            com.eumeter.look.EuIconAction(EuIcons.Delete, "Remove these", onClick = { remove(notes.filter { it.uid in picked }); picked.clear() })
                        }
                    }) else null,
                    foot = { if (removed.isNotEmpty()) com.eumeter.look.EuChip(if (removed.size == 1) "Removed" else "${removed.size} removed", onDismiss = { removed = emptyList() }, action = "Undo", onAction = { undoRemove() }) }) {
                    val list = notes.sortedWith(compareBy({ it.anchor?.chapter ?: Int.MAX_VALUE }, { it.anchor?.start ?: 0 }))
                    if (list.isEmpty()) item { Text(if (host.pointer) "Drag over words to choose them, then Highlight. A bookmark is in the bar that a click in the middle of the page shows." else "Hold a word to choose it, then Highlight. A bookmark is in the bar that a tap in the middle of the page shows.", Modifier.padding(16.dp), color = colors.onSurfaceVariant) }
                    else item { Text(if (host.pointer) "Hold Ctrl and click, or press and hold, to pick several." else "Press and hold one to pick several.", Modifier.padding(horizontal = 16.dp, vertical = 6.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall) }
                    items(list, key = { it.uid }) { a ->
                        val mark = a.kind == Kind.BOOKMARK
                        NoteRow(picked = a.uid in picked, picking = picked.active, onPick = { picked.toggle(a.uid) },
                            onOpen = { a.anchor?.let { ob.fromBase(it.chapter, it.start) }?.let { (c, o) -> jump(c, o) } }, onRemove = { remove(listOf(a)) }) {
                            if (mark) Icon(BookGlyphs.Bookmarked, "Bookmark", Modifier.padding(top = 3.dp).size(16.dp), tint = colors.onSurfaceVariant)
                            else Box(Modifier.padding(top = 6.dp).size(10.dp).background(Color(Mark.of(a.colour).argb), CircleShape))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                // where in the book: its chapter's name, the printed page, how far through; nothing where none is known
                                a.anchor?.takeIf { it.chapter in ob.base.chapters.indices }?.let { ob.fromBase(it.chapter, it.start) }?.let { (c, o) ->
                                    listOfNotNull(if (mark) "Bookmark" else null, chapterName(ob, c, o).ifBlank { null }).joinToString(" · ")
                                }?.takeIf { it.isNotEmpty() }?.let { Text(it, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                Text(a.anchor?.exact?.ifBlank { null } ?: a.quote, color = colors.onSurface, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                if (a.note.isNotBlank()) Text(a.note, color = colors.primary, style = MaterialTheme.typography.bodyMedium)
                                when {
                                    a.placement == Placement.UNPLACED -> Text("Not found in this copy of the book", color = colors.error, style = MaterialTheme.typography.labelSmall)
                                    a.placement == Placement.CHECK -> Text("Placed, to check", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }
            "keys" -> ListSheet("Keys", onClose = { sheet = null }) {
                items(KEYS) { (k, what) ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Text(k, Modifier.width(210.dp), color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
                        Text(what, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            "look" -> ListSheet("View", onClose = { sheet = null }) {
                item {
                    Column(Modifier.padding(16.dp)) {
                        if (ownPages != null) com.eumeter.look.EuSwitchRow("The PDF's own pages", ownPages, { turn.finishNow(); onOwnPages(it) }, about = "As they were printed. Off: set as a book, in your type and size.")
                        ReadingRows(store, beforeTurn = { turn.finishNow() }, fixed = ob.pictures)
                        Text("eubooks itself", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
                        com.eumeter.look.EuThemeRow(device = host.device)
                    }
                }
            }
            "find" -> FindSheet(finder, words, { words = it }, place = { h -> ob.fromBase(h.chapter, h.start).let { (c, o) -> chapterName(ob, c, o) } }, onClose = { sheet = null }) { h -> ob.fromBase(h.chapter, h.start).let { (c, o) -> jump(c, o) }; found = h.takeIf { ob.base === ob.book } }
        }
    }
}

private fun Color.luminance(): Float = 0.299f * red + 0.587f * green + 0.114f * blue

/** How long the pointer must have rested before a move of it brings the reader's bar. */
internal const val BAR_REST_MS = 4000L

/** How long a wheel must have been still before its next event is a new push. */
internal const val WHEEL_STILL_MS = 220L

/** A highlight's small menu: the colours first (change it right there), then note, copy, remove. */
@Composable
internal fun HighlightBar(a: Annotation, modifier: Modifier, onColour: (Mark) -> Unit, onNote: () -> Unit, onCopy: () -> Unit, onRemove: () -> Unit) {
    Surface(modifier.padding(horizontal = 12.dp), shape = MaterialTheme.shapes.large, tonalElevation = 6.dp, shadowElevation = 6.dp) {
        Row(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            for (m in Mark.entries) {
                val chosen = Mark.of(a.colour) == m
                Box(Modifier.padding(4.dp).size(if (chosen) 30.dp else 26.dp).background(Color(m.argb), CircleShape).clickable(onClickLabel = m.label) { onColour(m) })
            }
            Spacer(Modifier.width(6.dp))
            TextButton(onClick = onNote) { com.eumeter.look.EuLabel(if (a.note.isBlank()) "Note" else "Edit note") }
            TextButton(onClick = onCopy) { com.eumeter.look.EuLabel("Copy") }
            TextButton(onClick = onRemove) { com.eumeter.look.EuLabel("Remove", color = MaterialTheme.colorScheme.error) }
        }
    }
}

/**
 * WHAT CAN BE DONE WITH WORDS THAT ARE CHOSEN, right by them: Highlight (a colour: the only thing that makes a
 * highlight), Note, Copy, Look up, Search in the book. Choosing nothing and clicking elsewhere, or Escape, leaves no trace.
 */
@Composable
internal fun SelectionBar(modifier: Modifier, last: Mark, onHighlight: (Mark) -> Unit, onNote: () -> Unit, onCopy: () -> Unit, onLookUp: () -> Unit, onSearch: () -> Unit) {
    Surface(modifier.padding(horizontal = 12.dp), shape = MaterialTheme.shapes.large, tonalElevation = 6.dp, shadowElevation = 6.dp) {
        val marks: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
            TextButton(onClick = { onHighlight(last) }) { com.eumeter.look.EuLabel("Highlight") }
            for (m in Mark.entries) Box(Modifier.padding(4.dp).size(if (m == last) 28.dp else 24.dp).background(Color(m.argb), CircleShape).clickable(onClickLabel = "Highlight, ${m.label}") { onHighlight(m) })
        }
        val rest: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
            TextButton(onClick = onNote) { com.eumeter.look.EuLabel("Note") }
            TextButton(onClick = onCopy) { com.eumeter.look.EuLabel("Copy") }
            TextButton(onClick = onLookUp) { com.eumeter.look.EuLabel("Look up") }
            TextButton(onClick = onSearch) { com.eumeter.look.EuLabel("Search") }
        }
        // on a phone's width everything in one line ran off the side ("Look" cut, Search out of sight): two lines there
        androidx.compose.foundation.layout.BoxWithConstraints {
            if (maxWidth < 500.dp) Column(Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, content = marks)
                Row(verticalAlignment = Alignment.CenterVertically, content = rest)
            } else Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) { marks(); Spacer(Modifier.width(6.dp)); rest() }
        }
    }
}

/** Shown once, the first time a book is opened: what a tap does where. Any tap puts it away for good. */
@Composable
private fun ZonesHint(edge: Float, pointer: Boolean, rtl: Boolean, onDone: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxSize().background(colors.background.copy(alpha = 0.86f)).clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null, onClick = onDone)) {
        @Composable fun androidx.compose.foundation.layout.RowScope.zone(weight: Float, words: String, line: Boolean) {
            if (line) androidx.compose.material3.VerticalDivider(color = colors.outline)
            Box(Modifier.weight(weight).fillMaxSize(), Alignment.Center) { Text(words, Modifier.padding(8.dp), color = colors.onBackground, textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = MaterialTheme.typography.bodyMedium) }
        }
        val tap = if (pointer) "Click" else "Tap"
        zone(edge, if (rtl) "$tap here: the next page" else "$tap here: back a page", false)
        zone(1 - 2 * edge, "$tap in the middle: the bar, with the way back to your books, the contents, search and how it reads.\n\n" +
            (if (pointer) "Arrows, Space and the wheel turn pages; Esc leaves the book. Drag over words to choose them." else "Pull a corner to turn the page. Hold a word to choose it.") +
            "\n\n$tap anywhere to begin.", true)
        zone(edge, if (rtl) "$tap here: back a page" else "$tap here: the next page", true)
    }
}

/** The contents' own name for a place, with how far in it is. */
private fun chapterName(ob: OpenBook, chapter: Int, offset: Int): String {
    val t = ob.book.toc.filter { it.chapter < chapter || (it.chapter == chapter && it.offset <= offset) }.maxWithOrNull(compareBy({ it.chapter }, { it.offset }))
    return listOfNotNull(t?.title?.ifBlank { null }, ob.pageLabel(chapter, offset)?.let { "p. $it" }, ob.percent(chapter, offset).takeIf { it > 0 }?.let { "$it%" }).joinToString(" · ")
}

/** Find in the book: every place, in reading order, with the line around it; a tap goes there and the way back is offered. */
@Composable
internal fun FindSheet(finder: com.eumeter.eubooks.core.BookFind, words: String, onWords: (String) -> Unit, place: (com.eumeter.eubooks.core.BookFind.Hit) -> String,
                      onClose: () -> Unit, onPick: (com.eumeter.eubooks.core.BookFind.Hit) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val hits by androidx.compose.runtime.produceState<List<com.eumeter.eubooks.core.BookFind.Hit>?>(null, words) {
        value = null
        if (words.trim().length < 2) return@produceState
        kotlinx.coroutines.delay(200)
        value = withContext(Dispatchers.Default) { val job = coroutineContext; finder.find(words, limit = 500) { !job.isActive } }
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (words.isEmpty()) runCatching { focus.requestFocus() } }
    ListSheet("Find in this book", onClose, top = {
        OutlinedTextField(words, onWords, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).focusRequester(focus), singleLine = true,
            placeholder = { Text("Words in the book") }, leadingIcon = { Icon(EuIcons.Search, null) },
            trailingIcon = { if (words.isNotEmpty()) EuIconAction(EuIcons.Close, "Clear", onClick = { onWords("") }) })
    }) {
        val h = hits
        if (words.trim().length >= 2) item {
            Text(when { h == null -> "Looking…"; h.isEmpty() -> "Not in this book."; h.size == 1 -> "1 place"; h.size >= 500 -> "The first 500 places"; else -> "${h.size} places" },
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
        }
        items(h.orEmpty()) { x ->
            Column(Modifier.fillMaxWidth().clickable { onPick(x) }.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text(androidx.compose.ui.text.buildAnnotatedString {
                    append(x.line)
                    addStyle(androidx.compose.ui.text.SpanStyle(color = colors.primary, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), x.from, x.to)
                }, color = colors.onSurface)
                Text(place(x), color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

/** The keys of the reader on a computer, as its small help lists them. */
internal val KEYS = listOf(
    "Esc, Alt+Left" to "Back to your books (first closes what is open, or lets go of chosen words)",
    "Right, Down, Page Down, Space" to "The next page",
    "Left, Up, Page Up, Shift+Space" to "Back a page",
    "Home, End" to "The beginning, the end of the book",
    "Ctrl+F" to "Find in this book",
    "Ctrl+L" to "Contents",
    "Ctrl+G" to "Go to a page, or how far through",
    "F11" to "Full screen, and back",
    "Ctrl+D" to "Bookmark this page, or take the bookmark off",
    "Ctrl+C" to "Copy the chosen words",
    "F1 or ?" to "These keys",
    "The wheel" to "One push, one page",
    "A click at the page's edge" to "Turns the page",
    "A click in the middle" to "Shows or hides the bar",
    "A drag over words" to "Chooses them: Highlight, Note, Copy, Look up, Search",
    "A double click, a third click" to "Chooses a word, its paragraph",
    "Shift and a click" to "Chooses up to there",
    "A drag from the page's edge" to "Turns the page as paper",
)

/** One row of the highlights list: a tap goes there; a hold (Ctrl and a click) picks it among several; its own Remove at the end. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun NoteRow(picked: Boolean, picking: Boolean, onPick: () -> Unit, onOpen: () -> Unit, onRemove: () -> Unit, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    var ctrl by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().background(if (picked) colors.secondaryContainer else Color.Transparent)
        .pointerInput(Unit) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial); ctrl = e.keyboardModifiers.isCtrlPressed } } }
        .combinedClickable(onClick = { if (picking || ctrl) onPick() else onOpen() }, onLongClick = onPick)
        .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (picking) { androidx.compose.material3.Checkbox(picked, { onPick() }); Spacer(Modifier.width(4.dp)) }
        Row(Modifier.weight(1f).padding(vertical = 4.dp), content = content)
        if (!picking) EuIconAction(EuIcons.Close, "Remove", onClick = onRemove, tint = colors.onSurfaceVariant)
    }
}

/**
 * THE READER'S BAR, over the page: the way back to the books with the book's name and the chapter one is in, find,
 * bookmark and more at the top; at the foot where one is, a line to move through the book by, and contents, highlights
 * and how it reads. It shows when a book opens and when the pointer moves, and fades while one reads.
 */
@Composable
private fun ReaderBars(ob: OpenBook, title: String, pos: Pos?, onLarge: (() -> Unit)?, marked: Boolean, onMark: () -> Unit, onClose: () -> Unit, onSheet: (String) -> Unit, onAbout: () -> Unit, onPercent: (Int) -> Unit,
                       onGoTo: () -> Unit = {}, onCover: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val host = LocalHost.current
    val tip: com.eumeter.look.EuTooltip? = if (host.pointer) com.eumeter.look.EuMouseTooltip else null
    val page = pos?.let { ob.pages[it.chapter]?.pages?.getOrNull(it.page) }
    val chapter = page?.let { pg -> ob.book.toc.filter { it.chapter < pg.chapter || (it.chapter == pg.chapter && it.offset <= pg.start) }.maxWithOrNull(compareBy({ it.chapter }, { it.offset }))?.title?.ifBlank { null } }
    Column(Modifier.fillMaxSize()) {
        Surface(color = colors.surface, tonalElevation = 2.dp) {
            com.eumeter.look.EuTopBar(title, onBack = onClose, divider = false, sub = chapter) {
                if (onLarge != null) EuIconAction(BookGlyphs.Larger, "Look closer", onClick = onLarge, tooltip = tip)
                if (!ob.base.fixed) EuIconAction(EuIcons.Search, "Find in this book", onClick = { onSheet("find") }, tooltip = tip)
                EuIconAction(if (marked) BookGlyphs.Bookmarked else BookGlyphs.Bookmark, if (marked) "Remove the bookmark" else "Bookmark this page", onClick = onMark, tooltip = tip)
                var more by remember { mutableStateOf(false) }
                Box {
                    EuIconAction(EuIcons.More, "More", onClick = { more = true }, tooltip = tip)
                    androidx.compose.material3.DropdownMenu(more, { more = false }) {
                        com.eumeter.look.EuMenuItem(text = { com.eumeter.look.EuLabel("About this book") }, onClick = { more = false; onAbout() })
                        com.eumeter.look.EuMenuItem(text = { com.eumeter.look.EuLabel("Go to a page") }, onClick = { more = false; onGoTo() })
                        if (onCover != null) com.eumeter.look.EuMenuItem(text = { com.eumeter.look.EuLabel("Use this page's picture as the cover") }, onClick = { more = false; onCover() })
                        host.fullScreen?.let { full -> com.eumeter.look.EuMenuItem(text = { com.eumeter.look.EuLabel("Full screen") }, onClick = { more = false; full() }) }
                        if (host.pointer) com.eumeter.look.EuMenuItem(text = { com.eumeter.look.EuLabel("Keys") }, onClick = { more = false; onSheet("keys") })
                    }
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Surface(color = colors.surface, tonalElevation = 2.dp) {
            var pct by remember(page) { mutableStateOf(page?.let { ob.percent(it) }?.toFloat() ?: 0f) }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                // where one is: the chapter's page of its pages, the printed page where the book has them, how far through
                val where = page?.let { pg -> listOfNotNull(
                    ob.pages[pg.chapter]?.pages?.size?.takeIf { !ob.pictures }?.let { n -> "Page ${pg.index + 1} of $n in this chapter" },
                    ob.pageLabel(pg.chapter, pg.start)?.let { if (ob.pictures) "Page $it of ${ob.book.chapters.size}" else "p. $it" }).joinToString(" · ") }
                if (!where.isNullOrEmpty()) Text(where, Modifier.padding(top = 6.dp), color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Slider(pct, { pct = it }, Modifier.weight(1f), valueRange = 0f..100f, onValueChangeFinished = { onPercent(pct.toInt()) },
                        // the part still to read is a line one can see on the bar, not the bar's own colour
                        colors = androidx.compose.material3.SliderDefaults.colors(inactiveTrackColor = colors.onSurface.copy(alpha = 0.22f)))
                    Spacer(Modifier.width(12.dp))
                    Text(if (pct.toInt() > 0) "${pct.toInt()}%" else "Start", color = colors.onSurfaceVariant)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    TextButton(onClick = { onSheet("contents") }) { com.eumeter.look.EuLabel("Contents") }
                    TextButton(onClick = { onSheet("notes") }) { com.eumeter.look.EuLabel("Highlights") }
                    TextButton(onClick = { onSheet("look") }) { com.eumeter.look.EuLabel("View") }
                }
            }
        }
    }
}

@Composable
internal fun ListSheet(title: String, onClose: () -> Unit, top: @Composable () -> Unit = {}, bar: (@Composable () -> Unit)? = null, foot: @Composable () -> Unit = {},
                      state: androidx.compose.foundation.lazy.LazyListState = rememberLazyListState(), content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    LocalHost.current.Back(true, onClose)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box {
            Column {
                if (bar != null) bar() else com.eumeter.look.EuTopBar(title, onBack = onClose)
                top()
                LazyColumn(Modifier.fillMaxSize(), state = state, content = content)
            }
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp)) { foot() }
        }
    }
}

/**
 * CONTINUOUS READING: the same laid-out lines, one long column (pages laid out
 * with no margins at top or foot, so the text runs on). Highlights, links and
 * selecting work as on pages.
 */
@Composable
private fun ScrollReading(
    ob: OpenBook, at: Pos, marksIn: (Int) -> List<Marked>, look: PageLook, selection: IntRange?, selChapter: Int, selColor: Color,
    ensure: suspend (Int) -> ChapterPages?,
    onTap: (Page, Offset, Float) -> Unit, onPress: (Page, Offset) -> Unit, onMove: (Page, Offset) -> Unit, onEnd: (Page) -> Unit,
    onPlace: (Int, Int) -> Unit,
) {
    // every chapter is laid out as it comes into reach
    LaunchedEffect(Unit) { for (c in ob.book.chapters.indices) ensure(c) }
    val all = ob.book.chapters.indices.flatMap { c -> ob.pages[c]?.pages.orEmpty() }
    val first = remember { all.indexOfFirst { it.chapter == at.chapter && it.index == at.page }.coerceAtLeast(0) }
    val list = rememberLazyListState(first)
    LaunchedEffect(list.firstVisibleItemIndex, all.size) { all.getOrNull(list.firstVisibleItemIndex)?.let { onPlace(it.chapter, it.index) } }
    LazyColumn(Modifier.fillMaxSize(), state = list) {
        items(all, key = { "${it.chapter}:${it.index}" }) { page ->
            // the page is as tall as its words: the next one's carry straight on
            val h = page.pieces.maxOfOrNull { p -> when (p) { is TextPiece -> p.y + p.height; is PicturePiece -> p.y + p.h; is RulePiece -> p.y + 4 } } ?: 1f
            val hDp = with(LocalDensity.current) { h.toDp() }
            Canvas(Modifier.fillMaxWidth().height(hDp).pointerInput(page) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val long = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        var r: Boolean? = null
                        while (r == null) {
                            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                            r = when { c == null || !c.pressed -> true; (c.position - down.position).getDistance() > viewConfiguration.touchSlop -> false; else -> null }
                        }
                        r
                    }
                    when (long) {
                        true -> onTap(page, down.position, size.width.toFloat())
                        null -> {
                            onPress(page, down.position)
                            while (true) {
                                val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (!c.pressed) break
                                onMove(page, c.position); c.consume()
                            }
                            onEnd(page)
                        }
                        false -> {}   // a scroll: the list's
                    }
                }
            }) { drawPage(page, look, marksIn(page.chapter), if (page.chapter == selChapter) selection else null, selColor, null) }
        }
    }
}
