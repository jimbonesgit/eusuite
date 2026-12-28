package com.eumeter.eubooks.desktop

import java.util.concurrent.TimeUnit
import androidx.compose.ui.graphics.ImageBitmap
import com.eumeter.eubooks.PagePainter
import com.eumeter.eubooks.PdfCrop
import com.eumeter.eubooks.PdfDoc
import com.eumeter.eubooks.core.PageText
import com.eumeter.eubooks.core.PdfBox
import com.eumeter.eubooks.core.PdfMargins
import com.eumeter.eubooks.core.PdfSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.math.roundToInt

/**
 * NOT ACTIVE CODE (see ../README.md). The two tests of PdfPagesTest that measured the archived page reader (PdfDoc):
 * a long book paged through with its pictures bounded, and the same under a small heap. The rest of PdfPagesTest
 * tests how the computer reads and draws a PDF page (PdfDesk.kt), which is live, and stayed where it was.
 */
class PdfLongBookTest {
    private fun inTemp(body: (File) -> Unit) { val dir = Files.createTempDirectory("eubooks-pdf").toFile(); try { body(dir) } finally { dir.deleteRecursively() } }

    @Test fun aLongBookIsPagedThroughWithItsPicturesBounded() = inTemp { dir ->
        val f = File(dir, "long.pdf"); PdfFixtures.long(f, 600)
        System.setProperty("eubooks.library", File(dir, "library").path); System.setProperty("eubooks.data", File(dir, "data").path); System.setProperty("eubooks.cache", File(dir, "cache").path)
        val host = DeskHost(DeskBack())
        val t0 = System.nanoTime()
        val doc = PdfDoc(DeskPdf.open(f), "long", host)
        runBlocking {
            doc.begin()
            val box = doc.shown(0, PdfCrop.OFF)
            assertNotNull(doc.draw(0, box, 1000, keep = false))
            val first = (System.nanoTime() - t0) / 1_000_000
            var most = 0L; val t1 = System.nanoTime()
            for (i in 0 until 600) { assertNotNull("page ${i + 1}", doc.draw(i, doc.shown(i, PdfCrop.OFF), 1000, keep = false)); most = maxOf(most, doc.allBytes()) }
            val each = (System.nanoTime() - t1) / 1_000_000 / 600
            // held: 160 MB; waiting to be given back: 64 MB and the one that tipped it
            assertTrue("drawn pages held and waiting: ${most / 1024 / 1024} MB", most <= 240L * 1024 * 1024)
            // the phone's bounds, held by the same code (shown here on the computer; a phone itself was not tried):
            // 72 MB of pages, two close-up parts of at most 4 million dots each, nothing waiting
            val phone = object : com.eumeter.eubooks.BooksHost by host { override val pointer = false }
            val small = PdfDoc(DeskPdf.open(f), "long-phone", phone)
            small.begin()
            var mostSmall = 0L
            for (i in 0 until 600) {
                assertNotNull(small.draw(i, small.shown(i, PdfCrop.OFF), 1080, keep = false))
                if (i % 25 == 0) assertNotNull(small.drawSharp(i, PdfBox(20f, 30f, 380f, 420f), 5f))     // 1900 by 2100: 4 million dots
                mostSmall = maxOf(mostSmall, small.allBytes())
            }
            assertTrue("a phone's pictures: ${mostSmall / 1024 / 1024} MB", mostSmall <= (72L + 2 * 16 + 8) * 1024 * 1024)
            small.close()
            println("PDF figures (a phone's bounds, on the computer): 600 pages drawn 1080 px wide with close-up parts; pictures held at most ${mostSmall / 1024 / 1024} MB")
            // looked at closely: a part at 8 times, never the whole page at that size
            val t2 = System.nanoTime()
            val sharp = doc.drawSharp(300, PdfBox(60f, 100f, 200f, 120f), 8f)!!
            assertEquals(1600, sharp.image.width); assertEquals(960, sharp.image.height)
            val close = (System.nanoTime() - t2) / 1_000_000
            // the words of any page, and the page a word is on
            assertTrue(doc.text(599).text.contains("watchword600x"))
            doc.about()
            assertEquals(12, doc.outline!!.size); assertEquals(false, doc.scan); assertEquals("600", doc.label(599)); assertEquals(41, doc.pageNamed("42"))
            // the white round the content, for one page and for the whole book
            doc.findContent(listOf(10), PdfCrop.PAGE)
            val cut = doc.shown(10, PdfCrop.PAGE)
            val seen = (doc.src as PagePainter).paint(10, 0f, 0f, 420f, 630f, 220, 330)!!.let { im -> IntArray(220 * 330).also { im.readPixels(it, 0, 0, 220, 330) } }
            val told = "$cut straight ${PdfMargins.of(seen, 220, 330)} not white ${seen.count { it and 0xFFFFFF != 0xFFFFFF }} corner ${Integer.toHexString(seen[0])}"
            assertTrue(told, cut.x > 40f && cut.right < 380f && cut.y > 10f && cut.bottom < 620f && cut.w > 280f)
            doc.findContent(emptyList(), PdfCrop.BOOK)
            assertTrue(doc.shown(200, PdfCrop.BOOK).w < 400f)
            println("PDF figures (computer, PDFBox): first page of a 600-page PDF shown after $first ms; a page drawn 1000 px wide in $each ms on average; a part drawn at 8 times in $close ms; drawn pages held at most ${most / 1024 / 1024} MB")
        }
        doc.close()
    }

