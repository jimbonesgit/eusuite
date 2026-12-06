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

    private fun drive(win: Win, shot: String, act: (frames: (Long) -> Unit) -> Unit = {}) {
        val scene = ImageComposeScene(width = 1000, height = 700, density = Density(1f)) {
            com.eumeter.look.EuFamily(dark = true) { WinContent(win) }
        }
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
            // the ⋮ offers what the bar does, in words; nothing about annotating
            val more = win.moreFor(win.source!!, com.eumeter.ui.files.FileKind.PDF).map { it.first }
            assertTrue(more.any { it.startsWith("Go to page…") } && more.contains("Info") && more.none { it.contains("Annot") } && more.none { it.contains("Larger text") })
            pdf.showInfo(); assertTrue(win.info!!.second.any { it.first == "Pages" && it.second == "4" }); win.info = null
            pdf.goAsk = true; assertTrue(win.modal); frames(200); pdf.goAsk = false
            pdf.toPage(2); until(frames, "page 3 for the shot") { pdf.page == 2 }
            frames(800)
        }
        // the page left on is remembered for the next time
        Thread.sleep(300)
        assertEquals(2L, Session.resume.load(win.source!!, "pdf-page"))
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
