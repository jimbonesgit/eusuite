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

/** eubooks: the library, and a book open over it. */
@Composable
fun BooksApp(store: Store, kindle: KindleIn = run { val h = LocalHost.current; remember { KindleIn(store, h) } }, startOnKindle: Boolean = false) {
    val host = LocalHost.current
    var open by remember { mutableStateOf<Shelved?>(null) }
    var onKindle by remember(startOnKindle) { mutableStateOf(startOnKindle) }
    // the door stays ready: on the desktop eubooks looks in its places by itself while it is open
    if (host.doorDir != null) LaunchedEffect(kindle) {
        while (true) { runCatching { kindle.look() }; kotlinx.coroutines.delay(4000) }
    }
    // a book came into the library: whatever Kindle highlights were waiting for it go in
    LaunchedEffect(store.libraryVersion) { if (kindle.transfer.dir.isDirectory) runCatching { kindle.refresh() } }
    val o = open
    com.eumeter.look.EuPageArrive(o ?: onKindle, if (o != null) 2 else if (onKindle) 1 else 0) { when {
        o != null -> ReaderScreen(o, store, onClose = { open = null })
        onKindle -> KindleScreen(store, kindle, onClose = { onKindle = false }, onOpen = { open = it })
        else -> LibraryScreen(store, onOpen = { open = it }, onKindle = { onKindle = true }, kindle = kindle)
    } }
}

@Composable
fun LibraryScreen(store: Store, onOpen: (Shelved) -> Unit, onKindle: () -> Unit = {}, kindle: KindleIn? = null) {
    val host = LocalHost.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    var version by remember { mutableIntStateOf(0) }
    var said by remember { mutableStateOf<String?>(null) }
    val shelf by produceState<List<Shelved>?>(null, version, store.libraryVersion) { value = withContext(Dispatchers.IO) { runCatching { store.shelf() }.getOrDefault(emptyList()) } }

    Column(Modifier.fillMaxSize().background(colors.background)) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("eubooks", style = MaterialTheme.typography.titleLarge, color = colors.onBackground, modifier = Modifier.weight(1f))
            if (kindle != null) {
                val toSee = kindle.toSee
                androidx.compose.material3.TextButton(onClick = onKindle) {
                    Text(if (store.kindleWays.isEmpty()) "Bring your Kindle" else if (toSee > 0) "Kindle · $toSee to confirm" else "Kindle")
                }
                Spacer(Modifier.width(4.dp))
            }
            FilledTonalButton(onClick = {
                host.chooseBooks { chosen ->
                    scope.launch {
                        val words = withContext(Dispatchers.IO) { chosen.map { (name, input) -> runCatching { store.add(name, input) }.getOrElse { "$name: ${it.message}" } } }
                        said = words.joinToString("\n"); version++
                    }
                }
            }) { Text("Add books") }
        }
        said?.let { s ->
            Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clickable { said = null }, shape = MaterialTheme.shapes.medium, tonalElevation = 2.dp) {
                SelectionContainer { Text(s, Modifier.padding(12.dp), color = colors.onSurface) }
            }
        }
        // what came through the Kindle door (a drop, a look in its folders): a tap shows the rest
        if (kindle != null && kindle.said.isNotEmpty()) {
            Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clickable(onClick = onKindle), shape = MaterialTheme.shapes.medium, tonalElevation = 2.dp) {
                Text(kindle.said.first() + if (kindle.said.size > 1) "  (+${kindle.said.size - 1})" else "", Modifier.padding(12.dp), color = colors.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
        val books = shelf
        when {
            books == null -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            books.isEmpty() -> Box(Modifier.fillMaxSize().padding(32.dp), Alignment.Center) {
                SelectionContainer {
                    Text("Your books will be here.\n\nAdd EPUB books with “Add books”, or put them in\n${host.libraryDir.path}",
                        color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
                }
            }
            else -> LazyVerticalGrid(GridCells.Adaptive(132.dp), Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                items(books, key = { it.file.path }) { b -> BookTile(b, store) { onOpen(b) } }
            }
        }
    }
}

@Composable
private fun BookTile(b: Shelved, store: Store, onOpen: () -> Unit) {
    val host = LocalHost.current
    val colors = MaterialTheme.colorScheme
    val cover by produceState<ImageBitmap?>(null, b.file) {
        value = withContext(Dispatchers.IO) { b.cover?.let { c -> runCatching { Epub.open(b.file).use { it.resource(c) } }.getOrNull()?.let { host.decodeImage(it) } } }
    }
    val percent by produceState<Int?>(null, b.id) { value = withContext(Dispatchers.IO) { store.myPlace(b.id)?.percent } }
    Column(Modifier.clickable(onClick = onOpen)) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).background(colors.surfaceVariant, MaterialTheme.shapes.small), Alignment.Center) {
            val c = cover
            if (c != null) Image(c, contentDescription = b.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Text(b.title, Modifier.padding(10.dp), color = colors.onSurface, textAlign = TextAlign.Center, maxLines = 5, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(6.dp))
        Text(b.title, color = colors.onBackground, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
        if (b.authors.isNotEmpty()) Text(b.authors.joinToString(", "), color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
        percent?.let { Text("$it%", color = colors.primary, style = MaterialTheme.typography.labelSmall) }
    }
}
