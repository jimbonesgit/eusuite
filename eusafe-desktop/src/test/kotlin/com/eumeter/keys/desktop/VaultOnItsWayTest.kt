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
import com.eumeter.keys.ui.Standing
import com.eumeter.keys.ui.standingOf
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
 * THE WHOLE WAY (2026-12-20, where the first person to follow the guide was stuck): a vault made in eusafe on a computer, sent
 * by eusync's own code, fetched to a phone that has nothing, opened with the 24 words; then a password changed on either side
 * and one Quick sync on each. Both eusafes and eusync's pass are the real ones; the record's folder is memory. Made-up throughout.
 */
class VaultOnItsWayTest {
    @get:Rule val tmp = TemporaryFolder()

    private class Cloud : Endpoint {
        val files = sortedMapOf<String, ByteArray>(); private val dirs = sortedSetOf<String>()
        var down = false; var lists = 0; var moved = 0
        override val rootRef = ""
        private fun at(d: String, n: String) = if (d.isEmpty()) n else "$d/$n"
        private fun net() { if (down) throw java.io.IOException("No internet connection") }
        override fun list(dirRef: String): List<Endpoint.Entry> {
            net(); lists++
            val under = (files.keys + dirs.map { "$it/" }).filter { dirRef.isEmpty() || it.startsWith("$dirRef/") }.map { if (dirRef.isEmpty()) it else it.removePrefix("$dirRef/") }.filter { it.isNotEmpty() }
            return under.filter { '/' in it }.map { it.substringBefore('/') }.distinct().map { Endpoint.Entry(at(dirRef, it), it, true, null) } +
                under.filter { '/' !in it }.map { Endpoint.Entry(at(dirRef, it), it, false, Digest.md5(files.getValue(at(dirRef, it)))) }
        }
        override fun download(ref: String): ByteArray { net(); moved++; return files.getValue(ref) }
        override fun uploadNew(dirRef: String, name: String, bytes: ByteArray): Pair<String, String?> { net(); moved++; files[at(dirRef, name)] = bytes; return at(dirRef, name) to Digest.md5(bytes) }
        override fun uploadUpdate(ref: String, bytes: ByteArray): String? { net(); moved++; files[ref] = bytes; return Digest.md5(bytes) }
        override fun createDir(parentRef: String, name: String): String { net(); return at(parentRef, name).also { dirs += it } }
        override fun delete(ref: String) { net(); files.remove(ref) }
    }

    /** A device: eusafe on throwaway folders, and the part of eusync that answers it and carries its folder. */
    private inner class Device(val name: String, val cloud: Cloud, phone: Boolean) {
        val data: File = tmp.newFolder("$name-data")
        private val config = tmp.newFolder("$name-config")
        private val kept = FileTree(tmp.newFolder("$name-kept"))
        private val agreed = HashMap<String, FileState>()
        var at = 0L; var why: String? = null; var asked = 0
        /** eusync on this device is slow to bring what the record holds: it says at once that a vault is stored there, and the files come so much later (ms; 0: at once). */
        @Volatile var late = 0L
        @Volatile private var coming = false
        /** A Quick sync's part that is the vault. */
        fun quick() {
            val o = VaultPass.run(File(data, "carry").takeIf { it.isDirectory }?.let(::CarryFolderTree), kept, cloud, agreed)
            why = VaultPass.problem(o); if (why == null) at = System.currentTimeMillis()
        }
        private fun said() = VaultCarry.State(true, false, File(data, "carry").takeIf { it.isDirectory }?.let { VaultPass.waiting(CarryFolderTree(it), agreed) }, at, why,
            stored = VaultPass.stored(agreed, at))
        private val base: LockPlatform = if (phone) PhoneFlowTest.FakePhone(config, data).also { it.hasFinger = false; it.eusync = true } else DesktopPlatform(config, data)
        val platform = object : LockPlatform by base {
            override val eusyncHere get() = true
            override suspend fun eusyncVault(carry: Boolean): VaultCarry.State? {
                if (late > 0 && at == 0L) {
                    if (carry && !coming) { coming = true; asked++; Thread { Thread.sleep(late); quick() }.apply { isDaemon = true }.start() }
                    // (as eusync says it while a first pass has listed the record and not fetched yet)
                    return VaultCarry.parse(VaultCarry.State(true, true, null, 0, null, stored = true).toJson())
                }
                if (carry) { asked++; quick() }; return VaultCarry.parse(said().toJson())
            }
        }
        val m = LockModel(platform, CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start() }
    }

