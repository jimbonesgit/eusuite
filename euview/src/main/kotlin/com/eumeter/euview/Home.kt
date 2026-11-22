package com.eumeter.euview

import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuListBar
import com.eumeter.look.EuSort
import com.eumeter.look.EuSortKey
import com.eumeter.look.EuSorts
import com.eumeter.look.EuTopBar
import com.eumeter.look.rememberEuListView
import com.eumeter.look.rememberEuSort
import com.eumeter.ui.files.FileKind
import com.eumeter.ui.files.FileKinds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * EUVIEW'S START SCREEN (Jim: "it's so bare when you open it fresh"):
 * the files opened lately, with small pictures of them; the folders the
 * person added through the system's folder picker; and "Open a file". Orders and views are the family's (EuListControls,
 * FAMILY_UI §12), remembered on this phone.
 *
 * Where the person is (a folder's path) lives in [HomeNav],
 * held by the activity, so coming back from a file returns to the same place.
 */
class HomeNav {
    /** The added folder open, and the path walked into it (doc id, name). */
    var place by mutableStateOf<Place?>(null)
    var path by mutableStateOf<List<Pair<String, String>>>(emptyList())

    /** One step back inside the start screen; false when already at its top. */
    fun back(): Boolean = when {
        place != null && path.isNotEmpty() -> { path = path.dropLast(1); true }
        place != null -> { place = null; true }
        else -> false
    }

    val atTop: Boolean get() = place == null
}

/** How a file is opened from here: its link, its kind as known, its name. */
typealias OpenFile = (uri: Uri, mime: String?, name: String) -> Unit

/** A picture opened from a folder, with the folder's other pictures in the order shown, to swipe through. */
typealias OpenAlbum = (pictures: List<DocEntry>, index: Int) -> Unit

private enum class RecentKey { OPENED, NAME, KIND }
private val recentKeys = listOf(
    EuSortKey(RecentKey.OPENED, "Opened", startsAscending = false),
    EuSortKey(RecentKey.NAME, "Name"),
    EuSortKey(RecentKey.KIND, "Kind"),
)

@Composable
fun StartScreen(
    library: Library,
    nav: HomeNav,
    onOpen: OpenFile,
    onPickFile: () -> Unit,
    onAddFolder: () -> Unit,
    gear: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    onOpenAlbum: OpenAlbum = { list, i -> list.getOrNull(i)?.let { onOpen(it.uri, it.mime, it.name) } },
    /** How far a recent file was read ("p. 42 of 310", "37%"), shown on its row; null when not known. */
    progress: (Recent) -> String? = { null },
) {
    val place = nav.place
    when {
        place != null -> FolderScreen(place, nav, library, onOpen, onOpenAlbum, modifier)
        else -> HomeList(library, nav, onOpen, onPickFile, onAddFolder, gear, modifier, progress)
    }
}

@Composable
private fun HomeList(
    library: Library,
    nav: HomeNav,
    onOpen: OpenFile,
    onPickFile: () -> Unit,
    onAddFolder: () -> Unit,
    gear: @Composable () -> Unit,
    modifier: Modifier,
    progress: (Recent) -> String?,
) {
    val scheme = MaterialTheme.colorScheme
    val sort = rememberEuSort("recents", recentKeys, EuSort(RecentKey.OPENED, false))
    val listView = rememberEuListView("recents", defaultList = false)
    // SEARCH the recents by name (60 of them is a long scroll): the field shows once there is something to search
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val recents = remember(library.recents, sort.value, query) { sortRecents(LibraryRules.search(library.recents, query), sort.value) }
    Column(modifier.fillMaxSize()) {
        EuTopBar("euview", onBack = null) { gear() }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                FilledTonalButton(onClick = onPickFile, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) { EuLabel("Open a file") }
            }
            // ── recent ──
            item { SectionHead("Recent") }
            if (library.recents.size > 6 || query.isNotEmpty()) item {
                androidx.compose.material3.OutlinedTextField(
                    value = query, onValueChange = { query = it.replace("\n", "") }, singleLine = true,
                    placeholder = { Text("Search recent files") },
                    leadingIcon = { Icon(EuIcons.Search, contentDescription = null) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(EuIcons.Close, contentDescription = "Clear the search") } },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            if (recents.isEmpty()) item {
                Text(
                    if (query.isNotBlank()) "No recent file is called that. “Open a file” above reaches the rest of the phone."
                    else if (library.keepRecents) "Files you open appear here." else "Recent files are off (Settings).",
                    style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            } else {
                item {
                    EuListBar(sort.value, recentKeys, { sort.set(it) }, Modifier.padding(horizontal = 4.dp),
                        listView = listView.value, onListView = { listView.set(it) })
                }
                tiles(recents, listView.value, key = { it.uri }) { r ->
                    FileCell(
                        name = r.name, mime = r.mime, picture = r.thumb?.let { java.io.File(it) },
                        // a file lent for one look says where to ask for it again, instead of failing on the tap (U124)
                        sub = LibraryRules.lentLabel(r) ?: listOfNotNull(relativeTime(r.openedAt), progress(r)).joinToString(" · "), list = listView.value,
                        // a tile has room for one quiet line: how far it was read, when known (the grid is the default view)
                        gridSub = if (r.lent) "Lent for one look" else progress(r),
                        onClick = { onOpen(Uri.parse(r.uri), r.mime, r.name) },
                        menu = listOf("Remove from recents" to { library.forget(r) }),
                    )
                }
            }
            // ── places ──
            item { SectionHead("Places", top = 20.dp) }
            // an empty section says what it is for (the next step is the button under it)
            if (library.places.isEmpty()) item {
                Text("Add a folder to browse it here, and to swipe through its pictures.", style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }
            items(library.places, key = { "p" + it.uri }) { p ->
                NavRow(p.name, "Folder", onClick = { nav.place = p; nav.path = emptyList() },
                    menu = listOf("Remove from places" to { library.removePlace(p) }))
            }
            item {
                OutlinedButton(onClick = onAddFolder, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { EuLabel("Add a folder") }
            }
        }
    }
}

private fun sortRecents(list: List<Recent>, s: EuSort<RecentKey>): List<Recent> {
    val c: Comparator<Recent> = when (s.key) {
        RecentKey.OPENED -> compareBy { it.openedAt }
        RecentKey.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        RecentKey.KIND -> compareBy<Recent> { FileKinds.of(it.name, it.mime).label }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
    }
    return list.sortedWith(if (s.ascending) c else c.reversed())
}

// ── an added folder ─────────────────────────────────────────────────────

private enum class FolderKey { NAME, MODIFIED, SIZE, KIND }
private val folderKeys = listOf(
    EuSortKey(FolderKey.NAME, "Name"),
    EuSortKey(FolderKey.MODIFIED, "Modified", startsAscending = false),
    EuSortKey(FolderKey.SIZE, "Size", startsAscending = false),
    EuSortKey(FolderKey.KIND, "Kind"),
)

@Composable
private fun FolderScreen(place: Place, nav: HomeNav, library: Library, onOpen: OpenFile, onOpenAlbum: OpenAlbum, modifier: Modifier) {
    val ctx = LocalContext.current
    val tree = remember(place) { Uri.parse(place.uri) }
    val here = nav.path.lastOrNull()
    val docId = here?.first ?: remember(tree) { runCatching { Tree.rootId(tree) }.getOrDefault("") }
    var entries by remember(place, docId) { mutableStateOf<List<DocEntry>?>(null) }
    /** The folder could not be read at all (its grant gone, or it was moved or deleted): not the same as empty. */
    var unreadable by remember(place, docId) { mutableStateOf(false) }
    LaunchedEffect(place, docId) {
        val got = withContext(Dispatchers.IO) { Tree.list(ctx, tree, docId) }
        unreadable = got == null
        entries = got.orEmpty()
    }
    val sort = rememberEuSort("folder", folderKeys, EuSort(FolderKey.NAME, true))
    val listView = rememberEuListView("folder", defaultList = true)
    val shown = remember(entries, sort.value) { entries?.let { sortEntries(it, sort.value) } }
    // the folder's pictures, in the order shown: a picture opens with them, to swipe to the next
    val pictures = remember(shown) { shown.orEmpty().filter { !it.isDir && FileKinds.of(it.name, it.mime) == FileKind.IMAGE } }
    Column(modifier.fillMaxSize()) {
        EuTopBar(here?.second ?: place.name, onBack = { nav.back() })
        when {
            // being read (a big folder on a slow card takes a moment): said with the family's spinner, not a blank page
            shown == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { androidx.compose.material3.CircularProgressIndicator() }
            // said plainly, with the way out on the spot (removing a place is otherwise the row's ⋮ on the start screen)
            unreadable -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "euview can no longer read this folder: it was moved or deleted, or its permission was taken back. Remove it from Places and add it again.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FilledTonalButton(onClick = { library.removePlace(place); nav.place = null; nav.path = emptyList() }) { EuLabel("Remove from places") }
            }
            shown.isEmpty() -> Text("This folder is empty.", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                item {
                    EuListBar(sort.value, folderKeys, { sort.set(it) }, Modifier.padding(horizontal = 4.dp),
                        listView = listView.value, onListView = { listView.set(it) })
                }
                tiles(shown, listView.value, key = { it.docId }) { e ->
                    FileCell(
                        name = e.name, mime = if (e.isDir) null else e.mime, folder = e.isDir,
                        picture = if (!e.isDir && FileKinds.of(e.name, e.mime).let { it == FileKind.IMAGE || it == FileKind.VIDEO }) e.uri else null,
                        sub = if (e.isDir) "Folder" else listOfNotNull(e.size?.let(::sizeLabel), e.modified?.let(::relativeTime)).joinToString(" · "),
                        list = listView.value,
                        onClick = {
                            val inAlbum = pictures.indexOf(e)
                            when {
                                e.isDir -> nav.path = nav.path + (e.docId to e.name)
                                inAlbum >= 0 && pictures.size > 1 -> onOpenAlbum(pictures, inAlbum)
                                else -> onOpen(e.uri, e.mime, e.name)
                            }
                        },
                    )
                }
            }
        }
    }
}

private fun sortEntries(list: List<DocEntry>, s: EuSort<FolderKey>): List<DocEntry> {
    val c: Comparator<DocEntry> = when (s.key) {
        FolderKey.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        FolderKey.MODIFIED -> compareBy { it.modified ?: 0L }
        FolderKey.SIZE -> compareBy { it.size ?: 0L }
        FolderKey.KIND -> compareBy<DocEntry> { FileKinds.of(it.name, it.mime).label }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
    }
    // folders always first, then the chosen order
    return list.sortedWith(compareBy<DocEntry> { !it.isDir }.then(if (s.ascending) c else c.reversed()))
}

// ── the shared parts of these lists ────────────────────────────────────

@Composable
internal fun SectionHead(title: String, top: androidx.compose.ui.unit.Dp = 4.dp) {
    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = top, bottom = 4.dp))
}

