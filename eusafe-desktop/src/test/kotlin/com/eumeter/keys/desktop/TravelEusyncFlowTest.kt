package com.eumeter.keys.desktop

import com.eumeter.common.VaultCarry
import com.eumeter.eusync.core.CarryFolderTree
import com.eumeter.eusync.core.Digest
import com.eumeter.eusync.core.Endpoint
import com.eumeter.eusync.core.FileState
import com.eumeter.eusync.core.FileTree
import com.eumeter.eusync.core.VaultPass
import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.ui.LockModel
import com.eumeter.keys.ui.LockPlatform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * TRAVEL ON A DEVICE WHERE EUSYNC CARRIES THE VAULT (docs/EUSAFE.md §14.19, second part): eusync is asked to let go
 * (its real code: VaultPass.leave / take and the real pass), the device keeps only what was ticked, in eusafe, in
 * eusafe's folder for eusync and in eusync's own keeping; nothing is lost elsewhere; and it all comes back. Made-up.
 */
class TravelEusyncFlowTest {
    @get:Rule val tmp = TemporaryFolder()

    private class Cloud : Endpoint {
        val files = sortedMapOf<String, ByteArray>(); private val dirs = sortedSetOf<String>()
        override val rootRef = ""
        private fun at(d: String, n: String) = if (d.isEmpty()) n else "$d/$n"
        @Synchronized override fun list(dirRef: String): List<Endpoint.Entry> {
            val under = (files.keys + dirs.map { "$it/" }).filter { dirRef.isEmpty() || it.startsWith("$dirRef/") }.map { if (dirRef.isEmpty()) it else it.removePrefix("$dirRef/") }.filter { it.isNotEmpty() }
            return under.filter { '/' in it }.map { it.substringBefore('/') }.distinct().map { Endpoint.Entry(at(dirRef, it), it, true, null) } +
                under.filter { '/' !in it }.map { Endpoint.Entry(at(dirRef, it), it, false, Digest.md5(files.getValue(at(dirRef, it)))) }
        }
        @Synchronized override fun download(ref: String): ByteArray = files.getValue(ref)
        @Synchronized override fun uploadNew(dirRef: String, name: String, bytes: ByteArray): Pair<String, String?> { files[at(dirRef, name)] = bytes; return at(dirRef, name) to Digest.md5(bytes) }
        @Synchronized override fun uploadUpdate(ref: String, bytes: ByteArray): String? { files[ref] = bytes; return Digest.md5(bytes) }
        @Synchronized override fun createDir(parentRef: String, name: String): String = at(parentRef, name).also { dirs += it }
        @Synchronized override fun delete(ref: String) { files.remove(ref) }
    }

    /** [old]: an eusync that does not know how to let go. */
    private inner class Device(val name: String, val cloud: Cloud, phone: Boolean, val old: Boolean = false) {
        val data: File = tmp.newFolder("$name-data")
        private val config = tmp.newFolder("$name-config")
        val keptDir: File = tmp.newFolder("$name-kept")
        private val kept = FileTree(keptDir)
        private val agreed = HashMap<String, FileState>()
        var at = 0L; var why: String? = null
        @Synchronized fun quick() {
            val o = VaultPass.run(File(data, "carry").takeIf { it.isDirectory }?.let(::CarryFolderTree), kept, cloud, agreed)
            why = VaultPass.problem(o); if (why == null) at = System.currentTimeMillis()
        }
        private fun said() = VaultCarry.State(true, false, File(data, "carry").takeIf { it.isDirectory }?.let { VaultPass.waiting(CarryFolderTree(it), agreed) }, at, why,
            stored = VaultPass.stored(agreed, at), left = if (old) null else VaultPass.left(kept) && !VaultPass.keeps(kept))
        private val base: LockPlatform = if (phone) PhoneFlowTest.FakePhone(config, data).also { it.hasFinger = false; it.eusync = true } else DesktopPlatform(config, data)
        val platform = object : LockPlatform by base {
            override val eusyncHere get() = true
            override fun carryDir(): File = File(data, "carry")
            override suspend fun eusyncVault(carry: Boolean): VaultCarry.State? = eusyncVaultAct(if (carry) VaultCarry.CARRY else VaultCarry.STATE)
            override suspend fun eusyncVaultAct(act: String): VaultCarry.State? {
                if (!old && act == VaultCarry.LEAVE) VaultPass.leave(kept)
                if (!old && act == VaultCarry.TAKE) VaultPass.take(kept)
                if (act == VaultCarry.CARRY || act == VaultCarry.TAKE) quick()
                return VaultCarry.parse(said().toJson())
            }
        }
        val m = LockModel(platform, CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start() }
        fun titles() = m.vault.live.map { it.current.title }.toSet()
        /** Every file of the vault on this device outside eusafe's own private copy: eusafe's folder for eusync, and eusync's own keeping. */
        fun outside(): List<String> = (File(data, "carry").walkTopDown().filter { it.isFile }.map { "carry/" + it.relativeTo(File(data, "carry")).path } +
            keptDir.walkTopDown().filter { it.isFile && it.name != VaultPass.LEFT }.map { "kept/" + it.relativeTo(keptDir).path }).toList()
    }

    private fun until(what: String, ok: () -> Boolean) { val end = System.currentTimeMillis() + 20_000; while (!ok()) { check(System.currentTimeMillis() < end) { stuck("never: $what") }; Thread.sleep(15) } }
    private fun settled(m: LockModel) { Thread.sleep(60); until("settled") { !m.busy } }
    private fun add(d: Device, title: String) { runBlocking { d.m.saveNow(null, EntryDraft(title = title, user = "ada", password = "pw-$title")) }; settled(d.m) }

