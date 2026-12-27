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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.eubooks.core.Kind
import com.eumeter.eubooks.core.KindleHelper
import com.eumeter.eubooks.core.KindleIntake
import com.eumeter.eubooks.core.KindleTransfer
import com.eumeter.look.EuSelectable
import com.eumeter.look.EuFoldHeader
import com.eumeter.look.EuLabel
import com.eumeter.look.EuNavRow
import com.eumeter.look.EuSearchField
import com.eumeter.look.EuTopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Kindles a person may read on, for the one-book-at-a-time way (docs/EUBOOKS.md, "Bring your Kindle"): the phone
 * apps first, as most people come from them.
 */
enum class KindleWay(val key: String, val label: String) {
    ANDROID("android", "Kindle app on an Android phone or tablet"),
    IOS("ios", "Kindle app on an iPhone or iPad"),
    PC("pc", "Kindle for PC or Mac"),
    WEB("web", "Kindle in a web browser, one book"),
    EREADER("ereader", "A Kindle e-reader");

    companion object { fun of(k: String) = entries.firstOrNull { it.key == k } }
}

/**
 * THE WAYS TO BRING A KINDLE OVER, as plain rows, the best first (Jim, 2026-12-23: "why switches at all its just
 * showing instructions?"). Each opens its own short steps; none is behind a switch or a "More".
 */
enum class KindleRoute(val key: String) {
    /** Every book at once, by the helper run on Kindle's own notebook page in the person's browser. */
    SITE("site"),
    /** Every highlight made on an e-reader, from its My Clippings file. */
    EREADER("ereader"),
    /** The Kindle apps' Export notebook: one book at a time. */
    APP("app"),
    /** A file the person already has, or the notebook page's words pasted. */
    FILE("file");

    fun title(phone: Boolean) = when (this) {
        SITE -> if (phone) "Everything at once, with a computer" else "Everything at once, from the Kindle website"
        EREADER -> "A Kindle e-reader by USB"
        APP -> if (phone) "One book at a time, from the Kindle app on this phone" else "One book at a time, from the Kindle app"
        FILE -> "A file you already have"
    }

    fun about(phone: Boolean) = when (this) {
        SITE -> if (phone) "The fast way, done on a computer: it needs a computer's web browser. Your highlights then come to this phone."
            else "Every book's highlights and notes in one file. No e-reader needed. About a second a book."
        EREADER -> if (phone) "Everything highlighted on that e-reader, from its My Clippings file."
            else "Everything highlighted on that e-reader at once. Plug it in while this page is open."
        APP -> if (phone) "Works on this phone as it is. The slow way: about seven taps for each book."
            else "The slow way, for when the others cannot be used."
        FILE -> if (phone) "Choose it, share it to eubooks, or paste a notebook page's words."
            else "Drop it on this window, choose it, or paste a notebook page's words."
    }

    companion object {
        /** In the order shown. The phone leads with what needs a computer because it is the only way to all books at once; what works on the phone itself is next. */
        fun shown(phone: Boolean) = if (phone) listOf(SITE, APP, EREADER, FILE) else listOf(SITE, EREADER, APP, FILE)
    }
}

/**
 * THE AMAZONS whose page of a person's Kindle notes and highlights has a known address. The person says which is theirs
 * (never guessed from the language, never one country by default); eubooks only shows the address and, when the PERSON
 * presses the button, hands it to their own browser. eubooks itself has no internet. The addresses are as the
 * open-source readers of the page list them (docs/EUBOOKS.md, "What the helper relies on"); none was opened from here.
 */
object KindleSites {
    class Site(val key: String, val shop: String, val host: String) { val address: String get() = "https://$host/notebook" }

    /** In the order of Amazon's own list of its Kindle stores' reading pages, not by name. */
    val all = listOf(
        Site("com", "amazon.com", "read.amazon.com"),
        Site("uk", "amazon.co.uk", "read.amazon.co.uk"),
        Site("de", "amazon.de", "lesen.amazon.de"),
        Site("fr", "amazon.fr", "lire.amazon.fr"),
        Site("es", "amazon.es", "leer.amazon.es"),
        Site("it", "amazon.it", "leggi.amazon.it"),
        Site("jp", "amazon.co.jp", "read.amazon.co.jp"),
        Site("in", "amazon.in", "read.amazon.in"),
    )

    fun of(key: String): Site? = all.firstOrNull { it.key == key }
}

/**
 * THE STEPS ONLY THE PERSON CAN DO, per way, the fewest there are. Everything after
 * the file reaches eubooks is eubooks' own work. [here]: eubooks is on the phone
 * ("phone") or the computer ("computer"). The app's menus are as documented and
 * reported (docs/EUBOOKS.md lists what is still to be checked on a real device).
 */
