package com.eumeter.eureferences.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row as LayoutRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.eumeter.eureferences.Preprints
import com.eumeter.eureferences.PublishedCites
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSection
import com.eumeter.look.EuShapes
import com.eumeter.look.EuTopBar

// A PREPRINT AND ITS PUBLISHED VERSION, as the person sees them (docs/EUREFERENCES.md "Preprints and their published
// versions"): what looks like one work in two versions is asked about, what is one work shows both versions, and
// nothing is made one on a guess.

/** "bioRxiv preprint, 2023/04" or "Journal of Made-Up Results, 2024/06": which version this is, where, and when. */
internal fun versionLine(r: Row): String {
    val sign = Preprints.sign(r.item.csl)
    val what = if (sign != null) (sign.server?.name?.let { "$it preprint" } ?: "Preprint") + (if (sign.version.isNotEmpty()) " ${sign.version}" else "") else r.work.container.ifEmpty { r.work.publisher }.ifEmpty { "Published" }
    val date = Preprints.date(r.item.csl)?.let { (y, m) -> if (m == null) "$y" else "$y/${m.toString().padStart(2, '0')}" } ?: "no date"
    return "$what, $date"
}

/** One version of a work: its title, who wrote it and which version it is; pressed, its own page. */
@Composable
private fun VersionRow(r: Row, label: String, open: (Page) -> Unit) = Column(Modifier.fillMaxWidth().clickable { open(Page.Work(r.id)) }.padding(vertical = 3.dp)) {
    Quiet(label)
    Text(r.work.title.ifEmpty { "(no title)" }, style = MaterialTheme.typography.bodyMedium)
    Quiet(listOf(names(r.work), versionLine(r), r.work.doi).filter { it.isNotEmpty() }.joinToString(" · "))
}

