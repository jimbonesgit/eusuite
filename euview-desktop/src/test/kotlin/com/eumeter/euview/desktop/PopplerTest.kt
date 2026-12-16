package com.eumeter.euview.desktop

import com.eumeter.ui.files.BytesSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** A small real PDF, written out by hand: one US-Letter page per string, its words in Helvetica 24 near the top. No fixture file. */
fun tinyPdf(vararg pages: String, box: String = "/MediaBox [0 0 612 792]"): ByteArray {
    val objs = ArrayList<String>()
    objs += "<< /Type /Catalog /Pages 2 0 R >>"
    objs += "<< /Type /Pages /Kids [${pages.indices.joinToString(" ") { "${3 + 2 * it} 0 R" }}] /Count ${pages.size} >>"
    pages.forEachIndexed { i, words ->
        val draw = "BT /F1 24 Tf 72 700 Td ($words) Tj ET"
        objs += "<< /Type /Page /Parent 2 0 R $box /Contents ${4 + 2 * i} 0 R /Resources << /Font << /F1 << /Type /Font /Subtype /Type1 /BaseFont /Helvetica >> >> >> >>"
        objs += "<< /Length ${draw.length} >>\nstream\n$draw\nendstream"
    }
    val out = StringBuilder("%PDF-1.4\n")
    val at = ArrayList<Int>()
    objs.forEachIndexed { i, o -> at += out.length; out.append("${i + 1} 0 obj\n$o\nendobj\n") }
    val xref = out.length
    out.append("xref\n0 ${objs.size + 1}\n0000000000 65535 f \n")
    at.forEach { out.append(String.format("%010d 00000 n \n", it)) }
    out.append("trailer\n<< /Size ${objs.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
    return out.toString().toByteArray(Charsets.ISO_8859_1)
}

class PopplerTest {
    private val tmp: File = Files.createTempDirectory("euview-pdf").toFile()
    private val hasPoppler: Boolean by lazy { PopplerRun.has(PopplerCmd.INFO) && PopplerRun.has(PopplerCmd.RENDER) && PopplerRun.has(PopplerCmd.TEXT) }

    // ── the command lines ───────────────────────────────────────────────────

    @Test fun commandsAreArgumentListsWithTheFileAsOneArgument() {
        val f = File("/home/x/My \"odd\" \$(name); rm.pdf")
        // one page, 1-based for the tool; the resolution that makes a 612-point page 1224 pixels wide; the file whole, as one argument
        assertEquals(listOf("pdftoppm", "-f", "3", "-l", "3", "-r", "144.00", "-cropbox", "-png", f.path), PopplerCmd.render(f, 2, 1224, 612f))
        assertEquals(listOf("pdftoppm", "-f", "1", "-l", "1", "-r", "72.00", "-cropbox", "-png", "-upw", "s3 cret", f.path), PopplerCmd.render(f, 0, 612, 612f, "s3 cret"))
        assertEquals(listOf("pdftotext", "-f", "1", "-l", "40", "-layout", "-enc", "UTF-8", "-cropbox", f.path, "-"), PopplerCmd.text(f, 0, 39))
        assertEquals(listOf("pdftotext", "-f", "5", "-l", "5", "-bbox", "-cropbox", f.path, "-"), PopplerCmd.words(f, 4))
        assertEquals(f.path, PopplerCmd.info(f).last())
        assertEquals(listOf("-upw", "pw", f.path), PopplerCmd.info(f, "pw").takeLast(3))
        assertFalse(PopplerCmd.info(f, "").contains("-upw"))             // no password is no flag, never an empty one
        // a name that is no path is still handed over as a path: it can't be read as one of the tool's options
        assertTrue(PopplerCmd.info(File("-upw.pdf")).last().startsWith("/"))
        assertEquals("96.00", PopplerCmd.dpi(1000, 750f))
        assertEquals("2400.00", PopplerCmd.dpi(100_000, 1f))             // never a resolution that would ask for a picture of gigabytes
    }

    // ── what pdfinfo says ───────────────────────────────────────────────────

    @Test fun pdfinfoIsReadPagesSizesTurnsAndFields() {
        val info = PdfInfo.parse("""
            Title:           Annual report: 2026
            Author:          A. Person
            Producer:        some writer
            Pages:           3
            Encrypted:       yes (print:yes copy:no change:no addNotes:no algorithm:AES)
            Page    1 size:  612 x 792 pts (letter)
            Page    1 rot:   0
            Page    2 size:  595.276 x 841.89 pts (A4)
            Page    2 rot:   90
            Page    3 size:  612 x 792 pts (letter)
            Page    3 rot:   180
            File size:       870 bytes
            PDF version:     1.4
        """.trimIndent())
        assertEquals(3, info.pages)
        assertEquals("Annual report: 2026", info.title)                    // (a colon in the value stays in the value)
        assertTrue(info.encrypted)
        assertEquals(PdfPageSize(612f, 792f), info.size(0))
        assertEquals(PdfPageSize(841.89f, 595.276f), info.size(1))         // turned a quarter: shown lying down
        assertEquals(PdfPageSize(612f, 792f), info.size(2))                // turned upside down: the same shape
        assertEquals(841.89f, info.widest, 0.001f); assertEquals(792f, info.tallest, 0.001f)
        assertEquals(792f / 612f, info.size(0).aspect, 0.0001f)
        assertEquals("1.4", info.fields["PDF version"])
    }

    @Test fun pdfinfoWithoutPerPageLinesGivesEveryPageTheOneSize() {
        val info = PdfInfo.parse("Pages:           2\nEncrypted:       no\nPage size:       300 x 400 pts\nPage rot:        270\n")
        assertEquals(2, info.pages); assertFalse(info.encrypted); assertNull(info.title)
        assertEquals(listOf(PdfPageSize(400f, 300f), PdfPageSize(400f, 300f)), info.sizes)
        // nothing to read: no pages, and asking for a size still answers (A4)
        val none = PdfInfo.parse("")
        assertEquals(0, none.pages); assertEquals(PdfInfo.A4, none.size(0))
    }

    @Test fun theToolsOwnReasonIsTheSentence() {
        val damaged = "Syntax Warning: May not be a PDF file (continuing anyway)\nSyntax Error: Couldn't find trailer dictionary\nSyntax Error: Couldn't read xref table\n"
        assertEquals("Couldn't read xref table", PopplerErrors.reason(damaged))
        assertEquals("Couldn't open file '/x/y.pdf': No such file or directory", PopplerErrors.reason("I/O Error: Couldn't open file '/x/y.pdf': No such file or directory.\n"))
        assertEquals("Invalid XRef entry 3", PopplerErrors.reason("Syntax Error (1234): Invalid XRef entry 3\n"))
        assertEquals("May not be a PDF file (continuing anyway)", PopplerErrors.reason("Syntax Warning: May not be a PDF file (continuing anyway)\n"))
        assertEquals("nothing said", PopplerErrors.reason("  \n", "nothing said"))
        assertTrue(PopplerErrors.needsPassword("Command Line Error: Incorrect password\n"))
        assertFalse(PopplerErrors.needsPassword(damaged))
        // the sentences the person reads
        assertTrue(PdfProblem.Missing("pdftoppm").message!!.let { it.contains("poppler tools") && it.contains("aren't installed here") && it.contains("poppler-utils") })
        assertEquals("This PDF is locked with a password.", PdfProblem.Locked(wrong = false).message)
        assertEquals("That password didn't open this PDF.", PdfProblem.Locked(wrong = true).message)
    }

    // ── the page cache ──────────────────────────────────────────────────────

    @Test fun theCacheNeverHoldsMoreThanItsBytes() {
        val cache = PdfPageCache<ByteArray>(budget = 100) { it.size.toLong() }
        val a = ByteArray(40); val b = ByteArray(40); val c = ByteArray(40)
        cache.put(0, 800, a); cache.put(1, 800, b)
        assertEquals(80L, cache.bytes)
        assertTrue(cache.get(0, 800) === a)                                // page 0 looked at again: page 1 is now the one least lately shown
        cache.put(2, 800, c)
        assertEquals(80L, cache.bytes); assertEquals(2, cache.size)
        assertNull(cache.get(1, 800)); assertNotNull(cache.get(0, 800)); assertNotNull(cache.get(2, 800))
        // one picture larger than the whole bound is still kept (it is what is on screen) — alone
        val huge = ByteArray(500)
        cache.put(3, 800, huge)
        assertEquals(1, cache.size); assertEquals(500L, cache.bytes); assertTrue(cache.get(3, 800) === huge)
        cache.put(4, 800, ByteArray(10))
        assertEquals(1, cache.size); assertEquals(10L, cache.bytes)
        // the same page at another width is another picture; "any" gives one of them while the sharp one is made
        cache.put(4, 1600, ByteArray(20))
        assertEquals(30L, cache.bytes); assertNotNull(cache.any(4)); assertNull(cache.any(9)); assertNull(cache.get(4, 1000))
        // drawn again at the same width: replaced, not counted twice
        cache.put(4, 1600, ByteArray(25))
        assertEquals(35L, cache.bytes)
        cache.clear(); assertEquals(0L, cache.bytes); assertEquals(0, cache.size)
    }

    // ── sizes ───────────────────────────────────────────────────────────────

    @Test fun zoomFitsLaddersAndBoundsThePicture() {
        val d = 1f
        // as wide as the room (less the margins), by the widest page
        assertEquals((1000f - 24f) / 612f, PdfZoom.scale(PdfZoom.Mode.WIDTH, 100f, 1000f, 700f, 612f, 792f, d, 12f), 0.0001f)
        // one whole page: the tighter of the two
        assertEquals((700f - 24f) / 792f, PdfZoom.scale(PdfZoom.Mode.PAGE, 100f, 1000f, 700f, 612f, 792f, d, 12f), 0.0001f)
        // 100% is 96 dots an inch: a 72-point inch is 96 pixels; on a screen twice as dense, 192
        assertEquals(96f / 72f, PdfZoom.scale(PdfZoom.Mode.CUSTOM, 100f, 1000f, 700f, 612f, 792f, d, 12f), 0.0001f)
        assertEquals(2 * 96f / 72f, PdfZoom.scale(PdfZoom.Mode.CUSTOM, 100f, 1000f, 700f, 612f, 792f, 2f, 12f), 0.0001f)
        assertEquals(100f, PdfZoom.percent(PdfZoom.actual(2f), 2f), 0.001f)
        // a room too small to fit anything still shows the page at the least size, never at nothing
        assertEquals(PdfZoom.MIN, PdfZoom.percent(PdfZoom.scale(PdfZoom.Mode.WIDTH, 100f, 10f, 10f, 612f, 792f, d, 12f), d), 0.001f)
        assertEquals(110f, PdfZoom.step(100f, up = true)); assertEquals(90f, PdfZoom.step(100f, up = false))
        assertEquals(125f, PdfZoom.step(117.3f, up = true)); assertEquals(110f, PdfZoom.step(117.3f, up = false))   // from a fitted size, to the next round one
        assertEquals(PdfZoom.MAX, PdfZoom.step(800f, up = true)); assertEquals(PdfZoom.MIN, PdfZoom.step(10f, up = false))
        // drawn in steps (a pixel more of zoom is not a new picture), never under what is shown
        assertEquals(1024, PdfZoom.renderWidth(976f, 1.294f)); assertEquals(1024, PdfZoom.renderWidth(1024f, 1.294f)); assertEquals(1088, PdfZoom.renderWidth(1025f, 1.294f))
        // and never more pixels than the bound, however far in
        val w = PdfZoom.renderWidth(20_000f, 1.294f)
        assertTrue(w.toLong() * (w * 1.294f).toLong() <= PdfZoom.MAX_PIXELS)
        assertTrue(w > 3000)
    }

    // ── find ────────────────────────────────────────────────────────────────

    @Test fun findCountsAcrossPagesAndWalksTheMatches() {
        val p = PdfFind.pattern("  Amber   world ")!!
        assertNull(PdfFind.pattern("   "))
        assertEquals(2, PdfFind.count("amber world, and AMBER\n   World again; amberworld no", p))   // any case, a line's end between the words
        assertEquals(1, PdfFind.count("cost (a.b) today", PdfFind.pattern("(a.b)")!!))                // what is typed is looked for as typed
        assertEquals(0, PdfFind.count("cost (aXb) today", PdfFind.pattern("(a.b)")!!))
        assertEquals(listOf("one\n", "", "three\n"), PdfFind.splitPages("one\n\u000C\u000Cthree\n\u000C", 3))
        assertEquals(listOf("only\n", ""), PdfFind.splitPages("only\n\u000C", 2))                     // fewer pages came back than asked: the rest are empty, never a crash

        // pages arrive a stretch at a time, in page order: pages 1, 4 and 9 hold it (0-based)
        var hits = PdfFind.Hits()
        assertEquals(0, hits.total); assertEquals(-1, hits.step(-1, true)); assertNull(hits.at(0)); assertEquals(-1, hits.firstFrom(0))
        hits = hits.plus(listOf(0 to 0, 1 to 2, 2 to 0))
        hits = hits.plus(listOf(3 to 0, 4 to 1, 9 to 3))
        assertEquals(6, hits.total); assertEquals(3, hits.pages); assertEquals(2, hits.on(1)); assertEquals(0, hits.on(2))
        assertEquals(PdfFind.Place(1, 0), hits.at(0)); assertEquals(PdfFind.Place(1, 1), hits.at(1))
        assertEquals(PdfFind.Place(4, 0), hits.at(2)); assertEquals(PdfFind.Place(9, 2), hits.at(5)); assertNull(hits.at(6)); assertNull(hits.at(-1))
        // find starts from what is being read
        assertEquals(0, hits.firstFrom(0)); assertEquals(0, hits.firstFrom(1)); assertEquals(2, hits.firstFrom(2)); assertEquals(3, hits.firstFrom(5)); assertEquals(-1, hits.firstFrom(10))
        // next and previous, round the ends
        assertEquals(1, hits.step(0, true)); assertEquals(0, hits.step(5, true)); assertEquals(5, hits.step(0, false)); assertEquals(0, hits.step(-1, true)); assertEquals(5, hits.step(-1, false))

        assertEquals("", PdfFind.label(" ", hits, 0, 10, 10, true))
        assertEquals("3 of 6 · page 5", PdfFind.label("amber", hits, 2, 10, 10, true))
        assertEquals("3 of 6 · page 5 (still searching: page 40 of 200)", PdfFind.label("amber", hits, 2, 40, 200, true))
        assertEquals("Searching… page 40 of 200", PdfFind.label("amber", PdfFind.Hits(), -1, 40, 200, true))
        assertEquals("Not found", PdfFind.label("amber", PdfFind.Hits(), -1, 200, 200, true))
        assertTrue(PdfFind.label("amber", PdfFind.Hits(), -1, 200, 200, false).contains("no words to search"))   // a scan: the search isn't blamed
    }

    @Test fun findsMarksComeFromTheWordsBoxes() {
        val words = PdfFind.words("""
            <page width="612.000000" height="792.000000">
              <word xMin="72.000000" yMin="74.768000" xMax="126.672000" yMax="96.968000">Hello,</word>
              <word xMin="133.344000" yMin="74.768000" xMax="201.360000" yMax="96.968000">amber</word>
              <word xMin="208.032000" yMin="74.768000" xMax="265.368000" yMax="96.968000">world.</word>
              <word xMin="72.0" yMin="100.0" xMax="120.0" yMax="120.0">R&amp;D</word>
              <word xMin="130.0" yMin="100.0" xMax="190.0" yMax="120.0">Amber</word>
            </page>
        """.trimIndent())
        assertEquals(5, words.size)
        assertEquals(PdfFind.Word("Hello,", 72f, 74.768f, 126.672f, 96.968f), words[0])
        assertEquals("R&D", words[3].text)
        assertEquals(listOf(listOf(words[1]), listOf(words[4])), PdfFind.boxes(words, "AMBER"))        // one word: inside any word, any case
        assertEquals(listOf(listOf(words[0])), PdfFind.boxes(words, "ello"))
        assertEquals(listOf(listOf(words[1], words[2])), PdfFind.boxes(words, "amber world"))           // a run of words, whatever is stuck to its ends
        assertEquals(listOf(listOf(words[0], words[1], words[2])), PdfFind.boxes(words, "hello, amber wor"))
        assertTrue(PdfFind.boxes(words, "amber hello").isEmpty()); assertTrue(PdfFind.boxes(words, " ").isEmpty())
    }

    // ── the page left on ────────────────────────────────────────────────────

    @Test fun thePageLeftOnIsKeptPerFileAndOnlyWhileAllowed() {
        val file = File(tmp, "resume.json")
        var on = true
        var now = 1_000L
        val a = PathSource(File(tmp, "a.pdf")); val b = PathSource(File(tmp, "b.pdf")); val c = PathSource(File(tmp, "c.pdf"))
        val store = DeskResume(file, cap = 2, enabled = { on }, clock = { now++ })
        assertNull(store.load(a, "pdf-page"))
        store.save(a, "pdf-page", 41); store.save(b, "pdf-page", 7)
        assertEquals(41L, DeskResume(file).load(a, "pdf-page"))            // written: another run reads it
        assertNull(store.load(a, "media-ms"))                              // per kind of place
        store.save(c, "pdf-page", 3)                                       // past the cap: the one least lately read falls off
        val again = DeskResume(file)
        assertNull(again.load(a, "pdf-page")); assertEquals(7L, again.load(b, "pdf-page")); assertEquals(3L, again.load(c, "pdf-page"))
        store.save(b, "pdf-page", null)                                    // back on the first page: forgotten
        assertNull(DeskResume(file).load(b, "pdf-page"))
        // a file inside another has no path: nothing kept, nothing thrown
        store.save(BytesSource("inner.pdf", ByteArray(1)), "pdf-page", 5); assertNull(store.load(BytesSource("inner.pdf", ByteArray(1)), "pdf-page"))
        // "Remember the files I open" off: nothing read, nothing written
        on = false
        assertNull(store.load(c, "pdf-page")); store.save(c, "pdf-page", 99)
        on = true
        assertEquals(3L, store.load(c, "pdf-page"))
        store.forget(c.path); assertNull(DeskResume(file).load(c, "pdf-page"))
        store.save(a, "pdf-page", 2); store.clear()
        assertNull(store.load(a, "pdf-page")); assertFalse(file.exists())
        // a damaged file reads as nothing remembered
        file.writeText("{not json"); assertNull(DeskResume(file).load(a, "pdf-page"))
    }

    // ── the tools themselves (only where this machine has them) ─────────────

    @Test fun aMissingToolIsSaidAsMissing() {
        val e = runCatching { PopplerRun.exec(listOf("euview-no-such-tool-${System.nanoTime()}", "-v"), 5_000) }.exceptionOrNull()
        assertTrue(e is PdfProblem.Missing)
        assertFalse(PopplerRun.has("euview-no-such-tool"))
    }

    @Test fun aRealPdfOpensDrawsAndGivesItsWords() {
        assumeTrue("poppler-utils isn't installed on this machine", hasPoppler)
        val f = File(tmp, "two pages 'quoted'.pdf").apply { writeBytes(tinyPdf("Hello amber world", "Second page hello")) }
        val doc = PopplerDoc.open(PathSource(f), null, File(tmp, "pdf-tmp"))
        assertEquals(2, doc.pageCount)
        assertEquals(792f / 612f, doc.aspect(0), 0.001f)
        // page 1, 306 pixels wide (half size): a picture of that width and the page's shape, white paper with ink on it
        val page = doc.render(0, 306)!!
        assertEquals(306, page.width); assertEquals(396, page.height)
        val px = IntArray(page.width * page.height).also { page.readPixels(it) }
        assertEquals(0xFFFFFF, px[0] and 0xFFFFFF)                          // the corner is paper
        assertTrue(px.any { it and 0xFFFFFF != 0xFFFFFF })                  // and something is written on it
        // the same through the coroutine door, with its words and their boxes
        runBlocking {
            assertEquals(612, doc.page(1, 612).width)
            assertEquals(listOf("Hello amber world", "Second page hello"), doc.texts(0, 1).map { it.trim() })
            val words = doc.words(0)
            assertEquals(listOf("Hello", "amber", "world"), words.map { it.text })
            assertTrue(words[1].x0 > words[0].x1 && words[1].y0 in 60f..110f)   // from the top left, in points
            assertEquals(1, PdfFind.boxes(words, "amber world").size)
        }
        assertEquals("Second page hello", doc.text(1)?.trim())
        assertTrue(doc.infoLines(f.name, f.parent).any { it.first == "Pages" && it.second == "2" })
        assertTrue(doc.infoLines(f.name, f.parent).any { it.first == "Page size" && it.second.startsWith("216 × 279 mm") })
        doc.close(); assertTrue(f.exists())                                 // the person's own file is never the one deleted

        // a PDF lying inside another file is copied out to be read, and the copy goes when it closes
        val copies = File(tmp, "pdf-tmp")
        val inner = PopplerDoc.open(BytesSource("inner.pdf", f.readBytes()), null, copies)
        assertEquals(1, copies.listFiles()!!.size); assertEquals(2, inner.pageCount)
        inner.close(); assertEquals(0, copies.listFiles()!!.size)
    }

    @Test fun aDamagedPdfSaysWhyInTheToolsWords() {
        assumeTrue("poppler-utils isn't installed on this machine", hasPoppler)
        val f = File(tmp, "broken.pdf").apply { writeText("%PDF-1.4 nothing real") }
        val e = runCatching { PopplerDoc.open(PathSource(f), null, tmp) }.exceptionOrNull()
        assertTrue(e is PdfProblem.Damaged)
        assertTrue((e as PdfProblem.Damaged).reason.isNotBlank() && !e.reason.startsWith("Syntax"))
        // a page past the end: no picture, said (never a blank page)
        val ok = PopplerDoc.open(PathSource(File(tmp, "one.pdf").apply { writeBytes(tinyPdf("One")) }), null, tmp)
        assertTrue(runCatching { ok.render(5, 200) }.exceptionOrNull() is PdfProblem)
    }

    @Test fun aRunThatTakesTooLongIsStoppedAndARunNobodyWaitsForIsKilled() {
        assumeTrue("no 'sleep' on this machine", runCatching { PopplerRun.exec(listOf("sleep", "0"), 5_000).code == 0 }.getOrDefault(false))
        val t0 = System.currentTimeMillis()
        val e = runCatching { PopplerRun.exec(listOf("sleep", "30"), 300) }.exceptionOrNull()
        assertTrue(e is PdfProblem.TimedOut)
        assertTrue(System.currentTimeMillis() - t0 < 10_000)
        // cancelled: the process is killed, and the lane is free again at once
        runBlocking {
            val t1 = System.currentTimeMillis()
            val slow = async(kotlinx.coroutines.Dispatchers.Default) { PopplerRun.run(PopplerRun.pages, listOf("sleep", "30"), 60_000) { it.code } }
            kotlinx.coroutines.delay(300)
            slow.cancel()
            assertTrue(runCatching { slow.await() }.exceptionOrNull() is CancellationException)
            assertEquals(0, PopplerRun.run(PopplerRun.pages, listOf("sleep", "0"), 5_000) { it.code })
            assertEquals(0, PopplerRun.run(PopplerRun.pages, listOf("sleep", "0"), 5_000) { it.code })
            assertEquals(0, PopplerRun.run(PopplerRun.pages, listOf("sleep", "0"), 5_000) { it.code })
            assertTrue(System.currentTimeMillis() - t1 < 10_000)
        }
    }
}
