package com.eumeter.eubooks

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.eubooks.core.Kind
import com.eumeter.eubooks.core.KindleHelper
import com.eumeter.eubooks.core.KindleTransfer
import com.eumeter.look.EuFoldHeader
import com.eumeter.look.EuSwitchRow
import kotlinx.coroutines.launch

/**
 * The ways a person reads on Kindle, in the order most people come from (docs/EUBOOKS.md,
 * "Bring your Kindle"): the phone apps first. Only the chosen ones' steps are shown.
 */
enum class KindleWay(val key: String, val label: String) {
    ANDROID("android", "Kindle app on an Android phone or tablet"),
    IOS("ios", "Kindle app on an iPhone or iPad"),
    PC("pc", "Kindle for PC or Mac"),
    WEB("web", "Kindle in a web browser"),
    EREADER("ereader", "A Kindle e-reader");

    companion object { fun of(k: String) = entries.firstOrNull { it.key == k } }
}

/**
 * THE STEPS ONLY THE PERSON CAN DO, per way, the fewest there are. Everything after
 * the file reaches eubooks is eubooks' own work. [here]: eubooks is on the phone
 * ("phone") or the computer ("computer"). The app's menus are as documented and
 * reported (docs/EUBOOKS.md lists what is still to be checked on a real device).
 */
object KindleSteps {
    /**
     * [allAtOnce]: the switch "All books at once from Kindle in a browser" is on, so the browser way is the
     * helper's (docs/EUBOOKS.md, "All books at once"). [downloads]: the desktop also looks in Downloads.
     */
    fun steps(way: KindleWay, here: String, allAtOnce: Boolean = false, downloads: Boolean = false): List<String> {
        val phone = here == "phone"
        if (way == KindleWay.WEB && allAtOnce) return allAtOnce(phone, downloads)
        val appSteps = listOf(
            "In the Kindle app, open a book you highlighted.",
            "Tap the middle of the page, then the notebook icon at the top.",
            "In the notebook, tap Share (or Export), then Export notebook. Choose “None” for the citation style.",
        )
        return when (way) {
            KindleWay.ANDROID -> appSteps + if (phone)
                "Choose eubooks in the list. eubooks does the rest; go back to Kindle for the next book. (If your Kindle app sends it by email instead, open the attachment and choose eubooks.)"
            else "Send the file to this computer the way you usually do (to yourself by email, a shared folder…) and put it in the folder below."
            KindleWay.IOS -> appSteps + if (phone)
                "Send the file to this phone (by email to yourself, or a shared folder), then share or open it with eubooks."
            else "Mail it to yourself or save it to Files, then put the file in the folder below."
            KindleWay.PC -> listOf(
                "In Kindle for PC or Mac, open a book you highlighted.",
                "Open the notebook (the icon at the top right).",
                "Choose Export notes (at the top of the notebook), citation style “None”, then Export. Kindle saves an HTML file and opens it in your browser.",
                if (phone) "Move that file to this phone, then share it to eubooks or use Choose files."
                else "Put that file in the folder below, or drop it on this window.",
            )
            KindleWay.WEB -> listOf(
                "In your own browser, open read.amazon.com/notebook (Amazon's page of your notes and highlights) and sign in as you usually do.",
                "Choose a book on the left.",
                if (phone) "Select all the page's words, copy them, and tap Paste here."
                else "Save the page (Ctrl+S, “Webpage, HTML only”) into the folder below, or select all (Ctrl+A), copy, and press Paste here.",
            )
            KindleWay.EREADER -> if (phone) listOf(
                "Connect the Kindle to this phone with a USB cable (USB-C, or with an adapter).",
                "Tap Choose files, open the Kindle, then documents, and choose My Clippings.txt.",
            ) else listOf(
                "Connect the Kindle to this computer with its USB cable.",
                "That is all: while eubooks is open it reads My Clippings.txt from the Kindle by itself, now and whenever you connect it again. (If it doesn't, copy documents/My Clippings.txt from the Kindle into the folder below.)",
            )
        }
    }