    private fun until(what: String, ok: () -> Boolean) { val end = System.currentTimeMillis() + 15_000; while (!ok()) { check(System.currentTimeMillis() < end) { stuck("never: $what") }; Thread.sleep(15) } }
    private fun settled(m: LockModel) { Thread.sleep(60); until("settled") { !m.busy } }
    private fun pw(m: LockModel, title: String) = m.vault.live.firstOrNull { it.current.title == title }?.current?.password

    private fun computer(cloud: Cloud): Pair<Device, String> {
        val c = Device("computer", cloud, phone = false)
        until("welcome") { c.m.screen == LockModel.Screen.Welcome }
        c.m.begin(null); val ph = (c.m.screen as LockModel.Screen.Start).phrase; val words = ph.words().joinToString(" ")
        c.m.startVault(ph, "lantern river moss".toCharArray(), false); until("open") { c.m.screen == LockModel.Screen.Open && !c.m.busy }
        c.m.wordsWritten(c.m.takeFirstWords()!!); until("words") { c.m.record!!.wordsKept }
        runBlocking { c.m.saveNow(null, EntryDraft(title = "Mail", user = "ada", password = "one")) }; settled(c.m)
        return c to words
    }

    @Test fun aNewVaultReachesAnEmptyPhoneAndChangesGoBothWays() {
        val cloud = Cloud(); val (c, words) = computer(cloud)
        c.m.keepWithEusync(); until("sent by the press alone") { c.m.eusync?.sent == true }
        // asked twice: once to hear, freshly, that the record holds no vault yet (nothing is written there on a guess), once to send
        assertEquals(2, c.asked); assertTrue(cloud.files.keys.any { it.startsWith("eusuite/eulock/vault/") })
        assertTrue("nothing readable leaves", cloud.files.values.none { String(it).let { t -> "Mail" in t || "one\"" in t } })

        val p = Device("phone", cloud, phone = true); until("welcome") { p.m.screen == LockModel.Screen.Welcome }
        p.m.beginRecover()
        // what "Bring it with eusync" does: opens eusafe's side, then asks eusync
        assertTrue(runBlocking { p.m.keyIdsIn(LockModel.EUSYNC_REF) }.isNullOrEmpty())
        runBlocking { p.m.askEusync(carry = true) }
        val ids = runBlocking { p.m.keyIdsIn(LockModel.EUSYNC_REF) }!!; assertEquals(setOf(c.m.record!!.keyId), ids)
        p.m.establish(p.m.phraseFor(words, ids)!!.first, LockModel.EUSYNC_REF, LockModel.EUSYNC_LABEL)
        until("open on the phone") { p.m.screen is LockModel.Screen.Quick || p.m.screen == LockModel.Screen.Open }
        (p.m.screen as? LockModel.Screen.Quick)?.let { p.m.skipQuick(it.phrase) }; settled(p.m)
        assertEquals("one", pw(p.m, "Mail"))

        // changed on the computer, Quick sync there, Quick sync on the phone: there, with no lock and unlock
        fun change(from: Device, to: Device, now: String) {
            runBlocking { from.m.saveNow(from.m.vault.live.first { it.current.title == "Mail" }.uid, EntryDraft(title = "Mail", user = "ada", password = now)) }; settled(from.m)
            runBlocking { from.m.askEusync(carry = false) }; assertFalse("not sent yet, and said so", from.m.eusync!!.sent)
            from.quick(); to.quick(); runBlocking { to.m.lookForNews() }; until("$now on ${to.name}") { pw(to.m, "Mail") == now }
        }
        runBlocking { c.m.lookForNews(); p.m.lookForNews() }; settled(c.m); settled(p.m)
        change(c, p, "two"); change(p, c, "three"); change(c, p, "four")
        assertEquals("every version kept", 4, p.m.vault.live.first { it.current.title == "Mail" }.versions.size)

        // settled: a Quick sync moves nothing, and says it is sent
        repeat(2) { c.quick(); p.quick(); runBlocking { c.m.lookForNews(); p.m.lookForNews() }; settled(c.m); settled(p.m) }
        val moved = cloud.moved; val lists = cloud.lists; c.quick(); p.quick()
        assertEquals("no file moves", moved, cloud.moved); assertTrue("listings: ${cloud.lists - lists}", cloud.lists - lists <= 12)
        runBlocking { c.m.askEusync(carry = false) }; assertTrue(c.m.eusync!!.sent)
    }

