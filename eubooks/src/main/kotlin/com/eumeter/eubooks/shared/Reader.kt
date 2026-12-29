package com.eumeter.eubooks

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.gestures.animateScrollBy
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.focus.onFocusChanged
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
import androidx.compose.ui.input.pointer.isShiftPressed as pointerShift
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
import com.eumeter.eubooks.core.ParaKind
import com.eumeter.eubooks.core.Para
import com.eumeter.eubooks.core.Book
import com.eumeter.eubooks.core.Picture
import com.eumeter.eubooks.core.Annotation
import com.eumeter.eubooks.core.Epub
import com.eumeter.eubooks.core.Kind
import com.eumeter.eubooks.core.KindleSource
import com.eumeter.eubooks.core.Placement
import com.eumeter.look.EuIconAction
import com.eumeter.look.EuIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/** One open book: its pages per chapter (for the current page size and text size), laid out as needed. */
internal class OpenBook(val book: Book, val id: String, /** The same book set as text, whose places are what is kept; [book] itself unless a PDF's own pages are shown. */ val base: Book = book) {
    /** Pages that are pictures and nothing else: shown edge to edge, only the ones near the open one held. */
    val pictures = book.fixed && book.chapters.let { c -> c.isNotEmpty() && (0 until minOf(c.size, 5)).all { i -> c[i].blocks.let { b -> b.isNotEmpty() && b.all { it is Picture } } } }
    private val printed get() = base !== book
    /** A place in the book's text → the printed page it is on, and back. */
    fun fromBase(c: Int, o: Int): Pair<Int, Int> = if (!printed) c.coerceIn(0, (book.chapters.size - 1).coerceAtLeast(0)) to o
        else ((base.pages.firstOrNull { it.chapter == c && it.offset == o } ?: base.pages.lastOrNull { it.chapter < c || it.chapter == c && it.offset <= o })?.label?.toIntOrNull()?.minus(1) ?: 0).coerceIn(0, (book.chapters.size - 1).coerceAtLeast(0)) to 0
    fun toBase(c: Int, o: Int): Pair<Int, Int> = if (!printed) c to o else base.pages.firstOrNull { it.label == "${c + 1}" }?.let { it.chapter to it.offset } ?: (0 to 0)
    /** The printed page a place is on, as the book numbers it; null when it has none. */
    fun pageLabel(c: Int, o: Int): String? = if (pictures) "${c + 1}" else book.pages.lastOrNull { it.chapter < c || it.chapter == c && it.offset <= o }?.label
    val pages = mutableStateMapOf<Int, ChapterPages>()
    var specKey: PageSpec? = null
    /**
     * WHAT THE BOOK'S FIRST FRAME NEEDS FROM THE DISK, read while the book is being opened (off the thread that draws)
     * and handed over here: this device's place in it and its highlights. They were read as the book was first drawn,
     * every place and every highlight of every book on the drawing thread: with a Kindle life on the disk that one
     * frame took a fifth of a second (the second walk, a book with 330 highlights among 5,000).
     */
    var first: Pair<Place?, List<Annotation>>? = null
    /** Where the highlight it was opened for stands; and another device's place in it, when that is news. */
    var toward: Pair<Int, Int>? = null
    var other: Place? = null
    /** The chapters that carry readings over words (ruby). Their text no longer holds the readings, so a highlight made when it did is looked for by its words (core Refind). */
    val readings: Set<Int> by lazy { base.chapters.indices.filter { c -> base.chapters[c].blocks.any { it is Para && it.rubies.isNotEmpty() } }.toSet() }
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

/**
 * The book's highlights as they lie in the text that is open: those made in another file of it found by their words
 * (Store.within), and those of a text this device set itself ([moves]) or whose readings are no part of it any more
 * looked for where the letters have moved (core Refind). Nothing is written.
 */
private fun placedIn(ob: OpenBook, store: Store, moves: Boolean): List<Annotation> { val chapters = ob.base.chapters
    val folded by lazy { com.eumeter.eubooks.core.BookText(chapters.map { it.text }) }
    return store.within(store.notes(ob.id), ob.id, chapters).map { a ->
        if (!(moves || a.anchor?.chapter in ob.readings) || a.anchor == null || a.placement == Placement.UNPLACED) return@map a
        // (a bookmark kept by a PDF's page, from when eubooks showed the pages themselves, has no words: it is where that page begins in the book made of it)
        if (a.anchor!!.exact.isEmpty() && com.eumeter.eubooks.core.PdfPlace.isPage(a.anchor!!.chapter)) return@map com.eumeter.eubooks.core.PdfPlace.inBook(com.eumeter.eubooks.core.PdfPlace.page(a.anchor!!.chapter), chapters)
            ?.let { (c, o) -> a.copy(anchor = a.anchor!!.copy(chapter = c, start = o, end = o)) } ?: a.copy(placement = Placement.UNPLACED)
        val at = com.eumeter.eubooks.core.Refind.at(a.anchor!!, chapters)
        // (never drawn over words that are not its own)
        if (com.eumeter.eubooks.core.Refind.stands(at, chapters)) a.copy(anchor = at)
        else com.eumeter.eubooks.core.Refind.inOther(a.anchor!!, chapters) { folded }?.let { a.copy(anchor = it.anchor, placement = if (it.sure) a.placement else Placement.CHECK) } ?: a.copy(placement = Placement.UNPLACED) }
}

/**
 * THE FIRST BOOK OF A SITTING OPENS AS QUICKLY AS THE NEXT: more than half of that press was Java loading the reading
 * page's code (profiled 2026-12-27), on the window's own thread. It is loaded once the shelf is up, on another thread, and
 * no frame is spent on it. The thread it was done on, for a test.
 */
@Volatile internal var readerReady: Thread? = null
    private set
internal fun makeReaderReady() { if (readerReady != null) return; readerReady = Thread.currentThread() }

@Composable
fun ReaderScreen(shelved: Shelved, store: Store, at: Pair<Int, Int>? = null, onNotes: Boolean = false, /** A highlight not placed in this copy, whose place the person is about to find. */ placing: Annotation? = null,
                 /** Opened at this highlight, wherever it stands in this file. */ toward: Annotation? = null, /** About this book is asked for; where to come back to when the book was only being looked at (null: the place kept). */ onAbout: (Pair<Int, Int>?) -> Unit = {}, onClose: () -> Unit) {
    val host = LocalHost.current
    // A PDF OPENS AS THE BOOK MADE OF IT (core PdfBook), in this one reader, like any book: its contents, its type and
    // paper, its highlights. Its own pages are one action away (⋮ › The original pages), in the person's PDF reader.
    // A SCAN has no words to make a book of: it is handed to that reader at once, and said.
    var opened by remember { mutableStateOf<OpenBook?>(null) }
    var failed by remember { mutableStateOf<String?>(null) }
    var pdf by remember { mutableStateOf<java.io.File?>(null) }
    var scan by remember { mutableStateOf<java.io.File?>(null) }
    LaunchedEffect(shelved.id) {
        failed = null; opened = null; scan = null
        runCatching { withContext(Dispatchers.IO) {
            val b = store.ready(shelved)
            b.trouble?.let { throw com.eumeter.eubooks.core.BookException(it) }
            val set = Epub.open(b.read!!); set.pages; set.toc   // the printed pages' numbers and the contents (made from headings where the book has none), read here and not while drawing
            pdf = b.pdf
            if (b.pdf != null && set.fixed) { set.close(); scan = b.pdf; return@withContext null }
            OpenBook(set, b.id).also { o ->
                // (and how long the book is, which the page's foot and the bar ask at once: every chapter's length)
                // (a place or a highlight kept in another file of this book is found in this one: Store, "which book")
                val texts = o.base.chapters
                o.first = store.within(store.myPlace(b.id), b.id, texts) to placedIn(o, store, shelved.kind == com.eumeter.eubooks.core.BookKind.PDF); o.total; o.readings
                o.toward = toward?.let { t -> o.first!!.second.firstOrNull { it.uid == t.uid } ?: t }?.takeIf { it.placement != Placement.UNPLACED }?.anchor?.takeIf { it.chapter in texts.indices }?.let { it.chapter to it.start }
                o.other = store.otherPlace(b.id)?.let { p -> store.within(p, b.id, texts) }
            }
        } }.onSuccess { opened = it }.onFailure { failed = it.message ?: "This book couldn't be opened." }
    }
    if (opened == null) host.Back(true, onClose)
    scan?.let { file ->
        var handed by remember(file) { mutableStateOf<Boolean?>(null) }
        LaunchedEffect(file) { handed = host.openFile(file) }
        Box(Modifier.fillMaxSize().padding(24.dp), Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("This PDF cannot be set as a book: its pages are pictures, or its words are printed sideways." + when (handed) { true -> " It was handed to your PDF reader."; false -> " No program on this device opened it."; null -> "" },
                    color = MaterialTheme.colorScheme.onBackground, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                if (handed == true) { FilledTonalButton(onClick = { host.openFile(file) }) { Text("Open it again") }; Spacer(Modifier.height(8.dp)) }
                FilledTonalButton(onClick = onClose) { Text("Back to your books") }
            }
        }
        return
    }
    val ob = opened
    when {
        failed != null -> Box(Modifier.fillMaxSize().padding(24.dp), Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                SelectionContainer { Text(failed!!, color = MaterialTheme.colorScheme.onBackground) }
                Spacer(Modifier.height(12.dp)); FilledTonalButton(onClick = onClose) { Text("Back to your books") }
            }
        }
        ob == null -> Box(Modifier.fillMaxSize(), Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator()
                if (shelved.read == null) { Spacer(Modifier.height(16.dp)); Text("Making this book ready. A long PDF takes a minute, once.", Modifier.padding(horizontal = 24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
            }
        }
        else -> Box(Modifier.fillMaxSize()) { androidx.compose.runtime.key(ob) { Reading(ob, store, ob.toward ?: at, onNotes, onClose,
            original = pdf, moves = shelved.kind == com.eumeter.eubooks.core.BookKind.PDF, title = shelved.title, placing = placing, onAbout = onAbout) }
            if (ob.book.fixed && !ob.pictures) FixedPagesNote(Modifier.align(Alignment.TopCenter)) }
    }
}

@Composable
private fun Reading(ob: OpenBook, store: Store, at: Pair<Int, Int>?, onNotes: Boolean, close: () -> Unit,
    /** The PDF this book was made of, which the person's PDF reader shows as it was printed; null for any other book. */ original: java.io.File? = null,
    /** Highlights are looked for by their words (core Refind): this book's text was made on this device. */ moves: Boolean = false,
    /** The book's name as the shelf shows it (the person's own correction included). */ title: String = ob.book.title, placing: Annotation? = null, onAbout: (Pair<Int, Int>?) -> Unit = {}) {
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
    val start = remember { ob.first.let { if (it != null) it.first else store.myPlace(ob.id) } }
    var pos by remember { mutableStateOf<Pos?>(null) }
    var pendingOffset by remember { mutableStateOf<Pair<Int, Int>?>((at ?: start?.let { it.chapter to it.offset })?.let { (c, o) -> ob.fromBase(c, o) } ?: (0 to 0)) }
    // The very place read at. Laying the book out again (the keyboard over Find, another text size, the phone turned) keeps THIS,
    // not the start of whichever page it fell on: that start lies a little earlier each time, so the book slipped back a page.
    var kept by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    // WHERE THE PERSON WAS BEFORE A JUMP (a link, the contents, a search, the slider, Home). The "Back to 12%" chip goes
    // there, and while that chip is on the page Back and Escape go there too (the second walk: with the way back in
    // sight, Escape left the book). The chip is offered until the first page turned or for a few seconds; the place
    // itself is kept after that, at the head of Contents ("Where you were"), until it is used. Back and Escape never
    // jump once the chip is gone: they used to, for the next five turns, so leaving a book after Contents threw the
    // person back and kept that as the place.
    var cameFrom by remember { mutableStateOf(start?.takeIf { at != null && (it.chapter to it.offset) != at }?.let { ob.fromBase(it.chapter, it.offset) }) }
    var backOffered by remember { mutableStateOf(cameFrom != null) }
    // (a jump made inside the book; a book only opened at a place, from the library's highlights, is left by Back as ever)
    var jumped by remember { mutableStateOf(false) }
    var offers by remember { mutableStateOf(0) }
    LaunchedEffect(offers) { if (backOffered) { kotlinx.coroutines.delay(8000); backOffered = false } }
    // THIS SITTING: pages turned onward and since when the book is open. Opening a book is not yet reading it (core Reading)
    var turnsOn by remember { mutableStateOf(0) }
    val openedAt = remember { System.currentTimeMillis() }
    remember(ob.id) { store.opened(ob.id) }
    fun turnedOn() { turnTimes += System.currentTimeMillis(); if (turnTimes.size > 40) turnTimes.removeAt(0); turnsOn++; if (com.eumeter.eubooks.core.Reading.counts(turnsOn, System.currentTimeMillis() - openedAt)) store.reading(ob.id) }
    // opened only to look at one place (a highlight found from the library): closed again without reading on, the place in the book stays what it was
    var looking by remember { mutableStateOf(at != null && start != null) }
    val finder = remember { com.eumeter.eubooks.core.BookFind(ob.base.chapters.indices.map { i -> { ob.base.chapters[i].text } }) }
    // FINDING THE PLACE of a highlight that was kept without one (All highlights › Find its place): Find opens on its
    // first words; the place the person presses in the list becomes the highlight's place
    var placingRow by remember { mutableStateOf(placing?.takeIf { ob.base === ob.book }) }
    var words by remember { mutableStateOf(placingRow?.let { firstWords(it.quote) }.orEmpty()) }
    var found by remember { mutableStateOf<com.eumeter.eubooks.core.BookFind.Hit?>(null) }
    // every place the words were found, and which of them was gone to last: Find opens there again, and the next and the
    // one before are a press (or F3) away without the list
    var hits by remember { mutableStateOf<List<com.eumeter.eubooks.core.BookFind.Hit>>(emptyList()) }
    var hitAt by remember { mutableStateOf(-1) }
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
    // the way back from what was just done stands over every page of eubooks (Board.kt), so leaving the book leaves it
    val undoing = store.board.undo != null || store.board.busy != null
    // the bar's slider is held, or its menu is open: it stays, however long that takes
    var held by remember { mutableStateOf(false) }
    var meaning by remember { mutableStateOf<Pair<String, String>?>(null) }
    // a footnote shown over the page: its mark, its words, where it stands in the book
    var footnote by remember { mutableStateOf<Triple<String, String, Pair<Int, Int>>?>(null) }
    var limit by remember { mutableStateOf<Dir?>(null) }
    var goingTo by remember { mutableStateOf(false) }
    var said by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(said) { if (said != null) { kotlinx.coroutines.delay(5000); said = null } }
    val rtl = ob.book.rtl
    var other by remember { mutableStateOf(ob.other) }
    var notes by remember { mutableStateOf(ob.first?.second ?: store.notes(ob.id)) }
    var noting by remember { mutableStateOf(store.halfTyped(ob.id)) }
    LaunchedEffect(store.notesVersion) { notes = withContext(Dispatchers.IO) { placedIn(ob, store, moves) } }
    var large by remember { mutableStateOf<String?>(null) }
    var selection by remember { mutableStateOf<IntRange?>(null) }
    var selAnchor by remember { mutableStateOf<IntRange?>(null) }
    // the words first chosen: Shift and a click reach from them
    var selBase by remember { mutableStateOf<IntRange?>(null) }
    /** The word the keyboard stands at while words are chosen with it alone. */
    var keyTip by remember { mutableStateOf<IntRange?>(null) }
    var selChapter by remember { mutableStateOf(-1) }
    var active by remember { mutableStateOf<Annotation?>(null) }
    // the bar of a highlight shows it as it stands: changed, or removed, on another device meanwhile too
    LaunchedEffect(notes) { active?.let { a -> active = notes.firstOrNull { it.uid == a.uid } } }
    var sheet by remember { mutableStateOf(if (onNotes) "notes" else if (placingRow != null) "find" else null) }   // "contents" | "notes" | "look" | "find"
    fun keepPlace(c: Int, o: Int, percent: Int) = store.savePlace(ob.id, c, o, percent, ob.base.chapters.getOrNull(c)?.text?.let { t -> if (o in 0..t.length) t.substring(o, minOf(t.length, o + 80)) else "" }.orEmpty())
    /** The book is being left: the place it was at before it was only looked into, or the very line one is at now. */
    fun leaving() {
        if (looking && start != null) keepPlace(start.chapter, start.offset, start.percent)
        else { val p = pos ?: return; val page = ob.pages[p.chapter]?.pages?.getOrNull(p.page) ?: return
            val k = kept?.takeIf { it.first == p.chapter && ob.pages[p.chapter]?.pageOf(it.second) == p.page } ?: (p.chapter to page.start)
            ob.toBase(k.first, k.second).let { (c, o) -> keepPlace(c, o, ob.percent(page)) } }
    }
    val onClose = { leaving(); close() }
    host.Back(true, onClose)
    // Escape (Back on the phone) first lets go of what is chosen, with nothing made
    host.Back(selection != null || active != null) { selection = null; active = null }
    // (the bar does not go by itself while a small chip stands over it, the way back after a jump or an Undo: the chip
    // stands lower without the bar, so it dropped away from under the pointer reaching for it. Found by a test that
    // failed one run in three: the press went where the chip had been. The chip has its own few seconds; then the bar's
    // time begins again.)
    val chipOverBar = backOffered || undoing
    LaunchedEffect(chrome, pinned, stir, chipOverBar, held) { if (chrome && !pinned && !chipOverBar && !held) { kotlinx.coroutines.delay(if (stir == 0) 3500 else 2600); if (!overBars) chrome = false } }
    LaunchedEffect(chrome) { if (!chrome) held = false }
    var barTall by remember { mutableStateOf(0) }; val tallNow = barTall
    androidx.compose.runtime.SideEffect { store.board.foot = when {
        chrome -> 156
        // where the small bar of a highlight or of chosen words stands at the page's foot (one long column, a printed page): over it
        active != null && (store.turn == TurnStyle.SCROLL || ob.base !== ob.book) -> (tallNow / density.density).toInt() + 24
        selection != null && store.turn == TurnStyle.SCROLL -> 132
        else -> 14 } }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { store.board.foot = 14; LaidText.clear() } }
    LaunchedEffect(limit) { if (limit == Dir.PREV) { kotlinx.coroutines.delay(2600); limit = null } }
    val turn = remember { TurnState() }
    // continuous reading's own way of moving, set by it while it shows: the keys move the column by it
    val scroller = remember { arrayOfNulls<(Float) -> Unit>(1) }
    // a selection being reached over a page's end: the turn that follows keeps it
    var carrySel by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    // counts each time a place asked for (on opening, after a jump, after the book is laid out again) became a page: the
    // long column is then put at that place's line, however quickly the page came
    var landed by remember { mutableStateOf(0) }
    // whether the page (or something on it) has the keys now
    val hasKeys = remember { booleanArrayOf(false) }

    BoxWithConstraints(Modifier.fillMaxSize().background(look.paper)) {
        val wPx = constraints.maxWidth; val hPx = constraints.maxHeight
        val scroll = store.turn == TurnStyle.SCROLL
        val spec = PageSpec(wPx, hPx, store.textSize, look.ink, look.muted, colors.primary, density.density, flow = scroll,
            sans = store.sans, line = store.leading.em, margins = store.sides.times, justify = store.justify, full = ob.pictures,
            face = view.family(faces), weight = view.weight.weight, paraGap = view.paraGap.times, indentEm = view.indent.em,
            maxText = view.measure.px(store.textSize, density.density), hyphens = view.hyphens && host.hyphenates, language = ob.book.language)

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
            kept = ch to off; pos = Pos(ch, cp.pageOf(off)); pendingOffset = null; landed++
        }
        // neighbours ready before they're needed: the first frame of a turn already has both pages
        LaunchedEffect(pos?.chapter, spec) { pos?.let { p -> ensure(p.chapter + 1); ensure(p.chapter - 1) } }
        // the place is kept as the person reads
        LaunchedEffect(pos) {
            val p = pos ?: return@LaunchedEffect
            val page = ob.pages[p.chapter]?.pages?.getOrNull(p.page) ?: return@LaunchedEffect
            val k = kept?.takeIf { it.first == p.chapter && ob.pages[p.chapter]?.pageOf(it.second) == p.page } ?: (p.chapter to page.start).also { kept = it }
            withContext(Dispatchers.IO) { ob.toBase(k.first, k.second).let { (c, o) -> keepPlace(c, o, ob.percent(page)) } }
        }
        // the keys stay the book's: when a button that had them goes (the end's "Mark as read", the bar, a menu, a sheet),
        // they come back to the page, or the arrows would do nothing until the page was clicked
        // Asked once, the keys did not always land (seen in a test: Ctrl+L straight after a book opened did nothing, and
        // nothing asked again until the bar went, seconds later): so it is asked until the page is seen to have them,
        // for a second at most, and a key pressed in that second is not lost for longer than a frame.
        // (the way back's chip too: pressed with the mouse it had the keys, and went)
        // (and when the first book's hint is clicked away, and "Done with these places": what had them goes with it)
        LaunchedEffect(limit, sheet, noting, meaning, goingTo, large, active == null, selection == null, chrome, undoing, backOffered, hint, found == null) {
            if (sheet == null && noting == null && meaning == null && !goingTo && large == null) {
                var tries = 0
                while (tries++ < 60) { runCatching { focus.requestFocus() }; if (hasKeys[0]) break; androidx.compose.runtime.withFrameNanos { } }
            }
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
            // words being reached over a page's end stay chosen through that one turn, within their chapter
            if (!(carrySel && pos?.chapter == selChapter)) selection = null
            carrySel = false
            active = null; found = null; looking = false; limit = null
            if (d == Dir.NEXT && pos != p) turnedOn()
            // a page turned: the person reads here now, and the chip goes. The place left behind stays in Contents.
            backOffered = false
        }
        fun here(): Pair<Int, Int>? = pos?.let { p -> ob.pages[p.chapter]?.pages?.getOrNull(p.page)?.let { p.chapter to it.start } }
        /** The very line one is at (continuous reading: a stretch of the column is many screens' lines, and its start lies above). */
        fun line(): Pair<Int, Int>? = kept?.takeIf { k -> pos?.let { p -> k.first == p.chapter && ob.pages[p.chapter]?.pageOf(k.second) == p.page } == true } ?: here()
        fun jump(ch: Int, off: Int, keep: Boolean = true) {
            // several jumps in a row go back to where the reading was, not to the jump before. (While a page is turning or
            // being laid out there is no page to ask: the place last read at is the one, or Home straight after a turn
            // left no way back at all.)
            // (a page still turning lands first: its landing is a page turned, which takes the chip away, so it must not
            // come after the chip is offered)
            turn.finishNow()
            if (keep) { if (cameFrom == null || !backOffered) cameFrom = line() ?: kept ?: pendingOffset; backOffered = cameFrom != null; jumped = true; offers++; looking = false } else { cameFrom = null; backOffered = false }
            pendingOffset = ch to off; pos = null; selection = null; active = null; sheet = null }

        fun marksIn(ch: Int): List<Marked> = if (ob.base !== ob.book) emptyList() else notes.filter { it.kind == Kind.HIGHLIGHT && it.placement != Placement.UNPLACED && it.anchor?.chapter == ch }
            .map { Marked(it.anchor!!.start, it.anchor!!.end, Color(Mark.of(it.colour).argb).copy(alpha = if (dark) 0.36f else 0.42f), note = it.note.isNotBlank()) } +
            listOfNotNull(found?.takeIf { it.chapter == ch }?.let { Marked(it.start, it.end, colors.primary.copy(alpha = 0.45f)) })

        // a bookmark is a row as a highlight is (core/Annotation): a place with no words, the page's first words kept to know it by
        fun bookmarkHere(): Annotation? = pos?.let { p -> ob.pages[p.chapter]?.pages?.getOrNull(p.page) }?.let { pg ->
            notes.lastOrNull { it.kind == Kind.BOOKMARK && it.anchor?.let { a -> ob.fromBase(a.chapter, a.start) }?.let { (c, o) -> c == pg.chapter && o >= pg.start && (o < pg.end || o == pg.start) } == true }
        }
        fun toggleBookmark() {
            val had = bookmarkHere()
            if (had != null) { store.removeMarks(listOf(had), "Bookmark removed"); notes = notes.filter { it.uid != had.uid }; return }
            val (c, o) = here()?.let { (c, o) -> ob.toBase(c, o) } ?: return
            val text = ob.base.chapters[c].text
            val a = Annotation(uid = UUID.randomUUID().toString(), book = ob.id, kind = Kind.BOOKMARK, anchor = Anchor("", chapter = c, start = o, end = o),
                placement = Placement.PLACED, quote = text.substring(o.coerceIn(0, text.length), (o + 90).coerceAtMost(text.length)).replace('\n', ' ').replace("\uFFFC", "").trim().ifEmpty { ob.pageLabel(here()!!.first, here()!!.second)?.let { "Page $it" }.orEmpty() }, source = "eubooks")
            store.make(a); notes = notes + a
        }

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
            return notes.lastOrNull { it.kind == Kind.HIGHLIGHT && it.placement != Placement.UNPLACED && it.anchor?.chapter == page.chapter && o >= it.anchor!!.start && o <= it.anchor!!.end }   // its last letter's far edge too
        }
        // the pages there are to turn to: laid out and ready, and whether the book itself goes on
        fun more(d: Dir): Boolean {
            val p = pos ?: return false
            val cur = ob.pages[p.chapter] ?: return false
            return if (d == Dir.NEXT) p.page + 1 < cur.pages.size || p.chapter + 1 < ob.book.chapters.size else p.page > 0 || p.chapter > 0
        }
        fun go(d: Dir) = turn.launchTurn(scope, d, store.turn)
        /** Whether the next page is still this chapter's: chosen words can reach onto it. */
        fun sameChapterOn(): Boolean = pos?.let { p -> p.chapter == selChapter && p.page + 1 < (ob.pages[p.chapter]?.pages?.size ?: 0) } == true
        // THE PHONE'S VOLUME KEYS TURN PAGES while a book is read (View; on unless switched off): the lower key onward
        androidx.compose.runtime.DisposableEffect(view.volumeTurns, sheet == null && noting == null && meaning == null && !goingTo && large == null, scroll) {
            if (view.volumeTurns && sheet == null && noting == null && meaning == null && !goingTo && large == null)
                host.volumeKeys = { down -> if (hint) { hint = false; store.chooseHinted() }; if (scroll) scroller[0]?.invoke(if (down) hPx * 0.88f else -hPx * 0.88f) else go(if (down) Dir.NEXT else Dir.PREV) }
            onDispose { host.volumeKeys = null }
        }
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
                page.linkStyleAt(p, 14f * density.density)?.let { (st, mark) ->
                    val href = st.href!!
                    if (href.startsWith("http://") || href.startsWith("https://") || href.startsWith("mailto:")) host.openOutside(href)
                    else ob.book.locate(href)?.let { (c, o) ->
                        // A FOOTNOTE'S MARK (a raised figure, "[3]", an asterisk): the note is shown right here, over the
                        // page, with the way to where it stands; any other link goes there
                        val words = if (st.sup || NOTE_MARK.matches(mark.trim())) noteWords(ob.book, c, o) else null
                        if (words != null) footnote = Triple(mark.trim(), words, c to o) else jump(c, o)
                    }
                    return
                }
                highlightAt(page, p)?.let { active = it; chrome = false; return }
            }
            // back a page: the outer fifth of a window, the outer quarter of a phone's page. The next page: the whole 40% on
            // the other side, where the thumb rests (a tap at two thirds of the width used to bring the bar). Mirrored in a
            // book read from the right.
            val x = if (rtl) width - p.x else p.x
            when {
                paged && x < width * zoneBack(host.pointer) -> go(Dir.PREV)
                paged && x > width * (1 - ZONE_NEXT) -> go(Dir.NEXT)
                // moving the mouse to click for the bar had already brought it: that click keeps it, it does not put it away
                chrome && !pinned && System.currentTimeMillis() - movedIn[0] < 1500 -> { pinned = true; stir++ }
                chrome -> { chrome = false; pinned = false }
                else -> showBar(stay = true)
            }
        }
        // SELECTING: a drag over words with a mouse, a long press with a finger. It chooses words and makes nothing.
        val footSince = remember { longArrayOf(0L) }
        fun choose(page: Page, w: IntRange) { keyTip = null; selAnchor = w; selBase = w; selection = w; selChapter = page.chapter; active = null; chrome = false; pinned = false }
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
            // OVER A PAGE'S END: held at the page's foot for a moment, the page turns and the choosing goes on there
            // (within the chapter; a selection cannot cross a chapter's end)
            val now = System.currentTimeMillis()
            if (!scroll && p.y > hPx * 0.94f && sameChapterOn() && turn.dir == null) {
                if (footSince[0] == 0L) {
                    footSince[0] = now
                    // (held quite still there, nothing moves to say so: a moment later the page turns all the same)
                    scope.launch { kotlinx.coroutines.delay(700); if (footSince[0] == now && dragging && sameChapterOn() && turn.dir == null) { footSince[0] = 0L; carrySel = true; go(Dir.NEXT) } }
                } else if (now - footSince[0] > 650) { footSince[0] = 0L; carrySel = true; go(Dir.NEXT) }
            } else footSince[0] = 0L
        }
        /** The words chosen, as they stand in the book; null when nothing (or only space) is chosen. */
        fun chosenWords(): Triple<Int, Int, String>? {
            val sel = selection ?: return null
            val text = ob.book.chapters.getOrNull(selChapter)?.text ?: return null
            val s = sel.first.coerceIn(0, text.length); val e = (sel.last + 1).coerceIn(s, text.length)
            return if (e - s < 1 || text.substring(s, e).isBlank()) null else Triple(s, e, text.substring(s, e))
        }
        // the drag ends: the words stay chosen, with their small menu. NOTHING is highlighted until the person says so
        fun pressEnd() { dragging = false; selAnchor = null; footSince[0] = 0L; if (chosenWords() == null) selection = null }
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
            val (s0, e0, _) = chosenWords() ?: return
            // WORDS ALREADY HIGHLIGHTED ARE NOT HIGHLIGHTED TWICE (the second walk: the same words chosen again made a
            // second highlight, a run over them a third row, and Remove took one while the words stayed marked). As
            // Kindle does: what is chosen joins the highlights it touches into ONE, from the first word of any of them
            // to the last, in the colour just chosen, with their notes kept (one under the other).
            val text = ob.book.chapters[selChapter].text
            keyTip = null
            val (s, e, joined) = if (ob.base === ob.book) com.eumeter.eubooks.core.Highlights.join(notes, selChapter, s0, e0) else Triple(s0, e0, emptyList<Annotation>())
            val same = joined.singleOrNull()?.takeIf { it.anchor?.start == s && it.anchor?.end == e }
            val a = same?.copy(colour = m.key) ?: Annotation(uid = UUID.randomUUID().toString(), book = ob.id, kind = Kind.HIGHLIGHT,
                anchor = Anchor.of(selChapter, text, s, e), placement = Placement.PLACED, quote = text.substring(s, e),
                colour = m.key, note = joined.map { it.note.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("\n"), source = "eubooks")
            if (note) {
                // (the note's box: of the one highlight these words already are, or of a new one made when the note is
                // kept, so leaving the box leaves nothing)
                if (same != null) { selection = null; active = same; noting = Noting(same) } else noting = Noting(a, fresh = true, joins = joined)
                return
            }
            if (same != null) store.colour(listOf(same), m) else store.make(a, joined)
            store.chooseMark(m)
            notes = notes.filter { n -> joined.none { it.uid == n.uid } } + a
            selection = null; active = a
        }
        // WORDS CHOSEN WITH THE KEYBOARD ALONE (F7, as a browser's reading caret): the first word of the page, or of what was
        // just found; the arrows go from word to word and from line to line, with Shift they reach; H and N as the bar's own
        fun keyed(tip: IntRange, reach: Boolean) { keyTip = tip; val b = selBase
            if (!reach || b == null) { selBase = tip; selection = tip } else selection = minOf(b.first, tip.first)..maxOf(b.last, tip.last) }
        fun wordsByKey() {
            if (ob.base !== ob.book || ob.pictures) { said = "Words can be chosen in the text, not on these pages."; return }
            val page = pageAt(0) ?: return; val text = ob.book.chapters[page.chapter].text
            val at = found?.takeIf { it.chapter == page.chapter && it.start in page.start until page.end }?.start ?: if (scroll) kept?.takeIf { it.first == page.chapter }?.second?.coerceIn(page.start, page.end) ?: page.start else page.start
            val w = com.eumeter.eubooks.core.WordSteps.next(text, at, page.end) ?: return
            choose(page, w); selAnchor = null; keyTip = w; found = null
            if (!store.wordKeys) { store.wordKeys = true; said = "Arrows go from word to word, with Shift they reach. H highlights, N writes a note, Escape lets go." }
        }
        fun byKey(e: androidx.compose.ui.input.key.KeyEvent): Boolean {
            val tip = keyTip ?: return false; if (selection == null) { keyTip = null; return false }
            val page = pageAt(0) ?: return false; val text = ob.book.chapters[selChapter].text
            fun line(d: Int): IntRange? { val b = page.boxOf(tip.first)
                // (the next line down, over what stands between two paragraphs)
                if (b != null) for (k in 1..5) page.offsetAt(Offset(b.center.x, b.center.y + d * b.height * k), nearest = true)?.let { page.wordAt(it) }?.takeIf { if (d > 0) it.first > tip.last else it.last < tip.first }?.let { return it }
                // the page's last line, or its first: on over its end
                return if (d > 0) com.eumeter.eubooks.core.WordSteps.next(text, maxOf(page.end, tip.last + 1)) else com.eumeter.eubooks.core.WordSteps.previous(text, minOf(page.start, tip.first)) }
            val w = when (e.key) {
                Key.DirectionRight -> if (rtl) com.eumeter.eubooks.core.WordSteps.previous(text, tip.first) else com.eumeter.eubooks.core.WordSteps.next(text, tip.last + 1)
                Key.DirectionLeft -> if (rtl) com.eumeter.eubooks.core.WordSteps.next(text, tip.last + 1) else com.eumeter.eubooks.core.WordSteps.previous(text, tip.first)
                Key.DirectionDown -> line(1); Key.DirectionUp -> line(-1)
                Key.H -> { highlightChosen(store.lastMark); return true }
                Key.N -> { highlightChosen(store.lastMark, note = true); return true }
                else -> return false
            } ?: return true
            keyed(w, e.isShiftPressed)
            // past the page's end, or its start: the page follows, within the chapter
            if (!scroll && w.first >= page.end && sameChapterOn()) { carrySel = true; go(Dir.NEXT) }
            else if (!scroll && w.last < page.start && (pos?.page ?: 0) > 0) { carrySel = true; go(Dir.PREV) }
            return true
        }
        /** Removed at once, with a way back for a few seconds; kept across restarts and carried as every row is. */
        fun remove(list: List<Annotation>) {
            if (list.isEmpty()) return
            store.removeMarks(list, if (list.size == 1) "Highlight removed" else "${list.size} removed")
            notes = notes.filter { n -> list.none { it.uid == n.uid } }
            active = null
        }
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
        /** The next place the words were found at ([step] 1), or the one before (-1), without the list. */
        fun toHit(step: Int) {
            if (hits.isEmpty()) { sheet = "find"; return }
            val i = if (hitAt < 0) (if (step > 0) 0 else hits.size - 1) else hitAt + step
            if (i !in hits.indices) { said = if (step > 0) "That was the last place with those words." else "That was the first place with those words."; return }
            val h = hits[i]; hitAt = i
            ob.fromBase(h.chapter, h.start).let { (c, o) -> jump(c, o) }; found = h.takeIf { ob.base === ob.book }
        }
        fun toEnd() { val c = (ob.lengths.indices.lastOrNull { ob.lengths[it] > 0 } ?: 0); jump(c, (ob.lengths.getOrElse(c) { 1 } - 1).coerceAtLeast(0)) }

        Box(host.pageEdges(Modifier.fillMaxSize()).focusRequester(focus).onFocusChanged { hasKeys[0] = it.hasFocus }.focusable().onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown || large != null || sheet != null || noting != null || meaning != null || goingTo) return@onPreviewKeyEvent false
            val ctrl = e.isCtrlPressed || e.isMetaPressed
            if (hint) { hint = false; store.chooseHinted() }
            if (e.key == Key.F7) { wordsByKey(); return@onPreviewKeyEvent true }
            if (!ctrl && !e.isAltPressed && byKey(e)) return@onPreviewKeyEvent true
            when {
                e.key == Key.F && ctrl -> { sheet = "find"; return@onPreviewKeyEvent true }
                e.key == Key.L && ctrl -> { sheet = "contents"; return@onPreviewKeyEvent true }
                e.key == Key.C && ctrl -> { chosenWords()?.let { host.copy(it.third) } ?: active?.let { host.copy(it.anchor?.exact ?: it.quote) }; return@onPreviewKeyEvent true }
                e.key == Key.D && ctrl -> { toggleBookmark(); return@onPreviewKeyEvent true }
                e.key == Key.F1 || (e.key == Key.Slash && e.isShiftPressed) -> { sheet = "keys"; return@onPreviewKeyEvent true }
                e.key == Key.F11 -> { host.fullScreen?.invoke(); return@onPreviewKeyEvent host.fullScreen != null }
                e.key == Key.G && ctrl -> { goingTo = true; return@onPreviewKeyEvent true }
                e.key == Key.F3 -> { toHit(if (e.isShiftPressed) -1 else 1); return@onPreviewKeyEvent true }
                // THE TEXT LARGER AND SMALLER, as Ctrl + and Ctrl - make a PDF's page larger and smaller (they did nothing here)
                ctrl && (e.key == Key.Equals || e.key == Key.Plus || e.key == Key.NumPadAdd) && !ob.pictures -> { turn.finishNow(); store.chooseTextSize(store.textSize + 1); said = "Text size ${store.textSize.toInt()}"; return@onPreviewKeyEvent true }
                ctrl && (e.key == Key.Minus || e.key == Key.NumPadSubtract) && !ob.pictures -> { turn.finishNow(); store.chooseTextSize(store.textSize - 1); said = "Text size ${store.textSize.toInt()}"; return@onPreviewKeyEvent true }
                ctrl && (e.key == Key.Zero || e.key == Key.NumPad0) && !ob.pictures -> { turn.finishNow(); store.chooseTextSize(19f); said = "Text size 19"; return@onPreviewKeyEvent true }
                e.key == Key.MoveHome -> { jump(0, 0); return@onPreviewKeyEvent true }
                e.key == Key.MoveEnd -> { toEnd(); return@onPreviewKeyEvent true }
            }
            if (scroll) {
                // CONTINUOUS: the keys move the column, a screen or a few lines at a time (they did nothing)
                val by = scroller[0] ?: return@onPreviewKeyEvent false
                val lines = store.textSize * density.density * 1.5f * 3
                return@onPreviewKeyEvent when (e.key) {
                    Key.PageDown -> { by(hPx * 0.88f); true }
                    Key.PageUp -> { by(-hPx * 0.88f); true }
                    Key.Spacebar -> { by(if (e.isShiftPressed) -hPx * 0.88f else hPx * 0.88f); true }
                    Key.DirectionDown -> { by(lines); true }
                    Key.DirectionUp -> { by(-lines); true }
                    else -> false
                }
            }
            // Shift and a turning key with words chosen: the page turns and the words stay chosen, so Shift and a click
            // on the next page reaches them over the page's end
            if (e.isShiftPressed && selection != null && (e.key == Key.PageDown || e.key == Key.DirectionRight || e.key == Key.DirectionDown) && sameChapterOn()) { carrySel = true; go(Dir.NEXT); return@onPreviewKeyEvent true }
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
                        // while a small chip waits at the foot (the way back after a jump, Undo), the pointer going to it does
                        // not bring the bar over it: only the very top does
                        val chipWaits = !chrome && (backOffered || store.board.undo != null || said != null)
                        overBars = c.position.y < 64 * density.density || (c.position.y > size.height - 132 * density.density && !chipWaits)
                        val far = last == Offset.Unspecified || (c.position - last).getDistance() > 24 * density.density
                        if ((overBars || (far && now - busy > BAR_REST_MS && !chipWaits)) && !hint && selection == null && active == null) { if (!chrome) { pinned = false; movedIn[0] = now }; chrome = true; stir++ }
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
            } else if (scroll) androidx.compose.runtime.key(landed) {
                ScrollReading(ob, pos!!, ::marksIn, look, selection, selChapter, colors.primary.copy(alpha = 0.3f), scroller,
                    ensure = { ensure(it) }, onDouble = { page, p -> selectWord(page, p) },
                    onTap = { page, p, w -> tapOn(page, p, w, false) },
                    onPress = { page, p -> pressStart(page, p) }, onMove = { page, p -> pressMove(page, p) },
                    onEnd = { pressEnd() },
                    onPlace = { c, pg -> if (pos != Pos(c, pg)) { val was = pos; pos = Pos(c, pg); if (was != null && (c > was.chapter || c == was.chapter && pg > was.page)) turnedOn() } },
                    // the line at the top of the window is the place, not only the stretch of column it is in: kept when the
                    // column comes to rest, so the book opens again, and is laid out again, at that very line
                    atOffset = kept?.takeIf { it.first == pos?.chapter }?.second,
                    onLine = { c, pg, o ->
                        if (pos == Pos(c, pg) && kept != (c to o)) {
                            kept = c to o
                            ob.pages[c]?.pages?.getOrNull(pg)?.let { page -> scope.launch(Dispatchers.IO) { ob.toBase(c, o).let { (bc, bo) -> keepPlace(bc, bo, ob.percent(page)) } } }
                        }
                    })
            } else {
                val cur = pageAt(0)
                val curNow by androidx.compose.runtime.rememberUpdatedState(cur)
                PageTurner(
                    state = turn, style = store.turn,
                    canNext = pageAt(1) != null, canPrev = pageAt(-1) != null, look = look,
                    atEnd = !more(Dir.NEXT), atStart = !more(Dir.PREV), onLimit = { limit = it; chrome = false },
                    rtl = rtl,
                    drawPage = { rel ->
                        val pg = pageAt(rel)
                        drawPage(pg, look, pg?.let { marksIn(it.chapter) } ?: emptyList(), if (rel == 0 && pg?.chapter == selChapter) selection else null,
                            colors.primary.copy(alpha = 0.3f), foot(pg), head(pg), headEnd(pg), rtl)
                    },
                    onTurned = { step(it) },
                    onTap = { p, shift -> tapOn(cur, p, wPx.toFloat(), true, shift) },
                    onWords = { p -> cur?.onWords(p) == true },
                    onDouble = { p -> selectWord(cur, p) }, onTriple = { p -> selectParagraph(cur, p) },
                    onGrab = { p -> grab(cur, p) },
                    onSide = { p -> cur?.wideTableAt(p) },
                    // where a click turns the page: there each click turns at once, and no second one chooses a word
                    onZone = { p -> val x = if (rtl) wPx - p.x else p.x; x < wPx * zoneBack(host.pointer) || x > wPx * (1 - ZONE_NEXT) },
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
                                // over a table wider than the page, the wheel pushed sideways (or with Shift) moves the table
                                val ch0 = e.changes.firstOrNull()
                                val wide = ch0?.let { curNow?.wideTableAt(it.position) }
                                if (wide != null && ch0 != null && (ch0.scrollDelta.x != 0f || e.keyboardModifiers.pointerShift)) {
                                    wide.drag(-(if (ch0.scrollDelta.x != 0f) ch0.scrollDelta.x else ch0.scrollDelta.y) * 48f * density.density)
                                    e.changes.forEach { it.consume() }; continue
                                }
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
                        TextButton(onClick = { other = null; store.answered(o, ob.id); ob.fromBase(o.chapter, o.offset).let { (c, p) -> jump(c, p) } }) { Text("Go there") }
                        TextButton(onClick = { other = null; store.answered(o, ob.id) }) { Text("Stay") }
                    }
                }
            }

            // WHERE THE SMALL CHIPS STAND (the way back after a jump, Undo, what was just done): in the page's foot margin,
            // and over the bar when it shows, never on its buttons
            val chipFoot = if (chrome) 156.dp else 14.dp
            // the way back after a jump
            // (in a book read from the right the chip is its mirror: its words at the right, its cross at the left)
            val wayBack = cameFrom?.takeIf { backOffered && active == null && selection == null && !undoing && limit == null }
            // while it is offered, Back (Escape) is the way back and not the way out of the book
            // (also while another chip stands in its place for a moment; words chosen, or a highlight's bar, are let go of first)
            host.Back(backOffered && cameFrom != null && jumped && active == null && selection == null) { cameFrom?.let { (c, o) -> jump(c, o, keep = false) } }
            wayBack?.let { (c, o) ->
                androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides if (rtl) androidx.compose.ui.unit.LayoutDirection.Rtl else LocalLayoutDirection.current) {
                com.eumeter.look.EuChip(ob.percent(c, o).let { if (it > 0) "Back to $it%" else "Back to the beginning" }, onDismiss = { backOffered = false }, onText = { jump(c, o, keep = false) },
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = chipFoot))
                }
            }

            // THE PLACE FOUND, AMONG THE OTHERS: which of them this is, with the one before and the next a press away
            if (found != null && hitAt in hits.indices && active == null && selection == null && limit == null) {
                Surface(Modifier.align(Alignment.BottomCenter).padding(bottom = chipFoot + (if (wayBack != null || undoing || said != null) 52.dp else 0.dp)), shape = MaterialTheme.shapes.extraLarge, color = colors.surfaceVariant, tonalElevation = 4.dp) {
                    Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        EuIconAction(EuIcons.Previous, "The place before", onClick = { toHit(-1) }, enabled = hitAt > 0)
                        Text("Place ${hitAt + 1} of ${hits.size}", Modifier.padding(horizontal = 6.dp), color = colors.onSurface, style = MaterialTheme.typography.labelLarge)
                        EuIconAction(EuIcons.Next, "The next place", onClick = { toHit(1) }, enabled = hitAt < hits.size - 1)
                        EuIconAction(EuIcons.Close, "Done with these places", onClick = { found = null })
                    }
                }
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
                            TextButton(onClick = onClose) { com.eumeter.look.EuLabel("Back to your books") }
                        }
                    }
                }
            }

            androidx.compose.animation.AnimatedVisibility(chrome && !hint, enter = androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.fadeOut()) {
                ReaderBars(ob, title, pos, paged = !scroll, rtl = rtl, onLarge = if (ob.pictures) ({ pos?.let { large = (ob.book.chapters[it.chapter].blocks.firstOrNull() as? Picture)?.src } }) else null, marked = bookmarkHere() != null, onMark = { toggleBookmark() }, onClose = onClose, onOriginal = original?.let { f -> { if (!host.openFile(f)) said = "No program on this device opened the PDF." } },
                    onSheet = { sheet = it; chrome = false; pinned = false }, onAbout = { val at0 = line()?.let { (c, o) -> ob.toBase(c, o) }?.takeIf { looking && start != null }; leaving(); onAbout(at0) }, onHeld = { held = it },
                    onGoTo = { goingTo = true },
                    // a page that holds a picture can give the book its cover
                    onCover = (if (scroll) null else pageAt(0))?.pieces?.filterIsInstance<PicturePiece>()?.firstOrNull { it.src.isNotEmpty() }?.takeIf { ob.base === ob.book }?.let { pic -> { store.say(ob.id, com.eumeter.eubooks.core.BookState.COVER, pic.src); said = "This picture is the book's cover now." } },
                    onPercent = { pct -> toPercent(pct.toFloat()) })
            }

            // the small menus stand by the words they are about: above them where there is room, else under them
            val curPage = if (scroll) null else pageAt(0)
            // (a highlight's bar is as tall as the note it shows: measured, so it never lies on the words it is about)
            fun by(first: Int, last: Int, chapter: Int, lines: Int = 1, height: Int = 0): Modifier {
                val top = curPage?.takeIf { it.chapter == chapter }?.boxOf(first.coerceAtLeast(curPage.start))
                val bottom = curPage?.takeIf { it.chapter == chapter }?.boxOf(last.coerceAtMost((curPage.end - 1).coerceAtLeast(curPage.start)))
                if (top == null && bottom == null) return Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp)
                val barH = if (height > 0) height.toFloat() else (if (lines == 2 && wPx < 524 * density.density) 112 else 64) * density.density     // two lines on a phone's width (SelectionBar)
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
                HighlightBar(a, a.anchor?.takeIf { ob.base === ob.book }?.let { by(it.start, it.end - 1, it.chapter, height = barTall) } ?: Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp), onTall = { barTall = it },
                    // (the colour and nothing else is said: a note that came from another device meanwhile stays)
                    onColour = { m -> store.colour(listOf(a), m); store.chooseMark(m); val n = (notes.firstOrNull { it.uid == a.uid } ?: a).copy(colour = m.key); notes = notes.map { if (it.uid == n.uid) n else it }; active = n },
                    onNote = { noting = Noting(store.mark(a.uid)?.copy(anchor = a.anchor, placement = a.placement) ?: a) },
                    onCopy = { host.copy(a.words); active = null },
                    // (highlights made twice over the very same words, before they were joined, go together: the words are unmarked)
                    onRemove = { remove(listOf(a) + com.eumeter.eubooks.core.Highlights.twins(notes, a)) })
            }

            if (!undoing) said?.let { com.eumeter.look.EuChip(it, onDismiss = { said = null }, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = chipFoot)) }

            // the first time a book is opened, once: where a tap does what
            if (hint && pos != null && !scroll) ZonesHint(zoneBack(host.pointer), ZONE_NEXT, host.pointer, rtl) { hint = false; store.chooseHinted() }
        }

        meaning?.let { (w, text) ->
            host.Back(true) { meaning = null }
            AlertDialog(onDismissRequest = { meaning = null }, title = { Text(w) },
                text = { SelectionContainer { Text(text, Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) } },
                confirmButton = { TextButton(onClick = { meaning = null }) { Text("Close") } })
        }
        footnote?.let { (mark, text, at) ->
            host.Back(true) { footnote = null }
            AlertDialog(onDismissRequest = { footnote = null }, title = { Text("Note $mark") },
                text = { SelectionContainer { Text(text, Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) } },
                confirmButton = { TextButton(onClick = { footnote = null }) { Text("Close") } },
                dismissButton = { TextButton(onClick = { footnote = null; jump(at.first, at.second) }) { Text("Go to the note") } })
        }
        large?.let { src -> LargePicture(ob.book, src) { large = null } }
        noting?.let { n ->
            NoteBox(n, ob.id, store, onLeave = { noting = null }) { a, left ->
                val shown = if (a.anchor?.chapter == n.row.anchor?.chapter && a.file == n.row.file) a else a.copy(anchor = n.row.anchor, placement = n.row.placement)
                notes = notes.filter { x -> x.uid != a.uid && n.joins.none { it.uid == x.uid } } + shown
                if (n.fresh) selection = null
                active = shown.takeIf { it.placement != Placement.UNPLACED }; noting = null; if (left) said = "Note kept."
            }
        }

        if (goingTo) {
            // A PLACE BY ITS NUMBER: a printed page where the book has them, or how far through ("40%")
            var field by remember { mutableStateOf(fieldOf("")) }
            val printed = remember { ob.base.pages.isNotEmpty() || ob.pictures }
            fun there(): Boolean {
                val t = field.text.trim()
                val pct = t.removeSuffix("%").trim().toFloatOrNull()?.takeIf { t.endsWith("%") || !printed }
                if (pct != null) { toPercent(pct.coerceIn(0f, 100f)); return true }
                if (ob.pictures) { t.toIntOrNull()?.let { n -> jump((n - 1).coerceIn(0, ob.book.chapters.size - 1), 0); return true }; return false }
                val pg = ob.base.pages.firstOrNull { it.label.equals(t, true) } ?: return false
                ob.fromBase(pg.chapter, pg.offset).let { (c, o) -> jump(c, o) }; return true
            }
            var wrong by remember { mutableStateOf(false) }
            host.Back(true) { goingTo = false }
            com.eumeter.look.EuFieldBox({ goingTo = false }, "Go to a page",
                content = {
                    // (a number typed straight after Ctrl+G is whole: keys that came before the field had them are kept, Keys.kt)
                    OutlinedTextField(field, { field = it; wrong = false }, Modifier.fillMaxWidth().typedAtOnce { field = field.typed(it) }, singleLine = true, isError = wrong,
                        label = { Text(if (printed) "A page's number, or 40%" else "How far through, as in 40") },
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { if (there()) goingTo = false else wrong = true }),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done))
                    Text(when { wrong && printed -> "This book has no page with that number."; wrong -> "A number from 0 to 100."
                        ob.pictures -> "1 to ${ob.book.chapters.size}."
                        printed -> "The page numbers are the printed book's, ${ob.base.pages.first().label} to ${ob.base.pages.last().label}."
                        else -> "This book has no page numbers of its own." }, color = if (wrong) colors.error else colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                },
                confirmButton = { FilledTonalButton(onClick = { if (there()) goingTo = false else wrong = true }) { com.eumeter.look.EuLabel("Go") } },
                dismissButton = { TextButton(onClick = { goingTo = false }) { com.eumeter.look.EuLabel("Cancel") } })
        }

        when (sheet) {
            "contents" -> {
                // where one is now is marked, and the list opens there
                val hereAt = here()
                val current = hereAt?.let { (c, o) -> ob.book.toc.indices.filter { i -> ob.book.toc[i].let { it.chapter < c || (it.chapter == c && it.offset <= o) } }.maxWithOrNull(compareBy({ ob.book.toc[it].chapter }, { ob.book.toc[it].offset })) } ?: -1
                val was = cameFrom
                ListSheet("Contents", onClose = { sheet = null }, state = rememberLazyListState((current - 3).coerceAtLeast(0))) {
                    // the place a jump was made from stays here until it is used, long after its chip went
                    if (was != null) item(key = "was") {
                        Row(Modifier.fillMaxWidth().clickable { jump(was.first, was.second, keep = false) }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(ob.percent(was.first, was.second).let { if (it > 0) "Where you were: $it%" else "Where you were: the beginning" }, Modifier.weight(1f), color = colors.primary)
                            chapterName(ob, was.first, was.second).takeIf { it.isNotBlank() }?.let { Text(it, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                    }
                    items(ob.book.toc.size) { i ->
                        val t = ob.book.toc[i]
                        // a book read from the right: its contents start at the right, set in from there, how far at the left
                        androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides if (rtl) androidx.compose.ui.unit.LayoutDirection.Rtl else LocalLayoutDirection.current) {
                        Row(Modifier.fillMaxWidth().clickable { jump(t.chapter, t.offset) }.padding(start = (16 + 18 * t.depth).dp, end = 16.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(t.title, Modifier.weight(1f), color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                fontWeight = if (i == current) androidx.compose.ui.text.font.FontWeight.SemiBold else null)
                            if (i == current) Text("You are here", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                            else ob.percent(t.chapter, t.offset).takeIf { it > 0 }?.let { Text("$it%", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall) }
                        }
                        }
                    }
                    if (ob.book.tocMade) item { Text("This book brings no list of contents: these are its parts' headings.", Modifier.padding(horizontal = 16.dp, vertical = 10.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall) }
                    if (ob.book.toc.isEmpty()) item { Text("This book has no list of contents. The line at the foot of the bar moves through it, and Go to a page takes a percent.", Modifier.padding(16.dp), color = colors.onSurfaceVariant) }
                }
            }
            "notes" -> {
                val picked = com.eumeter.look.rememberEuSelection<String>()
                // read here, while the sheet is composed: the list's own block runs while it measures
                val list = notes.sortedWith(IN_BOOK)
                ListSheet("Highlights, notes and bookmarks", onClose = { if (picked.active) picked.clear() else sheet = null },
                    bar = if (picked.active) ({
                        com.eumeter.look.EuSelectionBar(picked.size, onClose = { picked.clear() }) {
                            com.eumeter.look.EuIconAction(EuIcons.Delete, "Remove these", onClick = { remove(notes.filter { it.uid in picked }); picked.clear() })
                        }
                    }) else null,
                    ) {
                    if (list.isEmpty()) item { Text(if (host.pointer) "Drag over words to choose them, then Highlight. A bookmark is in the bar that a click in the middle of the page shows." else "Hold a word to choose it, then Highlight. A bookmark is in the bar that a tap in the middle of the page shows.", Modifier.padding(16.dp), color = colors.onSurfaceVariant) }
                    else item { Text(if (host.pointer) "Hold Ctrl and click, or press and hold, to pick several." else "Press and hold one to pick several.", Modifier.padding(horizontal = 16.dp, vertical = 6.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall) }
                    items(list, key = { it.uid }) { a ->
                        val mark = a.kind == Kind.BOOKMARK
                        NoteRow(picked = a.uid in picked, picking = picked.active, onPick = { picked.toggle(a.uid) },
                            onOpen = { if (a.placement == Placement.UNPLACED && ob.base === ob.book) { placingRow = a; words = firstWords(a.quote); sheet = "find" } else a.anchor?.let { ob.fromBase(it.chapter, it.start) }?.let { (c, o) -> jump(c, o) } }, onRemove = { remove(listOf(a)) },
                            extra = { close ->
                                if (a.placement == Placement.UNPLACED && ob.base === ob.book || KindleSource.isKindle(a.source) && !mark && ob.base === ob.book) com.eumeter.look.EuMenuItem(text = { com.eumeter.look.EuLabel(if (a.placement == Placement.UNPLACED) "Find its place" else "Give it another place") }, onClick = { close(); placingRow = a; words = firstWords(a.quote); sheet = "find" })
                                if (a.placement == Placement.CHECK) com.eumeter.look.EuMenuItem(text = { com.eumeter.look.EuLabel("It is in the right place") }, onClick = { close(); store.settleMark(a, ob.id); notes = notes.map { if (it.uid == a.uid) a.copy(placement = Placement.PLACED) else it } })
                                com.eumeter.look.EuMenuItem(text = { com.eumeter.look.EuLabel("Copy") }, onClick = { close(); host.copy(a.words) })
                            }) {
                            if (mark) Icon(BookGlyphs.Bookmarked, "Bookmark", Modifier.padding(top = 3.dp).size(16.dp), tint = colors.onSurfaceVariant)
                            else Box(Modifier.padding(top = 6.dp).size(10.dp).background(Color(Mark.of(a.colour).argb), CircleShape))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                // where in the book: its chapter's name, the printed page, how far through; nothing where none is known
                                a.anchor?.takeIf { it.chapter in ob.base.chapters.indices }?.let { ob.fromBase(it.chapter, it.start) }?.let { (c, o) ->
                                    listOfNotNull(if (mark) "Bookmark" else null, chapterName(ob, c, o).ifBlank { null }).joinToString(" · ")
                                }?.takeIf { it.isNotEmpty() }?.let { Text(it, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                Text(a.words, color = colors.onSurface, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                UnderMark(a)
                                when {
                                    a.placement == Placement.UNPLACED -> Text("Not placed in this copy yet. Its menu has Find its place.", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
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
            // VIEW lies beside the page (under it on a phone), and the page stays in sight and live: every choice is seen
            // on the very page being read, not on two lines of a sample over a hidden book
            "look" -> ViewSheet(wide = wPx > 700 * density.density, onClose = { sheet = null }) {
                ReadingRows(store, beforeTurn = { turn.finishNow() }, fixed = ob.pictures, sample = false)
                Text("eubooks itself", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
                com.eumeter.look.EuThemeRow(device = host.device)
            }
            "find" -> FindSheet(finder, words, { words = it; hitAt = -1 }, at = hitAt, onHits = { hits = it }, place = { h -> ob.fromBase(h.chapter, h.start).let { (c, o) -> chapterName(ob, c, o) } }, onClose = { sheet = null; placingRow = null },
                title = if (placingRow != null) "Find its place" else "Find in this book",
                above = placingRow?.let { p -> "Press the place where these words stand, and the highlight is put there. Take words away if nothing is found.\n“" + p.quote.replace('\n', ' ').trim().take(300) + "”" }) { h ->
                val p = placingRow
                if (p != null) {
                    // the highlight goes where the person says: from the place found, as long as its words, within its paragraph
                    val text = ob.base.chapters[h.chapter].text
                    val end = (h.start + p.quote.trim().length.coerceAtLeast(h.end - h.start)).coerceAtMost(text.indexOf('\n', h.start).let { if (it < 0) text.length else it }).coerceAtLeast(h.end)
                    val n = p.copy(anchor = Anchor.of(h.chapter, text, h.start, end), placement = Placement.PLACED, colour = p.colour.ifEmpty { store.lastMark.key })
                    store.place(p, n.anchor!!, ob.id, store.lastMark.key); notes = notes.filter { it.uid != n.uid } + n; placingRow = null
                    ob.fromBase(h.chapter, h.start).let { (c, o) -> jump(c, o, keep = false) }; active = n
                } else { ob.fromBase(h.chapter, h.start).let { (c, o) -> jump(c, o) }; found = h.takeIf { ob.base === ob.book }; hitAt = hits.indexOf(h) }
            }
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
internal fun HighlightBar(a: Annotation, modifier: Modifier, /** How tall it came out, in pixels. */ onTall: (Int) -> Unit = {}, onColour: (Mark) -> Unit, onNote: () -> Unit, onCopy: () -> Unit, onRemove: () -> Unit) {
    Surface(modifier.onSizeChanged { onTall(it.height) }.padding(horizontal = 12.dp), shape = MaterialTheme.shapes.large, tonalElevation = 6.dp, shadowElevation = 6.dp) {
        // the note itself, read here: a highlight that has one is pressed to read it
        Column {
        if (a.note.isNotBlank()) NoteShown(a.note)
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

/** How much of the page's width, at the side one came from, goes back a page: a fifth of a window, a quarter of a phone's page. */
internal fun zoneBack(pointer: Boolean) = if (pointer) 0.2f else 0.25f
/** How much of the width, at the other side, turns to the next page. */
internal const val ZONE_NEXT = 0.4f

/**
 * Shown once, the first time a book is opened: what a tap does where. It covers the page whole (over a page that still
 * showed through, its small words could not be read), says the rest in plain size at the top, and draws the three
 * places as wide as they are. Any tap puts it away for good.
 */
@Composable
private fun ZonesHint(back: Float, next: Float, pointer: Boolean, rtl: Boolean, onDone: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val tap = if (pointer) "Click" else "Tap"
    Column(Modifier.fillMaxSize().background(colors.background).clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null, onClick = onDone)) {
        Text(if (pointer) "Arrows, Space and the wheel turn pages. Esc leaves the book. Drag over words to choose them."
            else "Pull a corner to turn the page as paper. Hold a word to choose it.",
            Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 40.dp, bottom = 16.dp), color = colors.onBackground, textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
        Row(Modifier.weight(1f).fillMaxWidth()) {
            @Composable fun androidx.compose.foundation.layout.RowScope.zone(weight: Float, head: String, words: String, line: Boolean) {
                if (line) androidx.compose.material3.VerticalDivider(color = colors.outline)
                Column(Modifier.weight(weight).fillMaxSize().padding(8.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                    Text(head, color = colors.onBackground, textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = MaterialTheme.typography.titleMedium)
                    if (words.isNotEmpty()) Text(words, Modifier.padding(top = 6.dp), color = colors.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
                }
            }
            val mid = 1 - back - next
            if (rtl) zone(next, "$tap here", "The next page", false) else zone(back, "$tap here", "Back a page", false)
            zone(mid, "$tap in the middle", "The bar: back to your books, contents, search, how it reads", true)
            if (rtl) zone(back, "$tap here", "Back a page", true) else zone(next, "$tap here", "The next page", true)
        }
        Text("$tap anywhere to begin", Modifier.fillMaxWidth().padding(24.dp), color = colors.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
    }
}

/** A link's own words that are a footnote's mark: a figure, alone or in brackets, or one of the printer's signs. */
internal val NOTE_MARK = Regex("""[\[(]?(\d{1,4}|[*†‡§¶]{1,3}|[a-z])[\])]?\.?""")

/**
 * The words of the note a footnote's mark leads to: the paragraph at that place, and the next where that one is only
 * the note's own number. Null when what stands there is no note one could read in a small window (a heading, a long
 * passage, nothing): the link is then followed as any other.
 */
internal fun noteWords(book: Book, chapter: Int, offset: Int): String? {
    val ch = book.chapters.getOrNull(chapter) ?: return null
    val i = ch.blockAt(offset); if (i < 0) return null
    val first = (ch.blocks[i] as? Para) ?: return null
    if (first.kind in setOf(ParaKind.H1, ParaKind.H2, ParaKind.H3)) return null
    var words = first.text.trim()
    if (NOTE_MARK.matches(words)) words = (words + " " + ((ch.blocks.getOrNull(i + 1) as? Para)?.text?.trim().orEmpty())).trim()
    return words.takeIf { it.length in 2..2400 }
}

/** Highlights in the order of the book; those with no place in it after, by where Kindle says they were (its location, else its page). */
internal val IN_BOOK: Comparator<Annotation> = compareBy<Annotation>({ it.placement == Placement.UNPLACED || (it.anchor?.chapter ?: -1) < 0 },
    { if (it.placement == Placement.UNPLACED) 0 else it.anchor?.chapter ?: 0 }, { if (it.placement == Placement.UNPLACED) 0 else it.anchor?.start ?: 0 })
    .thenBy { NUMBER.find(it.kindleLocation)?.value?.toIntOrNull() ?: Int.MAX_VALUE }.thenBy { NUMBER.find(it.kindlePage)?.value?.toIntOrNull() ?: Int.MAX_VALUE }.thenBy { it.madeAt }
private val NUMBER = Regex("\\d+")

/** The first few words of a highlight, to look for it by: enough to find it, few enough to forgive a cut end. */
internal fun firstWords(quote: String): String = quote.replace('\n', ' ').trim().split(Regex("\\s+")).take(6).joinToString(" ").trim('“', '”', '"', '\'', '.', ',', ';', ':', '…', ' ')

/** The contents' own name for a place, with how far in it is. */
private fun chapterName(ob: OpenBook, chapter: Int, offset: Int): String {
    val t = ob.book.toc.filter { it.chapter < chapter || (it.chapter == chapter && it.offset <= offset) }.maxWithOrNull(compareBy({ it.chapter }, { it.offset }))
    return listOfNotNull(t?.title?.ifBlank { null }, ob.pageLabel(chapter, offset)?.let { "p. $it" }, ob.percent(chapter, offset).takeIf { it > 0 }?.let { "$it%" }).joinToString(" · ")
}

/** Find in the book: every place, in reading order, with the line around it; a tap goes there and the way back is offered. */
@Composable
internal fun FindSheet(finder: com.eumeter.eubooks.core.BookFind, words: String, onWords: (String) -> Unit, place: (com.eumeter.eubooks.core.BookFind.Hit) -> String,
                      onClose: () -> Unit, title: String = "Find in this book", /** Said over the field: what is being looked for and why. */ above: String? = null,
                      /** Which of the places was gone to last: the list opens there, and it is marked. */ at: Int = -1,
                      /** The places, once they are found (for the next one and the one before, without the list). */ onHits: (List<com.eumeter.eubooks.core.BookFind.Hit>) -> Unit = {},
                      onPick: (com.eumeter.eubooks.core.BookFind.Hit) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val hits by androidx.compose.runtime.produceState<List<com.eumeter.eubooks.core.BookFind.Hit>?>(null, words) {
        value = null
        if (words.trim().length < 2) return@produceState
        kotlinx.coroutines.delay(200)
        value = withContext(Dispatchers.Default) { val job = coroutineContext; finder.find(words, limit = 500) { !job.isActive } }
    }
    // read here, while the sheet is composed: the list's own block runs while it measures, where places found just then
    // (on the thread that looked for them) would be missed or met as two lengths at once
    val h = hits
    // THE LIST OPENS WHERE IT WAS LEFT: at the place gone to last, not at its top each time
    val list = rememberLazyListState()
    val opened = remember { booleanArrayOf(false) }
    LaunchedEffect(h) {
        if (h != null) { onHits(h); if (!opened[0] && at in h.indices) runCatching { list.scrollToItem((at - 1).coerceAtLeast(0)) }; opened[0] = true }
    }
    // what stands in the field, with its caret (words typed before the field had the keys go in at the caret, Keys.kt)
    var field by remember { mutableStateOf(fieldOf(words)) }
    if (field.text != words) field = fieldOf(words)
    val empty = remember { words.isEmpty() }
    ListSheet(title, onClose, state = list, keys = false, top = {
        if (above != null) SelectionContainer { Text(above, Modifier.padding(horizontal = 16.dp, vertical = 6.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 6, overflow = TextOverflow.Ellipsis) }
        OutlinedTextField(field, { field = it; if (it.text != words) onWords(it.text) }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
            .typedAtOnce(wanted = empty) { e -> field = field.typed(e); onWords(field.text) }, singleLine = true,
            placeholder = { Text("Words in the book") }, leadingIcon = { Icon(EuIcons.Search, null) },
            trailingIcon = { if (words.isNotEmpty()) EuIconAction(EuIcons.Close, "Clear", onClick = { onWords("") }) })
    }) {
        if (words.trim().length >= 2) item {
            Text(when { h == null -> "Looking…"; h.isEmpty() -> "Not in this book."; h[0].apart -> "Not side by side in this book. " + (if (h.size == 1) "1 paragraph has them all" else if (h.size >= 500) "The first 500 paragraphs that have them all" else "${h.size} paragraphs have them all"); h.size == 1 -> "1 place"; h.size >= 500 -> "The first 500 places"; else -> "${h.size} places" },
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
        }
        itemsIndexed(h.orEmpty()) { i, x ->
            Column(Modifier.fillMaxWidth().background(if (i == at) colors.surfaceVariant else Color.Transparent).clickable { onPick(x) }.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text(androidx.compose.ui.text.buildAnnotatedString {
                    append(x.line)
                    addStyle(androidx.compose.ui.text.SpanStyle(color = colors.primary, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), x.from, x.to)
                }, color = colors.onSurface)
                Text(if (i == at) listOfNotNull(place(x).ifBlank { null }, "you went here last").joinToString(" · ") else place(x), color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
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
    "F3, Shift+F3" to "The next place found, the one before",
    "Ctrl and +, Ctrl and -, Ctrl+0" to "The text larger, smaller, as it came",
    "Ctrl+L" to "Contents",
    "Ctrl+G" to "Go to a page, or how far through",
    "F11" to "Full screen, and back",
    "Ctrl+D" to "Bookmark this page, or take the bookmark off",
    "Ctrl+C" to "Copy the chosen words",
    "F7" to "Choose words with the keyboard: arrows from word to word and line to line, Shift and an arrow reach further, H highlights, N writes a note, Escape lets go",
    "F1 or ?" to "These keys",
    "The wheel" to "One push, one page",
    "A click at the page's side" to "Turns the page, each click at once",
    "A click in the middle" to "Shows or hides the bar",
    "A drag over words" to "Chooses them: Highlight, Note, Copy, Look up, Search",
    "A double click, a third click" to "In the middle of the page: chooses a word, its paragraph",
    "Shift and a click" to "Chooses up to there",
    "Shift and Page Down, with words chosen" to "Turns the page and keeps them chosen: Shift and a click then reaches over the page's end",
    "A drag from the page's edge" to "Turns the page as paper",
)

/**
 * One row of the highlights list: a tap goes there; a hold (Ctrl and a click) picks it among several. What else can be
 * done to it is behind its own small menu at the end ([extra], then Remove): an X that removed at one press, right by
 * the place one presses to open, took highlights away by accident.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun NoteRow(picked: Boolean, picking: Boolean, onPick: () -> Unit, onOpen: () -> Unit, onRemove: () -> Unit,
                     extra: @Composable (close: () -> Unit) -> Unit = {}, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    val host = LocalHost.current
    var ctrl by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    host.Back(menu) { menu = false }
    Row(Modifier.fillMaxWidth().background(if (picked) colors.secondaryContainer else Color.Transparent)
        .pointerInput(Unit) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial); ctrl = e.keyboardModifiers.isCtrlPressed } } }
        .combinedClickable(onClick = { if (picking || ctrl) onPick() else onOpen() }, onLongClick = onPick)
        .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (picking) { androidx.compose.material3.Checkbox(picked, { onPick() }); Spacer(Modifier.width(4.dp)) }
        Row(Modifier.weight(1f).padding(vertical = 4.dp), content = content)
        if (!picking) Box {
            EuIconAction(EuIcons.More, "More for this one", onClick = { menu = true }, tint = colors.onSurfaceVariant)
            androidx.compose.material3.DropdownMenu(menu, { menu = false }) {
                extra { menu = false }
                com.eumeter.look.EuMenuItem(text = { com.eumeter.look.EuLabel("Remove", color = colors.error) }, onClick = { menu = false; onRemove() })
            }
        }
    }
}

/**
 * THE READER'S BAR, over the page: the way back to the books with the book's name and the chapter one is in, find,
 * bookmark and more at the top; at the foot where one is, a line to move through the book by, and contents, highlights
 * and how it reads. It shows when a book opens and when the pointer moves, and fades while one reads.
 */
@Composable
private fun ReaderBars(ob: OpenBook, title: String, pos: Pos?, /** Read as pages (not one long column): the bar says which page of the chapter. */ paged: Boolean, /** A book read from the right: the line through the book runs from the right too. */ rtl: Boolean, onLarge: (() -> Unit)?, marked: Boolean, onMark: () -> Unit, onClose: () -> Unit, onSheet: (String) -> Unit, onAbout: () -> Unit, onPercent: (Int) -> Unit, /** The slider is held or the menu is open: the bar must not go. */ onHeld: (Boolean) -> Unit = {},
                       onGoTo: () -> Unit = {}, onCover: (() -> Unit)? = null, /** A book made of a PDF: the PDF itself, opened in the person's PDF reader. */ onOriginal: (() -> Unit)? = null) {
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
                androidx.compose.runtime.DisposableEffect(more) { if (more) onHeld(true); onDispose { if (more) onHeld(false) } }
                // Escape (Back) with the menu open closes the menu, not the book
                host.Back(more) { more = false }
                Box {
                    EuIconAction(EuIcons.More, "More", onClick = { more = true }, tooltip = tip)
                    androidx.compose.material3.DropdownMenu(more, { more = false }) {
                        com.eumeter.look.EuMenuItem(text = { com.eumeter.look.EuLabel("About this book") }, onClick = { more = false; onAbout() })
                        com.eumeter.look.EuMenuItem(text = { com.eumeter.look.EuLabel("Go to a page") }, onClick = { more = false; onGoTo() })
                        if (onOriginal != null) com.eumeter.look.EuMenuItem(text = { com.eumeter.look.EuLabel("The original pages") }, onClick = { more = false; onOriginal() })
                        if (onCover != null) com.eumeter.look.EuMenuItem(text = { com.eumeter.look.EuLabel("Use this page's picture as the cover") }, onClick = { more = false; onCover() })
                        host.fullScreen?.let { full -> com.eumeter.look.EuMenuItem(text = { com.eumeter.look.EuLabel("Full screen") }, onClick = { more = false; full() }) }
                        if (host.pointer) com.eumeter.look.EuMenuItem(text = { com.eumeter.look.EuLabel("Keys") }, onClick = { more = false; onSheet("keys") })
                    }
                }
            }
        }
        Spacer(Modifier.weight(1f))
        androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides if (rtl) androidx.compose.ui.unit.LayoutDirection.Rtl else LocalLayoutDirection.current) {
        Surface(color = colors.surface, tonalElevation = 2.dp) {
            var pct by remember(page) { mutableStateOf(page?.let { ob.percent(it) }?.toFloat() ?: 0f) }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                // where one is: the chapter's page of its pages, the printed page where the book has them, how far through
                val where = page?.let { pg -> listOfNotNull(
                    ob.pages[pg.chapter]?.pages?.size?.takeIf { !ob.pictures && paged }?.let { n -> "Page ${pg.index + 1} of $n in this chapter" },
                    ob.pageLabel(pg.chapter, pg.start)?.let { if (ob.pictures) "Page $it of ${ob.book.chapters.size}" else "p. $it" }).joinToString(" · ") }
                if (!where.isNullOrEmpty()) Text(where, Modifier.padding(top = 6.dp), color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Slider(pct, { pct = it; onHeld(true) }, Modifier.weight(1f), valueRange = 0f..100f, onValueChangeFinished = { onHeld(false); onPercent(pct.toInt()) },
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
}

/**
 * VIEW, OVER THE LIVE PAGE: a sheet at the window's side where there is room, at the foot of a phone's screen, with the
 * page still showing beside or above it. A press on the page puts it away.
 */
@Composable
private fun ViewSheet(wide: Boolean, onClose: () -> Unit, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    LocalHost.current.Back(true, onClose)
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null, onClickLabel = "Close View", onClick = onClose))
        Surface((if (wide) Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(380.dp) else Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.58f))
            // a press on the sheet itself is the sheet's, never the page's under it
            .pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent() } } },
            color = MaterialTheme.colorScheme.surface, tonalElevation = 3.dp, shadowElevation = 12.dp) {
            Column {
                com.eumeter.look.EuTopBar("View", onBack = onClose)
                Column(Modifier.fillMaxWidth().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(16.dp), content = content)
            }
        }
    }
}

@Composable
internal fun ListSheet(title: String, onClose: () -> Unit, top: @Composable () -> Unit = {}, bar: (@Composable () -> Unit)? = null, foot: @Composable () -> Unit = {},
                      state: androidx.compose.foundation.lazy.LazyListState = rememberLazyListState(),
                      /** The list itself has the keys (Contents, the highlights, View, Keys); false where a field of the sheet is typed in (Find), which still gets Page Down and the rest. */
                      keys: Boolean = true, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    val host = LocalHost.current
    host.Back(true, onClose)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box {
            // every sheet of a book or a PDF answers the keys as the shelf does, and shows where one is in it (Keys.kt, eu-look's scrollbar)
            Column(Modifier.listKeys(state, free = true, typing = keys, toStart = { state.scrollToItem(0) }, toEnd = { state.scrollToItem((state.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)) }, onFind = {}, onType = {})) {
                if (bar != null) bar() else com.eumeter.look.EuTopBar(title, onBack = onClose)
                top()
                Box(Modifier.fillMaxSize()) {
                    LazyColumn(Modifier.fillMaxSize(), state = state, content = content)
                    host.Scrollbar(state, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                }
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
    /** Filled while this shows: moves the column by so many pixels (the keys, the phone's volume keys). */ scroller: Array<((Float) -> Unit)?>,
    ensure: suspend (Int) -> ChapterPages?, onDouble: (Page, Offset) -> Unit,
    onTap: (Page, Offset, Float) -> Unit, onPress: (Page, Offset) -> Unit, onMove: (Page, Offset) -> Unit, onEnd: (Page) -> Unit,
    onPlace: (Int, Int) -> Unit,
    /** The place to open at within [at]'s stretch of the column (a chapter offset): its line comes to the top. */ atOffset: Int? = null,
    /** The column came to rest: chapter, stretch, and the chapter offset of the line now at the top. */ onLine: (Int, Int, Int) -> Unit = { _, _, _ -> },
) {
    // every chapter is laid out as it comes into reach
    LaunchedEffect(Unit) { for (c in ob.book.chapters.indices) ensure(c) }
    val all = ob.book.chapters.indices.flatMap { c -> ob.pages[c]?.pages.orEmpty() }
    val first = remember { all.indexOfFirst { it.chapter == at.chapter && it.index == at.page }.coerceAtLeast(0) }
    val list = rememberLazyListState(first, remember { all.getOrNull(first)?.takeIf { it.chapter == at.chapter && it.index == at.page }?.let { pg -> atOffset?.let { pg.lineTop(it) } }?.toInt() ?: 0 })
    val allNow by androidx.compose.runtime.rememberUpdatedState(all)
    val lineNow by androidx.compose.runtime.rememberUpdatedState(onLine)
    LaunchedEffect(list) {
        androidx.compose.runtime.snapshotFlow { list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset }.collectLatest { (i, dy) ->
            kotlinx.coroutines.delay(300)
            allNow.getOrNull(i)?.let { pg -> lineNow(pg.chapter, pg.index, pg.lineAt(dy.toFloat())) }
        }
    }
    val mover = rememberCoroutineScope()
    androidx.compose.runtime.DisposableEffect(list) {
        scroller[0] = { dy -> mover.launch { list.animateScrollBy(dy) } }
        onDispose { scroller[0] = null }
    }
    // the last click of a mouse: a second one on the same spot chooses the word there
    val click = remember { longArrayOf(0L) }; val clickAt = remember { floatArrayOf(0f, 0f) }
    LaunchedEffect(list.firstVisibleItemIndex, all.size) { all.getOrNull(list.firstVisibleItemIndex)?.let { onPlace(it.chapter, it.index) } }
    LazyColumn(Modifier.fillMaxSize(), state = list) {
        items(all, key = { "${it.chapter}:${it.index}" }) { page ->
            // the page is as tall as its words: the next one's carry straight on
            val h = page.pieces.maxOfOrNull { p -> when (p) { is TextPiece -> p.y + p.height; is PicturePiece -> p.y + p.h; is RulePiece -> p.y + 4; is GridPiece -> p.box.y + p.box.h + 14f } } ?: 1f
            val hDp = with(LocalDensity.current) { h.toDp() }
            Canvas(Modifier.fillMaxWidth().height(hDp).pointerInput(page) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    // a table wider than the column: a drag sideways on it moves the table (with a mouse, from beside its words)
                    val wide = page.wideTableAt(down.position)
                    if (down.type == androidx.compose.ui.input.pointer.PointerType.Mouse) {
                        // A MOUSE: a drag chooses words (the wheel moves the column), a second click a word. Only a long
                        // hold chose anything here before.
                        var moved = false
                        var lastX = down.position.x; val beside = wide != null && !page.onWords(down.position)
                        while (true) {
                            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!c.pressed) break
                            if (beside) { if (moved || (c.position - down.position).getDistance() > viewConfiguration.touchSlop) { if (!moved) { moved = true; lastX = c.position.x }; wide?.drag(c.position.x - lastX); lastX = c.position.x; c.consume() }; continue }
                            if (!moved && (c.position - down.position).getDistance() > viewConfiguration.touchSlop) { moved = true; onPress(page, down.position) }
                            if (moved) { onMove(page, c.position); c.consume() }
                        }
                        val now = System.currentTimeMillis()
                        when {
                            moved && beside -> {}
                            moved -> onEnd(page)
                            now - click[0] < viewConfiguration.doubleTapTimeoutMillis && kotlin.math.abs(down.position.x - clickAt[0]) < 12 * density && kotlin.math.abs(down.position.y - clickAt[1]) < 12 * density -> { click[0] = 0L; onDouble(page, down.position) }
                            else -> { click[0] = now; clickAt[0] = down.position.x; clickAt[1] = down.position.y; onTap(page, down.position, size.width.toFloat()) }
                        }
                        return@awaitEachGesture
                    }
                    var side = false
                    val long = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        var r: Boolean? = null
                        while (r == null) {
                            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                            r = when { c == null || !c.pressed -> true; (c.position - down.position).getDistance() > viewConfiguration.touchSlop -> { side = wide != null && (c.position - down.position).let { kotlin.math.abs(it.x) > kotlin.math.abs(it.y) }; if (side) c.consume(); false }; else -> null }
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
                        false -> if (side) {
                            var lastX = currentEvent.changes.firstOrNull { it.id == down.id }?.position?.x ?: down.position.x
                            while (true) {
                                val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (!c.pressed) break
                                wide?.drag(c.position.x - lastX); lastX = c.position.x; c.consume()
                            }
                        }   // otherwise a scroll: the list's
                    }
                }
            }) { drawPage(page, look, marksIn(page.chapter), if (page.chapter == selChapter) selection else null, selColor, null) }
        }
    }
}

/**
 * Said over an EPUB whose pages are fixed designs with words laid on them (a picture book, a textbook page): eubooks
 * draws such a page only when it is one picture (a comic); otherwise its words and pictures are shown in order.
 */
@Composable
internal fun FixedPagesNote(modifier: Modifier = Modifier) {
    var shown by remember { mutableStateOf(true) }
    if (shown) com.eumeter.look.EuChip("This book's pages are fixed designs. eubooks can't draw them as designed yet: their words and pictures are shown in order", onDismiss = { shown = false }, modifier = modifier.padding(12.dp), lines = 2)
}