    /** Every book's notes in one file, by the helper the person runs on their own notebook page. */
    fun allAtOnce(phone: Boolean, downloads: Boolean): List<String> = if (phone) listOf(
        "Tap Copy the helper below.",
        "In your phone's browser, bookmark any page, then edit that bookmark: name it eubooks and paste the helper as its address.",
        "Open read.amazon.com/notebook and sign in as you usually do. Then type eubooks in the address bar and tap the bookmark of that name. A small box counts your books, about one a second; keep the page open until it says saved.",
        "Open the file it saved, kindle-notebook-(date).html, from the browser's downloads, and share it to eubooks or open it with eubooks.",
    ) else listOf(
        "Press Open the helper page below. It opens in your browser: drag the link “eubooks: Kindle notes” to the bookmarks bar (Ctrl+Shift+B shows the bar).",
        "Open read.amazon.com/notebook and sign in as you usually do.",
        "Click “eubooks: Kindle notes” in the bookmarks bar. A small box counts your books, about one a second; keep the page open until it says saved.",
        if (downloads) "Your browser saves kindle-notebook-(date).html in Downloads, and eubooks finds it there by itself."
        else "Your browser saves kindle-notebook-(date).html in Downloads. Put it in the folder below, or drop it on this window. (With Also look in Downloads switched on under More, it is found by itself.)",
    )

    fun note(way: KindleWay, phone: Boolean, allAtOnce: Boolean): String? =
        if (way == KindleWay.WEB && allAtOnce) (if (phone) "Some phone browsers don't run bookmarks like this one. Then run it on a computer and send the file to this phone. "
            else "No bookmarks bar? The helper page also has the same code to paste into the browser's console (F12, then Console). ") +
            "The helper only reads your notebook page: it changes nothing and sends nothing anywhere, and eubooks itself never contacts Amazon. " +
            "Kindle lets out at most what the publisher allows of each book; highlights past that come over cut short, and eubooks finds where they end in your copy."
        else note(way)

    fun note(way: KindleWay): String? = when (way) {
        KindleWay.ANDROID, KindleWay.IOS, KindleWay.PC, KindleWay.WEB ->
            "One export per book, and only books with highlights need one. Kindle lets out at most what the publisher allows of each book (often about a tenth); highlights past that come over cut short, and eubooks finds where they end in your copy."
        KindleWay.EREADER ->
            "My Clippings holds every highlight made on that e-reader, never cut short, but not those made in the Kindle apps: bring those by the app's Export notebook."
    }
}

