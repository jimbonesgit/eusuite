package com.eumeter.eureferences.shared

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row as LayoutRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.eumeter.eureferences.Formatter
import com.eumeter.eureferences.Json
import com.eumeter.eureferences.Person
import com.eumeter.eureferences.Style
import com.eumeter.eureferences.Styled
import com.eumeter.eureferences.Work
import com.eumeter.look.EuChipHost
import com.eumeter.look.EuConfirm
import com.eumeter.look.EuDeleteIcon
import com.eumeter.look.EuGearMenu
import com.eumeter.look.EuIconAction
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuListBar
import com.eumeter.look.EuMenuItem
import com.eumeter.look.EuMouseTooltip
import com.eumeter.look.EuNavRow
import com.eumeter.look.EuOutlinedTextField
import com.eumeter.look.EuSection
import com.eumeter.look.EuSelection
import com.eumeter.look.EuSelectionBar
import com.eumeter.look.EuSetting
import com.eumeter.look.EuSettingAnchor
import com.eumeter.look.EuSettingsGroup
import com.eumeter.look.EuSettingsPages
import com.eumeter.look.EuSettingsState
import com.eumeter.look.EuSort
import com.eumeter.look.EuSortKey
import com.eumeter.look.EuThemeRow
import com.eumeter.look.EuTonesRow
import com.eumeter.look.EuTopBar
import com.eumeter.look.rememberEuSelection
import com.eumeter.look.rememberEuSettingsState
import com.eumeter.look.rememberEuSort

/** A page above the library. */
sealed interface Page {
    data class Work(val id: String) : Page
    data class Edit(val id: String?) : Page
    data object BringIn : Page
    data object Document : Page
    data object Settings : Page
}

private val SORTS = listOf(
    EuSortKey(SortBy.ADDED, "Added", startsAscending = false), EuSortKey(SortBy.YEAR, "Year", startsAscending = false),
    EuSortKey(SortBy.AUTHOR, "Author"), EuSortKey(SortBy.TITLE, "Title"),
)

/** EUREFERENCES, every screen, on a computer and a phone alike. Back is the device's (Escape, Android's Back), handed in as [backs]. */
@Composable
fun ReferencesApp(store: Store, backs: Backs) {
    val stack = remember { mutableStateListOf<Page>() }
    val settings = rememberEuSettingsState()
    val selection = rememberEuSelection<String>()
    var query by remember { mutableStateOf("") }
    var leave by remember { mutableStateOf<(() -> Unit)?>(null) }
    var dirty by remember { mutableStateOf(false) }
    fun back() {
        val top = stack.lastOrNull() ?: return
        if (top == Page.Settings && settings.back()) return
        val go = { dirty = false; stack.removeAt(stack.lastIndex); if (top == Page.Document) store.closeDoc(); if (top == Page.BringIn) { store.brought = null; store.problem = null } }
        if (top is Page.Edit && dirty) leave = go else go()
    }
    backs.Register(stack.isNotEmpty() || selection.active || query.isNotEmpty()) { if (stack.isNotEmpty()) back() else if (selection.active) selection.clear() else query = "" }
    // a file dropped on the window: its page comes forward, but never over something half typed
    LaunchedEffect(store.docAsked) { if (store.docAsked > 0 && stack.lastOrNull() != Page.Document) { if (stack.lastOrNull() is Page.Edit) stack.add(stack.lastIndex, Page.Document) else stack.add(Page.Document) } }
    LaunchedEffect(store.importAsked) { if (store.importAsked > 0 && stack.lastOrNull() != Page.BringIn) { if (stack.lastOrNull() is Page.Edit) stack.add(stack.lastIndex, Page.BringIn) else stack.add(Page.BringIn) } }

    Box(Modifier.fillMaxSize()) {
        when (val p = stack.lastOrNull()) {
            null, is Page.Work -> LibraryScreen(store, selection, query, { query = it }, (p as? Page.Work)?.id, open = { page ->
                // one work at a time beside the list: the next takes the place of the last
                if (page is Page.Work && stack.lastOrNull() is Page.Work) stack.removeAt(stack.lastIndex)
                stack.add(page)
            }, close = { back() })
            is Page.Edit -> EditScreen(store, p.id, { dirty = it }, back = ::back, saved = { id -> dirty = false; stack.removeAt(stack.lastIndex); if (stack.lastOrNull() is Page.Work) stack.removeAt(stack.lastIndex); stack.add(Page.Work(id)) })
            Page.BringIn -> BringInScreen(store, back = ::back)
            Page.Document -> DocumentScreen(store, back = ::back)
            Page.Settings -> SettingsScreen(store, settings, back = ::back)
        }
        EuChipHost(store.chips, Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp))
    }
    leave?.let { go -> EuConfirm("Leave without keeping what you typed?", "Leave", onConfirm = { leave = null; go() }, onDismiss = { leave = null }, destructive = true, dismiss = "Stay") }
}

