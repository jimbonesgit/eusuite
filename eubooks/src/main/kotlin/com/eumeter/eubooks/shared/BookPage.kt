package com.eumeter.eubooks

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.eubooks.core.BookNames
import com.eumeter.eubooks.core.Epub
import com.eumeter.eubooks.core.Fold
import com.eumeter.eubooks.core.Kind
import com.eumeter.eubooks.core.KindleIntake
import com.eumeter.eubooks.core.KindleTransfer
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSearchField
import com.eumeter.look.EuSection
import com.eumeter.look.EuTopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A book's cover as a picture to draw: the one the person chose, else the one the book names; null when it has none. */
internal suspend fun coverOf(b: Shelved, host: BooksHost): ImageBitmap? = withContext(Dispatchers.IO) {
    Covers.get(b, host)
}

/**
 * COVERS, kept small. A cover is read out of its book once, made no larger than a shelf shows it, and held: a shelf of
 * hundreds of books then holds hundreds of small pictures, not the publishers' full ones (some are 3000 px tall, 24 MB each
 * as pixels: the project has run out of memory on big bitmaps before). The key is the book AND which picture is its
 * cover, so a cover put right replaces the old one at once.
 */
internal object Covers {
    private const val MOST = 400
    private val held = object : LinkedHashMap<String, ImageBitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, ImageBitmap>?) = size > MOST
    }

    fun key(b: Shelved) = b.id + "|" + (b.ownCover?.let { "own:${it.lastModified()}" } ?: b.cover.orEmpty())

    fun get(b: Shelved, host: BooksHost): ImageBitmap? {
        val k = key(b)
        synchronized(held) { held[k] }?.let { return it }
        val bytes = runCatching { b.ownCover?.readBytes() ?: b.cover?.let { c -> b.read?.let { r -> Epub.open(r).use { it.resource(c) } } } }.getOrNull() ?: return null
        val image = runCatching { host.decodeSmall(bytes, 520) }.getOrNull() ?: return null
        synchronized(held) { held[k] = image }
        return image
    }
}

