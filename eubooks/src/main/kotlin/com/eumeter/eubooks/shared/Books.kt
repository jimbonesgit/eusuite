package com.eumeter.eubooks

import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.eubooks.core.Epub
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerInput
import com.eumeter.eubooks.core.Annotation
import com.eumeter.eubooks.core.BookNames
import com.eumeter.eubooks.core.Fold
import com.eumeter.eubooks.core.Reading.Stand
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.horizontalScroll
import com.eumeter.look.EuConfirm
import com.eumeter.look.EuGearMenu
import com.eumeter.look.EuIconAction
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuMenuItem
import com.eumeter.look.EuTheme
import com.eumeter.look.EuThemeChoice
import com.eumeter.look.EuTopBar
import com.eumeter.look.rememberEuSettingsState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.eumeter.look.EuSearchField

/** A book to open, and where: null = where this device was. [notes]: on its list of highlights. */
private class Opening(val book: Shelved, val at: Pair<Int, Int>? = null, val notes: Boolean = false, /** A highlight whose place is to be found in the book. */ val placing: Annotation? = null, /** Opened at this highlight, wherever it stands in the file there is now. */ val toward: Annotation? = null)

/** eubooks: the library, and a book open over it. */
@Composable
fun BooksApp(store: Store, kindle: KindleIn = run { val h = LocalHost.current; remember { KindleIn(store, h) } }, startOnKindle: Boolean = false, /** Grows each time the Kindle page is asked for from outside while eubooks is open (a share's card). */ kindleAsked: Int = 0,
    /** Starts eubooks again with an empty library ([Shelves]), told whether another device asked for it. */ onAgain: ((elsewhere: Boolean) -> Unit)? = null) {
    val host = LocalHost.current
    var open by remember { mutableStateOf<Opening?>(null) }
    var onKindle by remember(startOnKindle) { mutableStateOf(startOnKindle) }
    LaunchedEffect(kindleAsked) { if (kindleAsked > 0) onKindle = true }
    var onSettings by remember { mutableStateOf(false) }
    var about by remember { mutableStateOf<Shelved?>(null) }
    val view = remember { ShelfView() }
    // what adds books goes on whatever page is opened meanwhile, and says what came of it on the shelf
    val adding = rememberCoroutineScope()
    var onMarks by remember { mutableStateOf(false) }
    val marksView = remember { MarksView() }
    val settings = rememberEuSettingsState()
    // what was typed in the library's search, kept while a book found by it is open
    var query by remember { mutableStateOf<String?>(null) }
    // (whatever was open gives way to it; a note being typed waits on the shelf)
    LaunchedEffect(kindleAsked) { if (kindleAsked > 0) { about = null; open = null; onMarks = false; onSettings = false } }
    // the door stays ready: on the desktop eubooks looks in its places by itself while it is open
    if (host.doorDir != null) LaunchedEffect(kindle) {
        while (true) { runCatching { kindle.look() }; kotlinx.coroutines.delay(4000) }
    }
    // books put in the library's folder by any program, or brought by eusync, stand on the shelf by themselves
    LaunchedEffect(store) {
        while (true) { withContext(Dispatchers.IO) { runCatching { store.look() } }; kotlinx.coroutines.delay(4000) }
    }
    LaunchedEffect(store.carrying) {
        while (store.carrying) { withContext(Dispatchers.IO) { runCatching { store.settle() } }; kotlinx.coroutines.delay(15_000) }
    }
    // started again on another device: here too, but never under an open book (Shelves then makes all of this anew)
    LaunchedEffect(store.againDue, open == null && about == null && !onMarks) { if (store.againDue && open == null && about == null && !onMarks) withContext(Dispatchers.IO) { onAgain?.invoke(true) } }
    // a book came into the library: whatever Kindle highlights were waiting for it go in
    LaunchedEffect(store.libraryVersion) { if (kindle.transfer.dir.isDirectory) runCatching { kindle.refresh() } }
    // waiting highlights are looked for in the books' own words a few books at a time, until every book was looked at
    LaunchedEffect(kindle.more) { while (kindle.more) { kotlinx.coroutines.delay(600); runCatching { kindle.refresh() } } }
    // THE BOOK THAT WAS OPEN COMES BACK when the phone ended eubooks behind the person's back to make room (they left it
    // open and came back later): kept with the window's own saved state, so a start by hand begins on the shelf as ever
    var openId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val id = openId
        if (id != null && open == null) withContext(Dispatchers.IO) { runCatching { store.shelf().firstOrNull { it.id == id } }.getOrNull() }?.let { if (open == null) open = Opening(it) }
        settled = true
    }
    LaunchedEffect(open, settled) { if (open != null) openId = open?.book?.id else if (settled) openId = null }
    val o = open
    val ab = about
    val page = when { ab != null -> "about"; o != null -> "book"; onMarks -> "marks"; onKindle -> "kindle"; onSettings -> "settings"; else -> "library" }
    Box(Modifier.fillMaxSize()) {
    com.eumeter.look.EuPageArrive(page, when (page) { "book" -> 5; "about" -> 4; "marks" -> 3; "kindle" -> 2; "settings" -> 1; else -> 0 }) { when {
        // About this book, asked for inside a book, lies over it: Back returns INTO the book, where one was (it used to
        // close the book and land on the shelf)
        ab != null -> BookPage(ab, store, kindle, onClose = { about = null }, onOpen = { about = null; if (open?.book?.id != it.id) open = Opening(it) }, onNotes = { about = null; open = Opening(it, notes = true) },
            onSeries = { view.series = it; view.collection = ""; view.filter = ShelfFilter.ALL; query = null; about = null; open = null })
        o != null -> ReaderScreen(o.book, store, at = o.at, onNotes = o.notes, placing = o.placing, toward = o.toward, onClose = { open = null },
            // Back from About returns to the page one was on, not to where and why the book was opened (a highlight looked
            // at an hour ago, the list, a place being given): that is done
            onAbout = { at -> open = Opening(o.book, at); about = o.book })
        // every highlight of every book; a book opened from it comes back to it, where one was
        onMarks -> AllMarks(store, marksView, onClose = { onMarks = false }, onOpenAt = { b, a -> open = Opening(b, toward = a) }, onPlace = { b, a -> open = Opening(b, placing = a) })
        onKindle -> KindleScreen(store, kindle, onClose = { onKindle = false }, onOpen = { open = Opening(it) })
        onSettings -> BooksSettings(store, settings, onClose = { onSettings = false }, onKindle = { onKindle = true }, onAgain = onAgain?.let { again -> { adding.launch(Dispatchers.IO) { again(false) } } })
        else -> LibraryScreen(store, onOpen = { open = Opening(it) }, onKindle = { onKindle = true }, kindle = kindle,
            query = query, onQuery = { query = it },
            onOpenAt = { b, c, p -> open = Opening(b, c to p) }, onNotes = { open = Opening(it, notes = true) },
            onSettings = { onSettings = true }, onAbout = { about = it }, view = view, onMarks = { onMarks = true }, onMark = { b, a -> open = Opening(b, toward = a) }, adding = adding)
    } }
    BoardOver(store)
    }
    // before a book's words go to another app, once: over whatever is open
    HandOverAsk(host)
}

