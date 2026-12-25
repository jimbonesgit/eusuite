package com.eumeter.eubooks.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import com.eumeter.eubooks.LocalHost
import com.eumeter.eubooks.PdfCrop
import com.eumeter.eubooks.PdfLayout
import com.eumeter.eubooks.PdfPaper
import com.eumeter.eubooks.PdfPrefs
import com.eumeter.eubooks.ReaderScreen
import com.eumeter.eubooks.Shelved
import com.eumeter.eubooks.Store
import com.eumeter.eubooks.TurnStyle
import com.eumeter.eubooks.core.BookKind
import com.eumeter.eubooks.core.PdfPlace
import com.eumeter.look.EuFamily
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * A PDF in the real reader, drawn off screen (no window): it opens as its pages; one push of the wheel is one page;
 * it is looked at closely and comes back; words are chosen by a drag and only then highlighted, and the highlight is
 * removed again; every way of laying the pages out, each paper, the margins cut, the page turned; a scan; and the
 * flowing text only when asked for, marked, with the way back. EUBOOKS_SHOTS=<folder> keeps the pictures.
 */
class PdfSceneTest {
    private val shots = System.getenv("EUBOOKS_SHOTS")?.let { File(it).apply { mkdirs() } }
    private val w = 1100; private val h = 800

