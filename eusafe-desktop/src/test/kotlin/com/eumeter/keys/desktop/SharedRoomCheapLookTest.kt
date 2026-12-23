package com.eumeter.keys.desktop

import com.eumeter.eusync.core.CarryFolderTree
import com.eumeter.eusync.core.Digest
import com.eumeter.eusync.core.Endpoint
import com.eumeter.eusync.core.FileState
import com.eumeter.eusync.core.FileTree
import com.eumeter.eusync.core.PeoplePass
import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.core.PersonCode
import com.eumeter.keys.ui.LockModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * SHARED COLLECTIONS AND EUSYNC'S CHEAP LOOK (2026-12-22; docs/EUSYNC_SPEC.md §11, docs/EUSAFE.md §14.29). eusync
 * skips a room's people pass on a timed look when its change feed named nothing there AND nothing of eusafe's waits
 * on the device ([PeoplePass.waiting]: sizes and times of eusafe's carry folder against the last agreement). That is
 * only cheap, and only right, if eusafe keeps its half:
 *
 *  - a look, a refresh, a lock and an unlock with nothing new write NOTHING into the carry folder (else every look
 *    would find something "waiting" and list the room's storage as before);
 *  - every change eusafe makes to a shared collection DOES change a file there at once (else it would wait for the
 *    belt's full look, up to two hours, instead of going with the next look).
 *
 * Both eusafes and eusync's pass are the real ones; the room's storage is memory. Made-up people throughout.
 */
class SharedRoomCheapLookTest {
    @get:Rule val tmp = TemporaryFolder()

    /** A room's storage, in memory; every listing and every transfer counted. */
    private class Cloud : Endpoint {
        val files = sortedMapOf<String, ByteArray>(); private val dirs = sortedSetOf<String>()
        var lists = 0; var moved = 0
        override val rootRef = ""
        private fun at(d: String, n: String) = if (d.isEmpty()) n else "$d/$n"
        override fun list(dirRef: String): List<Endpoint.Entry> {
            lists++
            val under = (files.keys + dirs.map { "$it/" }).filter { dirRef.isEmpty() || it.startsWith("$dirRef/") }.map { if (dirRef.isEmpty()) it else it.removePrefix("$dirRef/") }.filter { it.isNotEmpty() }
            return under.filter { '/' in it }.map { it.substringBefore('/') }.distinct().map { Endpoint.Entry(at(dirRef, it), it, true, null) } +
                under.filter { '/' !in it }.map { Endpoint.Entry(at(dirRef, it), it, false, Digest.md5(files.getValue(at(dirRef, it)))) }
        }
        override fun download(ref: String): ByteArray { moved++; return files.getValue(ref) }
        override fun uploadNew(dirRef: String, name: String, bytes: ByteArray): Pair<String, String?> { moved++; files[at(dirRef, name)] = bytes; return at(dirRef, name) to Digest.md5(bytes) }
        override fun uploadUpdate(ref: String, bytes: ByteArray): String? { moved++; files[ref] = bytes; return Digest.md5(bytes) }
        override fun createDir(parentRef: String, name: String): String = at(parentRef, name).also { dirs += it }
        override fun delete(ref: String) { files.remove(ref) }
    }

    private val roomKey = "a made-up room"
    private val tag = PeoplePass.tag(roomKey)

    private fun waitFor(what: String, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + 20_000
        while (!cond()) { check(System.currentTimeMillis() < until) { stuck("timed out waiting for $what") }; Thread.sleep(20) }
    }

    /** A person's device: a real eusafe on throwaway folders, and eusync's people pass for the one room. */
    private inner class Person(name: String, val cloud: Cloud) {
        val data: File = tmp.newFolder("$name-data")
        private val phone = PhoneFlowTest.FakePhone(tmp.newFolder("$name-config"), data).also { it.hasFinger = false; it.eusync = true; it.eusyncSaysNone = true }
        val m = LockModel(phone, CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start() }
        private val agreed = HashMap<String, FileState>()
        private val kept = FileTree(tmp.newFolder("$name-kept"))
        private val carry get() = CarryFolderTree(File(data, "carry"))
        init {
            waitFor("welcome") { m.screen == LockModel.Screen.Welcome }
            m.begin(null)
            m.startVault((m.screen as LockModel.Screen.Start).phrase, "271828".toCharArray(), finger = false)
            waitFor("open") { m.screen == LockModel.Screen.Open }
            m.setPeopleCarry(true); waitFor("the yes") { m.peopleCarry == true }; settled()
            // eusync names the room, as its pass does before it carries
            PeoplePass.announce(carry, roomKey, "Flat 3")
        }
        fun settled() { Thread.sleep(60); waitFor("idle") { !m.busy } }
        fun <T> now(block: (com.eumeter.keys.core.VaultSession) -> T): T = runBlocking { m.changeNow(block) }!!
        /** What eusync asks before a timed look lists anything: does something of eusafe's wait here for this room? */
        // (read: as eusync's worker asks it, for a file whose size and time it cannot believe yet, eusync-core StatTrust)
        fun waiting(): Boolean = PeoplePass.waiting(carry.statAll(), roomKey, agreed, read = carry::read)
        /** The pass as the worker runs it when the look is wanted or something waits. Returns the listings it cost. */
        fun pass(): Int {
            val before = cloud.lists
            val o = PeoplePass.run(carry, roomKey, kept, cloud, agreed)
            assertFalse(o.error?.toString(), o.failed)
            return cloud.lists - before
        }
        /** eusafe's whole carry folder as names, sizes and times: what "nothing was written" is judged by. */
        fun stamp(): String = File(data, "carry").walkTopDown().filter { it.isFile }.map { "${it.relativeTo(data).path}:${it.length()}:${it.lastModified()}" }.sorted().joinToString("\n")
        fun look() { m.refresh(); settled() }
    }

    @Test fun eusafeWritesNothingWhenNothingChangedAndEveryChangeWaitsAtOnce() {
        val cloud = Cloud()
        val a = Person("ada", cloud); val b = Person("ben", cloud)
        a.now { it.setMyName("Ada") }; b.now { it.setMyName("Ben") }
        val ben = PersonCode.parse(b.m.myCode())!!
        val benUid = a.now { it.addPerson(ben, "words") }
        b.now { it.addPerson(PersonCode.parse(a.m.myCode())!!, "words") }
        a.now { it.setRoom(benUid, tag) }
        assertFalse("people and a room chosen, nothing shared yet: nothing waits", a.waiting())

        // Ada shares an entry: it waits at once, with no look of the folder needed to know
        val uid = runBlocking { a.m.saveNow(null, EntryDraft(title = "Alarm", user = "flat3", password = "first-code", urls = listOf("https://alarm.example.org"))) }!!
        val cid = a.now { it.shareEntry(uid, listOf(ben)) }
        assertTrue("a new collection waits", a.waiting())
        assertFalse("and only on the device that wrote it", b.waiting())
        a.pass()
        assertFalse("sent: nothing waits", a.waiting())
        assertTrue("only sealed lines went", cloud.files.filterKeys { it.endsWith(".eushare") }.values.all { bytes -> String(bytes).lineSequence().all { it.isBlank() || it.startsWith("ES") } })
        assertFalse(cloud.files.values.any { String(it).contains("first-code") || String(it).contains("Alarm") })

        // Ben's pass brings it; what eusync wrote into eusafe's folder is agreed as written and does not wait
        b.pass()
        assertFalse(b.waiting())
        b.look(); waitFor("the offer") { b.m.vault.offered.size == 1 }
        b.now { it.acceptShare(cid) }
        assertFalse("Ben's yes is kept in his own vault, not in the collection: nothing of the room's waits", b.waiting())
        a.pass(); a.look()
        assertFalse(a.waiting()); assertFalse(b.waiting())

        // NOTHING CHANGED: looks, a lock and an unlock, on both sides, write nothing into what eusync carries
        for (p in listOf(a, b)) {
            val before = p.stamp()
            repeat(3) { p.look() }
            p.m.lock(); waitFor("locked") { p.m.screen == LockModel.Screen.Locked && p.m.openState() == null }; Thread.sleep(150)
            assertEquals("a locked eusafe writes nothing", before, p.stamp())
            p.m.unlockTyped("271828".toCharArray()); waitFor("open again") { p.m.screen == LockModel.Screen.Open }; p.settled()
            p.look()
            assertEquals("nothing new, nothing written", before, p.stamp())
            assertFalse("so the timed look lists nothing for this room", p.waiting())
        }

        // Ben changes the shared entry: it waits on his device at once, and one pass carries it
        val got = b.m.vault.kept.single { it.share == cid }
        runBlocking { b.m.saveNow(got.uid, EntryDraft(title = "Alarm", user = "flat3", password = "bens-code", urls = listOf("https://alarm.example.org"))) }
        b.settled()
        assertTrue(b.waiting()); assertFalse(a.waiting())
        b.pass()
        assertFalse(b.waiting())
        a.pass(); a.look()
        waitFor("ben's change") { a.m.vault.kept.single { it.share == cid }.current.password == "bens-code" }
        assertFalse("taking it in wrote nothing eusync has to send back", a.waiting())

        // Ada takes Ben out: the lines that do it wait at once (they must not sit until the belt's full look)
        a.now { it.stopSharing(cid) }
        assertTrue("the removal waits", a.waiting())
        a.pass()
        assertFalse(a.waiting())
    }
}