/**
 * ABOUT THIS BOOK: what it is called and by whom (and where eubooks took that from), put right by hand; its cover; the
 * file; its Kindle highlights, brought here or sent away. Reached from a book's menu on the shelf and from the reader.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BookPage(book: Shelved, store: Store, kindle: KindleIn?, onClose: () -> Unit, onOpen: (Shelved) -> Unit, onNotes: (Shelved) -> Unit, /** Shows the shelf with only this series' books. */ onSeries: (String) -> Unit = {}) {
    val host = LocalHost.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    host.Back(true, onClose)
    // the book as it stands now: a correction made here shows here at once
    val b by produceState(book, store.stateVersion, store.libraryVersion) {
        value = withContext(Dispatchers.IO) { runCatching { store.shelf().firstOrNull { it.id == book.id } }.getOrNull() } ?: book
    }
    val cover by produceState<ImageBitmap?>(null, Covers.key(b)) { value = coverOf(b, host) }
    val details by produceState<Epub.Details?>(null, b.read) { value = withContext(Dispatchers.IO) { runCatching { b.read?.let { r -> Epub.open(r).use { it.details } } }.getOrNull() } }
    val marks by produceState(0, store.notesVersion) { value = withContext(Dispatchers.IO) { runCatching { store.notes(b.id).count { it.kind != Kind.BOOKMARK } }.getOrDefault(0) } }
    val percent by produceState<Int?>(null, b.id) { value = withContext(Dispatchers.IO) { runCatching { store.myPlace(b.id)?.percent }.getOrNull() } }
    val stand = remember(store.stateVersion, percent, b.id) { store.stand(b.id, percent) }
    var editing by remember { mutableStateOf(false) }
    var bringing by remember { mutableStateOf(false) }
    var said by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().background(colors.background)) {
        EuTopBar("About this book", onBack = onClose)
        SelectionContainer {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row {
                    Box(Modifier.width(132.dp).aspectRatio(2f / 3f).background(colors.surfaceVariant, MaterialTheme.shapes.small), Alignment.Center) {
                        val c = cover
                        if (c != null) Image(c, contentDescription = "Cover", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        else PlainCover(b)
                    }
                    Spacer(Modifier.width(16.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(b.title, color = colors.onBackground, style = MaterialTheme.typography.titleLarge)
                        Text(if (b.authors.isEmpty()) "No author named" else b.authors.joinToString(", "), color = colors.onSurfaceVariant)
                        // where the title came from, said plainly: a wrong one is seen for what it is
                        // the series the book says it is part of: a press shows the shelf with that series alone, in its order
                        if (b.series.isNotEmpty()) Text((if (b.seriesIndex.isNotEmpty()) "Book ${b.seriesIndex} of the series " else "Of the series ") + b.series + ". Show the series",
                            Modifier.clickable { onSeries(b.series) }, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline)
                        Text("Title " + b.from.words + (if (b.from != BookNames.From.BOOK && b.said.isNotBlank() && b.said != b.title) " (there it says only “${b.said}”)" else "") + ".",
                            color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        // how it stands, said only when there is something to say: never "0%"
                        when (stand) {
                            com.eumeter.eubooks.core.Reading.Stand.READ -> Text("Read.", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                            com.eumeter.eubooks.core.Reading.Stand.READING -> Text("Being read" + ((percent ?: 0).takeIf { it > 0 }?.let { ", $it% through." } ?: "."), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                            else -> {}
                        }
                        Spacer(Modifier.height(4.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (b.trouble == null) FilledTonalButton(onClick = { onOpen(b) }) { EuLabel("Open") }
                            TextButton(onClick = { editing = true }) { EuLabel("Edit details") }
                            TextButton(onClick = { store.markRead(listOf(b.id), stand != com.eumeter.eubooks.core.Reading.Stand.READ) }) { EuLabel(if (stand == com.eumeter.eubooks.core.Reading.Stand.READ) "Mark as unread" else "Mark as read") }
                            if (stand == com.eumeter.eubooks.core.Reading.Stand.READING) TextButton(onClick = { store.notReading(b.id) }) { EuLabel("Not reading this") }
                        }
                    }
                }
                said?.let { Text(it, color = colors.onSurface) }
                b.trouble?.let { Text(it, color = colors.error) }

                EuSection("Cover", if (b.ownCover != null) "A picture you chose, kept on this device." else if (b.cover == null) "This book names no cover and has no picture on its first page." else null)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        host.chooseFiles("cover:" + b.id) { files -> scope.launch {
                            val ok = withContext(Dispatchers.IO) { runCatching { files.firstOrNull()?.second?.invoke()?.use { it.readBytes() }?.let { store.chooseOwnCover(b, it) } }.getOrNull() }
                            said = if (ok == true) null else "That file is not a picture eubooks can show (JPEG, PNG, GIF, WebP)."
                        } }
                    }) { EuLabel("Choose a picture") }
                    if (store.stateOf(b.id)[com.eumeter.eubooks.core.BookState.COVER]?.value?.isNotEmpty() == true)
                        TextButton(onClick = { store.chooseCover(b, null) }) { EuLabel("The book's own cover") }
                }

                EuSection("Highlights and notes")
                Text(if (marks == 0) "None yet." else if (marks == 1) "1 highlight or note" else "$marks highlights and notes", color = colors.onSurface)
                if (marks > 0) TextButton(onClick = { onNotes(b) }) { EuLabel("See them") }
                if (kindle != null) {
                    for (s in kindle.inBook(b.id)) {
                        val c = kindle.counts(s)
                        Text("From Kindle, “${s.incoming.book.title}”: ${c.sentence}" + (s.evidence?.let { " Known by its words: ${it.words}." } ?: ""), color = colors.onSurface)
                        var parting by remember(s.incoming.key) { mutableStateOf(false) }
                        TextButton(onClick = { parting = true }) { EuLabel("Not my copy") }
                        if (parting) NotMyCopy(s, kindle) { parting = false }
                    }
                    val waiting = kindle.waiting()
                    if (waiting.isNotEmpty()) {
                        Text((if (waiting.size == 1) "1 Kindle book has" else "${waiting.size} Kindle books have") + " highlights that are in no book yet.", color = colors.onSurfaceVariant)
                        FilledTonalButton(onClick = { bringing = true }) { EuLabel("Bring waiting highlights here") }
                    }
                }

                // an earlier file of this book, whose highlights and place are found in this one: said, and taken back where it is wrong
                val earlier = remember(store.stateVersion, store.notesVersion, b.id) { runCatching { store.earlier(b.id) }.getOrDefault(emptyList()) }
                if (earlier.isNotEmpty()) {
                    EuSection("The same book in another file")
                    for (e in earlier) {
                        Text("“${e.title}” (${e.file.name}) was this book before its file changed. What you highlighted and where you were are found here by their words.", color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { store.notSame(e, b.id) }) { EuLabel("It is another book") }
                    }
                }
                // an older file of it that still lies in the library, put out of sight by the newer one: said, and it can go
                val older = remember(store.libraryVersion, b.id) { store.older(b.id) }
                for (f in older) {
                    Text("Its older file, ${f.name}, is still in your library. This newer one took its place on another device, so the shelf shows this one.", color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = { scope.launch { if (!withContext(Dispatchers.IO) { store.removeOlder(f) }) said = "${f.name} couldn't be removed." } }) { EuLabel(if (host.pointer) "Put the older file in the wastebasket" else "Delete the older file") }
                }

                EuSection("The file")
                val d = details
                for ((name, value) in listOfNotNull(
                    "Kind" to b.kind.label, "File" to b.file.name, "Kept in" to b.file.parent.orEmpty(),
                    d?.subtitle?.ifBlank { null }?.let { "Subtitle" to it }, d?.publisher?.ifBlank { null }?.let { "Publisher" to it },
                    d?.date?.ifBlank { null }?.let { "Date" to it }, d?.language?.ifBlank { null }?.let { "Language" to it })) {
                    Row { Text("$name  ", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium); Text(value, color = colors.onSurface, style = MaterialTheme.typography.bodyMedium) }
                }
                d?.description?.ifBlank { null }?.let { Text(it, color = colors.onSurface, style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }

    if (editing) EditDetails(b, onDismiss = { editing = false }) { t, a -> editing = false; store.rename(b, t, a) }
    if (bringing && kindle != null) KindlePicker(kindle.waiting(), onDismiss = { bringing = false }) { s ->
        bringing = false
        kindle.pair(s, b.id)
    }
}

/** The family's quiet cover for a book with none: its title and author, in words. */
@Composable
internal fun PlainCover(b: Shelved) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().padding(10.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Text(b.title, color = colors.onSurface, textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 5, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
        if (b.authors.isNotEmpty()) { Spacer(Modifier.height(6.dp)); Text(b.authors.joinToString(", "), color = colors.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall) }
    }
}

/** Title and authors by hand. What is typed here is the person's: no later reading of the file changes it. */
@Composable
internal fun EditDetails(b: Shelved, onDismiss: () -> Unit, onKeep: (String, List<String>) -> Unit) {
    var title by remember(b.id) { mutableStateOf(b.title) }
    var authors by remember(b.id) { mutableStateOf(b.authors.joinToString("; ")) }
    val colors = MaterialTheme.colorScheme
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text("Edit details") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), label = { Text("Title") })
                OutlinedTextField(authors, { authors = it }, Modifier.fillMaxWidth(), label = { Text("Authors") }, supportingText = { Text("Several: with ; between them") })
                if (b.readTitle != title || b.readAuthors.joinToString("; ") != authors)
                    TextButton(onClick = { title = b.readTitle; authors = b.readAuthors.joinToString("; ") }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) { EuLabel("As eubooks read them from the book") }
                Text("What you write here stays, on all your devices, whatever the file says.", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { FilledTonalButton(onClick = { onKeep(title, authors.split(';', '\n').map { it.trim() }.filter { it.isNotEmpty() }) }) { EuLabel("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } })
}

/** One of the person's books, chosen from the shelf in their own order: "these highlights belong to this book". */
@Composable
internal fun BookPicker(title: String, books: List<Shelved>, onDismiss: () -> Unit, onPick: (Shelved) -> Unit) {
    var q by remember { mutableStateOf("") }
    val colors = MaterialTheme.colorScheme
    val words = Fold.key(q).split(' ').filter { it.isNotEmpty() }
    val shown = books.filter { b -> b.trouble == null && Fold.key(b.title + " " + b.authors.joinToString(" ") + " " + b.file.name).let { t -> words.all { it in t } } }
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                EuSearchField(q, { q = it }, Modifier.fillMaxWidth(), placeholder = "A title, an author, a file's name")
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                    items(shown, key = { it.file.path }) { b ->
                        Column(Modifier.fillMaxWidth().clickable { onPick(b) }.padding(vertical = 10.dp)) {
                            Text(b.title, color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(listOfNotNull(b.authors.joinToString(", ").ifEmpty { null }, b.file.name).joinToString(" · "), color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    if (shown.isEmpty()) item { Text(if (books.isEmpty()) "Your library has no books yet." else "No book of yours has those words.", Modifier.padding(vertical = 12.dp), color = colors.onSurfaceVariant) }
                }
            }
        },
        confirmButton = {}, dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } })
}

/** One of the Kindle books whose highlights are in no book yet. */
@Composable
internal fun KindlePicker(waiting: List<KindleTransfer.Status>, onDismiss: () -> Unit, onPick: (KindleTransfer.Status) -> Unit) {
    val colors = MaterialTheme.colorScheme
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text("Which highlights are this book's?") },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                items(waiting, key = { it.incoming.key }) { s ->
                    val k = s.incoming.book
                    Column(Modifier.fillMaxWidth().clickable { onPick(s) }.padding(vertical = 10.dp)) {
                        Text(k.title.ifBlank { "A book without a title" }, color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(listOfNotNull(k.author.ifBlank { null }, KindleIntake.plural(k.clips.count { it.kind == Kind.HIGHLIGHT }, "highlight")).joinToString(" · "), color = colors.onSurfaceVariant, maxLines = 1, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        },
        confirmButton = {}, dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } })
}
