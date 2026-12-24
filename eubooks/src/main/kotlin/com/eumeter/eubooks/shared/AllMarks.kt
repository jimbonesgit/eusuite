package com.eumeter.eubooks

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import kotlinx.coroutines.withContext

/** What the page of all highlights shows, kept while a book found from it is open, so coming back lands where one was. */
class MarksView {
    var query by mutableStateOf("")
    /** A colour's key, "note" (those with a note), "bookmark", or "" for everything. */
    var only by mutableStateOf("")
    /** One book's id, or "" for all. */
    var book by mutableStateOf("")
    /** Books whose rows are folded away. */
    var folded by mutableStateOf<Set<String>>(emptySet())
    /** One list of all of them, the one touched last first, in place of book by book. */
    var newest by mutableStateOf(false)
    val list = androidx.compose.foundation.lazy.LazyListState()
}

/**
 * EVERY HIGHLIGHT, NOTE AND BOOKMARK OF EVERY BOOK, in one place (Jim, 2026-12-23: "manage big amounts of books …
 * highlights coherently"). Under each book in the shelf's own order (the one touched last first), its rows in the
 * book's order, or ("Newest first") all of them in one list, the one made or changed last at the top. A book's heading
 * folds its rows away, and "Fold all" leaves the books alone, each with its count: the way through a hundred books.
 * Narrowed by words (in the highlight, its note, the book's name or author), by colour, to those with a
 * note, to bookmarks, to one book. A press opens the book at that place and Back returns here, where one was. A hold
 * (Ctrl and a click) picks several: remove them, give them a colour, copy them. Removing is at once, with Undo.
 */
