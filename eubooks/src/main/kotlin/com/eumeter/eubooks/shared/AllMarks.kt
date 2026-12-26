package com.eumeter.eubooks

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.eubooks.core.Annotation
import com.eumeter.eubooks.core.Fold
import com.eumeter.eubooks.core.Kind
import com.eumeter.eubooks.core.KindleSource
import com.eumeter.eubooks.core.Placement
import com.eumeter.look.EuChip
import com.eumeter.look.EuIconAction
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuMenuItem
import com.eumeter.look.EuSearchField
import com.eumeter.look.EuSelectionBar
import com.eumeter.look.EuTopBar
import com.eumeter.look.rememberEuSelection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the page of all highlights shows, kept while a book found from it is open, so coming back lands where one was. */
class MarksView {
    var query by mutableStateOf("")
    /** A colour's key, "note" (those with a note), "bookmark", or "" for everything. */
    var only by mutableStateOf("")
    /** Where they came from or how they stand: "kindle", "mine", "unplaced", "check", or "" for all. */
    var from by mutableStateOf("")
    /** One book's id, or "" for all. */
    var book by mutableStateOf("")
    /** Books whose rows are folded away. */
    var folded by mutableStateOf<Set<String>>(emptySet())
    /** Whether the books were folded once at opening because there are many ([FOLD_ABOVE]); after that the person's own folding stands. */
    internal var foldedAtOpening = false
    /** One list of all of them, the one made last first, in place of book by book. */
    var newest by mutableStateOf(false)
    val list = androidx.compose.foundation.lazy.LazyListState()
    /** What was last read from the store: shown at once on the way back from a book, so the list stands where it was left (read anew behind it). */
    internal var kept: Pair<List<Shelved>, Map<String, List<Annotation>>>? = null
}

/** With more books than this, the list of all highlights opens with every book folded: the books alone, each with its count. */
internal const val FOLD_ABOVE = 12

/** Over the list of all highlights when any row from Kindle has no date: said once for all of them. */
internal const val NO_DATE = "Where no date is shown, there is no date from Kindle: its apps' export and its website give none."

/**
 * WHEN A ROW WAS MADE, to sort by and to show: Kindle's own date where its export gave one ([Annotation.madeAt]); for a
 * row made here, when it was last touched. A Kindle row whose export gave no date (the apps' and the website's give
 * none) has NO date: 0. The day it was brought in is never shown as if it were the day it was highlighted.
 */
internal fun whenMade(a: Annotation): Long = if (a.madeAt > 0) a.madeAt else if (KindleSource.isKindle(a.source)) 0L else a.updatedAt

/** A book's chapters by name, read once per book and kept for a while: a row says which chapter it is in. */
private object ChapterNames {
    private val kept = object : LinkedHashMap<String, List<Triple<Int, Int, String>>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Triple<Int, Int, String>>>?) = size > 60
    }
    fun of(b: Shelved): List<Triple<Int, Int, String>> = synchronized(kept) { kept[b.id] } ?: runCatching {
        com.eumeter.eubooks.core.Epub.open(b.read!!).use { e -> e.toc.map { Triple(it.chapter, it.offset, it.title.trim()) }.filter { it.third.isNotEmpty() } }
    }.getOrDefault(emptyList()).also { synchronized(kept) { kept[b.id] = it } }
    fun at(names: List<Triple<Int, Int, String>>, chapter: Int, start: Int): String? =
        names.filter { it.first < chapter || (it.first == chapter && it.second <= start) }.maxWithOrNull(compareBy({ it.first }, { it.second }))?.third
}

/** The chapter [a] stands in, by its name in [b]; null where none is known. Reads the book: never on the window's thread. */
private fun chapterOf(b: Shelved, a: Annotation): String? = a.anchor?.takeIf { b.read != null && a.placement != Placement.UNPLACED && it.chapter >= 0 && a.file.ifEmpty { a.book } == b.id }?.let { ChapterNames.at(ChapterNames.of(b), it.chapter, it.start) }

