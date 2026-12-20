package com.eumeter.eubooks.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import com.eumeter.eubooks.BooksApp
import com.eumeter.eubooks.LocalHost
import com.eumeter.eubooks.Store
import com.eumeter.look.EuFamily
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * The real screens, drawn off screen (no window): the library, a book open, a page
 * curled by a real drag held halfway, the page after a turn, a highlight made by a
 * press and drag. Pictures go to EUBOOKS_SHOTS when set, for a person to look at.
 * The book is EUBOOKS_BOOK when set (copied into a throwaway library), else a small
 * one made here.
 */
class ReaderSceneTest {
    private val shots = System.getenv("EUBOOKS_SHOTS")?.let { File(it).apply { mkdirs() } }

    private fun shot(scene: ImageComposeScene, name: String, t: Long) {
        val img = scene.render(t * 1_000_000)
        shots?.let { File(it, "$name.png").writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes) }
    }

    private fun pump(scene: ImageComposeScene, from: Long, n: Int = 40): Long {
        var t = from
        repeat(n) { scene.render(t * 1_000_000); Thread.sleep(25); t += 16 }
        return t
    }

    @Test fun readTurnHighlight() {
        val root = Files.createTempDirectory("eubooks-scene").toFile()
        val lib = File(root, "library").apply { mkdirs() }
        val data = File(root, "data").apply { mkdirs() }
        System.setProperty("eubooks.library", lib.path)
        System.setProperty("eubooks.data", data.path)
        val book = System.getenv("EUBOOKS_BOOK")?.let(::File)
        if (book != null) book.copyTo(File(lib, "book.epub")) else SampleBook.write(File(lib, "sample.epub"))

        val host = DeskHost(DeskBack())
        val store = Store(host, "test").apply { chooseCarrying(false) }   // the question about eusync answered, as on a computer without it
        val w = 720; val h = 1000
        val scene = ImageComposeScene(w, h, Density(1.5f)) {
            CompositionLocalProvider(LocalHost provides host) {
                EuFamily(true) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { BooksApp(store) } }
            }
        }
        var t = pump(scene, 0, 60)
        shot(scene, "1-library", t)
        // open the first book
        scene.sendPointerEvent(PointerEventType.Press, Offset(90f, 220f), type = PointerType.Mouse)
        scene.sendPointerEvent(PointerEventType.Release, Offset(90f, 220f), type = PointerType.Mouse)
        t = pump(scene, t, 80)
        // turn to a page with text on it, by taps on the right edge
        repeat(if (book != null) 6 else 2) {
            scene.sendPointerEvent(PointerEventType.Press, Offset(w - 30f, h / 2f), type = PointerType.Touch)
            scene.sendPointerEvent(PointerEventType.Release, Offset(w - 30f, h / 2f), type = PointerType.Touch)
            t = pump(scene, t, 50)
        }
        shot(scene, "2-page", t)

        // a finger takes the bottom corner and holds the page halfway
        val from = Offset(w - 20f, h - 60f)
        scene.sendPointerEvent(PointerEventType.Press, from, type = PointerType.Touch)
        var p = from
        repeat(12) { i ->
            p = Offset(from.x - (i + 1) * 30f, from.y - (i + 1) * 9f)
            scene.sendPointerEvent(PointerEventType.Move, p, type = PointerType.Touch)
            t += 16; scene.render(t * 1_000_000)
        }
        shot(scene, "3-curl-held", t)
        repeat(10) { i ->
            p = Offset(p.x - 26f, p.y - 4f)
            scene.sendPointerEvent(PointerEventType.Move, p, type = PointerType.Touch)
            t += 16; scene.render(t * 1_000_000)
        }
        shot(scene, "4-curl-further", t)
        scene.sendPointerEvent(PointerEventType.Release, p, type = PointerType.Touch)
        t = pump(scene, t, 60)
        shot(scene, "5-after-turn", t)

        // press and hold on the words, drag: highlighted on release
        val a = Offset(140f, 300f)
        scene.sendPointerEvent(PointerEventType.Press, a, type = PointerType.Touch)
        t = pump(scene, t, 50)          // past the long-press time
        scene.sendPointerEvent(PointerEventType.Move, Offset(520f, 340f), type = PointerType.Touch)
        t = pump(scene, t, 5)
        scene.sendPointerEvent(PointerEventType.Release, Offset(520f, 340f), type = PointerType.Touch)
        t = pump(scene, t, 20)
        shot(scene, "6-highlighted", t)

        // a tap clears the bar; a tap in the middle shows the reading bars
        fun tap(x: Float, y: Float) {
            scene.sendPointerEvent(PointerEventType.Press, Offset(x, y), type = PointerType.Touch)
            scene.sendPointerEvent(PointerEventType.Release, Offset(x, y), type = PointerType.Touch)
            t = pump(scene, t, 20)
        }
        tap(w / 2f, h / 2f); tap(w / 2f, h / 2f)
        shot(scene, "7-bars", t)
        // the foot's words, left to right: Contents, Highlights, Aa; the top's icons: find, bookmark
        tap(w - 30f, 36f); shot(scene, "7b-bookmarked", t)
        tap(w * 5 / 6f, h - 34f); shot(scene, "8-reading-settings", t)
        tap(36f, 36f)   // the sheet's Back
        tap(w / 2f, h / 2f); tap(w / 2f, h - 34f); shot(scene, "9-highlights", t)
        tap(36f, 36f); tap(w / 2f, h / 2f); tap(w - 100f, 36f); shot(scene, "10-find", t)

        // laid out again and again (the keyboard over Find does it too), the book stays where it was read
        val before = store.myPlaces().values.single()
        assertTrue("turned past the first page: $before", before.offset > 0 || before.chapter > 0)
        for (size in listOf(33f, 15f, 27f, 19f)) { store.chooseTextSize(size); t = pump(scene, t, 40) }
        assertEquals(before.chapter to before.offset, store.myPlaces().values.single().let { it.chapter to it.offset })
        scene.close()

        val notes = File(data, "notes").listFiles().orEmpty().flatMap { it.readLines() }
        assertTrue("a highlight row was written: $notes", notes.any { it.contains("\"kind\":\"HIGHLIGHT\"") })
        val places = File(data, "places").listFiles().orEmpty().flatMap { it.readLines() }
        assertTrue("the place was kept", places.isNotEmpty())
        root.deleteRecursively()
    }
}

