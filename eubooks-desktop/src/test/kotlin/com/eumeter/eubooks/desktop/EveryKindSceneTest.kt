package com.eumeter.eubooks.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import com.eumeter.eubooks.BooksApp
import com.eumeter.eubooks.LocalHost
import com.eumeter.eubooks.ReaderScreen
import com.eumeter.eubooks.Shelved
import com.eumeter.eubooks.Store
import com.eumeter.eubooks.TurnStyle
import com.eumeter.eubooks.core.BookKind
import com.eumeter.look.EuFamily
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files

/** Books of several kinds through the real library and reader, drawn off screen. EUBOOKS_SHOTS=<folder> keeps the pictures. */
class EveryKindSceneTest {
    private val PROSE = listOf(
        "The harbour was quiet in the hour before the boats came in. Along the wall the nets had been hung to dry, and the gulls walked between them as if they had come to buy.",
        "Marta counted the lamps. There had been nine when she was a child, one for every family that fished, and now there were four, and one of those was lit only from habit.",
        "She had meant to leave in the spring. Then the letter arrived, written in a hand she did not know, and it asked her for one thing only: to wait until the tide had turned twice and to bring nothing with her.",
        "The bell rang once. It was not the hour for it.")
    private val shots = System.getenv("EUBOOKS_SHOTS")?.let { File(it).apply { mkdirs() } }

    private fun pdf(f: File) = PDDocument().use { d ->
        val serif = PDType1Font(Standard14Fonts.FontName.TIMES_ROMAN); val big = PDType1Font(Standard14Fonts.FontName.TIMES_BOLD)
        d.documentInformation.title = "The Quiet Harbour"; d.documentInformation.author = "Ada Example"
        fun page(body: (PDPageContentStream) -> Unit) { val p = PDPage(PDRectangle.A5); d.addPage(p); PDPageContentStream(d, p).use(body) }
        fun PDPageContentStream.say(font: PDType1Font, size: Float, x: Float, y: Float, s: String) { beginText(); setFont(font, size); newLineAtOffset(x, y); showText(s); endText() }
        page { it.say(big, 26f, 90f, 380f, "The Quiet Harbour"); it.say(serif, 13f, 160f, 340f, "Ada Example") }
        for (c in 1..2) for (p in 1..3) page {
            var y = 520f
            if (p == 1) { it.say(big, 18f, 60f, y, "Chapter $c"); y -= 40 }
            for (par in PROSE.let { x -> x.drop(p - 1) + x.take(p - 1) }) {
                var line = "   "
                for (w in par.split(' ')) { if (serif.getStringWidth("$line $w") / 1000 * 11 > 300) { it.say(serif, 11f, 60f, y, line.trimEnd()); y -= 14; line = w } else line = if (line.isBlank()) line + w else "$line $w" }
                it.say(serif, 11f, 60f, y, line); y -= 14
            }
            it.say(serif, 9f, 205f, 30f, "${(c - 1) * 3 + p}")
        }
        d.save(f)
    }

    private fun scan(f: File) = PDDocument().use { d ->
        repeat(4) { n ->
            val im = BufferedImage(800, 1200, BufferedImage.TYPE_INT_RGB).apply { createGraphics().run { color = java.awt.Color(0xEE, 0xE6, 0xD2); fillRect(0, 0, 800, 1200); color = java.awt.Color.DARK_GRAY; for (y in 100..1100 step 40) fillRect(90, y, 620 - (y * (n + 3)) % 130, 12); dispose() } }
            val p = PDPage(PDRectangle(400f, 600f)); d.addPage(p); PDPageContentStream(d, p).use { it.drawImage(LosslessFactory.createFromImage(d, im), 0f, 0f, 400f, 600f) }
        }
        d.save(f)
    }

    private fun comic(f: File) = java.util.zip.ZipOutputStream(f.outputStream()).use { z ->
        for (i in 1..5) { z.putNextEntry(java.util.zip.ZipEntry("p$i.png")); javax.imageio.ImageIO.write(BufferedImage(300, 450, BufferedImage.TYPE_INT_RGB).apply { createGraphics().run { color = java.awt.Color.getHSBColor(i / 6f, .5f, .7f); fillRect(0, 0, 300, 450); dispose() } }, "png", z); z.closeEntry() }
    }

