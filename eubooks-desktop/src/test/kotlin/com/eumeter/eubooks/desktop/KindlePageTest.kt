package com.eumeter.eubooks.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.platform.PlatformContext
import androidx.compose.ui.scene.CanvasLayersComposeScene
import androidx.compose.ui.scene.ComposeSceneContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import com.eumeter.eubooks.BooksApp
import com.eumeter.eubooks.BooksHost
import com.eumeter.eubooks.KindleIn
import com.eumeter.eubooks.KindleRoute
import com.eumeter.eubooks.KindleSites
import com.eumeter.eubooks.KindleSteps
import com.eumeter.eubooks.LocalHost
import com.eumeter.eubooks.Store
import com.eumeter.eubooks.core.KindleTransfer
import com.eumeter.look.EuFamily
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * "BRING YOUR KINDLE", ONE PLAIN PAGE (Jim, 2026-12-23: "why switches at all its just showing instructions?"), on the
 * real screens with no window under them, pressed by the words on them:
 *
 *  - the main way (everything at once, from the Kindle website) stands open the first time the page is seen, with
 *    nothing pressed, and there is no switch anywhere on the page;
 *  - every other way is one press away, and comes back;
 *  - Downloads and a connected e-reader are looked at ONLY while the page is open (Downloads only after the person
 *    said so), or all the time with the one standing setting;
 *  - what came is shown by itself, in figures, and reads the same when opened again;
 *  - the phone says what a phone can do, and offers no helper page.
 *
 * Made-up files in a folder of the test's own; the "drive" and "Downloads" are folders in it. The buttons that hand an
 * address to the person's browser are never pressed here.
 */
