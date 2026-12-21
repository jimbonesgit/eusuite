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
import com.eumeter.eubooks.core.Fold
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

/** A book to open, and where: null = where this device was. [notes]: on its list of highlights. */
private class Opening(val book: Shelved, val at: Pair<Int, Int>? = null, val notes: Boolean = false)

/** eubooks: the library, and a book open over it. */
@Composable
fun BooksApp(store: Store, kindle: KindleIn = run { val h = LocalHost.current; remember { KindleIn(store, h) } }, startOnKindle: Boolean = false) {
    val host = LocalHost.current
    var open by remember { mutableStateOf<Opening?>(null) }
    var onKindle by remember(startOnKindle) { mutableStateOf(startOnKindle) }
    var onSettings by remember { mutableStateOf(false) }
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
    val o = open
    val page = when { o != null -> "book"; onKindle -> "kindle"; onSettings -> "settings"; else -> "library" }
    com.eumeter.look.EuPageArrive(page, when (page) { "book" -> 3; "kindle" -> 2; "settings" -> 1; else -> 0 }) { when {
        o != null -> ReaderScreen(o.book, store, at = o.at, onNotes = o.notes, onClose = { open = null })
        onKindle -> KindleScreen(store, kindle, onClose = { onKindle = false }, onOpen = { open = Opening(it) })
        onSettings -> BooksSettings(store, settings, onClose = { onSettings = false }, onKindle = { onKindle = true })
        else -> LibraryScreen(store, onOpen = { open = Opening(it) }, onKindle = { onKindle = true }, kindle = kindle,
            query = query, onQuery = { query = it },
            onOpenAt = { b, c, p -> open = Opening(b, c to p) }, onNotes = { open = Opening(it, notes = true) },
            onSettings = { onSettings = true })
    } }
}

private class Shelf(val books: List<Shelved>, val read: Map<String, Place>)