    private class Stage(val scene: ImageComposeScene, private val shots: File?) {
        var t = 0L
        fun pump(n: Int = 40) { repeat(n) { scene.render(t * 1_000_000); Thread.sleep(25); t += 16 } }
        fun picture(name: String? = null): Bitmap {
            val img: Image = scene.render(t * 1_000_000)
            if (name != null) shots?.let { File(it, "$name.png").writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes) }
            return Bitmap.makeFromImage(img)
        }
        fun click(x: Float, y: Float, wait: Int = 30) {
            scene.sendPointerEvent(PointerEventType.Press, Offset(x, y), type = PointerType.Mouse, timeMillis = t, button = PointerButton.Primary)
            scene.sendPointerEvent(PointerEventType.Release, Offset(x, y), type = PointerType.Mouse, timeMillis = t + 20, button = PointerButton.Primary)
            t += 30; pump(wait)
        }
        fun drag(a: Offset, b: Offset) {
            scene.sendPointerEvent(PointerEventType.Press, a, type = PointerType.Mouse, timeMillis = t, button = PointerButton.Primary)
            for (k in 1..12) { t += 16; scene.sendPointerEvent(PointerEventType.Move, a + (b - a) * (k / 12f), type = PointerType.Mouse, timeMillis = t); scene.render(t * 1_000_000) }
            scene.sendPointerEvent(PointerEventType.Release, b, type = PointerType.Mouse, timeMillis = t + 10, button = PointerButton.Primary)
            pump(20)
        }
        /** One push of the wheel: a burst of events, as a wheel or a touchpad sends. */
        fun push(at: Offset, way: Float, ctrl: Boolean = false, events: Int = 4) {
            repeat(events) { t += 12; scene.sendPointerEvent(PointerEventType.Scroll, at, scrollDelta = Offset(0f, way), timeMillis = t, type = PointerType.Mouse, keyboardModifiers = PointerKeyboardModifiers(isCtrlPressed = ctrl)) }
            pump(50)
        }
    }

    private fun lum(b: Bitmap, x: Int, y: Int): Int { val c = b.getColor(x, y); return (((c shr 16) and 0xFF) * 299 + ((c shr 8) and 0xFF) * 587 + (c and 0xFF) * 114) / 1000 }

    private fun stage(host: DeskHost, page: @androidx.compose.runtime.Composable () -> Unit) =
        Stage(ImageComposeScene(w, h, Density(1f)) { CompositionLocalProvider(LocalHost provides host) { EuFamily(true) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { page() } } } }, shots)

    /** A long book, as somebody opening it for the first time finds their way: the bar, the contents, how it looks, search, a page to go to. */
    @Test fun aLongBookAndTheWaysThroughIt() {
        val root = Files.createTempDirectory("eubooks-pdfwalk").toFile()
        try {
            val from = File(root, "from").apply { mkdirs() }
            System.setProperty("eubooks.library", File(root, "library").path); System.setProperty("eubooks.data", File(root, "data").path); System.setProperty("eubooks.cache", File(root, "cache").path)
            val host = DeskHost(DeskBack()); val store = Store(host, "test"); store.chooseCarrying(false); store.chooseHinted(); store.chooseTurn(TurnStyle.NONE)
            PdfFixtures.long(File(from, "The Long Watch.pdf"), 600)
            for (f in from.listFiles()!!) assertTrue(store.add(f.name) { f.inputStream() }.startsWith("Added "))
            val book = store.shelf().single()
            fun at(name: String, x: Float, y: Float, more: Stage.() -> Unit = {}) = stage(host) { ReaderScreen(book, store) {} }.run {
                pump(40); picture("walk-0-just-opened"); click(x, y); pump(30); picture(name); more(); scene.close()
            }
            at("walk-1-contents", 265f, 777f)
            at("walk-2-highlights", 564f, 777f)
            at("walk-3-how-it-looks", 848f, 777f)
            at("walk-4-search", 995f, 24f)
            at("walk-5-more", 1076f, 24f)
            at("walk-6-the-page-line", 60f, 704f)
        } finally { root.deleteRecursively() }
    }

    @Test fun aPdfIsReadAsItsPages() {
        val root = Files.createTempDirectory("eubooks-pdfscene").toFile()
        try {
            val lib = File(root, "library"); val data = File(root, "data"); val from = File(root, "from").apply { mkdirs() }
            System.setProperty("eubooks.library", lib.path); System.setProperty("eubooks.data", data.path); System.setProperty("eubooks.cache", File(root, "cache").path)
            val host = DeskHost(DeskBack()); val store = Store(host, "test"); store.chooseCarrying(false); store.chooseHinted(); store.chooseTurn(TurnStyle.NONE)
            val prefs = PdfPrefs.of(host.dataDir)
            PdfFixtures.typeset(File(from, "On the Keeping of Lights.pdf")); PdfFixtures.scan(File(from, "An old scan.pdf")); PdfFixtures.book(File(from, "a_small_novel_final2.pdf"))
            PdfFixtures.slides(File(from, "Slides.pdf")); PdfFixtures.mixed(File(from, "Odd sizes.pdf"))
            for (f in from.listFiles()!!.sortedBy { it.name }) assertTrue(store.add(f.name) { f.inputStream() }.startsWith("Added "))

            // just added, nothing made ready yet: the PDF opens at once, as its pages
            val fresh = store.shelf().first { it.file.name.startsWith("On the Keeping") }
            stage(host) { ReaderScreen(fresh, store) {} }.run {
                pump(70)
                val p = picture("pdf-01-opened-at-once")
                assertTrue("the page, white, in the middle", lum(p, w / 2, 300) > 200 || lum(p, w / 2 + 7, 303) > 200)
                assertTrue("on the dark ground", lum(p, 30, 400) < 40)
                scene.close()
            }

            val until = System.currentTimeMillis() + 90_000
            while (store.shelf().any { it.read == null && it.trouble == null } && System.currentTimeMillis() < until) Thread.sleep(50)
            val shelf = store.shelf()
            val lights = shelf.single { it.title == "On the Keeping of Lights" }
            assertEquals(BookKind.PDF, lights.kind); assertEquals(listOf("Ada Example"), lights.authors); assertNotNull("its first page is its cover", lights.cover)
            val novel = shelf.single { it.file.name.startsWith("a_small_novel") }
            assertFalse("a PDF that says no title is named from its file, tidied: ${novel.title}", novel.title.contains('_') || novel.title.contains(".pdf"))

            stage(host) { ReaderScreen(lights, store) {} }.run {
                pump(70)
                assertEquals("the place is kept by the page", PdfPlace.chapter(0), store.myPlace(lights.id)!!.chapter)
                val mid = Offset(w / 2f, h / 2f)
                // one push of the wheel, however many events it sends, is one page; and back
                push(mid, 1f, events = 7); assertEquals(1, PdfPlace.page(store.myPlace(lights.id)!!.chapter))
                t += 400; push(mid, 1f); t += 400; push(mid, 1f); t += 400; push(mid, 1f)
                assertEquals(4, PdfPlace.page(store.myPlace(lights.id)!!.chapter))
                t += 400; push(mid, -1f); assertEquals(3, PdfPlace.page(store.myPlace(lights.id)!!.chapter))
                pump(120)   // the bar has gone
                val flat = picture("pdf-02-a-page-fitted")
                // closer, about the pointer: Ctrl and the wheel
                t += 400; push(Offset(430f, 300f), -1f, ctrl = true); push(Offset(430f, 300f), -1f, ctrl = true)
                pump(40)
                val close = picture("pdf-03-looked-at-closely")
                assertEquals("the page is still the same one", 3, PdfPlace.page(store.myPlace(lights.id)!!.chapter))
                assertTrue("the page fills the window's width now", lum(close, 12, 400) > 150 && lum(flat, 12, 400) < 40)
                // the wheel moves the page that is looked at closely; it does not turn it
                t += 400; push(mid, 1f, events = 2); assertEquals(3, PdfPlace.page(store.myPlace(lights.id)!!.chapter))
                // further again with Ctrl and the wheel, as far as the whole page and no further
                repeat(4) { t += 400; push(Offset(430f, 300f), 1f, ctrl = true) }; pump(30)
                assertTrue("fitted again", lum(picture(), 12, 400) < 40)
                // a double click on a word chooses the word, as in any book: it does not zoom, and writes nothing
                click(400f, 400f, wait = 2); click(400f, 400f); pump(40)
                val word = picture("pdf-04-a-double-click-chooses-a-word")
                assertTrue("still fitted", lum(word, 12, 400) < 40)
                assertTrue("no row written by a double click", File(data, "notes").listFiles().orEmpty().isEmpty())
                click(500f, 700f); pump(10)      // let go of the word (in the page's middle: its sides turn it)

                // a click on words does nothing but show or hide the bar: no highlight is ever made by it
                click(400f, 200f); click(400f, 200f)
                assertTrue("no row written by clicks", File(data, "notes").listFiles().orEmpty().isEmpty())
                // a drag over words chooses them; nothing is written until Highlight is pressed
                drag(Offset(370f, 86f), Offset(470f, 124f))
                picture("pdf-05-words-chosen")
                assertTrue("choosing writes nothing", File(data, "notes").listFiles().orEmpty().isEmpty())
                // Highlight, in the bar by the chosen words, is what makes one: on its page, with its words
                click(348f, 763f); pump(30)
                picture("pdf-06-highlighted")
                val made = store.notes(fresh.id)
                assertEquals("one highlight", 1, made.size)
                val an = made.single().anchor!!
                assertTrue("kept by its page: ${an.chapter}", com.eumeter.eubooks.core.PdfPlace.isPage(an.chapter) && com.eumeter.eubooks.core.PdfPlace.page(an.chapter) == 3)
                assertTrue("with its words: ${an.exact}", an.exact.contains("chapter about the lamps") && an.exact.contains("been hung to dry"))
                // a click on it brings its own bar, and Remove takes it away
                click(400f, 125f); pump(20)
                picture("pdf-07-the-highlight-pressed")
                click(688f, 763f); pump(30)
                picture("pdf-08-the-highlight-removed")
                assertTrue("the highlight is gone: ${store.notes(fresh.id).size}", store.notes(fresh.id).isEmpty())
                scene.close()
            }

            // each way the pages lie, each paper, the margins, the page turned
            fun look(b: Shelved, name: String, check: (Bitmap) -> Unit = {}) = stage(host) { ReaderScreen(b, store) {} }.run { pump(110); check(picture(name)); scene.close() }
            store.savePlace(lights.id, PdfPlace.chapter(4), 0, 30)
            prefs.chooseLayout(PdfLayout.SCROLL); look(lights, "pdf-10-continuous") { p -> assertTrue("the page's width fills the window", lum(p, 40, 400) > 200) }
            prefs.chooseLayout(PdfLayout.SPREAD); look(lights, "pdf-11-two-pages") { p -> assertTrue("two pages side by side", lum(p, w / 4 + 20, 60) > 200 && lum(p, 3 * w / 4 - 20, 60) > 200) }
            store.savePlace(lights.id, PdfPlace.chapter(0), 0, 0); look(lights, "pdf-12-two-pages-first-alone") { p -> assertTrue("the first page alone in the middle", lum(p, w / 2, 60) > 200 && lum(p, 120, 400) < 40) }
            prefs.chooseLayout(PdfLayout.PAGE); store.savePlace(lights.id, PdfPlace.chapter(4), 0, 30)
            prefs.chooseCrop(PdfCrop.PAGE); look(lights, "pdf-13-margins-cut")
            prefs.chooseCrop(PdfCrop.BOOK); look(lights, "pdf-14-margins-cut-whole-book"); prefs.chooseCrop(PdfCrop.OFF)
            prefs.choosePaper(PdfPaper.DARK); look(lights, "pdf-15-paper-dark") { p -> assertTrue("the page itself is dark", lum(p, w / 2 - 250, 20) < 60) }
            prefs.choosePaper(PdfPaper.SEPIA); look(lights, "pdf-16-paper-sepia"); prefs.choosePaper(PdfPaper.ASIS)
            prefs.chooseTurn(lights.id, 1); look(lights, "pdf-17-turned-right") { p -> assertTrue("turned, the page is wide", lum(p, 60, 400) > 200) }; prefs.chooseTurn(lights.id, 0)
            look(shelf.single { it.title == "An old scan" }, "pdf-18-scan")
            look(shelf.single { it.file.name.startsWith("Slides") }, "pdf-19-slides")
            look(novel, "pdf-20-a-small-book-page")
            prefs.chooseCrop(PdfCrop.PAGE); look(novel, "pdf-21-a-small-book-page-margins-cut"); prefs.chooseCrop(PdfCrop.OFF)
            prefs.chooseLayout(PdfLayout.SCROLL); look(shelf.single { it.title == "Odd sizes" }, "pdf-22-odd-sizes-continuous"); prefs.chooseLayout(PdfLayout.PAGE)

            // flowing text only when asked for: marked, and the place is the same place
            store.savePlace(lights.id, PdfPlace.chapter(5), 0, 45)
            prefs.chooseFlow(lights.id, true)
            look(lights, "pdf-30-flowing-text-marked")
            assertFalse("the place is the text's now", PdfPlace.isPage(store.myPlace(lights.id)!!.chapter))
            prefs.chooseFlow(lights.id, false)
            look(lights, "pdf-31-back-on-the-pages")
            assertEquals("and the same page again", 5, PdfPlace.page(store.myPlace(lights.id)!!.chapter))
        } finally { root.deleteRecursively() }
    }
}
