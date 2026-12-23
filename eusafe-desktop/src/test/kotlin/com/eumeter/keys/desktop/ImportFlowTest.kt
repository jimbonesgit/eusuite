package com.eumeter.keys.desktop

import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import com.eumeter.keys.core.Imports
import com.eumeter.keys.core.RecoverySheet
import com.eumeter.keys.core.VaultSession
import com.eumeter.keys.ui.LockModel
import com.eumeter.keys.ui.LockPlatform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * BRINGING ANOTHER MANAGER'S FILE IN, THROUGH THE MODEL AND THE PAGE BOTH APPS SHARE (docs/EUSAFE.md §14.6):
 * the look before the yes, the yes, the undo, the same file again, and the file that is deleted only when the
 * person says so; and the recovery sheet as offered and as it is drawn for the printer. The pages are drawn off
 * screen (kept as pictures with -Peusafe.shots=<dir>). The files are the made-up fixtures of eusafe-core.
 */
class ImportFlowTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun waitFor(what: String, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + 20_000
        while (!cond()) { check(System.currentTimeMillis() < until) { stuck("timed out waiting for $what") }; Thread.sleep(20) }
    }

    private val fixtures = File("../eusafe-core/src/test/resources/fixtures/imports").absoluteFile
    private lateinit var phone: PhoneFlowTest.FakePhone

    private fun opened(name: String): LockModel {
        phone = PhoneFlowTest.FakePhone(tmp.newFolder("$name-config"), tmp.newFolder("$name-data")).also { it.hasFinger = false }
        val m = LockModel(phone, CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start() }
        waitFor("welcome") { m.screen == LockModel.Screen.Welcome }
        m.begin(null)
        m.startVault((m.screen as LockModel.Screen.Start).phrase, "271828".toCharArray(), finger = false)
        waitFor("open") { m.screen == LockModel.Screen.Open }
        m.wordsWritten(m.wordsOf(kotlinx.coroutines.runBlocking { m.fresh("271828".toCharArray()) }!!))
        waitFor("words") { m.record!!.wordsKept }
        return m
    }

    /** "Choose" a copy of a fixture, as the file chooser would: the platform knows where it lies and can delete it. */
    private fun choose(m: LockModel, fixture: String, deletes: MutableList<String>? = null): File {
        val f = File(tmp.newFolder(), "Downloads export of mine").also { File(fixtures, fixture).copyTo(it) }
        phone.picked = LockPlatform.PickedFile(f.path) { deletes?.add(f.path); if (f.delete()) null else "it would not go" }
        m.cancelImport(); m.notice = null
        m.readImport(f.name) { f.inputStream() }
        waitFor("read") { !m.busy && (m.importPreview != null || m.notice != null) }
        return f
    }

    private val dir = System.getProperty("eusafe.shots")?.let(::File)?.also { it.mkdirs() }
    private fun draw(name: String, taps: List<Offset> = emptyList(), w: Int = 720, h: Int = 2400, content: @Composable () -> Unit): ByteArray {
        val scene = ImageComposeScene(w, h, Density(2f)) {
            com.eumeter.keys.ui.EuLockTheme { androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) { content() } }
        }
        try {
            var t = 0L
            scene.render(t); t += 100_000_000; scene.render(t)
            for (tap in taps) {
                val at = Offset(tap.x * 2, tap.y * 2)
                scene.sendPointerEvent(PointerEventType.Press, at); scene.sendPointerEvent(PointerEventType.Release, at)
                repeat(6) { t += 100_000_000; scene.render(t) }
            }
            t += 100_000_000
            return scene.render(t).encodeToData(EncodedImageFormat.PNG)!!.bytes.also { if (dir != null) File(dir, "import-$name.png").writeBytes(it) }
        } finally { scene.close() }
    }

    @Test fun aFileIsLookedAtBroughtInUndoneBroughtBackAndDeletedOnlyWhenAsked() {
        val m = opened("flow")
        val deletes = mutableListOf<String>()
        val file = choose(m, "1password.1pux", deletes)
        // THE LOOK: told for what it is from its bytes (its name says nothing), and nothing written
        val look = m.importPreview!!
        assertEquals("1Password", look.source)
        assertEquals(look.items.size, m.importPlan.size)
        assertTrue(m.importPlan.all { it.doing == VaultSession.Doing.NEW })
        assertEquals("looking wrote nothing", 0, m.vault.entries.size)
        draw("1-look") { com.eumeter.keys.ui.ImportPage(m, back = {}) }

        // THE YES
        m.runImport()
        waitFor("in") { m.lastImport != null && !m.busy }
        val n = look.items.size
        assertEquals(n, m.vault.entries.size)
        assertEquals(look.items.count { it.deleted }, m.vault.bin.size)
        assertEquals(look.items.count { it.marks?.archived == true && !it.deleted }, m.vault.archived.size)
        val done = m.lastImport!!
        assertEquals(n, done.report.added); assertNotNull(done.report.id)
        // the file still lies there, the page says where, and nothing deleted it
        assertEquals(file.path, done.file!!.where)
        assertTrue("the export is never deleted unasked", file.isFile && deletes.isEmpty())
        draw("2-done") { com.eumeter.keys.ui.ImportPage(m, back = {}) }

        // THE SAME FILE AGAIN: nothing to do, and the page says so
        m.readImport("again") { file.inputStream() }
        waitFor("read again") { m.importPreview != null && !m.busy }
        assertTrue(m.importPlan.all { it.doing == VaultSession.Doing.SAME })
        draw("3-again") { com.eumeter.keys.ui.ImportPage(m, back = {}) }
        m.cancelImport()

        // UNDO, as a whole
        val id = done.report.id!!
        m.undoImport(id)
        waitFor("undone") { !m.busy && m.vault.live.isEmpty() }
        assertEquals("nothing is erased: it is all in Deleted", n, m.vault.bin.size)
        assertEquals(0, Imports.of(m.vault).single().standing)

        // BROUGHT BACK by the same file
        m.readImport("back") { file.inputStream() }
        waitFor("read back") { m.importPreview != null && !m.busy }
        assertTrue(m.importPlan.all { it.doing == VaultSession.Doing.NEWER && !it.overEdit })
        m.runImport()
        waitFor("back") { m.lastImport?.report?.updated == n && !m.busy }
        assertEquals(look.items.count { it.deleted }, m.vault.bin.size)
        assertEquals(2, Imports.of(m.vault).size)
        draw("4-earlier") { com.eumeter.keys.ui.ImportPage(m, back = {}) }

        // THE FILE: deleted when the person says so, and only then
        assertTrue(file.isFile && deletes.isEmpty())
        m.deleteImportFile()
        waitFor("deleted") { m.lastImport?.fileGone == true }
        assertFalse(file.exists()); assertEquals(listOf(file.path), deletes)
        draw("5-file-gone") { com.eumeter.keys.ui.ImportPage(m, back = {}) }
    }

    @Test fun twoManagersFilesMeetAndWhatIsNotReadIsSaidInWords() {
        val m = opened("two")
        choose(m, "bitwarden.json"); m.runImport(); waitFor("first") { m.lastImport != null && !m.busy }
        val had = m.vault.entries.size
        // the person changes one here; the same login then arrives from a browser's file
        choose(m, "chrome.csv")
        val plan = m.importPlan
        assertTrue("the browser's file has rows", plan.isNotEmpty())
        println("[imports] a browser's file after Bitwarden's: " + plan.groupingBy { it.doing }.eachCount())
        assertEquals("every row is one of: new, already here, kept beside", plan.size,
            plan.count { it.doing == VaultSession.Doing.NEW || it.doing == VaultSession.Doing.TWIN || it.doing == VaultSession.Doing.BESIDE })
        draw("6-second-manager") { com.eumeter.keys.ui.ImportPage(m, back = {}) }
        m.runImport(); waitFor("second") { m.lastImport?.source?.contains("Chrom") == true && !m.busy }
        assertEquals(had + plan.count { it.doing != VaultSession.Doing.TWIN }, m.vault.entries.size)
        assertEquals(2, Imports.of(m.vault).size)

        // what eusafe does not open is refused in words that say what to do, and nothing is offered
        for ((fixture, word) in listOf("bitwarden-password-protected.json" to "Bitwarden", "bitwarden-account-encrypted.json" to "account")) {
            choose(m, fixture)
            assertNull(m.importPreview)
            assertTrue("${m.notice}", m.noticeStays && m.notice!!.contains(word))
        }
        m.notice = null
        val kdbx = File(tmp.newFolder(), "Passwords.kdbx").also { it.writeBytes(byteArrayOf(0x03, 0xd9.toByte(), 0xa2.toByte(), 0x9a.toByte(), 0x67, 0xfb.toByte(), 0x4b, 0xb5.toByte()) + ByteArray(300)) }
        m.readImport(kdbx.name) { kdbx.inputStream() }
        waitFor("refused") { m.notice != null }
        assertTrue("${m.notice}", m.notice!!.contains("KeePass") && m.notice!!.contains("XML"))
        draw("7-refused") { com.eumeter.keys.ui.ImportPage(m, back = {}) }
    }

    /** The sheet as it is offered (behind the words), what it is given, and the page as the printer gets it. */
    @Test fun theRecoverySheetIsOfferedWhereTheWordsAreAndDrawnPlain() {
        val m = opened("sheet")
        val words = m.wordsOf(kotlinx.coroutines.runBlocking { m.fresh("271828".toCharArray()) }!!).words()
        phone.printer = true
        draw("8-sheet-offer", h = 2600) { com.eumeter.keys.ui.Page("Write them down") { com.eumeter.keys.ui.WordGrid(words); com.eumeter.keys.ui.SheetOffer(m, words, startOpen = true) } }
        // Print… is pressed: the platform is handed the sheet with these words, today's date, this vault
        val before = phone.printed.size
        // (the button sits under the hint; found by trying a column of taps down the card)
        for (y in 300..1200 step 12) { if (phone.printed.size > before) break; draw("tap", taps = listOf(Offset(180f, y.toFloat())), h = 2600) { com.eumeter.keys.ui.Page("Write them down") { com.eumeter.keys.ui.SheetOffer(m, words, startOpen = true) } } }
        assertTrue("Print… hands the sheet to the platform", phone.printed.size > before)
        val sheet = phone.printed.last()
        assertEquals(words, sheet.words); assertEquals(m.record!!.keyId, sheet.keyId)
        // closed until asked for, and nothing printed or written by drawing it
        val n = phone.printed.size
        draw("9-sheet-closed") { com.eumeter.keys.ui.Page("Write them down") { com.eumeter.keys.ui.SheetOffer(m, words) } }
        assertEquals(n, phone.printed.size)

        // THE PAGE FOR THE PRINTER: black on white only, inside A4's text area, the same blocks as the PDF
        val scale = 3
        val img = java.awt.image.BufferedImage(595 * scale, 842 * scale, java.awt.image.BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics(); g.color = java.awt.Color.WHITE; g.fillRect(0, 0, img.width, img.height)
        g.scale(scale.toDouble(), scale.toDouble())
        val job = java.awt.print.PageFormat().also { pf -> pf.paper = java.awt.print.Paper().apply { setSize(595.0, 842.0); setImageableArea(56.0, 56.0, 483.0, 730.0) } }
        assertEquals(java.awt.print.Printable.PAGE_EXISTS, SheetPrint.printable(RecoverySheet(words, "2026-12-15", sheet.keyId, "~/Sync/eumeter", "computer")).print(g, job, 0))
        assertEquals(java.awt.print.Printable.NO_SUCH_PAGE, SheetPrint.printable(sheet).print(g, job, 1))
        g.dispose()
        dir?.let { javax.imageio.ImageIO.write(img, "png", File(it, "import-sheet-printed.png")) }
        var ink = 0; var lowest = 0; var coloured = 0; var outside = 0
        for (y in 0 until img.height) for (x in 0 until img.width) {
            val p = img.getRGB(x, y); val r = p shr 16 and 255; val gr = p shr 8 and 255; val b = p and 255
            if (r < 250 || gr < 250 || b < 250) {
                ink++; lowest = maxOf(lowest, y)
                if (maxOf(r, gr, b) - minOf(r, gr, b) > 8) coloured++
                if (x < 55 * scale || x > (56 + 484) * scale || y < 55 * scale) outside++
            }
        }
        assertTrue("something is drawn ($ink)", ink > 20_000)
        assertEquals("black, white and the greys between: no colour", 0, coloured)
        assertEquals("nothing outside the margins", 0, outside)
        assertTrue("it fits the page (lowest ink at ${lowest / scale} of 842)", lowest / scale < 56 + 730)
        // the same with a folder as long as a path gets: still one page
        val long = java.awt.image.BufferedImage(595, 842, java.awt.image.BufferedImage.TYPE_INT_RGB)
        val tall = SheetPrint.draw(long.createGraphics(), RecoverySheet(words, "2026-12-15", sheet.keyId, "/home/someone/" + "a-long-folder-name/".repeat(12) + "eumeter", "computer"))
        assertTrue("a long folder still fits ($tall of 730)", tall < 730)
    }
}