/** An icon's word on a rest of the mouse; on a phone, on a hold. */
private fun tip(store: Store): com.eumeter.look.EuTooltip = if (store.side.phone) { label, content -> com.eumeter.look.EuTooltipBox(label, mouse = false, content = content) } else EuMouseTooltip

@Composable
internal fun Quiet(text: String, modifier: Modifier = Modifier, centred: Boolean = false) = Text(text, modifier, textAlign = if (centred) androidx.compose.ui.text.style.TextAlign.Center else null, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** A page read from top to bottom: one column of a width that reads well, scrolling, with the bar at the window's edge. */
@Composable
private fun Sheet(gap: Int, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().verticalScroll(scroll)) { Column(Modifier.padding(16.dp).widthIn(max = 720.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(gap.dp), content = content) }
        SideBar(scroll)
    }
}

/** What went wrong, or what is being done; nothing when there is neither. */
@Composable
private fun Now(store: Store, modifier: Modifier = Modifier) {
    val busy = store.busy; val problem = store.problem
    if (busy == null && problem == null) return
    LayoutRow(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (busy != null) { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Quiet(busy) }
        else SelectionContainer { Text(problem!!, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
    }
}

// ── the library ──────────────────────────────────────────────────────────

@Composable
private fun LibraryScreen(store: Store, selection: EuSelection<String>, query: String, onQuery: (String) -> Unit, openId: String?, open: (Page) -> Unit, close: () -> Unit) {
    val sort = rememberEuSort("works", SORTS, EuSort(SortBy.ADDED, false), store.memory) { it.name }
    val shown = remember(store.rows, query, sort.value) { store.shown(query, sort.value.key, sort.value.ascending) }
    LaunchedEffect(store.rows) { selection.keepOnly(store.rows.map { it.id }) }
    val openRow = openId?.let { id -> store.rows.firstOrNull { it.id == id } }
    var deleting by remember { mutableStateOf<Set<String>?>(null) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 820.dp
        val list: @Composable (Modifier) -> Unit = { m ->
            Column(m) {
                if (selection.active) {
                    val picked = shown.filter { it.id in selection }.map { it.work }
                    EuSelectionBar(selection.size, onClose = { selection.clear() }, tooltip = tip(store)) {
                        EuIconAction(Icons.Outlined.FormatQuote, "Copy as one citation", { store.copyCitation(picked) }, tooltip = tip(store))
                        EuIconAction(Icons.Outlined.ContentCopy, "Copy as a list", { store.copyList(picked) }, tooltip = tip(store))
                        EuIconAction(Icons.Outlined.FileDownload, "Export", { store.export(selection.keys) }, tooltip = tip(store))
                        EuIconAction(EuIcons.Delete, "Delete", { deleting = selection.keys }, tint = MaterialTheme.colorScheme.error, tooltip = tip(store))
                    }
                } else EuTopBar("eureferences", onBack = null) {
                    EuIconAction(EuIcons.Add, "Add a work", { open(Page.Edit(null)) }, tooltip = tip(store))
                    EuIconAction(Icons.Outlined.LibraryBooks, if (store.side.phone) "Bring in a library or a reference" else "Bring in from Zotero or a file", { open(Page.BringIn) }, tooltip = tip(store))
                    EuIconAction(Icons.Outlined.Description, "A Word document", { open(Page.Document) }, tooltip = tip(store))
                    EuGearMenu(onOpenSettings = { open(Page.Settings) }) {
                        Choice("Style", Style.entries.map { it.label }, store.style.ordinal) { store.takeStyle(Style.entries[it]) }
                        Action("Export the library", enabled = store.rows.isNotEmpty()) { store.export(null) }
                    }
                }
                store.damaged?.let { SelectionContainer { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) } }
                Now(store, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                if (store.ready && store.rows.isEmpty() && store.damaged == null) Empty(store, open)
                else if (store.rows.isNotEmpty()) {
                    EuOutlinedTextField(query, onQuery, Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 10.dp).testTag("search"), singleLine = true,
                        placeholder = { Text("Name, year, title, journal", maxLines = 1) }, leadingIcon = { Icon(EuIcons.Search, null, Modifier.size(18.dp)) },
                        trailingIcon = if (query.isEmpty()) null else { { EuIconAction(EuIcons.Close, "Clear", { onQuery("") }) } })
                    EuListBar(sort.value, SORTS, { sort.set(it) }, Modifier.padding(start = 6.dp, end = 16.dp)) {
                        Quiet(if (query.isBlank()) "${shown.size} works" else "${shown.size} of ${store.rows.size}")
                    }
                    if (shown.isEmpty()) Quiet("Nothing in your library has all of these words.", Modifier.padding(16.dp))
                    else Works(shown, selection, openId, open)
                }
            }
        }
        val page: @Composable (Modifier, Boolean) -> Unit = { m, alone -> if (openRow != null) WorkPane(store, openRow, m, if (alone) close else null, edit = { open(Page.Edit(openRow.id)) }, close = close, delete = { deleting = setOf(openRow.id) }) }
        when {
            wide && openRow != null -> LayoutRow(Modifier.fillMaxSize()) { list(Modifier.weight(1f).fillMaxHeight()); VerticalDivider(); page(Modifier.weight(0.9f).fillMaxHeight(), false) }
            openRow != null -> page(Modifier.fillMaxSize(), true)
            else -> list(Modifier.fillMaxSize())
        }
    }
    deleting?.let { ids ->
        EuConfirm(if (ids.size == 1) "Delete this work?" else "Delete ${ids.size} works?", "Delete", destructive = true, onDismiss = { deleting = null },
            text = "From eureferences only: your Zotero is never changed. Bringing your library in again leaves deleted works out unless you ask for them.",
            onConfirm = { deleting = null; if (openId in ids) close(); selection.clear(); store.remove(ids) })
    }
}

@Composable
private fun Empty(store: Store, open: (Page) -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Your references, in one place", style = MaterialTheme.typography.titleMedium)
        Quiet(if (store.side.phone) "Bring in a file from eureferences on your computer or from another program, or paste a reference." else "Bring in your Zotero library, or a file from another program. Zotero itself is never changed.", centred = true)
        FilledTonalButton({ open(Page.BringIn) }) { EuLabel("Bring in your library") }
        TextButton({ open(Page.Edit(null)) }) { EuLabel("Add a work by hand") }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Works(shown: List<Row>, selection: EuSelection<String>, openId: String?, open: (Page) -> Unit) {
    val state = rememberLazyListState()
    val c = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state) {
            items(shown, key = { it.id }) { r ->
                var ctrl by remember { mutableStateOf(false) }
                val on = r.id in selection
                Column(
                    Modifier.fillMaxWidth().background(if (on) c.secondaryContainer else if (r.id == openId) c.surfaceContainerHigh else c.background)
                        .pointerInput(Unit) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(PointerEventPass.Initial); if (e.type == PointerEventType.Press) ctrl = e.keyboardModifiers.isCtrlPressed } } }
                        .combinedClickable(onLongClick = { selection.toggle(r.id) }) { if (selection.active || ctrl) selection.toggle(r.id) else open(Page.Work(r.id)) }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    val w = r.work
                    Text(w.title.ifEmpty { "(no title)" }, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Quiet(listOf(names(w), w.year?.toString() ?: "no date", w.container).filter { it.isNotEmpty() }.joinToString(" · "))
                }
                HorizontalDivider(color = c.outlineVariant.copy(alpha = 0.4f))
            }
        }
        SideBar(state)
    }
}

