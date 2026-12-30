package com.eumeter.eureferences.shared

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row as LayoutRow
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Link
import com.eumeter.look.EuMenu
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.foundation.layout.height
import com.eumeter.eureferences.Fields
import com.eumeter.eureferences.Formatter
import com.eumeter.eureferences.Json
import com.eumeter.eureferences.Note
import com.eumeter.eureferences.Placed
import com.eumeter.eureferences.Style
import com.eumeter.look.EuConfirm
import com.eumeter.look.EuIconAction
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuMenuItem
import com.eumeter.look.EuOutlinedTextField
import com.eumeter.look.EuShapes
import com.eumeter.look.EuTopBar

// ── one work ─────────────────────────────────────────────────────────────

@Composable
private fun Part(words: String, more: @Composable RowScope.() -> Unit = {}) = LayoutRow(Modifier.fillMaxWidth().heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
    EuLabel(words, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall); more()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WorkPane(store: Store, r: Row, modifier: Modifier, onBack: (() -> Unit)?, open: (Page) -> Unit, close: () -> Unit, ask: (Ask) -> Unit) {
    val w = r.work; val a = store.arrangement; val one = setOf(r.id); val c = MaterialTheme.colorScheme
    var relating by remember(r.id) { mutableStateOf(false) }
    // 1: this work is the preprint and its published version is picked; 2: the other way round
    var versioning by remember(r.id) { mutableStateOf(0) }
    // (beside the list in a window on half a screen the pane is narrow: Edit and Delete then stand in the menu, so the short title is read and not the icons)
    androidx.compose.foundation.layout.BoxWithConstraints(modifier) { val tight = maxWidth < 340.dp
    Column(Modifier.fillMaxSize()) {
        EuTopBar(Formatter.authorsInText(w, Style.APA7, narrative = true) + (w.year?.let { " $it" } ?: ""), onBack, titleLines = 2) {
            if (!tight) EuIconAction(EuIcons.Edit, "Edit", { open(Page.Edit(r.id)) }, tooltip = tip(store))
            if (!tight) EuIconAction(EuIcons.Delete, "Delete", { ask(Ask.Delete(one)) }, tint = c.error, tooltip = tip(store))
            Box { var more by remember { mutableStateOf(false) }
                EuIconAction(EuIcons.More, "More", { more = true }, tooltip = tip(store))
                EuMenu(more, { more = false }) {
                    if (tight) EuMenuItem(text = { EuLabel("Edit") }, onClick = { more = false; open(Page.Edit(r.id)) })
                    if (store.side.records.isNotEmpty()) EuMenuItem(text = { EuLabel("Check online…") }, onClick = { more = false; open(Page.Online(listOf(r.id))) })
                    EuMenuItem(text = { EuLabel("Export…") }, onClick = { more = false; ask(Ask.Export(one, null)) })
                    if (store.publishedOf(r.id) == null && store.preprintsOf(r.id).isEmpty()) EuMenuItem(text = { EuLabel("This is the preprint of…") }, onClick = { more = false; versioning = 1 })
                    if (store.publishedOf(r.id) == null) EuMenuItem(text = { EuLabel("Its preprint is…") }, onClick = { more = false; versioning = 2 })
                    EuMenuItem(text = { EuLabel("Folders…") }, onClick = { more = false; ask(Ask.Folders(one)) })
                    EuMenuItem(text = { EuLabel("Tags…") }, onClick = { more = false; ask(Ask.Tags(one)) })
                    if (tight) { HorizontalDivider(); EuMenuItem(text = { EuLabel("Delete…", color = c.error) }, onClick = { more = false; ask(Ask.Delete(one)) }) }
                } }
            if (onBack == null) EuIconAction(EuIcons.Close, "Close", close, tooltip = tip(store))
        }
        val scroll = remember(r.id) { ScrollState(0) }
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // what a work is known by, in the order it is read: its title, who wrote it, when and where, what it says; then its file
                SelectionContainer { Text(w.title.ifEmpty { "(no title)" }, Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleMedium.byContent()) }
                val people = remember(r) { Fields.show("author", r.item.csl["author"]).lines().filter { it.isNotBlank() } }
                var everyone by remember(r.id) { mutableStateOf(false) }
                // (a list of thousands opened whole: the way to fold it again is at its top too, not only below the last name)
                if (everyone && people.size > 30) TextButton({ everyone = false }, Modifier.height(30.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)) { EuLabel("Fewer") }
                if (people.isNotEmpty()) SelectionContainer { Text(if (everyone || people.size <= 6) people.joinToString("; ") else people.take(5).joinToString("; ") + "; and ${people.size - 5} more", style = MaterialTheme.typography.bodyMedium) }
                if (people.size > 6) TextButton({ everyone = !everyone }, Modifier.height(30.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)) { EuLabel(if (everyone) "Fewer" else "All ${people.size} authors") }
                val when2 = listOf(w.year?.toString().orEmpty(), w.container.ifEmpty { w.publisher }, listOf(Fields.show("volume", r.item.csl["volume"]), Fields.show("issue", r.item.csl["issue"]).let { if (it.isBlank()) "" else "($it)" }).joinToString("").trim(), Fields.show("page", r.item.csl["page"])).filter { it.isNotBlank() }
                if (when2.isNotEmpty()) SelectionContainer { Text(when2.dotted(), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant) }
                val says = remember(r) { Fields.show("abstract", r.item.csl["abstract"]).trim() }
                var whole by remember(r.id) { mutableStateOf(false) }
                if (says.isNotEmpty()) { SelectionContainer { Text(says, style = MaterialTheme.typography.bodyMedium, maxLines = if (whole) Int.MAX_VALUE else 6, overflow = TextOverflow.Ellipsis) }
                    if (says.length > 320) TextButton({ whole = !whole }, Modifier.height(30.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)) { EuLabel(if (whole) "Less of the abstract" else "The whole abstract") } }
                val address = if (w.doi.isNotEmpty()) "https://doi.org/${w.doi}" else w.url
                // the work's own file first (Jim, 2026-12-23: "its not showing that i have pdfs its just offering open in browser"):
                // in the person's own program for it, straight from where it is; its page on the web is the second way
                // (a phone too: there the file is on the computer until it is asked for, and the button at the top says which it is)
                val phone = store.side.phone; val main = store.mainFile(r); val why = main?.takeIf { !phone }?.let { store.whyAway(it) }; val at = main?.takeIf { phone }?.let { store.pdfAt(it) }
                val web = address.startsWith("http://") || address.startsWith("https://")
                if (main != null || web) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    // a PDF opens in the reader here, as the file's row under it does; the person's own program for it is the button beside it
                    val inHere = main != null && !phone && why == null && store.reads(main) && store.pdfAt(main) == PdfAt.Plain
                    if (main != null && !phone) FilledTonalButton({ if (inHere) { store.read(r.id, main); open(Page.Read(r.id, main.path)) } else store.openOwn(main) }, enabled = why == null) { EuLabel(if (main.pdf) "Open the PDF" else "Open the file") }
                    if (inHere && main != null) TextButton({ store.openOwn(main) }) { EuLabel("Open outside") }
                    if (main != null && phone) when (at) {
                        is PdfAt.Away -> FilledTonalButton({ store.getPdf(main) }) { EuLabel("Get the PDF (${com.eumeter.eureferences.PdfCarry.size(at.size)})") }
                        is PdfAt.Coming -> FilledTonalButton({}, enabled = false) { EuLabel("Coming: ${at.have} of ${at.of} parts") }
                        is PdfAt.Here, PdfAt.Plain -> FilledTonalButton({ if (store.reads(main)) { store.read(r.id, main); open(Page.Read(r.id, main.path)) } else if (!store.side.openFile(main.path)) store.chips.say("It is not there any more: ${main.path}") }) { EuLabel(if (main.pdf) "Open the PDF" else "Open the file") }
                        else -> {}
                    }
                    if (main != null && !phone && why == null) TextButton({ store.side.showInFolder(main.path) }) { EuLabel("Show in its folder") }
                    if (web) { if (main != null) TextButton({ store.side.open(address) }) { EuLabel("Open in the browser") } else FilledTonalButton({ store.side.open(address) }) { EuLabel("Open in the browser") } }
                }
                if (why != null) SelectionContainer { Quiet(why) }
                // a file that would not open in the reader: said here, on the work, with the two things that can be done
                store.readFailed?.takeIf { it.id == r.id }?.let { x ->
                    Column(Modifier.fillMaxWidth().background(c.surfaceVariant, EuShapes.Card).padding(start = 12.dp, top = 8.dp, end = 4.dp, bottom = 2.dp).testTag("read-failed")) {
                        SelectionContainer { Text("“${x.file.name}” could not be opened here. ${x.why}", style = MaterialTheme.typography.bodyMedium, color = c.error) }
                        FlowRow { TextButton({ store.openOwn(x.file) }) { EuLabel("Open outside") }; TextButton({ store.findFile(r.id, x.file) }) { EuLabel("Find the file") }; TextButton({ store.readFailed = null }) { EuLabel("Close") } }
                    }
                }
                VersionsPart(store, r, open)
                // no longer in Zotero: said on the work itself, with the two things that can be done
                if (r.id in store.gone) Column(Modifier.fillMaxWidth().background(c.surfaceVariant, EuShapes.Card).padding(start = 12.dp, top = 8.dp, end = 4.dp, bottom = 2.dp)) {
                    Text("No longer in Zotero: deleted there, or in its trash. Here it stays as it was until you say what happens to it.", style = MaterialTheme.typography.bodyMedium)
                    FlowRow { TextButton({ ask(Ask.RemoveGone(one)) }) { EuLabel("Remove here too…") }; TextButton({ store.keepMine(one) }) { EuLabel("Keep as mine") } }
                }
                HorizontalDivider()

                Part("Folders") { TextButton({ ask(Ask.Folders(one)) }) { EuLabel(if (r.about.folders.isEmpty()) "Put in a folder" else "Change") } }
                if (r.about.folders.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (f in r.about.folders) a.folder(f)?.let { x ->
                        LayoutRow(Modifier.background(c.surfaceVariant, CircleShape).clickable { store.showFolder(f); store.tags = emptySet() }.heightIn(min = if (store.side.phone) 36.dp else 26.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Folder, null, Modifier.size(15.dp), tint = c.onSurfaceVariant); Spacer(Modifier.width(6.dp)); EuLabel(a.path(f).joinToString(" / "), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }

                Part("Tags") { TextButton({ ask(Ask.Tags(one)) }) { EuLabel("Add") } }
                // (one group: a tag given in Zotero is the person's own tag as much as one given here)
                if (r.about.tags.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { for (t in r.about.tags) TagChip(store, t.name, false, onRemove = { store.untag(one, t.name) }) }

                Part("Notes") { TextButton({ store.noting = Store.Noting(r.id, Note("", "")) }) { EuLabel("Add") } }
                for (n in r.about.notes) Column(Modifier.fillMaxWidth().background(c.surfaceVariant, EuShapes.Card).padding(start = 12.dp, top = 8.dp, bottom = 4.dp, end = 4.dp)) {
                    SelectionContainer { Text(n.text, Modifier.padding(end = 8.dp), style = MaterialTheme.typography.bodyMedium) }
                    LayoutRow(verticalAlignment = Alignment.CenterVertically) {
                        Quiet(listOf(if (n.from.startsWith("zotero/") || n.from.startsWith("rdf/")) "From Zotero" else "", n.changed.take(10).replace('-', '/')).filter { it.isNotEmpty() }.dotted(), Modifier.weight(1f))
                        Box { var more by remember { mutableStateOf(false) }
                            EuIconAction(EuIcons.More, "More about this note", { more = true }, Modifier.size(32.dp), tooltip = tip(store))
                            EuMenu(more, { more = false }) { EuMenuItem(text = { EuLabel("Let it stand on its own") }, onClick = { more = false; store.freeNote(r.id, n.id) }) } }
                        TextButton({ store.copy(n.text, "Note") }) { EuLabel("Copy") }; TextButton({ store.noting = Store.Noting(r.id, n) }) { EuLabel("Change") }
                    }
                }

                Part("Files") { TextButton({ store.side.linkFile("Link a file to this work") { p, n -> store.link(r.id, p, n) } }) { EuLabel("Link a file") } }
                for (f in r.about.files) { val at = store.pdfAt(f); val link = f.path.startsWith("http://") || f.path.startsWith("https://")
                  val away = if (store.side.phone || link || at != PdfAt.Plain) null else store.whyAway(f)
                  // held by the mouse, the file itself goes: into a mail, a folder, another program
                  LayoutRow(Modifier.fillMaxWidth().fileOut(store) { java.io.File(f.path).takeIf { !link && away == null } }.clickable {
                    when {
                        // a link is its page, in the person's browser; a file that is not on this computer says why
                        link || away != null -> store.openOwn(f)
                        else -> when (at) {
                        // a phone: the file is on the computer until it is asked for
                        is PdfAt.Away -> store.getPdf(f)
                        is PdfAt.Coming -> store.chips.say("It is coming: ${at.have} of ${at.of} parts so far")
                        PdfAt.Unknown -> store.chips.say("That file is on the computer it was linked on.")
                        else -> if (store.reads(f)) { store.read(r.id, f); open(Page.Read(r.id, f.path)) } else if (!store.side.openFile(f.path)) store.chips.say("It is not there any more: ${f.path}")
                    } } }, verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (link) Icons.Outlined.Link else Icons.Outlined.AttachFile, null, Modifier.size(18.dp), tint = c.onSurfaceVariant.copy(alpha = if (away == null) 1f else 0.38f)); Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f).padding(vertical = 4.dp)) { Text(f.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        when (at) {
                            // (where the file is, whole and to be selected and copied: a path cut short in the middle of a folder's name tells nobody where it is)
                            PdfAt.Plain -> if (away != null) SelectionContainer { Quiet(away) } else if (!f.path.startsWith("content:")) SelectionContainer { Text(f.path, Modifier.testTag("file-path"), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant) }
                            PdfAt.Unknown -> Quiet(if (store.carrying) "On your computer, where it was linked. It can be brought to this phone once “PDFs for the phone” is on in eureferences on the computer (Settings, Your library)." else "On your computer. Export the library there again and open that file here, and it can be asked for.")
                            is PdfAt.Away -> Quiet("On your computer, ${com.eumeter.eureferences.PdfCarry.size(at.size)}. Not on this phone.")
                            is PdfAt.Coming -> { Quiet(if (at.have == 0) "Asked for. eusync brings it: 0 of ${at.of} parts so far." else "Coming: ${at.have} of ${at.of} parts, ${com.eumeter.eureferences.PdfCarry.size(at.size)}."); androidx.compose.material3.LinearProgressIndicator({ at.have / at.of.coerceAtLeast(1).toFloat() }, Modifier.fillMaxWidth().padding(top = 4.dp)) }
                            is PdfAt.Here -> Quiet("On this phone, ${com.eumeter.eureferences.PdfCarry.size(at.size)}.")
                        }
                        // under the words, where a narrow screen has room for them
                        when (at) {
                            // (the work's first file has this button at the top of the page; it is not said twice)
                            is PdfAt.Away -> if (f.path != store.mainFile(r)?.path) FilledTonalButton({ store.getPdf(f) }) { EuLabel("Get the PDF") }
                            is PdfAt.Coming -> TextButton({ store.stopPdf(f) }) { EuLabel("Stop") }
                            is PdfAt.Here -> TextButton({ store.letGoPdf(listOf(f.hash)) }) { EuLabel("Remove from this phone") }
                            else -> {}
                        } }
                    // read here, and beside it always the person's own program for it
                    if (at == PdfAt.Plain && store.reads(f) && !link && away == null) EuIconAction(EuIcons.OpenWith, "Open with my default program", { if (!store.side.openFile(f.path)) store.chips.say("It is not there any more: ${f.path}") }, tooltip = tip(store))
                    if (!store.side.phone && !link && away == null) EuIconAction(Icons.Outlined.FolderOpen, "Show in its folder", { store.side.showInFolder(f.path) }, tooltip = tip(store))
                    // (it looks like what it does, and the word that says it is done carries Undo; the file itself is never touched)
                    EuIconAction(Icons.Outlined.LinkOff, "Unlink: the file stays where it is", { store.unlink(r.id, f.path) }, tooltip = tip(store))
                  }
                }

                Part("Related works") { TextButton({ relating = true }) { EuLabel("Add") } }
                for (id in r.about.related) store.row(id)?.let { o -> LayoutRow(Modifier.fillMaxWidth().clickable { open(Page.Work(id)) }, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = 4.dp)) { Text(o.work.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis); Quiet(listOf(names(o.work), o.work.year?.toString() ?: "").filter { it.isNotEmpty() }.dotted()) }
                    EuIconAction(EuIcons.Close, "No longer related", { store.unrelate(r.id, id) }, tooltip = tip(store))
                } }

                HorizontalDivider()
                Cited(store, r)
                HorizontalDivider()
                Part(Fields.kind(r.type).label) { TextButton({ open(Page.Edit(r.id)) }) { EuLabel("Edit") } }
                // (the abstract stands above; a field of many lines, sixty authors, is folded to its first few)
                for (k in Fields.of(r.item.csl)) if (k != "title" && k != "abstract") { val v = Fields.show(k, r.item.csl[k]); if (v.isNotBlank()) Column { Quiet(Fields.label(r.type, k))
                    val lines = v.lines(); var all by remember(r.id, k) { mutableStateOf(false) }
                    SelectionContainer { Text(if (all || lines.size <= 8) v else lines.take(6).joinToString("\n"), style = MaterialTheme.typography.bodyMedium) }
                    if (lines.size > 8) TextButton({ all = !all }, Modifier.height(30.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)) { EuLabel(if (all) "Fewer" else "All ${lines.size}") } } }
                if (r.item.added.length >= 10) Quiet("Added ${r.item.added.take(10).replace('-', '/')}" + if (r.item.edited) ", changed here since" else "")
            }
            SideBar(scroll)
        }
    }
    }
    if (versioning != 0) WorkPick(store, if (versioning == 1) "Its published version" else "Its preprint", setOf(r.id) + store.folded.keys, { versioning = 0 }) { o -> if (versioning == 1) store.linkVersions(r.id, o, "hand") else store.linkVersions(o, r.id, "hand"); versioning = 0 }
    if (relating) WorkPick(store, "Related to", setOf(r.id) + r.about.related, { relating = false }) { store.relate(r.id, setOf(it)); relating = false }
}