@Composable
internal fun AllMarks(store: Store, view: MarksView, onClose: () -> Unit, onOpenAt: (Shelved, Int, Int) -> Unit) {
    val host = LocalHost.current
    val colors = MaterialTheme.colorScheme
    val picked = rememberEuSelection<String>()
    host.Back(true) { if (picked.active) picked.clear() else onClose() }
    var removed by remember { mutableStateOf<List<Annotation>>(emptyList()) }
    LaunchedEffect(removed) { if (removed.isNotEmpty()) { kotlinx.coroutines.delay(9000); removed = emptyList() } }
    val all by produceState<Pair<List<Shelved>, List<Annotation>>?>(null, store.notesVersion, store.libraryVersion) {
        value = withContext(Dispatchers.IO) {
            val shelf = runCatching { store.shelf() }.getOrDefault(emptyList())
            val reading = runCatching { store.myPlaces() }.getOrDefault(emptyMap())
            store.inOrder(shelf, reading) to runCatching { store.allNotes() }.getOrDefault(emptyList())
        }
    }
    val words = Fold.key(view.query).split(' ').filter { it.isNotEmpty() }
    // each book with rows, and its rows that pass what is asked for
    val groups = remember(all, view.query, view.only, view.book) {
        val (books, notes) = all ?: return@remember emptyList<Pair<Shelved, List<Annotation>>>()
        val by = notes.groupBy { it.book }
        books.mapNotNull { b ->
            if (view.book.isNotEmpty() && b.id != view.book) return@mapNotNull null
            val name = Fold.key(b.title + " " + b.authors.joinToString(" "))
            val rows = by[b.id].orEmpty().filter { a ->
                when (view.only) { "" -> true; "note" -> a.note.isNotBlank(); "bookmark" -> a.kind == Kind.BOOKMARK; else -> a.kind == Kind.HIGHLIGHT && Mark.of(a.colour).key == view.only } &&
                    (words.isEmpty() || (name + " " + Fold.key(a.quote + " " + (a.anchor?.exact ?: "") + " " + a.note)).let { t -> words.all { it in t } })
            }.sortedWith(compareBy({ it.anchor?.chapter ?: Int.MAX_VALUE }, { it.anchor?.start ?: 0 }))
            if (rows.isEmpty()) null else b to rows
        }
    }
    val shown = groups.sumOf { it.second.size }
    val flat = remember(groups, view.newest) { if (!view.newest) emptyList() else groups.flatMap { (b, rs) -> rs.map { b to it } }.sortedByDescending { it.second.updatedAt } }
    val day = remember { java.text.SimpleDateFormat("yyyy/MM/dd") }
    val total = all?.second?.size ?: 0
    fun rows(uids: Set<String>) = groups.flatMap { it.second }.filter { it.uid in uids }
    fun remove(list: List<Annotation>) { if (list.isEmpty()) return; list.forEach { store.write(it.copy(deleted = true)) }; removed = list; picked.clear() }
    fun text(list: List<Annotation>): String = groups.mapNotNull { (b, rs) -> rs.filter { r -> list.any { it.uid == r.uid } }.takeIf { it.isNotEmpty() }?.let { mine ->
        b.title + (if (b.authors.isEmpty()) "" else ", " + b.authors.joinToString(", ")) + "\n\n" + mine.joinToString("\n\n") { a -> (a.anchor?.exact?.ifBlank { null } ?: a.quote) + if (a.note.isBlank()) "" else "\nNote: ${a.note}" } } }.joinToString("\n\n\n")

    Column(Modifier.fillMaxSize().background(colors.background)) {
        if (picked.active) EuSelectionBar(picked.size, onClose = { picked.clear() }) {
            TextButton(onClick = { host.copy(text(rows(picked.keys))); picked.clear() }) { EuLabel("Copy") }
            var colour by remember { mutableStateOf(false) }
            Box {
                TextButton(onClick = { colour = true }) { EuLabel("Colour") }
                DropdownMenu(colour, { colour = false }) {
                    for (m in Mark.entries) EuMenuItem(text = { Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(14.dp).background(Color(m.argb), CircleShape)); Spacer(Modifier.width(10.dp)); EuLabel(m.label) } },
                        onClick = { colour = false; rows(picked.keys).filter { it.kind == Kind.HIGHLIGHT }.forEach { store.write(it.copy(colour = m.key)) }; picked.clear() })
                }
            }
            TextButton(onClick = { remove(rows(picked.keys)) }) { EuLabel("Remove", color = colors.error) }
            var more by remember { mutableStateOf(false) }
            Box {
                EuIconAction(EuIcons.More, "More", onClick = { more = true })
                DropdownMenu(more, { more = false }) {
                    EuMenuItem(text = { EuLabel("Select all shown") }, onClick = { more = false; picked.selectAll(groups.flatMap { g -> g.second.map { it.uid } }) })
                }
            }
        } else EuTopBar("Highlights and notes", onBack = onClose, sub = when { all == null -> ""; total == 0 -> "None yet"; shown == total -> "$total in ${groups.size} " + (if (groups.size == 1) "book" else "books"); else -> "$shown of $total" }) {
            if (shown > 0) TextButton(onClick = { host.copy(text(groups.flatMap { it.second })) }) { EuLabel(if (shown == total) "Copy all" else "Copy these") }
        }
        EuSearchField(view.query, { view.query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), placeholder = "Words in a highlight, a note, a book's name")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(view.only == "", onClick = { view.only = "" }, label = { EuLabel("All") })
            for (m in Mark.entries) FilterChip(view.only == m.key, onClick = { view.only = if (view.only == m.key) "" else m.key },
                label = { EuLabel(m.label) }, leadingIcon = { Box(Modifier.size(12.dp).background(Color(m.argb), CircleShape)) })
            FilterChip(view.only == "note", onClick = { view.only = if (view.only == "note") "" else "note" }, label = { EuLabel("With a note") })
            FilterChip(view.only == "bookmark", onClick = { view.only = if (view.only == "bookmark") "" else "bookmark" }, label = { EuLabel("Bookmarks") })
            FilterChip(view.newest, onClick = { view.newest = !view.newest }, label = { EuLabel("Newest first") })
            if (view.book.isNotEmpty()) FilterChip(true, onClick = { view.book = "" }, label = { EuLabel("One book") }, trailingIcon = { Icon(EuIcons.Close, "Show every book", Modifier.size(16.dp)) })
        }
        Box(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), state = view.list) {
                if (all != null && groups.isEmpty()) item {
                    Text(when {
                        total == 0 -> if (host.pointer) "Nothing yet. In a book, drag over words to choose them, then Highlight. Highlights from a Kindle come in under Bring your Kindle."
                            else "Nothing yet. In a book, hold a word to choose it, then Highlight. Highlights from a Kindle come in under Bring your Kindle."
                        else -> "Nothing here matches. Take a word away, or choose All."
                    }, Modifier.padding(16.dp), color = colors.onSurfaceVariant)
                }
                if (groups.isNotEmpty() && !picked.active) item {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (host.pointer) "A click opens the book there. Hold Ctrl and click, or press and hold, to pick several." else "A tap opens the book there. Press and hold to pick several.",
                            Modifier.weight(1f).padding(vertical = 4.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                        // a hundred books: fold them all to see the books alone, each with its count, and open the one wanted
                        if (!view.newest && groups.size > 1 && words.isEmpty()) {
                            val allFolded = groups.all { it.first.id in view.folded }
                            TextButton(onClick = { view.folded = if (allFolded) emptySet() else groups.map { it.first.id }.toSet() }) { EuLabel(if (allFolded) "Open all" else "Fold all") }
                        }
                    }
                }
                if (!view.newest) for ((b, rs) in groups) {
                    val open = b.id !in view.folded || words.isNotEmpty()
                    item(key = "book:" + b.id) {
                        Row(Modifier.fillMaxWidth().clickable { view.folded = if (b.id in view.folded) view.folded - b.id else view.folded + b.id }.padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(b.title, color = colors.onSurface, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(listOfNotNull(b.authors.joinToString(", ").ifEmpty { null }, "${rs.size}", if (open) null else "folded away").joinToString(" · "), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (open && view.book.isEmpty() && groups.size > 1) TextButton(onClick = { view.book = b.id }) { EuLabel("Only this book") }
                        }
                    }
                    if (open) items(rs.size, key = { rs[it].uid }) { i -> MarkRow(b, rs[i], null, picked.active, rs[i].uid in picked, { picked.toggle(rs[i].uid) }, onOpenAt, { remove(listOf(rs[i])) }) }
                }
                if (view.newest) items(flat.size, key = { flat[it].second.uid }) { i ->
                    val (b, a) = flat[i]
                    MarkRow(b, a, b.title + if (a.updatedAt > 0) " · " + day.format(java.util.Date(a.updatedAt)) else "", picked.active, a.uid in picked, { picked.toggle(a.uid) }, onOpenAt, { remove(listOf(a)) })
                }
                item { Spacer(Modifier.size(72.dp)) }
            }
            if (removed.isNotEmpty()) EuChip(if (removed.size == 1) "Removed" else "${removed.size} removed", onDismiss = { removed = emptyList() }, action = "Undo",
                onAction = { removed.forEach { store.write(it.copy(deleted = false)) }; removed = emptyList() }, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp))
        }
    }
}

/** One highlight, note or bookmark in the list of all of them; [under]: its book and day, where the list is not book by book. */
@Composable
private fun MarkRow(b: Shelved, a: Annotation, under: String?, picking: Boolean, picked: Boolean, onPick: () -> Unit, onOpenAt: (Shelved, Int, Int) -> Unit, onRemove: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    NoteRow(picked = picked, picking = picking, onPick = onPick, onOpen = { a.anchor?.let { onOpenAt(b, it.chapter, it.start) } }, onRemove = onRemove) {
        if (a.kind == Kind.BOOKMARK) Icon(BookGlyphs.Bookmarked, "Bookmark", Modifier.padding(top = 3.dp).size(16.dp), tint = colors.onSurfaceVariant)
        else Box(Modifier.padding(top = 6.dp).size(10.dp).background(Color(Mark.of(a.colour).argb), CircleShape))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(a.anchor?.exact?.ifBlank { null } ?: a.quote, color = colors.onSurface, maxLines = 5, overflow = TextOverflow.Ellipsis)
            if (a.note.isNotBlank()) Text(a.note, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
            if (a.placement == Placement.UNPLACED) Text("Not found in this copy of the book", color = colors.error, style = MaterialTheme.typography.labelSmall)
            if (under != null) Text(under, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
