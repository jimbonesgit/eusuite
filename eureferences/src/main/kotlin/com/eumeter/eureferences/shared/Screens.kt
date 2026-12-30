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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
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
    data object Tags : Page
    data object Document : Page
    data object Settings : Page
    data object Styles : Page
    /** A style of the person's own: [own] changes [id], else a new one is made from it. */
    data class OwnStyle(val id: String, val own: Boolean) : Page
    data class Cite(val ids: List<String>) : Page
    /** A work's PDF, read here. */
    data class Read(val id: String, val path: String) : Page
    /** Works held against a public record (a computer only). */
    data class Online(val ids: List<String>) : Page
    /** Each preprint asked about at the record that keeps its DOI (a computer only). */
    data object Published : Page
}

/** EUREFERENCES, every screen, on a computer and a phone alike. Back is the device's (Escape, Android's Back), handed in as [backs]. */
@Composable
fun ReferencesApp(store: Store, backs: Backs) =
    // an ask has the keyboard while it is open (a computer): on the button that changes nothing, but where the act has its Undo ([Asks])
    androidx.compose.runtime.CompositionLocalProvider(com.eumeter.look.LocalEuAskFirst provides (if (store.side.phone) null else false)) { ReferencesWindow(store, backs) }

@Composable
private fun ReferencesWindow(store: Store, backs: Backs) {
    val stack = remember { mutableStateListOf<Page>() }
    val settings = rememberEuSettingsState()
    val selection = rememberEuSelection<String>()
    var query by remember { mutableStateOf("") }
    var leave by remember { mutableStateOf<(() -> Unit)?>(null) }
    val chipFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    // plain holders: what is typed is asked about only when the page is left
    val dirty = remember { booleanArrayOf(false) }
    // where there is room for one page only: the folders first, then the works of the one pressed
    var listOpen by remember { mutableStateOf(false) }; var narrow by remember { mutableStateOf(false) }
    fun back() {
        val top = stack.lastOrNull() ?: return
        if (top == Page.Settings && settings.back()) return
        val go = { dirty[0] = false; if (top is Page.Edit) store.editing = null; if (top is Page.OwnStyle) store.styling = null; stack.removeAt(stack.lastIndex); if (top == Page.Document) store.closeDoc(); if (top is Page.Read) { store.closeReading(); store.problem = null }; if (top is Page.Online) store.stopOnline(); if (top == Page.Published) store.stopLook(); if (top == Page.BringIn) { store.brought = null; store.problem = null; store.guessed(false) } }
        if ((top is Page.Edit || top is Page.OwnStyle) && dirty[0]) leave = go else go()
    }
    backs.Register(stack.isNotEmpty() || selection.active || query.isNotEmpty() || store.tags.isNotEmpty() || narrow && listOpen || store.inSearch && !store.side.phone) {
        // (in the search field with nothing typed: Escape gives the keyboard back to the list, and closes nothing)
        if (store.inSearch && query.isEmpty() && !store.side.phone && stack.lastOrNull().let { it == null || it is Page.Work }) { store.toList(); return@Register }
        // (several picked beside the list: what is seen is the selection, so that goes first, not the work standing behind it)
        // (and the field being typed in is emptied before the work beside it is closed)
        if (selection.active && !narrow && stack.lastOrNull() is Page.Work) selection.clear() else if (store.inSearch && query.isNotEmpty() && !narrow && stack.lastOrNull() is Page.Work) query = "" else if (stack.isNotEmpty()) back() else if (selection.active) selection.clear() else if (query.isNotEmpty()) query = "" else if (store.tags.isNotEmpty()) store.tags = emptySet()
        // a phone, in a folder that is inside another: Back is the folder it is in; the first page only from a folder at the top
        else { val up = (store.place as? Place.In)?.folder?.let { store.arrangement.folder(it)?.parent }.orEmpty(); if (narrow && listOpen && up.isNotEmpty() && store.arrangement.folder(up) != null) store.place = Place.In(up) else listOpen = false }
    }
    // a file dropped on the window: its page comes forward, but never over something half typed
    LaunchedEffect(store.docAsked) { if (store.docAsked > 0 && stack.lastOrNull() != Page.Document) { if (stack.lastOrNull().let { it is Page.Edit || it is Page.OwnStyle }) stack.add(stack.lastIndex, Page.Document) else stack.add(Page.Document) } }
    LaunchedEffect(store.importAsked) { if (store.importAsked > 0 && stack.lastOrNull() != Page.BringIn) { if (stack.lastOrNull().let { it is Page.Edit || it is Page.OwnStyle }) stack.add(stack.lastIndex, Page.BringIn) else stack.add(Page.BringIn) } }

    // what is being written is written down, and what was half written when the program ended is there again, where it was
    LaunchedEffect(Unit) { androidx.compose.runtime.snapshotFlow { if (store.ready && store.damaged == null && !store.halfAsked) store.half() else null }.collect { if (it != null) store.halfKeep(it) } }
    // (not over a library that could not be read: what was half written keeps its place in its file until it can)
    LaunchedEffect(store.ready, store.halfAsked) { if (store.ready && store.damaged == null && store.halfAsked) {
        if (store.guess != null) stack.add(Page.BringIn)
        store.commenting?.let { c -> val f = store.row(c.work)?.about?.files?.firstOrNull { it.path == c.path }
            if (f != null && store.readsHere(f)) { store.read(c.work, f); stack.add(Page.Read(c.work, c.path)) } else { store.commenting = null; if (store.noting == null) store.noting = Store.Noting(if (store.row(c.work) != null) c.work else "", com.eumeter.eureferences.Note("", ""), c.text) } }
        store.styling?.let { stack.add(Page.OwnStyle(it.id, it.own)) }
        // (kept, and ended before that was written down: it is there already, and is not asked for again)
        store.noting?.let { n -> val at = store.standing(n.work); val l = if (n.work.isEmpty()) store.arrangement.loose.map { it.note } else at?.let { store.row(it) }?.about?.notes.orEmpty(); if (l.any { (it.id == n.fresh || it.id == n.note.id) && it.text == n.text.text.trim() }) store.noting = null }
        store.editing?.let { e -> val r = store.row(e.id ?: e.fresh); if (r != null && e.type == r.type && e.texts.all { (k, v) -> com.eumeter.eureferences.Fields.show(k, r.item.csl[k]).trim() == v.trim() }) store.editing = null else if (r != null && e.id == null) store.editing = e.copy(id = e.fresh) }
        // (a work deleted meanwhile is said on its form, and on the ask for the note)
        store.editing?.let { e -> stack.add(Page.Edit(e.id)) }
        store.halfAsked = false } }
    LaunchedEffect(store.stylesAsked) { if (store.stylesAsked > 0 && stack.lastOrNull() != Page.Styles) { if (stack.lastOrNull().let { it is Page.Edit || it is Page.OwnStyle }) stack.add(stack.lastIndex, Page.Styles) else stack.add(Page.Styles) } }

    // a phone: what is kept here is looked at once, and again every little while as long as a PDF is coming
    LaunchedEffect(store.ready) { if (store.ready) { store.lookPdfs(); if (store.lending) store.lendNow() } }
    LaunchedEffect(store.ready, store.carrying) { while (store.ready && store.carrying) { store.carryLook(); kotlinx.coroutines.delay(5000) } }
    LaunchedEffect(store.pdfWaiting) { while (store.pdfWaiting) { kotlinx.coroutines.delay(2000); store.lookPdfs() } }
    store.zoteroAsk?.let { a ->
        EuConfirm(if (a.has == 0) "This Zotero has nothing in it. Is it the right one?" else "This Zotero has only ${a.has} ${if (a.has == 1) "work" else "works"}. Is it the right one?", "Yes, read it", { store.zoteroSure(true) }, { store.zoteroSure(false) }, dismiss = "Change nothing",
            text = "At the last reading Zotero had ${a.had} works that are here. The Zotero folder at ${a.where} now has ${a.has}. A new profile of Zotero's or another folder looks like this, and then nothing here should change: choose the right folder on Bring in. If it is the right one, reading it lists the works that are gone under “No longer in Zotero”. They stay here until you remove them.")
    }
    store.pdfAsk?.let { f ->
        EuConfirm("Let eusync bring it?", "Let eusync bring it", { store.getPdf(f, agreed = true) }, { store.pdfAsk = null },
            text = "eureferences has no internet. eusync, which carries your record between your devices, brings “${f.name}” from where your computer put it, and only the PDFs you ask for. For that it is let into the folder where eureferences receives them. You are asked this once.")
    }

    androidx.compose.runtime.CompositionLocalProvider(LocalGo provides { p -> stack.add(p) }, LocalBacks provides backs) { Box(Modifier.fillMaxSize()
        // (the window's keys, [windowKey], for a host that has no window to hear them: a phone with a keyboard)
        .onKeyEvent { e -> windowKey(store, e) }) {
        LaunchedEffect(store.chipAsked) { if (store.chipAsked > 0) runCatching { chipFocus.requestFocus() } }
        // what went wrong while the list is what shows (a file dropped on it that is too large, or cannot be read): said where the
        // person is, as a word at the foot, since the list has no line of its own for it and it would otherwise be said nowhere
        LaunchedEffect(store.problem, stack.lastOrNull()) { val p = store.problem; if (p != null && stack.lastOrNull().let { it == null || it is Page.Work }) { store.chips.say(p); store.problem = null } }
        // a file that would not open: the reading page is left for where the person stood, and the work says why
        LaunchedEffect(store.readFailed) { if (store.readFailed != null && stack.lastOrNull() is Page.Read) back() }
        when (val p = stack.lastOrNull()) {
            null, is Page.Work -> LibraryScreen(store, selection, query, { query = it }, (p as? Page.Work)?.id, open = { page ->
                // one work at a time beside the list: the next takes the place of the last
                if (page is Page.Work && stack.lastOrNull() is Page.Work) stack.removeAt(stack.lastIndex)
                stack.add(page)
            }, close = { back() }, listOpen = listOpen, onList = { listOpen = it }, onNarrow = { narrow = it })
            is Page.Edit -> EditScreen(store, p.id, { dirty[0] = it }, back = ::back, saved = { id -> dirty[0] = false; store.editing = null; stack.removeAt(stack.lastIndex); if (stack.lastOrNull() is Page.Work) stack.removeAt(stack.lastIndex); stack.add(Page.Work(id)) })
            Page.BringIn -> BringInScreen(store, back = ::back)
            Page.Tags -> TagsScreen(store, back = ::back, show = { listOpen = true; query = ""; stack.clear() })
            Page.Document -> DocumentScreen(store, back = ::back)
            Page.Settings -> SettingsScreen(store, settings, back = ::back)
            Page.Styles -> StylesScreen(store, back = ::back)
            is Page.OwnStyle -> OwnStyleScreen(store, p.id, p.own, { dirty[0] = it }, back = ::back, saved = { dirty[0] = false; store.styling = null; stack.removeAt(stack.lastIndex) })
            is Page.Cite -> CiteScreen(store, p.ids, back = ::back)
            is Page.Read -> ReaderScreen(store, p, back = ::back)
            is Page.Online -> OnlineScreen(store, p.ids, back = ::back)
            Page.Published -> PublishedScreen(store, open = { stack.add(it) }, back = ::back)
        }
        EuChipHost(store.chips, Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp), toAction = chipFocus)
    } }
    // (the one ask for a note, whatever page it was begun on: turning a phone or making the window narrow draws other pages)
    store.noting?.let { n -> NoteAsk(store, n) { store.noting = null } }
    leave?.let { go -> EuConfirm(if (stack.lastOrNull() is Page.OwnStyle) "Leave without saving this style?" else "Leave without keeping what you typed?", "Leave", onConfirm = { leave = null; go() }, onDismiss = { leave = null }, destructive = true, dismiss = "Stay") }
}