    /** The same paging in a Java of its own with a small heap: 600 pages drawn and read, one after the other. */
    @Test fun aLongBookUnderASmallHeap() = inTemp { dir ->
        val f = File(dir, "long.pdf"); PdfFixtures.long(f, 600)
        val jvm = File(System.getProperty("java.home"), "bin/java").path
        val p = ProcessBuilder(jvm, "-Xmx160m", "-Djava.awt.headless=true", "-Deubooks.library=${File(dir, "library")}", "-Deubooks.data=${File(dir, "data")}", "-Deubooks.cache=${File(dir, "cache")}",
            "-cp", System.getProperty("java.class.path"), "com.eumeter.eubooks.desktop.PdfLongRun", f.path).redirectErrorStream(true).start()
        val said = p.inputStream.bufferedReader().readText()
        assertTrue("it ended in time", p.waitFor(240, TimeUnit.SECONDS))
        assertEquals(said, 0, p.exitValue())
        assertTrue(said, said.contains("paged 600"))
        println(said.lines().last { it.startsWith("PDF figures") })
    }
}

/** Run by [PdfPagesTest.aLongBookUnderASmallHeap] in a Java with a small heap. */
object PdfLongRun {
    @JvmStatic fun main(args: Array<String>) {
        val host = DeskHost(DeskBack())
        val doc = PdfDoc(DeskPdf.open(File(args[0])), "long", host)
        var peak = 0L; var at200 = 0L; var at575 = 0L
        fun rss() = runCatching { File("/proc/self/status").readLines().first { it.startsWith("VmRSS:") }.filter { it.isDigit() }.toLong() / 1024 }.getOrDefault(0L)
        runBlocking {
            doc.begin()
            for (i in 0 until doc.count) {
                checkNotNull(doc.draw(i, doc.shown(i, PdfCrop.OFF), 1200, keep = true)) { "page ${i + 1} not drawn" }
                check(doc.text(i).text.isNotEmpty())
                if (i % 40 == 0) { checkNotNull(doc.drawSharp(i, PdfBox(40f, 60f, 240f, 160f), 9f)); val r = Runtime.getRuntime(); peak = maxOf(peak, r.totalMemory() - r.freeMemory()) }
                if (i == 200 || i == 575) { val now = rss(); if (i == 200) at200 = now else at575 = now; println("at page $i the whole program holds $now MB, pictures ${doc.allBytes() / 1024 / 1024} MB") }
            }
        }
        doc.close()
        println("paged ${doc.count}")
        // the whole program's memory at its highest, the pictures' dots outside Java's own included (Linux says it)
        val most = runCatching { File("/proc/self/status").readLines().first { it.startsWith("VmHWM:") }.filter { it.isDigit() }.toLong() / 1024 }.getOrNull()
        // What is held to: memory does not grow with the pages (the faults found here did), and the highest moment stays
        // under 800 MB. The pictures are counted and bounded above (240 MB). Some 230 MB is Java, Compose and PDFBox
        // before the first page, up to 160 MB Java's own memory, and the pictures. The runs that stood at 800 to 1000 MB
        // and grew (547 MB at page 200, 799 MB at page 575) were the drawing moving between the shared pool's threads,
        // each with a store of the C library's that kept the pictures given back to it; a lane is now a thread of its
        // own (PdfDoc.lane), and the program stands at 540 to 590 MB.
        check(at575 - at200 < 120) { "memory grew with the pages: $at200 MB at page 200, $at575 MB at page 575" }
        check(most == null || most < 800) { "the whole program held $most MB" }
        println("PDF figures (small heap): 600 pages drawn 1200 px wide and read under -Xmx160m; heap in use at most ${peak / 1024 / 1024} MB; the whole program $at200 MB at page 200 and $at575 MB at page 575, at its highest moment ${most ?: "?"} MB")
        System.exit(0)
    }
}
