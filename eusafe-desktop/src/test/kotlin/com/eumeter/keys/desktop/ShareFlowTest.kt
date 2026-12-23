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
        while (!cond()) { check(System.currentTimeMillis() < until) { stuck("timed out waiting for $what") }; Thread.sleep(20) }
    }

    private class Opened(val model: LockModel, val phone: PhoneFlowTest.FakePhone, val words: String, val data: File)

    private fun opened(name: String, eusync: Boolean = false): Opened {
        val data = tmp.newFolder("$name-data")
        val p = PhoneFlowTest.FakePhone(tmp.newFolder("$name-config"), data).also { it.hasFinger = false; it.eusync = eusync; it.eusyncSaysNone = eusync }
        val m = LockModel(p, CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start() }
        waitFor("welcome") { m.screen == LockModel.Screen.Welcome }
        m.begin(null)
        val phrase = (m.screen as LockModel.Screen.Start).phrase
        val words = phrase.words().joinToString(" ")
        m.startVault(phrase, "271828".toCharArray(), finger = false)
        waitFor("open") { m.screen == LockModel.Screen.Open }
        m.wordsWritten(m.wordsOf(kotlinx.coroutines.runBlocking { m.fresh("271828".toCharArray()) }!!))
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
        assertNull(a.model.vault.kept.firstOrNull { it.uid == uid })
        assertTrue("its old line is the shared entry's history, not a deleted entry", a.model.vault.binShown.isEmpty() && a.model.vault.before(shared)?.uid == uid)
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

    /** eusync's part between two people, stood in for: the collection files of one room's folder, both ways, lines joined. */
    private fun carryRoom(tag: String, x: Opened, y: Opened) {
        for ((from, to) in listOf(x to y, y to x)) File(from.data, "carry/with/$tag").listFiles()?.filter { it.isDirectory }?.forEach { d ->
            d.listFiles()?.filter { it.isFile && !it.name.startsWith(".") }?.forEach { f ->
                val dst = File(to.data, "carry/with/$tag/${d.name}/${f.name}").also { it.parentFile.mkdirs() }
                val lines = LinkedHashSet<String>()
                if (dst.isFile) lines += dst.readLines().filter { it.isNotBlank() }
                lines += f.readLines().filter { it.isNotBlank() }
                dst.writeText(lines.joinToString("\n", postfix = "\n"))
            }
        }
    }

    @Test fun aCollectionArrivesByItselfThroughARoomEusyncCarries() {
        val a = opened("ada-r", eusync = true); val b = opened("ben-r", eusync = true)
        now(a.model) { it.setMyName("Ada") }; now(b.model) { it.setMyName("Ben") }
        val ben = PersonCode.parse(b.model.myCode())!!
        val benUid = now(a.model) { it.addPerson(ben, "words") }
        now(b.model) { it.addPerson(PersonCode.parse(a.model.myCode())!!, "words") }
        val tag = "00112233445566778899aabb"
        fun eusyncNames(o: Opened) = File(o.data, "carry/with/$tag").also { it.mkdirs() }.resolve("room.json").writeText("""{"name":"Flat 3"}""")
        // NOT ASKED YET: the question is on the page (drawn with it), and nothing of with/ is there for eusync
        assertNull(a.model.peopleCarry)
        assertNull(a.phone.roomsDir())
        draw("ada-person-asked") { PersonPage(a.model, benUid, back = {}) }
        draw("ada-sharing-asked") { SharingPage(a.model, back = {}, go = {}) }
        // "Not now": remembered, the Sharing page shows the switch off, sharing goes by file, nobody is asked about rooms
        a.model.setPeopleCarry(false); waitFor("the no") { a.model.peopleCarry == false }; settled(a.model)
        eusyncNames(a)   // (even were a room named there, eusafe reads none of it)
        assertTrue(a.model.rooms().isEmpty())
        assertTrue(com.eumeter.keys.ui.roomUnasked(a.model, listOf(ben)).isEmpty())
        draw("ada-sharing-off") { SharingPage(a.model, back = {}, go = {}) }
        draw("ada-person-off") { PersonPage(a.model, benUid, back = {}) }
        // "Yes" (from the switch, later): before eusync has named a room there is nothing to choose
        File(a.data, "carry/with").deleteRecursively()
        a.model.setPeopleCarry(true); waitFor("the yes") { a.model.peopleCarry == true }; settled(a.model)
        b.model.setPeopleCarry(true); waitFor("ben's yes") { b.model.peopleCarry == true }; settled(b.model)
        assertTrue(a.model.rooms().isEmpty())
        draw("ada-person-no-room") { PersonPage(a.model, benUid, back = {}) }
        eusyncNames(a); eusyncNames(b)
        assertEquals(listOf("Flat 3"), a.model.rooms().map { it.name })
        // Ben was never asked how things reach him: the Share button asks first (a room is proposed, never picked in silence)
        assertEquals(listOf(benUid), com.eumeter.keys.ui.roomUnasked(a.model, listOf(ben)).map { it.first.uid })
        draw("ada-sharing-on") { SharingPage(a.model, back = {}, go = {}) }
        draw("ada-person-rooms") { PersonPage(a.model, benUid, back = {}) }
        now(a.model) { it.setRoom(benUid, tag) }
        assertEquals(tag, a.model.roomOf(ben))
        assertTrue("asked once per person", com.eumeter.keys.ui.roomUnasked(a.model, listOf(ben)).isEmpty())
        draw("ada-person-room-chosen") { PersonPage(a.model, benUid, back = {}) }
        // Share: no file is made or handed over
        val uid = runBlocking { a.model.saveNow(null, EntryDraft(title = "Alarm", user = "flat3", password = "first-code", urls = listOf("https://alarm.example.org"))) }!!
        val cid = now(a.model) { it.shareEntry(uid, listOf(ben)) }
        assertEquals(listOf("Flat 3"), a.model.roomsCarrying(cid))
        draw("ada-collection-by-room") { CollectionPage(a.model, cid, back = {}, go = {}) }
        // the entry is where it was on Ada's home, and nothing shows as deleted
        assertEquals(listOf("Alarm"), a.model.vault.kept.map { it.current.title })
        assertTrue(a.model.vault.binShown.isEmpty())
        draw("ada-home-shared") { HomeScreen(a.model, open = {}, add = {}, settings = {}) }
        val shared = a.model.vault.kept.single()
        draw("ada-entry-before-fold") { EntryScreen(a.model, shared.uid, back = {}, edit = {}, share = {}) }
        carryRoom(tag, a, b)
        // Ben did nothing but look: the offer is news on his home
        b.model.refresh(); waitFor("the offer") { b.model.vault.offered.size == 1 }
        draw("ben-home-offer-by-room") { HomeScreen(b.model, open = {}, add = {}, settings = {}) }
        now(b.model) { it.acceptShare(cid) }
        val got = b.model.vault.kept.single()
        assertEquals("first-code", got.current.password)
        assertEquals(listOf("Flat 3"), b.model.roomsCarrying(cid))
        draw("ben-collection-by-room") { CollectionPage(b.model, cid, back = {}, go = {}) }
        // his change comes back the same way
        runBlocking { b.model.saveNow(got.uid, EntryDraft(title = "Alarm", user = "flat3", password = "bens-code", urls = listOf("https://alarm.example.org"))) }
        carryRoom(tag, a, b)
        a.model.refresh(); waitFor("ben's change") { a.model.vault.entry(shared.uid)?.current?.password == "bens-code" }
        // Ada stops sharing: the entry is hers alone, the one it always was
        now(a.model) { it.stopSharing(cid) }
        val back = a.model.vault.kept.single()
        assertEquals(uid, back.uid); assertEquals("bens-code", back.current.password); assertNull(back.share)
        assertTrue(a.model.vault.binShown.isEmpty())
        // "as a file instead" is an answer too: not asked again, and no room
        now(a.model) { it.setRoom(benUid, com.eumeter.keys.core.Sharing.ROOM_FILE) }
        assertEquals("", a.model.roomOf(ben)); assertTrue(a.model.roomAsked(ben))
        now(a.model) { it.setRoom(benUid, tag) }
        // TURNED OFF under Sharing: said in words; what was carried stays; nothing more is set down for eusync
        val carried = File(a.data, "carry/with/$tag/$cid").listFiles()!!.associate { it.name to it.readText() }
        assertTrue(carried.isNotEmpty())
        a.model.setPeopleCarry(false)
        waitFor("the words") { a.model.notice.orEmpty().contains("stays where it is") }; settled(a.model)
        assertNull(a.phone.roomsDir()); assertTrue(a.model.rooms().isEmpty())
        val u2 = runBlocking { a.model.saveNow(null, EntryDraft(title = "Later", user = "x", password = "y")) }!!
        val cid2 = now(a.model) { it.shareEntry(u2, listOf(ben)) }
        assertTrue(a.model.roomsCarrying(cid2).isEmpty())
        assertFalse(File(a.data, "carry/with/$tag/$cid2").exists())
        assertEquals(carried, File(a.data, "carry/with/$tag/$cid").listFiles()!!.associate { it.name to it.readText() })
        draw("ada-collection-by-file-again") { CollectionPage(a.model, cid2, back = {}, go = {}) }
    }

    @Test fun onAComputerNothingOfWithIsThereForEusyncUntilYes() {
        val config = tmp.newFolder("cfg"); val data = tmp.newFolder("dat")
        File(config, "eusync").mkdirs()   // eusync is on this computer
        val p = DesktopPlatform(File(config, "eusafe"), File(data, "eusafe"))
        assertTrue(p.eusyncHere)
        assertNull(p.peopleCarry); assertNull(p.roomsDir())
        assertFalse(File(data, "eusafe/carry/with").exists())
        p.setPeopleCarry(false)
        assertEquals(false, p.peopleCarry); assertNull(p.roomsDir()); assertFalse(File(data, "eusafe/carry/with").exists())
        p.setPeopleCarry(true)
        assertEquals(true, p.peopleCarry)
        assertTrue(File(data, "eusafe/carry/with/.on").isFile)   // what eusync-desktop's DeskSuite.eusafe looks for
        assertEquals(File(data, "eusafe/carry/with"), p.roomsDir())
        File(data, "eusafe/carry/with/aaaaaaaaaaaaaaaaaaaaaaaa").mkdirs()
        p.setPeopleCarry(false)
        assertEquals(false, p.peopleCarry); assertNull(p.roomsDir())
        assertFalse(File(data, "eusafe/carry/with/.on").exists())
        assertTrue("what was there stays", File(data, "eusafe/carry/with/aaaaaaaaaaaaaaaaaaaaaaaa").isDirectory)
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