private class Shelf(val books: List<Shelved>, val read: Map<String, Place>, /** Books with highlights whose files are not here. */ val missing: List<Shelved> = emptyList())

/** Which books the shelf shows: all of them, or those unread, being read, read (core Reading). */
enum class ShelfFilter(val label: String, val stand: Stand?) { ALL("All", null), UNREAD("Unread", Stand.UNREAD), READING("Reading", Stand.READING), READ("Read", Stand.READ) }

/** THE SHELF AS IT WAS LEFT: where it was scrolled to and what it was showing, kept while a book is open over it, so leaving a book lands where one was. */
class ShelfView {
    val grid = LazyGridState(); var filter by mutableStateOf(ShelfFilter.ALL)
    /** One collection's id: only its books are shown; empty: every book. */
    var collection by mutableStateOf("")
    /** One series' name: only its books, in the series' own order; empty: every book. */
    var series by mutableStateOf("")
    /** What was said of the books just brought in, a line each, until it is put away; and those books, offered to be marked as read. */
    var said by mutableStateOf<List<String>>(emptyList())
    var fresh by mutableStateOf<Set<String>>(emptySet())
    /** How many times books are being brought in now. */
    var adding by mutableStateOf(0)
    /** Whether a text field was made once in this window already (the shelf does it out of sight, see there). */
    internal var fieldWarmed = false
}

