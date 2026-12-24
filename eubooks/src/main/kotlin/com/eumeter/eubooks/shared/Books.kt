package com.eumeter.eubooks

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.ui.input.pointer.isSecondaryPressed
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.eumeter.look.EuSearchField

/** A book to open, and where: null = where this device was. [notes]: on its list of highlights. */
private class Opening(val book: Shelved, val at: Pair<Int, Int>? = null, val notes: Boolean = false)

/** eubooks: the library, and a book open over it. */
@Composable
fun BooksApp(store: Store, kindle: KindleIn = run { val h = LocalHost.current; remember { KindleIn(store, h) } }, startOnKindle: Boolean = false) {
    val host = LocalHost.current
    var open by remember { mutableStateOf<Opening?>(null) }
    var onKindle by remember(startOnKindle) { mutableStateOf(startOnKindle) }
    var onSettings by remember { mutableStateOf(false) }
    var about by remember { mutableStateOf<Shelved?>(null) }
    val view = remember { ShelfView() }
    var onMarks by remember { mutableStateOf(false) }
    val marksView = remember { MarksView() }
    val settings = rememberEuSettingsState()
    // what was typed in the library's search, kept while a book found by it is open
    var query by remember { mutableStateOf<String?>(null) }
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
    // a book came into the library: whatever Kindle highlights were waiting for it go in
    LaunchedEffect(store.libraryVersion) { if (kindle.transfer.dir.isDirectory) runCatching { kindle.refresh() } }
    // waiting highlights are looked for in the books' own words a few books at a time, until every book was looked at
    LaunchedEffect(kindle.more) { while (kindle.more) { kotlinx.coroutines.delay(600); runCatching { kindle.refresh() } } }
    val o = open
    val ab = about
    val page = when { o != null -> "book"; ab != null -> "about"; onMarks -> "marks"; onKindle -> "kindle"; onSettings -> "settings"; else -> "library" }
    com.eumeter.look.EuPageArrive(page, when (page) { "book" -> 5; "about" -> 4; "marks" -> 3; "kindle" -> 2; "settings" -> 1; else -> 0 }) { when {
        o != null -> ReaderScreen(o.book, store, at = o.at, onNotes = o.notes, onClose = { open = null }, onAbout = { about = o.book; open = null })
        ab != null -> BookPage(ab, store, kindle, onClose = { about = null }, onOpen = { open = Opening(it) }, onNotes = { open = Opening(it, notes = true) })
        // every highlight of every book; a book opened from it comes back to it, where one was
        onMarks -> AllMarks(store, marksView, onClose = { onMarks = false }, onOpenAt = { b, c, p -> open = Opening(b, c to p) })
        onKindle -> KindleScreen(store, kindle, onClose = { onKindle = false }, onOpen = { open = Opening(it) })
        onSettings -> BooksSettings(store, settings, onClose = { onSettings = false }, onKindle = { onKindle = true })
        else -> LibraryScreen(store, onOpen = { open = Opening(it) }, onKindle = { onKindle = true }, kindle = kindle,
            query = query, onQuery = { query = it },
            onOpenAt = { b, c, p -> open = Opening(b, c to p) }, onNotes = { open = Opening(it, notes = true) },
            onSettings = { onSettings = true }, onAbout = { about = it }, view = view, onMarks = { onMarks = true })
    } }
}

private class Shelf(val books: List<Shelved>, val read: Map<String, Place>)

/** Which books the shelf shows: all of them, or those unread, being read, read (core Reading). */
enum class ShelfFilter(val label: String, val stand: Stand?) { ALL("All", null), UNREAD("Unread", Stand.UNREAD), READING("Reading", Stand.READING), READ("Read", Stand.READ) }

/** THE SHELF AS IT WAS LEFT: where it was scrolled to and what it was showing, kept while a book is open over it, so leaving a book lands where one was. */
class ShelfView { val grid = LazyGridState(); var filter by mutableStateOf(ShelfFilter.ALL) }