@Composable
fun LibraryScreen(
    store: Store, onOpen: (Shelved) -> Unit, onKindle: () -> Unit = {}, kindle: KindleIn? = null,
    query: String? = null, onQuery: (String?) -> Unit = {},
    onOpenAt: (Shelved, Int, Int) -> Unit = { b, _, _ -> onOpen(b) }, onNotes: (Shelved) -> Unit = onOpen, onSettings: () -> Unit = {},
) {
    val host = LocalHost.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    var version by remember { mutableIntStateOf(0) }
    var said by remember { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf<Shelved?>(null) }
    val shelf by produceState<Shelf?>(null, version, store.libraryVersion) {
        value = withContext(Dispatchers.IO) { Shelf(runCatching { store.shelf() }.getOrDefault(emptyList()), runCatching { store.myPlaces() }.getOrDefault(emptyMap())) }
    }
    fun add() = host.chooseBooks { chosen ->
        scope.launch {
            // the same door as a drop: a web page or a text may be Kindle's notes, everything else is a book
            val words = kindle?.receive(chosen)?.also { kindle.dismiss() }
                ?: withContext(Dispatchers.IO) { chosen.map { (name, input) -> runCatching { store.add(name, input) }.getOrElse { "$name: ${it.message}" } } }
            said = gathered(words).joinToString("\n"); version++
        }
    }
    // A WHOLE FOLDER at once (2026-12-21, Jim: "couldn't even get my books all in yet"): every book in it and in the
    // folders inside it, each known by what it is; what can't be read is named with why. Kindle's notes stay the Kindle door's.
    fun addFolder() = host.chooseFolder { folder ->
        if (folder == null) return@chooseFolder
        scope.launch {
            said = "Looking in ${folder.label}…"; version++
            val words = withContext(Dispatchers.IO) {
                val found = folder.files(depth = 8, limit = 20_000).filter { com.eumeter.eubooks.core.BookFiles.named(it.name) }
                if (found.isEmpty()) listOf("No books in ${folder.label}: ${com.eumeter.eubooks.core.BookFiles.WORDS} are taken.")
                else found.map { f -> runCatching { store.add(f.name, f.open) }.getOrElse { "${f.name}: ${it.message}" } }
            }
            said = gathered(words).joinToString("\n"); version++
        }
    }
    host.Back(query != null) { onQuery(null) }

    Column(Modifier.fillMaxSize().background(colors.background)) {
        EuTopBar("eubooks", onBack = null) {
            if (kindle != null) {
                val toSee = kindle.toSee
                // in words until the Kindle has been brought, then only when something waits for the person; always in the gear
                if (store.kindleWays.isEmpty() && shelf?.books?.isEmpty() == false) TextButton(onClick = onKindle) { EuLabel("Bring your Kindle") }
                else if (toSee > 0) TextButton(onClick = onKindle) { EuLabel("Kindle · $toSee to confirm") }
            }
            EuIconAction(EuIcons.Add, "Add books", onClick = { add() })
            EuIconAction(EuIcons.Search, "Search your books", onClick = { onQuery(if (query == null) "" else null) })
            EuGearMenu(onOpenSettings = onSettings) {
                Choice("Order", ShelfOrder.entries.map { it.label }, store.order.ordinal) { store.chooseOrder(ShelfOrder.entries[it]) }
                Choice("Theme", EuThemeChoice.entries.map { it.label(host.device) }, EuTheme.choice.ordinal) { EuTheme.set(EuThemeChoice.entries[it]) }
                Action("Add a folder of books") { addFolder() }
                if (kindle != null) Action("Bring your Kindle") { onKindle() }
            }
        }
        if (query != null) {
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { if (query.isEmpty()) runCatching { focus.requestFocus() } }
            OutlinedTextField(query, { onQuery(it) }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).focusRequester(focus), singleLine = true,
                placeholder = { EuLabel("A title, an author, words you highlighted") }, leadingIcon = { Icon(EuIcons.Search, null) },
                trailingIcon = { EuIconAction(EuIcons.Close, "Close the search", onClick = { onQuery(null) }) })
        }
        said?.let { s ->
            Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clickable { said = null }, shape = MaterialTheme.shapes.medium, tonalElevation = 2.dp) {
                SelectionContainer { Text(s, Modifier.padding(12.dp), color = colors.onSurface) }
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
        val books = sh?.let { s -> store.inOrder(s.books, s.read).filter { b -> val t = Fold.key(b.title + " " + b.authors.joinToString(" ")); words.all { it in t } } }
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
            else -> LazyVerticalGrid(GridCells.Adaptive(132.dp), Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                // the way straight back into the book being read
                val now = sh.read.filterKeys { id -> sh.books.any { it.id == id } }.values.maxByOrNull { it.at }
                if (words.isEmpty() && now != null && now.percent < 100) item(key = "now", span = { GridItemSpan(maxLineSpan) }) {
                    val b = sh.books.first { it.id == now.book }
                    Surface(Modifier.fillMaxWidth().clickable { onOpen(b) }, shape = MaterialTheme.shapes.medium, tonalElevation = 2.dp) {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Go on reading", color = colors.primary, style = MaterialTheme.typography.labelLarge)
                                Text(b.title, color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            Spacer(Modifier.width(12.dp))
                            Text("${now.percent}%", color = colors.onSurfaceVariant)
                        }
                    }
                }
                items(books, key = { it.file.path }) { b ->
                    BookTile(b, sh.read[b.id]?.percent, onOpen = { if (b.trouble != null) said = "${b.title}: ${b.trouble}" else onOpen(b) }, onNotes = { onNotes(b) }, onStart = { onOpenAt(b, 0, 0) }, onRemove = { removing = b })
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookTile(b: Shelved, percent: Int?, onOpen: () -> Unit, onNotes: () -> Unit, onStart: () -> Unit, onRemove: () -> Unit) {
    val host = LocalHost.current
    val colors = MaterialTheme.colorScheme
    val cover by produceState<ImageBitmap?>(null, b.file, b.read) {
        value = withContext(Dispatchers.IO) { b.cover?.let { c -> runCatching { Epub.open(b.read!!).use { it.resource(c) } }.getOrNull()?.let { host.decodeImage(it) } } }
    }
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.combinedClickable(onClick = onOpen, onLongClick = { menu = true }).pointerInput(Unit) {
        // the mouse's right button, beside the hold
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                if (e.type == PointerEventType.Press && e.buttons.isSecondaryPressed) { e.changes.forEach { it.consume() }; menu = true }
            }
        }
    }) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).background(colors.surfaceVariant, MaterialTheme.shapes.small), Alignment.Center) {
            val c = cover
            if (c != null) Image(c, contentDescription = b.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Text(b.title, Modifier.padding(10.dp), color = colors.onSurface, textAlign = TextAlign.Center, maxLines = 5, overflow = TextOverflow.Ellipsis)
            if (b.trouble != null) Text("Can't be opened", Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(colors.errorContainer).padding(4.dp), color = colors.onErrorContainer, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall)
            DropdownMenu(menu, { menu = false }) {
                EuMenuItem(text = { EuLabel("Open") }, onClick = { menu = false; onOpen() })
                EuMenuItem(text = { EuLabel("Highlights and notes") }, onClick = { menu = false; onNotes() })
                if ((percent ?: 0) > 0) EuMenuItem(text = { EuLabel("Open at the beginning") }, onClick = { menu = false; onStart() })
                EuMenuItem(text = { EuLabel("Remove…", color = colors.error) }, onClick = { menu = false; onRemove() })
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(b.title, color = colors.onBackground, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
        if (b.authors.isNotEmpty()) Text(b.authors.joinToString(", "), color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
        percent?.let { Text(if (it >= 100) "Read" else "$it%", color = colors.primary, style = MaterialTheme.typography.labelSmall) }
    }
}

/** Several books brought in at once are one line; whatever did not come in keeps its own. */
internal fun gathered(words: List<String>): List<String> {
    val (added, other) = words.partition { it.startsWith("Added ") }
    return if (added.size < 3) words else listOf("${added.size} books added.") + other
}
