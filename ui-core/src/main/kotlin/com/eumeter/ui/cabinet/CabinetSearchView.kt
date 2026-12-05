package com.eumeter.ui.cabinet

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * THE SEARCH FIELD under a drawer's breadcrumb — one line, focused as it
 * appears, Escape/✕ closes it. Shared, so the two platforms cannot drift.
 */
@Composable
fun CabinetSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    /** A change sends the keyboard here again (Ctrl+F while the search is up). */
    focusAsks: Int = 0,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(focusAsks) { focus.requestFocus() }
    com.eumeter.look.EuOutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingIcon = {
            IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, contentDescription = "Close search") }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = {}),
        textStyle = MaterialTheme.typography.bodyLarge,
        modifier = modifier.fillMaxWidth().focusRequester(focus),
    )
}

/**
 * THE SEARCH, RUN THE WAY A PHONE CAN AFFORD (Jim, 2026-10-25: "search is
 * slow on mobile, laggy from letter tap to appearing and updating"). Every
 * keystroke used to run [CabinetSearch.run] synchronously on the main
 * thread, lower-casing the full text of every note in the record each time
 * — a note of a hundred thousand characters is a hundred thousand
 * characters per letter typed. Now: the query is read HERE (not in the
 * screen's body, so a letter recomposes this and not the whole home
 * screen), the run waits for a short pause in typing, and it happens on a
 * worker thread with the lower-cased texts cached on the entries. The last
 * result stays up while the next computes, so nothing flickers.
 */
@Composable
fun rememberCabinetSearch(
    query: String,
    entries: List<SearchEntry>,
    uses: Map<String, OpenedLedger.Use> = emptyMap(),
): CabinetSearchResult {
    var result by remember { mutableStateOf(CabinetSearchResult.NONE) }
    LaunchedEffect(query, entries, uses) {
        if (query.isBlank()) { result = CabinetSearchResult.NONE; return@LaunchedEffect }
        kotlinx.coroutines.delay(SEARCH_DEBOUNCE_MS)
        result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            CabinetSearch.run(query, entries, uses = uses)
        }
    }
    return result
}

/** The pause after a keystroke before the search runs. */
const val SEARCH_DEBOUNCE_MS = 120L

/**
 * [CabinetSearchField] bound to a hoisted [MutableState]: the field reads
 * and writes the state itself, so the composable that OWNS the state never
 * reads it and is not recomposed per letter.
 */
@Composable
fun CabinetSearchField(
    query: androidx.compose.runtime.MutableState<String>,
    onClose: () -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    CabinetSearchField(
        query = query.value,
        onQueryChange = { query.value = it },
        onClose = onClose,
        placeholder = placeholder,
        modifier = modifier,
    )
}

/**
 * [CabinetSearchResults] that runs the search itself from a hoisted query
 * state and the entries — see [rememberCabinetSearch].
 */
@Composable
fun CabinetSearchResults(
    query: androidx.compose.runtime.State<String>,
    entries: List<SearchEntry>,
    recent: List<RecentNote>,
    onOpen: (DrawerListItem) -> Unit,
    modifier: Modifier = Modifier,
    actionsFor: ((DrawerListItem) -> List<RowAction>)? = null,
    onAltOpen: ((DrawerListItem) -> Unit)? = null,
    /** Places to go when nothing is typed yet — the record's cabinets, say. */
    places: List<DrawerListItem> = emptyList(),
    /** FILES by name (eufiles' folder lists): the query → file rows. Null = no file search here. */
    files: ((String) -> List<DrawerListItem>)? = null,
    /** This device's opens by entry key ([OpenedLedger.uses]): what you use comes first. */
    uses: Map<String, OpenedLedger.Use> = emptyMap(),
) {
    val result = rememberCabinetSearch(query.value, entries, uses)
    // OFF THE MAIN THREAD, after the same pause as the record search
    // (walkthrough 2026-11-21): every device's file list was lowercased and
    // scanned on the UI thread per keystroke. [files] is read through
    // rememberUpdatedState — hosts pass a fresh lambda each recomposition,
    // which as a key restarted the search every frame.
    val filesNow by androidx.compose.runtime.rememberUpdatedState(files)
    var fileHits by remember { mutableStateOf<List<DrawerListItem>>(emptyList()) }
    val hasFiles = files != null
    LaunchedEffect(query.value, hasFiles) {
        val q = query.value.trim()
        val f = filesNow
        if (f == null || q.isEmpty()) { fileHits = emptyList(); return@LaunchedEffect }
        kotlinx.coroutines.delay(SEARCH_DEBOUNCE_MS)
        fileHits = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { f(q) }
    }
    // A query typed but not yet run shows the recents until the first result
    // lands; CabinetSearchResults keys the empty state on the RESULT's query.
    CabinetSearchResults(
        result = if (query.value.isBlank()) CabinetSearchResult.NONE else result,
        recent = recent,
        onOpen = onOpen,
        modifier = modifier,
        actionsFor = actionsFor,
        onAltOpen = onAltOpen,
        places = places,
        pending = query.value.isNotBlank() && result.query != query.value.trim(),
        fileHits = fileHits,
    )
}

