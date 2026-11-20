package com.eumeter.euview

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuListBar
import com.eumeter.look.EuSort
import com.eumeter.look.EuSortKey
import com.eumeter.look.EuTopBar
import com.eumeter.look.rememberEuSort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The Zotero library, read-only (ZoteroData.kt): libraries → collections →
 * items → an item (its fields, all selectable; its files, which open in
 * euview; its notes; the Zotero annotations on each file, with page, text
 * and comment). Where the person is lives in [ZoteroNav].
 */
class ZoteroNav {
    var library by mutableStateOf<ZLibrary?>(null)
    /** The list shown: null = not chosen yet; [ALL] / [ZoteroRules.UNFILED] / a collection id. */
    var list by mutableStateOf<Long?>(null)
    var listName by mutableStateOf("")
    var item by mutableStateOf<ZItem?>(null)
    /** The items list's search and scroll: kept while an item (or its PDF) is open, so Back lands where the person was. */
    var query by mutableStateOf("")
    var listState by mutableStateOf(LazyListState())
    /** The search across the whole library, on Zotero's first screen, and its results' scroll (kept while an item is open). */
    var search by mutableStateOf("")
    var searchState by mutableStateOf(LazyListState())
    /** There is one library: its collections ARE the first screen, so stepping out of a list leaves no extra level. */
    var singleLibrary = false

    /** Into a list (a collection, All, Unfiled): a fresh search, from its top. */
    fun openList(id: Long, name: String) { list = id; listName = name; query = ""; listState = LazyListState() }

    fun back(): Boolean = when {
        item != null -> { item = null; true }
        list != null -> { list = null; if (singleLibrary) library = null; true }
        library != null -> { library = null; true }
        else -> false
    }

    companion object { const val ALL = -2L }
}

private enum class ItemKey { TITLE, CREATOR, YEAR, ADDED }
private val itemKeys = listOf(
    EuSortKey(ItemKey.TITLE, "Title"),
    EuSortKey(ItemKey.CREATOR, "Creator"),
    EuSortKey(ItemKey.YEAR, "Year", startsAscending = false),
    EuSortKey(ItemKey.ADDED, "Added", startsAscending = false),
)

@Composable
fun ZoteroScreen(setup: ZoteroSetup, nav: HomeNav, onOpen: OpenFile, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val z = nav.zot
    var source by remember(setup) { mutableStateOf<ZoteroSource?>(null) }
    var failed by remember(setup) { mutableStateOf<String?>(null) }
    LaunchedEffect(setup) {
        withContext(Dispatchers.IO) {
            runCatching { Zotero.open(ctx, setup) }.onSuccess { source = it }.onFailure { failed = it.message ?: "This library can't be read." }
        }
    }
    DisposableEffect(setup) { onDispose { source?.close() } }
    val src = source
    LaunchedEffect(src) { if (src != null) z.singleLibrary = src.libraries.size == 1 }
    Column(modifier.fillMaxSize()) {
        val title = z.item?.title ?: z.list?.let { z.listName } ?: z.library?.name ?: "Zotero"
        EuTopBar(title, onBack = { nav.back() })
        when {
            failed != null -> Text(failed ?: "", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            src == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            z.item != null -> ItemPage(src, setup, z.item!!, onOpen)
            z.library != null && z.list != null -> ItemList(src, z)
            z.library != null && src.libraries.size > 1 -> CollectionList(src, z.library!!) { id, name -> z.openList(id, name) }
            // the first screen: a search across every item of every library, above the libraries (or the one library's collections)
            else -> Column(Modifier.fillMaxSize()) {
                SearchBox(z.search, { z.search = it }, "Search the whole library: titles, creators, years, tags")
                if (z.search.isNotBlank()) LibrarySearch(src, z)
                else if (src.libraries.size == 1) {
                    val lib = src.libraries.first()
                    CollectionList(src, lib) { id, name -> z.library = lib; z.openList(id, name) }
                } else LazyColumn(Modifier.fillMaxSize()) {
                    items(src.libraries) { lib -> NavRow(lib.name, "Library", onClick = { z.library = lib }) }
                }
            }
        }
    }
}

/** Every item of every library matching the first screen's search; an item opens over it, and Back returns here. */
@Composable
private fun LibrarySearch(src: ZoteroSource, z: ZoteroNav) {
    val scheme = MaterialTheme.colorScheme
    // read once per opened library, then searched in memory as the person types
    var all by remember(src) { mutableStateOf<List<Pair<ZLibrary, ZItem>>?>(null) }
    LaunchedEffect(src) {
        all = withContext(Dispatchers.IO) {
            src.libraries.flatMap { lib -> runCatching { src.items(lib.id, null) }.getOrDefault(emptyList()).map { lib to it } }
        }
    }
    val query = z.search
    val shown = remember(all, query) {
        all.orEmpty().filter { ZoteroRules.matches(it.second, query) }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.second.title })
    }
    val several = src.libraries.size > 1
    LazyColumn(Modifier.fillMaxSize(), state = z.searchState, contentPadding = PaddingValues(bottom = 24.dp)) {
        if (all == null) item { Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
        else if (shown.isEmpty()) item { Text("Nothing matches.", Modifier.padding(16.dp), color = scheme.onSurfaceVariant) }
        items(shown, key = { (lib, it) -> "${lib.id}:${it.id}" }) { (lib, it) ->
            ItemRow(it, if (several) lib.name else null) { z.item = it }
        }
    }
}