/**
 * THE WINDOW'S KEYS, heard wherever the keyboard is and where it is nowhere (the desktop's window hands every key that
 * nothing inside took to this; the fourth walk: both were dead after any act that left nothing with the keyboard).
 * Ctrl+Z: the last thing done is taken back and said, act by act (a field that is being typed in keeps its own Ctrl+Z:
 * it answers first). F6: the keyboard goes to the chip's way back ("Undo", "Take it back") while one is shown, where
 * Enter presses it.
 */
fun windowKey(store: Store, e: androidx.compose.ui.input.key.KeyEvent): Boolean =
    if (e.type != KeyEventType.KeyDown) false
    else if (e.isCtrlPressed && !e.isShiftPressed && !e.isAltPressed && e.key == Key.Z) store.undoLast()
    else if (e.isCtrlPressed && !e.isAltPressed && (e.isShiftPressed && e.key == Key.Z || !e.isShiftPressed && e.key == Key.Y)) store.redoLast()
    else if (e.key == Key.F6) store.toChip()
    // Ctrl+F: the search of the library, from anywhere in it (in the reader it finds in the file, below)
    else if (e.isCtrlPressed && !e.isShiftPressed && !e.isAltPressed && e.key == Key.F && store.reading == null) { store.toSearch(); true }
    // (a file open in the reader, and nothing has the keyboard: the reader's keys all the same)
    else store.reading?.key(e) == true

