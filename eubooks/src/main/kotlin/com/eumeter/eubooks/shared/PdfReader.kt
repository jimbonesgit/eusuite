package com.eumeter.eubooks

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.eubooks.core.Anchor
import com.eumeter.eubooks.core.Annotation
import com.eumeter.eubooks.core.Book
import com.eumeter.eubooks.core.BookException
import com.eumeter.eubooks.core.BookFiles
import com.eumeter.eubooks.core.BookFind
import com.eumeter.eubooks.core.BookKind
import com.eumeter.eubooks.core.Epub
import com.eumeter.eubooks.core.Fold
import com.eumeter.eubooks.core.Kind
import com.eumeter.eubooks.core.PageText
import com.eumeter.eubooks.core.PdfBox
import com.eumeter.eubooks.core.PdfPlace
import com.eumeter.eubooks.core.Placement
import com.eumeter.look.EuChip
import com.eumeter.look.EuIconAction
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSwitchRow
import com.eumeter.look.EuThemeRow
import com.eumeter.look.EuTopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * A PDF READ AS ITS PAGES (docs/EUBOOKS.md, "A PDF is its pages"). The page is the author's, drawn from the file;
 * the words under it can still be chosen, copied, highlighted, noted and found, and the PDF's own contents, links
 * and page numbers lead where they say. Places, bookmarks and highlights are kept by the page (core [PdfPlace]),
 * in the same rows as any book's, so they go between devices as any book's do.
 *
 * The text eubooks sets from a PDF (core PdfBook) is no longer what is opened: it is offered as "Read as flowing
 * text", marked as a rough setting, with the pages one tap away. What an earlier eubooks kept by that text (a
 * place, highlights, what a Kindle import placed) is found again on the pages by the printed page and the words.
 */

/** Called to have this file's code loaded ([makeReaderReady]). */
internal fun pdfReaderReady() {}

/** The PDF a book on the shelf is shown from: the file itself, or the one inside a Kindle file; null when it is no PDF. */
internal fun pdfOf(b: Shelved): File? {
    b.pdf?.takeIf { it.isFile }?.let { return it }
    // not read yet (just added): the file says what it is, and its pages need no making ready
    if (b.read == null && b.trouble == null) return b.file.takeIf { runCatching { BookFiles.kind(it) == BookKind.PDF }.getOrDefault(false) }
    return null
}

/** Between the pages and the flowing text of one PDF: the place kept by the page is the same place in the text. */
internal object PdfFlow {
    /** Before the flowing text opens: this device's place, when it was kept by the page, is written as the text's. */
    fun arrive(store: Store, id: String, set: Book) {
        val mine = store.myPlace(id) ?: return
        if (!PdfPlace.isPage(mine.chapter)) return
        val n = PdfPlace.page(mine.chapter) + 1
        val m = set.pages.firstOrNull { it.label == "$n" } ?: set.pages.lastOrNull { (it.label.toIntOrNull() ?: Int.MAX_VALUE) <= n } ?: return
        store.savePlace(id, m.chapter, m.offset, mine.percent)
    }

    /** A place in the text eubooks set from the PDF → the page it was printed on; null when the text does not say. */
    fun page(set: Book?, chapter: Int, offset: Int): Int? =
        set?.pages?.lastOrNull { it.chapter < chapter || it.chapter == chapter && it.offset <= offset }?.label?.toIntOrNull()?.minus(1)
}

/** Said over the flowing text of a PDF, until put away: what it is, and the way back. */
@Composable
internal fun FlowingNote(modifier: Modifier = Modifier, onPages: () -> Unit) {
    var shown by remember { mutableStateOf(true) }
    if (shown) EuChip("Flowing text, roughly set from the PDF: lines and layout may be wrong", onDismiss = { shown = false }, modifier = modifier.padding(12.dp),
        action = "The pages", onAction = onPages, lines = 2)
}

/**
 * Said over an EPUB whose pages are fixed designs with words laid on them (a picture book, a textbook page): eubooks
 * draws such a page only when it is one picture (a comic); otherwise its words and pictures are shown in order.
 */
@Composable
internal fun FixedPagesNote(modifier: Modifier = Modifier) {
    var shown by remember { mutableStateOf(true) }
    if (shown) EuChip("This book's pages are fixed designs. eubooks can't draw them as designed yet: their words and pictures are shown in order", onDismiss = { shown = false }, modifier = modifier.padding(12.dp), lines = 2)
}

private class OpenPdf(val doc: PdfDoc, val base: Book?, val start: Int, val mine: Place?)

/** A highlight, note or bookmark where it is on the pages. [range]: its words in that page's text; null for a bookmark. */
internal class OnPage(val note: Annotation, val page: Int, val range: IntRange?)

@Composable
internal fun PdfReading(shelved: Shelved, file: File, store: Store, prefs: PdfPrefs, at: Pair<Int, Int>?, onNotes: Boolean, onAbout: (Pair<Int, Int>?) -> Unit, /** A highlight not placed in this PDF, whose place the person is about to find. */ placing: Annotation? = null, /** Opened at this highlight. */ toward: Annotation? = null, close: () -> Unit) {
    val host = LocalHost.current
    @Suppress("NAME_SHADOWING") val at = at ?: toward?.anchor?.takeIf { it.chapter >= 0 }?.let { it.chapter to it.start }
    var opened by remember { mutableStateOf<OpenPdf?>(null) }
    var failed by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(shelved.id, file) {
        failed = null; opened = null
        runCatching { withContext(Dispatchers.IO) {
            val doc = PdfDoc(host.pdf!!.open(file), shelved.id, host)
            try {
                if (doc.count == 0) throw BookException("This PDF has no pages.")
                doc.begin()
                val mine = store.myPlace(shelved.id)
                // what an earlier eubooks kept by the text it set from the PDF needs that text to be found on the pages
                val old = at?.let { !PdfPlace.isPage(it.first) } ?: (mine != null && !PdfPlace.isPage(mine.chapter)) || store.notes(shelved.id).any { it.anchor?.let { a -> !PdfPlace.isPage(a.chapter) && a.chapter >= 0 } == true }
                val base: Book? = if (old) shelved.read?.takeIf { it.isFile && it != file }?.let { f -> runCatching { Epub.open(f).also { it.pages } }.getOrNull() } else null
                val start = when {
                    at != null -> if (PdfPlace.isPage(at.first)) PdfPlace.page(at.first) else PdfFlow.page(base, at.first, at.second) ?: 0
                    mine == null -> 0
                    PdfPlace.isPage(mine.chapter) -> PdfPlace.page(mine.chapter)
                    else -> PdfFlow.page(base, mine.chapter, mine.offset) ?: (mine.percent.toLong() * (doc.count - 1) / 100).toInt()
                }
                OpenPdf(doc, base, start.coerceIn(0, doc.count - 1), mine)
            } catch (e: Throwable) { doc.close(); throw e }
        } }.onSuccess { opened = it }.onFailure { failed = (it as? BookException)?.message ?: "This PDF couldn't be opened." }
    }
    DisposableEffect(opened) { val o = opened; onDispose { o?.doc?.close(); runCatching { o?.base?.close() } } }
    if (opened == null) host.Back(true, close)
    val o = opened
    when {
        failed != null -> Box(Modifier.fillMaxSize().padding(24.dp), Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                SelectionContainer { Text(failed!!, color = MaterialTheme.colorScheme.onBackground) }
                Spacer(Modifier.height(12.dp)); FilledTonalButton(onClick = close) { Text("Back to your books") }
            }
        }
        o == null -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        else -> androidx.compose.runtime.key(o) { PdfBook(o, shelved, store, prefs, at, onNotes, onAbout, placing, close) }
    }
}