private fun names(w: Work): String = w.authors.map { it.family }.let { if (it.size > 3) it.take(2).joinToString(", ") + " and ${it.size - 2} more" else it.joinToString(", ") }

// ── one work ─────────────────────────────────────────────────────────────

private fun styled(s: Styled): AnnotatedString = buildAnnotatedString { for ((t, i) in s.runs()) if (i) withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(t) } else append(t) }

@Composable
private fun WorkPane(store: Store, r: Row, modifier: Modifier, onBack: (() -> Unit)?, edit: () -> Unit, close: () -> Unit, delete: () -> Unit) {
    val w = r.work; val style = store.style
    Column(modifier) {
        EuTopBar(Formatter.authorsInText(w, Style.APA7, narrative = true) + (w.year?.let { " $it" } ?: ""), onBack) {
            EuIconAction(EuIcons.Edit, "Edit", edit, tooltip = tip(store))
            EuIconAction(EuIcons.Delete, "Delete", delete, tint = MaterialTheme.colorScheme.error, tooltip = tip(store))
            if (onBack == null) EuIconAction(EuIcons.Close, "Close", close, tooltip = tip(store))
        }
        val scroll = remember(r.id) { androidx.compose.foundation.ScrollState(0) }
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SelectionContainer { Text(w.title.ifEmpty { "(no title)" }, style = MaterialTheme.typography.titleMedium) }
                StylePick(store)
                val inText = store.citationOf(listOf(w))
                Copied(store, "In the text", { store.copy(inText, "Citation") }) { Text(inText, style = MaterialTheme.typography.bodyMedium) }
                if (!style.numeric) { val n = Formatter.narrative(w, style); Copied(store, "In the sentence", { store.copy(n, "Citation") }) { Text(n, style = MaterialTheme.typography.bodyMedium) } }
                val entry = store.listOf(listOf(w)).single()
                Copied(store, "In the list", { store.copy(entry, "Entry") }) { Text(styled(entry), style = MaterialTheme.typography.bodyMedium) }
                HorizontalDivider()
                val address = if (w.doi.isNotEmpty()) "https://doi.org/${w.doi}" else w.url
                if (address.startsWith("http://") || address.startsWith("https://")) FilledTonalButton({ store.side.open(address) }) { EuLabel("Open in the browser") }
                for ((label, value) in fields(w)) Field(label, value)
                Field("Summary", Json.text(r.item.csl["abstract"]))
                if (r.item.added.length >= 10) Quiet("Added ${r.item.added.take(10).replace('-', '/')}" + if (r.item.edited) ", changed here since" else "")
            }
            SideBar(scroll)
        }
    }
}