    @Test fun everyKindIsOnTheShelfAndOpens() {
        val root = Files.createTempDirectory("eubooks-kinds").toFile()
        try {
            val lib = File(root, "library"); val data = File(root, "data"); val from = File(root, "from").apply { mkdirs() }
            System.setProperty("eubooks.library", lib.path); System.setProperty("eubooks.data", data.path)
            val host = DeskHost(DeskBack()); val store = Store(host, "test"); store.chooseCarrying(true); store.chooseTurn(TurnStyle.NONE)
            SampleBook.write(File(from, "sample.epub")); pdf(File(from, "harbour.pdf")); scan(File(from, "Old scan.pdf")); comic(File(from, "Colours.cbz"))
            File(from, "A letter.txt").writeText((1..40).joinToString("\n\n") { "Dear friend, this is the paragraph numbered $it, and it goes on for a little while so that it is a paragraph." })
            File(from, "locked.azw8").writeBytes(byteArrayOf(1, 2, 3)); File(from, "broken.mobi").writeText("not a book")
            val said = from.listFiles()!!.sortedBy { it.name }.map { f -> store.add(f.name) { f.inputStream() } }
            assertEquals(said.toString(), 5, said.count { it.startsWith("Added ") }); assertTrue(said.any { it.contains("KFX") }); assertEquals(5, lib.listFiles()!!.count { it.isFile })
            assertTrue(store.add("again.pdf") { File(from, "harbour.pdf").inputStream() }.startsWith("Already in your library"))
            // the long work goes on behind the shelf
            val until = System.currentTimeMillis() + 60_000
            while (store.shelf().any { it.read == null } && System.currentTimeMillis() < until) Thread.sleep(50)
            val shelf = store.shelf(); assertEquals(shelf.toString(), 5, shelf.count { it.read != null })
            val harbour = shelf.single { it.kind == BookKind.PDF && it.title == "The Quiet Harbour" }; assertEquals(listOf("Ada Example"), harbour.authors); assertNotNull(harbour.cover)
            assertEquals("a second start opens none of them", shelf.map { it.title to it.read }, Store(host, "test").shelf().map { it.title to it.read })
            repeat(2) { store.settle(); Thread.sleep(if (it == 0) 8_200 else 0) }; assertEquals(5, store.between!!.here)

            draw(host, "kinds-1-library") { BooksApp(store) }
            fun open(b: Shelved, name: String, also: () -> Unit = {}) { draw(host, name) { ReaderScreen(b, store) {} }; also() }
            store.savePlace(harbour.id, 1, 0, 10)
            // a PDF opens as its own pages (PdfReader.kt); a place an earlier eubooks kept by the text set from it is the same place by the page
            open(harbour, "kinds-2-pdf-its-pages")
            val byPage = store.myPlace(harbour.id)!!; assertTrue("kept by the page now: $byPage", com.eumeter.eubooks.core.PdfPlace.isPage(byPage.chapter) && com.eumeter.eubooks.core.PdfPlace.page(byPage.chapter) in 1..3)
            // as flowing text only when asked for, and the place goes with it
            val prefs = com.eumeter.eubooks.PdfPrefs.of(host.dataDir)
            prefs.chooseFlow(harbour.id, true); open(harbour, "kinds-3-pdf-as-flowing-text"); prefs.chooseFlow(harbour.id, false)
            val kept = store.myPlace(harbour.id)!!; assertTrue("the flowing text keeps the place in the book: $kept", kept.chapter == 1)
            open(shelf.single { it.title == "Old scan" }, "kinds-4-scan"); open(shelf.single { it.kind == BookKind.CBZ }, "kinds-5-comic"); open(shelf.single { it.kind == BookKind.TXT }, "kinds-6-text")
            store.chooseTurn(TurnStyle.SCROLL); open(shelf.single { it.title == "Old scan" }, "kinds-7-scan-scrolled")
            assertTrue(File(data, "read").list()!!.any { it.startsWith(harbour.id) })
        } finally { root.deleteRecursively() }
    }

    private fun draw(host: DeskHost, name: String, page: @androidx.compose.runtime.Composable () -> Unit) {
        val scene = ImageComposeScene(720, 1000, Density(1.5f)) { CompositionLocalProvider(LocalHost provides host) { EuFamily(true) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { page() } } } }
        var t = 0L; repeat(70) { scene.render(t * 1_000_000); Thread.sleep(25); t += 16 }
        shots?.let { File(it, "$name.png").writeBytes(scene.render(t * 1_000_000).encodeToData(EncodedImageFormat.PNG)!!.bytes) }
        scene.close()
    }
}