    /**
     * 2026-12-24: a second device joined in the moment before eusync had brought the vault was refused at once
     * ("eusync hasn't said yet…") and sent to try again. A vault eusync says is on its way is waited for, as a change
     * of folder already waited; one that never comes is said as that, and nothing is written.
     */
    @Test fun aSecondDeviceJoinedBeforeEusyncBroughtTheVaultWaitsForIt() {
        val cloud = Cloud(); val (c, words) = computer(cloud)
        c.m.keepWithEusync(); until("sent") { c.m.eusync?.sent == true }
        val ph = { m: LockModel -> m.phraseFor(words, setOf(c.m.record!!.keyId))!!.first }
        // the files arrive a moment after the press
        val p = Device("phone", cloud, phone = true).also { it.late = 700 }; until("welcome") { p.m.screen == LockModel.Screen.Welcome }
        p.m.beginRecover()
        p.m.establish(ph(p.m), LockModel.EUSYNC_REF, LockModel.EUSYNC_LABEL)
        until("open on the phone, with no second try") { p.m.screen is LockModel.Screen.Quick || p.m.screen == LockModel.Screen.Open }
        (p.m.screen as? LockModel.Screen.Quick)?.let { p.m.skipQuick(it.phrase) }; settled(p.m)
        runBlocking { p.m.lookForNews() }; until("what the vault holds") { pw(p.m, "Mail") == "one" }
        // they never arrive in the time eusafe waits: said, and nothing written there or here
        val old = LockModel.EUSYNC_WAIT_MS
        LockModel.EUSYNC_WAIT_MS = 600
        try {
            val q = Device("tablet", cloud, phone = true).also { it.late = 60_000 }; until("welcome") { q.m.screen == LockModel.Screen.Welcome }
            q.m.beginRecover()
            q.m.establish(ph(q.m), LockModel.EUSYNC_REF, LockModel.EUSYNC_LABEL)
            until("said") { !q.m.busy && q.m.notice != null }
            assertTrue(q.m.notice, "hasn't reached this phone yet" in q.m.notice!! && "Nothing was changed" in q.m.notice!!)
            assertNull("no record was made", q.m.record); assertFalse(File(q.data, "carry").walkTopDown().any { it.isFile })
        } finally { LockModel.EUSYNC_WAIT_MS = old }
    }

    @Test fun offlineItIsNotCalledSentAndTheNextTryTakesIt() {
        val cloud = Cloud().also { it.down = true }; val (c, _) = computer(cloud)
        c.m.keepWithEusync(); until("answered") { c.m.eusyncAsked && !c.m.eusyncAsking }
        assertFalse(c.m.eusync!!.sent); assertTrue(c.m.eusync!!.why!!.isNotEmpty())
        val s = standingOf(c.m.eusync, true, false, "computer"); assertEquals("eusync could not take it", s.title); assertEquals(Standing.Todo.AGAIN, s.todo)
        // offline nothing is written into eusync's place on a guess (third pass, 2026-12-21): it says why, and the
        // vault stays where it was until the person presses again with eusync able to answer
        assertEquals("", c.m.record!!.folderRef); until("said why") { c.m.notice.orEmpty().contains("couldn't sync") }; assertEquals("", c.m.record!!.folderRef)
        cloud.down = false; c.m.keepWithEusync(); until("sent") { c.m.eusync?.sent == true }
        assertEquals(LockModel.EUSYNC_REF, c.m.record!!.folderRef)
    }

    @Test fun whatIsSaidAboutEusyncIsOnlyWhatItSaid() {
        fun say(s: VaultCarry.State?) = standingOf(s, asked = true, asking = false, d = "phone")
        assertFalse(say(null).sent); assertTrue(say(null).title.startsWith("Waiting"))
        assertEquals(Standing.Todo.OPEN, say(VaultCarry.State(false, false, null, 0)).todo)
        assertNull(say(VaultCarry.State(true, true, true, 0)).todo)
        assertEquals("Waiting for eusync to take it", say(VaultCarry.State(true, false, true, 5)).title)
        assertTrue(say(VaultCarry.State(true, false, false, 1_797_700_000_000)).let { it.sent && it.title.startsWith("Sent") })
        assertFalse("a vault never sent is not sent, whatever else holds", say(VaultCarry.State(true, false, false, 0)).sent)
    }
}