private fun fields(w: Work): List<Pair<String, String>> {
    fun people(l: List<Person>) = l.joinToString("\n") { if (it.given.isBlank()) it.family else "${it.family}, ${it.given}" }
    return listOf(
        "Authors" to (people(w.authors) + if (w.etAl) "\nand others" else ""), "Editors" to people(w.editors),
        "Year" to (w.year?.toString() ?: "") + w.yearSuffix, (if (w.kind() == "chapter") "Book" else "Journal") to w.container,
        "Volume" to w.volume, "Issue" to w.issue, "Pages" to w.pages, "Edition" to w.edition, "Publisher" to w.publisher, "Place" to w.place, "DOI" to w.doi, "Address" to w.url,
    )
}

@Composable
private fun Field(label: String, value: String) {
    if (value.isBlank()) return
    Column { Quiet(label); SelectionContainer { Text(value, style = MaterialTheme.typography.bodyMedium) } }
}

@Composable
private fun Copied(store: Store, label: String, copy: () -> Unit, text: @Composable () -> Unit) {
    LayoutRow(Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f)) { Quiet(label); SelectionContainer { text() } }
        EuIconAction(Icons.Outlined.ContentCopy, "Copy", copy, tooltip = tip(store))
    }
}

/** The style everything is shown and written in: one choice for the whole program. */
@Composable
private fun StylePick(store: Store, label: String = "Style") {
    var open by remember { mutableStateOf(false) }
    LayoutRow(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium); Spacer(Modifier.width(8.dp))
        Box {
            TextButton({ open = true }) { EuLabel(store.style.label); Icon(EuIcons.Next, null, Modifier.size(18.dp)) }
            DropdownMenu(open, { open = false }) {
                for (s in Style.entries) EuMenuItem(text = { EuLabel(s.label, color = if (s == store.style) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Unspecified) }, onClick = { open = false; store.takeStyle(s) })
            }
        }
    }
}