/** "Bring your Kindle": which Kindle, its steps, the door that stays ready, and what has come over. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun KindleScreen(store: Store, kindle: KindleIn, onClose: () -> Unit, onOpen: (Shelved) -> Unit) {
    val host = LocalHost.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    host.Back(true, onClose)
    LaunchedEffect(Unit) { kindle.refresh() }
    var choosing by remember { mutableStateOf(store.kindleWays.isEmpty()) }
    var open by remember { mutableStateOf<String?>(null) }
    var more by remember { mutableStateOf(false) }
    var stepsOpen by remember { mutableStateOf(false) }
    // with "All books at once" on, the browser way is shown whichever ways were chosen: it is how every book comes at once
    val ways = (store.kindleWays.mapNotNull { KindleWay.of(it) } + listOfNotNull(KindleWay.WEB.takeIf { store.kindleAllAtOnce })).distinct().sortedBy { it.ordinal }
    val pad = Modifier.fillMaxWidth().padding(horizontal = 16.dp)

    fun receive(files: List<Pair<String, () -> java.io.InputStream>>) { scope.launch { kindle.receive(files) } }

    Column(Modifier.fillMaxSize().background(colors.background)) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onClose) { Text("Back") }
            Text("Bring your Kindle", style = MaterialTheme.typography.titleLarge, color = colors.onBackground, modifier = Modifier.weight(1f))
            if (kindle.busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // what just happened
            if (kindle.said.isNotEmpty()) item {
                Surface(pad.clickable { kindle.dismiss() }, shape = MaterialTheme.shapes.medium, tonalElevation = 2.dp) {
                    SelectionContainer { Text(kindle.said.joinToString("\n"), Modifier.padding(12.dp), color = colors.onSurface, style = MaterialTheme.typography.bodyMedium) }
                }
            }

            if (choosing) {
                item {
                    Text("Where do you read on Kindle? Choose each one you use; eubooks shows only their steps.", pad, color = colors.onSurfaceVariant)
                }
                items(KindleWay.entries) { w ->
                    val on = w.key in store.kindleWays
                    EuSwitchRow(w.label, on, { v -> store.chooseKindleWays(if (v) store.kindleWays + w.key else store.kindleWays - w.key) }, pad)
                }
                item {
                    Row(pad, horizontalArrangement = Arrangement.End) {
                        FilledTonalButton(onClick = { choosing = false }, enabled = store.kindleWays.isNotEmpty()) { Text("Show the steps") }
                    }
                }
            }

            val st = kindle.statuses
            // the steps: first while nothing has come; once things have, under the list, folded to one line
            fun androidx.compose.foundation.lazy.LazyListScope.steps() {
                if (choosing) return
                if (st.isNotEmpty()) item {
                    EuFoldHeader("How to bring more", ways.size, stepsOpen, modifier = pad) { stepsOpen = !stepsOpen }
                }
                if (st.isEmpty() || stepsOpen) {
                    for (w in ways) item(key = "way-" + w.key) { WayCard(w, host.device, store, pad) }
                    item {
                        Row(pad, horizontalArrangement = Arrangement.End) { TextButton(onClick = { choosing = true }) { Text("Another way, or fewer") } }
                    }
                }
            }
            if (st.isEmpty()) steps()

            // the door
            item { DoorCard(store, kindle, pad, more, { more = it }, ::receive) }

            // what has come over
            if (st.isNotEmpty()) {
                item { Text(summary(st), pad, style = MaterialTheme.typography.titleSmall, color = colors.onBackground) }
                val waiting = st.count { it.state == KindleTransfer.State.WAITING }
                if (waiting > 0) item {
                    Surface(pad, shape = MaterialTheme.shapes.medium, tonalElevation = 1.dp) {
                        Column(Modifier.padding(12.dp)) {
                            Text("Kindle books are locked to Amazon's apps, so eubooks puts your highlights into your own copy (EPUB) of each book. " +
                                "Add them with Add my copy, or let eubooks look for them in a folder of yours.", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                            Spacer(Modifier.height(8.dp))
                            FilledTonalButton(onClick = { host.chooseFolder { f -> if (f != null) scope.launch { kindle.findCopies(f) } } }) {
                                Text("Find my copies in a folder")
                            }
                        }
                    }
                }
                for (s in st.sortedWith(compareBy({ order(it.state) }, { it.incoming.book.title.lowercase() }))) item(key = "k-" + s.incoming.key) {
                    BookRow(s, kindle, open == s.incoming.key, { open = if (open == s.incoming.key) null else s.incoming.key }, onOpen, pad) {
                        host.chooseBooks { chosen -> scope.launch { kindle.receive(chosen) } }
                    }
                }
                steps()
            }
        }
    }
}

private fun order(s: KindleTransfer.State) = when (s) {
    KindleTransfer.State.TO_CONFIRM -> 0; KindleTransfer.State.WAITING -> 1; KindleTransfer.State.IN_BOOK -> 2; KindleTransfer.State.NO_COPY -> 3
}

private fun summary(st: List<KindleTransfer.Status>): String {
    fun n(s: KindleTransfer.State) = st.count { it.state == s }
    return listOfNotNull(
        com.eumeter.eubooks.core.KindleIntake.plural(st.size, "book") + " came over",
        n(KindleTransfer.State.IN_BOOK).takeIf { it > 0 }?.let { "$it in your copies" },
        n(KindleTransfer.State.TO_CONFIRM).takeIf { it > 0 }?.let { "$it to confirm" },
        n(KindleTransfer.State.WAITING).takeIf { it > 0 }?.let { "$it waiting for your copy" },
        n(KindleTransfer.State.NO_COPY).takeIf { it > 0 }?.let { "$it kept without a copy" },
    ).joinToString(" · ")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WayCard(w: KindleWay, here: String, store: Store, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val host = LocalHost.current
    val helper = w == KindleWay.WEB && store.kindleAllAtOnce
    var copied by remember { mutableStateOf("") }
    Surface(modifier, shape = MaterialTheme.shapes.medium, tonalElevation = 1.dp) {
        Column(Modifier.padding(14.dp)) {
            Text(if (helper) "All your books at once, from Kindle in a browser" else w.label, style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
            Spacer(Modifier.height(6.dp))
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    KindleSteps.steps(w, here, store.kindleAllAtOnce, store.kindleDownloads).forEachIndexed { i, s ->
                        Row {
                            Text("${i + 1}.", Modifier.width(22.dp), color = colors.primary, fontWeight = FontWeight.SemiBold)
                            Text(s, color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    KindleSteps.note(w, here == "phone", store.kindleAllAtOnce)?.let { Text(it, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
                }
            }
            if (helper) {
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (here != "phone") FilledTonalButton(onClick = {
                        // a page of our own, opened in the person's browser: the link to drag, and the code for the console
                        val f = java.io.File(host.dataDir, "kindle-helper.html")
                        runCatching { f.parentFile?.mkdirs(); f.writeText(KindleHelper.page()); host.openOutside(f.toURI().toString()) }
                    }) { Text("Open the helper page") }
                    FilledTonalButton(onClick = { host.copy(KindleHelper.bookmarklet); copied = "The helper is copied, as a bookmark's address." }) { Text("Copy the helper") }
                    if (here != "phone") TextButton(onClick = { host.copy(KindleHelper.script); copied = "The helper is copied, to paste into the browser's console." }) { Text("Copy it for the console") }
                }
                if (copied.isNotEmpty()) Text(copied, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DoorCard(store: Store, kindle: KindleIn, modifier: Modifier, more: Boolean, setMore: (Boolean) -> Unit,
                     receive: (List<Pair<String, () -> java.io.InputStream>>) -> Unit) {
    val host = LocalHost.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val door = host.doorDir
    Surface(modifier, shape = MaterialTheme.shapes.medium, tonalElevation = 2.dp) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("eubooks is ready", style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
            SelectionContainer {
                Text(
                    if (door == null) "Share Kindle's exports to eubooks, or open them with it: it takes them in whenever they come, and puts each highlight in your own copy of the book."
                    else "Files put here are taken in while eubooks is open, and each highlight goes into your own copy of the book:\n${door.path}",
                    color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { host.chooseFiles(receive) }) { Text("Choose files") }
                FilledTonalButton(onClick = { val t = host.paste(); scope.launch { kindle.receivePasted(t.orEmpty()) } }) { Text("Paste") }
                if (door != null) TextButton(onClick = { door.mkdirs(); host.showFolder(door) }) { Text("Open the folder") }
            }
            if (!more) TextButton(onClick = { setMore(true) }) { Text("More") }
            else {
                if (door != null) EuSwitchRow("Also look in Downloads", store.kindleDownloads, { store.chooseKindleDownloads(it) },
                    about = "Kindle's exports saved there come in by themselves. Only Kindle notes are taken; nothing else there is read twice or moved.")
                EuSwitchRow("All books at once from Kindle in a browser", store.kindleAllAtOnce, { store.chooseKindleAllAtOnce(it) },
                    about = "A helper you run on your own Kindle notebook page, in your own browser, saves every book's highlights and notes in one file for eubooks. It only reads that page; eubooks itself never contacts Amazon.")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BookRow(s: KindleTransfer.Status, kindle: KindleIn, isOpen: Boolean, toggle: () -> Unit, onOpen: (Shelved) -> Unit,
                    modifier: Modifier, addCopy: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val b = s.incoming.book
    val hs = b.clips.count { it.kind == Kind.HIGHLIGHT }
    val ns = b.clips.count { it.kind == Kind.NOTE || it.note.isNotEmpty() }
    Surface(modifier, shape = MaterialTheme.shapes.medium, tonalElevation = 1.dp) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth().clickable(onClick = toggle), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(b.title.ifBlank { "A book without a title" }, color = colors.onSurface, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (b.author.isNotBlank()) Text(b.author, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    Text(listOfNotNull(com.eumeter.eubooks.core.KindleIntake.plural(hs, "highlight"), if (ns > 0) com.eumeter.eubooks.core.KindleIntake.plural(ns, "note") else null).joinToString(", ") +
                        " · from " + s.incoming.from.joinToString(", ") { it.words.removePrefix("a ").removePrefix("the ") },
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                }
            }
            when (s.state) {
                KindleTransfer.State.IN_BOOK -> {
                    val c = kindle.counts(s)
                    val bk = s.book!!
                    Text("In “${bk.title}”: ${c.sentence}", color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        kindle.shelved(bk.id)?.let { sh -> FilledTonalButton(onClick = { onOpen(sh) }) { Text("Open") } }
                        TextButton(onClick = { kindle.decide(s, null); scope.launch { kindle.refresh() } }) { Text("Not my copy") }
                    }
                }
                KindleTransfer.State.TO_CONFIRM -> {
                    Text("Is one of these your copy?", color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (m in s.candidates.take(3)) FilledTonalButton(onClick = { kindle.decide(s, m.book.id); scope.launch { kindle.refresh() } }) {
                            Text(m.book.title + (m.book.authors.firstOrNull()?.let { " — $it" } ?: ""), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        TextButton(onClick = addCopy) { Text("Add my copy") }
                        TextButton(onClick = { kindle.decide(s, null); scope.launch { kindle.refresh() } }) { Text("I have no copy") }
                    }
                }
                KindleTransfer.State.WAITING -> {
                    Text("Waiting for your own copy: its highlights go in the moment you add it.", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = addCopy) { Text("Add my copy") }
                        TextButton(onClick = { kindle.decide(s, null); scope.launch { kindle.refresh() } }) { Text("I have no copy") }
                    }
                }
                KindleTransfer.State.NO_COPY -> {
                    Text("Kept here, without a copy.", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = { kindle.undecide(s); scope.launch { kindle.refresh() } }) { Text("I have a copy after all") }
                }
            }
            EuFoldHeader("Its highlights and notes", b.clips.count { it.text.isNotBlank() }, isOpen, onToggle = toggle)
            if (isOpen) SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (c in b.clips.filter { it.text.isNotBlank() }) {
                        Column {
                            Text(listOfNotNull(c.colour.ifBlank { null }, c.page.ifBlank { null }?.let { "page $it" }, c.locationText.ifBlank { null }?.let { "location $it" }).joinToString(" · "),
                                color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                            Text(c.text, color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
                            if (c.note.isNotBlank()) Text("Note: " + c.note, color = colors.primary, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

/** What a share brought, said plainly; on the phone, shown over the Kindle app the share came from. */
@Composable
fun ArrivedCard(lines: List<String>?, onNext: () -> Unit, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().background(colors.background).padding(20.dp), Alignment.Center) {
        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, tonalElevation = 2.dp) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("eubooks", style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                if (lines == null) Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp); Spacer(Modifier.width(12.dp))
                    Text("Taking it in…", color = colors.onSurfaceVariant)
                } else SelectionContainer { Text(lines.joinToString("\n").ifEmpty { "Nothing came with that." }, color = colors.onSurface) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onOpen, enabled = lines != null) { Text("Open eubooks") }
                    Spacer(Modifier.width(8.dp))
                    FilledTonalButton(onClick = onNext, enabled = lines != null) { Text("Next book") }
                }
            }
        }
    }
}
