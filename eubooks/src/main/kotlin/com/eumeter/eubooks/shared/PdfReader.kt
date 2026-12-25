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
internal fun PdfReading(shelved: Shelved, file: File, store: Store, prefs: PdfPrefs, at: Pair<Int, Int>?, onNotes: Boolean, onAbout: () -> Unit, /** A highlight not placed in this PDF, whose place the person is about to find. */ placing: Annotation? = null, close: () -> Unit) {
    val host = LocalHost.current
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
private fun PdfBook(o: OpenPdf, shelved: Shelved, store: Store, prefs: PdfPrefs, at: Pair<Int, Int>?, onNotes: Boolean, onAbout: () -> Unit, placing: Annotation?, close: () -> Unit) {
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
    LaunchedEffect(notes) { val here = this; placed = withContext(Dispatchers.Default) { place(doc, o.base, notes) { early -> here.launch { placed = early } } } }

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
    var noteFor by remember { mutableStateOf<Annotation?>(null) }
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
    // what was just removed, with its way back for a few seconds; and a word about what was just done
    var removed by remember { mutableStateOf<List<Annotation>>(emptyList()) }
    LaunchedEffect(removed) { if (removed.isNotEmpty()) { delay(9000); removed = emptyList() } }
    var said by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(said) { if (said != null) { delay(5000); said = null } }
    // the bar does not go by itself while a small chip stands over it (the way back, an Undo): the chip stands lower
    // without the bar, so it dropped away from under the pointer reaching for it (Reader.kt says how that was found)
    val chipOverBar = backOffered || removed.isNotEmpty()
    LaunchedEffect(chrome, pinned, stir, chipOverBar) { if (chrome && !pinned && !chipOverBar) { delay(if (stir == 0) 3500 else 2600); if (!overBars) chrome = false } }
    // the same rule as any book's (core Reading.counts): opening a PDF and turning a page is looking, not reading
    remember(id) { store.opened(id) }
    val openedAt = remember { System.currentTimeMillis() }
    var turnsOn by remember { mutableStateOf(0) }
    var pageBefore by remember { mutableStateOf(-1) }
    var freshNote by remember { mutableStateOf<String?>(null) }      // a highlight that is made only when its note is kept
    var noteJoins by remember { mutableStateOf<List<Annotation>>(emptyList()) }   // the highlights it then takes into itself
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
        active?.let { a -> val p = placed[a.uid]?.page ?: a.anchor?.chapter?.takeIf { PdfPlace.isPage(it) }?.let { PdfPlace.page(it) }; if (state.sheets().none { it.page == p }) active = null }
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
        if (had != null) { store.write(had.copy(deleted = true)); notes = notes.filter { it.uid != had.uid }; return }
        val p = state.current
        val a = Annotation(uid = UUID.randomUUID().toString(), book = id, kind = Kind.BOOKMARK, anchor = Anchor("", chapter = PdfPlace.chapter(p), start = 0, end = 0), placement = Placement.PLACED,
            quote = doc.textIfRead(p)?.text?.take(90)?.replace('\n', ' ')?.replace('\t', ' ')?.trim().orEmpty().ifEmpty { "Page ${doc.label(p)}" }, source = "eubooks")
        store.write(a); notes = notes + a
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
                    for (b in t.rects(x.range.first, x.range.last + 1)) out += PageMarkBox(b, c)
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
    DisposableEffect(volumeTurns, sheet == null && noteFor == null && meaning == null) {
        if (volumeTurns && sheet == null && noteFor == null && meaning == null) host.volumeKeys = { down -> go(if (down) Dir.NEXT else Dir.PREV) }
        onDispose { host.volumeKeys = null }
    }
    fun indexAt(p: Offset, nearest: Boolean, onPage: Int = -1): Pair<Sheet, Int>? {
        val s = (if (onPage >= 0) state.sheets().firstOrNull { it.page == onPage } else state.sheetAt(p)) ?: return null
        val q = s.toPage(p)
        return doc.textIfRead(s.page)?.indexAt(q.x, q.y, nearest)?.let { s to it }
    }
    fun chosenWords(): String? = selection?.let { r -> doc.textIfRead(selPage)?.text?.let { t -> t.substring(r.first.coerceIn(0, t.length), (r.last + 1).coerceIn(0, t.length)) } }?.takeIf { it.isNotBlank() }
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
            if (same != null) { selection = null; active = same; noteFor = same } else { freshNote = a.uid; noteFor = a; noteJoins = joined }
            return
        }
        if (same == null) joined.forEach { store.write(it.copy(deleted = true)) }
        store.write(a); store.chooseMark(m)
        notes = notes.filter { n -> n.uid != a.uid && joined.none { it.uid == n.uid } } + a
        selection = null
    }
    /** Removed at once, with a way back for a few seconds (any book's "Highlight removed | Undo"). */
    fun remove(list: List<Annotation>) {
        if (list.isEmpty()) return
        list.forEach { store.write(it.copy(deleted = true)) }
        notes = notes.filter { n -> list.none { it.uid == n.uid } }
        active = null; removed = list
    }
    fun undoRemove() { removed.forEach { store.write(it.copy(deleted = false)) }; notes = notes.filter { n -> removed.none { it.uid == n.uid } } + removed; removed = emptyList() }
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
    val wayBack = cameFrom?.takeIf { backOffered && active == null && selection == null && removed.isEmpty() && said == null && limit == null }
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
    LaunchedEffect(sheet, noteFor, meaning, chrome, active == null, selection == null, limit, removed.isEmpty(), hitAt, found == null) {
        if (sheet == null && noteFor == null && meaning == null) {
            var tries = 0
            while (tries++ < 60) { runCatching { focus.requestFocus() }; if (hasKeys[0]) break; androidx.compose.runtime.withFrameNanos { } }
        }
    }

    Box(host.pageEdges(Modifier.fillMaxSize()).background(colors.background).focusRequester(focus).onFocusChanged { hasKeys[0] = it.hasFocus }.focusable().onPreviewKeyEvent { e ->
        if (e.type != KeyEventType.KeyDown || sheet != null || noteFor != null || meaning != null) return@onPreviewKeyEvent false
        val mid = Offset(state.view.width / 2f, state.view.height / 2f)
        val ctrl = e.isCtrlPressed || e.isMetaPressed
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
                    TextButton(onClick = { other = null; jump(pageOf(o, p)) }) { Text("Go there") }
                    TextButton(onClick = { other = null }) { Text("Stay") }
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
        if (removed.isNotEmpty()) EuChip(if (removed.size == 1) "Highlight removed" else "${removed.size} removed", onDismiss = { removed = emptyList() },
            action = "Undo", onAction = { undoRemove() }, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = chipFoot))
        // THE PLACE FOUND, AMONG THE OTHERS: which of them this is, with the one before and the next a press away
        if (found != null && hitAt in hits.indices && active == null && selection == null && limit == null) {
            Surface(Modifier.align(Alignment.BottomCenter).padding(bottom = chipFoot + (if (wayBack != null || removed.isNotEmpty() || said != null) 52.dp else 0.dp)), shape = MaterialTheme.shapes.extraLarge, color = colors.surfaceVariant, tonalElevation = 4.dp) {
                Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    EuIconAction(EuIcons.Previous, "The place before", onClick = { toHit(-1) }, enabled = hitAt > 0)
                    Text("Place ${hitAt + 1} of ${hits.size}", Modifier.padding(horizontal = 6.dp), color = colors.onSurface, style = MaterialTheme.typography.labelLarge)
                    EuIconAction(EuIcons.Next, "The next place", onClick = { toHit(1) }, enabled = hitAt < hits.size - 1)
                    EuIconAction(EuIcons.Close, "Done with these places", onClick = { found = null })
                }
            }
        }
        if (removed.isEmpty() && limit == null) said?.let { EuChip(it, onDismiss = { said = null }, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = chipFoot)) }

        androidx.compose.animation.AnimatedVisibility(chrome, enter = androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.fadeOut()) {
            PdfBars(doc, shelved.title, state, marked = bookmarkHere() != null, onMark = { toggleBookmark() }, onClose = onClose,
                onSheet = { sheet = it; chrome = false; pinned = false }, onAbout = { if (looking && o.mine != null) store.savePlace(id, o.mine.chapter, o.mine.offset, o.mine.percent); onAbout() },
                onPage = { jump(it) })
        }

        val chosen = if (dragging) null else chosenWords()
        if (chosen != null && active == null) SelectionBar(Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp), last = store.lastMark,
            onHighlight = { m -> highlightChosen(m) }, onNote = { highlightChosen(store.lastMark, note = true) },
            onCopy = { host.copy(chosen); selection = null }, onLookUp = { lookUp(chosen) },
            onSearch = { words = chosen.replace('\n', ' ').trim().take(80); hitAt = -1; selection = null; sheet = "find" })
        active?.let { a ->
            HighlightBar(a, Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp),
                onColour = { m -> val n = a.copy(colour = m.key); store.write(n); store.chooseMark(m); notes = notes.map { if (it.uid == n.uid) n else it }; active = n },
                onNote = { noteFor = a },
                onCopy = { host.copy(a.anchor?.exact?.ifBlank { null } ?: a.quote); active = null },
                onRemove = { remove(listOf(a) + com.eumeter.eubooks.core.Highlights.twins(notes, a)) })
        }
    }

    meaning?.let { (w, text) ->
        AlertDialog(onDismissRequest = { meaning = null }, title = { Text(w) },
            text = { SelectionContainer { Text(text, Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) } },
            confirmButton = { TextButton(onClick = { meaning = null }) { Text("Close") } })
    }
    noteFor?.let { a ->
        var field by remember(a.uid) { mutableStateOf(fieldOf(a.note)) }
        val fresh = freshNote == a.uid
        // Cancel: nothing is made and nothing is lost. Words only chosen stay chosen.
        fun leave() { freshNote = null; noteFor = null; noteJoins = emptyList() }
        fun keep() {
            val n = a.copy(note = field.text.trim()); store.write(n)
            if (fresh) {
                val joined = noteJoins; joined.forEach { store.write(it.copy(deleted = true)) }
                store.chooseMark(Mark.of(n.colour)); notes = notes.filter { x -> x.uid != n.uid && joined.none { it.uid == x.uid } } + n; selection = null
            } else notes = notes.map { if (it.uid == n.uid) n else it }
            if (fresh || active?.uid == n.uid) active = n
            leave()
        }
        // WHAT WAS TYPED IS NEVER LOST BY A PRESS BESIDE THE BOX, OR BY BACK (the second walk; any book's note box does
        // the same): those keep the note as Keep does, and say so. Only Cancel, which says what it does, lets typed
        // words go. With nothing typed (or a note emptied, which may be a slip) they leave all as it was.
        fun dismiss() { if (field.text.isNotBlank() && field.text.trim() != a.note.trim()) { keep(); said = "Note kept." } else leave() }
        host.Back(true) { dismiss() }
        AlertDialog(onDismissRequest = { dismiss() }, title = { Text(if (a.note.isBlank()) "Note" else "Edit note") },
            text = { Column {
                Text("“" + (a.anchor?.exact?.ifBlank { null } ?: a.quote).replace('\n', ' ').trim() + "”", Modifier.padding(bottom = 10.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
                // the field has the keys the moment it is there, and what was typed before they landed (Keys.kt)
                OutlinedTextField(field, { field = it }, Modifier.fillMaxWidth().typedAtOnce { field = field.typed(it) }, minLines = 3, placeholder = { Text("Your note") })
            } },
            confirmButton = { FilledTonalButton(onClick = { keep() }) { Text("Keep") } },
            dismissButton = { TextButton(onClick = { leave() }) { Text("Cancel") } })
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
            val list = notes.sortedWith(compareBy({ where[it.uid]?.page ?: Int.MAX_VALUE }, { where[it.uid]?.range?.first ?: 0 }))
            ListSheet("Highlights, notes and bookmarks", onClose = { sheet = null },
                foot = { if (removed.isNotEmpty()) EuChip(if (removed.size == 1) "Removed" else "${removed.size} removed", onDismiss = { removed = emptyList() }, action = "Undo", onAction = { undoRemove() }) }) {
            if (list.isEmpty()) item { Text(if (scan == true) "This PDF holds pictures of its pages and no words, so there is nothing to highlight. A page can be bookmarked from the bar." else (if (host.pointer) "Drag over words to choose them" else "Hold a word to choose it") + ", then Highlight. A bookmark is in the bar.", Modifier.padding(16.dp), color = colors.onSurfaceVariant) }
            items(list, key = { it.uid }) { a ->
                val on = where[a.uid]; val mark = a.kind == Kind.BOOKMARK
                Row(Modifier.fillMaxWidth().clickable(enabled = on != null) { on?.let { jump(it.page); if (!mark) active = a } }.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    if (mark) Icon(BookGlyphs.Bookmarked, "Bookmark", Modifier.padding(top = 3.dp).size(16.dp), tint = colors.onSurfaceVariant)
                    else Box(Modifier.padding(top = 6.dp).size(10.dp).background(Color(Mark.of(a.colour).argb), CircleShape))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        if (on != null) Text((if (mark) "Bookmark · " else "") + "p. ${doc.label(on.page)}", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                        Text(a.anchor?.exact?.ifBlank { null } ?: a.quote, color = colors.onSurface, maxLines = 4, overflow = TextOverflow.Ellipsis)
                        if (a.note.isNotBlank()) Text(a.note, color = colors.primary, style = MaterialTheme.typography.bodyMedium)
                        if (on == null) Text("Not found on this PDF's pages", color = colors.error, style = MaterialTheme.typography.labelSmall)
                        else if (a.placement == Placement.CHECK) Text("Placed, to check", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                    }
                    // one that stands nowhere on these pages: the person finds its words and says where it goes
                    if (on == null && !mark && scan != true) TextButton(onClick = { placingRow = a; words = firstWords(a.quote); sheet = "find" }) { EuLabel("Find its place") }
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
            item { Text("This PDF holds pictures of its pages and no words (a scan). Its pages can be read, bookmarked and looked at closely; there is nothing in it to search, choose or highlight.", Modifier.padding(16.dp), color = colors.onSurfaceVariant) }
        } else FindSheet(finder, words, { words = it; hitAt = -1 }, at = hitAt, onHits = { hits = it }, place = { h -> listOfNotNull(doc.outline?.lastOrNull { it.page <= h.chapter }?.title?.ifBlank { null }, "p. ${doc.label(h.chapter)}").joinToString(" · ") }, onClose = { sheet = null; placingRow = null },
            title = if (placingRow != null) "Find its place" else "Find in this book",
            above = placingRow?.let { p -> "Press the place where these words stand, and the highlight is put there. Take words away if nothing is found.\n\u201C" + p.quote.replace('\n', ' ').trim().take(300) + "\u201D" }) { h ->
            val p = placingRow
            if (p != null) {
                // the highlight goes where the person says: from the place found, as long as its words, within its line
                val t = doc.wordsNow(h.chapter)
                val end = (h.start + p.quote.trim().length.coerceAtLeast(h.end - h.start)).coerceAtMost(t.indexOf('\n', h.start).let { if (it < 0) t.length else it }).coerceAtLeast(h.end).coerceAtMost(t.length)
                val n = p.copy(anchor = Anchor.of(PdfPlace.chapter(h.chapter), t, h.start, end), placement = Placement.PLACED, colour = p.colour.ifEmpty { store.lastMark.key })
                store.write(n); notes = notes.filter { it.uid != n.uid } + n; placingRow = null; sheet = null
                jump(h.chapter); active = n
            } else { jump(h.chapter); found = h; hitAt = hits.indexOf(h) }
        }
        "goto" -> {
            var field by remember { mutableStateOf(fieldOf("")) }
            var none by remember { mutableStateOf(false) }
            val go = { val p = doc.pageNamed(field.text); if (p == null) none = true else jump(p) }
            AlertDialog(onDismissRequest = { sheet = null }, title = { Text("Go to a page") },
                text = { Column {
                    // (a number typed straight after Ctrl+G is whole: keys that came before the field had them are kept, Keys.kt)
                    OutlinedTextField(field, { field = it; none = false }, Modifier.fillMaxWidth().typedAtOnce { field = field.typed(it); none = false }, singleLine = true, placeholder = { Text(doc.label(state.current)) },
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { go() }), keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done))
                    Text(if (none) "This PDF has no page “${field.text.trim()}”." else if (doc.labels != null) "A page's own number (${doc.label(0)} to ${doc.label(doc.count - 1)}), or its count from 1 to ${doc.count}." else "1 to ${doc.count}.",
                        Modifier.padding(top = 8.dp), color = if (none) colors.error else colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                } },
                confirmButton = { FilledTonalButton(onClick = go) { Text("Go") } }, dismissButton = { TextButton(onClick = { sheet = null }) { Text("Cancel") } })
        }
    }
}

/** The page another device's place, or an older row of this one's, means. */
private fun pageOf(o: OpenPdf, p: Place): Int =
    (if (PdfPlace.isPage(p.chapter)) PdfPlace.page(p.chapter) else PdfFlow.page(o.base, p.chapter, p.offset) ?: (p.percent.toLong() * (o.doc.count - 1) / 100).toInt()).coerceIn(0, o.doc.count - 1)

/**
 * EVERY HIGHLIGHT, NOTE AND BOOKMARK ON ITS PAGE. One made on the pages says its page and is looked for there (and
 * on the pages beside it: another device reads the PDF with another library). One from before, or from the PDF's
 * flowing text, or placed by a Kindle import, says a place in the text eubooks set from the PDF: the printed page
 * it fell on is tried first, then, for words long enough to be told apart, every page. What is not found is kept and
 * listed as not found; nothing is rewritten. [soon] is given what is known after the quick part.
 */
private suspend fun place(doc: PdfDoc, base: Book?, notes: List<Annotation>, soon: (Map<String, OnPage>) -> Unit): Map<String, OnPage> {
    val out = HashMap<String, OnPage>(); val far = ArrayList<Annotation>()
    suspend fun near(a: Annotation, exact: String, start: Int, page: Int, reach: Int): Boolean {
        for (d in listOf(0) + (1..reach).flatMap { listOf(it, -it) }) {
            val p = page + d
            if (p !in 0 until doc.count) continue
            doc.text(p).locate(exact, if (d == 0) start else -1)?.let { out[a.uid] = OnPage(a, p, it); return true }
        }
        return false
    }
    for (a in notes) {
        val an = a.anchor ?: continue
        val exact = an.exact.ifBlank { if (a.kind == Kind.BOOKMARK) "" else a.quote }
        if (PdfPlace.isPage(an.chapter)) {
            val p = PdfPlace.page(an.chapter).coerceIn(0, doc.count - 1)
            if (a.kind == Kind.BOOKMARK || exact.isBlank()) out[a.uid] = OnPage(a, p, null) else if (!near(a, exact, an.start, p, 1)) far += a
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
private fun PdfBars(doc: PdfDoc, title: String, state: PdfViewState, marked: Boolean, onMark: () -> Unit, onClose: () -> Unit, onSheet: (String) -> Unit, onAbout: () -> Unit, onPage: (Int) -> Unit) {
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
                    Slider(at, { at = it }, Modifier.weight(1f), valueRange = 0f..(doc.count - 1).coerceAtLeast(1).toFloat(), onValueChangeFinished = { onPage(at.toInt()) },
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
        if (doc.scan != true) {
            Spacer(Modifier.height(12.dp))
            Text("Read as flowing text", color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
            Text("The PDF's words set anew in your own type and size, for a small screen. It is a rough setting made by rule: lines may break in odd places, and tables, formulas and the page's design are lost. The pages stay one tap away.",
                color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onFlow) { EuLabel("Read as flowing text") }
        } else Text("This PDF holds pictures of its pages and no words (a scan): it is read as its pages, and there is nothing in it to search, choose or highlight.", Modifier.padding(top = 12.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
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
    "F1 or ?" to "These keys",
    "Ctrl and the wheel, Ctrl + and Ctrl -" to "Zoom in and out",
    "Ctrl+0, Ctrl+2" to "Fit the page, fit its width",
    "The wheel" to "One push, one page; a page looked at closely moves",
    "A click at the page's edge" to "Turns the page",
    "A click in the middle" to "Shows or hides the bar",
    "A drag over words" to "Chooses them: Highlight, Note, Copy, Look up, Search",
    "A double click" to "Chooses a word",
)