/** A note being written. What came meanwhile is said here, and nothing is written over it: the note as another device left it, or its work gone. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NoteAsk(store: Store, w: Store.Noting, close: () -> Unit) {
    val n = w.note; val t = w.text; var leave by remember { mutableStateOf(false) }; val other = w.other; val gone = w.gone
    // the caret is in it the moment it opens (a phone's keyboard comes up), and the field is seen before anything is typed
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    Small(if (n.id.isEmpty()) "A note" else "Change the note", if (other == null && gone == null) "Keep" else null, { store.keepNoting() }, { if (t.text != n.text) leave = true else close() }, enabled = t.text != n.text && store.busy == null, dismiss = "Cancel") {
        // (whose note it is: the ask stands over any page, also over the first one after a start)
        if (w.work.isNotEmpty()) { val on = store.standing(w.work)?.let { store.row(it) }?.work?.title ?: store.bin.firstOrNull { it.item.id == w.work }?.item?.work?.title; if (on != null) SelectionContainer { Text("On “${on.take(120)}”", Modifier.testTag("note-on"), maxLines = if (LocalLittle.current) 1 else Int.MAX_VALUE, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium) }
            // (half written, the program ended, and its work is gone for good meanwhile: said the moment it comes back, with what can be done, not only after Keep; the eighth walk, 8)
            else if (store.ready && w.gone == null) androidx.compose.runtime.LaunchedEffect(w) { w.gone = false } } else Quiet("A note on its own")
        store.halfLost?.let { Quiet(it) }
        if (other != null) { Quiet("This note was changed on another device while you wrote. It says there:"); SelectionContainer { Text(other.text, Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, EuShapes.Card).padding(12.dp), style = MaterialTheme.typography.bodyMedium) }; Quiet("And yours:") }
        if (gone != null) Quiet("The work was deleted while you wrote" + if (gone) ". It is in the bin." else ", and it is not in the bin either.")
        // (little height left: the field begins with one line, so the work's name and Keep are seen with it)
        val little = LocalLittle.current
        EuOutlinedTextField(t, { w.text = it }, (if (little) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().heightIn(min = 160.dp)).focusRequester(focus).testTag("note"), label = { Text("Note") }, placeholder = { Text("What you want to keep about this work") }, minLines = if (little) 1 else if (other == null) 7 else 4, maxLines = 18)
        // (asked here, inside the dialog, once the field is there to take it)
        androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        if (n.id.isNotEmpty() && t.text.isBlank() && other == null) Quiet("Kept empty, the note is deleted.")
        val free = store.busy == null
        if (other != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { if (t.text.isNotBlank()) FilledTonalButton({ store.noteBeside() }, enabled = free) { EuLabel("Keep both") }; TextButton({ store.noteOver() }, enabled = free) { EuLabel(if (t.text.isBlank()) "Delete it" else "Only mine") }; TextButton(close, enabled = free) { EuLabel("Only the other") } }
        if (gone != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { if (gone) FilledTonalButton({ store.noteBack() }, enabled = free) { EuLabel("Put the work back, with it") }; TextButton({ store.noteAlone() }, enabled = free) { EuLabel("Keep it as a note on its own") } }
    }
    if (leave) EuConfirm("Leave without keeping what you typed?", "Leave", { leave = false; close() }, { leave = false }, destructive = true, dismiss = "Stay")
}

/** Any one work of the library, found by typing. */
@Composable
internal fun WorkPick(store: Store, title: String, not: Set<String>, close: () -> Unit, pick: (String) -> Unit) = Small(title, null, {}, close, dismiss = "Cancel", scrolls = false) {
    var q by remember { mutableStateOf("") }
    // every word typed must be in it; a title that starts with what was typed first, then titles that have the words, then names, then the rest
    val l = remember(q, store.rows) { val w = com.eumeter.eureferences.Finding.words(q); val hits = store.found(q).filter { it.id !in not }
        if (w.isEmpty()) hits.take(60) else { val whole = w.joinToString(" ")
            hits.sortedBy { r -> when { r.titled.startsWith(whole) -> 0; w.all { " ${r.titled}".contains(" $it") } -> 1; w.all { r.titled.contains(it) } -> 2; w.all { " ${r.who}".contains(" $it") } -> 3; else -> 4 } }.take(60) } }
    FindField(q, { q = it }, "Any word of it", first = true, onEnter = { l.firstOrNull()?.let { if (q.isNotBlank()) pick(it.id) } })
    QuietSelects(false) { LazyColumn(Modifier.heightIn(max = 360.dp)) { items(l, key = { it.id }) { o -> Column(Modifier.fillMaxWidth().clickable { pick(o.id) }.padding(vertical = 6.dp)) { Text(o.work.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis); Quiet(listOf(names(o.work), o.work.year?.toString() ?: "").filter { it.isNotEmpty() }.dotted()) } } } }
}