/**
 * [items] as a grid of tiles or a list of rows, inside a LazyColumn: the grid's rows are chunked by
 * the width, about 112 dp a tile.
 */
internal fun <T> LazyListScope.tiles(items: List<T>, list: Boolean, key: (T) -> Any, cell: @Composable (T) -> Unit) {
    if (list) items(items, key = { key(it) }) { cell(it) }
    else item(key = "grid") {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
            val cols = (maxWidth / 112.dp).toInt().coerceAtLeast(2)
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items.chunked(cols).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { Box(Modifier.weight(1f)) { cell(it) } }
                        repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

/** A file as a tile (picture or kind above its name) or a row (small picture, name, line under). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FileCell(
    name: String,
    mime: String?,
    picture: Any?,
    sub: String,
    list: Boolean,
    onClick: () -> Unit,
    folder: Boolean = false,
    menu: List<Pair<String, () -> Unit>> = emptyList(),
    /** The one quiet line a tile shows under its name (a list row shows [sub]). */
    gridSub: String? = null,
) {
    val scheme = MaterialTheme.colorScheme
    var showMenu by remember { mutableStateOf(false) }
    // a hold opens the menu (a tile's way in, FAMILY_UI §11); TalkBack offers the same acts as actions
    val click = Modifier.combinedClickable(onClick = onClick, onLongClick = if (menu.isEmpty()) null else ({ showMenu = true }),
        onLongClickLabel = if (menu.isEmpty()) null else "Options").menuActions(menu)
    Box {
        if (list) Row(click.fillMaxWidth().padding(start = 16.dp, end = if (menu.isEmpty()) 16.dp else 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Thumb(name, mime, picture, folder, Modifier.size(44.dp))
            Column(Modifier.padding(start = 14.dp).weight(1f)) {
                Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            // rows in a list keep their ⋮ (FAMILY_UI §11): "Remove from recents" is found without knowing to hold
            if (menu.isNotEmpty()) IconButton(onClick = { showMenu = true }) {
                Icon(EuIcons.More, contentDescription = "More", tint = scheme.onSurfaceVariant)
            }
        } else Column(click.fillMaxWidth()) {
            Thumb(name, mime, picture, folder, Modifier.fillMaxWidth().aspectRatio(0.8f))
            // a tile's acts are in sight too (a small ⋮ beside its name): the hold is a shortcut, never the only way (F5)
            if (menu.isEmpty()) Text(name, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            else Row(verticalAlignment = Alignment.Top) {
                Text(name, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(top = 4.dp))
                IconButton(onClick = { showMenu = true }, modifier = Modifier.size(32.dp)) {
                    Icon(EuIcons.More, contentDescription = "More for $name", tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                }
            }
            if (!gridSub.isNullOrEmpty()) Text(gridSub, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        DropdownMenu(showMenu, onDismissRequest = { showMenu = false }) {
            menu.forEach { (label, act) -> DropdownMenuItem(text = { EuLabel(label) }, onClick = { showMenu = false; act() }) }
        }
    }
}

/** A small picture of a file: its thumbnail when there is one, else its kind in words. */
@Composable
private fun Thumb(name: String, mime: String?, picture: Any?, folder: Boolean, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(6.dp)
    Box(modifier.clip(shape).background(scheme.surfaceVariant), contentAlignment = Alignment.Center) {
        val label = if (folder) "Folder" else FileKinds.extensionOf(name).uppercase().ifEmpty { FileKinds.of(name, mime).label }
        Text(label.take(6), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
        if (picture != null) {
            val ctx = LocalContext.current
            AsyncImage(
                model = remember(picture) { ImageRequest.Builder(ctx).data(picture).size(320).build() },
                contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun NavRow(title: String, sub: String, onClick: () -> Unit, menu: List<Pair<String, () -> Unit>> = emptyList()) {
    var showMenu by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = if (menu.isEmpty()) null else ({ showMenu = true }),
                onLongClickLabel = if (menu.isEmpty()) null else "Options").menuActions(menu)
                .padding(start = 16.dp, end = if (menu.isEmpty()) 16.dp else 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            // a row's ⋮ (FAMILY_UI §11): "Remove from places" is in sight, not only behind a hold
            if (menu.isNotEmpty()) IconButton(onClick = { showMenu = true }) {
                Icon(EuIcons.More, contentDescription = "More", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            } else Icon(EuIcons.Into, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(showMenu, onDismissRequest = { showMenu = false }) {
            menu.forEach { (label, act) -> DropdownMenuItem(text = { EuLabel(label) }, onClick = { showMenu = false; act() }) }
        }
    }
}

/** A row's or tile's menu, offered to TalkBack as its actions (the hold and the ⋮ are what a finger finds). */
private fun Modifier.menuActions(menu: List<Pair<String, () -> Unit>>): Modifier =
    if (menu.isEmpty()) this else semantics {
        customActions = menu.map { (label, act) -> CustomAccessibilityAction(label) { act(); true } }
    }

internal fun sizeLabel(b: Long): String = when {
    b < 1024 -> "$b B"
    b < 1024 * 1024 -> "${b / 1024} KB"
    b < 1024L * 1024 * 1024 -> String.format("%.1f MB", b / 1048576.0)
    else -> String.format("%.1f GB", b / 1073741824.0)
}

internal fun relativeTime(at: Long): String =
    // the clock hidden (eu-look EuClock): under a day, how long ago is the hour; "today" stands for it
    if (com.eumeter.look.EuClock.hidden && System.currentTimeMillis() - at < android.text.format.DateUtils.DAY_IN_MILLIS) "today" else
    android.text.format.DateUtils.getRelativeTimeSpanString(at, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS).toString()
