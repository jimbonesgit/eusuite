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

    /** Into a list (a collection, All, Unfiled): a fresh search, from its top. */
    fun openList(id: Long, name: String) { list = id; listName = name; query = ""; listState = LazyListState() }

    fun back(): Boolean = when {
        item != null -> { item = null; true }
        list != null -> { list = null; true }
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
    Column(modifier.fillMaxSize()) {
        val title = z.item?.title ?: z.list?.let { z.listName } ?: z.library?.name ?: "Zotero"
        EuTopBar(title, onBack = { nav.back() })
        when {
            failed != null -> Text(failed ?: "", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            src == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            z.item != null -> ItemPage(src, setup, z.item!!, onOpen)
            z.library != null && z.list != null -> ItemList(src, z)
            z.library != null || src.libraries.size == 1 -> {
                val lib = z.library ?: src.libraries.first()
                CollectionList(src, lib) { id, name -> z.library = lib; z.openList(id, name) }
            }
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(src.libraries) { lib -> NavRow(lib.name, "Library", onClick = { z.library = lib }) }
            }
        }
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
        val q = query.trim()
        val base = items.orEmpty().filter { q.isEmpty() || it.title.contains(q, true) || it.creators.contains(q, true) || it.year.contains(q) }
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
        item {
            Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().background(scheme.surfaceVariant, RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 10.dp)) {
                if (query.isEmpty()) Text("Search titles, creators, years", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                BasicTextField(query, { z.query = it }, singleLine = true, textStyle = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface),
                    cursorBrush = SolidColor(scheme.primary), modifier = Modifier.fillMaxWidth())
            }
        }
        item { EuListBar(sort.value, itemKeys, { sort.set(it) }, Modifier.padding(horizontal = 4.dp)) }
        if (items == null) item { Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
        else if (shown.isEmpty()) item { Text(if (query.isBlank()) "No items here." else "Nothing matches.", Modifier.padding(16.dp), color = scheme.onSurfaceVariant) }
        items(shown, key = { it.id }) { it ->
            Column(Modifier.fillMaxWidth().clickable { z.item = it }.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text(it.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val line = listOf(it.creators, it.year).filter { s -> s.isNotBlank() }.joinToString(" · ")
                if (line.isNotEmpty()) Text(line, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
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