// ── typed by hand, or changed ────────────────────────────────────────────

/** A work as the form holds it. Names one a line, "Family, Given"; a line with no comma is a name kept whole. */
internal data class Form(val type: String, val authors: String, val editors: String, val year: String, val title: String, val container: String, val volume: String,
    val issue: String, val pages: String, val edition: String, val publisher: String, val place: String, val doi: String, val url: String) {
    fun work(old: Work?): Work {
        fun people(s: String, was: List<Person>) = s.lines().map { it.trim().trimEnd(',') }.filter { it.isNotEmpty() }.map { l ->
            was.firstOrNull { line(it) == l } ?: l.indexOf(',').let { if (it > 0) Person(l.substring(0, it).trim(), l.substring(it + 1).trim()) else Person(l, literal = true) }
        }
        val y = Regex("""^\s*(\d{4})([a-z])?\s*$""").find(year)
        val base = old ?: Work()
        return base.copy(type = type, authors = people(authors, base.authors), editors = people(editors, base.editors), year = y?.groupValues?.get(1)?.toInt(), yearSuffix = y?.groupValues?.get(2) ?: "",
            month = base.month.takeIf { base.year == y?.groupValues?.get(1)?.toInt() },
            title = title.trim(), container = container.trim(), volume = volume.trim(), issue = issue.trim(), pages = pages.trim().replace(Regex("""(?<=\d)\s*[-–—]+\s*(?=\d)"""), "–"),
            edition = edition.trim(), publisher = publisher.trim(), place = place.trim(), doi = com.eumeter.eureferences.bareDoi(doi), url = url.trim())
    }
    val wrong: String? get() = when {
        title.isBlank() && authors.isBlank() -> "A title or an author is needed."
        year.isNotBlank() && !Regex("""\s*\d{4}[a-z]?\s*""").matches(year) -> "The year is four figures, like 2019."
        else -> null
    }
    companion object {
        fun line(p: Person) = if (p.given.isBlank()) p.family else "${p.family}, ${p.given}"
        fun of(w: Work) = Form(w.type.ifEmpty { w.kind() }, w.authors.joinToString("\n", transform = ::line), w.editors.joinToString("\n", transform = ::line), (w.year?.toString() ?: "") + w.yearSuffix,
            w.title, w.container, w.volume, w.issue, w.pages, w.edition, w.publisher, w.place, w.doi, w.url)
    }
}

