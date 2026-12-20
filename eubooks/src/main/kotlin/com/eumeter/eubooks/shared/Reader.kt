package com.eumeter.eubooks

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
fun ReaderScreen(shelved: Shelved, store: Store, at: Pair<Int, Int>? = null, onNotes: Boolean = false, onClose: () -> Unit) {
    val host = LocalHost.current
    var opened by remember { mutableStateOf<OpenBook?>(null) }
    var failed by remember { mutableStateOf<String?>(null) }
    var own by remember { mutableStateOf(store.printed(shelved.id)) }
    var both by remember { mutableStateOf(false) }
    LaunchedEffect(shelved.id, own) {
        failed = null; opened = null
        runCatching { withContext(Dispatchers.IO) {
            val b = store.ready(shelved)
            b.trouble?.let { throw com.eumeter.eubooks.core.BookException(it) }
            val set = Epub.open(b.read!!); set.pages   // the printed pages' numbers, read here and not while drawing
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
        else -> androidx.compose.runtime.key(ob) { Reading(ob, store, at, onNotes, onClose,
            ownPages = if (both) own else null, onOwnPages = { store.choosePrinted(shelved.id, it); own = it }, moves = shelved.kind == com.eumeter.eubooks.core.BookKind.PDF) }
    }
}

@Composable
private fun Reading(ob: OpenBook, store: Store, at: Pair<Int, Int>?, onNotes: Boolean, close: () -> Unit,
    /** A PDF set as a book: whether its own pages are shown instead; null for any other book. */ ownPages: Boolean? = null, onOwnPages: (Boolean) -> Unit = {},
    /** Highlights are looked for by their words (core Refind): this book's text was made on this device. */ moves: Boolean = false) {
    val host = LocalHost.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val fonts = LocalFontFamilyResolver.current
    val dir = LocalLayoutDirection.current
    // the book is laid out off the main thread with a measurer of its own; the foot's few words use a cached one
    val measurer = remember(fonts, density, dir) { TextMeasurer(fonts, density, dir, cacheSize = 0) }
    val footMeasurer = androidx.compose.ui.text.rememberTextMeasurer()
    val colors = MaterialTheme.colorScheme
    val look = PageLook(colors.background, colors.onBackground, colors.onSurfaceVariant)
    val dark = colors.background.luminance() < 0.4f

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
    // opened only to look at one place (a highlight found from the library): closed again without reading on, the place in the book stays what it was
    var looking by remember { mutableStateOf(at != null && start != null) }
    val finder = remember { com.eumeter.eubooks.core.BookFind(ob.base.chapters.indices.map { i -> { ob.base.chapters[i].text } }) }
    var words by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<com.eumeter.eubooks.core.BookFind.Hit?>(null) }
    var chrome by remember { mutableStateOf(false) }
    var other by remember { mutableStateOf(store.otherPlace(ob.id)) }
    var notes by remember { mutableStateOf(store.notes(ob.id)) }
    LaunchedEffect(store.notesVersion) { notes = withContext(Dispatchers.IO) { store.notes(ob.id).map { a -> if (moves && a.anchor != null) a.copy(anchor = com.eumeter.eubooks.core.Refind.at(a.anchor!!, ob.base.chapters)) else a } } }
    var large by remember { mutableStateOf<String?>(null) }
    var selection by remember { mutableStateOf<IntRange?>(null) }
    var selAnchor by remember { mutableStateOf<IntRange?>(null) }
    var selChapter by remember { mutableStateOf(-1) }
    var active by remember { mutableStateOf<Annotation?>(null) }
    var noteFor by remember { mutableStateOf<Annotation?>(null) }
    var sheet by remember { mutableStateOf(if (onNotes) "notes" else null) }   // "contents" | "notes" | "look" | "find"
    val onClose = { if (looking && start != null) store.savePlace(ob.id, start.chapter, start.offset, start.percent); close() }
    host.Back(true, onClose)
    val turn = remember { TurnState() }
    val focus = remember { FocusRequester() }

    BoxWithConstraints(Modifier.fillMaxSize().background(colors.background)) {
        val wPx = constraints.maxWidth; val hPx = constraints.maxHeight
        val scroll = store.turn == TurnStyle.SCROLL
        val spec = PageSpec(wPx, hPx, store.textSize, look.ink, look.muted, colors.primary, density.density, flow = scroll,
            sans = store.sans, line = store.leading.em, margins = store.sides.times, justify = store.justify, full = ob.pictures)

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
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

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
            selection = null; active = null; found = null; looking = false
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
        fun foot(page: Page?): androidx.compose.ui.text.TextLayoutResult? = page?.let {
            footMeasurer.measure(AnnotatedString(listOfNotNull(ob.pageLabel(it.chapter, it.start)?.let { n -> "p. $n" }, "${ob.percent(it)}%").joinToString(" · ")), footStyle)
        }

        fun highlightAt(page: Page, p: Offset): Annotation? {
            val o = page.offsetAt(p) ?: return null
            return notes.lastOrNull { it.kind == Kind.HIGHLIGHT && it.anchor?.chapter == page.chapter && o >= it.anchor!!.start && o < it.anchor!!.end }
        }
        fun tapOn(page: Page?, p: Offset, width: Float, paged: Boolean) {
            found = null
            if (selection != null || active != null) { selection = null; active = null; return }
            if (page != null) {
                page.linkAt(p)?.let { href ->
                    if (href.startsWith("http://") || href.startsWith("https://") || href.startsWith("mailto:")) host.openOutside(href)
                    else ob.book.locate(href)?.let { (c, o) -> jump(c, o) }
                    return
                }
                highlightAt(page, p)?.let { active = it; return }
            }
            when {
                paged && p.x < width * 0.25f -> turn.launchTurn(scope, Dir.PREV, store.turn)
                paged && p.x > width * 0.75f -> turn.launchTurn(scope, Dir.NEXT, store.turn)
                else -> chrome = !chrome
            }
        }
        fun pressStart(page: Page?, p: Offset) {
            page ?: return
            page.pictureAt(p)?.let { large = it; return }     // a picture held: seen large
            val o = page.offsetAt(p) ?: return
            val w = page.wordAt(o) ?: (o..o)
            selAnchor = w; selection = w; selChapter = page.chapter; active = null
        }
        fun pressMove(page: Page?, p: Offset) {
            page ?: return; val a = selAnchor ?: return
            if (page.chapter != selChapter) return
            val o = page.offsetAt(p, nearest = true) ?: return
            val w = page.wordAt(o) ?: (o..o)
            selection = minOf(a.first, w.first)..maxOf(a.last, w.last)
        }
        // highlighted on release, in the last colour used (docs/EUBOOKS.md §4); the bar then offers the others
        fun pressEnd(chapter: Int) {
            val sel = selection ?: return
            selAnchor = null
            val text = ob.book.chapters[chapter].text
            val s = sel.first.coerceIn(0, text.length); val e = (sel.last + 1).coerceIn(s, text.length)
            if (e - s < 1 || text.substring(s, e).isBlank()) { selection = null; return }
            val a = Annotation(uid = UUID.randomUUID().toString(), book = ob.id, kind = Kind.HIGHLIGHT,
                anchor = Anchor.of(chapter, text, s, e), placement = Placement.PLACED, quote = text.substring(s, e),
                colour = store.lastMark.key, source = "eubooks")
            store.write(a)
            notes = notes + a
            selection = null; active = a
        }

        Box(host.pageEdges(Modifier.fillMaxSize()).focusRequester(focus).focusable().onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown || large != null || sheet != null || noteFor != null) return@onPreviewKeyEvent false
            if (e.key == Key.F && (e.isCtrlPressed || e.isMetaPressed)) { sheet = "find"; return@onPreviewKeyEvent true }
            if (scroll) return@onPreviewKeyEvent false
            when (e.key) {
                Key.DirectionRight, Key.PageDown, Key.Spacebar -> { turn.launchTurn(scope, Dir.NEXT, store.turn); true }
                Key.DirectionLeft, Key.PageUp -> { turn.launchTurn(scope, Dir.PREV, store.turn); true }
                else -> false
            }
        }) {
            if (pos == null) Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            else if (scroll && ob.pictures) {
                PictureScroll(ob, pos!!.chapter, onTap = { chrome = !chrome }, onLarge = { large = it }, onPlace = { c ->
                    // the place is a page here: kept without laying anything out
                    if (pos?.chapter != c) { kept = c to 0; pos = Pos(c, 0); scope.launch { ensure(c) } }
                })
            } else if (scroll) {
                ScrollReading(ob, pos!!, ::marksIn, look, selection, selChapter, colors.primary.copy(alpha = 0.3f),
                    ensure = { ensure(it) },
                    onTap = { page, p, w -> tapOn(page, p, w, false) },
                    onPress = { page, p -> pressStart(page, p) }, onMove = { page, p -> pressMove(page, p) },
                    onEnd = { page -> pressEnd(page.chapter) },
                    onPlace = { c, pg -> if (pos != Pos(c, pg)) pos = Pos(c, pg) })
            } else {
                val cur = pageAt(0)
                PageTurner(
                    state = turn, style = store.turn,
                    canNext = pageAt(1) != null, canPrev = pageAt(-1) != null, look = look,
                    drawPage = { rel ->
                        val pg = pageAt(rel)
                        drawPage(pg, look, pg?.let { marksIn(it.chapter) } ?: emptyList(), if (rel == 0 && pg?.chapter == selChapter) selection else null,
                            colors.primary.copy(alpha = 0.3f), foot(pg))
                    },
                    onTurned = { step(it) },
                    onTap = { p -> tapOn(cur, p, wPx.toFloat(), true) },
                    onPress = { p -> pressStart(cur, p) }, onPressMove = { p -> pressMove(cur, p) },
                    onPressEnd = { cur?.let { pressEnd(it.chapter) } },
                    modifier = Modifier.fillMaxSize().pointerInput(Unit) {
                        // the mouse wheel turns pages, one per notch-burst
                        awaitPointerEventScope {
                            var last = 0L
                            while (true) {
                                val e = awaitPointerEvent()
                                if (e.type != PointerEventType.Scroll) continue
                                val dy = e.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                                val now = e.changes.firstOrNull()?.uptimeMillis ?: 0L
                                if (dy != 0f && now - last > 180) {
                                    last = now
                                    turn.launchTurn(scope, if (dy > 0) Dir.NEXT else Dir.PREV, store.turn)
                                }
                                e.changes.forEach { it.consume() }
                            }
                        }
                    },
                )
            }

            // another device's place, shown plainly; the person chooses (docs/EUBOOKS.md §5½)
            other?.let { o ->
                Surface(Modifier.align(Alignment.TopCenter).padding(12.dp), shape = MaterialTheme.shapes.medium, tonalElevation = 3.dp) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${o.deviceName.ifBlank { "Another device" }}: ${o.percent}%", color = colors.onSurface)
                        Spacer(Modifier.width(12.dp))
                        TextButton(onClick = { other = null; ob.fromBase(o.chapter, o.offset).let { (c, p) -> jump(c, p) } }) { Text("Go there") }
                        TextButton(onClick = { other = null }) { Text("Stay") }
                    }
                }
            }

            // the way back after a jump
            if (!chrome && active == null && selection == null) cameFrom?.let { (c, o) ->
                com.eumeter.look.EuChip("Back to ${ob.percent(c, o)}%", onDismiss = { cameFrom = null }, onText = { jump(c, o, keep = false) },
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp))
            }

            if (chrome) ReaderBars(ob, pos, onLarge = if (ob.pictures) ({ pos?.let { large = (ob.book.chapters[it.chapter].blocks.firstOrNull() as? Picture)?.src } }) else null, marked = bookmarkHere() != null, onMark = { toggleBookmark() }, onClose = onClose, onSheet = { sheet = it; chrome = false },
                onPercent = { pct ->
                    var acc = 0L; val target = ob.total.toLong() * pct / 100
                    var ch = 0
                    while (ch < ob.lengths.size - 1 && acc + ob.lengths[ch] < target) { acc += ob.lengths[ch]; ch++ }
                    jump(ch, (target - acc).toInt())
                })

            active?.let { a ->
                HighlightBar(a, Modifier.align(Alignment.BottomCenter),
                    onColour = { m -> val n = a.copy(colour = m.key); store.write(n); store.chooseMark(m); active = n },
                    onNote = { noteFor = a },
                    onCopy = { host.copy(a.anchor?.exact ?: a.quote) },
                    onRemove = { store.write(a.copy(deleted = true)); notes = notes.filter { it.uid != a.uid }; active = null })
            }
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

        when (sheet) {
            "contents" -> ListSheet("Contents", onClose = { sheet = null }) {
                items(ob.book.toc) { t ->
                    Text(t.title, Modifier.fillMaxWidth().clickable { jump(t.chapter, t.offset) }
                        .padding(start = (16 + 18 * t.depth).dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
                        color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (ob.book.toc.isEmpty()) item { Text("This book has no list of contents.", Modifier.padding(16.dp), color = colors.onSurfaceVariant) }
            }
            "notes" -> ListSheet("Highlights, notes and bookmarks", onClose = { sheet = null }) {
                val list = notes.sortedWith(compareBy({ it.anchor?.chapter ?: Int.MAX_VALUE }, { it.anchor?.start ?: 0 }))
                if (list.isEmpty()) item { Text("Press and drag over words to highlight them. A bookmark is in the bar a tap in the middle of the page shows.", Modifier.padding(16.dp), color = colors.onSurfaceVariant) }
                items(list, key = { it.uid }) { a ->
                    val mark = a.kind == Kind.BOOKMARK
                    Row(Modifier.fillMaxWidth().clickable(enabled = a.anchor != null) { a.anchor?.let { ob.fromBase(it.chapter, it.start) }?.let { (c, o) -> jump(c, o) } }
                        .padding(horizontal = 16.dp, vertical = 10.dp)) {
                        if (mark) Icon(BookGlyphs.Bookmarked, "Bookmark", Modifier.padding(top = 3.dp).size(16.dp), tint = colors.onSurfaceVariant)
                        else Box(Modifier.padding(top = 6.dp).size(10.dp).background(Color(Mark.of(a.colour).argb), CircleShape))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            a.anchor?.takeIf { it.chapter in ob.base.chapters.indices }?.let { ob.fromBase(it.chapter, it.start) }?.let { (c, o) -> Text((if (mark) "Bookmark · " else "") + listOfNotNull(ob.pageLabel(c, o)?.let { "p. $it" }, "${ob.percent(c, o)}%").joinToString(" · "), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall) }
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
            "look" -> ListSheet("How it reads", onClose = { sheet = null }) {
                item {
                    Column(Modifier.padding(16.dp)) {
                        if (ownPages != null) com.eumeter.look.EuSwitchRow("The PDF's own pages", ownPages, { turn.finishNow(); onOwnPages(it) }, about = "As they were printed. Off: set as a book, in your type and size.")
                        ReadingRows(store, beforeTurn = { turn.finishNow() })
                        com.eumeter.look.EuThemeRow(device = host.device)
                    }
                }
            }
            "find" -> FindSheet(finder, words, { words = it }, place = { h -> ob.fromBase(h.chapter, h.start).let { (c, o) -> chapterName(ob, c, o) } }, onClose = { sheet = null }) { h -> ob.fromBase(h.chapter, h.start).let { (c, o) -> jump(c, o) }; found = h.takeIf { ob.base === ob.book } }
        }
    }
}

private fun Color.luminance(): Float = 0.299f * red + 0.587f * green + 0.114f * blue

/** The colours first (change it right there), then note, copy, remove. */
@Composable
private fun HighlightBar(a: Annotation, modifier: Modifier, onColour: (Mark) -> Unit, onNote: () -> Unit, onCopy: () -> Unit, onRemove: () -> Unit) {
    Surface(modifier.padding(16.dp), shape = MaterialTheme.shapes.large, tonalElevation = 6.dp, shadowElevation = 6.dp) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            for (m in Mark.entries) {
                val chosen = Mark.of(a.colour) == m
                Box(Modifier.padding(4.dp).size(if (chosen) 30.dp else 26.dp).background(Color(m.argb), CircleShape).clickable { onColour(m) })
            }
            Spacer(Modifier.width(6.dp))
            TextButton(onClick = onNote) { Text(if (a.note.isBlank()) "Note" else "Edit note") }
            TextButton(onClick = onCopy) { Text("Copy") }
            TextButton(onClick = onRemove) { Text("Remove") }
        }
    }
}

/** The contents' own name for a place, with how far in it is. */
private fun chapterName(ob: OpenBook, chapter: Int, offset: Int): String {
    val t = ob.book.toc.filter { it.chapter < chapter || (it.chapter == chapter && it.offset <= offset) }.maxWithOrNull(compareBy({ it.chapter }, { it.offset }))
    return listOfNotNull(t?.title?.ifBlank { null }, ob.pageLabel(chapter, offset)?.let { "p. $it" }, "${ob.percent(chapter, offset)}%").joinToString(" · ")
}

/** Find in the book: every place, in reading order, with the line around it; a tap goes there and the way back is offered. */
@Composable
private fun FindSheet(finder: com.eumeter.eubooks.core.BookFind, words: String, onWords: (String) -> Unit, place: (com.eumeter.eubooks.core.BookFind.Hit) -> String,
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

/** Over the page after a tap in its middle: what is done at the top, where to go at the foot (a thumb's reach). */
@Composable
private fun ReaderBars(ob: OpenBook, pos: Pos?, onLarge: (() -> Unit)?, marked: Boolean, onMark: () -> Unit, onClose: () -> Unit, onSheet: (String) -> Unit, onPercent: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize()) {
        Surface(color = colors.surface, tonalElevation = 2.dp) {
            com.eumeter.look.EuTopBar(ob.book.title, onBack = onClose, divider = false) {
                if (onLarge != null) EuIconAction(BookGlyphs.Larger, "Look closer", onClick = onLarge)
                if (!ob.base.fixed) EuIconAction(EuIcons.Search, "Find in this book", onClick = { onSheet("find") })
                EuIconAction(if (marked) BookGlyphs.Bookmarked else BookGlyphs.Bookmark, if (marked) "Remove the bookmark" else "Bookmark this page", onClick = onMark)
            }
        }
        Spacer(Modifier.weight(1f))
        Surface(color = colors.surface, tonalElevation = 2.dp) {
            val page = pos?.let { ob.pages[it.chapter]?.pages?.getOrNull(it.page) }
            var pct by remember(page) { mutableStateOf(page?.let { ob.percent(it) }?.toFloat() ?: 0f) }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Slider(pct, { pct = it }, Modifier.weight(1f), valueRange = 0f..100f, onValueChangeFinished = { onPercent(pct.toInt()) },
                        // the part still to read is a line one can see on the bar, not the bar's own colour
                        colors = androidx.compose.material3.SliderDefaults.colors(inactiveTrackColor = colors.onSurface.copy(alpha = 0.22f)))
                    Spacer(Modifier.width(12.dp))
                    Text("${pct.toInt()}%", color = colors.onSurfaceVariant)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    TextButton(onClick = { onSheet("contents") }) { com.eumeter.look.EuLabel("Contents") }
                    TextButton(onClick = { onSheet("notes") }) { com.eumeter.look.EuLabel("Highlights") }
                    TextButton(onClick = { onSheet("look") }) { com.eumeter.look.EuLabel("Aa") }
                }
            }
        }
    }
}

@Composable
private fun ListSheet(title: String, onClose: () -> Unit, top: @Composable () -> Unit = {}, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    LocalHost.current.Back(true, onClose)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column {
            com.eumeter.look.EuTopBar(title, onBack = onClose)
            top()
            LazyColumn(Modifier.fillMaxSize(), content = content)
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