/** The list behind "Preprints and their published versions": what is asked about first, then what a record found, then what is one work already. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VersionsList(store: Store, open: (Page) -> Unit) {
    val pairs = store.versionPairs.mapNotNull { p -> val a = store.row(p.preprint.id); val b = store.row(p.published.id); if (a == null || b == null) null else Triple(p, a, b) }
    val found = remember(store.looked, store.rows, store.folded, store.arrangement) { store.foundPublished() }.filter { (r, _, p) -> p == null || pairs.none { it.second.id == r.id && it.third.id == p.id } }
    val made = remember(store.folded, store.rows) { store.folded.entries.mapNotNull { (pre, pub) -> val a = store.row(pre); val b = store.row(pub); if (a == null || b == null) null else a to b } }
    val state = rememberLazyListState(); val c = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().testTag("versions"), state, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item("about") { SelectionContainer { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Quiet("A preprint and the article it became are one work in two versions. Made one, the published version is what your lists show and what a document is told to cite; the preprint stays inside it with its own number, date, notes and files, and can be split off again exactly as it was.")
                Quiet("Two works are proposed here when they have the same title or nearly, the same first author, most authors in common, and the published one is not earlier and at most ${Preprints.SPAN_YEARS} years later. A paper whose title was changed for the journal is not found this way: open either one and choose “This is the preprint of…” in its menu.")
            } } }
            if (store.side.published.isNotEmpty()) item("look") { LayoutRow(verticalAlignment = Alignment.CenterVertically) {
                Quiet("A record online may know of a published version that is not in your library. Nothing is asked until you say so.", Modifier.weight(1f))
                TextButton({ open(Page.Published) }) { EuLabel("Look online…") }
            } }
            if (pairs.isNotEmpty()) item("asked") { EuSection(if (pairs.size == 1) "One work in two versions?" else "One work in two versions? ${pairs.size} to look at") }
            items(pairs, key = { "p" + it.second.id + it.third.id }) { (p, pre, pub) ->
                Column(Modifier.fillMaxWidth().background(c.surfaceVariant, EuShapes.Card).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SelectionContainer { Column { VersionRow(pre, "The preprint", open); VersionRow(pub, "The published version", open) } }
                    SelectionContainer { Quiet("It looks so because: ${p.words()}.") }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilledTonalButton({ store.linkVersions(pre.id, pub.id, "rule") }, enabled = store.busy == null, colors = onCard()) { EuLabel("Yes, one work") }
                        TextButton({ store.notVersions(pre.id, pub.id) }, enabled = store.busy == null) { EuLabel("Not the same") }
                    }
                }
            }
            if (found.isNotEmpty()) item("found") { EuSection("Found online", "What a record answered when you asked. Nothing was changed by it.") }
            items(found, key = { "f" + it.first.id }) { (pre, answer, pub) -> Found(store, pre, answer, pub, open) }
            if (made.isNotEmpty()) item("made") { EuSection(if (made.size == 1) "One work, two versions" else "One work, two versions: ${made.size}") }
            items(made, key = { "m" + it.first.id }) { (pre, pub) ->
                Column(Modifier.fillMaxWidth().background(c.surfaceVariant, EuShapes.Card).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SelectionContainer { Column { VersionRow(pub, "The published version", open); VersionRow(pre, "Its preprint, kept inside", open) } }
                    VersionActs(store, pre)
                }
            }
            if (pairs.isEmpty() && made.isEmpty() && found.isEmpty()) item("none") { Quiet("No preprint in your library has its published version beside it, as far as the works themselves and their titles, authors and dates can tell.") }
        }
        SideBar(state)
    }
}

/** How it was made one, and the two things that can be said about it: cite the preprint after all, or split. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VersionActs(store: Store, pre: Row) {
    val v = store.arrangement.versions[pre.id] ?: return
    SelectionContainer { Quiet(listOf(when (v.how) { "data" -> "Made one because the works themselves say so"; "record" -> "Made one by you, after a record online named the published version"; "hand" -> "Made one by you, by hand"; else -> "Made one by you" }, v.at.take(10).replace('-', '/')).filter { it.isNotEmpty() }.joinToString(", ") + ". " +
        if (v.citePreprint) "You chose to cite the preprint: documents are not told of the published version." else if (store.preferPublished) "A document that cites the preprint is told of the published version." else "Documents are not told of published versions (Settings).") }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton({ store.citePreprint(pre.id, !v.citePreprint) }, enabled = store.busy == null) { EuLabel(if (v.citePreprint) "Cite the published version again" else "Cite the preprint for this work") }
        TextButton({ store.splitVersions(pre.id) }, enabled = store.busy == null) { EuLabel("Split them again") }
    }
}

/** A published version a record named: in the library already, or to be fetched by its DOI on one more press. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Found(store: Store, pre: Row, answer: com.eumeter.eureferences.PublishedAsk.Answer, pub: Row?, open: (Page) -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().background(c.surfaceVariant, EuShapes.Card).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SelectionContainer { Column {
            VersionRow(pre, "The preprint", open)
            Text("${answer.source} says it was published: https://doi.org/${answer.doi}" + (if (answer.journal.isNotEmpty()) " (${answer.journal})" else ""), style = MaterialTheme.typography.bodyMedium)
            Quiet("Asked ${answer.at.take(10).replace('-', '/')}")
            if (pub != null) VersionRow(pub, "In your library", open)
        } }
        if (pub != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FilledTonalButton({ store.linkVersions(pre.id, pub.id, "record") }, enabled = store.busy == null, colors = onCard()) { EuLabel("Yes, one work") }
            TextButton({ store.notVersions(pre.id, pub.id) }, enabled = store.busy == null) { EuLabel("Not the same") }
        } else {
            val plan = store.fetchPlan(answer.doi)
            if (plan == null) Quiet("The published version is not in your library. Bring it in, and the two are proposed as one work.")
            else {
                SelectionContainer { Quiet("The published version is not in your library. Adding it asks ${plan.first.name} for that one work, at ${plan.second}") }
                FilledTonalButton({ store.addPublished(pre.id, answer.doi) }, enabled = store.busy == null) { EuLabel("Add it and keep the preprint inside") }
            }
        }
    }
}

/** On a work's page: the other version of it, when the library holds both as one work. */
@Composable
internal fun VersionsPart(store: Store, r: Row, open: (Page) -> Unit) {
    val inside = store.preprintsOf(r.id); val of = store.publishedOf(r.id)
    if (inside.isEmpty() && of == null) return
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().background(c.surfaceVariant, EuShapes.Card).padding(12.dp).testTag("versions-part"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (of != null) {
            SelectionContainer { Column { Quiet("This is the preprint. The work was published, and your lists show the published version:"); VersionRow(of, "The published version", open) } }
            VersionActs(store, r)
        }
        for (p in inside) {
            SelectionContainer { Column { Quiet("This is the published version. Its preprint is kept inside it:"); VersionRow(p, "The preprint", open) } }
            VersionActs(store, p)
        }
    }
}

/** On a document's page: live citations of preprints the library knows the published version of. */
@Composable
internal fun DocPreprints(store: Store, swaps: List<PublishedCites.Swap>) {
    if (swaps.isEmpty()) return
    val distinct = swaps.distinctBy { it.from.title + it.from.year }
    EuSection(if (distinct.size == 1) "One preprint cited here has been published" else "${distinct.size} preprints cited here have been published")
    SelectionContainer { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (s in distinct) Column {
            Text(s.from.title.ifEmpty { "(no title)" }, style = MaterialTheme.typography.bodyMedium)
            Quiet(s.why.replaceFirstChar { it.uppercase() } + ". Cited ${swaps.count { it.from === s.from || (it.from.title == s.from.title && it.from.year == s.from.year) }.let { n -> if (n == 1) "once" else "$n times" }}.")
            if (!s.inZotero) Quiet("The published version is not in your Zotero. The citation will carry the whole work, so Word shows it rightly; Zotero in Word will ask about it until the work is in Zotero too. eureferences never writes to Zotero.")
        }
    } }
    FilledTonalButton({ store.citePublished() }, enabled = store.busy == null) { EuLabel("Cite the published versions") }
    Quiet("Each such citation is pointed at the published version, with its pages and words kept, and the list is written again. A citation changed by hand is left. Your document is not written over; this makes a new one. The other way round is never done: an article is not turned back into its preprint.")
}