@OptIn(InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
class KindlePageTest {

    /**
     * eubooks' window on the Kindle page, pressed by its words. [phone]: the same screens as a phone draws them.
     * Everything stands in [root], a folder made for this test; "Downloads" is a folder in it, named to the desktop the
     * way the system names it (user-dirs.dirs), and that file is written only into the build's throwaway home, never
     * anywhere else: with any other home the test stops before it touches a thing.
     */
    private class Page(phone: Boolean = false, val w: Int = 760, val h: Int = 2600, private val density: Float = System.getenv("EUBOOKS_SHOT_DENSITY")?.toFloatOrNull() ?: 1f, val root: File = Files.createTempDirectory("eubooks-kindle-page").toFile()) {
        val lib = File(root, "library").apply { mkdirs() }
        val drives = File(root, "drives").apply { mkdirs() }
        val downloads = File(root, "Downloads").apply { mkdirs() }
        val backs = DeskBack()
        val desk: DeskHost
        val host: BooksHost
        val store: Store
        val kindle: KindleIn
        private val shots = System.getenv("EUBOOKS_SHOTS")?.let { File(it).apply { mkdirs() } }
        private var t = 0L
        private val owners = LinkedHashSet<SemanticsOwner>()
        private val ctx = object : PlatformContext by PlatformContext.Empty {
            override val windowInfo = object : androidx.compose.ui.platform.WindowInfo { override val isWindowFocused = true; override val containerSize = IntSize((w * density).toInt(), (h * density).toInt()) }
            override val semanticsOwnerListener = object : PlatformContext.SemanticsOwnerListener {
                override fun onSemanticsOwnerAppended(semanticsOwner: SemanticsOwner) { owners += semanticsOwner }
                override fun onSemanticsOwnerRemoved(semanticsOwner: SemanticsOwner) { owners -= semanticsOwner }
                override fun onSemanticsChange(semanticsOwner: SemanticsOwner) {}
                override fun onLayoutChange(semanticsOwner: SemanticsOwner, semanticsNodeId: Int) {}
            }
        }
        private val surface = org.jetbrains.skia.Surface.makeRasterN32Premul((w * density).toInt(), (h * density).toInt())
        private val scene: androidx.compose.ui.scene.ComposeScene

        init {
            val home = File(System.getProperty("user.home")).canonicalFile
            val testHome = System.getProperty("eu.test.home")?.let { File(it).canonicalFile }
            check(testHome != null && home == testHome) { "this test runs only in the build's throwaway home" }
            File(home, ".config").mkdirs()
            File(home, ".config/user-dirs.dirs").writeText("XDG_DOWNLOAD_DIR=\"${downloads.path}\"\n")
            System.setProperty("eubooks.library", lib.path)
            System.setProperty("eubooks.data", File(root, "data").apply { mkdirs() }.path)
            System.setProperty("eubooks.drives", drives.path)
            desk = DeskHost(backs)
            host = if (!phone) desk else object : BooksHost by desk {
                override val device = "phone"
                override val pointer = false
                override val doorDir: File? = null
                override fun lookPlaces(ways: Set<String>, downloads: Boolean) = emptyList<com.eumeter.eubooks.LookPlace>()
                @Composable override fun Back(enabled: Boolean, onBack: () -> Unit) = desk.Back(enabled, onBack)
            }
            store = Store(host, "test").apply { chooseCarrying(false) }
            kindle = KindleIn(store, host)
            scene = CanvasLayersComposeScene(Density(density), size = IntSize((w * density).toInt(), (h * density).toInt()), coroutineContext = kotlinx.coroutines.Dispatchers.Unconfined,
                composeSceneContext = object : ComposeSceneContext { override val platformContext: PlatformContext get() = ctx })
        }

        /** The Kindle page opened (as from the shelf's "Bring your Kindle"). */
        fun open(onKindle: Boolean = true) {
            scene.setContent { CompositionLocalProvider(LocalHost provides host) { EuFamily(true) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { BooksApp(store, kindle, startOnKindle = onKindle) } } } }
            pump(40)
        }

        private fun draw() { surface.canvas.clear(0); scene.render(surface.canvas.asComposeCanvas(), t * 1_000_000) }
        // what an effect or another thread wrote is told to the page before each frame, as a window's own loop does:
        // off screen nothing else tells it, and a page that stands still would never show what was written
        fun pump(n: Int = 30) = repeat(n) { androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); draw(); Thread.sleep(12); t += 16 }
        fun shot(name: String) { pump(4); val i = surface.makeImageSnapshot(); shots?.let { File(it, "$name.png").writeBytes(i.encodeToData(EncodedImageFormat.PNG)!!.bytes) } }

        private fun nodes(): List<SemanticsNode> {
            val out = ArrayList<SemanticsNode>()
            fun go(n: SemanticsNode) { out += n; n.children.forEach(::go) }
            for (o in owners.toList()) go(o.unmergedRootSemanticsNode)
            return out
        }
        /** Every word on the screen, and what a picture button is called. */
        fun words(): List<Pair<String, Rect>> = nodes().flatMap { n -> n.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text to n.boundsInRoot } +
            n.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }.map { it to n.boundsInRoot } }
        /** Switches and anything else that is on or off. */
        fun switches(): Int = nodes().count { it.config.getOrNull(SemanticsProperties.Role) == Role.Switch || it.config.getOrNull(SemanticsProperties.ToggleableState) != null }
        fun has(word: String) = words().any { it.first == word }
        fun hasPart(part: String) = words().any { it.first.contains(part) }
        fun top(word: String): Float = words().first { it.first == word }.second.top
        fun press(word: String) {
            val o: Offset = (words().firstOrNull { it.first == word } ?: throw AssertionError("“$word” is not on the screen: ${words().map { it.first }}")).second.center
            scene.sendPointerEvent(PointerEventType.Move, o, type = PointerType.Mouse, buttons = PointerButtons())
            scene.sendPointerEvent(PointerEventType.Press, o, type = PointerType.Mouse, buttons = PointerButtons(isPrimaryPressed = true)); pump(2)
            scene.sendPointerEvent(PointerEventType.Release, o, type = PointerType.Mouse, buttons = PointerButtons()); pump(30)
        }
        fun back() { backs.back(); pump(30) }
        /** Words typed into whatever has the keyboard, key by key as a keyboard sends them. */
        private val keySource = object : java.awt.Component() {}
        private val toCompose = Class.forName("androidx.compose.ui.input.key.KeyEvent_desktopKt").getMethod("toComposeEvent", java.awt.event.KeyEvent::class.java)
        private fun awt(id: Int, code: Int, ch: Char) = androidx.compose.ui.input.key.KeyEvent(toCompose.invoke(null, java.awt.event.KeyEvent(keySource, id, System.currentTimeMillis(), 0, code, ch))!!)
        fun type(words: String) {
            for (ch in words) { val code = java.awt.event.KeyEvent.getExtendedKeyCodeForChar(ch.code)
                scene.sendKeyEvent(awt(java.awt.event.KeyEvent.KEY_PRESSED, code, ch))
                scene.sendKeyEvent(awt(java.awt.event.KeyEvent.KEY_TYPED, java.awt.event.KeyEvent.VK_UNDEFINED, ch))
                scene.sendKeyEvent(awt(java.awt.event.KeyEvent.KEY_RELEASED, code, ch)); pump(1) }
            pump(30)
        }
        fun until(what: String, frames: Int = 700, test: () -> Boolean) {
            var i = 0; var notes = store.notesVersion; var list = kindle.statuses; var moved = 0
            while (!test()) {
                if (store.notesVersion != notes || kindle.statuses !== list) { moved++; notes = store.notesVersion; list = kindle.statuses }
                if (i++ > frames) throw AssertionError("never: $what. On the screen: ${words().map { it.first }}\n${standing(moved)}")
                pump(1)
            }
        }
        /** How things stand when a wait ran out: what kept changing under the page, and what every worker thread is doing. */
        private fun standing(moved: Int): String = "while waiting the rows or the books changed $moved times; busy=${kindle.busy} more=${kindle.more} arrived=${kindle.arrived} notesVersion=${store.notesVersion} books=${kindle.statuses.size}\n" +
            Thread.getAllStackTraces().filter { (t, st) -> st.isNotEmpty() && (t.name.startsWith("DefaultDispatcher") || t.name.contains("eubooks", true)) && st.any { it.className.startsWith("com.eumeter") } }
                .entries.joinToString("\n") { (t, st) -> t.name + " " + t.state + ": " + st.take(14).joinToString(" < ") { it.className.substringAfterLast('.') + "." + it.methodName + ":" + it.lineNumber } }
        /** The window closed; the folders stay, for an eubooks opened again on them. */
        fun shut() { runCatching { scene.close() } }
        /** The window closed and this test's own folder taken away. */
        fun close() { shut(); if (root.name.startsWith("eubooks-kindle-page")) root.deleteRecursively(); System.clearProperty("eubooks.drives") }
        fun <T> use(body: Page.() -> T): T = try { body() } finally { close() }
    }

    @Test fun theMainWayStandsOpenAndNothingIsASwitch() = Page().use {
        open()
        shot("kindle-1-page")
        assertTrue(has("Bring your Kindle"))
        assertTrue("what will happen, in a line", hasPart("Your highlights and notes come over. Your books are your own copies"))
        // the main way, with its steps, with nothing pressed
        assertTrue(has("Everything at once, from the Kindle website"))
        assertTrue("why a helper at all", hasPart("eubooks has no internet and cannot sign in to Amazon"))
        for (step in KindleSteps.site) assertTrue(step, has(step))
        for (b in listOf("Open the helper page", "Copy the helper", "Look in Downloads for it")) assertTrue(b, has(b))
        assertEquals("no switch anywhere: nothing here is a setting", 0, switches())
        for (gone in listOf("Show the steps", "More", "Where do you read on Kindle? Choose each one you use; eubooks shows only their steps.", "All books at once from Kindle in a browser", "Also look in Downloads"))
            assertFalse(gone, has(gone))
        // the best first: the website's way above the others, in their order
        val order = KindleRoute.shown(false).map { top(it.title(false)) }
        assertEquals("the ways in their order, the website first", order.sorted(), order)

        // the helper, copied: said, with what to do with it
        press("Copy the helper")
        assertTrue("what to do with it, and what comes next", hasPart("make a new bookmark and paste this as its address. Then go on with step 2."))
        // the person's own Amazon is asked, never assumed: no address until they say, and the step says what choosing does
        assertFalse("no Amazon is taken for granted", has("Open Kindle's notebook page") || KindleSites.all.any { has(it.address) })
        assertTrue(hasPart("Choose yours and its address shows here"))
        for (s in KindleSites.all) assertTrue(s.shop, has(s.shop))
        press("amazon.co.uk")
        assertTrue(has("https://read.amazon.co.uk/notebook")); assertTrue(has("Open Kindle's notebook page"))
        assertEquals("kept", "uk", Store(host, "test").kindleSite)
        // what to do when something fails: one fold, closed until asked
        assertFalse(has("Copy it for the console"))
        press("If something does not work")
        assertTrue(has("Copy it for the console")); assertTrue(has("Amazon asks you to sign in again half way")); assertTrue(has("The box says the page is not what it expects"))
        shot("kindle-2-troubles")

        // every other way, one press away, and back
        press("A Kindle e-reader by USB")
        assertTrue(hasPart("Connect the Kindle to this computer")); assertTrue(has("Choose the file")); assertEquals(0, switches())
        shot("kindle-3-ereader")
        back(); assertTrue(has("Everything at once, from the Kindle website"))
        press("One book at a time, from the Kindle app")
        assertTrue("said to be the slow way", hasPart("one export for each book you highlighted"))
        assertTrue(hasPart("Export notebook")); assertTrue(has("Kindle for PC or Mac")); assertTrue(has("Kindle in a web browser, one book")); assertEquals(0, switches())
        press("Kindle for PC or Mac"); assertTrue(hasPart("Choose Export notes"))
        shot("kindle-4-app")
        back()
        press("A file you already have")
        assertTrue(has("Choose files")); assertTrue(has("Paste")); assertTrue(has("Open the folder")); assertTrue(hasPart(desk.doorDir.path))
        shot("kindle-5-file")
        back(); assertTrue(has("Everything at once, from the Kindle website"))
        back(); assertFalse("back from the page leaves it", has("Everything at once, from the Kindle website"))
    }

    @Test fun downloadsAndTheEReaderOnlyWhileThePageIsOpen() = Page().use {
        // the helper's file is in Downloads, an e-reader is plugged in: with the page closed, neither is looked at
        File(downloads, "kindle-notebook-2026-12-23.html").writeText(KindleSceneTest.ALL_BOOKS)
        File(drives, "Kindle/documents").mkdirs(); File(drives, "Kindle/documents/My Clippings.txt").writeText(CLIPPINGS)
        runBlocking { kindle.look() }
        assertFalse(kindle.watching); assertTrue("closed: nothing is looked at but the door folder", kindle.statuses.isEmpty())

        // opened: the e-reader is read by itself; Downloads is not, until the person says so
        open()
        assertTrue(kindle.watching)
        until("the e-reader's clippings came") { kindle.statuses.any { it.incoming.book.title == "Emma" } }
        until("what came is shown by itself") { has("What came from Kindle") }
        pump(400)   // three looks more
        assertEquals("Downloads is not looked at without the person's leave", listOf("Emma"), kindle.statuses.map { it.incoming.book.title })
        back(); assertTrue(has("Look in Downloads for it")); assertTrue(hasPart("It does not look in Downloads unless you say so"))
        press("Look in Downloads for it")
        until("the helper's file is taken from Downloads") { kindle.statuses.size == 3 }
        until("shown by itself") { has("What came from Kindle") }
        assertTrue("read where it is, never moved", File(downloads, "kindle-notebook-2026-12-23.html").isFile)
        back(); assertTrue(has("Stop looking in Downloads")); assertTrue(hasPart("and Kindle's notes saved in Downloads"))

        // closed again: a new file in Downloads waits, the leave notwithstanding
        back(); assertFalse(kindle.watching)
        File(downloads, "Pride and Prejudice - Notebook.html").writeText(KindleSceneTest.NOTEBOOK)
        runBlocking { kindle.look() }
        assertEquals("closed: Downloads is left alone", 3, kindle.statuses.size)
        assertTrue("the leave is the person's own word, kept", Store(host, "test").kindleDownloads); assertFalse(store.kindleWatch)

        // the one standing setting: looked at all the time eubooks is open
        File(downloads, "Northanger Abbey - Notebook.html").writeText(KindleSceneTest.NOTEBOOK.replace("Pride and Prejudice", "Northanger Abbey"))
        store.chooseKindleWatch(true)
        runBlocking { kindle.look() }
        assertTrue("with the standing setting, also while the page is closed", kindle.statuses.any { it.incoming.book.title == "Northanger Abbey" })
        // a file that is not Kindle's, a book among them, is never taken from Downloads
        PrideBook.write(File(downloads, "pride.epub")); File(downloads, "letter.txt").writeText("Dear all, nothing of Kindle's here.")
        runBlocking { kindle.look() }
        assertEquals("no book is taken from Downloads", 0, lib.listFiles { f -> f.name.endsWith(".epub") }!!.size)
        assertTrue(kindle.unread.isEmpty()); assertTrue(File(downloads, "pride.epub").isFile)
    }

    @Test fun whoHadTheOldSwitchesKeepsWhatTheyHad() = Page().use {
        // "Also look in Downloads" was on (it was all the time): it stays so, as the one standing setting
        File(desk.dataDir, "settings.properties").appendText("kindleDownloads=true\n")
        val kept = Store(host, "test")
        assertTrue("the old switch was a standing one", kept.kindleDownloads && kept.kindleWatch)
        kept.chooseKindleWatch(false); assertFalse(Store(host, "test").kindleWatch)
        // nobody who never chose anything is watched
        assertFalse(Page().use { store.kindleWatch || store.kindleDownloads })
    }

    @Test fun whatCameIsShownInFiguresAndReadsTheSameAgain() {
        val first = Page()
        try {
            with(first) {
                PrideBook.write(File(lib, "pride.epub"))
                open()
                assertFalse("nothing has come: nothing to open", has("What has come over"))
                // the helper's file, given on the window; and a file that is nothing of Kindle's
                runBlocking { kindle.receive(listOf("kindle-notebook-2026-12-23.html" to { TOLD.byteInputStream() }, "shopping.csv" to { "milk,bread\n1,2\n".byteInputStream() })) }
                until("what came is shown by itself") { has("What came from Kindle") }
                until("counted") { hasPart("books came over") }
                shot("kindle-6-result")
                val f = words().map { it.first }
                assertTrue(f.toString(), f.contains("books came over (Kindle's page listed 5; 1 of them without a note)"))
                assertTrue(f.toString(), f.contains("highlights, and 1 note"))
                assertTrue(f.toString(), f.any { it.startsWith("placed in the text of 1 book of yours") })
                assertTrue(f.toString(), f.contains("books wait for your own copy"))
                assertTrue(f.toString(), f.contains("highlights are in those, kept until a copy is there"))
                assertTrue(f.toString(), f.contains("book could not be read (below)")); assertTrue(f.contains("The Book The Page Refuses: the page answered 500."))
                // "could not be read", never words that could mean a book not yet read
                assertTrue(f.contains("Could not be read")); assertFalse(f.contains("Not read")); assertTrue(f.none { it.contains("unread", true) })
                assertTrue(f.toString(), f.contains("book has highlights hidden by the publisher's limit (below)")); assertTrue(f.contains("The Much Highlighted Book: Kindle says 40 highlights, 2 came."))
                assertTrue("a file that held nothing is named with why", f.any { it.startsWith("shopping.csv isn't something from Kindle") })
                // NOTHING IS SAID TWICE: what just came is one sentence, and no line of the lists stands a second time above them
                assertTrue(f.toString(), f.contains("Just now: 3 books with 5 highlights came from Kindle. 1 file could not be read (below)."))
                assertEquals(1, f.count { it.startsWith("shopping.csv isn't something from Kindle") })
                assertTrue(f.toString(), f.none { it.contains("They go into your copy the moment you add it") || it.contains("in your copy: 2 placed") })
                assertEquals("every sentence stands once", emptyList<String>(), f.filter { it.length > 30 }.groupingBy { it }.eachCount().filter { it.value > 1 }.keys.toList())
                // WHAT TO DO NEXT, in words and with its buttons: a folder of copies, books added, pairing by hand
                assertTrue(f.contains("What to do next"))
                assertTrue(f.toString(), f.any { it.startsWith("2 books wait for your own copy. Kindle's books are locked to Amazon's apps") })
                assertTrue(f.any { it.startsWith("The helper could not read 1 book. Run it again on Kindle's page") })
                assertTrue(f.contains("Find my copies in a folder")); assertTrue(f.contains("Add books"))
                assertTrue("pairing by hand is named", f.any { it.contains("press the book in the list below, then Choose from my books") })
                // THE BOOKS: one list of lines, grouped by what is still to do; a short list stands open, no card each
                assertTrue(f.contains("The books, 3")); assertTrue(f.contains("Waiting for your own copy")); assertTrue(f.contains("In your books"))
                assertTrue("what waits stands above what is done", top("Waiting for your own copy") < top("In your books"))
                assertTrue(f.contains("Persuasion")); assertFalse("a line, until it is pressed", f.contains("Add my copy"))
                assertFalse("three books need no search", f.contains("Search these books"))
                press("Persuasion")
                assertTrue(has("Add my copy")); assertTrue(has("Choose from my books")); assertTrue(has("I have no copy"))
                assertTrue("where it came from, as a person would say it", has("From Kindle's website, all books at once."))
                assertTrue(words().none { it.first.contains("notebook page, every book") })
                press("Persuasion"); assertFalse(has("Add my copy"))
                val t = kindle.totals()
                assertEquals(3, t.books); assertEquals(5, t.highlights); assertEquals(1, t.notes); assertEquals(2, t.placed + t.check); assertEquals(2, t.waiting); assertEquals(3, t.waitingHighlights)
                back(); assertTrue(has("What has come over")); assertTrue(hasPart("3 books came over"))
                shut()
            }
            // opened again later, by a new eubooks on the same folders: the same figures, from what is kept
            with(Page(root = first.root)) {
                open(); until("what is kept is read") { has("What has come over") }; press("What has come over")
                until("counted again") { hasPart("books came over") }
                val f = words().map { it.first }
                assertTrue(f.contains("books came over (Kindle's page listed 5; 1 of them without a note)"))
                assertTrue(f.contains("The Much Highlighted Book: Kindle says 40 highlights, 2 came."))
                assertTrue(f.any { it.startsWith("shopping.csv isn't something from Kindle") })
                assertTrue("what just came is said on the visit it came, not for ever", f.none { it.startsWith("Just now") })
                assertEquals(KindleTransfer.State.IN_BOOK, kindle.statuses.first { it.incoming.book.title.startsWith("Pride") }.state)
                shut()
            }
        } finally { first.close() }
    }

    @Test fun thePhoneSaysWhatAPhoneCanDo() = Page(phone = true, w = 420, h = 1500).use {
        open()
        shot("kindle-7-phone")
        assertEquals(0, switches())
        val order = KindleRoute.shown(true).map { top(it.title(true)) }
        assertEquals(order.sorted(), order)
        assertEquals("all at once is said to need a computer; what works here is next", listOf(KindleRoute.SITE, KindleRoute.APP), KindleRoute.shown(true).take(2))
        assertTrue(has("Everything at once, with a computer")); assertTrue(has("One book at a time, from the Kindle app on this phone"))
        assertTrue("said as a person would", has("The fast way, done on a computer: it needs a computer's web browser. Your highlights then come to this phone."))
        assertTrue(words().none { it.first.contains("surely") })
        for (not in listOf("Open the helper page", "Look in Downloads for it", "Open Kindle's notebook page", "Everything at once, from the Kindle website")) assertFalse(not, has(not))
        press("Everything at once, with a computer")
        assertTrue(hasPart("All books at once is done in a web browser on a computer")); assertTrue(hasPart("come to this phone by themselves")); assertTrue(has("Choose the saved file"))
        assertFalse("the helper is not pushed on a phone", has("Copy the helper"))
        press("Try it in this phone's browser")
        assertTrue(hasPart("This has not been tried on a phone")); assertTrue(has("Copy the helper"))
        shot("kindle-8-phone-computer")
        back()
        press("One book at a time, from the Kindle app on this phone")
        assertTrue(hasPart("Choose eubooks in the list")); assertTrue(hasPart("about a tenth"))
        back()
        press("A Kindle e-reader by USB"); assertTrue(hasPart("Connect the Kindle to this phone")); back()
        press("A file you already have"); assertTrue(hasPart("Share it to eubooks, open it with eubooks, or choose it here")); assertFalse(has("Open the folder"))
    }

    /** In a narrow window every Amazon is in sight and whole: the row wraps, it is never cut off. */
    @Test fun everyAmazonIsInSightInANarrowWindow() = Page(w = 412, h = 1500).use {
        open()
        shot("kindle-9-narrow")
        for (s in KindleSites.all) {
            val r = words().firstOrNull { it.first == s.shop }?.second ?: throw AssertionError("${s.shop} is not on the page")
            assertTrue("${s.shop} is whole in a window of $w: $r", r.left >= 0f && r.right <= w.toFloat() && r.width > 20f)
        }
        press("amazon.in"); assertTrue(has("https://read.amazon.in/notebook"))
    }

    /** A first time with five books, from each kind of export at once: the app's notebook, an e-reader's My Clippings, the helper's file. */
    @Test fun fiveBooksFromEveryKindOfExport() = Page(h = 1800).use {
        PrideBook.write(File(lib, "pride.epub"))
        open()
        runBlocking { kindle.receive(listOf(
            "Pride and Prejudice - Notebook.html" to { KindleSceneTest.NOTEBOOK.byteInputStream() },
            "My Clippings.txt" to { CLIPPINGS.byteInputStream() },
            "kindle-notebook-2026-12-24.html" to { TOLD.byteInputStream() })) }
        until("what came is shown by itself") { has("What came from Kindle") }
        until("counted") { hasPart("books came over") }
        shot("kindle-10-five-books")
        val f = words().map { it.first }
        // what came this time stands over the figures to date, and the figures say that they are to date
        assertTrue(f.toString(), has("Everything from Kindle so far"))
        assertTrue(words().first { it.first.startsWith("Just now: ") }.second.top < top("Everything from Kindle so far"))
        assertEquals(f.toString(), 4, kindle.statuses.size)
        assertTrue(f.toString(), f.any { it.startsWith("Just now: ") && it.contains("came from Kindle.") })
        assertEquals("every sentence stands once", emptyList<String>(), f.filter { it.length > 30 }.groupingBy { it }.eachCount().filter { it.value > 1 }.keys.toList())
        for (title in listOf("Pride and Prejudice", "Persuasion", "Emma", "The Much Highlighted Book")) assertEquals(title, 1, f.count { it == title })
        // one book, come two ways, says both, in plain words
        press("Pride and Prejudice")
        assertTrue(words().map { it.first }.toString(), has("From a Kindle app's export and Kindle's website, all books at once.") || has("From Kindle's website, all books at once and a Kindle app's export."))
        assertTrue(has("Open")); assertTrue(hasPart("In “Pride & Prejudice”"))
        press("Emma"); assertTrue(has("From a Kindle e-reader's My Clippings file."))
        // the e-reader's highlight keeps Kindle's own date, page and location in what is kept
        val emma = kindle.statuses.first { it.incoming.book.title == "Emma" }.incoming.book.clips.single()
        assertEquals("Added on Monday, 2 November 2026 10:11:12", emma.added); assertEquals("3", emma.page); assertEquals(31, emma.locStart)
        shot("kindle-11-five-books-open")
    }

    /**
     * WHAT IS NOT KINDLE'S, AND WHAT IS NO BOOK (second walk, 14). Given on "Bring your Kindle", a saved web page and
     * a text that only bears the name My Clippings became the books "page" and "My Clippings": they are refused, with
     * why, and nothing is made of them. Given in Add books, a picture was said to be "not something from Kindle": it
     * is said to be a picture and no book, and stays off the Kindle page's list. The same web page given as a book is
     * a book.
     */
    @Test fun whatIsNotKindlesIsRefusedAndWhatIsNoBookIsSaidSo() = Page().use {
        open()
        val web = "<html><head><title>Harbour news</title></head><body><p>" + "The ferry was late again. ".repeat(60) + "</p></body></html>"
        val list = "Things to buy\n" + "bread, salt, a lamp\n".repeat(40)
        val hollow = "==========\n==========\n"
        // the page is open: what is given is given as Kindle's (its buttons, a drop on the window)
        val asKindle = runBlocking { kindle.receive(listOf("page.html" to { web.byteInputStream() }, "My Clippings.txt" to { list.byteInputStream() }, "Old Clippings.txt" to { hollow.byteInputStream() })) }
        assertEquals("nothing is made a book of: $asKindle", 0, store.shelf().size)
        assertEquals(asKindle.toString(), 3, asKindle.size)
        for (l in asKindle) assertTrue(l, l.contains("Nothing was added."))
        assertTrue(asKindle.toString(), asKindle.first { it.startsWith("page.html") }.contains("If it is a book of your own, add it from the shelf with Add books."))
        assertTrue(asKindle.toString(), asKindle.first { it.startsWith("Old Clippings.txt") }.contains("has no highlights or notes in it"))
        assertEquals("nothing came", 0, kindle.statuses.size); assertEquals(3, kindle.unread.size)
        until("why is on the page") { has("Could not be read") && hasPart("page.html isn't something from Kindle") }
        // given as books: what is no book is said in words about books, and is no news on the Kindle page
        val jpg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0, 16, 74, 70, 73, 70, 0, 1, 2, 3, 4, 5)
        val asBooks = runBlocking { kindle.receive(listOf("holiday.jpg" to { jpg.inputStream() }, "song.mp3" to { "ID3 la la la".byteInputStream() },
            "sums.xlsx" to { "1;2;3".byteInputStream() }, "thing.xyz" to { "who knows".byteInputStream() }), forKindle = false) }
        assertEquals(asBooks.toString(), 4, asBooks.size)
        for (l in asBooks) { assertFalse(l, l.contains("Kindle that eubooks knows")); assertTrue(l, l.contains("Nothing was added. eubooks opens ")) }
        assertTrue(asBooks.toString(), asBooks[0].startsWith("holiday.jpg is a picture, not a book."))
        assertTrue(asBooks.toString(), asBooks[1].startsWith("song.mp3 is a sound file, not a book."))
        assertTrue(asBooks.toString(), asBooks[2].startsWith("sums.xlsx is a table of figures, not a book."))
        assertTrue(asBooks.toString(), asBooks[3].startsWith("thing.xyz isn't a kind of book eubooks knows."))
        assertEquals("the Kindle page's list keeps only what was given as Kindle's", 3, kindle.unread.size); assertEquals(0, store.shelf().size)
        // and the web page, given as a book, is a book like any other
        runBlocking { kindle.receive(listOf("page.html" to { web.byteInputStream() }), forKindle = false) }
        assertEquals(1, store.shelf().size)
    }

    /**
     * THE SHELF AFTER KINDLE CAME (second walk, 16 and 19). "Bring your Kindle" stays in the bar once the page has
     * been seen (it left for the gear and looked removed); the line on what came says how many more there are in
     * words, not "(+2)", and can be closed.
     */
    @Test fun theShelfKeepsBringYourKindleAndItsLineHasWordsAndAClose() = Page(w = 1000, h = 900).use {
        PrideBook.write(File(lib, "pride.epub"))
        open(onKindle = false)
        until("the shelf") { has("Bring your Kindle") }
        store.chooseKindleWays(setOf("seen")); pump(20)
        assertTrue("still in the bar once the Kindle page has been seen: ${words().map { it.first }}", has("Bring your Kindle"))
        runBlocking { kindle.receive(listOf("My Clippings.txt" to { CLIPPINGS.byteInputStream() }, "kindle-notebook-2026-12-24.html" to { TOLD.byteInputStream() }), forKindle = true) }
        until("the line on what came") { hasPart("Press to see what has come from Kindle.") }
        shot("kindle-14-shelf-line")
        val f = words().map { it.first }
        assertTrue("several sentences came: ${kindle.said}", kindle.said.size > 1)
        assertTrue(f.toString(), f.contains("And ${kindle.said.size - 1} more like it. Press to see what has come from Kindle."))
        assertTrue("no bare figure in brackets: $f", f.none { it.contains("(+") })
        assertTrue("still in the bar after the first import: $f", has("Bring your Kindle") || f.any { it.startsWith("Kindle · ") })
        press("Close this line")
        until("the line is gone") { !hasPart("Press to see what has come from Kindle.") }
        assertTrue(kindle.said.isEmpty())
    }

    /** THE MISSING DATE IS SAID ONCE over the list of all highlights, not on every row (second walk, 19). */
    @Test fun thatKindleGaveNoDateIsSaidOnce() = Page(w = 1000, h = 900).use {
        PrideBook.write(File(lib, "pride.epub"))
        val id = store.shelf().single().id
        for (n in 1..3) store.write(com.eumeter.eubooks.core.Annotation(uid = "k$n", book = id, kind = com.eumeter.eubooks.core.Kind.HIGHLIGHT, anchor = null,
            placement = com.eumeter.eubooks.core.Placement.UNPLACED, quote = "a made-up line number $n from the notebook", colour = "yellow", source = "kindle-notebook"))
        open(onKindle = false)
        until("the shelf") { has("All highlights") }
        press("All highlights"); until("the page of all highlights") { hasPart("a made-up line number 3") }
        shot("kindle-15-no-date-once")
        val f = words().map { it.first }
        assertEquals("three rows from Kindle without a date: $f", 3, f.count { it.contains("a made-up line number") })
        assertEquals("said once: $f", 1, f.count { it.contains("no date from Kindle") })
    }

    /**
     * A KINDLE LIFE OF FOUR HUNDRED BOOKS is one list, not four hundred cards: figures at the top, what to do next,
     * the books folded by what is still to do, a search, and a line a book once a group is opened.
     */
    @Test fun fourHundredBooksAreOneListToSearch() = Page(h = 1900).use {
        PrideBook.write(File(lib, "pride.epub"))
        open()
        runBlocking { kindle.receive(listOf("kindle-notebook-2026-12-24.html" to { library(400).byteInputStream() })) }
        until("what came is shown by itself") { has("What came from Kindle") }
        until("counted") { hasPart("books came over") }
        shot("kindle-12-400")
        var f = words().map { it.first }
        val t = kindle.totals()
        assertEquals(f.toString(), 396, t.books); assertEquals(395, t.waiting)
        assertTrue(f.toString(), f.contains("Just now: 396 books with ${t.highlights} highlights came from Kindle."))
        assertTrue(f.contains("books came over (Kindle's page listed 400)")); assertTrue(f.contains("What to do next"))
        assertTrue(f.any { it.startsWith("395 books wait for your own copy.") }); assertTrue(f.any { it.startsWith("The helper could not read 4 books.") })
        // the long lists are short until asked for
        assertTrue(f.contains("Show all 40")); assertEquals("five of the forty limited books", 5, f.count { it.contains(": Kindle says ") })
        assertEquals("the four the helper could not read", 4, f.count { it.endsWith(": the page answered 500.") })
        // folded: the group and its count, not its books
        assertTrue(f.contains("The books, 396")); assertTrue(f.contains("Search these books")); assertTrue(f.contains("Waiting for your own copy")); assertTrue(f.contains("In your books"))
        assertFalse("no book's line until its group is opened", f.any { it.startsWith("The Salt ") && it.contains("Volume") && !it.contains(":") })
        assertTrue("a page, not a wall: ${f.size} texts", f.size < 90)
        press("Waiting for your own copy")
        f = words().map { it.first }
        assertTrue("opened: a line a book", f.count { it.endsWith(" highlights") || it.endsWith(" highlight") } >= 5)
        assertFalse("lines, not cards: nothing to press until a book is pressed", f.contains("Add my copy"))
        assertTrue("only what is in sight is drawn: ${f.size} texts", f.size < 400)
        shot("kindle-13-400-open")
        // searched: every group opens on what was found
        press("Search these books"); type("copper ledger")
        until("found") { has("The books, 4 of 396") }
        f = words().map { it.first }
        assertEquals(f.toString(), 4, f.count { it.startsWith("The Copper Ledger, Volume ") })
        assertFalse(f.contains("The Salt Road, Volume 1"))
        press("The Copper Ledger, Volume 1"); assertTrue(has("Add my copy")); assertTrue(has("Choose from my books"))
        shot("kindle-14-400-search")
    }

    companion object {
        private val FIRST = listOf("Salt", "Glass", "Harbour", "Lantern", "Meadow", "Archive", "River", "Winter", "Paper", "Copper")
        private val SECOND = listOf("Road", "Garden", "Letters", "Engine", "Clockmaker", "Atlas", "Orchard", "Tide", "Ledger", "Signal")
        private val WRITERS = listOf("Mara Venn", "Tom Moreau", "Yuki Farrow", "Ines Okafor", "Kofi Lindqvist", "Greta Ortega", "Ravi Sorensen")

        /**
         * The helper's file for a made-up Kindle life of [n] books: Pride and Prejudice first (the one book with a copy
         * here), every tenth book limited by its publisher, every hundredth refused by the page.
         */
        fun library(n: Int): String = buildString {
            append("""<!DOCTYPE html><html><head><meta charset="utf-8"><meta name="generator" content="eubooks-kindle-notebook 2"></head><body>""").append('\n')
            append("""<p class="eubooks-about" data-listed="$n" data-books="$n">$n of $n books</p>""").append('\n')
            for (i in 0 until n) {
                val title = if (i == 0) "Pride and Prejudice" else "The ${FIRST[i % 10]} ${SECOND[(i / 10) % 10]}, Volume ${i / 100 + 1}"
                val author = if (i == 0) "Jane Austen" else WRITERS[i % WRITERS.size]
                val asin = "B%09d".format(i)
                if (i % 100 == 99) { append("""<section class="eubooks-book" data-asin="$asin" data-failed="the page answered 500"><h2 class="eubooks-title">$title</h2><p class="eubooks-author">$author</p></section>""").append('\n'); continue }
                val count = 1 + (i * 7) % 23
                val limited = i % 10 == 5
                append("""<section class="eubooks-book" data-asin="$asin" data-said-highlights="${if (limited) count + 30 else count}"${if (limited) """ data-limit="1"""" else ""}><h2 class="eubooks-title">$title</h2><p class="eubooks-author">$author</p>""").append('\n')
                if (i == 0) append("""<div class="eubooks-entry" data-kind="highlight" data-colour="yellow" data-location="7" data-page=""><p class="eubooks-words">It is a truth universally acknowledged, that a single man in possession of a good fortune, must be in want of a wife.</p></div>""")
                else for (k in 1..count) append("""<div class="eubooks-entry" data-kind="highlight" data-colour="yellow" data-location="${k * 40}" data-page=""><p class="eubooks-words">Made-up words of highlight $k in book $i, about the ${FIRST[i % 10].lowercase()} and the ${SECOND[(i / 10) % 10].lowercase()} and what was said of them that year.</p></div>""")
                append("</section>").append('\n')
            }
            append("</body></html>")
        }

        /** An e-reader's My Clippings, made up (Emma is in the public domain). */
        const val CLIPPINGS = "Emma (Jane Austen)\r\n- Your Highlight on page 3 | Location 31-32 | Added on Monday, 2 November 2026 10:11:12\r\n\r\n" +
            "Emma Woodhouse, handsome, clever, and rich, with a comfortable home and happy disposition, seemed to unite some of the best blessings of existence.\r\n==========\r\n"

        /** The helper's file as format 2 writes it: five books listed; one refused, one without a note, one limited by its publisher. */
        val TOLD = """<!DOCTYPE html><html><head><meta charset="utf-8"><meta name="generator" content="eubooks-kindle-notebook 2"></head><body>
<p class="eubooks-about" data-listed="5" data-books="5">5 of 5 books</p>
<section class="eubooks-book" data-asin="B000PRIDE1" data-said-highlights="2"><h2 class="eubooks-title">Pride and Prejudice</h2><p class="eubooks-author">Jane Austen</p>
<div class="eubooks-entry" data-kind="highlight" data-colour="yellow" data-location="7" data-page=""><p class="eubooks-words">It is a truth universally acknowledged, that a single man in possession of a good fortune, must be in want of a wife.</p><p class="eubooks-note">the opening</p></div>
<div class="eubooks-entry" data-kind="highlight" data-colour="blue" data-location="21" data-page=""><p class="eubooks-words">“My dear Mr. Bennet,” said his lady to him one day, “have you heard that Netherfield Park is let at last?”</p></div></section>
<section class="eubooks-book" data-asin="B000PERSU2" data-said-highlights="1"><h2 class="eubooks-title">Persuasion</h2><p class="eubooks-author">Jane Austen</p>
<div class="eubooks-entry" data-kind="highlight" data-colour="pink" data-location="12" data-page=""><p class="eubooks-words">Sir Walter Elliot, of Kellynch Hall, in Somersetshire, was a man who, for his own amusement, never took up any book but the Baronetage.</p></div></section>
<section class="eubooks-book" data-asin="B000EMPTY3" data-said-highlights="0"><h2 class="eubooks-title">Never Highlighted</h2><p class="eubooks-author">No One</p></section>
<section class="eubooks-book" data-asin="B000BROKEN" data-failed="the page answered 500"><h2 class="eubooks-title">The Book The Page Refuses</h2><p class="eubooks-author">Some Body</p></section>
<section class="eubooks-book" data-asin="B000LIMIT6" data-said-highlights="40" data-limit="1"><h2 class="eubooks-title">The Much Highlighted Book</h2><p class="eubooks-author">Ann Writer</p>
<div class="eubooks-entry" data-kind="highlight" data-colour="yellow" data-location="11" data-page=""><p class="eubooks-words">The first of forty highlights, and one of the two the publisher lets out of this book.</p></div>
<div class="eubooks-entry" data-kind="highlight" data-colour="yellow" data-location="23" data-page=""><p class="eubooks-words">The second of forty highlights, the last one the publisher lets out of this book.</p></div></section>
</body></html>"""
    }
}
