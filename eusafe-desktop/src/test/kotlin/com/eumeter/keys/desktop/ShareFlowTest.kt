package com.eumeter.keys.desktop

import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.core.Outsider
import com.eumeter.keys.core.PersonCode
import com.eumeter.keys.core.Phrase
import com.eumeter.keys.ui.AddPersonPage
import com.eumeter.keys.ui.BackupFolderScreen
import com.eumeter.keys.ui.CollectionPage
import com.eumeter.keys.ui.EntryScreen
import com.eumeter.keys.ui.HomeScreen
import com.eumeter.keys.ui.LockModel
import com.eumeter.keys.ui.PersonPage
import com.eumeter.keys.ui.RecoverScreen
import com.eumeter.keys.ui.Route
import com.eumeter.keys.ui.SealedPagePage
import com.eumeter.keys.ui.ShareEntryPage
import com.eumeter.keys.ui.SharingPage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File

/**
 * SHARING THROUGH THE MODEL AND THE SCREENS BOTH APPS SHARE (docs/EUSAFE.md §14.11), on stand-in phones: two
 * people, a code read off a drawn page by a scanner, an entry shared, handed over as a file, accepted, changed
 * on the other side and handed back, a removal; a sealed page; and the vault kept with eusync and brought back
 * on a second device from the carry folder alone. Every page is drawn off screen (kept as pictures with
 * -Peusafe.shots=<dir>). No window is opened, no device is used, and nothing here shows how a page LOOKS to a
 * person: only that it composes, and what the model then holds.
 */
class ShareFlowTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun waitFor(what: String, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + 20_000
        while (!cond()) { check(System.currentTimeMillis() < until) { "timed out waiting for $what" }; Thread.sleep(20) }
    }

    private class Opened(val model: LockModel, val phone: PhoneFlowTest.FakePhone, val words: String, val data: File)

    private fun opened(name: String, eusync: Boolean = false): Opened {
        val data = tmp.newFolder("$name-data")
        val p = PhoneFlowTest.FakePhone(tmp.newFolder("$name-config"), data).also { it.hasFinger = false; it.eusync = eusync }
        val m = LockModel(p, CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start() }
        waitFor("welcome") { m.screen == LockModel.Screen.Welcome }
        m.begin(null)
        val phrase = (m.screen as LockModel.Screen.Start).phrase
        val words = phrase.words().joinToString(" ")
        m.startVault(phrase, "271828".toCharArray(), finger = false)
        waitFor("open") { m.screen == LockModel.Screen.Open }
        m.wordsWritten()
        waitFor("words") { m.record!!.wordsKept }
        return Opened(m, p, words, data)
    }

    private fun <T> now(m: LockModel, block: (com.eumeter.keys.core.VaultSession) -> T): T = runBlocking { m.changeNow(block) }!!
    private fun settled(m: LockModel) = waitFor("idle") { !m.busy }

    private val dir = System.getProperty("eusafe.shots")?.let(::File)?.also { it.mkdirs() }

    private fun draw(name: String, w: Int = 720, h: Int = 2400, content: @Composable () -> Unit): ByteArray {
        val scene = ImageComposeScene(w, h, Density(2f)) {
            com.eumeter.keys.ui.EuLockTheme { androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) { content() } }
        }
        try {
            var t = 0L
            scene.render(t); t += 100_000_000; scene.render(t); t += 100_000_000
            val bytes = scene.render(t).encodeToData(EncodedImageFormat.PNG)!!.bytes
            if (dir != null) File(dir, "share-$name.png").writeBytes(bytes)
            return bytes
        } finally { scene.close() }
    }

    private fun scan(png: ByteArray): String? {
        val img = javax.imageio.ImageIO.read(ByteArrayInputStream(png))
        val px = img.getRGB(0, 0, img.width, img.height, null, 0, img.width)
        val source = com.google.zxing.RGBLuminanceSource(img.width, img.height, px)
        for (bits in listOf(com.google.zxing.BinaryBitmap(com.google.zxing.common.HybridBinarizer(source)), com.google.zxing.BinaryBitmap(com.google.zxing.common.GlobalHistogramBinarizer(source)))) {
            try { return com.google.zxing.qrcode.QRCodeReader().decode(bits, mapOf(com.google.zxing.DecodeHintType.TRY_HARDER to true)).text } catch (_: Exception) { }
        }
        return null
    }

    @Test fun anEntryIsSharedHandedOverAcceptedChangedHandedBackAndThePersonRemoved() {
        val a = opened("ada"); val b = opened("ben")
        now(a.model) { it.setMyName("Ada") }; now(b.model) { it.setMyName("Ben") }
        // Ben's Sharing page shows his code; a scanner reads it off the page as drawn
        val code = scan(draw("ben-sharing") { SharingPage(b.model, back = {}, go = {}) })
        assertEquals(b.model.myCode(), code)
        val ben = PersonCode.parse(code!!)!!
        assertEquals("Ben", ben.name); assertEquals(b.model.myWords(), ben.words)
        draw("ada-add") { AddPersonPage(a.model, back = {}, done = {}) }
        val benUid = now(a.model) { it.addPerson(ben, "scan") }
        assertEquals("scan", a.model.checkedHow(a.model.people().single().first).first)
        draw("ada-person") { PersonPage(a.model, benUid, back = {}) }
        // Ada shares one login with him
        val uid = runBlocking { a.model.saveNow(null, EntryDraft(title = "Streaming", user = "ada@example.org", password = "first-pw", urls = listOf("https://tv.example.org"))) }!!
        draw("ada-share-entry") { ShareEntryPage(a.model, uid, back = {}, go = {}) }
        val cid = now(a.model) { it.shareEntry(uid, listOf(ben)) }
        val shared = a.model.vault.kept.single { it.share == cid }
        assertEquals("first-pw", shared.current.password)
        assertNull("the vault's own copy went to Deleted", a.model.vault.kept.firstOrNull { it.uid == uid })
        draw("ada-collection") { CollectionPage(a.model, cid, back = {}, go = {}) }
        draw("ada-entry") { EntryScreen(a.model, shared.uid, back = {}, edit = {}, share = {}) }
        draw("ada-shared-entry") { ShareEntryPage(a.model, shared.uid, back = {}, go = {}) }
        // as a file, to Ben: an offer he has not answered (news on home), nothing among his entries yet
        val file = a.model.exportShare(cid)!!
        assertFalse("the file shows nothing of the entry", String(file).contains("Streaming") || String(file).contains("first-pw"))
        b.model.importShare({ ByteArrayInputStream(file) }); settled(b.model)
        waitFor("offer") { b.model.vault.offered.size == 1 }
        assertTrue(b.model.vault.kept.isEmpty())
        draw("ben-home-offer") { HomeScreen(b.model, open = {}, add = {}, settings = {}) }
        draw("ben-sharing-offer") { SharingPage(b.model, back = {}, go = {}) }
        draw("ben-collection-offer") { CollectionPage(b.model, cid, back = {}, go = {}) }
        now(b.model) { it.acceptShare(cid) }
        val got = b.model.vault.kept.single()
        assertEquals("first-pw", got.current.password); assertEquals(cid, got.share)
        // Ben changes it and hands the file back; Ada has his version over hers, and knows it is his
        runBlocking { b.model.saveNow(got.uid, EntryDraft(title = "Streaming", user = "ada@example.org", password = "bens-pw", urls = listOf("https://tv.example.org"))) }
        a.model.importShare({ ByteArrayInputStream(b.model.exportShare(cid)!!) }); settled(a.model)
        waitFor("ben's change") { a.model.vault.entry(shared.uid)?.current?.password == "bens-pw" }
        assertEquals(b.model.myKey(), a.model.vault.entry(shared.uid)!!.current.json.getString("by"))
        draw("ada-entry-after") { EntryScreen(a.model, shared.uid, back = {}, edit = {}, share = {}) }
        // Ada removes him: what he has stays, he is told, and he can write no more
        now(a.model) { it.changeShare(cid, remove = setOf(ben.eKey)) }
        runBlocking { a.model.saveNow(shared.uid, EntryDraft(title = "Streaming", user = "ada@example.org", password = "after-removal")) }
        b.model.importShare({ ByteArrayInputStream(a.model.exportShare(cid)!!) }); settled(b.model)
        waitFor("shut out") { b.model.vault.share(cid)?.shutOut == true }
        assertEquals("bens-pw", b.model.vault.entry(got.uid)!!.current.password)
        assertTrue(runCatching { now(b.model) { it.save(got.uid, EntryDraft(title = "x")) } }.isFailure)
        draw("ben-collection-removed") { CollectionPage(b.model, cid, back = {}, go = {}) }
        // a file that is no collection's is refused in words, and nothing changes
        b.model.importShare({ ByteArrayInputStream("hello".toByteArray()) })
        waitFor("the refusal") { b.model.notice.orEmpty().contains("not a shared collection") }
        // the people and the collections are not entries: not on home, not in a CSV
        assertTrue(a.model.vault.kept.all { it.current.kind == "login" })
        assertFalse(String(a.model.exportCsv() ?: ByteArray(0)).contains("Agreement key"))
    }

    @Test fun aSealedPageForSomeoneWithoutEusafe() {
        val a = opened("ada")
        val uid = runBlocking { a.model.saveNow(null, EntryDraft(title = "Alarm", password = "4711#", notes = "side door")) }!!
        draw("sealed-before") { SealedPagePage(a.model, listOf(uid), back = {}) }
        val made = a.model.sealedPage(listOf(uid), "for the sitter", System.currentTimeMillis() + 86_400_000L)!!
        assertEquals(12, made.code.split(' ').size)
        assertFalse(made.html.contains("4711#") || made.html.contains("side door") || made.html.contains("sitter"))
        val got = Outsider.open(made.html, made.code)!!
        assertEquals("4711#", got.getJSONArray("entries").getJSONObject(0).getString("password")); assertEquals("for the sitter", got.getString("note"))
        assertNull(Outsider.open(made.html, made.code.split(' ').reversed().joinToString(" ")))
        // nothing in the vault changed, and nothing of the page or its words is kept
        assertEquals(1, a.model.vault.entries.size)
    }

    @Test fun theVaultKeptWithEusyncComesBackOnASecondDeviceFromTheCarryFolderAlone() {
        val a = opened("ada", eusync = true)
        draw("backup-eusync") { BackupFolderScreen(a.model, back = {}) }
        val uid = runBlocking { a.model.saveNow(null, EntryDraft(title = "Mail", user = "ada", password = "pw-1")) }!!
        a.model.keepWithEusync(); settled(a.model)
        waitFor("kept with eusync") { a.model.withEusync }
        assertEquals(LockModel.EUSYNC_REF, a.phone.loadDevice()!!.folderRef)
        // a second save goes there too; the carry folder holds sealed lines only, in the shape eusync carries
        runBlocking { a.model.saveNow(uid, EntryDraft(title = "Mail", user = "ada", password = "pw-2")) }
        val cid = now(a.model) { it.createShare("Ours") }
        val carry = File(a.data, "carry")
        assertTrue(File(carry, "vault").listFiles()!!.any { it.name.endsWith(".eulock") && it.length() > 0 })
        assertTrue(File(carry, "shared/$cid").listFiles()!!.isNotEmpty())
        assertTrue(carry.walkTopDown().filter { it.isFile }.none { f -> f.readText().let { it.contains("pw-2") || it.contains("Mail") || it.contains("Ours") } })
        draw("backup-eusync-done") { BackupFolderScreen(a.model, back = {}) }
        // what eusync does between two devices: the same files in the other device's carry folder
        val bData = tmp.newFolder("second-data")
        val p = PhoneFlowTest.FakePhone(tmp.newFolder("second-config"), bData).also { it.hasFinger = false; it.eusync = true }
        val m = LockModel(p, CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start() }
        waitFor("welcome") { m.screen == LockModel.Screen.Welcome }
        m.beginRecover()
        draw("recover-eusync") { RecoverScreen(m) }
        assertTrue("nothing brought yet", runBlocking { m.keyIdsIn(LockModel.EUSYNC_REF) }.isNullOrEmpty())
        carry.copyRecursively(File(bData, "carry"), overwrite = true)
        val ids = runBlocking { m.keyIdsIn(LockModel.EUSYNC_REF) }!!
        assertEquals(setOf(a.model.record!!.keyId), ids)
        val found = m.phraseFor(a.words, ids)!!
        assertNull(found.second)
        m.establish(found.first, LockModel.EUSYNC_REF, LockModel.EUSYNC_LABEL)
        waitFor("brought back") { m.screen is LockModel.Screen.Quick || m.screen == LockModel.Screen.Open }
        assertEquals("pw-2", m.vault.entry(uid)!!.current.password)
        assertEquals(2, m.vault.entry(uid)!!.versions.size)
        assertEquals("Ours", m.vault.joined.single().name)
        assertTrue(m.withEusync)
        // moving to a folder of the person's own choosing afterwards is still there, and is one place, not two
        val own = tmp.newFolder("own-folder")
        a.model.changeFolder(own.path, "own folder"); settled(a.model)
        waitFor("moved") { !a.model.withEusync && a.model.record!!.folderRef == own.path }
        assertTrue(File(own, "eulock/vault").listFiles()!!.isNotEmpty())
    }
}