// ── typed by hand, or changed ────────────────────────────────────────────

/** What a form opens with for a kind: the handful most works of it have; the rest one press away, and any that is filled in always there. */
private fun first(type: String): List<String> { val all = Fields.kind(type).fields; return all.take(7) + listOf("volume", "issue", "page", "DOI", "URL", "publisher").filter { it in all } }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EditScreen(store: Store, id: String?, onDirty: (Boolean) -> Unit, back: () -> Unit, saved: (String) -> Unit) {
    // THE FORM HOLDS WHAT IT BEGAN FROM (docs/EUREFERENCES.md "What is open holds what it began from"): each time the work is changed by
    // something else, a field not touched here follows it, and one that both changed shows both until the person says
    val at = id?.let { store.standing(it) }; val stands = at?.let { store.row(it) }?.item?.csl
    val half = remember(id) { store.editing?.takeIf { it.id == id } }
    var old by remember(id) { mutableStateOf(stands?.takeIf { half == null || half.was.isEmpty() } ?: mapOf("type" to half?.wasType.orEmpty().ifEmpty { "article-journal" })) }
    var was by remember(id) { mutableStateOf(half?.wasType?.ifEmpty { null } ?: Json.text(old["type"])) }
    var start by remember(id) { mutableStateOf(half?.was?.ifEmpty { null } ?: Fields.of(old).associateWith { Fields.show(it, old[it]) }) }
    var type by remember(id) { mutableStateOf(half?.type ?: was) }; var texts by remember(id) { mutableStateOf(start + half?.texts.orEmpty()) }; var all by remember(id) { mutableStateOf(false) }
    /** What each field says elsewhere now, where it was changed here too. */
    var clash by remember(id) { mutableStateOf<Map<String, String>>(emptyMap()) }
    fun follow(now: Map<String, Any?>) {
        val next = Fields.of(now).associateWith { Fields.show(it, now[it]) }; val t = LinkedHashMap(texts); val c = LinkedHashMap(clash)
        for (k in start.keys + next.keys + t.keys) { val b = start[k].orEmpty().trim(); val s = next[k].orEmpty().trim(); val m = t[k].orEmpty().trim()
            if (m == b) { t[k] = next[k].orEmpty(); c.remove(k) } else if (s == m) c.remove(k) else if (s != b) c[k] = next[k].orEmpty() }
        val kind = Json.text(now["type"]); if (type == was) type = kind else if (kind != was && kind != type) c["type"] = kind
        old = now; was = kind; start = next; texts = t; clash = c
    }
    // (in the same picture, so that nothing old is ever kept by a quick press)
    if (stands != null && stands !== old) androidx.compose.runtime.SideEffect { follow(stands) }
    val gone = id != null && at == null && store.ready
    val fresh = remember(id) { half?.fresh?.ifEmpty { null } ?: com.eumeter.eureferences.Shelf.freshId() }
    val changed = type != was || texts.any { (k, v) -> v.trim() != start[k].orEmpty().trim() }; val wrong = Fields.wrong(texts)
    fun touched() = texts.filter { (k, v) -> v.trim() != start[k].orEmpty().trim() }
    onDirty(changed)
    androidx.compose.runtime.LaunchedEffect(type, texts, start) { store.editing = if (changed) Store.Editing(id, type, touched(), start, was, fresh) else null }
    Column(Modifier.fillMaxSize()) {
        EuTopBar(if (id == null) "Add a work" else "Edit", back) {
            // only what was touched is read again: the rest stays to the letter
            FilledTonalButton({
                if (id == null || gone) store.keepCsl(null, Fields.keep(if (gone) mapOf("type" to was) else old, type, if (gone) texts.filter { it.value.isNotBlank() } else touched()), fresh, saved)
                else store.keepForm(at ?: id, old, Fields.keep(old, type, touched()), clash = {}, done = saved)
            }, enabled = wrong == null && store.busy == null && changed && clash.isEmpty() && (stands == null || stands === old)) { EuLabel(if (gone) "Keep as a new work" else "Keep") }
            Spacer(Modifier.width(12.dp))
        }
        Sheet(10) {
            Now(store)
            if (changed) wrong?.let { Quiet(it) }
            if (at != null && at != id) Quiet("This work was made one with “${store.row(at)?.work?.title.orEmpty().take(90)}” while you wrote. What you keep goes onto that one.")
            store.halfLost?.let { Quiet(it) }
            if (gone) Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, EuShapes.Card).padding(start = 12.dp, top = 8.dp, end = 4.dp, bottom = 4.dp)) { val binned = store.bin.any { it.item.id == id }
                Text(if (binned) "This work was deleted while you wrote. It is in the bin, with its notes, tags and folders." else "This work was deleted while you wrote, and it is not in the bin either. Kept, it is a new work, with every field as it stands here.", style = MaterialTheme.typography.bodyMedium)
                if (binned) TextButton({ store.restore(setOf(id!!)) }, enabled = store.busy == null) { EuLabel("Put it back") } }
            if (clash.isNotEmpty()) Quiet(if (clash.size == 1) "One field was changed elsewhere while you wrote. Both are below: choose one, then keep." else "${clash.size} fields were changed elsewhere while you wrote. Both are below for each: choose, then keep.")
            @Composable fun both(k: String, shown: String) = Column(Modifier.fillMaxWidth().padding(start = 12.dp)) { Quiet("It says elsewhere now: ${if (shown.isBlank()) "nothing" else "“$shown”"}")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { TextButton({ val v = clash[k].orEmpty(); if (k == "type") type = v else texts = texts + (k to v); clash = clash - k }, Modifier.testTag("theirs-$k")) { EuLabel("Take that") }; TextButton({ clash = clash - k }, Modifier.testTag("mine-$k")) { EuLabel("Keep mine") } } }
            clash["type"]?.let { both("type", Fields.kind(it).label) }
            Pick("Kind of work", Fields.kinds.map { it.type to it.label }, if (Fields.known(type)) type else "document") { type = it }
            val own = Fields.kind(type).fields; val shown = (own + start.keys.filter { it !in own && start[it]!!.isNotBlank() }).filter { all || it in clash || it in first(type) || start[it].orEmpty().isNotBlank() || texts[it].orEmpty().isNotBlank() }
            var namesSaid = false
            for (k in shown) {
                val f = Fields.field(k); val v = texts[k].orEmpty()
                EuOutlinedTextField(v, { texts = texts + (k to it) }, Modifier.fillMaxWidth(), label = { Text(Fields.label(type, k) + when (f.kind) { Fields.Is.NAMES -> ", one a line: Family, Given"; else -> "" }, maxLines = 1) },
                    singleLine = f.kind == Fields.Is.TEXT || f.kind == Fields.Is.DATE, minLines = if (f.kind == Fields.Is.NAMES && k in first(type)) 2 else 1, maxLines = if (f.kind == Fields.Is.TEXT || f.kind == Fields.Is.DATE) 1 else 14,
                    placeholder = if (f.kind == Fields.Is.DATE) { { Text("2019, 2019/03/04, spring 2019, 2019 to 2021", maxLines = 1) } } else null)
                clash[k]?.let { both(k, it) }
                if (f.kind == Fields.Is.NAMES && !namesSaid) { namesSaid = true; Quiet("An organisation’s name goes as it is, with no comma.") }
                if (f.kind == Fields.Is.DATE && v.isNotBlank() && Json.obj(Fields.read(k, v, null))?.containsKey("literal") == true) Quiet("Not read as a date; it will be written as you typed it.")
            }
            if (!all) TextButton({ all = true }) { EuLabel("More fields") }
        }
    }
}