object KindleSteps {
    /** One book at a time, from each Kindle. */
    fun steps(way: KindleWay, here: String): List<String> {
        val phone = here == "phone"
        val appSteps = listOf(
            "In the Kindle app, open a book you highlighted.",
            "Tap the middle of the page, then the notebook icon at the top.",
            "In the notebook, tap Share (or Export), then Export notebook. Choose “None” for the citation style.",
        )
        return when (way) {
            KindleWay.ANDROID -> appSteps + if (phone)
                "Choose eubooks in the list. eubooks does the rest; go back to Kindle for the next book. (If your Kindle app sends it by email instead, open the attachment and choose eubooks.)"
            else "Send the file to this computer the way you usually do (to yourself by email, a shared folder…) and drop it on this window."
            KindleWay.IOS -> appSteps + if (phone)
                "Send the file to this phone (by email to yourself, or a shared folder), then share or open it with eubooks."
            else "Mail it to yourself or save it to Files, then drop the file on this window."
            KindleWay.PC -> listOf(
                "In Kindle for PC or Mac, open a book you highlighted.",
                "Open the notebook (the icon at the top right).",
                "Choose Export notes (at the top of the notebook), citation style “None”, then Export. Kindle saves an HTML file and opens it in your browser.",
                if (phone) "Move that file to this phone, then share it to eubooks or use Choose files."
                else "Drop that file on this window. (Kindle for PC run on this computer through Wine: eubooks finds its exports by itself while this page is open.)",
            )
            KindleWay.WEB -> listOf(
                "In your own browser, open Kindle's page of your notes and highlights (read.amazon.com/notebook, or your country's) and sign in as you usually do.",
                "Choose a book on the left.",
                if (phone) "Select all the page's words, copy them, and tap Paste under “A file you already have”."
                else "Save the page (Ctrl+S, “Webpage, HTML only”) and drop the file on this window, or select all (Ctrl+A), copy, and press Paste under “A file you already have”.",
            )
            KindleWay.EREADER -> if (phone) listOf(
                "Connect the Kindle to this phone with a USB cable (USB-C, or with an adapter).",
                "Tap Choose the file, open the Kindle, then documents, and choose My Clippings.txt.",
            ) else listOf(
                "Connect the Kindle to this computer with its USB cable, with this page open.",
                "That is all: eubooks reads My Clippings.txt from the Kindle by itself, and what came is shown here. Connect it again any time for what is new.",
            )
        }
    }

    /** Every book at once, on the computer: what the person does, in four steps. The buttons stand under the step they belong to. */
    val site = listOf(
        "Put the helper in your browser: open the helper page and drag its button, eubooks: Kindle notes, to the bookmarks bar.",
        "Open Kindle's page of your notes and highlights, signed in as you usually are.",
        "On that page, click eubooks: Kindle notes in the bookmarks bar. A box in the corner counts your books, about one a second. Leave the page open until it says saved.",
        "Your browser saves one file, kindle-notebook-(date).html. eubooks takes it in and shows what came.",
    )

    /** Why a helper at all, in one line. */
    const val WHY = "eubooks has no internet and cannot sign in to Amazon. So you run a small helper yourself, in your own browser, on Kindle's own page of your notes. It saves one file, and eubooks reads the file."

    const val HELPER_ONLY_READS = "The helper only reads that page. It changes nothing there and sends nothing anywhere but into the file it saves. " +
        "Kindle gives out at most what each book's publisher allows: highlights past that stay hidden or come cut short, and eubooks says for which books."

    /** What may go wrong on the way, each with what to do: depth, behind one fold. */
    val siteTroubles = listOf(
        "No bookmarks bar" to "Ctrl+Shift+B shows it in Firefox, Chrome, Edge, Brave and Vivaldi (Cmd+Shift+B on a Mac). Or press Copy the helper, make a new bookmark in your browser, and paste what was copied as its address. The helper page says how in each browser.",
        "No bookmark at all" to "On Kindle's page press F12 and choose Console, press Copy it for the console here, paste, and press Enter. The browser may first ask you to type “allow pasting”.",
        "Amazon asks you to sign in again half way" to "The helper saves what it has read. Sign in, go back to the notes page and click the bookmark again: it reads only the books still missing, and eubooks puts the files together.",
        "The box says the page is not what it expects" to "Amazon has changed its page. Press Copy what I saw in the box and send that to whoever looks after eubooks. It holds counts and the page's own element names, never a title or a word of a book.",
        "No file appears" to "Press Save the file again in the box, and allow the page to download if the browser asks.",
    )

    /** The phone: what it can do about all books at once, said as it is. */
    val sitePhone = listOf(
        "On a computer, open eubooks, then Bring your Kindle. The first way there, Everything at once, from the Kindle website, takes a few minutes for a whole library.",
        "With eusync on both devices and “Keep your books on all your devices” on, the highlights placed in your books there come to this phone by themselves.",
        "Without eusync: send the file the helper saved, kindle-notebook-(date).html, to this phone, and open it with eubooks or share it to eubooks.",
    )

    /** The same helper in a phone's own browser: kept for whoever wants to try; never tried by us on a phone. */
    val sitePhoneTry = listOf(
        "Tap Copy the helper below.",
        "In your phone's browser, bookmark any page, then edit that bookmark: name it eubooks and paste the helper as its address.",
        "Open Kindle's page of your notes and highlights and sign in as you usually do. Then type eubooks in the address bar and tap the bookmark of that name. A small box counts your books, about one a second; keep the page open until it says saved.",
        "Open the file it saved, kindle-notebook-(date).html, from the browser's downloads, and share it to eubooks or open it with eubooks.",
    )

    fun note(way: KindleWay): String = when (way) {
        KindleWay.ANDROID, KindleWay.IOS, KindleWay.PC, KindleWay.WEB ->
            "One export per book, and only books with highlights need one. Kindle lets out at most what the publisher allows of each book (often about a tenth); highlights past that come over cut short, and eubooks finds where they end in your copy."
        KindleWay.EREADER ->
            "My Clippings holds every highlight made on that e-reader, never cut short, but not those made in the Kindle apps or on the website: bring those the first way."
    }
}