/** An icon's word on a rest of the mouse; on a phone, on a hold. */
internal fun tip(store: Store): com.eumeter.look.EuTooltip = if (store.side.phone) { label, content -> com.eumeter.look.EuTooltipBox(label, mouse = false, content = content) } else EuMouseTooltip

@Composable
internal fun Quiet(text: String, modifier: Modifier = Modifier, centred: Boolean = false) {
    // (on a page and in an ask a quiet line can be selected and copied by itself ([LocalQuietSelects]). Each line its own, and
    // never the whole page around its buttons: inside one selection of a page, the second of two quick presses on a button
    // was taken for a double click on its word, and did nothing; seen in SpeedTest, 2026-12-25)
    // (on the computer a SelectionContainer stands inside a box of its own, and a weight given to it is lost: beside a longer sentence
    // "Merge all" was pushed off the page. So the weight is given to a box around it)
    if (LocalQuietSelects.current) Box(modifier, propagateMinConstraints = true) { SelectionContainer { QuietWords(text, if (centred) Modifier.fillMaxWidth() else Modifier, centred) } } else QuietWords(text, modifier, centred)
}
@Composable
private fun QuietWords(text: String, modifier: Modifier, centred: Boolean) = Text(text, modifier, textAlign = if (centred) androidx.compose.ui.text.style.TextAlign.Center else null, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
/** Whether a [Quiet] line is selectable by itself: on a page ([Sheet]) and in an ask, not inside a thing that is pressed as a whole. */
internal val LocalQuietSelects = androidx.compose.runtime.compositionLocalOf { false }
/** [content] with its quiet lines selectable (a page, an ask, a list that is read) or not (a row or card pressed as a whole). */
@Composable
internal fun QuietSelects(yes: Boolean, content: @Composable () -> Unit) = androidx.compose.runtime.CompositionLocalProvider(LocalQuietSelects provides yes, content = content)

/** A page read from top to bottom: one column of a width that reads well, scrolling, with the bar at the window's edge. */
@Composable
internal fun Sheet(gap: Int, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize()) {
        // (the quiet lines of a page can be selected and copied, each by itself: [Quiet])
        Box(Modifier.fillMaxSize().verticalScroll(scroll)) { QuietSelects(true) { Column(Modifier.padding(16.dp).widthIn(max = 720.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(gap.dp), content = content) } }
        SideBar(scroll)
    }
}

/** What went wrong, or what is being done; nothing when there is neither. */
@Composable
internal fun Now(store: Store, modifier: Modifier = Modifier) {
    val busy = store.busy; val problem = store.problem
    if (busy == null && problem == null) return
    LayoutRow(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (busy != null) { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Quiet(busy) }
        else SelectionContainer { Text(problem!!, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
internal fun Copied(store: Store, label: String, copy: () -> Unit, text: @Composable () -> Unit) {
    LayoutRow(Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f)) { Quiet(label); SelectionContainer { text() } }
        EuIconAction(Icons.Outlined.ContentCopy, "Copy", copy, tooltip = tip(store))
    }
}

// ── bringing in ──────────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BringInScreen(store: Store, back: () -> Unit) {
    val text = store.pasted
    Column(Modifier.fillMaxSize()) {
        EuTopBar("Bring in", back)
        Sheet(12) {
            Now(store)
            // What was GUESSED from lines that do not say what they are: shown as it was read, and kept only on the person's word.
            store.guess?.let { g ->
                val n = g.taken; var most by remember(g) { mutableStateOf(40) }
                SelectionContainer { Text("This does not say what it is, so each line was read as one work, by guess. Nothing is added yet: look at what was read. Leave out a line that is none, and put right what was misread.", style = MaterialTheme.typography.bodyLarge) }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { for (l in g.lines.take(most)) GuessedLine(l) }
                if (g.lines.size > most) TextButton({ most += 100 }) { EuLabel("Show more (${g.lines.size - most} not shown yet)") }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton({ store.guessed(true) }, enabled = store.busy == null && n > 0) { EuLabel(if (n == 1) "Add this 1 work" else "Add these $n works") }
                    TextButton({ store.guessed(false) }) { EuLabel("Add nothing") }
                    if (g.lines.size > 2) TextButton({ val on = n == 0; for (l in g.lines) { l.take = on; l.touched = true } }) { EuLabel(if (n == 0) "Tick all" else "Untick all") }
                }
                HorizontalDivider()
            }
            store.brought?.let { b ->
                SelectionContainer { Text(b.words(), style = MaterialTheme.typography.bodyLarge) }
                // (above what may be two hundred lines, or they are not seen)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(back) { EuLabel("See the library") }
                    if (b.removedBefore > 0) TextButton({ store.bringBackDeleted() }) { EuLabel("Bring the deleted ones back too") }
                    if (b.change != null) TextButton({ store.unbring() }, enabled = store.busy == null) { EuLabel("Take all of it back") }
                }
                if (store.corrections.isNotEmpty()) Corrections(store)
                // what changed, thing by thing: which folder, which work
                Changed(b.details)
                if (b.yours.isNotEmpty() && b.yours !== store.zoteroYours) { Quiet("What stands as you have it here:"); Changed(b.yours) }
                for (l in b.left) SelectionContainer { Quiet(l) }
                HorizontalDivider()
            }
            val free = store.busy == null && store.damaged == null
            // (the folder is chosen in the one chooser of folders, with its field that finds: never a drop-down of hundreds)
            if (store.arrangement.folders.any { it.find == null }) FolderPick(store, "Also put everything that comes in into one folder", store.into.takeIf { i -> store.arrangement.folder(i)?.find == null && store.arrangement.folder(i) != null } ?: "", "No", about = "Folders it brings with it come too.") { store.into = it }
            if (!store.side.phone) {
            ZoteroPart(store, free)
            HorizontalDivider()
            }
            // a phone: the library on the computer, seen here, comes before a file, which is a copy made once
            if (store.side.phone && !store.carrying) {
                LaunchedEffect(Unit) { store.askCarry() }
                EuSection("From your computer, through eusync", "One library on both devices: the folders, tags and notes of the library on your computer are here as they are there, and what you change on either is on the other. Works you already have here are not added twice: a work that is in both is one, and what you changed here is kept. The PDFs stay on the computer until you ask for one.")
                val why = store.carryCan
                if (!why.isNullOrEmpty()) SelectionContainer { Quiet(why) }
                FilledTonalButton({ store.carry(true); back() }, enabled = free && why == "") { EuLabel("See my library here") }
                HorizontalDivider()
            }
            EuSection("From a file", (if (store.side.phone) "A copy made once: it does not follow what is changed later on the computer. " else "") + "What Zotero, Mendeley, EndNote, PubMed or a database exports: BibTeX and BibLaTeX (.bib), CSL JSON (.json), RIS (.ris), Zotero RDF (.rdf), EndNote (.enw, .xml) or PubMed (.nbib). Of these only Zotero RDF and eureferences’ own file carry folders. " +
                if (store.side.phone) "Your library from the computer: there, the gear, Export the library, eureferences, then open that file here, folders and all. Again later, only what is new or different comes in." else "You can also drop it on this window.")
            FilledTonalButton({ store.side.pickFiles("Choose library files", true) { store.fromFiles(it) } }, enabled = free) { EuLabel("Choose a file") }
            HorizontalDivider()
            EuSection("From text", "Paste BibTeX, RIS, or a reference list as it stands in a paper, one work a line.")
            EuOutlinedTextField(text, { store.pasted = it }, Modifier.fillMaxWidth().heightIn(min = 96.dp), minLines = 4, maxLines = 12, placeholder = { Text("Okafor, J. A. (2019). Tidal memory in…") })
            FilledTonalButton({ store.fromText(text) }, enabled = free && text.isNotBlank()) { EuLabel("Bring this in") }
            // a computer only: a phone has no record to ask
            if (store.side.records.isNotEmpty()) {
                var typed by remember { mutableStateOf("") }; val records = store.side.records
                HorizontalDivider()
                EuSection("By its number", records.joinToString(" ") { "A ${it.idName}: ${it.name} (${it.host}) is asked for the one work that has it." } + " Only when you press the button, and not before. The address is all that is sent; it says the program is called “eureferences” and nothing of you.")
                EuOutlinedTextField(typed, { typed = it; store.forgetId() }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("10.1234/abcd.5678") })
                val ask = store.idAsk(typed); val address = ask?.second
                if (address != null) SelectionContainer { Quiet("What is sent: $address") }
                FilledTonalButton({ store.askId(typed) }, enabled = free && ask != null) { EuLabel(if (ask == null) "Ask for it" else "Ask ${ask.first.name} for it") }
                store.idFound?.let { res ->
                    val w = res.record
                    when {
                        res.failed != null -> SelectionContainer { Text(res.failed!!, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
                        w == null -> Quiet("${res.source} knows no work with this number.")
                        else -> {
                            SelectionContainer { Text(store.listOf(listOf(w)).firstOrNull()?.text ?: w.title, style = MaterialTheme.typography.bodyLarge) }
                            FilledTonalButton({ store.addFound() }, enabled = free) { EuLabel("Add it to the library") }
                        }
                    }
                }
            }
        }
    }
}

/** What a reading changed, each thing by its name; the first forty, and how many more. */
/** One line read by guess: ticked, what was made of it, the words it came from, and its fields to put right. */
/** Entries that may be works here, put right in the file since: ticked, the work takes what the file says; else both stay. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Corrections(store: Store, /** How many stand open at first: few where something else waits below them. */ few: Int = 40) {
    val l = store.corrections; val n = l.count { it.take }; var most by remember(few) { mutableStateOf(few) }
    SelectionContainer { Text(if (l.size == 1) "A file says something else of this work than what is here, or has an entry under its key that may be this work put right. Nothing was replaced. Tick it to take what the file says; your notes, tags and folders stay." else
        "A file says something else of these ${l.size} works than what is here, or has entries under their keys that may be these works put right. Nothing was replaced. Tick those that are to take what the file says; your notes, tags and folders stay.", style = MaterialTheme.typography.bodyLarge) }
    // (above the list: under two hundred lines nobody finds them)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton({ store.putRight() }, enabled = store.busy == null && n > 0) { EuLabel(if (n == 0) "Put the ticked ones right" else if (n == 1) "Put this 1 work right" else "Put these $n works right") }
        TextButton({ store.keepBoth() }, enabled = store.busy == null) { EuLabel("Keep all as they are") }
        if (l.size > 2) TextButton({ val on = n == 0; for (c in l) c.take = on }) { EuLabel(if (n > 0) "Untick all" else if (l.size > most) "Tick all ${l.size}, also the ${l.size - most} not shown" else "Tick all ${l.size}") }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { for (c in l.take(most)) LayoutRow(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, com.eumeter.look.EuShapes.Card).padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.Checkbox(c.take, { c.take = it }, Modifier.testTag("correct-${c.it.old}")); Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) { SelectionContainer { Text(c.it.title, style = MaterialTheme.typography.bodyMedium) }; for (x in c.it.lines) Quiet(x) }
    } }
    if (l.size > most) TextButton({ most += 100 }) { EuLabel("Show more (${l.size - most} not shown yet)") }
}