@Composable
private fun PdfBook(o: OpenPdf, shelved: Shelved, store: Store, prefs: PdfPrefs, at: Pair<Int, Int>?, onNotes: Boolean, onAbout: (Pair<Int, Int>?) -> Unit, placing: Annotation?, close: () -> Unit) {
    val host = LocalHost.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density
    val colors = MaterialTheme.colorScheme
    val doc = o.doc; val id = shelved.id
    val state = remember { PdfViewState(doc, density, host.pointer).apply { layout = prefs.layout; crop = prefs.crop; turn = prefs.turn(id); coverAlone = prefs.coverAlone(id); page = leafOf(o.start).first } }
    // a choice changed in the View list: the same page stays open
    LaunchedEffect(prefs.layout, prefs.crop, prefs.turn(id), prefs.coverAlone(id)) {
        val here = state.current
        state.layout = prefs.layout; state.crop = prefs.crop; state.turn = prefs.turn(id); state.coverAlone = prefs.coverAlone(id)
        if (state.paged || state.page != here) { state.zoom = if (state.paged) state.zoom.coerceAtLeast(1f) else state.zoom; state.goTo(here) } else state.settle()
    }
    LaunchedEffect(Unit) { doc.about() }

    var notes by remember { mutableStateOf(store.notes(id)) }
    LaunchedEffect(store.notesVersion) { notes = withContext(Dispatchers.IO) { store.notes(id) } }
    var placed by remember { mutableStateOf<Map<String, OnPage>>(emptyMap()) }
    // (what is found is handed back to this effect and written from here: the worker that looks never writes what the screen reads)
    var looked by remember { mutableStateOf(false) }
    LaunchedEffect(notes) { val here = this; looked = false; placed = withContext(Dispatchers.Default) { place(doc, o.base, notes, id) { early -> here.launch { placed = early } } }; looked = true }

    var chrome by remember { mutableStateOf(true) }
    var pinned by remember { mutableStateOf(false) }
    var stir by remember { mutableStateOf(0) }
    var overBars by remember { mutableStateOf(false) }
    // a highlight that has no place on these pages (it came from Kindle, or from another copy), being given one by the person
    var placingRow by remember { mutableStateOf(placing) }
    var sheet by remember { mutableStateOf(if (onNotes) "notes" else if (placing != null) "find" else null) }   // "contents" | "notes" | "view" | "find" | "goto"
    var selPage by remember { mutableStateOf(-1) }
    var selAnchor by remember { mutableStateOf<IntRange?>(null) }
    var selection by remember { mutableStateOf<IntRange?>(null) }
    var dragging by remember { mutableStateOf(false) }
    var active by remember { mutableStateOf<Annotation?>(null) }
    var noting by remember { mutableStateOf(store.halfTyped(id)) }
    // the bar of a highlight shows it as it stands: changed, or removed, on another device meanwhile too
    LaunchedEffect(notes) { active?.let { a -> active = notes.firstOrNull { it.uid == a.uid } } }
    var meaning by remember { mutableStateOf<Pair<String, String>?>(null) }
    var words by remember { mutableStateOf(placing?.let { firstWords(it.quote) }.orEmpty()) }
    var found by remember { mutableStateOf<BookFind.Hit?>(null) }
    // the places the words were found at, and which of them was gone to last: Find opens there, and the next and the
    // one before are a press (or F3) away without the list, as in any book
    var hits by remember { mutableStateOf<List<BookFind.Hit>>(emptyList()) }
    var hitAt by remember { mutableStateOf(-1) }
    var limit by remember { mutableStateOf<Dir?>(null) }
    LaunchedEffect(limit) { if (limit != null) { delay(2200); limit = null } }
    var other by remember { mutableStateOf(store.otherPlace(id)?.takeIf { p -> pageOf(o, p) != o.start }) }
    var cameFrom by remember { mutableStateOf(o.mine?.takeIf { at != null }?.let { pageOf(o, it) }?.takeIf { it != o.start }) }
    // THE WAY BACK AFTER A JUMP, as in any book (Reader.kt, "WHERE THE PERSON WAS BEFORE A JUMP"): the chip is offered
    // until the first page turned or for a few seconds, and while it is on the page Back and Escape go there too (the
    // second walk: with the way back in sight, Escape left the book). The place itself is kept after that, at the head
    // of Contents ("Where you were"), until it is used. Back and Escape never jump once the chip is gone (a person
    // three pages into the chapter they went to was thrown back to where they came from).
    var backOffered by remember { mutableStateOf(cameFrom != null) }
    // (a jump made inside the book; a PDF only opened at a place, from the library's highlights, is left by Back as ever)
    var jumped by remember { mutableStateOf(false) }
    var offers by remember { mutableStateOf(0) }
    LaunchedEffect(offers) { if (backOffered) { delay(8000); backOffered = false } }
    // the way back from what was just done stands over every page of eubooks (Board.kt); here, a word about it
    val undoing = store.board.undo != null || store.board.busy != null
    var said by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(said) { if (said != null) { delay(5000); said = null } }
    // the bar does not go by itself while a small chip stands over it (the way back, an Undo): the chip stands lower
    // without the bar, so it dropped away from under the pointer reaching for it (Reader.kt says how that was found)
    val chipOverBar = backOffered || undoing
    // (nor while its slider is held or its menu open)
    var held by remember { mutableStateOf(false) }
    LaunchedEffect(chrome) { if (!chrome) held = false }
    var tall by remember { mutableStateOf(0) }; val tallNow = tall
    androidx.compose.runtime.SideEffect { store.board.foot = when {
        chrome -> 126
        // over the small bar of a highlight or of chosen words, which stands at the foot too: never on its buttons
        active != null -> (tallNow / density).toInt() + 24
        selection != null -> 132
        else -> 14 } }
    DisposableEffect(Unit) { onDispose { store.board.foot = 14 } }
    LaunchedEffect(chrome, pinned, stir, chipOverBar, held) { if (chrome && !pinned && !chipOverBar && !held) { delay(if (stir == 0) 3500 else 2600); if (!overBars) chrome = false } }
    // the same rule as any book's (core Reading.counts): opening a PDF and turning a page is looking, not reading
    remember(id) { store.opened(id) }
    val openedAt = remember { System.currentTimeMillis() }
    var turnsOn by remember { mutableStateOf(0) }
    var pageBefore by remember { mutableStateOf(-1) }
    // opened only to look at one place (a highlight found from the library): closed again without reading on, the place in the book stays what it was
    var looking by remember { mutableStateOf(at != null && o.mine != null) }
    val onClose = { if (looking && o.mine != null) store.savePlace(id, o.mine.chapter, o.mine.offset, o.mine.percent); close() }
    val finder = remember { BookFind(List(doc.count) { i -> { doc.wordsNow(i) } }) }
    val focus = remember { FocusRequester() }
    val hasKeys = remember { booleanArrayOf(false) }

    // the words and links of the pages in the window, read as they come into it
    var layers by remember { mutableStateOf(0) }
    val inWindow = state.sheets().map { it.page }
    LaunchedEffect(inWindow) { for (p in inWindow) { doc.text(p); doc.links(p); doc.undrawn(p); layers++ } }

    // the place is kept as the person reads: by the page
    val current = state.current
    LaunchedEffect(current) {
        if (looking && current == o.start) return@LaunchedEffect
        if (current != o.start) looking = false
        // a turn onwards, one page or leaf at a time, is reading; a jump is not
        if (pageBefore >= 0 && current > pageBefore && current - pageBefore <= 2) { backOffered = false; found = null; turnsOn++; if (com.eumeter.eubooks.core.Reading.counts(turnsOn, System.currentTimeMillis() - openedAt)) store.reading(id) }
        else if (pageBefore >= 0 && current < pageBefore && pageBefore - current <= 2) { backOffered = false; found = null }
        pageBefore = current
        withContext(Dispatchers.IO) { store.savePlace(id, PdfPlace.chapter(current), 0, PdfPlace.percent(current, doc.count)) }
    }
    // another page: what was chosen on the last one is let go of; a highlight gone to from the list, on this page, keeps its bar
    LaunchedEffect(current) {
        selection = null
        active?.let { a -> 
            // (its own page first: one just given a place by hand is not yet looked for anew)
            val p = a.anchor?.chapter?.takeIf { PdfPlace.isPage(it) }?.let { PdfPlace.page(it) } ?: placed[a.uid]?.page; if (state.sheets().none { it.page == p }) active = null }
    }

    fun jump(page: Int, top: Float? = null, keep: Boolean = true) {
        // a page still turning is turned first: the way back is to the page turned to, and the turn's end does not
        // land on top of the jump (Home straight after a turn; the second walk)
        state.turner.finishNow()
        val moves = state.leafOf(page) != state.leafOf(state.current)
        // several jumps in a row go back to where the reading was, not to the jump before
        if (!keep) { cameFrom = null; backOffered = false }
        else if (moves) { if (cameFrom == null || !backOffered) cameFrom = state.current; backOffered = true; jumped = true; offers++; looking = false }
        if (moves) pageBefore = -1
        state.goTo(page, top); selection = null; active = null; sheet = null
    }
    /** The next place the words were found at ([step] 1), or the one before (-1), without the list. */
    fun toHit(step: Int) {
        if (hits.isEmpty()) { sheet = "find"; return }
        val i = if (hitAt < 0) (if (step > 0) 0 else hits.size - 1) else hitAt + step
        if (i !in hits.indices) { said = if (step > 0) "That was the last place with those words." else "That was the first place with those words."; return }
        val h = hits[i]; hitAt = i
        jump(h.chapter); found = h
    }
    fun bookmarkHere(): Annotation? = placed.values.lastOrNull { it.note.kind == Kind.BOOKMARK && it.page == state.current }?.note
    fun toggleBookmark() {
        val had = bookmarkHere()
        if (had != null) { store.removeMarks(listOf(had), "Bookmark removed"); notes = notes.filter { it.uid != had.uid }; return }
        val p = state.current
        val a = Annotation(uid = UUID.randomUUID().toString(), book = id, kind = Kind.BOOKMARK, anchor = Anchor("", chapter = PdfPlace.chapter(p), start = 0, end = 0), placement = Placement.PLACED,
            quote = doc.textIfRead(p)?.text?.take(90)?.replace('\n', ' ')?.replace('\t', ' ')?.trim().orEmpty().ifEmpty { "Page ${doc.label(p)}" }, source = "eubooks")
        store.make(a); notes = notes + a
    }

    // what lies over a page's words: its highlights, a place found, the words being chosen
    val dark = prefs.paper == PdfPaper.DARK
    val marksMade = remember(placed, selection, selPage, found, words, layers, dark) { HashMap<Int, List<PageMarkBox>>() }
    val marks: (Int) -> List<PageMarkBox> = { p ->
        marksMade[p] ?: run {
            val t = doc.textIfRead(p)
            if (t == null) emptyList() else {
                val out = ArrayList<PageMarkBox>()
                for (x in placed.values) if (x.page == p && x.range != null && x.note.kind == Kind.HIGHLIGHT) {
                    val c = Color(Mark.of(x.note.colour).argb).copy(alpha = if (dark) 0.40f else 0.62f)
                    val boxes = t.rects(x.range.first, x.range.last + 1)
                    for (b in boxes) out += PageMarkBox(b, c)
                    // one with a note says so on the page: a small dot after its last letter
                    if (x.note.note.isNotBlank()) boxes.lastOrNull()?.let { b -> val d = (b.h * 0.34f).coerceIn(2.5f, 6f); out += PageMarkBox(PdfBox(b.x + b.w + d * 0.2f, b.y, d, d), if (dark) Color.White else Color.Black, dot = true) }
                }
                found?.let { f -> if (words.isNotBlank()) for (r in t.find(words)) { val c = colors.primary.copy(alpha = if (f.chapter == p && r.first == f.start) 0.60f else 0.30f); for (b in t.rects(r.first, r.last + 1)) out += PageMarkBox(b, c) } }
                selection?.takeIf { selPage == p }?.let { s -> for (b in t.rects(s.first, s.last + 1)) out += PageMarkBox(b, colors.primary.copy(alpha = 0.38f)) }
                out.also { marksMade[p] = it }
            }
        }
    }

    fun go(d: Dir) {
        val style = if (prefs.pageTurn(store) == TurnStyle.SCROLL) TurnStyle.SLIDE else prefs.pageTurn(store)
        when {
            state.flat -> state.turner.launchTurn(scope, d, style)
            state.paged -> if (!state.turnLeaf(d)) limit = d
            else -> if (!state.scrollBy(0f, (if (d == Dir.NEXT) 1 else -1) * state.view.height * 0.9f)) limit = d
        }
    }
    // THE PHONE'S VOLUME KEYS TURN A PDF'S PAGES as they do any book's (View; on unless switched off): the lower key onward
    val volumeTurns = store.view.volumeTurns
    DisposableEffect(volumeTurns, sheet == null && noting == null && meaning == null) {
        if (volumeTurns && sheet == null && noting == null && meaning == null) host.volumeKeys = { down -> go(if (down) Dir.NEXT else Dir.PREV) }
        onDispose { host.volumeKeys = null }
    }
    fun indexAt(p: Offset, nearest: Boolean, onPage: Int = -1): Pair<Sheet, Int>? {
        val s = (if (onPage >= 0) state.sheets().firstOrNull { it.page == onPage } else state.sheetAt(p)) ?: return null
        val q = s.toPage(p)
        return doc.textIfRead(s.page)?.indexAt(q.x, q.y, nearest)?.let { s to it }
    }
    fun chosenWords(): String? = selection?.let { r -> doc.textIfRead(selPage)?.text?.let { t -> t.substring(r.first.coerceIn(0, t.length), (r.last + 1).coerceIn(0, t.length)) } }?.takeIf { it.isNotBlank() }
    var keyTip by remember { mutableStateOf<IntRange?>(null) }; var keyBase by remember { mutableStateOf<IntRange?>(null) }; var keyAsk by remember { mutableStateOf(0) }
    fun highlightChosen(m: Mark, note: Boolean = false) {
        val r = selection ?: return; val t = doc.textIfRead(selPage)?.text ?: return
        val s0 = r.first.coerceIn(0, t.length); val e0 = (r.last + 1).coerceIn(s0, t.length)
        if (t.substring(s0, e0).isBlank()) { selection = null; return }
        // ONE STRETCH OF WORDS, ONE HIGHLIGHT, as in any book (core Highlights; the second walk: the same words
        // highlighted twice made two, and Remove took one while the words stayed marked). The highlights are taken as
        // they lie on this page, wherever they were made (here, in the flowing text, on a Kindle).
        val ch = PdfPlace.chapter(selPage)
        val lying = placed.values.filter { it.page == selPage && it.range != null && it.note.kind == Kind.HIGHLIGHT }
            .map { it.note.copy(anchor = Anchor.of(ch, t, it.range!!.first.coerceIn(0, t.length), (it.range.last + 1).coerceIn(0, t.length)), placement = Placement.PLACED) }
        val (s, e, taken) = com.eumeter.eubooks.core.Highlights.join(lying, ch, s0, e0)
        val joined = taken.mapNotNull { j -> notes.firstOrNull { it.uid == j.uid } }
        val same = taken.singleOrNull()?.takeIf { it.anchor?.start == s && it.anchor?.end == e }?.let { j -> notes.firstOrNull { it.uid == j.uid } }
        val a = same?.copy(colour = m.key) ?: Annotation(uid = UUID.randomUUID().toString(), book = id, kind = Kind.HIGHLIGHT, anchor = Anchor.of(ch, t, s, e), placement = Placement.PLACED,
            quote = t.substring(s, e), colour = m.key, note = joined.map { it.note.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("\n"), source = "eubooks")
        if (note) {
            // (the note's box: of the one highlight these words already are, or of a new one made when the note is kept)
            if (same != null) { selection = null; active = same; noting = Noting(same) } else noting = Noting(a, fresh = true, joins = joined)
            return
        }
        if (same != null) store.colour(listOf(same), m) else store.make(a, joined)
        store.chooseMark(m)
        notes = notes.filter { n -> n.uid != a.uid && joined.none { it.uid == n.uid } } + a
        selection = null
    }
    /** Removed at once, with a way back for a few seconds (any book's "Highlight removed | Undo"). */
    fun remove(list: List<Annotation>) {
        if (list.isEmpty()) return
        store.removeMarks(list, if (list.size == 1) "Highlight removed" else "${list.size} removed")
        notes = notes.filter { n -> list.none { it.uid == n.uid } }
        active = null
    }
    // WORDS CHOSEN WITH THE KEYBOARD ALONE (F7), as in any book (Reader.kt)
    fun wordsByKey() {
        val p = state.current; val t = doc.textIfRead(p)?.text
        if (t == null) { scope.launch { doc.text(p); if (doc.textIfRead(p) != null && state.current == p) keyAsk++ }; return }
        val w = com.eumeter.eubooks.core.WordSteps.next(t, found?.takeIf { it.chapter == p }?.start ?: 0) ?: run { said = "There are no words to choose on this page."; return }
        active = null; found = null; chrome = false; pinned = false; selPage = p; selection = w; keyBase = w; keyTip = w
        if (!store.wordKeys) { store.wordKeys = true; said = "Arrows go from word to word, with Shift they reach. H highlights, N writes a note, Escape lets go." }
    }
    LaunchedEffect(keyAsk) { if (keyAsk > 0) wordsByKey() }
    fun byKey(e: androidx.compose.ui.input.key.KeyEvent): Boolean {
        val tip = keyTip ?: return false; if (selection == null) { keyTip = null; return false }
        val t = doc.textIfRead(selPage) ?: return false
        fun line(d: Int): IntRange? { val b = t.rects(tip.first, tip.first + 1).firstOrNull() ?: return null
            // (the next line down, over what stands between two paragraphs)
            for (k in 1..6) { val i = t.indexAt(b.x + b.w / 2, b.y + b.h / 2 + d * b.h * 1.1f * k, nearest = true) ?: continue; val w = t.wordAt(i) ?: continue; if (d > 0 && w.first > tip.last || d < 0 && w.last < tip.first) return w }
            return null }
        val w = when (e.key) {
            Key.DirectionRight -> com.eumeter.eubooks.core.WordSteps.next(t.text, tip.last + 1)
            Key.DirectionLeft -> com.eumeter.eubooks.core.WordSteps.previous(t.text, tip.first)
            Key.DirectionDown -> line(1); Key.DirectionUp -> line(-1)
            Key.H -> { keyTip = null; highlightChosen(store.lastMark); return true }
            Key.N -> { keyTip = null; highlightChosen(store.lastMark, note = true); return true }
            else -> return false
        } ?: return true
        keyTip = w; val b = keyBase
        if (!e.isShiftPressed || b == null) { keyBase = w; selection = w } else selection = minOf(b.first, w.first)..maxOf(b.last, w.last)
        return true
    }
    fun lookUp(w: String) {
        val word = w.replace('\n', ' ').trim().take(80); selection = null
        scope.launch { withContext(Dispatchers.IO) { runCatching { host.lookUp(word) }.getOrDefault("The dictionary could not be asked.") }?.let { meaning = word to it } }
    }

    fun closer(p: Offset) {
        val s = state.sheetAt(p) ?: return
        val q = s.toPage(p)
        state.zoomToBlock(s, doc.textIfRead(s.page)?.blockAt(q.x, q.y), p); chrome = false; pinned = false
    }
    // a finger's second tap in the page's middle, soon after the first: a double tap (the fitted page's turner tells only taps)
    val lastTap = remember { longArrayOf(0L) }; var lastTapAt by remember { mutableStateOf(Offset.Zero) }
    val hands = PdfHands(
        tap = fun(p: Offset) {
            if (selection != null || active != null) { selection = null; active = null; return }
            val now = System.nanoTime()
            if (!host.pointer && state.flat && now - lastTap[0] < 300_000_000L && (p - lastTapAt).getDistance() < 40 * density) { lastTap[0] = 0L; closer(p); return }
            lastTap[0] = 0L
            state.sheetAt(p)?.let { s ->
                val q = s.toPage(p)
                doc.linksIfRead(s.page)?.firstOrNull { PdfBox(it.x, it.y, it.w, it.h).holds(q.x, q.y) }?.let { l ->
                    if (l.uri != null) { if (l.uri!!.startsWith("http://") || l.uri!!.startsWith("https://") || l.uri!!.startsWith("mailto:")) host.openOutside(l.uri!!) } else jump(l.page, l.top)
                    return
                }
                doc.textIfRead(s.page)?.indexAt(q.x, q.y)?.let { i -> placed.values.lastOrNull { it.page == s.page && it.range != null && i in it.range && it.note.kind == Kind.HIGHLIGHT }?.let { active = it.note; chrome = false; return } }
            }
            // the sides of the page are any book's (Reader.kt zoneBack and ZONE_NEXT, the one place they are said)
            when {
                state.paged && p.x < state.view.width * zoneBack(host.pointer) -> go(Dir.PREV)
                state.paged && p.x > state.view.width * (1 - ZONE_NEXT) -> go(Dir.NEXT)
                else -> { lastTap[0] = now; lastTapAt = p; if (chrome) { chrome = false; pinned = false } else { chrome = true; pinned = true; stir++ } }
            }
        },
        words = { p -> indexAt(p, false) != null },
        press = fun(p: Offset) {
            val (s, i) = indexAt(p, false) ?: return
            // a mouse chooses letter by letter, a finger word by word
            val w = if (host.pointer) i..i else doc.textIfRead(s.page)?.wordAt(i) ?: (i..i)
            selPage = s.page; selAnchor = w; selection = w; active = null; chrome = false; pinned = false; dragging = true
        },
        pressMove = fun(p: Offset) {
            val a = selAnchor ?: return
            val (s, i) = indexAt(p, true, selPage) ?: return
            val w = if (host.pointer) i..i else doc.textIfRead(s.page)?.wordAt(i) ?: (i..i)
            selection = minOf(a.first, w.first)..maxOf(a.last, w.last)
        },
        pressEnd = { dragging = false; selAnchor = null; if (chosenWords() == null) selection = null },
        // a mouse's double click chooses the word, as in any book; a finger's double tap goes close to the column and back
        double = { p -> if (host.pointer) indexAt(p, false)?.let { (s, i) -> doc.textIfRead(s.page)?.wordAt(i)?.let { w -> selPage = s.page; selection = w; active = null; chrome = false; pinned = false } } else closer(p) },
        limit = { d -> limit = d; chrome = false },
        zone = { p -> state.paged && (p.x < state.view.width * zoneBack(host.pointer) || p.x > state.view.width * (1 - ZONE_NEXT)) },
        stir = { p -> overBars = p.y < 72 * density || p.y > state.view.height - 150 * density; if (selection == null && active == null) { if (!chrome) pinned = false; chrome = true; stir++ } },
    )

    host.Back(true, onClose)
    host.Back(state.zoom > 1.05f && state.paged) { state.zoom = 1f; state.pan = Offset.Zero; state.settle() }
    // while the way back is offered, Back (Escape) is the way back and not the way out of the book
    val wayBack = cameFrom?.takeIf { backOffered && active == null && selection == null && !undoing && said == null && limit == null }
    // (also while another word stands in its chip's place for a moment, "This is the last page": Escape then left the book)
    host.Back(backOffered && cameFrom != null && jumped) { cameFrom?.let { jump(it, keep = false) } }
    host.Back(selection != null || active != null) { selection = null; active = null }
    // what lies on top closes first: Escape with a dialog open closes the dialog, never the book
    host.Back(sheet == "goto") { sheet = null }
    host.Back(meaning != null) { meaning = null }
    // the keys are the page's again whenever nothing is open over it. Asked once they did not always land (Reader.kt
    // says where that was seen): asked until the page is seen to have them, for a second at most.
    // (also when a place found is stepped to: its "place before" button, pressed at the second place, is switched off
    // at the first and the keys it had went nowhere, so F3 did nothing until the page was clicked)
    LaunchedEffect(sheet, noting, meaning, chrome, active == null, selection == null, limit, undoing, hitAt, found == null) {
        if (sheet == null && noting == null && meaning == null) {
            var tries = 0
            while (tries++ < 60) { runCatching { focus.requestFocus() }; if (hasKeys[0]) break; androidx.compose.runtime.withFrameNanos { } }
        }
    }

    Box(host.pageEdges(Modifier.fillMaxSize()).background(colors.background).focusRequester(focus).onFocusChanged { hasKeys[0] = it.hasFocus }.focusable().onPreviewKeyEvent { e ->
        if (e.type != KeyEventType.KeyDown || sheet != null || noting != null || meaning != null) return@onPreviewKeyEvent false
        val mid = Offset(state.view.width / 2f, state.view.height / 2f)
        val ctrl = e.isCtrlPressed || e.isMetaPressed
        if (e.key == Key.F7) { wordsByKey(); return@onPreviewKeyEvent true }
        if (!ctrl && !e.isAltPressed && byKey(e)) return@onPreviewKeyEvent true
        when {
            ctrl && e.key == Key.F -> { sheet = "find"; true }
            ctrl && e.key == Key.L -> { sheet = "contents"; true }
            ctrl && e.key == Key.G -> { sheet = "goto"; true }
            e.key == Key.F3 -> { toHit(if (e.isShiftPressed) -1 else 1); true }
            ctrl && e.key == Key.C -> { (chosenWords() ?: active?.let { it.anchor?.exact?.ifBlank { null } ?: it.quote })?.let { host.copy(it) }; true }
            ctrl && e.key == Key.D -> { toggleBookmark(); true }
            e.key == Key.F1 || (e.key == Key.Slash && e.isShiftPressed) -> { sheet = "keys"; true }
            e.key == Key.F11 -> { host.fullScreen?.invoke(); host.fullScreen != null }
            ctrl && (e.key == Key.Equals || e.key == Key.Plus || e.key == Key.NumPadAdd) -> { state.zoomAt(state.zoom * 1.25f, mid); true }
            ctrl && (e.key == Key.Minus || e.key == Key.NumPadSubtract) -> { state.zoomAt(state.zoom / 1.25f, mid); true }
            ctrl && (e.key == Key.Zero || e.key == Key.NumPad0) -> { state.zoom = 1f; state.pan = Offset.Zero; state.settle(); true }
            ctrl && (e.key == Key.Two || e.key == Key.NumPad2) -> { state.fitWidth(); true }
            ctrl -> false
            e.key == Key.Spacebar && e.isShiftPressed -> { if (state.paged && !state.flat && state.scrollBy(0f, -state.view.height * 0.9f)) Unit else go(Dir.PREV); true }
            e.key == Key.DirectionRight || e.key == Key.PageDown || e.key == Key.Spacebar -> { if (state.paged && !state.flat && state.scrollBy(0f, state.view.height * 0.9f)) Unit else go(Dir.NEXT); true }
            e.key == Key.DirectionLeft || e.key == Key.PageUp -> { if (state.paged && !state.flat && state.scrollBy(0f, -state.view.height * 0.9f)) Unit else go(Dir.PREV); true }
            e.key == Key.DirectionDown -> { if (state.flat) go(Dir.NEXT) else if (!state.scrollBy(0f, 70 * density) && state.paged) go(Dir.NEXT); true }
            e.key == Key.DirectionUp -> { if (state.flat) go(Dir.PREV) else if (!state.scrollBy(0f, -70 * density) && state.paged) go(Dir.PREV); true }
            e.key == Key.MoveHome -> { jump(0); true }
            e.key == Key.MoveEnd -> { jump(doc.count - 1); true }
            else -> false
        }
    }) {
        PdfSurface(state, prefs.pageTurn(store), prefs.paper, colors.background, marks, hands)

        // another device's place, shown plainly; the person chooses (docs/EUBOOKS.md §5½)
        other?.let { p ->
            Surface(Modifier.align(Alignment.TopCenter).padding(12.dp), shape = MaterialTheme.shapes.medium, tonalElevation = 3.dp) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${p.deviceName.ifBlank { "Another device" }}: p. ${doc.label(pageOf(o, p))}", color = colors.onSurface)
                    Spacer(Modifier.width(12.dp))
                    TextButton(onClick = { other = null; store.answered(p, id); jump(pageOf(o, p)) }) { Text("Go there") }
                    TextButton(onClick = { other = null; store.answered(p, id) }) { Text("Stay") }
                }
            }
        }

        // a page with something this device cannot draw says so: it never just comes out empty
        layers.let { inWindow.firstNotNullOfOrNull { p -> doc.undrawnIfRead(p)?.ifEmpty { null }?.let { p to it } } }?.let { (p, what) ->
            if (other == null) Surface(Modifier.align(Alignment.TopCenter).padding(top = 60.dp, start = 12.dp, end = 12.dp), shape = MaterialTheme.shapes.medium, tonalElevation = 3.dp) {
                Text("Page ${doc.label(p)} holds $what, which eubooks cannot draw on this device yet: that part is left empty.", Modifier.padding(horizontal = 14.dp, vertical = 8.dp), color = colors.onSurface, style = MaterialTheme.typography.bodySmall)
            }
        }

        limit?.let { d -> EuChip(if (d == Dir.NEXT) "This is the last page" else "This is the first page", onDismiss = { limit = null }, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = if (chrome) 126.dp else 14.dp)) }
        // the small chips stand in the page's foot, and over the bar when it shows, never on its buttons
        // (a PDF's bar is lower than a book's: 114 dp. One chip at a time stands there: an Undo first, then a word about
        // what was just done, then the way back, which is still there when the word has gone)
        val chipFoot = if (chrome) 126.dp else 14.dp
        wayBack?.let { p -> EuChip("Back to p. ${doc.label(p)}", onDismiss = { backOffered = false }, onText = { jump(p, keep = false) }, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = chipFoot)) }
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
        if (!undoing && limit == null) said?.let { EuChip(it, onDismiss = { said = null }, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = chipFoot)) }

        androidx.compose.animation.AnimatedVisibility(chrome, enter = androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.fadeOut()) {
            PdfBars(doc, shelved.title, state, marked = bookmarkHere() != null, onMark = { toggleBookmark() }, onClose = onClose,
                onSheet = { sheet = it; chrome = false; pinned = false }, onAbout = {
                    val back = looking && o.mine != null
                    if (back) store.savePlace(id, o.mine!!.chapter, o.mine.offset, o.mine.percent) else store.savePlace(id, PdfPlace.chapter(current), 0, PdfPlace.percent(current, doc.count))
                    onAbout(if (back) PdfPlace.chapter(current) to 0 else null) }, onHeld = { held = it },
                onPage = { jump(it) })
        }

        val chosen = if (dragging) null else chosenWords()
        if (chosen != null && active == null) SelectionBar(Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp), last = store.lastMark,
            onHighlight = { m -> highlightChosen(m) }, onNote = { highlightChosen(store.lastMark, note = true) },
            onCopy = { host.copy(chosen); selection = null }, onLookUp = { lookUp(chosen) },
            onSearch = { words = chosen.replace('\n', ' ').trim().take(80); hitAt = -1; selection = null; sheet = "find" })
        active?.let { a ->
            HighlightBar(a, Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp), onTall = { tall = it },
                // (the colour and nothing else is said: a note that came from another device meanwhile stays)
                onColour = { m -> store.colour(listOf(a), m); store.chooseMark(m); val n = (notes.firstOrNull { it.uid == a.uid } ?: a).copy(colour = m.key); notes = notes.map { if (it.uid == n.uid) n else it }; active = n },
                onNote = { noting = Noting(store.mark(a.uid) ?: a) },
                onCopy = { host.copy(a.words); active = null },
                onRemove = { remove(listOf(a) + com.eumeter.eubooks.core.Highlights.twins(notes, a)) })
        }
    }

    meaning?.let { (w, text) ->
        AlertDialog(onDismissRequest = { meaning = null }, title = { Text(w) },
            text = { SelectionContainer { Text(text, Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) } },
            confirmButton = { TextButton(onClick = { meaning = null }) { Text("Close") } })
    }
    noting?.let { n ->
        NoteBox(n, id, store, onLeave = { noting = null }) { a, left ->
            notes = notes.filter { x -> x.uid != a.uid && n.joins.none { it.uid == x.uid } } + a
            if (n.fresh) selection = null
            if (n.fresh || active?.uid == a.uid) active = a
            noting = null; if (left) said = "Note kept."
        }
    }

    when (sheet) {
        "contents" -> {
            // read here, while the sheet is composed: the list's own block runs while it measures
            val outline = doc.arrived.let { doc.outline }; val toc = outline.orEmpty()
            val was = cameFrom
            ListSheet("Contents", onClose = { sheet = null }) {
            // the place a jump was made from stays here until it is used, long after its chip went
            if (was != null) item(key = "was") {
                Text("Where you were: p. ${doc.label(was)}", Modifier.fillMaxWidth().clickable { jump(was, keep = false) }.padding(horizontal = 16.dp, vertical = 12.dp), color = colors.primary)
            }
            items(toc) { t ->
                Row(Modifier.fillMaxWidth().clickable { jump(t.page, t.y) }.padding(start = (16 + 18 * t.depth).dp, end = 16.dp, top = 12.dp, bottom = 12.dp)) {
                    Text(t.title, Modifier.weight(1f), color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.width(12.dp)); Text(doc.label(t.page), color = colors.onSurfaceVariant)
                }
            }
            if (toc.isEmpty()) item { Text(if (outline == null) "Reading the contents." else "This PDF has no list of contents. The line at the foot of the page goes through it, and its number there takes a page to go to.", Modifier.padding(16.dp), color = colors.onSurfaceVariant) }
            }
        }
        "notes" -> {
            // read here, while the sheet is composed, and handed to the list as plain values: its own block runs while it
            // measures, where what a worker has found since is not seen and the list stood stale
            val where = placed; val scan = doc.scan
            val list = notes.sortedWith(compareBy<Annotation>({ where[it.uid]?.page ?: Int.MAX_VALUE }, { where[it.uid]?.range?.first ?: 0 }).then(IN_BOOK))
            ListSheet("Highlights, notes and bookmarks", onClose = { sheet = null }) {
            if (list.isEmpty()) item { Text(if (scan == true) noWords(doc) + " A page can be bookmarked from the bar." else (if (host.pointer) "Drag over words to choose them" else "Hold a word to choose it") + ", then Highlight. A bookmark is in the bar.", Modifier.padding(16.dp), color = colors.onSurfaceVariant) }
            items(list, key = { it.uid }) { a ->
                val on = where[a.uid]; val mark = a.kind == Kind.BOOKMARK
                Row(Modifier.fillMaxWidth().clickable(enabled = on != null) { on?.let { jump(it.page); if (!mark) active = a } }.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    if (mark) Icon(BookGlyphs.Bookmarked, "Bookmark", Modifier.padding(top = 3.dp).size(16.dp), tint = colors.onSurfaceVariant)
                    else Box(Modifier.padding(top = 6.dp).size(10.dp).background(Color(Mark.of(a.colour).argb), CircleShape))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        if (on != null) Text((if (mark) "Bookmark · " else "") + "p. ${doc.label(on.page)}", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                        Text(a.words, color = colors.onSurface, maxLines = 4, overflow = TextOverflow.Ellipsis)
                        UnderMark(a)
                        if (on == null) Text(if (looked) "Not found on this PDF's pages" else "Looking for it on the pages", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                        else if (on.note.placement == Placement.CHECK) Text("Placed, to check", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                    }
                    // one that stands nowhere on these pages: the person finds its words and says where it goes
                    if (on == null && !mark && scan != true) TextButton(onClick = { placingRow = a; words = firstWords(a.quote); sheet = "find" }) { EuLabel("Find its place") }
                    if (on != null && !mark && on.note.placement == Placement.CHECK) TextButton(onClick = {
                        // the place it is shown at is the one that is confirmed
                        val r = on.range; val t = doc.textIfRead(on.page)?.text ?: doc.wordsNow(on.page)
                        val now = if (r == null) a else a.copy(anchor = Anchor.of(PdfPlace.chapter(on.page), t, r.first.coerceIn(0, t.length), (r.last + 1).coerceIn(0, t.length)))
                        store.settleMark(now, id); notes = notes.map { if (it.uid == a.uid) store.mark(a.uid) ?: now.copy(placement = Placement.PLACED) else it }
                    }) { EuLabel("It is in the right place") }
                    if (on == null) EuIconAction(EuIcons.Delete, "Remove", onClick = { remove(listOf(a)) }, tint = colors.error)
                }
            }
            }
        }
        "keys" -> ListSheet("Keys", onClose = { sheet = null }) {
            items(PDF_KEYS) { (k, what) ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(k, Modifier.width(210.dp), color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
                    Text(what, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        "view" -> ListSheet("View", onClose = { sheet = null }) {
            item { PdfViewRows(doc, id, state, store, prefs, onFlow = { sheet = null; prefs.chooseFlow(id, true) }) }
        }
        "find" -> if (doc.scan == true) ListSheet("Find in this book", onClose = { sheet = null }) {
            item { Text(noWords(doc) + " Its pages can be read, bookmarked and looked at closely.", Modifier.padding(16.dp), color = colors.onSurfaceVariant) }
        } else FindSheet(finder, words, { words = it; hitAt = -1 }, at = hitAt, onHits = { hits = it }, place = { h -> listOfNotNull(doc.outline?.lastOrNull { it.page <= h.chapter }?.title?.ifBlank { null }, "p. ${doc.label(h.chapter)}").joinToString(" · ") }, onClose = { sheet = null; placingRow = null },
            title = if (placingRow != null) "Find its place" else "Find in this book",
            above = placingRow?.let { p -> "Press the place where these words stand, and the highlight is put there. Take words away if nothing is found.\n\u201C" + p.quote.replace('\n', ' ').trim().take(300) + "\u201D" }) { h ->
            val p = placingRow
            if (p != null) {
                // the highlight goes where the person says: from the place found, as long as its words, within its line
                val t = doc.wordsNow(h.chapter)
                val end = (h.start + p.quote.trim().length.coerceAtLeast(h.end - h.start)).coerceAtMost(t.indexOf('\n', h.start).let { if (it < 0) t.length else it }).coerceAtLeast(h.end).coerceAtMost(t.length)
                val n = p.copy(anchor = Anchor.of(PdfPlace.chapter(h.chapter), t, h.start, end), placement = Placement.PLACED, colour = p.colour.ifEmpty { store.lastMark.key })
                store.place(p, n.anchor!!, id, store.lastMark.key); notes = notes.filter { it.uid != n.uid } + n; placingRow = null; sheet = null
                jump(h.chapter); active = n
            } else { jump(h.chapter); found = h; hitAt = hits.indexOf(h) }
        }
        "goto" -> {
            var field by remember { mutableStateOf(fieldOf("")) }
            var none by remember { mutableStateOf(false) }
            val go = { val p = doc.pageNamed(field.text); if (p == null) none = true else jump(p) }
            com.eumeter.look.EuFieldBox({ sheet = null }, "Go to a page",
                content = {
                    // (a number typed straight after Ctrl+G is whole: keys that came before the field had them are kept, Keys.kt)
                    OutlinedTextField(field, { field = it; none = false }, Modifier.fillMaxWidth().typedAtOnce { field = field.typed(it); none = false }, singleLine = true, placeholder = { Text(doc.label(state.current)) },
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { go() }), keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done))
                    Text(if (none) "This PDF has no page “${field.text.trim()}”." else if (doc.labels != null) "A page's own number (${doc.label(0)} to ${doc.label(doc.count - 1)}), or its count from 1 to ${doc.count}." else "1 to ${doc.count}.",
                        Modifier.padding(top = 8.dp), color = if (none) colors.error else colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                },
                confirmButton = { FilledTonalButton(onClick = go) { Text("Go") } }, dismissButton = { TextButton(onClick = { sheet = null }) { Text("Cancel") } })
        }
    }
}

/** Why there is nothing to search, choose or highlight on a PDF's pages: it has no words, or they are printed sideways. */
private fun noWords(doc: PdfDoc): String = if (doc.sideways) "The words of this PDF are printed sideways on its pages, so they can't be searched, chosen or highlighted there. View has “Read as flowing text”, where they can."
    else "This PDF holds pictures of its pages and no words (a scan), so there is nothing in it to search, choose or highlight."

/** The page another device's place, or an older row of this one's, means. */
private fun pageOf(o: OpenPdf, p: Place): Int =
    (if (PdfPlace.isPage(p.chapter)) PdfPlace.page(p.chapter) else PdfFlow.page(o.base, p.chapter, p.offset) ?: (p.percent.toLong() * (o.doc.count - 1) / 100).toInt()).coerceIn(0, o.doc.count - 1)

/**
 * EVERY HIGHLIGHT, NOTE AND BOOKMARK ON ITS PAGE. One made on the pages says its page and is looked for there (and
 * on the pages beside it: another device reads the PDF with another library). One from before, or from the PDF's
 * flowing text, or placed by a Kindle import, says a place in the text eubooks set from the PDF: the printed page
 * it fell on is tried first, then, for words long enough to be told apart, every page. What is not found is kept and
 * listed as not found; nothing is rewritten.
 *
 * A FEW WORDS ARE NOT TAKEN FOR THE SAME WORDS ELSEWHERE ("the weather" on the next page, or in another file of the PDF):
 * away from the page the row says, what stood round them must be there too; and of several places as good as each other,
 * as after a newer edition, the nearest is shown to be checked. [soon] is given what is known after the quick part.
 */
private suspend fun place(doc: PdfDoc, base: Book?, notes: List<Annotation>, id: String, soon: (Map<String, OnPage>) -> Unit): Map<String, OnPage> {
    val out = HashMap<String, OnPage>(); val far = ArrayList<Annotation>()
    suspend fun near(a: Annotation, exact: String, start: Int, page: Int, reach: Int): Boolean {
        for (d in listOf(0) + (1..reach).flatMap { listOf(it, -it) }) {
            val p = page + d
            if (p !in 0 until doc.count) continue
            val t = doc.text(p); val an = (a.anchor ?: Anchor(exact)).copy(exact = exact).let { if (start >= 0) it else it.copy(start = 0) }
            if (d == 0 && start >= 0 && t.text.regionMatches(start, exact, 0, exact.length)) { out[a.uid] = OnPage(a, p, start until start + exact.length); return true }
            val here = com.eumeter.eubooks.core.Refind.onPage(t.text, an)
            if (here == null) { if (exact.length >= 12 || d == 0) t.locate(exact, if (d == 0) start else -1)?.let { out[a.uid] = OnPage(a, p, it); return true } }
            else if (d == 0 || exact.length >= 24 || here.second >= 8) {
                out[a.uid] = OnPage(if (here.third || start >= 0) a else a.copy(placement = Placement.CHECK), p, here.first until here.first + exact.length); return true }
        }
        return false
    }
    /** In another file of the PDF the page says little: every place there is, and what stood round the words decides. */
    fun other(a: Annotation, an: Anchor, page: Int): Boolean {
        class At(val page: Int, val start: Int, val fits: Int, val one: Boolean)
        val all = (0 until doc.count).mapNotNull { p -> com.eumeter.eubooks.core.Refind.onPage(doc.wordsNow(p), an)?.let { At(p, it.first, it.second, it.third) } }
            .sortedWith(compareByDescending<At> { it.fits }.thenBy { kotlin.math.abs(it.page - page) })
        val b = all.firstOrNull() ?: return false; val next = all.getOrNull(1)?.fits
        val sure = b.one && if (next == null) an.exact.length >= 24 || b.fits >= 8 else b.fits >= 16 && b.fits - next >= 8
        out[a.uid] = OnPage(if (sure) a else a.copy(placement = Placement.CHECK), b.page, b.start until b.start + an.exact.length); return true
    }
    for (a in notes) {
        // one with no place at all (from Kindle, and not found in the text set from the PDF): its words are looked for on
        // every page like any other's (it was said not to be found, and had never been looked for)
        val an = a.anchor ?: run { if (a.kind == Kind.HIGHLIGHT && a.quote.isNotBlank()) far += a; null } ?: continue
        // (a note on no highlight is where its location put it: its own words are the person's, and stand on no page)
        val exact = an.exact.ifBlank { if (a.kind == Kind.HIGHLIGHT) a.quote else "" }
        if (PdfPlace.isPage(an.chapter)) {
            val p = PdfPlace.page(an.chapter).coerceIn(0, doc.count - 1)
            if (a.kind == Kind.BOOKMARK || exact.isBlank()) out[a.uid] = OnPage(a, p, null)
            else if (a.file.ifEmpty { a.book } != id && doc.count <= 4000 && withContext(Dispatchers.IO) { other(a, an, p) }) {}
            else if (!near(a, exact, an.start, p, 1)) far += a
        } else {
            val p = if (an.chapter >= 0) PdfFlow.page(base, an.chapter, an.start) else null
            when {
                a.kind == Kind.BOOKMARK || exact.isBlank() -> if (p != null) out[a.uid] = OnPage(a, p.coerceIn(0, doc.count - 1), null)
                a.placement == Placement.UNPLACED && an.chapter < 0 -> far += a
                p == null || !near(a, exact, -1, p.coerceIn(0, doc.count - 1), 2) -> far += a
            }
        }
    }
    if (far.isEmpty()) return out
    soon(HashMap(out))
    // through the whole PDF, once, for those still to be found
    val want = far.mapNotNull { a -> Fold.key((a.anchor?.exact?.ifBlank { null } ?: a.quote)).takeIf { it.length >= 12 }?.let { a to it } }.toMutableList()
    if (want.isEmpty() || doc.count > 4000) return out
    for (p in 0 until doc.count) {
        if (want.isEmpty()) break
        val folded = Fold.key(withContext(Dispatchers.IO) { doc.wordsNow(p) })
        val it = want.iterator()
        while (it.hasNext()) { val (a, k) = it.next(); if (k in folded) { doc.text(p).locate(a.anchor?.exact?.ifBlank { null } ?: a.quote)?.let { r -> out[a.uid] = OnPage(a, p, r); it.remove() } } }
    }
    return out
}

/** The reader's bar over a PDF: as a book's (Reader.kt), with the page where a book has its share read. */
@Composable
private fun PdfBars(doc: PdfDoc, title: String, state: PdfViewState, marked: Boolean, onMark: () -> Unit, onClose: () -> Unit, onSheet: (String) -> Unit, onAbout: () -> Unit, /** The slider is held or the menu is open: the bar must not go. */ onHeld: (Boolean) -> Unit, onPage: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val host = LocalHost.current
    val tip: com.eumeter.look.EuTooltip? = if (host.pointer) com.eumeter.look.EuMouseTooltip else null
    val here = state.current
    doc.arrived
    val chapter = doc.outline?.lastOrNull { it.page <= here }?.title?.ifBlank { null }
    Column(Modifier.fillMaxSize()) {
        Surface(color = colors.surface, tonalElevation = 2.dp) {
            EuTopBar(title, onBack = onClose, divider = false, sub = chapter) {
                EuIconAction(EuIcons.Search, "Find in this book", onClick = { onSheet("find") }, tooltip = tip)
                EuIconAction(if (marked) BookGlyphs.Bookmarked else BookGlyphs.Bookmark, if (marked) "Remove the bookmark" else "Bookmark this page", onClick = onMark, tooltip = tip)
                var more by remember { mutableStateOf(false) }
                DisposableEffect(more) { if (more) onHeld(true); onDispose { if (more) onHeld(false) } }
                host.Back(more) { more = false }
                Box {
                    EuIconAction(EuIcons.More, "More", onClick = { more = true }, tooltip = tip)
                    androidx.compose.material3.DropdownMenu(more, { more = false }) {
                        com.eumeter.look.EuMenuItem(text = { EuLabel("Go to a page") }, onClick = { more = false; onSheet("goto") })
                        if (host.pointer) com.eumeter.look.EuMenuItem(text = { EuLabel("Keys") }, onClick = { more = false; onSheet("keys") })
                        com.eumeter.look.EuMenuItem(text = { EuLabel("About this book") }, onClick = { more = false; onAbout() })
                    }
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Surface(color = colors.surface, tonalElevation = 2.dp) {
            var at by remember(here) { mutableStateOf(here.toFloat()) }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                val shown = at.toInt().coerceIn(0, doc.count - 1)
                Text(if (doc.labels != null) "Page ${doc.label(shown)} · ${shown + 1} of ${doc.count}" else "Page ${shown + 1} of ${doc.count}",
                    Modifier.padding(top = 6.dp).clickable { onSheet("goto") }, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Slider(at, { at = it; onHeld(true) }, Modifier.weight(1f), valueRange = 0f..(doc.count - 1).coerceAtLeast(1).toFloat(), onValueChangeFinished = { onHeld(false); onPage(at.toInt()) },
                        colors = androidx.compose.material3.SliderDefaults.colors(inactiveTrackColor = colors.onSurface.copy(alpha = 0.22f)))
                    Spacer(Modifier.width(12.dp))
                    // a PDF is its pages: where one is in it is a page of so many, not a share ("0%" on page 1 said nothing)
                    Text("${shown + 1} / ${doc.count}", color = colors.onSurfaceVariant)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    TextButton(onClick = { onSheet("contents") }) { EuLabel("Contents") }
                    TextButton(onClick = { onSheet("notes") }) { EuLabel("Highlights") }
                    TextButton(onClick = { onSheet("view") }) { EuLabel("View") }
                }
            }
        }
    }
}

/** How a PDF's pages are shown: every choice, and at the foot the one that leaves the pages for flowing text. */
@Composable
private fun PdfViewRows(doc: PdfDoc, id: String, state: PdfViewState, store: Store, prefs: PdfPrefs, onFlow: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val host = LocalHost.current
    Column(Modifier.padding(16.dp)) {
        PickRow("Pages", PdfLayout.entries, prefs.layout, { it.label }) { prefs.chooseLayout(it) }
        if (prefs.layout == PdfLayout.SPREAD) EuSwitchRow("First page alone", prefs.coverAlone(id), { prefs.chooseCoverAlone(id, it) }, about = "As a cover: the pages that face each other in the book then do here.")
        if (prefs.layout != PdfLayout.SCROLL) PickRow("Page turn", listOf(TurnStyle.CURL, TurnStyle.SLIDE, TurnStyle.NONE), prefs.pageTurn(store), { it.label }) { prefs.choosePageTurn(it) }
        PickRow("Cut the white margins", PdfCrop.entries, prefs.crop, { it.label }) { prefs.chooseCrop(it) }
        PickRow("Paper", PdfPaper.entries, prefs.paper, { it.label }) { prefs.choosePaper(it) }
        Text(when (prefs.paper) { PdfPaper.ASIS -> "The page as its author made it."; PdfPaper.DARK -> "Light turned to dark, colours kept as far as a rule can. Photographs come out wrong."; PdfPaper.SEPIA -> "A warm tint over the page." },
            color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth().padding(top = 8.dp).horizontalScroll(androidx.compose.foundation.rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            Text("Zoom", Modifier.padding(end = 12.dp), color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
            val mid = Offset(state.view.width / 2f, state.view.height / 2f)
            TextButton(onClick = { state.zoomAt(state.zoom / 1.25f, mid) }) { EuLabel("Zoom out") }
            Text("${(state.zoom * 100).toInt()}%", color = colors.onSurfaceVariant)
            TextButton(onClick = { state.zoomAt(state.zoom * 1.25f, mid) }) { EuLabel("Zoom in") }
            TextButton(onClick = { state.zoom = 1f; state.pan = Offset.Zero; state.settle() }) { EuLabel("Fit page") }
            if (prefs.layout != PdfLayout.SCROLL) TextButton(onClick = { state.fitWidth() }) { EuLabel("Fit width") }
        }
        Text(if (host.pointer) "100% is the whole page in the window. Ctrl and the wheel, Ctrl + and Ctrl -; Ctrl 0 fits the page, Ctrl 2 its width." else "100% is the whole page on the screen. Two fingers apart and together; a double tap goes close to the column under it, and back.",
            color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Rotate", Modifier.weight(1f), color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { prefs.chooseTurn(id, prefs.turn(id) + 3) }) { EuLabel("Left") }
            TextButton(onClick = { prefs.chooseTurn(id, prefs.turn(id) + 1) }) { EuLabel("Right") }
        }
        EuThemeRow(device = host.device)
        if (doc.scan == true) Text(noWords(doc), Modifier.padding(top = 12.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        if (doc.scan != true || doc.sideways) {
            Spacer(Modifier.height(12.dp))
            Text("Read as flowing text", color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
            Text("The PDF's words set anew in your own type and size, for a small screen. It is a rough setting made by rule: lines may break in odd places, and tables, formulas and the page's design are lost. The pages stay one tap away.",
                color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onFlow) { EuLabel("Read as flowing text") }
        }
    }
}

/** The keys of a PDF's pages: any book's, and the ones for looking closely. */
internal val PDF_KEYS = listOf(
    "Esc, Alt+Left" to "Back to your books (first closes what is open, or lets go of chosen words)",
    "Right, Down, Page Down, Space" to "The next page (a page looked at closely moves down first)",
    "Left, Up, Page Up, Shift+Space" to "Back a page",
    "Home, End" to "The first, the last page",
    "Ctrl+F" to "Find in this book",
    "F3, Shift+F3" to "The next place found, the one before",
    "Ctrl+L" to "Contents",
    "Ctrl+G" to "Go to a page",
    "F11" to "Full screen, and back",
    "Ctrl+D" to "Bookmark this page, or take the bookmark off",
    "Ctrl+C" to "Copy the chosen words",
    "F7" to "Choose words with the keyboard: arrows from word to word and line to line, Shift and an arrow reach further, H highlights, N writes a note, Escape lets go",
    "F1 or ?" to "These keys",
    "Ctrl and the wheel, Ctrl + and Ctrl -" to "Zoom in and out",
    "Ctrl+0, Ctrl+2" to "Fit the page, fit its width",
    "The wheel" to "One push, one page; a page looked at closely moves",
    "A click at the page's edge" to "Turns the page",
    "A click in the middle" to "Shows or hides the bar",
    "A drag over words" to "Chooses them: Highlight, Note, Copy, Look up, Search",
    "A double click" to "Chooses a word",
)