/**
 * "BRING YOUR KINDLE", ONE PLAIN PAGE (Jim, 2026-12-23): a line of what will happen, then the ways as rows, the best
 * first, each one tap from its steps. On the computer the main way's steps stand open on the page itself. No switch
 * anywhere: nothing here is a setting. While the page is open eubooks looks by itself where Kindle's files land (the
 * door folder, a connected e-reader, and Downloads once the person said it may); when something comes, the page shows
 * what came ([KindleResult]), and that can be opened again from the top of this page at any time.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun KindleScreen(store: Store, kindle: KindleIn, onClose: () -> Unit, onOpen: (Shelved) -> Unit) {
    val host = LocalHost.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val phone = host.device == "phone"
    var route by remember { mutableStateOf<KindleRoute?>(null) }
    var result by remember { mutableStateOf(false) }
    host.Back(true) { when { route != null -> route = null; result -> result = false; else -> onClose() } }
    LaunchedEffect(Unit) {
        try { kindle.refresh() } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Throwable) {}
        if (store.kindleWays.isEmpty()) store.chooseKindleWays(setOf("seen"))
    }
    // ONLY WHILE THIS PAGE IS OPEN: the places Kindle's files land in are looked at by themselves, at once and then every two seconds
    DisposableEffect(kindle) { kindle.watching = true; onDispose { kindle.watching = false } }
    if (host.doorDir != null) LaunchedEffect(kindle, store.kindleDownloads) { while (true) { runCatching { kindle.look() }; kotlinx.coroutines.delay(2000) } }
    // something came while the page was open: what came is shown
    val arrivedAtOpen = remember { kindle.arrived }
    var shownFor by remember { mutableStateOf(arrivedAtOpen) }
    LaunchedEffect(kindle.arrived) { if (kindle.arrived != shownFor) { shownFor = kindle.arrived; route = null; result = true } }
    val pad = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
    // read here, while the page is composed, never inside a list's own block (see KindleResult): a worker thread writes them
    val st = kindle.statuses
    val unreadFiles = kindle.unread
    val downloadsToo = store.kindleDownloads

    fun receive(files: List<Pair<String, () -> java.io.InputStream>>) { scope.launch { kindle.receive(files, forKindle = true) } }

    Column(Modifier.fillMaxSize().background(colors.background)) {
        val r = route
        EuTopBar(when { r != null -> r.title(phone); result -> "What came from Kindle"; else -> "Bring your Kindle" },
            onBack = { when { route != null -> route = null; result -> result = false; else -> onClose() } }) {
            if (kindle.busy) CircularProgressIndicator(Modifier.padding(end = 8.dp).size(20.dp), strokeWidth = 2.dp)
        }
        when {
            r != null -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item { Text(r.about(phone), pad, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
                item { Box(pad) { RouteSteps(r, store, kindle, ::receive) } }
            }
            result -> KindleResult(store, kindle, pad, onOpen) { route = null; result = false }
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    SelectionContainer {
                        Text("Your highlights and notes come over. Your books are your own copies: Kindle's are locked to Amazon's apps, so each highlight goes into your own copy of the book.",
                            pad, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                // what has come over, to open again at any time
                if (st.isNotEmpty() || unreadFiles.isNotEmpty()) item(key = "came") {
                    Surface(pad, shape = MaterialTheme.shapes.medium, tonalElevation = 2.dp) {
                        EuNavRow("What has come over", { result = true }, Modifier.padding(horizontal = 14.dp),
                            about = if (st.isEmpty()) "Nothing yet. ${KindleIntake.plural(unreadFiles.size, "file")} could not be read." else summary(st))
                    }
                }
                val ways = KindleRoute.shown(phone)
                // the computer: the main way's steps stand open here, nothing to press to see them
                if (!phone) item(key = "main") {
                    Surface(pad, shape = MaterialTheme.shapes.medium, tonalElevation = 1.dp) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(KindleRoute.SITE.title(false), style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
                            Text(KindleRoute.SITE.about(false), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                            RouteSteps(KindleRoute.SITE, store, kindle, ::receive)
                        }
                    }
                }
                if (!phone) item { Text("Other ways", pad.padding(top = 6.dp), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant) }
                items(if (phone) ways else ways - KindleRoute.SITE, key = { "way-" + it.key }) { w ->
                    EuNavRow(w.title(phone), { route = w }, pad, about = w.about(phone))
                }
                // what eubooks does by itself while this page is open, said plainly
                host.doorDir?.let { door ->
                    item {
                        SelectionContainer {
                            Text("While this page is open, eubooks takes in by itself: a file dropped on this window, a file put in ${door.path}, My Clippings from a connected Kindle e-reader" +
                                (if (downloadsToo) ", and Kindle's notes saved in Downloads." else ". It does not look in Downloads unless you say so in step 4."),
                                pad.padding(top = 6.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

/** A step: its number, its words, and under them whatever the person presses for it. */
@Composable
private fun Step(n: Int, words: String, under: @Composable () -> Unit = {}) {
    val colors = MaterialTheme.colorScheme
    Row {
        Text("$n.", Modifier.width(22.dp), color = colors.onSurfaceVariant, fontWeight = FontWeight.SemiBold)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SelectionContainer { Text(words, color = colors.onSurface, style = MaterialTheme.typography.bodyMedium) }
            under()
        }
    }
}