/** A small EPUB made in the test: a few chapters of plain sentences. */
object SampleBook {
    fun write(f: File) {
        java.util.zip.ZipOutputStream(f.outputStream()).use { z ->
            fun put(n: String, s: String) { z.putNextEntry(java.util.zip.ZipEntry(n)); z.write(s.toByteArray()); z.closeEntry() }
            put("mimetype", "application/epub+zip")
            put("META-INF/container.xml", """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="c.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""")
            val chs = (1..4).map { c -> "ch$c.xhtml" }
            put("c.opf", """<?xml version="1.0"?><package xmlns="http://www.idpf.org/2007/opf" version="3.0"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>A Sample</dc:title><dc:creator>Nobody</dc:creator></metadata><manifest>""" +
                chs.joinToString("") { """<item id="$it" href="$it" media-type="application/xhtml+xml"/>""" } + "</manifest><spine>" +
                chs.joinToString("") { """<itemref idref="$it"/>""" } + "</spine></package>")
            for ((i, n) in chs.withIndex()) put(n, """<?xml version="1.0"?><html xmlns="http://www.w3.org/1999/xhtml"><body><h1>Chapter ${i + 1}</h1>""" +
                (1..30).joinToString("") { p -> "<p>Paragraph $p of chapter ${i + 1}: the river ran on past the stone, and the light in the window stayed until morning, when the letter came at last and was read aloud in the garden.</p>" } + "</body></html>")
        }
    }
}
