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
        fun frames(ms: Long) {
            val end = System.currentTimeMillis() + ms
            while (System.currentTimeMillis() < end) { scene.render((System.currentTimeMillis() - t0) * 1_000_000L); Thread.sleep(8) }
        }
        try {
            frames(700)
            act(::frames)
            frames(300)
            File(shots, "$shot.png").writeBytes(scene.render((System.currentTimeMillis() - t0 + 1) * 1_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes)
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

    @Test fun aPdfGetsThePlainSentence() {
        val f = File(tmp, "paper.pdf").apply { writeText("%PDF-1.4 nothing real") }
        val win = Win(104)
        assertTrue(win.show(f))
        drive(win, "pdf")
        assertFalse(win.commands.has(FileCommands.FIND))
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