@Composable
private fun GuessedLine(l: Store.GuessLine) {
    var open by remember(l) { mutableStateOf(false) }; val w = l.work; val F = com.eumeter.eureferences.Fields
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, com.eumeter.look.EuShapes.Card).padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 4.dp)) {
        LayoutRow(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.Checkbox(l.take, { l.take = it; l.touched = true }); Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                SelectionContainer { Text(w.title.ifEmpty { "no title" }, style = MaterialTheme.typography.bodyMedium, color = if (l.take) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant) }
                Quiet(listOf(if (w.authors.isEmpty()) "no author" else w.authors.joinToString("; ") { a -> if (a.given.isEmpty()) a.family else "${a.family}, ${a.given}" }, w.year?.toString() ?: "no year", w.container).filter { it.isNotEmpty() }.dotted())
                if (l.said.isNotEmpty()) Quiet("Read from: " + l.said.take(400))
            }
            TextButton({ open = !open }) { EuLabel(if (open) "Done" else "Put right") }
        }
        if (open) Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((k, name) in listOf("title" to "Title", "author" to "Authors, one a line: Family, Given", "issued" to "Date", "container-title" to "Published in")) {
                var v by remember(l) { mutableStateOf(F.show(k, l.csl[k])) }
                EuOutlinedTextField(v, { v = it; l.right(mapOf(k to it)) }, Modifier.fillMaxWidth().testTag("guess-$k"), label = { Text(name) }, singleLine = k != "author", maxLines = 6)
            }
        }
    }
}