    private fun computer(cloud: Cloud, old: Boolean = false): Pair<Device, String> {
        val c = Device("computer", cloud, phone = false, old = old)
        until("welcome") { c.m.screen == LockModel.Screen.Welcome }
        c.m.begin(null); val ph = (c.m.screen as LockModel.Screen.Start).phrase; val words = ph.words().joinToString(" ")
        c.m.startVault(ph, "lantern river moss".toCharArray(), false); until("open") { c.m.screen == LockModel.Screen.Open && !c.m.busy }
        c.m.wordsWritten(c.m.takeFirstWords()!!); until("words") { c.m.record!!.wordsKept }
        for (t in listOf("Mail", "Bank", "Border")) add(c, t)
        // (asked again until it says so, as the page does: one ask can fall while the vault is still being written out)
        c.m.keepWithEusync(); settled(c.m); until("sent") { runBlocking { c.m.askEusync(carry = true) }?.sent == true }
        return c to words
    }

    @Test fun aDeviceWithEusyncTravelsAndComesBack() {
        val cloud = Cloud(); val (c, words) = computer(cloud)
        val p = Device("phone", cloud, phone = true); until("welcome") { p.m.screen == LockModel.Screen.Welcome }
        p.m.beginRecover()
        runBlocking { p.m.keyIdsIn(LockModel.EUSYNC_REF); p.m.askEusync(carry = true) }
        val ids = runBlocking { p.m.keyIdsIn(LockModel.EUSYNC_REF) }!!
        p.m.establish(p.m.phraseFor(words, ids)!!.first, LockModel.EUSYNC_REF, LockModel.EUSYNC_LABEL)
        until("open on the phone") { p.m.screen is LockModel.Screen.Quick || p.m.screen == LockModel.Screen.Open }
        (p.m.screen as? LockModel.Screen.Quick)?.let { p.m.skipQuick(it.phrase) }; settled(p.m)
        add(p, "Made on the phone")
        runBlocking { p.m.askEusync(carry = true) }; c.quick(); runBlocking { c.m.lookForNews() }; until("on the computer") { "Made on the phone" in c.titles() }
        assertEquals(setOf("Mail", "Bank", "Border", "Made on the phone"), p.titles())
        val inCloud = cloud.files.keys.toSet()

        // THE TRIP: only "Border" stays on the phone
        assertNull(runBlocking { p.m.travelRefusal() })
        val keep = p.m.vault.live.filter { it.current.title == "Border" }.map { it.uid }.toSet()
        var done = false
        p.m.travel(keep) { done = true }
        until("travelled") { done || p.m.notice.orEmpty().startsWith("Not") }
        assertTrue(p.m.notice, done)
        assertEquals(setOf("Border"), p.titles())
        assertEquals("", p.m.record!!.folderRef)
        assertEquals("nothing of the vault outside eusafe's own copy: ${p.outside()}", emptyList<String>(), p.outside().filter { !it.startsWith("carry/with/") && !it.startsWith("carry/backups/") })
        assertTrue("the record's folder is whole", cloud.files.keys.containsAll(inCloud))

        // while away: the others go on, the phone's eusync runs as ever and fetches nothing; the phone keeps something new
        add(c, "Written at home"); c.quick()
        repeat(3) { p.quick() }
        runBlocking { p.m.askEusync(carry = true); p.m.lookForNews() }; settled(p.m)
        assertEquals(setOf("Border"), p.titles()); assertTrue(p.outside().none { "vault/" in it || it.endsWith("eulock.json") })
        add(p, "Bought on the trip")
        // locked and opened again on the trip: still the small vault, nothing asking to be completed
        p.m.lock(); until("locked") { p.m.screen == LockModel.Screen.Locked }
        p.m.unlockPhrase(words); until("open again") { p.m.screen is LockModel.Screen.Quick || p.m.screen == LockModel.Screen.Open }
        (p.m.screen as? LockModel.Screen.Quick)?.let { p.m.skipQuick(it.phrase) }; settled(p.m)
        assertEquals(setOf("Border", "Bought on the trip"), p.titles())

        // HOME AGAIN: Keep it with eusync, as the page says
        p.m.keepWithEusync()
        until("everything is back") { p.titles() == setOf("Mail", "Bank", "Border", "Made on the phone", "Written at home", "Bought on the trip") }
        assertEquals(LockModel.EUSYNC_REF, p.m.record!!.folderRef)
        until("sent") { runBlocking { p.m.askEusync(carry = true) }?.sent == true }
        c.quick(); runBlocking { c.m.lookForNews() }
        until("the trip's own entry is home") { "Bought on the trip" in c.titles() }
        assertEquals(p.titles(), c.titles())
        assertEquals("pw-Bank", p.m.vault.live.first { it.current.title == "Bank" }.current.password)
    }

    @Test fun anEusyncThatCannotLetGoOrHasNotSentIsNotTravelledWith() {
        val cloud = Cloud(); val (c, _) = computer(cloud, old = true)
        val no = runBlocking { c.m.travelRefusal() }!!
        assertTrue(no, no.contains("older one"))
        var done = false
        c.m.travel(emptySet()) { done = true }; settled(c.m)
        assertFalse(done); assertEquals(setOf("Mail", "Bank", "Border"), c.titles()); assertEquals(LockModel.EUSYNC_REF, c.m.record!!.folderRef)
        assertTrue(File(c.data, "carry/vault").isDirectory)
    }
}
