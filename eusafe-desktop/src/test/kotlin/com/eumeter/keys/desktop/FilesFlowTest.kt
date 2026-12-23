package com.eumeter.keys.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.core.VaultSession
import com.eumeter.keys.ui.LockModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

/**
 * FILES KEPT WITH ENTRIES, THROUGH THE MODEL AND THE PAGE BOTH APPS SHARE, on the real desktop platform
 * (docs/EUSAFE.md §14.8; temporary folders, and a stand-in for the desktop's opener so that no program is
 * started): a file is added, opened, saved as a copy, replaced, removed, put back and erased; an opened file
 * lies in a folder for this account only and IS GONE when the vault locks, when eusafe quits and when it next
 * starts; a file whose contents have not come says so and opens nothing; the export with its files comes back
 * in on another computer. The entry's page is drawn off screen (kept as pictures with -Peusafe.shots=<dir>).
 */
class FilesFlowTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun waitFor(what: String, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + 20_000
        while (!cond()) { check(System.currentTimeMillis() < until) { stuck("timed out waiting for $what") }; Thread.sleep(20) }
    }

    /** What the desktop's opener was handed: the file, what it held and who could read it, at that moment. */
    private class Handed(val file: File, val bytes: ByteArray, val perms: String, val dirPerms: String)
    private val handed = ArrayList<Handed>()
    private var refuse: String? = null

    private class Home(val config: File, val data: File, val sync: File, val open: File)
    private fun home(name: String, sync: File = tmp.newFolder("$name-sync")) = Home(tmp.newFolder("$name-config"), tmp.newFolder("$name-data"), sync, File(tmp.newFolder("$name-run"), "eusafe/open"))

    private fun platform(h: Home) = DesktopPlatform(h.config, h.data, OpenedFiles(h.open)) { f ->
        refuse ?: run {
            fun perms(x: File) = PosixFilePermissions.toString(Files.getPosixFilePermissions(x.toPath()))
            handed += Handed(f, f.readBytes(), perms(f), perms(f.parentFile)); null
        }
    }

    private fun model(h: Home) = LockModel(platform(h), CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start() }

    private fun opened(h: Home): Pair<LockModel, String> {
        val m = model(h)
        waitFor("welcome") { m.screen == LockModel.Screen.Welcome }
        m.begin(null)
        val phrase = (m.screen as LockModel.Screen.Start).phrase
        val words = phrase.words().joinToString(" ")
        m.establish(phrase, h.sync.path, "~/Sync")
        waitFor("quick") { m.screen is LockModel.Screen.Quick }
        m.skipQuick((m.screen as LockModel.Screen.Quick).phrase)
        waitFor("open") { m.screen == LockModel.Screen.Open }
        return m to words
    }

    private fun settle(m: LockModel) { Thread.sleep(40); waitFor("the work") { !m.busy } }
    private fun bytes(n: Int, seed: Int) = ByteArray(n) { ((it * 31 + seed * 7) % 251).toByte() }
    private fun left(dir: File): List<String> = if (!dir.exists()) emptyList() else dir.walkTopDown().filter { it != dir }.map { it.relativeTo(dir).path }.toList()

    /** The entry's page as a picture, after [taps] (in the page's own units); kept only when asked for. */
    private fun shot(m: LockModel, uid: String, name: String, vararg taps: Pair<Float, Float>) {
        val dir = System.getProperty("eusafe.shots")?.let(::File)
        if (dir == null && taps.isEmpty()) return
        dir?.mkdirs()
        val scene = ImageComposeScene(720, 2600, Density(2f)) {
            com.eumeter.keys.ui.EuLockTheme { androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) { com.eumeter.keys.ui.EntryScreen(m, uid, {}, {}) } }
        }
        try {
            var t = 0L
            scene.render(t); t += 100_000_000; scene.render(t)
            for (tap in taps) {
                val at = androidx.compose.ui.geometry.Offset(tap.first * 2, tap.second * 2)
                scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Press, at); scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Release, at)
                repeat(8) { Thread.sleep(15); t += 100_000_000; scene.render(t) }
            }
            t += 100_000_000
            val png = scene.render(t).encodeToData(EncodedImageFormat.PNG)!!.bytes
            if (dir != null) File(dir, "files-$name.png").writeBytes(png)
        } finally { scene.close() }
    }

    /** The entry's page draws with its files in every state (nothing thrown), whether or not the pictures are kept. */
    private fun draws(m: LockModel, uid: String) {
        val scene = ImageComposeScene(720, 2000, Density(2f)) {
            com.eumeter.keys.ui.EuLockTheme { com.eumeter.keys.ui.EntryScreen(m, uid, {}, {}) }
        }
        try { scene.render(0); scene.render(100_000_000) } finally { scene.close() }
    }

    @Test fun aFileIsAddedOpenedSavedReplacedRemovedPutBackAndErased() {
        val h = home("flow"); val (m, _) = opened(h)
        val uid = runBlocking { m.saveNow(null, EntryDraft(title = "Passport", user = "anna", password = "pw")) }!!
        val scan = bytes(70_000, 1)
        val src = File(tmp.newFolder(), "passport scan.pdf").also { it.writeBytes(scan) }
        m.addFile(uid, src.path, { src.inputStream() }); settle(m)
        val f = m.vault.entry(uid)!!.files.single()
        assertEquals("passport scan.pdf", f.name); assertEquals(70_000L, f.size)
        assertEquals(VaultSession.FileHere.HERE, m.filesHere[f.id])
        assertTrue("it is said", m.notice!!.contains("passport scan.pdf") && !m.noticeStays)
        assertTrue("the file that was chosen is left where it was", src.isFile)
        // sealed in the private copy and in the folder, under a name that says nothing, and nowhere in the clear
        for (dir in listOf(File(h.data, "local/files"), File(h.sync, "eulock/files"))) {
            assertEquals(listOf(f.id + ".eufile"), dir.list()!!.toList())
            val sealed = File(dir, f.id + ".eufile").readBytes()
            assertTrue(sealed.size > scan.size); assertFalse(String(sealed, Charsets.ISO_8859_1).contains(String(scan.copyOfRange(100, 140), Charsets.ISO_8859_1)))
        }
        draws(m, uid); shot(m, uid, "1-one-file")

        // OPEN: an unsealed copy for this account only, under the file's own name, handed to the desktop's opener
        m.openFile(f); settle(m)
        val o = handed.single()
        assertArrayEquals(scan, o.bytes); assertEquals("passport scan.pdf", o.file.name)
        assertEquals("rw-------", o.perms); assertEquals("rwx------", o.dirPerms)
        assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(h.open.toPath())))
        assertTrue(o.file.path.startsWith(h.open.path)); assertTrue(m.filesOpened)
        assertNull(m.notice?.takeIf { m.noticeStays })

        // SAVE A COPY: the bytes, straight into the stream the chooser's file gives
        assertArrayEquals(scan, ByteArrayOutputStream().also { m.writeFile(f, it) }.toByteArray())

        // REPLACE: the new file is on the entry, the earlier one among the removed, both kept
        val newer = bytes(900, 2)
        m.addFile(uid, "passport 2027.pdf", { newer.inputStream() }, replacing = f.id); settle(m)
        val e = m.vault.entry(uid)!!
        assertEquals(listOf("passport 2027.pdf"), e.files.map { it.name }); assertEquals(listOf("passport scan.pdf"), e.fileSet.removed.map { it.name })
        // REMOVE and PUT BACK
        val g = e.files.single()
        m.removeFile(uid, g.id); settle(m)
        assertEquals(emptyList<String>(), m.vault.entry(uid)!!.files.map { it.name }); assertEquals(2, m.vault.entry(uid)!!.fileSet.removed.size)
        m.putBackFile(uid, f.id); settle(m)
        assertEquals(listOf("passport scan.pdf"), m.vault.entry(uid)!!.files.map { it.name })
        assertArrayEquals(scan, ByteArrayOutputStream().also { m.writeFile(f, it) }.toByteArray())
        draws(m, uid); shot(m, uid, "2-with-removed")
        // the row opened (a tap on it), then the fold of removed files and a removed file opened: every button drawn
        shot(m, uid, "2b-row-open", 180f to 470f)
        shot(m, uid, "2c-removed-open", 180f to 688f, 180f to 740f)
        // ERASE FOR GOOD: its sealed bytes leave this computer and the folder; its name stays
        m.eraseFile(uid, g.id); settle(m)
        val after = m.vault.entry(uid)!!.fileSet
        assertEquals(listOf("passport 2027.pdf"), after.erased.map { it.first.name }); assertTrue(after.removed.isEmpty())
        for (dir in listOf(File(h.data, "local/files"), File(h.sync, "eulock/files"))) assertEquals(listOf(f.id + ".eufile"), dir.list()!!.toList())
        draws(m, uid); shot(m, uid, "3-erased")
        // the entry itself was never touched by any of it
        assertEquals("pw", m.vault.entry(uid)!!.current.password); assertEquals("anna", m.vault.entry(uid)!!.current.user)
        // a limit is said in words and adds nothing
        m.addFile(uid, "nothing.bin", { throw java.io.IOException("the stick was pulled out") }); settle(m)
        assertTrue(m.notice!!, m.noticeStays && m.notice!!.startsWith("Not added: the stick was pulled out"))
        assertEquals(1, m.vault.entry(uid)!!.files.size)
        m.closeNow()
    }

    @Test fun whatWasOpenedIsGoneWhenTheVaultLocksWhenEusafeQuitsAndWhenItNextStarts() {
        val h = home("temp"); val (m, words) = opened(h)
        val uid = runBlocking { m.saveNow(null, EntryDraft(title = "Keys")) }!!
        m.addFile(uid, "id_ed25519", { bytes(400, 3).inputStream() }); settle(m)
        m.addFile(uid, "id_ed25519", { bytes(500, 4).inputStream() }); settle(m)
        val (a, b) = m.vault.entry(uid)!!.files
        m.openFile(a); settle(m); m.openFile(b); settle(m); m.openFile(a); settle(m)
        // three copies, each in a folder of its own (two files of one name never meet)
        assertEquals(3, handed.size); assertEquals(3, handed.map { it.file.parentFile }.toSet().size)
        assertEquals(6, left(h.open).size)
        assertTrue(handed.all { it.file.isFile })

        // LOCK: every copy is gone
        m.lock()
        waitFor("locked") { m.screen == LockModel.Screen.Locked && m.openState() == null }
        waitFor("the opened files to go") { left(h.open).isEmpty() }
        assertTrue(handed.none { it.file.exists() }); assertFalse(m.filesOpened)

        // open again, open a file, QUIT: gone before closeNow returns
        m.unlockPhrase(words)
        waitFor("open again") { m.screen == LockModel.Screen.Open || m.screen is LockModel.Screen.Quick }
        (m.screen as? LockModel.Screen.Quick)?.let { m.skipQuick(it.phrase) }
        waitFor("open again") { m.screen == LockModel.Screen.Open }
        m.openFile(b); settle(m)
        assertEquals(2, left(h.open).size)
        m.closeNow()
        assertEquals("quitting leaves nothing", emptyList<String>(), left(h.open))

        // a run that was KILLED with a file open: the next start removes what it left, before anything else
        val stray = File(h.open, "0123456789abcdef01234567/left by a killed run.pdf").also { it.parentFile.mkdirs(); it.writeText("unsealed") }
        val next = model(h)
        waitFor("the next start") { next.screen == LockModel.Screen.Locked }
        assertFalse(stray.exists()); assertEquals(emptyList<String>(), left(h.open))
        next.closeNow()
    }

    @Test fun aFileThatCannotBeOpenedSaysWhyAndLeavesNothingBehind() {
        val h = home("why"); val (m, _) = opened(h)
        val uid = runBlocking { m.saveNow(null, EntryDraft(title = "Papers")) }!!
        m.addFile(uid, "deed.pdf", { bytes(3000, 5).inputStream() }); settle(m)
        val f = m.vault.entry(uid)!!.files.single()
        // no program for it: said, and the unsealed copy is not left lying
        refuse = "no program on this computer is set to open this kind of file. Save a copy instead"
        m.openFile(f); settle(m)
        assertTrue(m.notice!!, m.noticeStays && m.notice!!.contains("\"deed.pdf\" was not opened: no program"))
        assertEquals(emptyList<String>(), left(h.open)); assertTrue(handed.isEmpty())
        refuse = null

        // this computer's sealed copy is damaged: the folder's whole one is taken instead, unasked, and it opens
        val local = File(h.data, "local/files/${f.id}.eufile")
        local.writeBytes(local.readBytes().also { it[200] = (it[200].toInt() xor 4).toByte() })
        m.notice = null
        m.openFile(f); settle(m)
        assertArrayEquals(bytes(3000, 5), handed.single().bytes); assertNull(m.notice?.takeIf { m.noticeStays })

        // damaged here AND in the folder: nothing is handed over, nothing half-made is left, and it is said in words
        handed.clear(); m.lock(); waitFor("locked") { m.screen == LockModel.Screen.Locked && m.openState() == null }; waitFor("cleared") { left(h.open).isEmpty() }
        val (m2, uid2, f2) = run {
            val h2 = home("why2"); val (x, _) = opened(h2)
            val u = runBlocking { x.saveNow(null, EntryDraft(title = "Papers")) }!!
            x.addFile(u, "deed.pdf", { bytes(3000, 6).inputStream() }); settle(x)
            val r = x.vault.entry(u)!!.files.single()
            for (dir in listOf(File(h2.data, "local/files"), File(h2.sync, "eulock/files"))) File(dir, "${r.id}.eufile").let { b -> b.writeBytes(b.readBytes().copyOf(b.length().toInt() - 50)) }
            x.openFile(r); settle(x)
            assertTrue(x.notice!!, x.noticeStays && x.notice!!.contains("\"deed.pdf\" was not opened"))
            assertEquals(emptyList<String>(), left(h2.open)); assertTrue(handed.isEmpty())
            // and Save a copy refuses before a byte is written
            val out = ByteArrayOutputStream()
            try { x.writeFile(r, out); throw AssertionError("a damaged file was saved") } catch (e: com.eumeter.keys.core.BlobException) { assertTrue(e.message!!.isNotBlank()) }
            assertEquals("nothing reached the copy", 0, out.size())
            Triple(x, u, r)
        }
        draws(m2, uid2); shot(m2, uid2, "4-damaged")
        assertEquals(1, m2.vault.entry(uid2)!!.files.size); assertEquals(f2.id, m2.vault.entry(uid2)!!.files.single().id)
        m2.closeNow(); m.closeNow()
    }

    @Test fun aFileWhoseContentsHaveNotComeSaysSoAndArrivesLater() {
        val sync = tmp.newFolder("shared-sync")
        val h1 = home("one", sync); val (a, words) = opened(h1)
        val uid = runBlocking { a.saveNow(null, EntryDraft(title = "Lease")) }!!
        a.addFile(uid, "lease.pdf", { bytes(5000, 7).inputStream() }); settle(a)
        val f = a.vault.entry(uid)!!.files.single()
        // the sync tool has brought the line and not yet the file
        val blob = File(sync, "eulock/files/${f.id}.eufile"); val held = File(tmp.newFolder(), "held").also { blob.copyTo(it); blob.delete() }
        a.closeNow()
        val h2 = home("two", sync); val b = model(h2)
        waitFor("welcome") { b.screen == LockModel.Screen.Welcome }
        b.beginRecover()
        b.establish(b.phraseFor(words, runBlocking { b.keyIdsIn(sync.path) }!!)!!.first, sync.path, "~/Sync")
        waitFor("quick") { b.screen is LockModel.Screen.Quick }
        b.skipQuick((b.screen as LockModel.Screen.Quick).phrase)
        waitFor("open") { b.screen == LockModel.Screen.Open && b.vault.entry(uid) != null }
        settle(b)
        assertEquals("lease.pdf", b.vault.entry(uid)!!.files.single().name)
        assertEquals(VaultSession.FileHere.WAITING, b.filesHere[f.id])
        assertTrue(b.whyNotHere(f), b.whyNotHere(f).isNotBlank())
        draws(b, uid); shot(b, uid, "5-waiting"); shot(b, uid, "5b-waiting-open", 180f to 284f)
        b.openFile(f); settle(b)
        assertTrue(b.notice!!, b.noticeStays && b.notice!!.contains("\"lease.pdf\" was not opened")); assertTrue(handed.isEmpty()); assertEquals(emptyList<String>(), left(h2.open))
        // it arrives: the next look at the folder takes it, and it opens
        held.copyTo(blob)
        b.refresh(); settle(b)
        waitFor("the file") { b.filesHere[f.id] == VaultSession.FileHere.HERE }
        b.notice = null; b.openFile(f); settle(b)
        assertArrayEquals(bytes(5000, 7), handed.single().bytes)
        b.closeNow()
        assertEquals(emptyList<String>(), left(h2.open))
    }

    @Test fun theExportWithItsFilesComesBackInOnAnotherComputer() {
        val h = home("out"); val (m, _) = opened(h)
        val uid = runBlocking { m.saveNow(null, EntryDraft(title = "Passport", user = "anna", password = "pw")) }!!
        m.addFile(uid, "scan.png", { bytes(20_000, 8).inputStream() }); settle(m)
        m.addFile(uid, "codes.txt", { "1111 2222\n".toByteArray().inputStream() }); settle(m)
        assertEquals(2 to 20_010L, m.keptFiles)
        // (an export wants a fresh proof: the vault was opened this minute)
        val zip = File(tmp.newFolder(), "eusafe-export.zip")
        zip.outputStream().use { m.exportWithFiles("a passphrase for it".toCharArray(), it) }
        assertNull(m.notice?.takeIf { m.noticeStays })
        val plain = String(zip.readBytes(), Charsets.ISO_8859_1)
        assertFalse("no name of an entry or a file is readable in it", plain.contains("Passport") || plain.contains("scan.png") || plain.contains("1111 2222"))
        // the plain sealed export names no file; the CSV has none either
        val json = String(m.exportSealed("a passphrase for it".toCharArray())!!)
        assertFalse(json.contains("eufile"))
        m.closeNow()

        val h2 = home("in"); val (n, _) = opened(h2)
        n.readImport(zip.name) { zip.inputStream() }
        waitFor("the passphrase asked") { !n.busy && n.importSealed != null }
        n.openImport("a passphrase for it".toCharArray())
        waitFor("the look") { !n.busy && n.importPreview != null }
        assertEquals(2, n.importPreview!!.fileCount)
        n.runImport()
        waitFor("in") { n.lastImport != null && !n.busy }
        assertEquals(2, n.lastImport!!.report.files); assertEquals(emptyList<String>(), n.lastImport!!.report.filesLeft)
        val e = n.vault.live.single { it.current.title == "Passport" }
        assertEquals(listOf("scan.png", "codes.txt"), e.files.map { it.name })
        assertArrayEquals(bytes(20_000, 8), ByteArrayOutputStream().also { n.writeFile(e.files[0], it) }.toByteArray())
        assertArrayEquals("1111 2222\n".toByteArray(), ByteArrayOutputStream().also { n.writeFile(e.files[1], it) }.toByteArray())
        n.closeNow()
    }
}