private val TYPES = listOf("article" to "Article", "book" to "Book", "chapter" to "Chapter", "thesis" to "Thesis", "report" to "Report", "web" to "Web page")

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditScreen(store: Store, id: String?, onDirty: (Boolean) -> Unit, back: () -> Unit, saved: (String) -> Unit) {
    val old = remember(id) { id?.let { i -> store.rows.firstOrNull { it.id == i }?.work } }
    val start = remember(id) { if (old == null) Form.of(Work(type = "article")) else Form.of(old) }
    var f by remember(id) { mutableStateOf(start) }
    fun set(n: Form) { f = n; onDirty(n != start) }
    Column(Modifier.fillMaxSize()) {
        EuTopBar(if (id == null) "Add a work" else "Edit", back) {
            FilledTonalButton({ store.keep(id, f.work(old), saved) }, enabled = f.wrong == null && store.busy == null && f != start) { EuLabel("Keep") }
            Spacer(Modifier.width(12.dp))
        }
        Sheet(10) {
            Now(store)
            if (f != start) f.wrong?.let { Quiet(it) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for ((k, n) in TYPES) TextButton({ set(f.copy(type = k)) }) { EuLabel(n, color = if (f.type == k) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            @Composable fun one(label: String, v: String, m: Modifier = Modifier.fillMaxWidth(), lines: Int = 1, put: (String) -> Unit) =
                EuOutlinedTextField(v, put, m, label = { Text(label) }, singleLine = lines == 1, minLines = lines, maxLines = if (lines == 1) 1 else 12)
            one("Title", f.title) { set(f.copy(title = it)) }
            one("Authors, one a line: Family, Given", f.authors, lines = 2) { set(f.copy(authors = it)) }
            Quiet("An organisation's name goes as it is, with no comma.")
            one("Year", f.year, Modifier.width(140.dp)) { set(f.copy(year = it)) }
            if (f.type == "article" || f.type == "chapter" || f.container.isNotEmpty()) one(if (f.type == "chapter") "Book it is in" else "Journal", f.container) { set(f.copy(container = it)) }
            if (f.type == "chapter" || f.editors.isNotEmpty()) one("Editors, one a line: Family, Given", f.editors, lines = 2) { set(f.copy(editors = it)) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val m = Modifier.width(140.dp)
                if (f.type == "article" || f.volume.isNotEmpty()) one("Volume", f.volume, m) { set(f.copy(volume = it)) }
                if (f.type == "article" || f.issue.isNotEmpty()) one("Issue", f.issue, m) { set(f.copy(issue = it)) }
                if (f.type == "article" || f.type == "chapter" || f.pages.isNotEmpty()) one("Pages", f.pages, m) { set(f.copy(pages = it)) }
                if (f.type == "book" || f.type == "chapter" || f.edition.isNotEmpty()) one("Edition", f.edition, m) { set(f.copy(edition = it)) }
            }
            if (f.type != "article" || f.publisher.isNotEmpty()) one(if (f.type == "thesis") "University" else "Publisher", f.publisher) { set(f.copy(publisher = it)) }
            if (f.type in setOf("book", "chapter", "thesis", "report") || f.place.isNotEmpty()) one("Place", f.place) { set(f.copy(place = it)) }
            one("DOI", f.doi) { set(f.copy(doi = it)) }
            one("Web address", f.url) { set(f.copy(url = it)) }
        }
    }
}

// ── bringing in ──────────────────────────────────────────────────────────

@Composable
private fun BringInScreen(store: Store, back: () -> Unit) {
    var text by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        EuTopBar("Bring in", back)
        Sheet(12) {
            Now(store)
            store.brought?.let { b ->
                SelectionContainer { Text(b.words(), style = MaterialTheme.typography.bodyLarge) }
                if (b.removedBefore > 0) TextButton({ store.bringBackDeleted() }) { EuLabel("Bring the deleted ones back too") }
                FilledTonalButton(back) { EuLabel("See the library") }
                HorizontalDivider()
            }
            val free = store.busy == null && store.damaged == null
            if (!store.side.phone) {
            EuSection("From Zotero", "Zotero has to be open on this computer. It is read, never changed, and you can do this again whenever you like: only what is new or different comes in.")
            FilledTonalButton({ store.fromZotero() }, enabled = free) { EuLabel("Read my Zotero library") }
            HorizontalDivider()
            }
            EuSection("From a file", "What Zotero, Mendeley, EndNote or a database exports: BibTeX (.bib), CSL JSON (.json) or RIS (.ris). " +
                if (store.side.phone) "Your library from the computer: there, the gear, Export the library, then open that file here. Again later, only what is new or different comes in." else "You can also drop it on this window.")
            FilledTonalButton({ store.side.pickFiles("Choose library files", true) { store.fromFiles(it) } }, enabled = free) { EuLabel("Choose a file") }
            HorizontalDivider()
            EuSection("From text", "Paste BibTeX, RIS, or a reference list as it stands in a paper, one work a line.")
            EuOutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().heightIn(min = 96.dp), minLines = 4, maxLines = 12, placeholder = { Text("Okafor, J. A. (2019). Tidal memory in…") })
            FilledTonalButton({ store.fromText(text) }, enabled = free && text.isNotBlank()) { EuLabel("Bring this in") }
        }
    }
}

// ── a Word document ──────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DocumentScreen(store: Store, back: () -> Unit) {
    val d = store.doc
    val choose = { store.side.pickFiles("Choose a Word document", false) { l -> l.firstOrNull()?.let(store::openDoc) } }
    Column(Modifier.fillMaxSize()) {
        EuTopBar(d?.file?.name ?: "A Word document", back) { if (d != null) TextButton({ choose() }, enabled = store.busy == null) { EuLabel("Another") } }
        Sheet(12) {
            Now(store)
            if (d == null) {
                Quiet("Open a .docx to see how its citations and its reference list fit, to make typed citations live, or to change its style. Live citations are Zotero's own kind: people who use Zotero in Word, on Windows or Mac, can go on working with them. Your document is never written over; changes go into a new one.")
                FilledTonalButton({ choose() }, enabled = store.busy == null) { EuLabel("Choose a document") }
                Quiet(if (store.side.phone) "Or share one to eureferences from any app." else "Or drop it on this window.")
                return@Sheet
            }
            store.docResult?.let { r ->
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(if (r.file == null) "There was nothing to change, and nothing was written." else r.done.joinToString("; ").replaceFirstChar { it.uppercase() } + ".", style = MaterialTheme.typography.bodyLarge)
                        r.file?.let { Quiet(r.where ?: if (store.side.phone) "Written. Choose where to save it." else "Written to ${it.path}") }
                        if (r.left.isNotEmpty()) { Text("Left as they were:", style = MaterialTheme.typography.bodyMedium); for (l in r.left) Quiet(l) }
                    }
                }
                r.file?.let { f -> FilledTonalButton({ store.side.open(f.toURI().toString()) }) { EuLabel("Open it") } }
                HorizontalDivider()
            }
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    fun n(k: Int, one: String, many: String) = "$k ${if (k == 1) one else many}"
                    Text("${n(d.typed, "citation", "citations")} in the text, ${n(d.live, "live citation", "live citations")}, ${n(d.report.entries.size, "entry", "entries")} in the reference list.", style = MaterialTheme.typography.bodyMedium)
                    if (d.style.isNotEmpty()) Quiet("Its style: ${d.style}. It carries ${n(d.carried, "work", "works")} inside it.")
                    if (d.foreign > 0) Quiet("${n(d.foreign, "field is", "fields are")} another program's and cannot be read here.")
                    for (h in d.byHand) Quiet("“$h” was changed by hand and will be left so.")
                }
            }
            StylePick(store)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FilledTonalButton({ store.makeLive() }, enabled = store.busy == null && d.typed > 0) { EuLabel("Make typed citations live") }
                FilledTonalButton({ store.restyle(store.style) }, enabled = store.busy == null && d.live > 0) { EuLabel("Write it in ${store.style.label}") }
                if (d.broken > 0) FilledTonalButton({ store.mend() }, enabled = store.busy == null) { EuLabel("Mend for Zotero") }
            }
            if (d.broken > 0) Quiet("This document was saved by a program that damaged ${if (d.broken == 1) "one live citation" else "${d.broken} live citations"}: Zotero in Word would not find them. Mending puts that right.")
            if (d.typed > 0) Quiet("Only a citation that comes to exactly one work of your library is made live. The rest stay as they are and are named.")
            HorizontalDivider()
            EuSection("What the citations and the list say about each other")
            if (d.report.issues.isEmpty()) Quiet(if (d.report.citations.isEmpty()) "No citations were found in the text." else "Every citation has its entry, and every entry is cited.")
            else SelectionContainer { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { for (i in d.report.issues) Text(i.message, style = MaterialTheme.typography.bodyMedium) } }
        }
    }
}