// ── every tag ────────────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TagsScreen(store: Store, back: () -> Unit, show: () -> Unit) {
    var q by remember { mutableStateOf("") }; var ask by remember { mutableStateOf<Ask?>(null) }; val state = rememberLazyListState(); val c = MaterialTheme.colorScheme
    val zotero = remember(store.arrangement) { val own = HashSet<String>(); val all = HashSet<String>(); for (a in store.arrangement.about.values) for (t in a.tags) { all += t.name; if (!t.zotero) own += t.name }; all - own }
    val all = tagOrder(store); val tags = remember(all, q) { com.eumeter.eureferences.Finding.pick(all, com.eumeter.eureferences.Finding.words(q)) { it } }
    Column(Modifier.fillMaxSize()) {
        EuTopBar("Tags", back)
        SearchField(q, { q = it }, "Find a tag", Modifier.padding(horizontal = 16.dp).padding(top = 10.dp))
        Quiet("A colour puts a dot before a work's title and the tag at the top of the list.", Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        Box(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), state) {
                items(tags, key = { it }) { t ->
                    var menu by remember { mutableStateOf(false) }; var colours by remember { mutableStateOf(false) }
                    LayoutRow(Modifier.fillMaxWidth().clickable { store.tags = setOf(t); store.place = Place.All; show() }.heightIn(min = if (store.side.phone) 52.dp else 38.dp).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(28.dp).clickable(onClickLabel = "Colour") { colours = true }, contentAlignment = Alignment.Center) {
                            Box(Modifier.size(12.dp).background(colour(store.arrangement.colours[t]) ?: c.outlineVariant, CircleShape))
                            EuMenu(colours, { colours = false }) { FlowRow(Modifier.width(176.dp).padding(8.dp), maxItemsInEachRow = 4) { for (x in TAG_COLOURS) Box(Modifier.size(40.dp).clickable { colours = false; store.colour(t, x) }, contentAlignment = Alignment.Center) { Box(Modifier.size(20.dp).background(colour(x)!!, CircleShape)) } }
                                if (t in store.arrangement.colours) EuMenuItem(text = { EuLabel("No colour") }, onClick = { colours = false; store.colour(t, null) }) }
                        }
                        Spacer(Modifier.width(8.dp)); EuLabel(t, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Quiet((if (t in zotero) "from Zotero · " else "") + "${store.uses[t]}")
                        Box { EuIconAction(EuIcons.More, "What can be done with this tag", { menu = true })
                            EuMenu(menu, { menu = false }) { EuMenuItem(text = { EuLabel("Colour") }, onClick = { menu = false; colours = true }); EuMenuItem(text = { EuLabel("Rename") }, onClick = { menu = false; ask = Ask.RenameTag(t) }); EuMenuItem(text = { EuLabel("Merge into another…") }, onClick = { menu = false; ask = Ask.MergeTag(t) }); EuMenuItem(text = { EuLabel("Delete…", color = c.error) }, onClick = { menu = false; ask = Ask.DeleteTag(t) }) } }
                    }
                }
            }
            SideBar(state)
        }
    }
    ask?.let { Asks(store, it, { x -> ask = x }, {}, remember { com.eumeter.look.EuSelection() }) }
}
