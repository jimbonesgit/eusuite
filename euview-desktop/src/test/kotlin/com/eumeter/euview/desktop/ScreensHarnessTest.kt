package com.eumeter.euview.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.eumeter.ui.files.FileCommands
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * THE REAL SCREENS, DRIVEN WITHOUT A WINDOW: one euview window's content
 * (the shared viewers under this app's platform) composed off screen, so a
 * crash in composition, a key that reaches nothing, or a picture that won't
 * decode fails here and not on Jim's desktop. Each case leaves a picture
 * of what it drew in build/shots.
 */
class ScreensHarnessTest {
    private val tmp: File = Files.createTempDirectory("euview-screens").toFile()
    private val shots = File("build/shots").apply { mkdirs() }

    private var on: ImageComposeScene? = null
    /** The mouse, pressed at the first of [at], taken along the others and let go, as a hand does: a frame between each. */
    private fun mouse(frames: (Long) -> Unit, at: List<androidx.compose.ui.geometry.Offset>) {
        fun send(t: androidx.compose.ui.input.pointer.PointerEventType, o: androidx.compose.ui.geometry.Offset, down: Boolean) {
            java.awt.EventQueue.invokeAndWait { on!!.sendPointerEvent(t, o, buttons = androidx.compose.ui.input.pointer.PointerButtons(isPrimaryPressed = down), button = androidx.compose.ui.input.pointer.PointerButton.Primary) }
            frames(30)
        }
        send(androidx.compose.ui.input.pointer.PointerEventType.Move, at.first(), false)
        send(androidx.compose.ui.input.pointer.PointerEventType.Press, at.first(), true)
        at.drop(1).forEach { send(androidx.compose.ui.input.pointer.PointerEventType.Move, it, true) }
        send(androidx.compose.ui.input.pointer.PointerEventType.Release, at.last(), false)
    }

    private fun drive(win: Win, shot: String, act: (frames: (Long) -> Unit) -> Unit = {}) {
        val scene = ImageComposeScene(width = 1000, height = 700, density = Density(1f)) {
            com.eumeter.look.EuFamily(dark = true) { WinContent(win) }
        }
        on = scene
        val t0 = System.currentTimeMillis()
        // Each frame is drawn on the UI thread, as in the running program: what a window does by itself there (Session.ui:
        // a PDF scrolled to a page, a folder's pictures arriving) must never touch the scene while another thread draws it.
        fun frame(): org.jetbrains.skia.Image {
            var img: org.jetbrains.skia.Image? = null
            java.awt.EventQueue.invokeAndWait { img = scene.render((System.currentTimeMillis() - t0) * 1_000_000L) }
            return img!!
        }
        fun frames(ms: Long) {
            val end = System.currentTimeMillis() + ms
            while (System.currentTimeMillis() < end) { frame(); Thread.sleep(8) }
        }
        try {
            frames(700)
            act(::frames)
            frames(300)
            File(shots, "$shot.png").writeBytes(frame().encodeToData(EncodedImageFormat.PNG)!!.bytes)
        } finally { scene.close() }
    }

    private fun png(name: String, w: Int, h: Int): File = File(tmp, name).also { f ->
        val img = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB)
        for (x in 0 until w) for (y in 0 until h) img.setRGB(x, y, if ((x / 20 + y / 20) % 2 == 0) 0xD4860A else 0x2A241F)
        javax.imageio.ImageIO.write(img, "png", f)
    }

    // ── one editor in the family: with euoffice on the computer, euview only looks at an office file ──

    private fun zip(name: String, parts: List<Pair<String, String>>): File = File(tmp, name).also { f ->
        java.util.zip.ZipOutputStream(f.outputStream()).use { z -> for ((k, v) in parts) { z.putNextEntry(java.util.zip.ZipEntry(k)); z.write(v.toByteArray()); z.closeEntry() } }
    }
    private val head = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
    private fun madeUpDocx() = zip("Made-up letter.docx", listOf(
        "[Content_Types].xml" to "$head<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/></Types>",
        "_rels/.rels" to "$head<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/></Relationships>",
        "word/document.xml" to "$head<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>" +
            listOf("A made-up letter", "Dear Ada Berg,", "The tide tables for the made-up harbour of Saltmouth are enclosed.").joinToString("") { "<w:p><w:r><w:t xml:space=\"preserve\">$it</w:t></w:r></w:p>" } + "</w:body></w:document>"))
    private fun madeUpXlsx() = zip("Made-up tides.xlsx", listOf(
        "[Content_Types].xml" to "$head<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/><Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/></Types>",
        "_rels/.rels" to "$head<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>",
        "xl/workbook.xml" to "$head<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets><sheet name=\"Tides\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>",
        "xl/_rels/workbook.xml.rels" to "$head<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/></Relationships>",
        "xl/worksheets/sheet1.xml" to "$head<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>" +
            listOf("High water" to "4.2", "Low water" to "0.7").mapIndexed { i, (a, b) -> "<row r=\"${i + 1}\"><c r=\"A${i + 1}\" t=\"inlineStr\"><is><t>$a</t></is></c><c r=\"B${i + 1}\"><v>$b</v></c></row>" }.joinToString("") + "</sheetData></worksheet>"))
    private fun madeUpEpub() = zip("Made-up book.epub", listOf(
        "mimetype" to "application/epub+zip",
        "META-INF/container.xml" to "<?xml version=\"1.0\"?><container version=\"1.0\" xmlns=\"urn:oasis:names:tc:opendocument:xmlns:container\"><rootfiles><rootfile full-path=\"content.opf\" media-type=\"application/oebps-package+xml\"/></rootfiles></container>",
        "content.opf" to "<?xml version=\"1.0\"?><package xmlns=\"http://www.idpf.org/2007/opf\" version=\"3.0\"><metadata xmlns:dc=\"http://purl.org/dc/elements/1.1/\"><dc:title>A made-up book</dc:title></metadata><manifest><item id=\"c1\" href=\"c1.xhtml\" media-type=\"application/xhtml+xml\"/></manifest><spine><itemref idref=\"c1\"/></spine></package>",
        "c1.xhtml" to "<?xml version=\"1.0\"?><html xmlns=\"http://www.w3.org/1999/xhtml\"><head><title>One</title></head><body><h1>One</h1><p>Herons stood on a made-up shore.</p></body></html>"))

    /**
     * ONE EDITOR IN THE FAMILY (Jim, 2026-12-13), checked for the first time 2026-12-22. The same made-up files in a
     * window that has euoffice and in one that has not; euoffice is stood in for by a script that writes down the file
     * it was started with. Pictures of each: build/shots/office-*.png.
     */
    @Test fun withEuofficeAnOfficeFileIsHandedOverWholeAndAloneEuviewKeepsItsOwnEditing() {
        val docx = madeUpDocx(); val xlsx = madeUpXlsx(); val epub = madeUpEpub()
        val page = File(tmp, "Made-up page.html").apply { writeText("<html><body><h1>A made-up page</h1><p>Nothing here is real.</p></body></html>") }
        val text = File(tmp, "Made-up list.txt").apply { writeText("salt\nmud\nherons\n") }
        val before = listOf(docx, xlsx, epub, page, text).associateWith { it.readBytes().toList() }
        val handed = File(tmp, "handed.txt")
        val stand = File(tmp, "euoffice-stand-in").apply { writeText("#!/bin/sh\nprintf '%s' \"\$1\" > '${handed.absolutePath}'\n"); setExecutable(true) }
        fun offered(w: Win, f: File): (() -> Unit)? { assertTrue(w.show(f)); return w.platform().editInOffice!!.invoke(w.source!!) }

        // ALONE: nothing is handed anywhere, and a .docx keeps euview's own "Edit text"
        val alone = Win(120).apply { euoffice = { null } }
        for (f in listOf(docx, xlsx, epub, page, text)) assertNull(f.name, offered(alone, f))
        alone.show(docx); drive(alone, "office-alone-docx")
        alone.show(xlsx); drive(alone, "office-alone-xlsx")

        // WITH EUOFFICE: the document and the workbook are handed over, by their own path
        val with = Win(121).apply { euoffice = { stand } }
        for (f in listOf(docx, xlsx)) {
            val edit = offered(with, f); assertNotNull(f.name, edit)
            drive(with, "office-with-" + f.extension)
            handed.delete(); edit!!()
            val end = System.currentTimeMillis() + 5000; while (!handed.exists() && System.currentTimeMillis() < end) Thread.sleep(20)
            Thread.sleep(50); assertEquals("euoffice is started with the very file", f.absolutePath, handed.readText())
        }
        // a book, a web page and a text file are not office files: never "Edit in euoffice" (the first two said it until 2026-12-22)
        for (f in listOf(epub, page, text)) assertNull(f.name, offered(with, f))
        with.show(epub); drive(with, "office-with-epub")
        // a text file keeps its editor either way: euoffice is the OFFICE editor
        with.show(text); drive(with, "office-with-text") { frames -> assertTrue(with.commands.has(FileCommands.EDIT)); frames(50) }
        // looking, and handing over, changed no file
        for ((f, b) in before) assertEquals(f.name, b, f.readBytes().toList())
        // euoffice that will not start is said, and nothing else happens
        val gone = Win(122).apply { euoffice = { File(tmp, "not-there") } }
        offered(gone, docx)!!(); assertFalse(gone.unsaved)
    }

    @Test fun theStartScreenIsUsefulOnAFirstRun() {
        val win = Win(100)
        drive(win, "start")
        assertNull(win.source)
        assertFalse(win.modal)
    }

    @Test fun aTextFileReadsThenEditsByKeyAndEscLeavesTheEditor() {
        val f = File(tmp, "notes.txt").apply { writeText((1..300).joinToString("\n") { "line $it of the notes" }) }
        val win = Win(101)
        assertTrue(win.show(f))
        drive(win, "text") { frames ->
            val c = win.commands
            // the reading view answers the keys its buttons have
            assertTrue(c.has(FileCommands.FIND)); assertTrue(c.has(FileCommands.EDIT)); assertTrue(c.has(FileCommands.PAGE_DOWN))
            assertFalse(c.has(FileCommands.SAVE))
            assertTrue(c.run(FileCommands.PAGE_DOWN)); frames(200)
            // Ctrl+H from the reading view: into the editor
            assertTrue(c.run(FileCommands.EDIT)); frames(300)
            assertTrue(c.has(FileCommands.SAVE)); assertTrue(c.has(FileCommands.UNDO)); assertTrue(c.has(FileCommands.REPLACE)); assertTrue(c.has(FileCommands.SAVE_COPY))
            assertTrue(c.run(FileCommands.REPLACE)); frames(200)
            // Esc: the find bar first, then the editor (nothing typed: no ask), then nothing is left on top
            assertTrue(win.backs.back()); frames(100)
            assertTrue(win.backs.back()); frames(200)
            assertFalse(c.has(FileCommands.SAVE))
            assertFalse(win.backs.back())
            assertFalse(win.unsaved)
        }
        assertEquals(f.absolutePath, win.source?.path)
    }

    @Test fun aParkedDraftComesBackIntoTheEditor() {
        val f = File(tmp, "draft.md").apply { writeText("# as saved\n") }
        val src = PathSource(f)
        val base = com.eumeter.ui.files.TextEdit.mark(f.readBytes())
        Session.drafts.park(src, "text", com.eumeter.ui.files.TextEdit.draftBytes("# as saved\nand what was typed before the crash", base))
        val win = Win(102)
        assertTrue(win.show(f))
        drive(win, "draft") {
            // the editor opened by itself with the text put back: there is something to save, and it is said (the chip)
            assertTrue(win.commands.has(FileCommands.SAVE))
            assertTrue(win.unsaved)
            assertTrue(win.chips.notes.any { it.text.contains("hadn't saved") && it.action == "Discard" })
            // leaving the file with it unsaved asks first
            win.toStart()
            assertNotNull(win.discardAsk)
            assertNotNull(win.source)
            win.discard(win.discardAsk!!)
            assertNull(win.source)
        }
        assertNull(Session.drafts.load(src, "text"))                       // thrown away on purpose: not offered again
    }

    @Test fun aPictureShowsWithItsFolderAndZooms() {
        val a = png("a.png", 400, 200).apply { setLastModified(2_000_000) }
        val b = png("b.png", 3000, 1500).apply { setLastModified(1_000_000) }
        val win = Win(103)
        assertTrue(win.show(b))
        drive(win, "picture") { frames ->
            assertTrue(win.isPicture)
            assertEquals(listOf(a.absoluteFile, b.absoluteFile), win.album?.map { it.absoluteFile })   // newest first
            val ctl = win.picture
            assertTrue(ctl.atFit)                                          // larger than the window: fitted
            assertTrue(ctl.natural > 1f)
            ctl.actual(); assertEquals(100, ctl.percent)
            ctl.fit(); assertTrue(ctl.percent < 100)
            win.step(false); frames(500)                                   // to the newer one, which is smaller than the window
            assertEquals(a.absolutePath, win.source?.path)
            assertEquals(100, ctl.percent)                                 // a small picture is not blown up unasked
            win.step(false)                                                // at the folder's start: said, not silent
            assertTrue(win.chips.notes.any { it.text.contains("first picture") })
        }
    }

    @Test fun aMovingPicturePlaysPausesAndRestsWhileItsTabIsNotShown() {
        val gif = TestGif.write(File(tmp, "moving.gif"), listOf(0xD4860A, 0x2A241F, 0x3A7CA5, 0x6B8E23), delayMs = 60)
        val win = Win(109)
        assertTrue(win.show(gif))
        val was = Session.current
        try {
            drive(win, "moving-picture") { frames ->
                val ctl = win.picture
                fun until(what: String, ok: () -> Boolean) { var n = 0; while (!ok() && n++ < 80) frames(50); assertTrue(what, ok()) }
                until("it is known to move") { ctl.animated }
                assertTrue(ctl.playing)                                    // plays by default
                val seen = HashSet<Int>()
                until("every frame comes round") { seen += ctl.frame; seen.size == 4 }
                // Pause holds the frame it is on
                ctl.togglePlaying(); assertFalse(ctl.playing)
                frames(150)
                val held = ctl.frame
                frames(400); assertEquals(held, ctl.frame)
                ctl.togglePlaying()
                until("it runs again") { ctl.frame != held }
                // another tab is the one shown: this one's picture stops where it is, with nothing running
                Session.current = Win(110)
                frames(150)
                val hidden = ctl.frame
                frames(400); assertEquals(hidden, ctl.frame)
                assertTrue(ctl.playing)                                    // not paused: resting
                Session.current = win
                until("shown again, it goes on") { ctl.frame != hidden }
            }
        } finally { Session.current = was }
        // a still picture offers no Pause
        val still = Win(111).also { assertTrue(it.show(png("still.png", 300, 200))) }
        drive(still, "still-picture") { assertFalse(still.picture.animated) }
    }

    @Test fun aDamagedPdfGetsItsReasonAndNoDeadKeys() {
        val f = File(tmp, "paper.pdf").apply { writeText("%PDF-1.4 nothing real") }
        val win = Win(104)
        assertTrue(win.show(f))
        drive(win, "pdf-damaged") { frames ->
            frames(1500)
            // nothing was opened: Find, Go to page and the ⋮'s PDF entries answer nothing (and so aren't offered)
            assertFalse(win.commands.has(FileCommands.FIND))
            assertFalse(win.pdf?.ready == true)
            assertFalse(win.moreFor(win.source!!, com.eumeter.ui.files.FileKind.PDF).any { it.first.startsWith("Go to page") })
        }
    }

    @Test fun aPdfShowsItsPagesAndAnswersItsKeys() {
        org.junit.Assume.assumeTrue("poppler-utils isn't installed on this machine", PopplerRun.has(PopplerCmd.INFO) && PopplerRun.has(PopplerCmd.RENDER) && PopplerRun.has(PopplerCmd.TEXT))
        val f = File(tmp, "report.pdf").apply { writeBytes(tinyPdf("First page", "Second amber page", "Third page", "Fourth amber page, amber again")) }
        val win = Win(106)
        assertTrue(win.show(f))
        fun until(frames: (Long) -> Unit, what: String, ok: () -> Boolean) { var n = 0; while (!ok() && n++ < 100) frames(100); assertTrue(what, ok()) }
        drive(win, "pdf") { frames ->
            until(frames, "the PDF opened") { win.pdf?.ready == true }
            val pdf = win.pdf!!
            assertEquals(4, pdf.count); assertEquals(0, pdf.page)
            assertTrue(win.commands.has(FileCommands.FIND))
            assertEquals(PdfZoom.Mode.WIDTH, pdf.mode)                     // opens as wide as the window
            val fitted = pdf.shownPercent
            assertTrue(fitted > 100f)                                      // (a letter page in a 1000-pixel window)
            // the keys' acts: pages, sizes
            pdf.next(); until(frames, "Next went to page 2") { pdf.page == 1 }
            pdf.toPage(3); until(frames, "Go to page 4") { pdf.page == 3 }
            pdf.next(); assertTrue(win.chips.notes.any { it.text.contains("last page") })                // the end is said, not silent
            pdf.first(); until(frames, "Home") { pdf.page == 0 }
            pdf.fitPage(); until(frames, "Whole page is smaller than Fit width") { pdf.shownPercent < fitted }
            pdf.screen(forward = true); until(frames, "Page Down, whole page: the next page") { pdf.page == 1 }
            pdf.actual(); until(frames, "100%") { Math.round(pdf.shownPercent) == 100 }
            pdf.zoomIn(); until(frames, "Larger") { Math.round(pdf.shownPercent) == 110 }
            assertEquals(1, pdf.page)                                      // a change of size keeps the page
            pdf.fitWidth(); frames(300)
            // find, across the document: from the page being read, round the end
            pdf.openFind(); assertTrue(pdf.findOpen)
            pdf.find("amber"); until(frames, "find counted every page") { pdf.scanned == 4 && pdf.current >= 0 }
            assertEquals(3, pdf.hits.total)
            assertEquals("1 of 3 · page 2", pdf.findLabel); assertEquals(1, pdf.page)
            pdf.step(forward = true); until(frames, "Next match is on page 4") { pdf.page == 3 }
            assertEquals("2 of 3 · page 4", pdf.findLabel)
            pdf.step(forward = true); pdf.step(forward = true); until(frames, "round to the first") { pdf.page == 1 }
            pdf.find("zebra"); until(frames, "not found is said") { pdf.findLabel == "Not found" }
            assertTrue(win.backs.back()); frames(100); assertFalse(pdf.findOpen)                         // Esc closes find
            // the ⋮ offers what the bar does, in words
            val more = win.moreFor(win.source!!, com.eumeter.ui.files.FileKind.PDF).map { it.first }
            assertTrue(more.any { it.startsWith("Go to page…") } && more.contains("Info") && more.any { it.startsWith("Annotate") } && more.none { it.contains("Larger text") })
            pdf.showInfo(); assertTrue(win.info!!.second.any { it.first == "Pages" && it.second == "4" }); win.info = null
            pdf.goAsk = true; assertTrue(win.modal); frames(200); pdf.goAsk = false
            pdf.toPage(2); until(frames, "page 3 for the shot") { pdf.page == 2 }
            frames(800)
        }
        // the page left on is remembered for the next time
        Thread.sleep(300)
        assertEquals(2L, Session.resume.load(win.source!!, "pdf-page"))
    }

    /**
     * eubrowser's reader (Jim, 2026-12-24): offered on a PDF where eubrowser is on the computer, in the bar and in the
     * ⋮, and nowhere without it; pressed, the very file is handed over and euview goes on showing it. eubrowser is
     * stood in for by a made-up program file and a hand-over that writes down what it was given. Pictures:
     * build/shots/pdf-reader-with.png, pdf-reader-alone.png.
     */
    @Test fun eubrowsersReaderIsOfferedOnAPdfOnlyWhereEubrowserIs() {
        org.junit.Assume.assumeTrue("poppler-utils isn't installed on this machine", PopplerRun.has(PopplerCmd.INFO) && PopplerRun.has(PopplerCmd.RENDER) && PopplerRun.has(PopplerCmd.TEXT))
        val bytes = tinyPdf("A made-up lease", "Signed below")
        val f = File(tmp, "lease.pdf").apply { writeBytes(bytes) }
        val stand = File(tmp, "eubrowser-stand-in").apply { writeText("#!/bin/sh\n"); setExecutable(true) }
        fun until(frames: (Long) -> Unit, what: String, ok: () -> Boolean) { var n = 0; while (!ok() && n++ < 100) frames(100); assertTrue(what, ok()) }
        fun words(w: Win) = w.moreFor(w.source!!, com.eumeter.ui.files.FileKind.PDF).map { it.first }

        val alone = Win(130).apply { eubrowser = { null } }
        assertTrue(alone.show(f))
        drive(alone, "pdf-reader-alone") { frames ->
            until(frames, "the PDF opened") { alone.pdf?.ready == true }
            assertTrue("nothing of eubrowser is offered without it", words(alone).none { it.contains("eubrowser") })
        }

        val handed = java.util.concurrent.CopyOnWriteArrayList<Pair<File, File>>()
        val with = Win(131).apply { eubrowser = { stand }; toBrowserReader = { file, bin -> handed += file to bin; BrowserReader.How.DOOR } }
        assertTrue(with.show(f))
        drive(with, "pdf-reader-with") { frames ->
            until(frames, "the PDF opened") { with.pdf?.ready == true }
            val offer = with.moreFor(with.source!!, com.eumeter.ui.files.FileKind.PDF).single { it.first == "Open in eubrowser's reader" }
            offer.second()
            until(frames, "handed over") { handed.isNotEmpty() }
            assertEquals(listOf(f to stand), handed.toList())
            // euview goes on showing it, and says nothing when there is nothing to say
            assertTrue(with.pdf?.ready == true && with.source?.file == f)
            assertTrue(with.chips.notes.none { it.text.contains("eubrowser") })
        }
        // eubrowser that would not open it is said, with the way on
        val refused = Win(132).apply { eubrowser = { stand }; toBrowserReader = { _, _ -> BrowserReader.How.FAILED } }
        assertTrue(refused.show(f))
        drive(refused, "pdf-reader-refused") { frames ->
            until(frames, "the PDF opened") { refused.pdf?.ready == true }
            refused.openInBrowserReader(refused.source!!)
            until(frames, "said") { refused.chips.notes.any { it.text.contains("eubrowser didn't open lease.pdf") } }
        }
        // a text file is never offered it, with eubrowser there
        val text = File(tmp, "notes for the reader.txt").apply { writeText("made up") }
        val other = Win(133).apply { eubrowser = { stand } }
        assertTrue(other.show(text))
        assertTrue(other.moreFor(other.source!!, com.eumeter.ui.files.FileKind.TEXT).none { it.first.contains("eubrowser") })
        assertEquals("handing over changed nothing in the file", bytes.toList(), f.readBytes().toList())
    }

    @Test fun aPdfIsAnnotatedWithTheMouseSavedInItselfAndTakenBack() {
        org.junit.Assume.assumeTrue("poppler-utils isn't installed on this machine", PopplerRun.has(PopplerCmd.INFO) && PopplerRun.has(PopplerCmd.RENDER) && PopplerRun.has(PopplerCmd.TEXT))
        val before = tinyPdf("First page of it", "Second page")
        val f = File(tmp, "marked.pdf").apply { writeBytes(before) }
        val win = Win(107)
        assertTrue(win.show(f))
        fun until(frames: (Long) -> Unit, what: String, ok: () -> Boolean) { var n = 0; while (!ok() && n++ < 100) frames(100); assertTrue(what, ok()) }
        fun at(x: Float, y: Float) = androidx.compose.ui.geometry.Offset(x, y)
        drive(win, "pdf-annotate") { frames ->
            until(frames, "the PDF opened") { win.pdf?.ready == true }
            val pdf = win.pdf!!; val a = pdf.annotations
            frames(1200)
            assertFalse(win.unsaved); assertFalse(win.commands.has(FileCommands.SAVE))
            a.toggle(); a.take(PdfAnnotations.Tool.HIGHLIGHT); frames(600)
            // where the page stands in the window: as wide as it, under the header; the words are at 72,~690..715 points from the foot
            val k = pdf.shownPercent / 100f * 96f / 72f
            val left = (1000 - 612 * k) / 2
            val words = kotlinx.coroutines.runBlocking { pdf.doc!!.words(0) }
            fun y(points: Float): Float { var top = 0f; java.awt.EventQueue.invokeAndWait { top = pdf.pageTop }; return top + points * k }
            val mid = (words[0].y0 + words[0].y1) / 2
            mouse(frames, listOf(at(left + (words[0].x0 + 4) * k, y(mid)), at(left + 200 * k, y(mid)), at(left + (words[1].x0 + 8) * k, y(mid))))
            val h = a.changes.marks.single() as PdfMark.Highlight
            assertEquals(words[0].x0, h.lines.single().x0, 0.1f); assertEquals(words[1].x1, h.lines.single().x1, 0.1f)      // whole words, one box for the line
            assertTrue(win.unsaved); assertTrue(win.commands.has(FileCommands.SAVE))
            a.take(PdfAnnotations.Tool.DRAW); frames(100)
            val was = pdf.list.firstVisibleItemScrollOffset
            mouse(frames, listOf(at(left + 100 * k, y(200f)), at(left + 150 * k, y(260f)), at(left + 200 * k, y(200f)), at(left + 250 * k, y(260f))))
            assertTrue(a.changes.marks.last() is PdfMark.Ink); assertEquals("a tool in hand doesn't drag the page", was, pdf.list.firstVisibleItemScrollOffset)
            win.commands.run(FileCommands.UNDO); assertEquals(1, a.changes.marks.size)
            win.commands.run(FileCommands.REDO); assertEquals(2, a.changes.marks.size)
            // words: typed, and Esc puts them down
            a.take(PdfAnnotations.Tool.TEXT); frames(100)
            mouse(frames, listOf(at(left + 300 * k, y(230f))))
            assertTrue(a.typing != null); a.typing!!.text = "A note\nこんにちは"; frames(200)
            assertTrue(win.backs.back()); frames(100); assertEquals(3, a.changes.marks.size)
            // a picture, moved by hand
            val pic = png("stamp.png", 200, 100).readBytes()
            kotlinx.coroutines.runBlocking { a.putPicture(pdf.doc!!, 0, "stamp.png", pic) }
            a.take(PdfAnnotations.Tool.HIGHLIGHT); a.take(PdfAnnotations.Tool.HIGHLIGHT); assertNull(a.tool); frames(1200)
            // parked while unsaved: the file opened elsewhere would find them
            assertTrue(Session.drafts.load(win.source!!, "pdfmarks") != null)
            File(shots, "pdf-annotate-before.png").writeBytes(on!!.render(System.nanoTime()).encodeToData(EncodedImageFormat.PNG)!!.bytes)
            win.commands.run(FileCommands.SAVE)
            until(frames, "saved, and the file opened again") { !a.saving && !win.unsaved && pdf.ready && a.changes.isEmpty && f.length() > before.size }
            assertTrue(win.chips.notes.any { it.text.contains("are in marked.pdf itself") })
            frames(1200)
            assertNull(Session.drafts.load(win.source!!, "pdfmarks"))
            assertTrue("the file as it was, with the annotations after it", f.readBytes().copyOf(before.size).contentEquals(before))
            val held = PdfMarkWriter.held(f, pdf.doc!!.info, null)
            assertEquals(listOf("FreeText", "Highlight", "Ink", "Stamp"), held.map { it.kind }.sorted())
            // one the file holds is taken off, and the rest stay
            a.take(PdfAnnotations.Tool.REMOVE); until(frames, "what the file holds is read") { a.held?.size == 4 }
            a.removeAt(0, held.first { it.kind == "Ink" }.box.let { (it.x0 + it.x1) / 2 }, 230f)
            assertEquals(1, a.changes.removed.size)
            a.save(); until(frames, "saved again") { !a.saving && !win.unsaved && pdf.ready && a.changes.isEmpty }
            assertEquals(listOf("FreeText", "Highlight", "Stamp"), PdfMarkWriter.held(f, pdf.doc!!.info, null).map { it.kind }.sorted())
            frames(1200)
        }
    }

    /** A short film made here by the system's GStreamer (blue, 160 x 120, pixels twice as wide as high); null where it can't. */
    private fun film(name: String, seconds: Int): File? {
        val f = File(tmp, name)
        val ok = runCatching { ProcessBuilder("gst-launch-1.0", "-q", "videotestsrc", "num-buffers=${seconds * 10}", "pattern=blue", "!", "video/x-raw,width=160,height=120,framerate=10/1,pixel-aspect-ratio=2/1", "!", "vp8enc", "!", "webmmux", "!", "filesink", "location=${f.path}")
            .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor() == 0 }.getOrDefault(false)
        return f.takeIf { ok && it.length() > 1000 }
    }

    private fun silence(name: String, seconds: Int) = File(tmp, name).also { f ->
        val n = 8000 * seconds
        javax.sound.sampled.AudioSystem.write(javax.sound.sampled.AudioInputStream(java.io.ByteArrayInputStream(ByteArray(n) { -128 }), javax.sound.sampled.AudioFormat(8000f, 8, 1, false, false), n.toLong()), javax.sound.sampled.AudioFileFormat.Type.WAVE, f)
    }

    @Test fun aFilmPlaysIsSkippedAndGoesOnToTheNext() {
        org.junit.Assume.assumeTrue("VLC's engine isn't installed on this machine", Vlc.engine() != null)
        val a = film("part 2.webm", 4); val b = film("part 10.webm", 4)
        org.junit.Assume.assumeTrue("no GStreamer here to make a film with", a != null && b != null)
        val win = Win(108)
        assertTrue(win.show(a!!))
        fun until(frames: (Long) -> Unit, what: String, ok: () -> Boolean) { var n = 0; while (!ok() && n++ < 100) frames(100); assertTrue(what, ok()) }
        drive(win, "film") { frames ->
            until(frames, "it plays as it opens") { win.play?.state == Vlc.State.PLAYING && win.play?.picture != null && win.play!!.length > 3000 }
            val p = win.play!!
            assertEquals(160, p.picture!!.width); until(frames, "its wide pixels are known") { p.player!!.pixel == 2f }
            frames(300)
            val px = org.jetbrains.skia.Bitmap.makeFromImage(on!!.render(System.nanoTime()))
            assertEquals("the picture is blue", 0x0000FF, px.getColor(500, 300) and 0xFFFFFF)
            assertEquals("as wide as its pixels make it", 0x0000FF, px.getColor(40, 300) and 0xFFFFFF)
            p.toggle(); until(frames, "paused") { p.state == Vlc.State.PAUSED }
            val was = p.at; frames(500); assertEquals(was, p.at)
            p.to(1000); until(frames, "put at a second") { kotlin.math.abs(p.at - 1000) < 150 }
            assertEquals(listOf("part 2.webm", "part 10.webm"), win.album!!.map { it.name })                     // as people number them
            p.atTheEnd(com.eumeter.ui.files.PlayerLogic.WhenEnded.NEXT); p.pace(2f); p.toggle()
            until(frames, "played out, on to the next") { win.source!!.name == "part 10.webm" }
            until(frames, "which plays") { win.play !== p && win.play?.state == Vlc.State.PLAYING && win.play?.picture != null }
            assertNull(p.player)
            val q = win.play!!
            q.atTheEnd(com.eumeter.ui.files.PlayerLogic.WhenEnded.STOP); q.to(q.length); until(frames, "the last one stops") { q.state == Vlc.State.ENDED && !q.playing }
            q.toggle(); until(frames, "and plays again from its start") { q.state == Vlc.State.PLAYING && q.at < 2000 }
            frames(200)
        }
    }

    @Test fun aSoundGoesOnFromWhereItWasLeftAndABrokenOneIsSaid() {
        org.junit.Assume.assumeTrue("VLC's engine isn't installed on this machine", Vlc.engine() != null)
        val f = silence("long.wav", 90)
        fun until(frames: (Long) -> Unit, what: String, ok: () -> Boolean) { var n = 0; while (!ok() && n++ < 100) frames(100); assertTrue(what, ok()) }
        val win = Win(109); assertTrue(win.show(f))
        drive(win, "sound") { frames ->
            until(frames, "it plays") { win.play?.state == Vlc.State.PLAYING && win.play!!.length in 89_000L..91_000L }
            win.play!!.to(40_000); until(frames, "at 40 s") { win.play!!.at in 40_000L..42_000L }
        }
        Thread.sleep(1500)                                                                                       // (the window's thread ends the player, and keeps its place)
        assertTrue((Session.resume.load(win.source!!, "media-ms") ?: 0L) in 40_000L..44_000L)
        val again = Win(110); assertTrue(again.show(f))
        drive(again, "sound-again") { frames -> until(frames, "goes on from there") { (again.play?.at ?: 0L) in 39_000L..60_000L && again.play?.resumed != null } }
        val bad = File(tmp, "bad.mp3").apply { writeText("not a sound at all") }
        val third = Win(111); assertTrue(third.show(bad))
        drive(third, "sound-bad") { frames -> frames(2500) }                                                     // (what it says is in the picture: nothing hangs, nothing throws)
    }

    @Test fun aFileThatIsGoneIsSaidAndTheWindowStays() {
        val win = Win(105)
        assertFalse(win.show(File(tmp, "never-was.txt")))
        assertNull(win.source)
        assertTrue(win.chips.notes.single().text.contains("no longer where it was"))
        assertFalse(win.show(tmp))
        assertTrue(win.chips.notes.last().text.contains("is a folder"))
    }

    @Test fun picturesDecodeTurnedAsTheCameraSays() {
        val img = java.awt.image.BufferedImage(40, 20, java.awt.image.BufferedImage.TYPE_INT_RGB)
        val os = java.io.ByteArrayOutputStream(); javax.imageio.ImageIO.write(img, "jpg", os)
        val plain = DeskImages.decodeFull(os.toByteArray())!!
        assertEquals(40 to 20, plain.bitmap.width to plain.bitmap.height)
        val turned = DeskImages.decodeFull(Exif.turn(os.toByteArray(), clockwise = true))!!
        assertEquals(20 to 40, turned.bitmap.width to turned.bitmap.height)
        assertEquals(20 to 40, turned.fullWidth to turned.fullHeight)
        // a PNG is turned by its pixels, written without loss
        val p = PathSource(png("turn.png", 60, 30))
        val out = DeskImages.decodeFull(DeskImages.turn(p, clockwise = false))!!
        assertEquals(30 to 60, out.bitmap.width to out.bitmap.height)
        // a drawing
        val svg = DeskImages.decodeFull("<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 20 10\"><rect width=\"20\" height=\"10\" fill=\"#d4860a\"/></svg>".toByteArray())!!
        assertEquals(20 to 10, svg.fullWidth to svg.fullHeight)
        assertTrue(svg.bitmap.width >= 1024)
        assertNull(DeskImages.decodeFull("not a picture at all".toByteArray()))
        assertTrue(runCatching { DeskImages.turn(PathSource(File(tmp, "x.gif").apply { writeText("GIF89a") }), true) }.exceptionOrNull()!!.message!!.contains("JPEG and PNG"))
        assertTrue(DeskImages.info(p).any { it.first == "Dimensions" && it.second.startsWith("60 × 30") })
    }
}