@Composable
private fun QuietLine(words: String) = SelectionContainer { Text(words, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }

/** One way's steps, with the buttons each step needs. The same on the page itself (the computer's main way) and on a way's own page. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RouteSteps(route: KindleRoute, store: Store, kindle: KindleIn, receive: (List<Pair<String, () -> java.io.InputStream>>) -> Unit) {
    val host = LocalHost.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val phone = host.device == "phone"
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when (route) {
            KindleRoute.SITE -> if (phone) {
                QuietLine("On a phone, Kindle gives out its notes one book at a time. All books at once is done in a web browser on a computer, where a small helper can run on Kindle's own page of your notes.")
                KindleSteps.sitePhone.forEachIndexed { i, s -> Step(i + 1, s) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { host.chooseFiles(onChosen = receive) }) { Text("Choose the saved file") }
                }
                var trying by remember { mutableStateOf(false) }
                var copied by remember { mutableStateOf(false) }
                EuFoldHeader("Try it in this phone's browser", KindleSteps.sitePhoneTry.size, trying) { trying = !trying }
                if (trying) {
                    QuietLine("This has not been tried on a phone, and some phone browsers refuse a bookmark of this kind. If nothing happens, use a computer.")
                    KindleSteps.sitePhoneTry.forEachIndexed { i, s -> Step(i + 1, s) }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { host.copy(KindleHelper.bookmarklet); copied = true }) { Text("Copy the helper") }
                    }
                    if (copied) QuietLine("The helper is copied, as a bookmark's address.")
                    QuietLine(KindleSteps.HELPER_ONLY_READS)
                }
            } else {
                var copied by remember { mutableStateOf("") }
                var troubles by remember { mutableStateOf(false) }
                // what the person pressed on this visit: each step then says what to do next
                var helperOpened by remember { mutableStateOf(false) }
                var kindleOpened by remember { mutableStateOf(false) }
                val site = KindleSites.of(store.kindleSite)
                QuietLine(KindleSteps.WHY)
                Step(1, KindleSteps.site[0]) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = {
                            // a page of our own, opened in the person's browser: the button to drag, every other way in, and what to do when something fails
                            val f = java.io.File(host.dataDir, "kindle-helper.html")
                            runCatching { f.parentFile?.mkdirs(); f.writeText(KindleHelper.page(site?.address)); host.openOutside(f.toURI().toString()) }
                            helperOpened = true; copied = ""
                        }) { Text("Open the helper page") }
                        TextButton(onClick = { host.copy(KindleHelper.bookmarklet); helperOpened = false; copied = "Copied. In your browser, make a new bookmark and paste this as its address. Then go on with step 2." }) { Text("Copy the helper") }
                    }
                    if (helperOpened) QuietLine("The helper page is open in your browser. Drag its button to the bookmarks bar there, then come back here for step 2.")
                    if (copied.isNotEmpty()) QuietLine(copied)
                }
                Step(2, KindleSteps.site[1]) {
                    QuietLine("Which Amazon are your Kindle books from?")
                    // they wrap onto as many lines as the window needs: none is ever cut off or out of sight
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (s in KindleSites.all) FilterChip(selected = s.key == store.kindleSite, onClick = { store.chooseKindleSite(s.key) }, label = { EuLabel(s.shop) })
                    }
                    if (site != null) {
                        SelectionContainer { Text(site.address, color = colors.onSurface, style = MaterialTheme.typography.bodyMedium) }
                        // the PERSON opens it, in their own browser: eubooks asks Amazon for nothing, now or ever
                        FilledTonalButton(onClick = { host.openOutside(site.address); kindleOpened = true }) { Text("Open Kindle's notebook page") }
                        if (kindleOpened) QuietLine("Kindle's page is opening in your browser. Sign in there if it asks, and do step 3 on that page.")
                    } else QuietLine("Choose yours and its address shows here, with a button to open it. If yours is not in the list, open your Amazon's page of Kindle notes yourself: the helper works there too.")
                }
                Step(3, KindleSteps.site[2])
                Step(4, KindleSteps.site[3]) {
                    if (store.kindleDownloads) {
                        QuietLine("eubooks is looking in Downloads while this page is open, and takes Kindle's notes from there, nothing else. When the file is saved, this page shows what came, by itself.")
                        TextButton(onClick = { store.chooseKindleDownloads(false); if (store.kindleWatch) store.chooseKindleWatch(false) }, contentPadding = PaddingValues(0.dp)) { Text("Stop looking in Downloads") }
                    } else {
                        QuietLine("Press the button and eubooks finds the file in Downloads by itself while this page is open; it takes Kindle's notes from there and nothing else. Or drop the file on this window, or choose it under A file you already have.")
                        FilledTonalButton(onClick = { store.chooseKindleDownloads(true) }) { Text("Look in Downloads for it") }
                    }
                }
                EuFoldHeader("If something does not work", KindleSteps.siteTroubles.size, troubles) { troubles = !troubles }
                if (troubles) {
                    for ((what, todo) in KindleSteps.siteTroubles) SelectionContainer {
                        Column {
                            Text(what, color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
                            Text(todo, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    TextButton(onClick = { host.copy(KindleHelper.script); copied = "Copied, to paste into the browser's console." }, contentPadding = PaddingValues(0.dp)) { Text("Copy it for the console") }
                }
                QuietLine(KindleSteps.HELPER_ONLY_READS)
            }

            KindleRoute.EREADER -> {
                KindleSteps.steps(KindleWay.EREADER, host.device).forEachIndexed { i, s -> Step(i + 1, s) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { host.chooseFiles(onChosen = receive) }) { Text("Choose the file") }
                }
                if (!phone) QuietLine("If nothing comes: on the Kindle, the file is documents/My Clippings.txt (named in the Kindle's own language). Choose it, or drop it on this window.")
                QuietLine(KindleSteps.note(KindleWay.EREADER))
            }

            KindleRoute.APP -> {
                QuietLine("The Kindle apps give out one book's notes at a time, so this is one export for each book you highlighted. Everything at once is the first way.")
                // the Kindle most people have first; each opens in place
                var open by remember { mutableStateOf(KindleWay.ANDROID) }
                for (w in listOf(KindleWay.ANDROID, KindleWay.IOS, KindleWay.PC, KindleWay.WEB)) {
                    val steps = KindleSteps.steps(w, host.device)
                    EuFoldHeader(w.label, steps.size, open == w) { open = w }
                    if (open == w) steps.forEachIndexed { i, s -> Step(i + 1, s) }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { host.chooseFiles(onChosen = receive) }) { Text("Choose files") }
                    TextButton(onClick = { val t = host.paste(); scope.launch { kindle.receivePasted(t.orEmpty()) } }) { Text("Paste") }
                }
                QuietLine(KindleSteps.note(KindleWay.ANDROID))
            }

            KindleRoute.FILE -> {
                val door = host.doorDir
                SelectionContainer {
                    Text(if (door == null) "Any file from Kindle: an app's Export notebook, My Clippings.txt, an e-reader's notes (CSV), the file the helper saved on a computer, a notebook page saved from a browser, or a zip of them. Share it to eubooks, open it with eubooks, or choose it here."
                        else "Any file from Kindle: an app's Export notebook, My Clippings.txt, an e-reader's notes (CSV), the helper's file, a notebook page saved from a browser, or a zip of them. Drop it on this window, choose it, or put it in this folder, which eubooks reads whenever it is open:\n${door.path}",
                        color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { host.chooseFiles(onChosen = receive) }) { Text("Choose files") }
                    FilledTonalButton(onClick = { val t = host.paste(); scope.launch { kindle.receivePasted(t.orEmpty()) } }) { Text("Paste") }
                    if (door != null) TextButton(onClick = { door.mkdirs(); host.showFolder(door) }) { Text("Open the folder") }
                }
                QuietLine("Paste takes the words of Kindle's notebook page, copied from a browser (select all, then copy).")
            }
        }
    }
}

/** How the Kindle books stand in the list of "What came from Kindle": grouped by what is still to do, what needs the person first. */
/** The shelf's line on what came from Kindle (Books.kt): its second line and its close, in words. */
internal object KindleSaid {
    const val CLOSE = "Close this line"
    fun more(n: Int) = (if (n <= 0) "" else if (n == 1) "And 1 more like it. " else "And $n more like it. ") + "Press to see what has come from Kindle."
}

internal object KindleList {
    /** Over the figures: they count everything that has ever come, where "Just now" above them counts this time only. */
    const val TO_DATE = "Everything from Kindle so far"
    val groups = listOf(KindleTransfer.State.TO_CONFIRM, KindleTransfer.State.WAITING, KindleTransfer.State.IN_BOOK, KindleTransfer.State.NO_COPY)

    fun title(s: KindleTransfer.State) = when (s) {
        KindleTransfer.State.TO_CONFIRM -> "Which copy is yours?"
        KindleTransfer.State.WAITING -> "Waiting for your own copy"
        KindleTransfer.State.IN_BOOK -> "In your books"
        KindleTransfer.State.NO_COPY -> "Kept without a copy"
    }

    /** A list this short stands open. A longer one is folded, but for the books that need the person's word. */
    const val SHORT = 8
    /** So many lines of a kind are shown at once; the rest are one press away. */
    const val LINES = 5
    /** So many of a book's highlights are shown under it here; all of them are in the book and under All highlights. */
    const val MARKS = 40

    fun startsOpen(s: KindleTransfer.State, books: Int) = books <= SHORT || s == KindleTransfer.State.TO_CONFIRM

    /** Every word typed is in the book's title or author, whatever its capitals and accents. */
    fun matches(s: KindleTransfer.Status, query: String): Boolean {
        val words = com.eumeter.eubooks.core.Fold.key(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return true
        val hay = com.eumeter.eubooks.core.Fold.key(s.incoming.book.title + " " + s.incoming.book.author + " " + (s.book?.title ?: ""))
        return words.all { it in hay }
    }

    /** Within a group: the books with the most highlights first (what matters most to settle), never by the alphabet. */
    fun sorted(l: List<KindleTransfer.Status>) = l.sortedByDescending { s -> s.incoming.book.clips.count { it.kind == Kind.HIGHLIGHT } }

    /** Where a book's notes came from, as a person would say it. */
    fun from(s: KindleTransfer.Status) = "From " + s.incoming.from.joinToString(" and ") { it.words }
}

/**
 * WHAT CAME FROM KINDLE: the figures, to hold against Kindle's own; what to do next, if anything; what could not be
 * read; and the books as ONE compact list a person can search, grouped by what is still to do, the ones that need the
 * person first, the rest folded when there are many (a Kindle life is hundreds of books: never a card each). Nothing
 * is said twice. Worked out each time from what is kept (the files as they came, the rows), so it reads the same
 * whenever it is opened again. Shown by itself when something comes while "Bring your Kindle" is open.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KindleResult(store: Store, kindle: KindleIn, pad: Modifier, onOpen: (Shelved) -> Unit, onMore: () -> Unit) {
    val host = LocalHost.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    var open by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    // which groups stand open, once the person has folded or unfolded one; until then as KindleList.startsOpen says
    var unfolded by remember { mutableStateOf<Set<KindleTransfer.State>?>(null) }
    var allUnread by remember { mutableStateOf(false) }
    var allLimited by remember { mutableStateOf(false) }
    // Everything the list below is built from is read HERE, while the page is composed, never inside the list's own
    // block: KindleIn writes its state from a worker thread, and a list that reads it in its block can be measured
    // against two different lengths in one frame (seen: "Index 7, size 7", the window gone).
    val st = kindle.statuses
    val just = kindle.just
    val unreadFiles = kindle.unread
    // COUNTED OFF THE SCREEN'S THREAD (a long library has hundreds of books to add up), ONE COUNT AFTER ANOTHER: a
    // count is never thrown away because something changed meanwhile (the figures before stay until the next are
    // ready, and the newest state is always counted last), and a count that fails leaves the last figures standing
    // instead of ending every effect of the window.
    var figures by remember { mutableStateOf<Pair<KindleIn.Totals, KindleIn.Website?>?>(null) }
    LaunchedEffect(kindle, store) {
        snapshotFlow { kindle.statuses to store.notesVersion }.conflate().collect {
            val f = try { withContext(Dispatchers.IO) { kindle.totals() to kindle.website() } }
                catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Throwable) { null }
            if (f != null) figures = f
        }
    }
    val t = figures?.first
    val w = figures?.second
    // the sentence on what just came is for this visit only
    DisposableEffect(kindle) { onDispose { kindle.seenJust() } }
    // "Add books" here asks for the person's own copies: given as books, not as Kindle's
    fun addCopies() { host.chooseBooks { chosen -> scope.launch { kindle.receive(chosen, forKindle = false) } } }
    fun isOpen(g: KindleTransfer.State) = query.isNotBlank() || (unfolded?.contains(g) ?: KindleList.startsOpen(g, st.size))
    fun toggle(g: KindleTransfer.State) { val now = KindleList.groups.filter { isOpen(it) }.toSet(); unfolded = if (g in now) now - g else now + g }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (just.isNotEmpty()) item(key = "just") {
            SelectionContainer { Text(just, pad, color = colors.onSurface, style = MaterialTheme.typography.bodyMedium) }
        }
        val notRead = w?.notRead.orEmpty()
        if (st.isEmpty()) item(key = "none") {
            Text(if (unreadFiles.isEmpty()) "Nothing has come from Kindle yet. Bring your Kindle shows every way to bring it."
                else "No highlights have come from Kindle yet: what you gave could not be read. Why is said below.", pad, color = colors.onSurfaceVariant)
        }
        else if (t != null) item(key = "totals") {
            Surface(pad, shape = MaterialTheme.shapes.medium, tonalElevation = 1.dp) {
                SelectionContainer {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        // these are the figures TO DATE, said so: the line above ("Just now") counts only what came this time
                        Text(KindleList.TO_DATE, style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
                        for ((what, n) in resultLines(t, w)) Row {
                            Text(n, Modifier.width(72.dp), color = colors.onSurface, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text(what, color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
                        }
                        Text("Kindle shows the same figures: for all books on its notebook page, for one book at the top of its notes.", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        // WHAT TO DO NEXT, if anything: only what needs the person, the first thing first
        if (t != null && st.isNotEmpty()) item(key = "next") {
            Surface(pad, shape = MaterialTheme.shapes.medium, tonalElevation = 1.dp) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val waits = t.waiting + t.toConfirm
                    Text(if (waits == 0 && notRead.isEmpty()) "Nothing more to do" else "What to do next", style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
                    SelectionContainer {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (line in nextLines(t, notRead.size)) Text(line, color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    if (waits > 0) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(onClick = { host.chooseFolder { f -> if (f != null) scope.launch { kindle.findCopies(f) } } }) { Text("Find my copies in a folder") }
                            TextButton(onClick = { addCopies() }) { Text("Add books") }
                        }
                        QuietLine("A copy that is on your shelf under another name: press the book in the list below, then Choose from my books.")
                    }
                }
            }
        }
        // what could not be read, and why
        if (notRead.isNotEmpty() || unreadFiles.isNotEmpty()) item(key = "notread") {
            Surface(pad, shape = MaterialTheme.shapes.medium, tonalElevation = 1.dp) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Could not be read", style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
                    val lines = notRead.map { "${it.title.ifBlank { "A book" }}: ${it.failed}." } + unreadFiles
                    SelectionContainer {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            for (l in if (allUnread) lines else lines.take(KindleList.LINES)) Text(l, color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (lines.size > KindleList.LINES && !allUnread) TextButton(onClick = { allUnread = true }, contentPadding = PaddingValues(0.dp)) { Text("Show all ${lines.size}") }
                        if (unreadFiles.isNotEmpty()) TextButton(onClick = { kindle.forgetUnread() }, contentPadding = PaddingValues(0.dp)) { Text(if (notRead.isEmpty()) "Clear this list" else "Clear the files from this list") }
                    }
                }
            }
        }
        // the publisher's limit, book by book
        val limited = w?.limited.orEmpty()
        if (limited.isNotEmpty()) item(key = "limited") {
            Surface(pad, shape = MaterialTheme.shapes.medium, tonalElevation = 1.dp) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SelectionContainer {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Hidden by the publisher's limit", style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
                            Text("Kindle gives out only part of what you highlighted in these books. The rest never left Kindle; a Kindle e-reader's My Clippings file has them uncut, if they were made on one.",
                                color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                            for (b in if (allLimited) limited else limited.take(KindleList.LINES))
                                Text(b.title.ifBlank { "A book" } + (if (b.saidHighlights >= 0) ": Kindle says ${b.saidHighlights} highlights, ${b.highlights} came." else ": some highlights hidden."),
                                    color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    if (limited.size > KindleList.LINES && !allLimited) TextButton(onClick = { allLimited = true }, contentPadding = PaddingValues(0.dp)) { Text("Show all ${limited.size}") }
                }
            }
        }
        // THE BOOKS: one list, a line each, grouped by what is still to do
        if (st.isNotEmpty()) {
            val shown = st.filter { KindleList.matches(it, query) }
            item(key = "books") {
                Column(pad.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(if (query.isBlank()) "The books, ${st.size}" else "The books, ${shown.size} of ${st.size}", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    if (st.size > KindleList.SHORT) EuSearchField(query, { query = it }, Modifier.fillMaxWidth(), placeholder = "Search these books")
                    if (shown.isEmpty()) Text("No book here has those words.", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
            }
            for (g in KindleList.groups) {
                val rows = KindleList.sorted(shown.filter { it.state == g })
                if (rows.isEmpty()) continue
                item(key = "g-" + g.name) { EuFoldHeader(KindleList.title(g), rows.size, isOpen(g), folding = query.isBlank(), modifier = pad) { toggle(g) } }
                // the few that need the person's word show their question at once; any other line opens when pressed
                val asked = g == KindleTransfer.State.TO_CONFIRM && rows.size <= KindleList.LINES
                if (isOpen(g)) items(rows, key = { "k-" + it.incoming.key }) { s ->
                    BookLine(s, kindle, asked || open == s.incoming.key, { open = if (open == s.incoming.key) null else s.incoming.key }, onOpen, pad) { addCopies() }
                }
            }
        }
        item(key = "more") { Row(pad, horizontalArrangement = Arrangement.End) { TextButton(onClick = onMore) { Text(if (st.isEmpty()) "Bring your Kindle" else "Bring more") } } }
    }
}

/** What the person does next after an import, the first thing first; one sentence when there is nothing to do. */
internal fun nextLines(t: KindleIn.Totals, helperCouldNotRead: Int): List<String> = listOfNotNull(
    t.toConfirm.takeIf { it > 0 }?.let { (if (it == 1) "For 1 book eubooks found a likely copy on your shelf and asks whether it is yours." else "For $it books eubooks found a likely copy on your shelf and asks whether it is yours.") + " They are first in the list below: say which copy is yours." },
    t.waiting.takeIf { it > 0 }?.let { (if (it == 1) "1 book waits" else "$it books wait") + " for your own copy. Kindle's books are locked to Amazon's apps, so your highlights go into your own copy of each book. Add your copies, one or many, and the highlights go in by themselves." },
    helperCouldNotRead.takeIf { it > 0 }?.let { (if (it == 1) "The helper could not read 1 book." else "The helper could not read $it books.") + " Run it again on Kindle's page: it reads only what is missing, and eubooks puts the files together." },
).ifEmpty { listOf("Your highlights are in your books. Open a book from the list below, or see every highlight together under All highlights on the shelf.") }

/** The result's figures, each with its words: what a person checks against Kindle's own. */
/** The result's figures, each with its words: what a person checks against Kindle's own. */
internal fun resultLines(t: KindleIn.Totals, w: KindleIn.Website?): List<Pair<String, String>> = listOfNotNull(
    (if (t.books == 1) "book came over" else "books came over") + (w?.takeIf { it.listed >= 0 }?.let { " (Kindle's page listed ${it.listed}" + (if (it.withoutNotes > 0) "; ${it.withoutNotes} of them without a note" else "") + ")" } ?: "") to t.books.toString(),
    (if (t.highlights == 1) "highlight" else "highlights") + (if (t.notes > 0) ", and " + KindleIntake.plural(t.notes, "note") else "") to t.highlights.toString(),
    (t.placed + t.check).takeIf { t.inCopies > 0 }?.let { "placed in the text of " + KindleIntake.plural(t.inCopies, "book") + " of yours" + (if (t.check > 0) " (${t.check} of them to check: cut short by Kindle)" else "") to it.toString() },
    t.unplaced.takeIf { it > 0 }?.let { "kept with their words but not found in your copy" to it.toString() },
    t.waiting.takeIf { it > 0 }?.let { (if (it == 1) "book waits" else "books wait") + " for your own copy" to it.toString() },
    t.toConfirm.takeIf { it > 0 }?.let { (if (it == 1) "book needs" else "books need") + " your word on which copy is yours" to it.toString() },
    t.waitingHighlights.takeIf { it > 0 }?.let { (if (it == 1) "highlight is" else "highlights are") + " in those, kept until a copy is there" to it.toString() },
    t.noCopy.takeIf { it > 0 }?.let { (if (it == 1) "book is" else "books are") + " kept without a copy, as you said" to it.toString() },
    w?.notRead?.size?.takeIf { it > 0 }?.let { (if (it == 1) "book" else "books") + " could not be read (below)" to it.toString() },
    w?.limited?.size?.takeIf { it > 0 }?.let { (if (it == 1) "book has" else "books have") + " highlights hidden by the publisher's limit (below)" to it.toString() },
)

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

/**
 * ONE KINDLE BOOK, ONE LINE: its title, its author, how much came. Pressed, it opens in place with what can be done
 * about it and its highlights. The same line for five books and for five hundred.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BookLine(s: KindleTransfer.Status, kindle: KindleIn, isOpen: Boolean, toggle: () -> Unit, onOpen: (Shelved) -> Unit,
                     modifier: Modifier, addCopy: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val b = s.incoming.book
    var picking by remember { mutableStateOf(false) }
    var marks by remember { mutableStateOf(false) }
    // THESE HIGHLIGHTS BELONG TO THIS BOOK: any book of the shelf, by the person's own word, whatever its title says
    if (picking) BookPicker("Which book are these highlights in?", kindle.books(), onDismiss = { picking = false }) { chosen ->
        picking = false; kindle.pair(s, chosen.id)
    }
    var parting by remember { mutableStateOf(false) }
    if (parting) NotMyCopy(s, kindle) { parting = false }
    val hs = b.clips.count { it.kind == Kind.HIGHLIGHT }
    val ns = b.clips.count { it.kind == Kind.NOTE || it.note.isNotEmpty() }
    Surface(modifier, shape = MaterialTheme.shapes.small, tonalElevation = if (isOpen) 2.dp else 0.dp) {
        Column {
            Row(Modifier.fillMaxWidth().clickable(onClick = toggle).padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(b.title.ifBlank { "A book without a title" }, color = colors.onSurface, style = MaterialTheme.typography.bodyMedium, maxLines = if (isOpen) 3 else 1, overflow = TextOverflow.Ellipsis)
                    if (b.author.isNotBlank()) Text(b.author, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.width(12.dp))
                Text(listOfNotNull(KindleIntake.plural(hs, "highlight"), if (ns > 0) KindleIntake.plural(ns, "note") else null).joinToString(", "),
                    color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
            if (isOpen) Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                when (s.state) {
                    KindleTransfer.State.IN_BOOK -> {
                        val c = kindle.counts(s)
                        val bk = s.book!!
                        Text("In “${bk.title}”: ${c.sentence}" + (s.evidence?.let { " Known by its words: ${it.words}." } ?: ""), color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            kindle.shelved(bk.id)?.let { sh -> FilledTonalButton(onClick = { onOpen(sh) }) { Text("Open") } }
                            TextButton(onClick = { parting = true }) { Text("Not my copy") }
                        }
                    }
                    KindleTransfer.State.TO_CONFIRM -> {
                        Text("Is one of these your copy?" + (s.evidence?.let { " (${it.words.replace("this book", "“" + s.candidates.first().book.title + "”")})" } ?: ""), color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val three = s.candidates.take(3); fun name(m: com.eumeter.eubooks.core.BookMatch.Match) = m.book.title + (m.book.authors.firstOrNull()?.let { ", $it" } ?: "")
                            for (m in three) FilledTonalButton(onClick = { kindle.pair(s, m.book.id) }) {
                                // two copies of one name are told apart by their files
                                Text(name(m) + if (three.count { name(it) == name(m) } > 1) kindle.shelved(m.book.id)?.let { " · ${it.file.name}, ${size(it.file.length())}" }.orEmpty() else "", maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            TextButton(onClick = { picking = true }) { Text("Choose from my books") }
                            TextButton(onClick = addCopy) { Text("Add my copy") }
                            TextButton(onClick = { kindle.pair(s, null) }) { Text("I have no copy") }
                        }
                    }
                    KindleTransfer.State.WAITING -> {
                        Text("Waiting for your own copy: its highlights go in the moment you add it.", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(onClick = addCopy) { Text("Add my copy") }
                            TextButton(onClick = { picking = true }) { Text("Choose from my books") }
                            TextButton(onClick = { kindle.pair(s, null) }) { Text("I have no copy") }
                        }
                    }
                    KindleTransfer.State.NO_COPY -> {
                        Text("Kept here, without a copy.", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { kindle.undecide(s); scope.launch { kindle.refresh() } }) { Text("I have a copy after all") }
                            TextButton(onClick = { picking = true }) { Text("Choose from my books") }
                        }
                    }
                }
                Text(KindleList.from(s) + ".", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                val withWords = b.clips.withIndex().filter { it.value.text.isNotBlank() }
                // what the person wrote on them here while they were in a copy: shown with them, and back with them
                val mine = remember(s, marks) { if (marks && s.state != KindleTransfer.State.IN_BOOK) runCatching { kindle.ownNotes(s) }.getOrDefault(emptyMap()) else emptyMap() }
                EuFoldHeader("Its highlights and notes", withWords.size, marks) { marks = !marks }
                if (marks) SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((i, c) in withWords.take(KindleList.MARKS)) {
                            Column {
                                Text(listOfNotNull(c.colour.ifBlank { null }, c.page.ifBlank { null }?.let { "page $it" }, c.locationText.ifBlank { null }?.let { "location $it" }).joinToString(" · "),
                                    color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                                Text(c.text, color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
                                if (c.note.isNotBlank()) Text("Note: " + c.note, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                                mine[i]?.takeIf { it != c.note }?.let { Text("Your note in eubooks: $it", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
                            }
                        }
                        if (withWords.size > KindleList.MARKS) Text("The first ${KindleList.MARKS} of ${withWords.size}. All of them are kept, and are in the book once it has your copy.", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

/** "Not my copy": what happens is said before it does, and it can be taken back after. */
@Composable
internal fun NotMyCopy(s: KindleTransfer.Status, kindle: KindleIn, onDone: () -> Unit) {
    val n = kindle.counts(s).let { it.placed + it.check + it.unplaced }
    com.eumeter.look.EuConfirm(title = "Not your copy?", confirm = "Not my copy", destructive = true,
        text = (if (n == 1) "The highlight" else "The $n highlights") + " from Kindle will leave “${s.book?.title.orEmpty()}”. They stay on the Bring your Kindle page with the notes you wrote on them, and go into the copy you choose next. What you highlighted yourself stays in the book.",
        onConfirm = { onDone(); kindle.pair(s, null) }, onDismiss = onDone)
}

private fun size(n: Long): String = if (n < 1_000_000) "${(n + 500) / 1000} KB" else "%.1f MB".format(java.util.Locale.ROOT, n / 1_000_000.0)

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
                } else EuSelectable(Modifier.weight(1f, fill = false).verticalScroll(androidx.compose.foundation.rememberScrollState())) { Text(lines.joinToString("\n").ifEmpty { "Nothing came with that." }, color = colors.onSurface) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onOpen, enabled = lines != null) { Text("Open eubooks") }
                    Spacer(Modifier.width(8.dp))
                    FilledTonalButton(onClick = onNext, enabled = lines != null) { Text("Next book") }
                }
            }
        }
    }
}
