package com.eumeter.eubooks.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import com.eumeter.eubooks.BooksApp
import com.eumeter.eubooks.KindleIn
import com.eumeter.eubooks.LocalHost
import com.eumeter.eubooks.Store
import com.eumeter.eubooks.core.KindleTransfer
import com.eumeter.eubooks.core.Placement
import com.eumeter.look.EuFamily
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * "Bring your Kindle" on the real screens, off screen: a Kindle app's notebook comes
 * through the door before the person's own copy; the copy is then put in the door
 * folder, and eubooks by itself adds it, matches it and places the highlights.
 * Pictures go to EUBOOKS_SHOTS when set. The person's own folders are never touched
 * (the library and data are throwaway; only the Android-app way is chosen, so no
 * drive is looked at).
 */
class KindleSceneTest {
    private val shots = System.getenv("EUBOOKS_SHOTS")?.let { File(it).apply { mkdirs() } }

    private fun pump(scene: ImageComposeScene, from: Long, n: Int = 40): Long {
        var t = from
        repeat(n) { scene.render(t * 1_000_000); Thread.sleep(25); t += 16 }
        return t
    }

    private fun shot(scene: ImageComposeScene, name: String, t: Long) {
        val img = scene.render(t * 1_000_000)
        shots?.let { File(it, "$name.png").writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes) }
    }

    @Test fun shareThenCopyInTheDoor() {
        val root = Files.createTempDirectory("eubooks-kindle").toFile()
        val lib = File(root, "library").apply { mkdirs() }
        val data = File(root, "data").apply { mkdirs() }
        System.setProperty("eubooks.library", lib.path)
        System.setProperty("eubooks.data", data.path)
        val host = DeskHost(DeskBack())
        val store = Store(host, "test")
        store.chooseKindleWays(setOf("android"))
        val kindle = KindleIn(store, host)

        // the Kindle app's Export notebook, shared (or dropped) before the book is in the library
        val said = runBlocking { kindle.receive(listOf("Pride and Prejudice - Notebook.html" to { NOTEBOOK.byteInputStream() })) }
        assertTrue(said.single(), said.single().startsWith("Pride and Prejudice: 2 highlights") && said.single().contains("the moment you add it"))
        assertEquals(KindleTransfer.State.WAITING, kindle.statuses.single().state)

        val w = 720; val h = 1100
        val scene = ImageComposeScene(w, h, Density(1.5f)) {
            CompositionLocalProvider(LocalHost provides host) {
                EuFamily(true) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { BooksApp(store, kindle, startOnKindle = true) } }
            }
        }
        var t = pump(scene, 0, 60)
        shot(scene, "k1-waiting", t)

        // the person's own copy, put in the door folder: eubooks takes it in by itself
        host.doorDir.mkdirs()
        PrideBook.write(File(host.doorDir, "pride.epub"))
        runBlocking { kindle.look() }
        assertEquals(1, lib.listFiles { f -> f.name.endsWith(".epub") }!!.size)
        val s = kindle.statuses.single()
        assertEquals(KindleTransfer.State.IN_BOOK, s.state)
        val rows = store.notes(s.book!!.id)
        assertEquals(2, rows.size)
        assertTrue(rows.all { it.placement != Placement.UNPLACED })
        assertEquals(setOf("yellow", "blue"), rows.map { it.colour }.toSet())
        // said in a sentence, the waiting one replaced
        assertTrue(kindle.said.toString(), kindle.said.any { it.startsWith("Pride and Prejudice went into your copy (“Pride & Prejudice”): 2 placed") })
        assertTrue(kindle.said.toString(), kindle.said.none { it.contains("the moment you add it") })
        // looked at once: the door's file is not taken in again
        runBlocking { kindle.look() }
        assertEquals(1, lib.listFiles { f -> f.name.endsWith(".epub") }!!.size)

        t = pump(scene, t, 60)
        shot(scene, "k2-in-book", t)
        scene.close()
    }

    companion object {
        val NOTEBOOK = """<?xml version="1.0" encoding="UTF-8" ?><html><body><div class="bodyContainer">
<div class="notebookFor">Notebook Export</div><div class="bookTitle">Pride and Prejudice
</div><div class="authors">Jane Austen
</div><div class="citation">&nbsp;</div><hr />
<div class="sectionHeading">Chapter 1</div><div class="noteHeading">Highlight(<span class="highlight_yellow">yellow</span>) - Page 1 &middot; Location 7
</div><div class="noteText">It is a truth universally acknowledged, that a single man in possession of a good fortune, must be in want of a wife.
</h3><div class="noteHeading">Highlight(<span class="highlight_blue">blue</span>) - Page 2 &middot; Location 21
</div><div class="noteText">My dear Mr. Bennet, said his lady to him one day, have you heard that Netherfield Park is let at last?
</h3></div></body></html>"""
    }
}

/** A small EPUB of the opening of Pride and Prejudice (public domain). */
object PrideBook {
    fun write(f: File) {
        java.util.zip.ZipOutputStream(f.outputStream()).use { z ->
            fun put(n: String, s: String) { z.putNextEntry(java.util.zip.ZipEntry(n)); z.write(s.toByteArray()); z.closeEntry() }
            put("mimetype", "application/epub+zip")
            put("META-INF/container.xml", """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="c.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""")
            put("c.opf", """<?xml version="1.0"?><package xmlns="http://www.idpf.org/2007/opf" version="3.0"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>Pride &amp; Prejudice</dc:title><dc:creator>Jane Austen</dc:creator></metadata><manifest><item id="c1" href="c1.xhtml" media-type="application/xhtml+xml"/></manifest><spine><itemref idref="c1"/></spine></package>""")
            put("c1.xhtml", """<?xml version="1.0"?><html xmlns="http://www.w3.org/1999/xhtml"><body><h1>Chapter 1</h1>
<p>It is a truth universally acknowledged, that a single man in possession of a good fortune, must be in want of a wife.</p>
<p>However little known the feelings or views of such a man may be on his first entering a neighbourhood, this truth is so well fixed in the minds of the surrounding families, that he is considered the rightful property of some one or other of their daughters.</p>
<p>“My dear Mr. Bennet,” said his lady to him one day, “have you heard that Netherfield Park is let at last?”</p>
<p>Mr. Bennet replied that he had not.</p></body></html>""")
        }
    }
}