/** Every highlight given, book by book, as a Markdown file: a heading a book, a quote a highlight, its note and where it is from under it. */
internal fun marksMarkdown(groups: List<Pair<Shelved, List<Annotation>>>, /** The chapter a highlight stands in, by its name. */ chapter: (Shelved, Annotation) -> String? = { _, _ -> null }, day: (Long) -> String): String = buildString {
    val n = groups.sumOf { it.second.size }
    append("# Highlights and notes\n\n").append(n).append(" in ").append(groups.size).append(if (groups.size == 1) " book" else " books").append(", from eubooks.\n")
    for ((b, rows) in groups) {
        append("\n## ").append(b.title.replace('\n', ' ')).append('\n')
        if (b.authors.isNotEmpty()) append('*').append(b.authors.joinToString(", ")).append("*\n")
        if (b.missing) append("\nIts file is not on this device.\n")
        for (a in rows) {
            val words = a.words.trim()
            append('\n')
            if (a.kind == Kind.BOOKMARK) append("Bookmark: ").append(words.replace('\n', ' ')).append('\n')
            else words.lines().forEach { append("> ").append(it).append('\n') }
            if (a.note.isNotBlank()) append('\n').append(a.note.trim()).append('\n')
            kindleWords(a)?.let { append("\nKindle's words: ").append(it.replace('\n', ' ').trim()).append('\n') }
            val under = listOfNotNull(chapter(b, a), if (a.kind == Kind.HIGHLIGHT && a.colour.isNotEmpty()) Mark.of(a.colour).label.lowercase() else null, a.kindlePage.ifBlank { null }?.let { "p. $it" }, a.kindleLocation.ifBlank { null }?.let { "location $it" },
                whenMade(a).takeIf { it > 0 }?.let(day), KindleSource.words(a.source), if (a.placement == Placement.UNPLACED) "not placed in the book" else null)
            if (under.isNotEmpty()) append('\n').append('*').append(under.joinToString(" · ")).append("*\n")
        }
    }
}

/**
 * EVERY HIGHLIGHT, NOTE AND BOOKMARK OF EVERY BOOK, in one place (Jim, 2026-12-23: "manage big amounts of books …
 * highlights coherently"), made to hold a Kindle life of thousands. Under each book in the shelf's own order, its rows
 * in the book's order, or ("Newest first") all in one list by when they were made. A book's heading folds its rows
 * away, and "Fold all" leaves the books alone, each with its count; that line stays at the top and does not scroll off.
 * Narrowed by words, by colour, to notes, to bookmarks, to one book, to those from Kindle or made here, to those not
 * placed in the book and those placed but to check. A row says where it is from (Kindle, and which way), its chapter,
 * Kindle's page and Kindle's own date where there is one. A press opens the book at that place and Back returns here;
 * on a row that has no place yet it opens the book to find it. A hold (Ctrl and a click) picks several: remove, colour,
 * copy, save. Everything else about one row is in its own menu: nothing goes at one press. All of it can be copied, or
 * saved as a Markdown file where the person chooses.
 */