/**
 * LOOK FOR PUBLISHED VERSIONS (a computer only; docs/EUREFERENCES.md "Look for published versions"): each preprint of
 * the library that is still on its own, asked about at the record that keeps its DOI or its arXiv number. Nothing is sent until "Ask" is
 * pressed on this page, which first says to whom and exactly what; what comes back is shown, and nothing is changed.
 */
@Composable
internal fun PublishedScreen(store: Store, open: (Page) -> Unit, back: () -> Unit) {
    val plan = remember(store.rows, store.folded, store.looked) { store.planPublished() }
    val due = plan.filter { it.due }; var asked by remember { mutableStateOf(false) }
    val sources = store.side.published
    Column(Modifier.fillMaxSize()) {
        EuTopBar("Look for published versions", { store.stopLook(); back() })
        Sheet(12) {
            Now(store)
            if (!asked) {
                Text("Nothing has been sent yet.", style = MaterialTheme.typography.bodyLarge)
                for (s in sources) {
                    EuSection("To whom", "${s.name}, at ${s.host}. ${s.about}")
                    EuSection("What is sent", "${s.sends} Like any web address that is opened, ${s.name} sees the internet address this computer has at the moment.")
                }
                EuSection(if (due.size == 1) "The address that is asked" else "The addresses that are asked, one preprint after another", "One request for each preprint, to the one record that keeps it, no faster than one a second. A preprint that was asked about is not asked about again for ${com.eumeter.eureferences.PublishedAsk.AGAIN_DAYS} days, and never once its published version is known.")
                if (plan.isEmpty()) Quiet("Your library has no preprint on its own that one of these records could be asked about. A preprint is asked about by its DOI, or by its arXiv number.")
                else if (due.isEmpty()) Quiet(if (plan.size == 1) "The one preprint was asked about already." else "All ${plan.size} preprints were asked about already.")
                for (l in due) Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, EuShapes.Card).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(l.row.work.title.ifEmpty { "(no title)" }, style = MaterialTheme.typography.bodyMedium)
                    SelectionContainer { Text(l.address, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                LayoutRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button({ asked = true; store.lookPublished() }, enabled = due.isNotEmpty()) { EuLabel(if (due.size == 1) "Ask about 1 preprint" else "Ask about ${due.size} preprints") }
                    TextButton({ back() }) { EuLabel("Not now") }
                }
                return@Sheet
            }
            store.looking?.let { LayoutRow(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Quiet("Asking… $it", Modifier.weight(1f)); TextButton({ store.stopLook() }) { EuLabel("Stop") } } }
            Quiet("Nothing in your library was changed. A published version that was found is listed under “Preprints and their published versions”, where you say whether it is the same work.")
            for (l in plan) {
                val a = store.looked[l.row.id]; val failed = store.lookFailed[l.row.id]
                Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, EuShapes.Card).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SelectionContainer { Text(l.row.work.title.ifEmpty { "(no title)" }, style = MaterialTheme.typography.bodyMedium) }
                    Quiet(listOf(names(l.row.work), versionLine(l.row)).filter { it.isNotEmpty() }.joinToString(" · "))
                    when {
                        failed != null -> SelectionContainer { Text(failed, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
                        a == null -> Quiet(if (store.looking != null) "Waiting its turn." else "Not asked.")
                        // a published version that was not known a moment ago is news, and is said in the accent
                        a.doi.isNotEmpty() -> SelectionContainer { Text("Published: https://doi.org/${a.doi}" + (if (a.journal.isNotEmpty()) " (${a.journal})" else "") + (if (store.byDoi(a.doi, l.row.id) != null) ". It is in your library." else ". It is not in your library yet."), style = MaterialTheme.typography.bodyMedium, color = if (l.row.id in store.lookNew) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) }
                        else -> Quiet("${a.source} names no published version of it" + (if (a.at.length >= 10) ", asked ${a.at.take(10).replace('-', '/')}" else "") + ". That can mean it is not published yet, or that the server has not said so.")
                    }
                    if (a != null && a.sent.isNotEmpty()) SelectionContainer { Quiet("Sent: " + a.sent) }
                }
            }
            if (store.looking == null) FilledTonalButton({ store.stopLook(); back(); store.place = Place.Versions }) { EuLabel("Show them in the list") }
        }
    }
}

/** A tonal button that stands on a card of the same tone: a ground that can be told from the card's. */
@Composable
private fun onCard() = androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f), contentColor = MaterialTheme.colorScheme.onSurface)