@Composable
fun LibraryScreen(
    store: Store, onOpen: (Shelved) -> Unit, onKindle: () -> Unit = {}, kindle: KindleIn? = null,
    query: String? = null, onQuery: (String?) -> Unit = {},
    onOpenAt: (Shelved, Int, Int) -> Unit = { b, _, _ -> onOpen(b) }, onNotes: (Shelved) -> Unit = onOpen, onSettings: () -> Unit = {},
    onAbout: (Shelved) -> Unit = {}, view: ShelfView = remember { ShelfView() }, onMarks: () -> Unit = {},
) {
    val host = LocalHost.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    var version by remember { mutableIntStateOf(0) }
    var said by remember { mutableStateOf<String?>(null) }
    // books just brought in: offered once, with what was said of them, to be marked as read already
    var fresh by remember { mutableStateOf<Set<String>>(emptySet()) }
    val picked = com.eumeter.look.rememberEuSelection<String>()
    var removing by remember { mutableStateOf<Shelved?>(null) }
    var checking by remember { mutableStateOf(false) }
    val shelf by produceState<Shelf?>(null, version, store.libraryVersion) {
        value = withContext(Dispatchers.IO) { Shelf(runCatching { store.shelf() }.getOrDefault(emptyList()), runCatching { store.myPlaces() }.getOrDefault(emptyMap())) }
    }
    fun add() = host.chooseBooks { chosen ->
        scope.launch {
            val before = withContext(Dispatchers.IO) { runCatching { store.shelf().map { it.id }.toSet() }.getOrDefault(emptySet()) }
            // the same door as a drop: a web page or a text may be Kindle's notes, everything else is a book
            val words = kindle?.receive(chosen)?.also { kindle.dismiss() }
                ?: withContext(Dispatchers.IO) { chosen.filter { (n, _) -> !com.eumeter.eubooks.core.KindleParts.isSide(n) || chosen.none { m -> n in com.eumeter.eubooks.core.KindleParts.sides(m.first, chosen.map { it.first }) } }
                    .map { (name, input) -> runCatching { store.add(name, store.sidesOf(name, chosen.toMap()), input) }.getOrElse { "$name: ${it.message}" } } }
            said = gathered(words).joinToString("\n"); version++
            fresh = withContext(Dispatchers.IO) { runCatching { store.shelf().map { it.id }.toSet() - before }.getOrDefault(emptySet()) }
        }
    }
    // A WHOLE FOLDER at once (2026-12-21, Jim: "couldn't even get my books all in yet"): every book in it and in the
    // folders inside it, each known by what it is; what can't be read is named with why. Kindle's notes stay the Kindle door's.
    fun addFolder() = host.chooseFolder { folder ->
        if (folder == null) return@chooseFolder
        scope.launch {
            said = "Looking in ${folder.label}…"; version++
            val before = withContext(Dispatchers.IO) { runCatching { store.shelf().map { it.id }.toSet() }.getOrDefault(emptySet()) }
            val words = withContext(Dispatchers.IO) { store.addFolder(folder) }
            said = gathered(words).joinToString("\n"); version++
            fresh = withContext(Dispatchers.IO) { runCatching { store.shelf().map { it.id }.toSet() - before }.getOrDefault(emptySet()) }
        }
    }
    host.Back(query != null) { onQuery(null) }
    host.Back(picked.active) { picked.clear() }

    Column(Modifier.fillMaxSize().background(colors.background)) {
        // several books picked: what can be said of them at once
        if (picked.active) com.eumeter.look.EuSelectionBar(picked.size, onClose = { picked.clear() }) {
            TextButton(onClick = { store.markRead(picked.keys, true); picked.clear() }) { EuLabel("Mark as read") }
            var more by remember { mutableStateOf(false) }
            Box {
                EuIconAction(EuIcons.More, "More", onClick = { more = true })
                DropdownMenu(more, { more = false }) {
                    EuMenuItem(text = { EuLabel("Mark as unread") }, onClick = { more = false; store.markRead(picked.keys, false); picked.clear() })
                    EuMenuItem(text = { EuLabel("Not reading these") }, onClick = { more = false; picked.keys.forEach { store.notReading(it) }; picked.clear() })
                    EuMenuItem(text = { EuLabel("Select all") }, onClick = { more = false; shelf?.books?.let { b -> picked.selectAll(b.map { it.id }) } })
                }
            }
        } else EuTopBar("eubooks", onBack = null) {
            if (kindle != null) {
                val toSee = kindle.toSee
                // in words until the Kindle has been brought, then only when something waits for the person; always in the gear
                // an offer is no news: it stands in the bar's own quiet tone; only a book that waits for the person's word is amber
                if (store.kindleWays.isEmpty() && shelf?.books?.isEmpty() == false) TextButton(onClick = onKindle,
                    colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = colors.onSurfaceVariant)) { EuLabel("Bring your Kindle") }
                else if (toSee > 0) TextButton(onClick = onKindle) { EuLabel("Kindle · $toSee to confirm") }
            }
            val tip: com.eumeter.look.EuTooltip? = if (host.pointer) com.eumeter.look.EuMouseTooltip else null
            EuIconAction(EuIcons.Add, "Add books", onClick = { add() }, tooltip = tip)
            EuIconAction(EuIcons.Search, "Search your books", onClick = { onQuery(if (query == null) "" else null) }, tooltip = tip)
            EuGearMenu(onOpenSettings = onSettings) {
                Choice("Order", ShelfOrder.entries.map { it.label }, store.order.ordinal) { store.chooseOrder(ShelfOrder.entries[it]) }
                Choice("Show as", listOf("Covers", "A list"), if (store.shelfList) 1 else 0) { store.chooseShelfList(it == 1) }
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
        if (query != null) {
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { if (query.isEmpty()) runCatching { focus.requestFocus() } }
            EuSearchField(query, { onQuery(it) }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).focusRequester(focus),
                placeholder = "A title, an author, words you highlighted", onClear = { onQuery(null) }, closes = true)
        }
        said?.let { s ->
            Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clickable { said = null; fresh = emptySet() }, shape = MaterialTheme.shapes.medium, tonalElevation = 2.dp) {
                Column {
                    SelectionContainer { Text(s, Modifier.padding(12.dp), color = colors.onSurface) }
                    // books one has already read come in as read, if one says so: once, here, and later from any book's menu
                    if (fresh.isNotEmpty()) Row(Modifier.align(Alignment.End).padding(end = 8.dp, bottom = 4.dp)) {
                        TextButton(onClick = { store.markRead(fresh, true); fresh = emptySet(); said = null }) { EuLabel(if (fresh.size == 1) "I have read it" else "I have read these") }
                        TextButton(onClick = { fresh = emptySet(); said = null }) { EuLabel("Close") }
                    }
                }
            }
        }
        // asked once, where eusync is; the switch stays in Settings
        if (!store.carryAnswered && !store.carrying && shelf?.books?.isNotEmpty() == true && remember { host.eusyncHere() }) {
            Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), shape = MaterialTheme.shapes.medium, tonalElevation = 2.dp) {
                Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
                    Text("Keep your books on all your devices?", color = colors.onSurface)
                    Text("eusync carries them, with your highlights and places. eubooks itself stays off the internet.", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    Row(Modifier.align(Alignment.End)) {
                        TextButton(onClick = { store.chooseCarrying(false) }) { EuLabel("No") }
                        FilledTonalButton(onClick = { store.chooseCarrying(true) }) { EuLabel("Yes") }
                    }
                }
            }
        }
        val coming = store.between?.coming.orEmpty().size
        if (store.preparing > 0 || coming > 0) Text(listOfNotNull(
            store.preparing.takeIf { it > 0 }?.let { if (it == 1) "Making 1 book ready" else "Making $it books ready" },
            coming.takeIf { it > 0 }?.let { if (it == 1) "1 book on its way here" else "$it books on their way here" }).joinToString(" · "),
            Modifier.padding(horizontal = 18.dp, vertical = 4.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        // what came through the Kindle door (a drop, a look in its folders): a tap shows the rest
        if (kindle != null && kindle.said.isNotEmpty()) {
            Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clickable(onClick = onKindle), shape = MaterialTheme.shapes.medium, tonalElevation = 2.dp) {
                Text(kindle.said.first() + if (kindle.said.size > 1) "  (+${kindle.said.size - 1})" else "", Modifier.padding(12.dp), color = colors.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
        val sh = shelf
        val words = query?.let { Fold.key(it) }.orEmpty().split(' ').filter { it.isNotEmpty() }
        // how each book stands (core Reading): read from what was said of it, so it follows a word said here at once
        val stands = remember(sh, store.stateVersion) { sh?.books.orEmpty().associate { it.id to store.stand(it.id, sh?.read?.get(it.id)?.percent) } }
        // the order is by what is really being read: a book only opened to look at does not jump the shelf
        val readPlaces = sh?.read.orEmpty().filterKeys { stands[it] == Stand.READING }
        val books = sh?.let { s -> store.inOrder(s.books, readPlaces).filter { b -> val t = Fold.key(b.title + " " + b.authors.joinToString(" ")); words.all { it in t } }
            .filter { b -> view.filter.stand == null || stands[b.id] == view.filter.stand } }
        if (sh != null && sh.books.isNotEmpty() && words.isEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (f in ShelfFilter.entries) androidx.compose.material3.FilterChip(view.filter == f, onClick = { view.filter = f }, label = { EuLabel(f.label) })
            // every highlight of every book, one press from the shelf
            androidx.compose.material3.AssistChip(onClick = onMarks, label = { EuLabel("All highlights") }, leadingIcon = { androidx.compose.material3.Icon(BookGlyphs.Quote, null, Modifier.size(16.dp)) })
            // names that look wrong, to put right in a row: only when there are some
            val doubtful = sh.books.count { doubtfulName(it) != null }
            if (doubtful > 0) androidx.compose.material3.AssistChip(onClick = { checking = true }, label = { EuLabel("Check details · $doubtful") })
        }
        // the person's own highlights and notes, with the words in them
        val marks by produceState<List<Annotation>>(emptyList(), query, sh) {
            val known = sh?.books.orEmpty().map { it.id }.toSet()
            value = if (words.isEmpty()) emptyList() else {
                kotlinx.coroutines.delay(150)
                withContext(Dispatchers.IO) { runCatching { store.allNotes() }.getOrDefault(emptyList()) }
                    .filter { a -> a.book in known && a.anchor != null && Fold.key(a.quote + " " + a.anchor!!.exact + " " + a.note).let { t -> words.all { it in t } } }
                    .sortedByDescending { it.updatedAt }.take(200)
            }
        }
        when {
            books == null || sh == null -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            sh.books.isEmpty() -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                Text("Your books will be here.", color = colors.onBackground, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                Spacer(Modifier.height(8.dp))
                Text("Books you own, of every kind: ${com.eumeter.eubooks.core.BookFiles.WORDS}." + if (host.pointer) " Add them, or drop them on this window." else "", color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                FilledTonalButton(onClick = { add() }) { Text("Add books") }
                FilledTonalButton(onClick = { addFolder() }) { Text("Add a folder of books") }
                TextButton(onClick = onKindle) { Text("Bring your Kindle") }
                if (host.pointer) TextButton(onClick = { host.libraryDir.mkdirs(); host.showFolder(host.libraryDir) }) { Text("Open the library's folder") }
            }
            else -> LazyVerticalGrid(if (store.shelfList) GridCells.Fixed(1) else GridCells.Adaptive(if (host.pointer) 132.dp else 100.dp),   // three covers across a phone, as book shelves there are
                 Modifier.fillMaxSize(), state = view.grid, contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(if (store.shelfList) 4.dp else 20.dp)) {
                // how many there are, said once and quietly: a long shelf is easier to trust when it is counted
                if (words.isEmpty() && sh.books.size > 12) item(key = "count", span = { GridItemSpan(maxLineSpan) }) {
                    Text(if (view.filter == ShelfFilter.ALL) "${sh.books.size} books" else "${books.size} of ${sh.books.size} books", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                }
                // the way straight back into the book BEING READ (core Reading): never a book that was only opened
                val now = sh.read.filterKeys { id -> stands[id] == Stand.READING && sh.books.any { it.id == id } }.values.maxByOrNull { it.at }
                if (words.isEmpty() && view.filter == ShelfFilter.ALL && now != null) item(key = "now", span = { GridItemSpan(maxLineSpan) }) {
                    val b = sh.books.first { it.id == now.book }
                    Surface(Modifier.fillMaxWidth().clickable { onOpen(b) }, shape = MaterialTheme.shapes.medium, tonalElevation = 2.dp) {
                        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Go on reading", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                                Text(b.title, color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            Spacer(Modifier.width(12.dp))
                            if (now.percent > 0) Text("${now.percent}%", color = colors.onSurfaceVariant)
                            TextButton(onClick = { store.notReading(b.id) }) { EuLabel("Not reading this") }
                        }
                    }
                }
                if (books.isEmpty() && words.isEmpty()) item(key = "nothing", span = { GridItemSpan(maxLineSpan) }) {
                    Text(when (view.filter) { ShelfFilter.UNREAD -> "No unread books."; ShelfFilter.READING -> "No book is being read. A book joins once you have read a few pages of it."; ShelfFilter.READ -> "No book is marked as read. Hold a book (or right-click it) and choose Mark as read."; else -> "" }, color = colors.onSurfaceVariant)
                }
                items(books, key = { it.file.path }) { b ->
                    val stand = stands[b.id] ?: Stand.UNREAD
                    BookTile(b, sh.read[b.id]?.percent, stand, list = store.shelfList, picked = b.id in picked, picking = picked.active, onPick = { picked.toggle(b.id) },
                        onRead = { store.markRead(listOf(b.id), it) }, onNotReading = { store.notReading(b.id) },
                        onOpen = { if (b.trouble != null) said = "${b.title}: ${b.trouble}" else onOpen(b) }, onNotes = { onNotes(b) }, onStart = { onOpenAt(b, 0, 0) }, onRemove = { removing = b }, onAbout = { onAbout(b) })
                }
                if (words.isNotEmpty()) {
                    if (marks.isNotEmpty()) item(key = "marks", span = { GridItemSpan(maxLineSpan) }) { Text("In your highlights", color = colors.onSurfaceVariant, style = MaterialTheme.typography.titleSmall) }
                    items(marks, key = { it.uid }, span = { GridItemSpan(maxLineSpan) }) { a ->
                        val b = sh.books.first { it.id == a.book }
                        Row(Modifier.fillMaxWidth().clickable { onOpenAt(b, a.anchor!!.chapter, a.anchor!!.start) }) {
                            Box(Modifier.padding(top = 6.dp).size(10.dp).background(androidx.compose.ui.graphics.Color(Mark.of(a.colour).argb), androidx.compose.foundation.shape.CircleShape))
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(a.anchor!!.exact.ifBlank { a.quote }, color = colors.onSurface, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                if (a.note.isNotBlank()) Text(a.note, color = colors.primary, style = MaterialTheme.typography.bodyMedium)
                                Text(b.title, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    if (books.isEmpty() && marks.isEmpty()) item(key = "none", span = { GridItemSpan(maxLineSpan) }) {
                        Text("Nothing here has those words. To look through a book's text, open it and use its search.", color = colors.onSurfaceVariant)
                    }
                }
            }
        }
    }

    if (checking) shelf?.let { sh -> CheckDetails(sh.books, store, onClose = { checking = false }) }
    removing?.let { b ->
        EuConfirm(title = "Remove “${b.title}”?", confirm = "Remove", destructive = true,
            text = (if (host.pointer) "Its file goes to the wastebasket. " else "eubooks' copy of the book is deleted from this phone. ") +
                (if (store.carrying) "It goes from your other devices too. " else "") +
                "Your highlights, notes and place are kept: add the same file again and they are back.",
            onConfirm = {
                removing = null
                scope.launch { if (!withContext(Dispatchers.IO) { store.remove(b) }) said = "${b.title} couldn't be removed." else version++ }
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
private fun BookTile(b: Shelved, percent: Int?, stand: Stand, list: Boolean, picked: Boolean, picking: Boolean, onPick: () -> Unit, onRead: (Boolean) -> Unit, onNotReading: () -> Unit,
                     onOpen: () -> Unit, onNotes: () -> Unit, onStart: () -> Unit, onRemove: () -> Unit, onAbout: () -> Unit) {
    val host = LocalHost.current
    val colors = MaterialTheme.colorScheme
    val cover by produceState<ImageBitmap?>(null, Covers.key(b), b.read) { value = coverOf(b, host) }
    var menu by remember { mutableStateOf(false) }
    val picks by androidx.compose.runtime.rememberUpdatedState(picking)
    val hands = Modifier.combinedClickable(onClick = { if (picking) onPick() else onOpen() }, onLongClick = { if (picking) onPick() else menu = true }).pointerInput(Unit) {
        // the mouse's right button, beside the hold
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Initial)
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
            if (stand == Stand.READING) EuMenuItem(text = { EuLabel("Not reading this") }, onClick = { menu = false; onNotReading() })
            if ((percent ?: 0) > 0) EuMenuItem(text = { EuLabel("Open at the beginning") }, onClick = { menu = false; onStart() })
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
                itsMenu()
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(b.title, color = colors.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                Text(if (b.trouble != null) "Can't be opened" else b.authors.joinToString(", "), color = if (b.trouble != null) colors.error else colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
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
            if (b.trouble != null) Text("Can't be opened", Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(colors.errorContainer).padding(4.dp), color = colors.onErrorContainer, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall)
            if (picking) androidx.compose.material3.Checkbox(picked, { onPick() }, Modifier.align(Alignment.TopStart).background(colors.surface.copy(alpha = 0.7f), MaterialTheme.shapes.small))
            itsMenu()
        }
        Spacer(Modifier.height(6.dp))
        // a book with no cover of its own wears its name on the plain one: said once, not again underneath
        if (b.cover != null || b.ownCover != null) {
            Text(b.title, color = colors.onBackground, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            if (b.authors.isNotEmpty()) Text(b.authors.joinToString(", "), color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
        }
        stands?.takeIf { it != "Reading" }?.let { Text(it, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall) }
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
    b.said.isNotBlank() && b.said.replace(Regex("\\s+"), " ").trim() != b.title -> "The file writes it “${b.said}”."
    b.authors.isEmpty() -> "No author named."
    else -> null
}

/** The books whose names look doubtful, one under the other, each to be put right where it stands; what is right is left alone. */
@Composable
private fun CheckDetails(books: List<Shelved>, store: Store, onClose: () -> Unit) {
    val host = LocalHost.current
    val colors = MaterialTheme.colorScheme
    host.Back(true, onClose)
    // the list as it was when opened: a book put right stays in its place, said to be done
    val list = remember { books.filter { doubtfulName(it) != null } }
    var editing by remember { mutableStateOf<Shelved?>(null) }
    Surface(Modifier.fillMaxSize(), color = colors.background) {
        Column {
            EuTopBar("Check details", onBack = onClose, sub = "Names eubooks is not sure of. What you write stays yours.")
            androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize()) {
                items(list.size, key = { list[it].id }) { i ->
                    val b = remember(store.stateVersion, books) { books.firstOrNull { it.id == list[i].id } ?: list[i] }
                    Row(Modifier.fillMaxWidth().clickable { editing = b }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(b.title, color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (b.authors.isNotEmpty()) Text(b.authors.joinToString(", "), color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                            Text(if (b.from == BookNames.From.PERSON) "Put right by you." else doubtfulName(b) ?: "As the book gives it.", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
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
    val (added, other) = words.partition { it.startsWith("Added ") }
    return if (added.size < 3) words else listOf("${added.size} books added.") + other
}