/** A note this device opened lately — the "now where was that note" list. */
data class RecentNote(
    val key: String,
    val name: String,
    /** "Work › Invoices", or "Home". */
    val place: String,
    val openedAt: Long,
) {
    fun asItem() = DrawerListItem(key = key, kind = DrawerListItem.Kind.NOTE, name = name, detail = place, openedAt = openedAt)
}

/**
 * The results, in the order Jim asked for: everything whose NAME
 * matched first, then the notes whose TEXT did, each with the passage.
 * With an empty query the recently opened notes stand in — the search
 * box is where a person looks for "that note I just had open".
 */
@Composable
fun CabinetSearchResults(
    result: CabinetSearchResult,
    recent: List<RecentNote>,
    onOpen: (DrawerListItem) -> Unit,
    modifier: Modifier = Modifier,
    actionsFor: ((DrawerListItem) -> List<RowAction>)? = null,
    onAltOpen: ((DrawerListItem) -> Unit)? = null,
    /** WHERE THINGS LIVE, before anything is typed: the record's cabinets
     *  (Unsorted among them), each a tap away. A cabinet with no door on the
     *  grid was otherwise reachable from nowhere on the phone (Jim,
     *  2026-10-25: "where the f*** the unfiled folder at on mobile"). */
    places: List<DrawerListItem> = emptyList(),
    /** True while a typed query's result is still being computed. */
    pending: Boolean = false,
    /** Files whose names matched (on any device), shown after the record's own things. */
    fileHits: List<DrawerListItem> = emptyList(),
) {
    var menuFor by remember { mutableStateOf<String?>(null) }
    Column(modifier.fillMaxWidth()) {
        if (result.query.isBlank()) {
            if (pending) {
                SectionHead("Searching…")
                return@Column
            }
            if (places.isNotEmpty()) {
                SectionHead("Cabinets")
                places.forEach { p ->
                    ResultRow(p, p.detail, null, menuFor == p.key, { menuFor = it }, onOpen, actionsFor, onAltOpen)
                }
            }
            // Never a heading over an absence: with nothing opened yet,
            // the space stays empty.
            if (recent.isNotEmpty()) SectionHead("Recently opened")
            recent.forEach { r ->
                ResultRow(r.asItem(), r.place, null, menuFor == r.key, { menuFor = it }, onOpen, actionsFor, onAltOpen)
            }
            return@Column
        }
        if (result.isEmpty && fileHits.isEmpty()) {
            SectionHead(if (pending) "Searching…" else "Nothing matches “${result.query}”")
            return@Column
        }
        if (result.byName.isNotEmpty()) {
            SectionHead("By name · ${result.byName.size}")
            result.byName.forEach { hit ->
                val item = hit.entry.asItem()
                ResultRow(item, hit.entry.place, null, menuFor == item.key, { menuFor = it }, onOpen, actionsFor, onAltOpen)
            }
        }
        if (result.inText.isNotEmpty()) {
            SectionHead("In the text · ${result.inText.size}")
            result.inText.forEach { hit ->
                val item = hit.entry.asItem()
                ResultRow(item, hit.entry.place, hit.snippet, menuFor == item.key, { menuFor = it }, onOpen, actionsFor, onAltOpen)
            }
        }
        if (fileHits.isNotEmpty()) {
            SectionHead("Files · ${fileHits.size}")
            fileHits.forEach { item -> ResultRow(item, item.detail, null, menuFor == item.key, { menuFor = it }, onOpen, actionsFor, onAltOpen) }
        }
    }
}

fun SearchEntry.asItem() = DrawerListItem(key = key, kind = kind, name = name, detail = place, modifiedAt = modifiedAt)

@Composable
private fun SectionHead(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 8.dp, top = 12.dp, bottom = 4.dp),
    )
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ResultRow(
    item: DrawerListItem,
    place: String,
    snippet: String?,
    menuOpen: Boolean,
    setMenu: (String?) -> Unit,
    onOpen: (DrawerListItem) -> Unit,
    actionsFor: ((DrawerListItem) -> List<RowAction>)?,
    onAltOpen: ((DrawerListItem) -> Unit)?,
) {
    Box(Modifier.fillMaxWidth()) {
        RowMenu(expanded = menuOpen, actions = actionsFor?.invoke(item).orEmpty(), onDismiss = { setMenu(null) }, copyText = item.name)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .mouseButtons(
                    onSecondary = actionsFor?.let { { setMenu(item.key) } },
                    onTertiary = onAltOpen?.let { { it(item) } },
                )
                .combinedClickable(
                    onClick = { onOpen(item) },
                    onLongClick = actionsFor?.let { { setMenu(item.key) } },
                )
                .padding(horizontal = 8.dp, vertical = 10.dp),
        ) {
            Text(
                text = glyphFor(item.kind),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(12.dp))
            // COPYABLE — name and passage are the person's own text. With a
            // menu the long-press is taken, so "Copy name" sits in the menu;
            // without one the words select in place and a tap still opens.
            Copyable(enabled = actionsFor == null, modifier = Modifier.weight(1f)) {
            Column(Modifier.fillMaxWidth()) {
                Text(item.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val second = snippet ?: place.takeIf { it.isNotBlank() }
                if (second != null) {
                    Text(
                        second,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (snippet != null) 2 else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            }
            if (snippet != null && place.isNotBlank()) {
                Spacer(Modifier.width(8.dp))
                Text(
                    place,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.width(120.dp),
                )
            }
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
}