/** A collection being named: [id] the one renamed, or null for a new one that [books] then go into. */
private class Naming(val id: String?, val books: Set<String>, val was: String = "")

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun LibraryScreen(
    store: Store, onOpen: (Shelved) -> Unit, onKindle: () -> Unit = {}, kindle: KindleIn? = null,
    query: String? = null, onQuery: (String?) -> Unit = {},
    onOpenAt: (Shelved, Int, Int) -> Unit = { b, _, _ -> onOpen(b) }, onNotes: (Shelved) -> Unit = onOpen, onSettings: () -> Unit = {},
    onAbout: (Shelved) -> Unit = {}, view: ShelfView = remember { ShelfView() }, onMarks: () -> Unit = {},
    /** Opens the book at a highlight of it. */ onMark: (Shelved, Annotation) -> Unit = { b, a -> val at = a.anchor; if (at != null) onOpenAt(b, at.chapter, at.start) else onNotes(b) },
    /** What books are added in: it outlives this page. */ adding: kotlinx.coroutines.CoroutineScope? = null,
) {
    val host = LocalHost.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    var version by remember { mutableIntStateOf(0) }
    fun tell(line: String) { view.said = listOf(line); view.fresh = emptySet() }
    val picked = com.eumeter.look.rememberEuSelection<String>()
    var removing by remember { mutableStateOf<Shelved?>(null) }
    var checking by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    // what the shelf shows now, in its order: "Select all" and a Shift-click's range mean these, never the whole library
    val shownIds = remember { arrayOf<List<String>>(emptyList()) }
    var lastPick by remember { mutableStateOf<String?>(null) }
    // books just marked read or unread, with how they stood: Undo puts every one back
    var marked by remember { mutableStateOf<Pair<String, Map<String, String>>?>(null) }
    LaunchedEffect(marked) { if (marked != null) { kotlinx.coroutines.delay(9000); marked = null } }
    fun mark(ids: Collection<String>, read: Boolean) {
        val list = ids.toList(); if (list.isEmpty()) return
        val was = store.readWords(list); store.markRead(list, read)
        marked = (if (list.size == 1) (if (read) "Marked as read" else "Marked as unread") else "${list.size} books marked as " + (if (read) "read" else "unread")) to was
    }
    // how high the row of books last opened stands at the shelf's foot: what is said over the foot stands above it
    var foot by remember { mutableIntStateOf(0) }
    var naming by remember { mutableStateOf<Naming?>(null) }
    var collecting by remember { mutableStateOf<Set<String>?>(null) }
    var removingCollection by remember { mutableStateOf<String?>(null) }
    val collections = remember(store.stateVersion) { store.collections() }
    LaunchedEffect(collections) { if (view.collection.isNotEmpty() && collections.none { it.first == view.collection }) view.collection = "" }
    val shelf by produceState<Shelf?>(null, version, store.libraryVersion) {
        value = withContext(Dispatchers.IO) { Shelf(runCatching { store.shelf() }.getOrDefault(emptyList()), runCatching { store.myPlaces() }.getOrDefault(emptyMap()), runCatching { store.missing() }.getOrDefault(emptyList())) }
    }
    /** Books brought in by [take], whatever page is opened meanwhile; what came of each stands on the shelf until it is put away. */
    fun bring(take: suspend () -> List<String>) {
        (adding ?: scope).launch {
            view.adding++
            try {
                val before = withContext(Dispatchers.IO) { runCatching { store.shelf().map { it.id }.toSet() }.getOrDefault(emptySet()) }
                val words = runCatching { take() }.getOrElse { e -> if (e is kotlinx.coroutines.CancellationException) throw e; listOf("It couldn't be added: " + com.eumeter.eubooks.core.Keeper.why(e) + ".") }
                view.said = gathered(words)
                view.fresh = withContext(Dispatchers.IO) { runCatching { store.shelf().map { it.id }.toSet() - before }.getOrDefault(emptySet()) }
            } finally { view.adding--; version++ }
        }
    }
    fun add() = host.chooseBooks { chosen -> bring {
        // the same door as a drop: a web page or a text may be Kindle's notes, everything else is a book
        kindle?.receive(chosen)?.also { kindle.dismiss() }
            ?: withContext(Dispatchers.IO) { chosen.filter { (n, _) -> !com.eumeter.eubooks.core.KindleParts.isSide(n) || chosen.none { m -> n in com.eumeter.eubooks.core.KindleParts.sides(m.first, chosen.map { it.first }) } }
                .map { (name, input) -> runCatching { store.add(name, store.sidesOf(name, chosen.toMap()), input) }.getOrElse { notAdded(name, it) } } }
    } }
    // A WHOLE FOLDER at once (2026-12-21, Jim: "couldn't even get my books all in yet"): every book in it and in the
    // folders inside it, each known by what it is; what can't be read is named with why. Kindle's notes stay the Kindle door's.
    fun addFolder() = host.chooseFolder("books") { folder -> if (folder != null) bring { withContext(Dispatchers.IO) { store.addFolder(folder) } } }
    // Escape puts away what was said of the books brought in
    host.Back(view.said.isNotEmpty()) { view.said = emptyList(); view.fresh = emptySet() }
    // Escape first empties the search, then closes it (one way in every search field of eubooks)
    host.Back(query != null) { onQuery(if (query.isNullOrEmpty()) null else "") }
    host.Back(picked.active) { picked.clear() }

    // ON A COMPUTER THE SHELF ANSWERS THE KEYS (Keys.kt), from whatever on the page has them
    Box(Modifier.fillMaxSize().listKeys(view.grid, free = naming == null && collecting == null && removing == null && removingCollection == null && !checking && !asking, typing = query == null,
        toStart = { view.grid.scrollToItem(0) }, toEnd = { view.grid.scrollToItem((view.grid.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)) },
        onFind = { if (query == null) onQuery("") }, onType = { onQuery(it) })) {
    Column(Modifier.fillMaxSize().background(colors.background)) {
        // several books picked: what can be said of them at once
        if (picked.active) com.eumeter.look.EuSelectionBar(picked.size, onClose = { picked.clear() }) {
            TextButton(onClick = { mark(picked.keys, true); picked.clear() }) { EuLabel("Mark as read") }
            var more by remember { mutableStateOf(false) }
            host.Back(more) { more = false }
            Box {
                EuIconAction(EuIcons.More, "More", onClick = { more = true })
                DropdownMenu(more, { more = false }) {
                    EuMenuItem(text = { EuLabel("Mark as unread") }, onClick = { more = false; mark(picked.keys, false); picked.clear() })
                    EuMenuItem(text = { EuLabel("Add to collection") }, onClick = { more = false; collecting = picked.keys.toSet() })
                    // the books SHOWN (what a search or a filter left), never the whole library behind them
                    EuMenuItem(text = { EuLabel("Select all shown") }, onClick = { more = false; picked.selectAll(shownIds[0]) })
                }
            }
        } else EuTopBar("eubooks", onBack = null) {
            if (kindle != null) {
                val toSee = kindle.toSee
                // ALWAYS in the bar, in words, before the first import and after it (it used to leave for the gear once the
                // Kindle page had been seen, and looked removed); it stays in the gear too.
                // an offer is no news: it stands in the bar's own quiet tone; only a book that waits for the person's word is amber
                if (toSee > 0) TextButton(onClick = onKindle) { EuLabel("Kindle · $toSee to confirm") }
                else if (shelf?.books?.isEmpty() == false) TextButton(onClick = onKindle,
                    colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = colors.onSurfaceVariant)) { EuLabel("Bring your Kindle") }
            }
            val tip: com.eumeter.look.EuTooltip? = if (host.pointer) com.eumeter.look.EuMouseTooltip else null
            EuIconAction(EuIcons.Add, "Add books", onClick = { add() }, tooltip = tip)
            EuIconAction(EuIcons.Search, "Search your books", onClick = { onQuery(if (query == null) "" else null) }, tooltip = tip)
            EuGearMenu(onOpenSettings = onSettings) {
                Choice("Order", ShelfOrder.entries.map { it.label }, store.order.ordinal) { store.chooseOrder(ShelfOrder.entries[it]) }
                Choice("Show as", listOf("Covers", "A list"), if (store.shelfList) 1 else 0) { store.chooseShelfList(it == 1) }
                if (!store.shelfList) Choice("Cover size", listOf("Small", "Medium", "Large"), store.coverSize) { store.chooseCoverSize(it) }
                Action("All highlights and notes") { onMarks() }
                Theme()
                Action("Add a folder of books") { addFolder() }
                if (kindle != null) Action("Bring your Kindle") { onKindle() }
            }
        }
        // SEARCHING LEAVES THE SHELF WHERE IT WAS. The grid holds on to the book it shows first, so after a search the
        // shelf stood wherever the found book lives. Closing the search goes back to the very place the shelf was left at.
        // (Not done: moving the grid at every letter typed. That lost the letters after the second and left holes in the grid.)
        val before = remember { intArrayOf(-1, 0) }
        LaunchedEffect(query == null) {
            if (query != null) { before[0] = view.grid.firstVisibleItemIndex; before[1] = view.grid.firstVisibleItemScrollOffset }
            else if (before[0] >= 0) { repeat(2) { androidx.compose.runtime.withFrameNanos { } }; runCatching { view.grid.scrollToItem(before[0], before[1]) }; before[0] = -1 }
        }
        // THE FIRST PRESS OF SEARCH IS AS QUICK AS THE NEXT (the second walk: 261 to 345 ms, a quarter of a second in
        // which nothing answered): what a field needs the first time one is made in a window is made once, out of
        // sight, a moment after the shelf is up and nobody is waiting; no words, no keys, and it is gone the next frame
        var warming by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { if (!view.fieldWarmed) { kotlinx.coroutines.delay(700); warming = true; repeat(2) { androidx.compose.runtime.withFrameNanos { } }; warming = false; view.fieldWarmed = true } }
        LaunchedEffect(Unit) { androidx.compose.runtime.withFrameNanos { }; withContext(Dispatchers.Default) { makeReaderReady() } }
        if (warming && query == null) Box(Modifier.requiredSize(0.dp).alpha(0f).clearAndSetSemantics { }.focusProperties { canFocus = false }) {
            EuSearchField(fieldOf(""), { }, Modifier.requiredWidth(300.dp), placeholder = "", onClear = { }, closes = true)
        }
        if (query != null) {
            // what stands in the field, with its caret: a search begun by typing on the shelf goes on after its first
            // letter, and what was typed before the field had the keys goes in at the caret (Keys.kt)
            var field by remember { mutableStateOf(fieldOf(query)) }
            if (field.text != query) field = fieldOf(query)
            val begun = remember { query.length <= 1 }
            EuSearchField(field, { field = it; if (it.text != query) onQuery(it.text) }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).typedAtOnce(wanted = begun) { e -> field = field.typed(e); onQuery(field.text) },
                placeholder = "A title, an author, words you highlighted", onClear = { onQuery(null) }, closes = true)
        }
        if (view.adding > 0) Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp))
            Text(if ((kindle?.waitingTurn ?: 0) > 0) "Your books go in as soon as the highlights from Kindle being placed now are done." else "Adding your books. You can go on meanwhile.", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        if (view.said.isNotEmpty()) {
            Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), shape = MaterialTheme.shapes.medium, tonalElevation = 2.dp) {
                Column {
                    // as many lines as came, in a box of its own height: Close is always in reach
                    SelectionContainer(Modifier.heightIn(max = 200.dp).verticalScroll(rememberScrollState())) { Text(view.said.joinToString("\n"), Modifier.padding(12.dp), color = colors.onSurface) }
                    // books one has already read come in as read, if one says so: once, here, and later from any book's menu
                    Row(Modifier.align(Alignment.End).padding(end = 8.dp, bottom = 4.dp)) {
                        if (view.fresh.isNotEmpty()) TextButton(onClick = { store.markRead(view.fresh, true); view.fresh = emptySet(); view.said = emptyList() }) { EuLabel(if (view.fresh.size == 1) "I have read it" else "I have read these") }
                        TextButton(onClick = { view.fresh = emptySet(); view.said = emptyList() }) { EuLabel("Close") }
                    }
                }
            }
        }
        // a note that was being typed when eubooks was closed, or ended by the phone: there again, on the shelf too
        val halfTyped = remember(store.draftsVersion, shelf) { store.drafts().mapNotNull { d -> if (d.text.isBlank()) null else shelf?.books?.firstOrNull { it.id == store.nowOf(d.book) }?.let { it to d } } }
        for ((b, d) in halfTyped) Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), shape = MaterialTheme.shapes.medium, tonalElevation = 2.dp) {
            Row(Modifier.padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                    Text("A note you were typing in “${b.title}” is kept", color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(d.text.replace('\n', ' '), color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = { onOpen(b) }) { EuLabel("Go on") }
            }
        }
        // (No card about eusync here, ever: carrying books between devices is one quiet switch in Settings › Your devices.)
        // what came through the Kindle door (a drop, a look in its folders): a tap shows the rest
        // the newest sentence, how many more there are IN WORDS (it ended "(+10)", which said nothing), and a way to close it
        val kindleSaid = kindle?.said.orEmpty()
        if (kindle != null && kindleSaid.isNotEmpty()) {
            Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clickable(onClick = onKindle), shape = MaterialTheme.shapes.medium, tonalElevation = 2.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(start = 12.dp, top = 10.dp, bottom = 10.dp)) {
                        Text(kindleSaid.first(), color = colors.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        Text(KindleSaid.more(kindleSaid.size - 1), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                    EuIconAction(EuIcons.Close, KindleSaid.CLOSE, onClick = { kindle.dismiss() }, tooltip = if (host.pointer) com.eumeter.look.EuMouseTooltip else null)
                }
            }
        }
        val sh = shelf
        val words = query?.let { Fold.key(it) }.orEmpty().split(' ').filter { it.isNotEmpty() }
        // how each book stands (core Reading): read from what was said of it, so it follows a word said here at once
        val stands = remember(sh, store.stateVersion) { sh?.books.orEmpty().associate { it.id to store.stand(it.id, sh?.read?.get(it.id)) } }
        // (the books opened and not finished, by when each was last opened)
        val readPlaces = sh?.read.orEmpty().filterKeys { stands[it] == Stand.READING }
        // (what a book is found by is made once for a shelf, not at every letter typed: at 423 books that was each letter's wait)
        val foundBy = remember(sh) { sh?.books.orEmpty().associate { b -> b.id to Fold.key(b.title + " " + b.authors.joinToString(" ") + " " + b.series) } }
        // (the order too: by title it folds every name at every comparison)
        val ordered = remember(sh, readPlaces, store.order) { sh?.let { store.inOrder(it.books, readPlaces) } }
        val books = sh?.let { ordered.orEmpty().filter { b -> val t = foundBy[b.id].orEmpty(); words.all { it in t } }
            // (words typed look through every book: Read, a collection or a series chosen before are not shown while
            // one searches, so they must not narrow what is found)
            .filter { b -> words.isNotEmpty() || view.filter.stand == null || stands[b.id] == view.filter.stand }
            .filter { b -> words.isNotEmpty() || view.collection.isEmpty() || store.inCollection(b.id, view.collection) }
            .filter { b -> words.isNotEmpty() || view.series.isEmpty() || b.series == view.series }
            // a series is read in its own order
            .let { l -> if (view.series.isNotEmpty() && words.isEmpty()) l.sortedBy { it.seriesIndex.toFloatOrNull() ?: Float.MAX_VALUE } else l } }
        shownIds[0] = books.orEmpty().map { it.id }
        // THE SHELF'S HEAD GOES WITH THE BOOKS (the second walk: on a phone it never scrolled away and grew with every
        // collection, to more than a third of the screen at seven): it is the first thing IN the grid, so the first
        // push on the shelf gives its room to the books, and the shelf's top has it again.
        val head: (@Composable () -> Unit)? = if (sh == null || sh.books.isEmpty() || words.isNotEmpty()) null else ({ Column {
            // (books that are not carried any more are said where the person looks, not on an empty shelf and in Settings alone)
            if (store.away) LibraryAway(store, Modifier.widthIn(max = 560.dp).padding(bottom = 12.dp))
            // how the books stand: one line that fits a phone's width, clear of the bar's line above it
            ChipLine { for (f in ShelfFilter.entries) androidx.compose.material3.FilterChip(view.filter == f, onClick = { view.filter = f }, label = { EuLabel(f.label) }) }
            // under it, on lines that wrap and never run off the side (on a phone "All highlights" was cut and "Check
            // details" out of sight): every highlight, names to check, a series being shown, the person's collections
            androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.AssistChip(onClick = onMarks, label = { EuLabel("All highlights") }, leadingIcon = { androidx.compose.material3.Icon(BookGlyphs.Quote, null, Modifier.size(16.dp)) })
                // names that look wrong, to put right in a row: only when there are some
                // a book whose file was changed so much that eubooks is not sure: asked, never guessed
                if (store.asks.isNotEmpty()) androidx.compose.material3.AssistChip(onClick = { asking = true }, label = { EuLabel(if (store.asks.size == 1) "The same book?" else "The same book? · ${store.asks.size}") })
                val doubtful = sh.books.count { doubtfulName(it) != null }
                if (doubtful > 0) androidx.compose.material3.AssistChip(onClick = { checking = true }, label = { EuLabel("Check details · $doubtful") })
                if (view.series.isNotEmpty()) androidx.compose.material3.FilterChip(true, onClick = { view.series = "" }, label = { EuLabel("Series: ${view.series}") },
                    trailingIcon = { androidx.compose.material3.Icon(EuIcons.Close, "Show every book", Modifier.size(16.dp)) })
                // THE PERSON'S COLLECTIONS, in the order they made them: a press shows that one's books, another every book again
                for ((id, name) in collections) androidx.compose.material3.FilterChip(view.collection == id, onClick = { view.collection = if (view.collection == id) "" else id }, label = { EuLabel(name) })
                androidx.compose.material3.AssistChip(onClick = { naming = Naming(null, emptySet()) }, label = { EuLabel("New collection") }, leadingIcon = { androidx.compose.material3.Icon(EuIcons.Add, null, Modifier.size(16.dp)) })
            }
        } })
        // the person's own highlights and notes, with the words in them
        // (one from Kindle that has no place in the book yet is found by its own words as any other; how many there are
        // is kept beside the ones shown, so a list that is cut says so)
        // (one of a book whose file is not here is found too, and says so)
        val found by produceState(emptyList<Pair<Annotation, Shelved>>() to 0, query, sh, store.notesVersion) {
            val here = sh?.books.orEmpty().associateBy { it.id }; val away = sh?.missing.orEmpty().flatMap { m -> store.idsOf(m.id).map { it to m } }.toMap()
            value = if (words.isEmpty()) emptyList<Pair<Annotation, Shelved>>() to 0 else {
                kotlinx.coroutines.delay(150)
                withContext(Dispatchers.Default) {
                    runCatching { store.allNotes() }.getOrDefault(emptyList())
                        .filter { a -> Fold.key(a.quote + " " + a.anchor?.exact.orEmpty() + " " + a.note).let { t -> words.all { it in t } } }
                        .mapNotNull { a -> (here[store.nowOf(a.book)] ?: away[a.book])?.let { a to it } }
                        .sortedByDescending { it.first.updatedAt }.let { it.take(MARKS_SHOWN) to it.size }
                }
            }
        }
        val marks = found.first
        when {
            books == null || sh == null -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            sh.books.isEmpty() -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                if (store.away) { LibraryAway(store, Modifier.widthIn(max = 560.dp)); Spacer(Modifier.height(24.dp)) }
                Text("Your books will be here.", color = colors.onBackground, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                Spacer(Modifier.height(8.dp))
                Text("Books you own, of every kind: ${com.eumeter.eubooks.core.BookFiles.WORDS}." + if (host.pointer) " Add them, or drop them on this window." else "", color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                FilledTonalButton(onClick = { add() }) { Text("Add books") }
                FilledTonalButton(onClick = { addFolder() }) { Text("Add a folder of books") }
                TextButton(onClick = onKindle) { Text("Bring your Kindle") }
                if (host.pointer) TextButton(onClick = { host.libraryDir.mkdirs(); host.showFolder(host.libraryDir) }) { Text("Open the library's folder") }
            }
            // EVERYTHING THE GRID IS BUILT FROM IS READ HERE, while the shelf is composed, and handed to the grid as plain
            // values: the grid's own block is run while it measures, where a value written at that moment (the highlights
            // found, from the thread that read them) is either missed for good or met as two lengths in one frame
            else -> { val marksNow = marks; val marksAll = found.second; val filterNow = view.filter; val collectionNow = view.collection; val seriesNow = view.series
            // (a bar at its edge shows where the shelf stands, on a computer: eu-look EuScrollbar)
            // THE BOOKS LAST OPENED are at the shelf's foot (Backlog.kt); while books are picked or looked for, the foot is the
            // keyboard's and the picked books' bar's.
            val backlog = remember(sh) { Backlog.of(sh.books, sh.read) }
            val backlogShown = backlog.isNotEmpty() && query == null && !picked.active
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) { val low = maxHeight < 420.dp
            Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyVerticalGrid(if (store.shelfList) GridCells.Fixed(1) else GridCells.Adaptive((if (host.pointer) intArrayOf(104, 132, 190) else intArrayOf(76, 100, 150))[store.coverSize].dp),   // by default three covers across a phone, as book shelves there are
                 Modifier.fillMaxSize(), state = view.grid, contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(if (store.shelfList) 4.dp else 20.dp)) {
                if (head != null) item(key = "head", span = { GridItemSpan(maxLineSpan) }) { head() }
                // how many there are, said once and quietly: a long shelf is easier to trust when it is counted
                val narrowed = filterNow != ShelfFilter.ALL || collectionNow.isNotEmpty() || seriesNow.isNotEmpty()
                if (words.isEmpty() && (sh.books.size > 12 || collectionNow.isNotEmpty())) item(key = "count", span = { GridItemSpan(maxLineSpan) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (!narrowed) "${sh.books.size} books" else "${books.size} of ${sh.books.size} books", Modifier.weight(1f), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                        // the collection being shown, to name anew or take away (its books stay)
                        collections.firstOrNull { it.first == collectionNow }?.let { (id, name) ->
                            TextButton(onClick = { naming = Naming(id, emptySet(), name) }) { EuLabel("Rename") }
                            TextButton(onClick = { removingCollection = id }) { EuLabel("Remove collection") }
                        }
                    }
                }
                // (the way back into the books last opened is at the shelf's foot: Backlog.kt)
                if (books.isEmpty() && words.isEmpty()) item(key = "nothing", span = { GridItemSpan(maxLineSpan) }) {
                    Text(when (filterNow) { ShelfFilter.UNREAD -> "No unread books."; ShelfFilter.READING -> "No book is being read."; ShelfFilter.READ -> "No book is marked as read. Hold a book (or right-click it) and choose Mark as read."
                        else -> if (collectionNow.isNotEmpty()) (if (host.pointer) "No book is in this collection yet. Click its name above to see every book again, then right-click a book (or hold it) and choose Collections."
                            else "No book is in this collection yet. Tap its name above to see every book again, then hold a book and choose Collections.") else "" }, color = colors.onSurfaceVariant)
                }
                items(books, key = { it.file.path }) { b ->
                    val stand = stands[b.id] ?: Stand.UNREAD
                    BookTile(b, sh.read[b.id]?.percent, stand, list = store.shelfList, picked = b.id in picked, picking = picked.active, onPick = { picked.toggle(b.id); lastPick = b.id },
                        // Shift and a click: every book from the one picked last to this one, as they stand on the shelf now
                        onPickRange = {
                            val ids = shownIds[0]; val a = ids.indexOf(lastPick); val z = ids.indexOf(b.id)
                            if (a >= 0 && z >= 0) for (i in minOf(a, z)..maxOf(a, z)) { if (ids[i] !in picked) picked.toggle(ids[i]) } else picked.toggle(b.id)
                            lastPick = b.id
                        }, onCollect = { collecting = setOf(b.id) },
                        onRead = { mark(listOf(b.id), it) },
                        onOpen = { if (b.trouble != null && b.kind != com.eumeter.eubooks.core.BookKind.PDF) tell("${b.title}: ${b.trouble}") else onOpen(b) }, onNotes = { onNotes(b) }, onStart = { onOpenAt(b, 0, 0) }, onRemove = { removing = b }, onAbout = { onAbout(b) })
                }
                if (words.isNotEmpty()) {
                    if (marksNow.isNotEmpty()) item(key = "marks", span = { GridItemSpan(maxLineSpan) }) {
                        Text(if (marksAll > marksNow.size) "In your highlights: the newest ${marksNow.size} of $marksAll. Another word narrows them; All highlights has every one." else "In your highlights", color = colors.onSurfaceVariant, style = MaterialTheme.typography.titleSmall)
                    }
                    items(marksNow, key = { it.first.uid }, span = { GridItemSpan(maxLineSpan) }) { (a, b) ->
                        // one with a place opens the book there; one without opens the book's list, where its place can be found
                        Row(Modifier.fillMaxWidth().clickable { if (b.missing) tell(notHere(b)) else if (a.anchor != null && a.placement != com.eumeter.eubooks.core.Placement.UNPLACED) onMark(b, a) else onNotes(b) }) {
                            Box(Modifier.padding(top = 6.dp).size(10.dp).background(androidx.compose.ui.graphics.Color(Mark.of(a.colour).argb), androidx.compose.foundation.shape.CircleShape))
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(a.words, color = colors.onSurface, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                UnderMark(a)
                                Text(if (b.missing) b.title + " · its file is not here" else if (a.placement == com.eumeter.eubooks.core.Placement.UNPLACED) b.title + " · not placed in the book yet" else b.title, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    if (books.isEmpty() && marksNow.isEmpty()) item(key = "none", span = { GridItemSpan(maxLineSpan) }) {
                        Text("Nothing here has those words. To look through a book's text, open it and use its search.", color = colors.onSurfaceVariant)
                    }
                }
            }
            host.Scrollbar(view.grid, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
            if (backlogShown) {
                BacklogRow(backlog, low, onOpen = onOpen, modifier = Modifier.onSizeChanged { foot = it.height })
                androidx.compose.runtime.DisposableEffect(Unit) { onDispose { foot = 0 } }
            }
            } }
            }
        }
    }
    // WHAT GOES ON BEHIND THE SHELF, at its foot: over the shelf's head its line came and went with every book made ready, all
    // that stood below it moved by that much, and a press in that moment was lost (or met what had moved under the finger)
    val coming = store.between?.coming.orEmpty().size
    val footDp = with(androidx.compose.ui.platform.LocalDensity.current) { foot.toDp() }
    if (store.preparing > 0 || coming > 0) Surface(Modifier.align(Alignment.BottomStart).padding(bottom = footDp).padding(10.dp), shape = MaterialTheme.shapes.small, color = colors.surfaceVariant, tonalElevation = 2.dp) { Text(listOfNotNull(
        store.preparing.takeIf { it > 0 }?.let { if (it == 1) "Making 1 book ready" else "Making $it books ready" },
        coming.takeIf { it > 0 }?.let { if (it == 1) "1 book on its way here" else "$it books on their way here" }).joinToString(" · "),
        Modifier.padding(horizontal = 10.dp, vertical = 4.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
    // marking many books at once can be taken back
    marked?.let { (words, was) -> com.eumeter.look.EuChip(words, onDismiss = { marked = null }, action = "Undo", onAction = { store.putRead(was); marked = null }, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = footDp + 14.dp)) }
    }

    naming?.let { n ->
        var box by remember(n) { mutableStateOf(fieldOf(n.was)) }
        val name = box.text
        fun keep() {
            if (n.id != null) store.renameCollection(n.id, name)
            else store.makeCollection(name)?.let { id -> store.collect(n.books, id, true); if (n.books.isNotEmpty()) picked.clear() }   // (an empty new one is not shown at once: the books to put into it are on the shelf as it stands)
            naming = null
        }
        host.Back(true) { naming = null }
        com.eumeter.look.EuFieldBox({ naming = null }, if (n.id != null) "Rename the collection" else "New collection",
            content = {
                androidx.compose.material3.OutlinedTextField(box, { box = it }, Modifier.fillMaxWidth().typedAtOnce { box = box.typed(it) }, singleLine = true, label = { Text("Its name") },
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { if (name.isNotBlank()) keep() }),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done))
                if (n.id == null) Text(if (n.books.isEmpty()) "A book can be in several collections. To put books in: hold a book (or right-click it) and choose Collections." else if (n.books.size == 1) "The book goes into it." else "The ${n.books.size} books go into it.",
                    Modifier.padding(top = 8.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            },
            confirmButton = { FilledTonalButton(onClick = { keep() }, enabled = name.isNotBlank()) { EuLabel("Keep") } },
            dismissButton = { TextButton(onClick = { naming = null }) { EuLabel("Cancel") } })
    }
    collecting?.let { ids ->
        host.Back(true) { collecting = null }
        androidx.compose.material3.AlertDialog(onDismissRequest = { collecting = null }, title = { Text(if (ids.size == 1) "Collections" else "Collections for ${ids.size} books") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                if (collections.isEmpty()) Text("There is no collection yet.", color = colors.onSurfaceVariant)
                for ((id, name) in collections) {
                    val all = remember(store.stateVersion, ids) { ids.all { store.inCollection(it, id) } }
                    Row(Modifier.fillMaxWidth().clickable { store.collect(ids, id, !all) }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Checkbox(all, { store.collect(ids, id, !all) }); Text(name, color = colors.onSurface)
                    }
                }
                TextButton(onClick = { collecting = null; naming = Naming(null, ids) }) { EuLabel("New collection") }
            } },
            confirmButton = { FilledTonalButton(onClick = { collecting = null; picked.clear() }) { EuLabel("Done") } })
    }
    removingCollection?.let { id ->
        EuConfirm(title = "Remove the collection “${collections.firstOrNull { it.first == id }?.second.orEmpty()}”?", confirm = "Remove", destructive = true,
            text = "Only the collection goes. Its books stay on the shelf.",
            onConfirm = { store.removeCollection(id); removingCollection = null; view.collection = "" }, onDismiss = { removingCollection = null })
    }

    if (asking) store.asks.firstOrNull()?.let { (old, new) ->
        host.Back(true) { asking = false }
        val n = remember(old.id) { store.notes(old.id).size }
        androidx.compose.material3.AlertDialog(onDismissRequest = { asking = false }, title = { Text("Is this the same book?") },
            text = { SelectionContainer { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("“${old.title}”" + (if (n > 0) " has " + (if (n == 1) "1 highlight or note" else "$n highlights and notes") + ", and" else " was read here, and") + " its file is no longer in your library.", color = colors.onSurface)
                Text("“${new.title}” (${new.file.name}) is much like it.", color = colors.onSurface)
                Text("If it is the same book, its highlights, notes and your place are found in this file by their words. If not, they stay listed under All highlights.", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            } } },
            confirmButton = { FilledTonalButton(onClick = { store.answerSame(old, new, true); if (store.asks.isEmpty()) asking = false }) { EuLabel("The same book") } },
            dismissButton = { Row { TextButton(onClick = { asking = false }) { EuLabel("Not now") }; TextButton(onClick = { store.answerSame(old, new, false); if (store.asks.isEmpty()) asking = false }) { EuLabel("Another book") } } })
    } ?: run { asking = false }
    if (checking) shelf?.let { sh -> CheckDetails(sh.books, store, onOpen = { checking = false; onAbout(it) }, onClose = { checking = false }) }
    removing?.let { b ->
        EuConfirm(title = "Remove “${b.title}”?", confirm = "Remove", destructive = true,
            text = (if (host.pointer) "Its file goes to the wastebasket. " else "eubooks' copy of the book is deleted from this phone. ") +
                (if (store.carrying) "It goes from your other devices too. " else "") +
                (if (store.older(b.id).isNotEmpty()) "The older file of it in your library goes with it. " else "") +
                "Your highlights, notes and place are kept: add the same file again and they are back.",
            onConfirm = {
                removing = null
                scope.launch { if (!withContext(Dispatchers.IO) { store.remove(b) }) tell("${b.title} couldn't be removed.") else version++ }
            }, onDismiss = { removing = null })
    }
}

/**
 * A book on the shelf. A click opens it; a hold (the mouse's right button) is its menu; while books are being picked a
 * click picks. Under its name, quietly: "Read", or how far it is once it is BEING READ. A book only opened says nothing:
 * never "0%" (Jim, 2026-12-23).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookTile(b: Shelved, percent: Int?, stand: Stand, list: Boolean, picked: Boolean, picking: Boolean, onPick: () -> Unit, onPickRange: () -> Unit, onCollect: () -> Unit, onRead: (Boolean) -> Unit,
                     onOpen: () -> Unit, onNotes: () -> Unit, onStart: () -> Unit, onRemove: () -> Unit, onAbout: () -> Unit) {
    val host = LocalHost.current
    val colors = MaterialTheme.colorScheme
    val cover by produceState<ImageBitmap?>(null, Covers.key(b), b.read) { value = coverOf(b, host) }
    var menu by remember { mutableStateOf(false) }
    val picks by androidx.compose.runtime.rememberUpdatedState(picking)
    // Shift and Ctrl as they stand at the click: Shift picks the run of books up to this one, Ctrl picks this one
    val keys = remember { booleanArrayOf(false, false) }
    val hands = Modifier.combinedClickable(onClick = { if (keys[0] && picking) onPickRange() else if (picking || keys[1]) onPick() else onOpen() }, onLongClick = { if (picking) onPick() else menu = true }).pointerInput(Unit) {
        // the mouse's right button, beside the hold
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                keys[0] = e.keyboardModifiers.isShiftPressed; keys[1] = e.keyboardModifiers.isCtrlPressed
                if (e.type == PointerEventType.Press && e.buttons.isSecondaryPressed && !picks) { e.changes.forEach { it.consume() }; menu = true }
            }
        }
    }
    val itsMenu: @Composable () -> Unit = {
        DropdownMenu(menu, { menu = false }) {
            EuMenuItem(text = { EuLabel("Open") }, onClick = { menu = false; onOpen() })
            EuMenuItem(text = { EuLabel("Highlights and notes") }, onClick = { menu = false; onNotes() })
            EuMenuItem(text = { EuLabel("About this book") }, onClick = { menu = false; onAbout() })
            if (stand != Stand.READ) EuMenuItem(text = { EuLabel("Mark as read") }, onClick = { menu = false; onRead(true) })
            else EuMenuItem(text = { EuLabel("Mark as unread") }, onClick = { menu = false; onRead(false) })
            if ((percent ?: 0) > 0) EuMenuItem(text = { EuLabel("Open at the beginning") }, onClick = { menu = false; onStart() })
            EuMenuItem(text = { EuLabel("Collections") }, onClick = { menu = false; onCollect() })
            EuMenuItem(text = { EuLabel("Select") }, onClick = { menu = false; onPick() })
            EuMenuItem(text = { EuLabel("Remove…", color = colors.error) }, onClick = { menu = false; onRemove() })
        }
    }
    // quiet, and only what is so: read, or how far a book being read is
    val stands = when (stand) { Stand.READ -> "Read"; Stand.READING -> (percent ?: 0).takeIf { it > 0 }?.let { "$it%" } ?: "Reading"; Stand.UNREAD -> null }
    if (list) {
        // A LINE OF THE LIST: a small cover, the name, who wrote it, how it stands
        Row(hands.fillMaxWidth().background(if (picked) colors.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent, MaterialTheme.shapes.small).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (picking) androidx.compose.material3.Checkbox(picked, { onPick() })
            Box(Modifier.width(36.dp).aspectRatio(2f / 3f).clip(MaterialTheme.shapes.extraSmall).background(colors.surfaceVariant)) {
                cover?.let { Image(it, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                if (stand == Stand.READ && b.trouble == null) ReadTick(Modifier.align(Alignment.TopEnd).padding(2.dp), 14.dp)
                itsMenu()
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(b.title, color = colors.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                Text(if (b.waits) "Not ready yet" else if (b.trouble != null) "Can't be opened" else listOfNotNull(b.authors.joinToString(", ").ifEmpty { null }, seriesWords(b)).joinToString(" · "), color = if (b.trouble != null) colors.error else colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
            }
            stands?.let { Spacer(Modifier.width(12.dp)); Text(it, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall) }
        }
        return
    }
    Column(hands) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(MaterialTheme.shapes.small).background(colors.surfaceVariant), Alignment.Center) {
            val c = cover
            if (c != null) Image(c, contentDescription = b.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else PlainCover(b)
            if (b.trouble != null) Text(if (b.waits) "Not ready yet" else "Can't be opened", Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(colors.errorContainer).padding(4.dp), color = colors.onErrorContainer, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall)
            if (picking) androidx.compose.material3.Checkbox(picked, { onPick() }, Modifier.align(Alignment.TopStart).background(colors.surface.copy(alpha = 0.7f), MaterialTheme.shapes.small))
            // A READ BOOK WEARS IT ON ITS COVER (Jim, 2026-12-27: "visually shown somehow as such"): a quiet tick at its
            // corner, in the shelf's own grey, never the accent. The word "Read" under the cover says it to a screen reader.
            if (stand == Stand.READ && b.trouble == null) ReadTick(Modifier.align(Alignment.TopEnd).padding(4.dp), 22.dp)
            itsMenu()
        }
        Spacer(Modifier.height(6.dp))
        // a book with no cover of its own wears its name on the plain one: said once, not again underneath
        if (b.cover != null || b.ownCover != null) {
            Text(b.title, color = colors.onBackground, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            if (b.authors.isNotEmpty()) Text(b.authors.joinToString(", "), color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
        }
        seriesWords(b)?.let { Text(it, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall) }
        stands?.takeIf { it != "Reading" }?.let { Text(it, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall) }
    }
}

/** What the tick on a read book's cover is known by to a test. */
internal const val READ_MARK = "read-mark"

/** The quiet mark of a book that is read: a tick on a small round of the page's own tone. It says nothing itself: "Read" stands in words beside it. */
@Composable
internal fun ReadTick(modifier: Modifier, size: androidx.compose.ui.unit.Dp) {
    val colors = MaterialTheme.colorScheme
    Box(modifier.size(size).background(colors.surface.copy(alpha = 0.88f), androidx.compose.foundation.shape.CircleShape).testTag(READ_MARK), Alignment.Center) {
        Icon(EuIcons.Done, null, Modifier.size(size * 0.7f), tint = colors.onSurfaceVariant)
    }
}

/**
 * Why a book's name looks doubtful, by rule (core BookNames); null when nothing does. For the shelf's quiet
 * "Check details": a placeholder, a name taken from the file, capitals put right, no author.
 */
internal fun doubtfulName(b: Shelved): String? = when {
    b.trouble != null || b.read == null || b.from == BookNames.From.PERSON -> null
    b.from == BookNames.From.FILE -> if (b.said.isBlank()) "Named after its file: the book gives no title." else "Named after its file: the book's own title is only “${b.said.trim()}”."
    b.from == BookNames.From.CONTENTS || b.from == BookNames.From.TITLE_PAGE -> "The file's own title is “${b.said}”: this one is " + b.from.words + "."
    BookNames.placeholder(b.title) -> "“${b.title}” is a leftover word, not a title, and the book offers no better."
    BookNames.fileLike(b.title) -> "This reads like a file's name, not a title."
    // (capitals put right are not asked about: "NOTES ON THE SIGNAL" shown as "Notes on the Signal" is the same title)
    b.authors.isEmpty() -> "No author named."
    else -> null
}

/** How many highlights a search of the shelf shows at most; more are said to be there. */
internal const val MARKS_SHOWN = 200

/** A book's series and its place in it, as the shelf says it under the book; null where the book names none. */
internal fun seriesWords(b: Shelved): String? = b.series.takeIf { it.isNotEmpty() }?.let { if (b.seriesIndex.isNotEmpty()) "$it · ${b.seriesIndex}" else it }

/** The books whose names look doubtful, one under the other, each to be put right where it stands; what is right is left alone. */
@Composable
private fun CheckDetails(books: List<Shelved>, store: Store, onOpen: (Shelved) -> Unit, onClose: () -> Unit) {
    val host = LocalHost.current
    val colors = MaterialTheme.colorScheme
    host.Back(true, onClose)
    // the list as it was when opened: a book put right stays in its place, said to be done
    // (and one that is read while this page is open joins at its end: opened a moment early it showed one book of four, for good)
    val list = remember { ArrayList<Shelved>() }
    remember(books) { for (b in books) if (doubtfulName(b) != null && list.none { it.id == b.id }) list += b }
    var editing by remember { mutableStateOf<Shelved?>(null) }
    // the books that "All are right" just settled, until it is taken back or the page is left
    var settled by remember { mutableStateOf<List<String>>(emptyList()) }
    Surface(Modifier.fillMaxSize(), color = colors.background) {
        Column {
            EuTopBar("Check details", onBack = onClose, sub = "Names eubooks is not sure of. What you write stays yours.")
            androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize()) {
                // every one at once, when they are all as they should be
                if (list.size > 1) item(key = "all") {
                    val left = list.count { l -> (books.firstOrNull { it.id == l.id } ?: l).from != BookNames.From.PERSON }
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (left == 0) "All ${list.size} settled." else "$left of ${list.size} to look at.", Modifier.weight(1f), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                        if (left > 0) TextButton(onClick = {
                            val these = list.map { l -> books.firstOrNull { it.id == l.id } ?: l }.filter { it.from != BookNames.From.PERSON }
                            store.sayAll(these.map { Triple(it.id, com.eumeter.eubooks.core.BookState.TITLE, it.title) }); settled = these.map { it.id }
                        }) { EuLabel("All are right") }
                        // said for many at one press: taken back at one press (each is the book's own again, to look at)
                        else if (settled.isNotEmpty()) TextButton(onClick = { store.sayAll(settled.map { Triple(it, com.eumeter.eubooks.core.BookState.TITLE, "") }); settled = emptyList() }) { EuLabel("Undo") }
                    }
                }
                items(list.size, key = { list[it].id }) { i ->
                    val b = remember(store.stateVersion, books) { books.firstOrNull { it.id == list[i].id } ?: list[i] }
                    val cover by produceState<ImageBitmap?>(null, Covers.key(b)) { value = coverOf(b, host) }
                    // the row opens the book's own page (its cover, its file, Open); Edit and It is right settle it here
                    Row(Modifier.fillMaxWidth().clickable { onOpen(b) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.width(36.dp).aspectRatio(2f / 3f).clip(MaterialTheme.shapes.extraSmall).background(colors.surfaceVariant)) {
                            cover?.let { Image(it, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(b.title, color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (b.authors.isNotEmpty()) Text(b.authors.joinToString(", "), color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                            Text(if (b.from == BookNames.From.PERSON) "Settled by you." else doubtfulName(b) ?: "As the book gives it.", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                        }
                        TextButton(onClick = { editing = b }) { EuLabel("Edit") }
                        if (b.from != BookNames.From.PERSON) TextButton(onClick = { store.say(b.id, com.eumeter.eubooks.core.BookState.TITLE, b.title) }) { EuLabel("It is right") }
                    }
                }
            }
        }
    }
    editing?.let { b -> EditDetails(b, onDismiss = { editing = null }, onKeep = { t, a -> store.rename(b, t, a); editing = null }) }
}

/** Several books brought in at once are one line; whatever did not come in keeps its own. */
internal fun gathered(words: List<String>): List<String> {
    val (added, rest) = words.partition { it.startsWith("Added ") }
    // (a folder added a second time: every book in it is there already, and one line says so)
    val (had, other) = rest.partition { it.startsWith("Already in your library (") }
    return (if (added.size < 3) added else listOf("${added.size} books added.")) + (if (had.size < 3) had else listOf("${had.size} were in your library already.")) + other
}

/** A file that could not be added, with why, in the words of a person. */
internal fun notAdded(name: String, e: Throwable): String =
    if (e is java.io.IOException && com.eumeter.eubooks.core.Keeper.why(e) == com.eumeter.eubooks.core.Keeper.FULL) "$name couldn't be added: ${com.eumeter.eubooks.core.Keeper.FULL}." else "$name couldn't be added: ${e.message}"

/** Said when a highlight of a book is pressed whose file is not on this device. */
internal fun notHere(b: Shelved) = "The file of “${b.title}” is not here. Its highlights are kept: add the book and they stand in it again."