@Composable
internal fun Changed(details: List<String>) {
    if (details.isEmpty()) return
    SelectionContainer { Column { for (l in details.take(40)) Quiet(l); if (details.size > 40) Quiet("And ${details.size - 40} more.") } }
}

/**
 * FROM ZOTERO, on a computer: Zotero's own folder, found by rule and shown before anything is read, or chosen by hand.
 * A copy of its database is read; the folder is never written to, and Zotero may be open. The older way, asking the
 * Zotero that is running, stays as the second way.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ZoteroPart(store: Store, free: Boolean) {
    val p = store.zoteroPlace; val read = store.zoteroReadAt.isNotEmpty()
    EuSection("From Zotero", "Your whole Zotero library: its collections as folders, nested as they are, with tags, notes, related works and the PDFs and other files of each work, which stay where Zotero keeps them. eureferences reads a copy of Zotero's database out of Zotero's own folder. Zotero can be open or closed, and nothing in its folder is ever changed. Read it again whenever you like: what is new or different in Zotero comes in, what you changed here stays, and nothing comes in twice.")
    when {
        !store.zoteroLooked -> Quiet("Looking for Zotero's folder…")
        p == null -> Quiet("No Zotero folder was found on this computer. Looked for: the folder Zotero's own settings name, Zotero in your home folder, and where Flatpak and Snap put it. If yours is somewhere else, choose it.")
        else -> { Copied(store, "Zotero's folder, found as ${p.how}", { store.copy(p.dir.path, "Folder") }) { Text(p.dir.path, style = MaterialTheme.typography.bodyLarge) }
            if (!p.there) Quiet("There is no zotero.sqlite in it, so there is nothing to read there.") }
    }
    if (read) SelectionContainer { Quiet("Last read ${store.zoteroWhen()}. ${store.zoteroSaid}") }
    if (read && store.brought == null) Changed(store.zoteroDetails)
    // the figures, to hold against Zotero's own: there, click a library, click into the list of items and press Ctrl+A, and Zotero says how many are selected
    // the figures to hold against Zotero's own, a line each: what Zotero counts, then what "All works" here is made of
    if (read && store.zoteroCounted.isNotEmpty()) SelectionContainer { Column {
        val (head, each) = store.zoteroCounted.removeSuffix(".").split(": ", limit = 2).let { it[0] to it.getOrElse(1) { "" }.split("; ").filter { x -> x.isNotBlank() } }
        Quiet("$head:"); for (l in each) Quiet("    $l")
        Quiet("Here, All works is ${store.rows.size}:"); for ((what, n) in store.zoteroHere) Quiet("    " + (if (what == "Not in Zotero") "Not in Zotero (typed here, or from a file)" else what) + ": $n")
        Quiet("Items and files on their own are works here. Notes on their own are under “Notes on their own” (${store.arrangement.loose.size}).")
    } }
    store.zoteroProblem?.takeIf { it != store.problem }?.let { SelectionContainer { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) } }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton({ store.readZotero() }, enabled = free && p?.there == true && !store.zoteroReading) { EuLabel(if (read) "Read Zotero again" else "Read my Zotero library") }
        TextButton({ store.chooseZotero() }, enabled = free) { EuLabel(if (p == null) "Choose Zotero's folder…" else "Choose another folder…") }
    }
    if (store.zoteroYours.isNotEmpty()) { Quiet("Kept as you changed it here, where Zotero now says something else:"); for (l in store.zoteroYours.take(40)) SelectionContainer { Quiet(l) }
        if (store.zoteroYours.size > 40) Quiet("And ${store.zoteroYours.size - 40} more.") }
    if (store.brought == null) for (l in store.zoteroLeft) SelectionContainer { Quiet(l) }
    var more by remember { mutableStateOf(false) }
    TextButton({ more = !more }) { EuLabel(if (more) "Fewer ways" else "Another way: ask the Zotero that is open") }
    if (more) {
        Quiet("Zotero has to be open on this computer, with “Allow other applications on this computer to communicate with Zotero” switched on in its Settings, Advanced. It is asked for the same library over a connection that never leaves this computer. Files that Zotero keeps in its own storage come more surely by the folder above.")
        TextButton({ store.fromZotero() }, enabled = free) { EuLabel("Ask the open Zotero") }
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
                        // (the new document's own count, beside the one below, which is of the document that was opened and is as it was)
                        r.file?.let { Quiet("The new document has ${if (r.live == 1) "1 live citation" else "${r.live} live citations"}.") }
                        if (r.left.isNotEmpty()) { Text("Left as they were:", style = MaterialTheme.typography.bodyMedium); for (l in r.left) Quiet(l) }
                    }
                }
                r.file?.let { f -> FilledTonalButton({ store.side.open(f.toURI().toString()) }) { EuLabel("Open it") } }
                // (a line of the list was changed by hand: the list was left, and is written only when the person says so. Another new file; the document itself is as it was)
                if (r.left.any { it.startsWith("The list has ") && "changed by hand since it was written" in it }) store.restyledTo?.let { to -> TextButton({ store.restyle(to, listOver = true) }, enabled = store.busy == null) { EuLabel("Write it again, the list too (those changes go)") } }
                HorizontalDivider()
            }
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    fun n(k: Int, one: String, many: String) = "$k ${if (k == 1) one else many}"
                    if (store.docResult?.file != null) Quiet("“${d.file.name}”, the document you opened, is as it was:")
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
            if (d.preprints.isNotEmpty()) { HorizontalDivider(); DocPreprints(store, d.preprints) }
            HorizontalDivider()
            EuSection("What the citations and the list say about each other")
            if (d.report.issues.isEmpty()) Quiet(if (d.report.citations.isEmpty()) "No citations were found in the text." else "Every citation has its entry, and every entry is cited.")
            else SelectionContainer { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { for (i in d.report.issues) Text(com.eumeter.eureferences.EditorRules.words(i.message), style = MaterialTheme.typography.bodyMedium) } }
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
        EuSettingsGroup("writing", "Writing", "The style and the language citations and lists are written in.", Icons.Outlined.FormatQuote, listOf(EuSetting("Style", "apa harvard chicago vancouver ieee mla citation csl journal own"), EuSetting("Language", "english french german japanese locale"), EuSetting("When a preprint has been published", "preprint published version arxiv biorxiv cite journal"))) {
            EuSettingAnchor("Style") { StylePick(store) }
            Quiet("The same choice as in the gear, on a work's page and on a document's. Press it to search the styles, add some from a file, or make one of your own.")
            EuSettingAnchor("Language") { Pick("Language", listOf("" to "the style's own") + languages(store), store.language, about = "The words a style writes itself: “and”, “pp.”, the months.") { store.takeLanguage(it) } }
            EuSettingAnchor("When a preprint has been published") { com.eumeter.look.EuSwitchRow("When a preprint has been published", store.preferPublished, { store.preferPublished(it) }, about = "A document that cites a preprint is told of its published version, citation by citation, and nothing is changed until you say so. Off: a preprint is cited as the preprint. One work can be set the other way under “Preprints and their published versions”.") }
        },
        EuSettingsGroup("library", "Your library", "Where it is kept, and taking it elsewhere.", Icons.Outlined.LibraryBooks, listOf(EuSetting("Where it is kept", "folder file json"), EuSetting("Export the library", "bibtex biblatex ris rdf json zotero backup folders"), EuSetting("Zotero", "zotero read again start collections folder"), EuSetting("The same library on your devices", "sync eusync phone computer carry devices same conflict"), if (store.side.phone) EuSetting("PDFs on this phone", "pdf download storage space remove eusync") else EuSetting("PDFs for the phone", "pdf download eusync lend carry"), EuSetting("Start again", "empty library blank fresh reset clear delete all"))) {
            EuSettingAnchor("Where it is kept") {
                Column { Text("Where it is kept", style = MaterialTheme.typography.bodyMedium); SelectionContainer { Quiet(if (store.side.phone) "Inside eureferences on this phone, in eusafe's backups when you make them. Export it to take it to a computer or another program." else "${store.dir.path}/library.json, a plain CSL JSON file that Zotero and other programs read. Folders, tags, notes and links stand in arrangement.json beside it, what you deleted in bin.json, and what Zotero last said in brought.json.") } }
            }
            Spacer(Modifier.height(8.dp))
            EuSettingAnchor("Export the library") { Column { for (o in com.eumeter.eureferences.Out.entries) EuNavRow("Export: " + o.label, { store.export(null, o) }, about = o.about) } }
            Spacer(Modifier.height(8.dp))
            EuSettingAnchor("The same library on your devices") { CarryPart(store) }
            // a computer only: Zotero's own folder, read again by itself for a library that came from it
            if (!store.side.phone) EuSettingAnchor("A work dragged out of the window") {
                com.eumeter.look.EuSwitchRow("Dragged out, a work is its citation in the text", store.dragCites, { store.dragCites(it) },
                    about = "Off: a work dragged into a document, a mail or a note arrives as its full entry, as the list of works writes it in the style that is set (Zotero does the same). On: it arrives as it is cited in a sentence, such as (Okafor & Ferreira, 2024).")
            }
            Spacer(Modifier.height(8.dp))
            if (!store.side.phone) EuSettingAnchor("Zotero") {
                com.eumeter.look.EuSwitchRow("Read Zotero again when eureferences opens", store.zoteroAuto, { store.zoteroAuto(it) },
                    about = "For a library that came from Zotero: when Zotero's database has changed since the last reading, it is read again as eureferences opens, so what you add or change in Zotero is here too. Zotero is only ever read. Off, it is read when you press “Read again” at the foot of the folders, or on Bring in." +
                        (store.zoteroPlace?.let { "\nZotero's folder: ${it.dir.path}" } ?: "") + (if (store.zoteroReadAt.isNotEmpty()) "\nLast read ${store.zoteroWhen()}." else ""))
            }
            Spacer(Modifier.height(8.dp))
            if (store.side.phone) EuSettingAnchor("PDFs on this phone") {
                val here = store.pdfs.filterValues { it is PdfAt.Here }; val total = here.values.sumOf { (it as PdfAt.Here).size }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("PDFs on this phone", style = MaterialTheme.typography.bodyMedium)
                    Quiet(if (here.isEmpty()) "None. A work's PDF stays on your computer until you press “Get the PDF” on its page; then eusync brings that one, and it stays here until you remove it."
                        else "${here.size} PDF${if (here.size == 1) "" else "s"}, ${com.eumeter.eureferences.PdfCarry.size(total)}. Each came because you asked for it, and stays until you remove it. What you marked in it stays either way.")
                    for ((hash, at) in here) { val f = store.rows.firstNotNullOfOrNull { r -> r.about.files.firstOrNull { it.hash == hash } }
                        LayoutRow(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) { Text(f?.name ?: "A PDF no work links to any more", style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis); Quiet(com.eumeter.eureferences.PdfCarry.size((at as PdfAt.Here).size)) }
                            TextButton({ store.letGoPdf(listOf(hash)) }) { EuLabel("Remove") }
                        } }
                    if (here.size > 1) TextButton({ store.letGoPdf(here.keys.toList()) }) { EuLabel("Remove all ${here.size} from this phone") }
                }
            } else EuSettingAnchor("PDFs for the phone") {
                Column {
                    com.eumeter.look.EuSwitchRow("PDFs for the phone", store.lending, { store.lend(it) }, about = "eusync keeps your linked PDFs where your phone can get one when you ask for it there. None goes to the phone before that. They take room in the place eusync carries to; switched off, that room is given back.")
                    if (store.lendSaid.isNotEmpty()) SelectionContainer { Quiet(store.lendSaid) }
                    val mine = store.lendAsk
                    if (store.lending && mine.isNotEmpty()) Column(Modifier.fillMaxWidth().padding(top = 6.dp).background(MaterialTheme.colorScheme.surfaceVariant, com.eumeter.look.EuShapes.Card).padding(start = 12.dp, top = 8.dp, bottom = 4.dp, end = 4.dp)) {
                        Text(if (mine.size == 1) "1 PDF is not shared yet" else "${mine.size} PDFs are not shared yet", style = MaterialTheme.typography.bodyMedium)
                        Quiet("Another of your devices linked ${if (mine.size == 1) "it" else "them"}, and the file here is not the one it knew: it was changed here (marked up in another program, say), or it is a different file in the same place. Are these files yours to share?")
                        SelectionContainer { Column { for ((id, f) in mine.take(20)) Quiet((store.row(id)?.work?.title ?: "").take(80).ifEmpty { "(no title)" } + ": " + f.path); if (mine.size > 20) Quiet("And ${mine.size - 20} more.") } }
                        LayoutRow(verticalAlignment = Alignment.CenterVertically) { Spacer(Modifier.weight(1f)); TextButton({ store.lendMine() }, enabled = store.busy == null) { EuLabel(if (mine.size == 1) "It is mine, share it" else "They are mine, share all ${mine.size}") } }
                    }
                    Spacer(Modifier.height(10.dp))
                    // counted when the page is opened: what it would take is said before anything is copied
                    LaunchedEffect(Unit) { store.planPdfs() }
                    Text("Bring my PDFs over", style = MaterialTheme.typography.bodyMedium)
                    val p = store.pdfPlan
                    SelectionContainer { Quiet(when {
                        p == null -> "Counting your linked PDFs…"
                        p.all == 0 -> "No work has a PDF linked yet."
                        else -> "${p.all} linked PDF${if (p.all == 1) "" else "s"}: ${p.own} in eureferences’ own folder (${com.eumeter.eureferences.PdfCarry.size(p.ownBytes)}), ${p.toBring} elsewhere (${com.eumeter.eureferences.PdfCarry.size(p.bytes)}; ${p.zotero} of them in Zotero’s folder)" + (if (p.missing > 0) ", ${p.missing} not on this computer" else "") + ".\n" +
                            (if (p.toBring == 0) "Nothing is left to bring over." else "Bringing them over copies each into ${store.ownPdfs.path}, so your library no longer leans on Zotero’s folder. It takes ${com.eumeter.eureferences.PdfCarry.size(p.bytes)} more on this computer (${com.eumeter.eureferences.PdfCarry.size(p.free)} are free) and, with eusync, ${com.eumeter.eureferences.PdfCarry.size(p.bytes + p.ownBytes)} in the place eusync carries to. Zotero’s files are read and never changed, moved or deleted. It can be stopped and goes on from where it was.")
                    }) }
                    LayoutRow(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (store.bringing) TextButton({ store.stopBringing() }) { EuLabel("Stop") }
                        else if (p != null && p.toBring > 0) FilledTonalButton({ store.bringPdfs() }) { EuLabel("Bring ${p.toBring} PDF${if (p.toBring == 1) "" else "s"} over") }
                        if (store.bringSaid.isNotEmpty()) SelectionContainer { Quiet(store.bringSaid) }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            EuSettingAnchor("Start again") { StartAgainPart(store) }
        },
        EuSettingsGroup("about", "About", "What it reaches, and what it never does.", Icons.Outlined.Info, listOf(EuSetting("No internet", "network offline privacy zotero"))) {
            EuSettingAnchor("No internet") {
                Column { Text("No internet", style = MaterialTheme.typography.bodyMedium)
                    Quiet((if (store.side.phone) "eureferences has no internet on this phone, and asks for no permission. " else "eureferences reads your own Zotero's folder on this computer, and changes nothing in it. Beyond this computer it asks only when you press “Check online” and then “Ask”, after showing to whom and every address that is sent. ") + "Opening a work's page in the browser is the browser's doing. Citations are matched by rules, and what is not sure is left for you.") }
            }
        },
    ), pages, onBack = back)
}

/** The one way to begin anew ([StartAgain]): what it does in a sentence, a button, asked once. */
@Composable
private fun StartAgainPart(store: Store) {
    var asking by remember { mutableStateOf(false) }
    val all = "Works, folders, tags, notes and what you marked in PDFs leave eureferences on " + (if (store.carrying) "all your devices" else if (store.side.phone) "this phone, and on no other device" else "this computer, and on no other device") + "; what is here is set aside in a dated folder in eureferences' own, not deleted."
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Start again", style = MaterialTheme.typography.bodyMedium)
        Quiet(all)
        androidx.compose.material3.FilledTonalButton(onClick = { asking = true }) { EuLabel("Start again with an empty library") }
        store.asides.lastOrNull()?.let { SelectionContainer { Quiet("Last set aside: " + if (store.side.phone) it.name else it.path) } }
    }
    if (asking) EuConfirm("Start again with an empty library?", "Start again", { asking = false; store.startAgain() }, { asking = false }, destructive = true,
        text = all + " Zotero itself is not changed." + if (store.carrying) " Each of your other devices does the same when eusync next reaches it. One whose eureferences is not up to date keeps what it has until it is." else "")
}