/** An item in a list: its title, and its creators and year (and its library, in a search over several). */
@Composable
private fun ItemRow(it: ZItem, library: String?, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(it.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val line = listOfNotNull(it.creators, it.year, library).filter { s -> s.isNotBlank() }.joinToString(" · ")
        if (line.isNotEmpty()) Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The search field of Zotero's lists: the hint shown while it is empty. */
@Composable
private fun SearchBox(value: String, onChange: (String) -> Unit, hint: String) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().background(scheme.surfaceVariant, RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 10.dp)) {
        if (value.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        BasicTextField(value, onChange, singleLine = true, textStyle = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface),
            cursorBrush = SolidColor(scheme.primary), modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun CollectionList(src: ZoteroSource, lib: ZLibrary, pick: (Long, String) -> Unit) {
    var cols by remember(src, lib) { mutableStateOf<List<ZCollection>?>(null) }
    LaunchedEffect(src, lib) { cols = withContext(Dispatchers.IO) { runCatching { src.collections(lib.id) }.getOrDefault(emptyList()) } }
    // the tree, depth first, each level by name (Zotero's own order)
    val rows = remember(cols) {
        val all = cols.orEmpty()
        val byParent = all.groupBy { it.parentId }
        buildList {
            fun walk(parent: Long?, depth: Int) {
                byParent[parent].orEmpty().sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }).forEach { add(it to depth); walk(it.id, depth + 1) }
            }
            walk(null, 0)
        }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { NavRow("All items", lib.name, onClick = { pick(ZoteroNav.ALL, lib.name) }) }
        if (rows.isNotEmpty()) item { NavRow("Unfiled items", "In no collection", onClick = { pick(ZoteroRules.UNFILED, "Unfiled items") }) }
        if (rows.isNotEmpty()) item { HorizontalDivider(Modifier.padding(vertical = 4.dp)) }
        items(rows, key = { it.first.id }) { (c, depth) ->
            Row(
                Modifier.fillMaxWidth().clickable { pick(c.id, c.name) }.padding(start = (16 + 20 * depth.coerceAtMost(6)).dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
            ) { Text(c.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@Composable
private fun ItemList(src: ZoteroSource, z: ZoteroNav) {
    val lib = z.library ?: return
    val list = z.list ?: return
    var items by remember(src, lib, list) { mutableStateOf<List<ZItem>?>(null) }
    LaunchedEffect(src, lib, list) {
        items = withContext(Dispatchers.IO) { runCatching { src.items(lib.id, if (list == ZoteroNav.ALL) null else list) }.getOrDefault(emptyList()) }
    }
    val sort = rememberEuSort("zotero-items", itemKeys, EuSort(ItemKey.TITLE, true))
    val query = z.query
    val shown = remember(items, sort.value, query) {
        val base = items.orEmpty().filter { ZoteroRules.matches(it, query) }
        val c: Comparator<ZItem> = when (sort.value.key) {
            ItemKey.TITLE -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.title }
            ItemKey.CREATOR -> compareBy<ZItem, String>(String.CASE_INSENSITIVE_ORDER) { it.creators }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
            ItemKey.YEAR -> compareBy<ZItem> { it.year }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
            ItemKey.ADDED -> compareBy { it.added }
        }
        base.sortedWith(if (sort.value.ascending) c else c.reversed())
    }
    val scheme = MaterialTheme.colorScheme
    LazyColumn(Modifier.fillMaxSize(), state = z.listState, contentPadding = PaddingValues(bottom = 24.dp)) {
        item { SearchBox(query, { z.query = it }, "Search titles, creators, years, tags") }
        item { EuListBar(sort.value, itemKeys, { sort.set(it) }, Modifier.padding(horizontal = 4.dp)) }
        if (items == null) item { Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
        else if (shown.isEmpty()) item { Text(if (query.isBlank()) "No items here." else "Nothing matches.", Modifier.padding(16.dp), color = scheme.onSurfaceVariant) }
        items(shown, key = { it.id }) { it -> ItemRow(it, null) { z.item = it } }
    }
}

@Composable
private fun ItemPage(src: ZoteroSource, setup: ZoteroSetup, item: ZItem, onOpen: OpenFile) {
    val ctx = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    var detail by remember(src, item) { mutableStateOf<ZDetail?>(null) }
    var missing by remember(item) { mutableStateOf<String?>(null) }
    LaunchedEffect(src, item) { detail = withContext(Dispatchers.IO) { runCatching { src.detail(item) }.getOrNull() } }
    val d = detail ?: return Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    var opening by remember { mutableStateOf<ZAttachment?>(null) }
    LaunchedEffect(opening) {
        val a = opening ?: return@LaunchedEffect
        val found = withContext(Dispatchers.IO) { Zotero.locate(ctx, setup, a) }
        opening = null
        if (found != null) onOpen(found.uri, a.contentType ?: found.mime, found.name)
        else if (a.url != null) openLinkElsewhere(ctx, a.url)
        else missing = "\"${a.title}\" isn't in the folder euview was given" + (if (a.path == null) " (a file linked from elsewhere on the computer)." else ".")
    }
    SelectionContainer {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item { Text(item.title, style = MaterialTheme.typography.titleMedium) }
            items(d.creators) { c -> FieldRow(c.name, c.value) }
            items(d.fields.filter { it.name != "title" && it.value.isNotBlank() }) { f -> FieldRow(f.name, f.value) }
            if (d.attachments.isNotEmpty()) item { SectionLabel("Files") }
            items(d.attachments, key = { "a" + it.id }) { a ->
                Column {
                    Row(Modifier.fillMaxWidth().clickable { opening = a }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(a.title, style = MaterialTheme.typography.bodyLarge, color = scheme.primary, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        a.contentType?.let { Text(it.substringAfter('/').uppercase().take(8), style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant) }
                    }
                    d.annotations[a.id]?.forEach { an -> AnnotationRow(an) }
                }
            }
            missing?.let { m -> item { Text(m, style = MaterialTheme.typography.bodySmall, color = scheme.error) } }
            if (d.notes.isNotEmpty()) item { SectionLabel("Notes") }
            items(d.notes) { n ->
                Text(n, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.fillMaxWidth().background(scheme.surfaceVariant, RoundedCornerShape(8.dp)).padding(12.dp))
            }
        }
    }
}

@Composable
private fun SectionLabel(t: String) {
    Text(t, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 14.dp))
}

@Composable
private fun FieldRow(name: String, value: String) {
    Row {
        Text(fieldLabel(name), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(110.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

/** Zotero's field names ("publicationTitle") as words ("Publication title"). */
internal fun fieldLabel(name: String): String =
    name.replace(Regex("([a-z])([A-Z])"), "$1 $2").lowercase().replaceFirstChar { it.uppercase() }.replace("Doi", "DOI").replace("Isbn", "ISBN").replace("Issn", "ISSN").replace("Url", "URL")

@Composable
private fun AnnotationRow(a: ZAnnotation) {
    val scheme = MaterialTheme.colorScheme
    val colour = a.colour?.let { runCatching { Color(android.graphics.Color.parseColor(it)) }.getOrNull() } ?: scheme.primary
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 4.dp, bottom = 4.dp)) {
        Box(Modifier.padding(top = 6.dp).size(8.dp).background(colour, CircleShape))
        Column(Modifier.padding(start = 10.dp).weight(1f)) {
            Text(listOf(a.type, if (a.page.isNotBlank()) "page ${a.page}" else "").filter { it.isNotEmpty() }.joinToString(" · "),
                style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
            if (a.text.isNotBlank()) Text(a.text, style = MaterialTheme.typography.bodyMedium)
            if (a.comment.isNotBlank()) Text(a.comment, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        }
    }
}