// ── settings ─────────────────────────────────────────────────────────────

@Composable
private fun SettingsScreen(store: Store, pages: EuSettingsState, back: () -> Unit) {
    EuSettingsPages(listOf(
        EuSettingsGroup("look", "Look", "Dark or light, and the tones.", Icons.Outlined.Palette, listOf(EuSetting("Theme", "dark light appearance"), EuSetting("Tones", "colour tide warm"))) {
            EuSettingAnchor("Theme") { EuThemeRow(device = if (store.side.phone) "phone" else "computer") }
            EuSettingAnchor("Tones") { EuTonesRow() }
        },
        EuSettingsGroup("writing", "Writing", "The style citations and lists are written in.", Icons.Outlined.FormatQuote, listOf(EuSetting("Style", "apa harvard chicago vancouver ieee mla citation"))) {
            EuSettingAnchor("Style") { StylePick(store) }
            Quiet("The same choice as in the gear, on a work's page and on a document's.")
        },
        EuSettingsGroup("library", "Your library", "Where it is kept, and taking it elsewhere.", Icons.Outlined.LibraryBooks, listOf(EuSetting("Where it is kept", "folder file json"), EuSetting("Export the library", "bibtex json zotero backup"))) {
            EuSettingAnchor("Where it is kept") {
                Column { Text("Where it is kept", style = MaterialTheme.typography.bodyMedium); SelectionContainer { Quiet(if (store.side.phone) "Inside eureferences on this phone, in eusafe's backups when you make them. Export it to take it to a computer or another program." else "${store.dir.path}/library.json, a plain CSL JSON file that Zotero and other programs read. What you deleted is named in removed.json beside it.") } }
            }
            Spacer(Modifier.height(8.dp))
            EuSettingAnchor("Export the library") { EuNavRow("Export the library", { store.export(null) }, about = "CSL JSON: everything kept, for eureferences elsewhere and for Zotero") }
            EuNavRow("Export as BibTeX", { store.export(null, "bib") }, about = "For LaTeX and older programs")
        },
        EuSettingsGroup("about", "About", "What it reaches, and what it never does.", Icons.Outlined.Info, listOf(EuSetting("No internet", "network offline privacy zotero"))) {
            EuSettingAnchor("No internet") {
                Column { Text("No internet", style = MaterialTheme.typography.bodyMedium)
                    Quiet((if (store.side.phone) "eureferences has no internet on this phone, and asks for no permission. " else "eureferences asks one address only: your own Zotero on this computer, when you press “Read my Zotero library”. ") + "Opening a work's page in the browser is the browser's doing. Citations are matched by rules, and what is not sure is left for you.") }
            }
        },
    ), pages, onBack = back)
}