/** "The same library on your devices": the switch, which devices have what, what came last, and the fields two devices changed at once. */
@Composable
private fun CarryPart(store: Store) {
    fun day(at: String) = at.take(16).replace('-', '/').replace('T', ' ')
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        com.eumeter.look.EuSwitchRow("The same library on your devices", store.carrying, { store.carry(it) },
            about = "eusync carries what you change here to your other devices and brings what you changed there: works, folders, tags, notes and what you marked in a PDF. Turn it on first on the device whose library is the right one. A device that joins later takes that library and adds what only it has. Off, nothing of the library leaves this device, and exporting it stays the way to take it elsewhere.")
        if (store.carrySaid.isNotEmpty()) SelectionContainer { Quiet(store.carrySaid) }
        if (!store.carrying) return@Column
        // each other device on a line of its own, with the way to take one that is no longer used off the list
        var forgetting by remember { mutableStateOf<com.eumeter.eureferences.LibrarySync.Device?>(null) }
        for (d in store.carryDevices) LayoutRow(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { SelectionContainer { Quiet(d.name + ": " + (if (d.waiting == 0) "has everything you changed here." else if (d.waiting == 1) "1 change of yours has not reached it yet." else "${d.waiting} changes of yours have not reached it yet.")) } }
            TextButton({ forgetting = d }) { EuLabel("Forget this device") }
        }
        forgetting?.let { d ->
            com.eumeter.look.EuConfirm("Forget ${d.name}?", "Forget", { forgetting = null; store.forget(d) }, { forgetting = null },
                text = "For a device you no longer use. It leaves this list, here and on your other devices. Nothing in your library changes, and what was changed on ${d.name} stays. If ${d.name} is used again with this still switched on there, it comes back to the list by itself, and what it had changed and not yet sent comes with it.")
        }
        SelectionContainer { Quiet(buildString {
            if (store.carryDevices.isEmpty()) append("No other device carries this library yet. Turn this on in eureferences there too" + (if (store.side.phone) "." else "; eusync on this computer takes what is written here with your record."))
            if (store.carryHeld.isNotEmpty()) append((if (isEmpty()) "" else "\n") + store.carryHeld)
            if (store.carryLooked.isNotEmpty()) append("\nLooked ${day(store.carryLooked)}.")
            store.carryNews?.let { n -> append("\nLast brought, ${day(n.at)}: " + n.lines.joinToString(" ")) }
        }) }
        val lost = store.carryLost
        if (lost.isNotEmpty()) Column(Modifier.fillMaxWidth().padding(top = 6.dp).background(MaterialTheme.colorScheme.surfaceVariant, com.eumeter.look.EuShapes.Card).padding(start = 12.dp, top = 8.dp, bottom = 4.dp, end = 4.dp)) {
            val notes = lost.sumOf { it.notes.size }; val filed = lost.sumOf { it.folders.size }
            Text(listOfNotNull(if (notes == 0) null else if (notes == 1) "1 note" else "$notes notes", if (filed == 0) null else if (filed == 1) "1 filing in a folder" else "$filed filings in folders").joinToString(" and ") + " that went missing can come back", style = MaterialTheme.typography.bodyMedium)
            Quiet("An earlier version could take your own notes, and works out of your own folders, when it read Zotero. What your devices carried still holds these. Some of them you may have taken off yourself: look, and say. You are asked once.")
            SelectionContainer { Column { for (x in lost.take(20)) Quiet((store.row(x.work)?.work?.title ?: "").take(90).ifEmpty { "(no title)" } + ": " + (x.notes.map { "“${it.text.take(80)}”" } + x.folders.mapNotNull { f -> store.arrangement.folder(f)?.let { "in “${it.name}”" } }).joinToString(", ")); if (lost.size > 20) Quiet("And ${lost.size - 20} more works.") } }
            LayoutRow(verticalAlignment = Alignment.CenterVertically) { Spacer(Modifier.weight(1f)); TextButton({ store.lostBack(false) }, enabled = store.busy == null) { EuLabel("Leave them") }; TextButton({ store.lostBack(true) }, enabled = store.busy == null) { EuLabel("Bring them back") } }
        }
        val l = store.carryDiffers
        if (l.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(if (l.size == 1) "1 field stands one way and was another" else "${l.size} fields stand one way and were another", style = MaterialTheme.typography.bodyMedium)
            Quiet("Changed on two devices before either knew of the other, or different here when this device joined. Nothing was dropped: what stands is the later one, and the other is here until you say which it is to be.")
            for (d in l.take(40)) { val r = store.row(d.work)
                Column(Modifier.fillMaxWidth().padding(top = 6.dp).background(MaterialTheme.colorScheme.surfaceVariant, com.eumeter.look.EuShapes.Card).padding(start = 12.dp, top = 8.dp, bottom = 4.dp, end = 4.dp)) {
                    SelectionContainer { Column {
                        Text((r?.work?.title ?: d.work).ifEmpty { "(no title)" } + ": " + com.eumeter.eureferences.Fields.label(com.eumeter.eureferences.Json.text(r?.item?.csl?.get("type")), d.field), style = MaterialTheme.typography.bodyMedium)
                        Quiet("Stands: " + com.eumeter.eureferences.Fields.show(d.field, d.kept).ifEmpty { "(empty)" })
                        Quiet((if (d.joined) "This device had: " else "The other: ") + com.eumeter.eureferences.Fields.show(d.field, d.other).ifEmpty { "(empty)" })
                    } }
                    LayoutRow(verticalAlignment = Alignment.CenterVertically) { Spacer(Modifier.weight(1f)); TextButton({ store.settle(listOf(d), true) }) { EuLabel("Take the other") }; TextButton({ store.settle(listOf(d), false) }) { EuLabel("Keep what stands") } }
                } }
            if (l.size > 1) LayoutRow(verticalAlignment = Alignment.CenterVertically) { TextButton({ store.settle(l, false) }) { EuLabel("Keep what stands in all ${l.size}") }; TextButton({ store.settle(l, true) }) { EuLabel("Take the other in all ${l.size}") } }
        }
    }
}