@Composable
internal fun AllMarks(store: Store, view: MarksView, onClose: () -> Unit, onOpenAt: (Shelved, Annotation) -> Unit, onPlace: (Shelved, Annotation) -> Unit = { _, _ -> }) {
    val host = LocalHost.current
    val colors = MaterialTheme.colorScheme
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val picked = rememberEuSelection<String>()
    host.Back(true) { if (picked.active) picked.clear() else onClose() }
    // Escape first empties the search, then leaves the page (one way in every search field of eubooks)
    host.Back(view.query.isNotEmpty() && !picked.active) { view.query = "" }
    val undoing = store.board.undo != null || store.board.busy != null
    var said by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(said) { if (said != null) { kotlinx.coroutines.delay(7000); said = null } }
    // (a book whose file is not here stands at the end with its highlights: they are searched and exported like any)
    val all by produceState<Pair<List<Shelved>, Map<String, List<Annotation>>>?>(view.kept, store.notesVersion, store.libraryVersion) {
        value = withContext(Dispatchers.IO) {
            val shelf = runCatching { store.shelf() }.getOrDefault(emptyList())
            val reading = runCatching { store.myPlaces() }.getOrDefault(emptyMap())
            val books = store.inOrder(shelf, reading) + runCatching { store.missing() }.getOrDefault(emptyList())
            books to books.associate { b -> b.id to runCatching { store.notes(b.id) }.getOrDefault(emptyList()) }
        }
        view.kept = value
    }
    val words = Fold.key(view.query).split(' ').filter { it.isNotEmpty() }
    // what there is at all, so only the chips that would show something are offered
    val has = remember(all) { val n = all?.second.orEmpty().values.flatten(); Triple(n.any { KindleSource.isKindle(it.source) }, n.any { it.placement == Placement.UNPLACED }, n.any { it.placement == Placement.CHECK }) }
    // each book with rows, and its rows that pass what is asked for
    val groups = remember(all, view.query, view.only, view.book, view.from) {
        val (books, by) = all ?: return@remember emptyList<Pair<Shelved, List<Annotation>>>()
        books.mapNotNull { b ->
            if (view.book.isNotEmpty() && b.id != view.book) return@mapNotNull null
            val name = Fold.key(b.title + " " + b.authors.joinToString(" "))
            val rows = by[b.id].orEmpty().filter { a ->
                when (view.only) { "" -> true; "note" -> a.note.isNotBlank(); "bookmark" -> a.kind == Kind.BOOKMARK; else -> a.kind == Kind.HIGHLIGHT && Mark.of(a.colour).key == view.only } &&
                    when (view.from) { "kindle" -> KindleSource.isKindle(a.source); "mine" -> !KindleSource.isKindle(a.source); "unplaced" -> a.placement == Placement.UNPLACED; "check" -> a.placement == Placement.CHECK; else -> true } &&
                    (words.isEmpty() || (name + " " + Fold.key(a.quote + " " + (a.anchor?.exact ?: "") + " " + a.note)).let { t -> words.all { it in t } })
            }.sortedWith(IN_BOOK)
            if (rows.isEmpty()) null else b to rows
        }
    }
    // A KINDLE LIFE OPENS AS ITS BOOKS (the second walk: 5,000 highlights opened with all 250 books unfolded, a list no
    // one finds a book in). Above a dozen books they are folded once, at the first opening: the books alone, each with
    // its count, one press opens one, "Open all" all. What the person then folds or opens stands.
    if (all != null && !view.foldedAtOpening) {
        view.foldedAtOpening = true
        if (groups.size > FOLD_ABOVE && view.folded.isEmpty() && view.book.isEmpty()) view.folded = groups.map { it.first.id }.toSet()
    }
    val shown = groups.sumOf { it.second.size }
    // newest first: by when each was made; those Kindle gave no date for come after all that have one, in the book's order
    val flat = remember(groups, view.newest) { if (!view.newest) emptyList() else groups.flatMap { (b, rs) -> rs.map { b to it } }.sortedByDescending { whenMade(it.second) } }
    val dayFormat = remember { java.text.SimpleDateFormat("yyyy/MM/dd") }
    fun day(at: Long): String = dayFormat.format(java.util.Date(at))
    val total = remember(all) { all?.second?.values?.sumOf { it.size } ?: 0 }
    fun rows(uids: Set<String>) = groups.flatMap { it.second }.filter { it.uid in uids }
    // (many at once are written in one go, away from the window's thread, with a word that it goes on: Store.many)
    fun remove(list: List<Annotation>) { if (list.isEmpty()) return; picked.clear(); store.many(list.size, "Removing") { store.removeMarks(list, if (list.size == 1) "Removed" else "${list.size} removed") } }
    fun only(list: List<Annotation>): List<Pair<Shelved, List<Annotation>>> { val these = list.mapTo(HashSet()) { it.uid }; return groups.mapNotNull { (b, rs) -> rs.filter { it.uid in these }.takeIf { it.isNotEmpty() }?.let { b to it } } }
    fun text(list: List<Annotation>): String = only(list).joinToString("\n\n\n") { (b, mine) ->
        b.title + (if (b.authors.isEmpty()) "" else ", " + b.authors.joinToString(", ")) + "\n\n" + mine.joinToString("\n\n") { a -> a.words + if (a.note.isBlank()) "" else "\nNote: ${a.note}" } }
    /** As a Markdown file, in a place and under a name the person chooses in the system's own window. */
    fun save(list: List<Annotation>) {
        val g = only(list); if (g.isEmpty()) return
        val name = (if (g.size == 1) g[0].first.title.replace(Regex("[\\\\/:*?\"<>|\\n]"), " ").trim().take(60) + " highlights" else "Highlights " + day(System.currentTimeMillis()).replace('/', '-')) + ".md"
        scope.launch {
            val md = withContext(Dispatchers.IO) { marksMarkdown(g, { b, a -> chapterOf(b, a) }, ::day) }
            host.saveText(name, md) { where, why -> said = if (where != null) "Saved as $where" else if (why != null) "It couldn't be saved there: $why." else null }
        }
    }
    fun open(b: Shelved, a: Annotation) { if (b.missing) said = notHere(b) else if (a.placement == Placement.UNPLACED || a.anchor == null || a.anchor!!.chapter < 0) onPlace(b, a) else onOpenAt(b, a) }
    fun settle(a: Annotation) = store.settleMark(a)
    /** A book whose file is not here, being said to be one that is. */
    var being by remember { mutableStateOf<Shelved?>(null) }
    being?.let { old -> BookPicker("Which book is “${old.title}” now?", all?.first.orEmpty().filter { !it.missing }, onDismiss = { being = null }) { new -> being = null; store.answerSame(old, new, true) } }

    // what stands in the search, with its caret; whether the search has the keys (then a letter is its own)
    var field by remember { mutableStateOf(fieldOf(view.query)) }
    if (field.text != view.query) field = fieldOf(view.query)
    val search = remember { FocusRequester() }
    var searching by remember { mutableStateOf(false) }
    // ON A COMPUTER THE LIST ANSWERS THE KEYS (Keys.kt), from whatever on the page has them
    Column(Modifier.fillMaxSize().background(colors.background).listKeys(view.list, free = true, typing = !searching,
        toStart = { view.list.scrollToItem(0) }, toEnd = { view.list.scrollToItem((view.list.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)) },
        onFind = { runCatching { search.requestFocus() } },
        // a letter typed on the list begins a search with it: it goes in at the caret, and the field has the keys for the next
        onType = { field = field.typed(it); view.query = field.text; runCatching { search.requestFocus() } })) {
        if (picked.active) EuSelectionBar(picked.size, onClose = { picked.clear() }) {
            TextButton(onClick = { host.copy(text(rows(picked.keys))); picked.clear() }) { EuLabel("Copy") }
            var colour by remember { mutableStateOf(false) }
            host.Back(colour) { colour = false }
            Box {
                TextButton(onClick = { colour = true }) { EuLabel("Colour") }
                DropdownMenu(colour, { colour = false }) {
                    for (m in Mark.entries) EuMenuItem(text = { Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(14.dp).background(Color(m.argb), CircleShape)); Spacer(Modifier.width(10.dp)); EuLabel(m.label) } },
                        onClick = { colour = false; val these = rows(picked.keys).filter { it.kind == Kind.HIGHLIGHT }; picked.clear()
                            if (these.isNotEmpty()) store.many(these.size, "Colouring") { store.colour(these, m, if (these.size == 1) "Coloured ${m.label.lowercase()}" else "${these.size} coloured ${m.label.lowercase()}") } })
                }
            }
            TextButton(onClick = { remove(rows(picked.keys)) }) { EuLabel("Remove", color = colors.error) }
            var more by remember { mutableStateOf(false) }
            host.Back(more) { more = false }
            Box {
                EuIconAction(EuIcons.More, "More", onClick = { more = true })
                DropdownMenu(more, { more = false }) {
                    EuMenuItem(text = { EuLabel("Save as a file") }, onClick = { more = false; save(rows(picked.keys)); picked.clear() })
                    EuMenuItem(text = { EuLabel("Select all shown") }, onClick = { more = false; picked.selectAll(groups.flatMap { g -> g.second.map { it.uid } }) })
                }
            }
        } else EuTopBar("Highlights and notes", onBack = onClose, sub = when { all == null -> ""; total == 0 -> "None yet"; shown == total -> "$total in ${groups.size} " + (if (groups.size == 1) "book" else "books"); else -> "$shown of $total" }) {
            // all that is shown, out of eubooks: as words to paste, or as a file of the person's own
            if (shown > 0) {
                var out by remember { mutableStateOf(false) }
                host.Back(out) { out = false }
                Box {
                    TextButton(onClick = { out = true }) { EuLabel(if (shown == total) "Export all" else "Export these") }
                    DropdownMenu(out, { out = false }) {
                        EuMenuItem(text = { EuLabel("Save as a Markdown file") }, onClick = { out = false; save(groups.flatMap { it.second }) })
                        EuMenuItem(text = { EuLabel("Copy as text") }, onClick = { out = false; host.copy(text(groups.flatMap { it.second })); said = if (shown == 1) "Copied" else "$shown copied" })
                    }
                }
            }
        }
        // (Ctrl+F and a letter typed on the list go here)
        EuSearchField(field, { field = it; if (it.text != view.query) view.query = it.text }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
            .onFocusChanged { searching = it.hasFocus }.focusRequester(search), placeholder = "Words in a highlight, a note, a book's name")
        // on lines that wrap on a computer; on a phone one line that moves sideways, its cut marked (ChipLine)
        ChipLine(Modifier.padding(horizontal = 16.dp)) {
            FilterChip(view.only == "" && view.from == "", onClick = { view.only = ""; view.from = "" }, label = { EuLabel("All") })
            // where they are from and how they stand: offered only where there are such rows
            @Composable fun from(key: String, label: String) = FilterChip(view.from == key, onClick = { view.from = if (view.from == key) "" else key }, label = { EuLabel(label) })
            if (has.first) { from("kindle", "From Kindle"); from("mine", "Made here") }
            if (has.second) from("unplaced", "Not placed")
            if (has.third) from("check", "To check")
            for (m in Mark.entries) FilterChip(view.only == m.key, onClick = { view.only = if (view.only == m.key) "" else m.key },
                label = { EuLabel(m.label) }, leadingIcon = { Box(Modifier.size(12.dp).background(Color(m.argb), CircleShape)) })
            FilterChip(view.only == "note", onClick = { view.only = if (view.only == "note") "" else "note" }, label = { EuLabel("With a note") })
            FilterChip(view.only == "bookmark", onClick = { view.only = if (view.only == "bookmark") "" else "bookmark" }, label = { EuLabel("Bookmarks") })
            FilterChip(view.newest, onClick = { view.newest = !view.newest }, label = { EuLabel("Newest first") })
            if (view.book.isNotEmpty()) FilterChip(true, onClick = { view.book = "" }, label = { EuLabel("One book") }, trailingIcon = { Icon(EuIcons.Close, "Show every book", Modifier.size(16.dp)) })
        }
        // SAID ONCE, not on every row: which rows carry no date and why
        if (groups.any { (_, rs) -> rs.any { KindleSource.isKindle(it.source) && whenMade(it) <= 0 } }) Text(NO_DATE,
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
        // THIS LINE STAYS while the list moves under it: how to use the list, and Fold all (it used to scroll away with
        // the first rows, and in five thousand rows there was no way back to it)
        if (groups.isNotEmpty() && !picked.active) Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(when {
                view.from == "unplaced" -> "Kept, with no place in your copy yet. " + (if (host.pointer) "A click" else "A tap") + " opens the book to find it."
                view.from == "check" -> "Placed, but eubooks is not sure where. Open one to look; its menu says It is in the right place."
                host.pointer -> "A click opens the book there. Hold Ctrl and click, or press and hold, to pick several."
                else -> "A tap opens the book there. Press and hold to pick several."
            }, Modifier.weight(1f).padding(vertical = 4.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
            // a hundred books: fold them all to see the books alone, each with its count, and open the one wanted
            if (!view.newest && groups.size > 1 && words.isEmpty()) {
                val allFolded = groups.all { it.first.id in view.folded }
                TextButton(onClick = { view.folded = if (allFolded) emptySet() else groups.map { it.first.id }.toSet() }) { EuLabel(if (allFolded) "Open all" else "Fold all") }
            }
        }
        Box(Modifier.fillMaxSize()) {
            // what the list is built from is read here, while the page is composed, and handed to it as plain values (its
            // own block runs while it measures: a value written just then, as the rows are when they have been read, would
            // be missed, or met as two lengths at once)
            val loaded = all != null; val newest = view.newest; val folded = view.folded
            LazyColumn(Modifier.fillMaxSize(), state = view.list) {
                if (loaded && groups.isEmpty()) item {
                    Text(when {
                        total == 0 -> if (host.pointer) "Nothing yet. In a book, drag over words to choose them, then Highlight. Highlights from a Kindle come in under Bring your Kindle."
                            else "Nothing yet. In a book, hold a word to choose it, then Highlight. Highlights from a Kindle come in under Bring your Kindle."
                        else -> "Nothing here matches. Take a word away, or choose All."
                    }, Modifier.padding(16.dp), color = colors.onSurfaceVariant)
                }
                if (!newest) for ((b, rs) in groups) {
                    val open = b.id !in folded || words.isNotEmpty()
                    item(key = "book:" + b.id) {
                        Row(Modifier.fillMaxWidth().clickable { view.folded = if (b.id in view.folded) view.folded - b.id else view.folded + b.id }.padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(b.title, color = colors.onSurface, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(listOfNotNull(b.authors.joinToString(", ").ifEmpty { null }, "${rs.size}", if (b.missing) "its file is not here" else null, if (open) null else "folded away").joinToString(" · "), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (b.missing) TextButton(onClick = { being = b }) { EuLabel("It is one of my books") }
                            else if (open && view.book.isEmpty() && groups.size > 1) TextButton(onClick = { view.book = b.id }) { EuLabel("Only this book") }
                        }
                    }
                    if (open) items(rs.size, key = { rs[it].uid }) { i -> val a = rs[i]
                        MarkRow(b, a, null, ::day, picked.active, a.uid in picked, { picked.toggle(a.uid) }, { open(b, a) }, { remove(listOf(a)) }, { host.copy(text(listOf(a))) }, { settle(a) }, { onPlace(b, a) }) }
                }
                if (newest) items(flat.size, key = { flat[it].second.uid }) { i ->
                    val (b, a) = flat[i]
                    MarkRow(b, a, b.title, ::day, picked.active, a.uid in picked, { picked.toggle(a.uid) }, { open(b, a) }, { remove(listOf(a)) }, { host.copy(text(listOf(a))) }, { settle(a) }, { onPlace(b, a) })
                }
                item { Spacer(Modifier.size(72.dp)) }
            }
            host.Scrollbar(view.list, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            // far down a long list: one press back to its top
            val far by remember { androidx.compose.runtime.derivedStateOf { view.list.firstVisibleItemIndex > 12 } }
            if (far && !undoing && said == null) androidx.compose.material3.AssistChip(onClick = { scope.launch { view.list.scrollToItem(0) } }, label = { EuLabel("To the top") },
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 10.dp), colors = androidx.compose.material3.AssistChipDefaults.assistChipColors(containerColor = colors.surfaceVariant))
            if (!undoing) said?.let { EuChip(it, onDismiss = { said = null }, lines = 3, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp)) }
        }
    }
}

/**
 * One highlight, note or bookmark in the list of all of them. Over its words, small: where it is from when that is
 * Kindle, its chapter, Kindle's page, the day it was made (Kindle's own date, or none: "no date from Kindle"); [book]:
 * the book's name too, where the list is not book by book. A highlight of a word or two is shown with the words round
 * it, or a bare "an" says nothing.
 */
@Composable
private fun MarkRow(b: Shelved, a: Annotation, book: String?, day: (Long) -> String, picking: Boolean, picked: Boolean, onPick: () -> Unit, onOpen: () -> Unit, onRemove: () -> Unit,
                    onCopy: () -> Unit, onSettle: () -> Unit, onPlace: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val names by produceState(emptyList<Triple<Int, Int, String>>(), b.id) { if (b.read != null && a.file.ifEmpty { a.book } == b.id) value = withContext(Dispatchers.IO) { ChapterNames.of(b) } }
    val unplaced = a.placement == Placement.UNPLACED
    NoteRow(picked = picked, picking = picking, onPick = onPick, onOpen = onOpen, onRemove = onRemove, extra = { close ->
        if (!b.missing && a.kind != Kind.BOOKMARK && (unplaced || KindleSource.isKindle(a.source))) EuMenuItem(text = { EuLabel(if (unplaced) "Find its place" else "Give it another place") }, onClick = { close(); onPlace() })
        if (a.placement == Placement.CHECK) EuMenuItem(text = { EuLabel("It is in the right place") }, onClick = { close(); onSettle() })
        EuMenuItem(text = { EuLabel("Copy") }, onClick = { close(); onCopy() })
    }) {
        if (a.kind == Kind.BOOKMARK) Icon(BookGlyphs.Bookmarked, "Bookmark", Modifier.padding(top = 3.dp).size(16.dp), tint = colors.onSurfaceVariant)
        else Box(Modifier.padding(top = 6.dp).size(10.dp).background(Color(Mark.of(a.colour).argb), CircleShape))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            val kindle = KindleSource.words(a.source)
            val over = listOfNotNull(book, kindle,
                a.anchor?.takeIf { !unplaced && it.chapter >= 0 }?.let { ChapterNames.at(names, it.chapter, it.start) },
                a.kindlePage.ifBlank { null }?.let { "p. $it" },
                // one without a date says nothing here: why is said once, over the whole list (AllMarks, NO_DATE)
                whenMade(a).takeIf { it > 0 }?.let(day)).joinToString(" · ")
            if (over.isNotEmpty()) Text(over, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val words = a.words
            val an = a.anchor
            // a word or two: shown in the line it stands in
            if (an != null && !unplaced && words.length < 28 && (an.prefix.isNotBlank() || an.suffix.isNotBlank())) Text(androidx.compose.ui.text.buildAnnotatedString {
                pushStyle(androidx.compose.ui.text.SpanStyle(color = colors.onSurfaceVariant)); append("…" + an.prefix.replace('\n', ' ').trimStart()); pop()
                pushStyle(androidx.compose.ui.text.SpanStyle(color = colors.onSurface, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)); append(words); pop()
                pushStyle(androidx.compose.ui.text.SpanStyle(color = colors.onSurfaceVariant)); append(an.suffix.replace('\n', ' ').trimEnd() + "…"); pop()
            }, maxLines = 3, overflow = TextOverflow.Ellipsis)
            else Text(words, color = colors.onSurface, maxLines = 5, overflow = TextOverflow.Ellipsis)
            UnderMark(a)
            // how it stands in the person's copy, said plainly and with what to do: never an alarm in red that a press does nothing for
            if (b.missing) {} else if (unplaced) Text("Not placed in your copy yet: open it to find its place", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
            else if (a.placement == Placement.CHECK) Text("Placed, to check", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
        }
    }
}
