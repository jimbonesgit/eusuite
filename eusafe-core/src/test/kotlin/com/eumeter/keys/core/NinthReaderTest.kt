package com.eumeter.keys.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.TimeUnit

/** THE NINTH HOSTILE READ (2026-12-26, docs/EUSAFE.md §14.54) and the lock between processes, with made-up vaults. Each test fails with its fix taken out. [TwoProcessesTest] is the same with real processes saving at once. */
class NinthReaderTest {
    @get:Rule val tmp = TemporaryFolder()
    private var now = 1_800_000_000_000L
    private val phrase = Phrase.generate()
    private val id = "aaaa000000000001"
    private val own = Layout.ownFile(id)
    private fun open(local: VaultFolder, sync: VaultFolder?) = VaultSession(VaultKeys.of(phrase), id, local, sync, { now += 5; now }).also { it.refresh() }
    private fun login(t: String, pw: String = "pw") = EntryDraft(title = t, user = "me", password = pw)
    private fun titles(s: VaultSession) = s.state.live.map { it.current.title }.toSet()

    /** Two eusafes of one device, each with what it had read itself: neither lowers what the other counted. */
    @Test fun twoAtOnceNeverLowerACount() {
        val dir = tmp.newFolder(); fun one() = open(FileFolder(dir), null)
        one().let { LocalSeals.raise(it, "device.json", 4); LocalSeals.raise(it, "bridge.json", 7) }
        val a = one(); val b = one()
        assertTrue(LocalSeals.raise(a, "bridge.json", 8)); assertTrue(LocalSeals.raise(b, "device.json", 5))
        val c = one(); assertEquals(8, LocalSeals.last(c.state, id, "bridge.json")); assertEquals(5, LocalSeals.last(c.state, id, "device.json"))
        assertFalse("an older file is not believed again", LocalSeals.reached(c, "bridge.json", 7))
        // and the next writing says the highest of each
        LocalSeals.raise(c, "device.json", 6); assertEquals("8", c.state.own(LocalSeals.uid(id))!!.current.field("bridge.json"))
        // written by an eusafe that lowered it, in its newest version: still the highest
        c.save(LocalSeals.uid(id), EntryDraft(kind = Breach.KIND, title = "x", fields = listOf(EntryVersion.Field("bridge.json", "2", false)))); assertEquals(8, LocalSeals.last(c.state, id, "bridge.json")); assertEquals(6, LocalSeals.last(c.state, id, "device.json"))
    }

    /** What another eusafe saves between this one's reading and its writing is kept, wherever it falls. */
    @Test fun aSaveThatFallsBetweenTheReadingAndTheWritingIsKept() {
        val dir = tmp.newFolder(); val sync = tmp.newFolder("sync", "eulock"); val other = VaultKeys.of(phrase); var n = 0L
        val base = FileFolder(dir); var armed = false
        fun theirs() = Seal.seal(other, Edits.next(null, "%032x".format(++n), "bbbb", n, now, login("theirs-$n"), false).toString().toByteArray(), Hard.Seeded(n))
        // (the folder is asked with this device's file already read: the other's save falls exactly there; and the folder has a line that is new here, so that the file IS written)
        val slow = object : VaultFolder by FileFolder(sync) { override fun openVault(name: String): java.io.InputStream? { if (armed && name == own) { base.appendVault(own, theirs()); FileFolder(sync).appendVault(own, theirs()) }; return FileFolder(sync).openVault(name) } }
        val s = open(base, slow); s.save(null, login("first")); armed = true
        s.save(null, login("mine")); s.refresh(); armed = false
        assertTrue(n >= 2)
        val after = open(FileFolder(dir), FileFolder(sync)); assertEquals(setOf("first", "mine") + (1..n).map { "theirs-$it" }, titles(after)); assertTrue(after.state.problems.toString(), after.state.problems.isEmpty())
        assertEquals("the folder has it all", base.readVault(own), FileFolder(sync).readVault(own))
    }

    /** A save builds on what another eusafe on this device saved meanwhile, and takes a number of its own; in a collection too. */
    @Test fun aSaveReadsWhatAnotherSavedMeanwhile() {
        val dir = tmp.newFolder(); val a = open(FileFolder(dir), null); val e = a.save(null, login("one")); a.setMyName("Ada"); val cid = a.createShare("Household"); val m = a.moveToShare(a.save(null, login("shared")), cid)
        val b = open(FileFolder(dir), null)
        a.save(e, null, marks = Marks(favourite = true)); b.save(e, login("one", "new")); a.save(m, login("shared", "2")); b.save(m, login("shared", "3"))
        val c = open(FileFolder(dir), null)
        assertTrue(c.state.problems.toString(), c.state.problems.isEmpty()); assertEquals("new", c.state.entry(e)!!.current.password); assertTrue("the other's mark is not undone", c.state.entry(e)!!.current.favourite)
        assertEquals(listOf("pw", "2", "3"), c.state.entry(m)!!.versions.map { it.password })
        val seqs = c.state.entries.filter { it.share == null }.flatMap { it.versions }.map { it.seq }; assertEquals(seqs.size, seqs.toSet().size)
    }

    /** An eusafe from before the lock writes the whole file from what it had read: what this one saved comes back, and not into a copy made anew. */
    @Test fun whatAnOlderEusafeWroteOverComesBack() {
        val dir = tmp.newFolder(); val f = FileFolder(dir); val a = open(f, null); a.save(null, login("first")); val old = f.readVault(own)!!
        a.save(null, login("second")); f.writeVault(own, old); a.refresh()
        assertEquals(setOf("first", "second"), titles(open(f, null)))
        f.writeVault(own, old); a.save(null, login("third")); a.refresh(); assertEquals(setOf("first", "second", "third"), titles(open(f, null)))
        // the copy made anew, as for a trip: nothing of before is put back into it
        val cut = Seal.seal(VaultKeys.of(phrase), Edits.next(null, "c".repeat(32), id, 99, now, login("taken along"), false).toString().toByteArray(), Hard.Seeded(5)) + "\n"
        f.writeVault(own, cut); a.refresh(); a.refresh(); assertEquals(cut, f.readVault(own)); assertEquals(setOf("taken along"), titles(open(f, null)))
        f.deleteVault(own); a.refresh(); assertEquals(null, f.readVault(own))
    }

    private fun holder(file: File, how: String): Process {
        val p = ProcessBuilder(File(System.getProperty("java.home"), "bin/java").path, "-cp", System.getProperty("java.class.path"), "com.eumeter.keys.core.LockHolder", file.path, how).redirectErrorStream(true).start()
        assertEquals("HELD", p.inputStream.bufferedReader().readLine()); return p
    }

    /** One that died holding the turn holds nobody up; one that lives and does not let go holds nobody up for long: the save is kept, and nothing is written over. */
    @Test fun neitherADeadNorAHungHolderKeepsAPersonFromSaving() {
        val dir = tmp.newFolder(); val sync = tmp.newFolder("sync", "eulock"); val s = open(FileFolder(dir), FileFolder(sync)); s.save(null, login("first"))
        val dead = holder(File(dir, VaultFolder.WRITING), "hold"); dead.destroyForcibly().waitFor(10, TimeUnit.SECONDS)
        var t = System.nanoTime(); s.save(null, login("after a dead one")); assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t) < 3_000)
        val hung = holder(File(dir, VaultFolder.WRITING), "hold")
        try {
            t = System.nanoTime(); s.save(null, login("beside a hung one")); assertTrue("waited, and not for ever", TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t) in 4_000..20_000)
            t = System.nanoTime(); s.save(null, login("and another")); assertTrue("not as long again", TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t) < 4_000)
            assertEquals(4, open(FileFolder(dir), null).state.live.size)
            assertFalse("nothing certain while another holds it", FileFolder(dir).alone(VaultFolder.WRITING) { it })
        } finally { hung.destroyForcibly().waitFor(10, TimeUnit.SECONDS) }
        assertTrue(FileFolder(dir).alone(VaultFolder.WRITING) { it }); s.refresh(); assertFalse(s.pending); assertEquals(FileFolder(dir).readVault(own), FileFolder(sync).readVault(own))
    }

    /**
     * The desktop helper's loss: no folder; one eusafe has read the file and stands still, another saves without the turn, is told
     * "saved" and ends; the first goes on and writes over it, at once after whatever last look it takes. In a collection too.
     */
    @Test fun aHolderThatStoodStillWritesOverNothingThatWasSavedMeanwhile() {
        val dir = tmp.newFolder(); val f = FileFolder(dir); val a = open(f, null); a.save(null, login("first")); a.setMyName("Ada"); val cid = a.createShare("Household"); val m = a.moveToShare(a.save(null, login("shared")), cid)
        val share = Sharing.ownFile(id); val read = f.readVault(own)!!; val readShare = f.readShare(cid, share)!!; val before = a.state.live.size
        val hung = holder(File(dir, VaultFolder.WRITING), "hold")
        try {
            val b = open(f, null); repeat(3) { b.save(null, login("meanwhile-$it")) }; b.save(m, login("shared", "2"))
            assertEquals("seen at once by any that opens", before + 3, open(f, null).state.live.size)
        } finally {
            // (stopped as long as it liked, it writes the whole of what it had read)
            f.writeVault(own, read); f.writeShare(cid, share, readShare); hung.destroyForcibly().waitFor(10, TimeUnit.SECONDS)
        }
        val c = open(f, null)
        assertEquals(setOf("first", "shared", "meanwhile-0", "meanwhile-1", "meanwhile-2"), c.state.logins.map { it.current.title }.toSet()); assertEquals("2", c.state.entry(m)!!.current.password)
        assertTrue(c.state.problems.toString(), c.state.problems.isEmpty()); c.save(m, login("shared", "3"))
        assertEquals("brought home, and nothing left beside", listOf(own), f.vaultFiles()); assertEquals(listOf(share), f.shareFiles(cid)); assertEquals(5, open(f, null).state.logins.size); assertEquals("3", open(f, null).state.entry(m)!!.current.password)
    }

    /** What waits in a file of its own is not in the folder yet, and that is said; the next look brings it there, in this device's own file. */
    @Test fun whatWasSavedWithoutATurnReachesTheFolderAtTheNextLook() {
        val dir = tmp.newFolder(); val sync = tmp.newFolder("sync", "eulock"); val s = open(FileFolder(dir), FileFolder(sync)); s.save(null, login("first"))
        val news = Seal.seal(VaultKeys.of(phrase), Edits.next(null, "9".repeat(32), "cccc", 1, now, login("from the folder"), false).toString().toByteArray(), Hard.Seeded(8))
        val hung = holder(File(dir, VaultFolder.WRITING), "hold"); val was = FileFolder(dir).readVault(own)
        try {
            FileFolder(sync).appendVault(own, news); s.refresh(); assertEquals("the whole file is not written while another holds the turn", was, FileFolder(dir).readVault(own)); assertTrue(s.pending)
            s.save(null, login("meanwhile")); s.refresh(); assertTrue(s.pending); assertEquals(was, FileFolder(dir).readVault(own)); assertEquals(setOf("first", "meanwhile"), titles(s)) } finally { hung.destroyForcibly().waitFor(10, TimeUnit.SECONDS) }
        s.refresh(); assertFalse(s.pending); assertEquals(listOf(own), FileFolder(sync).vaultFiles()); assertEquals(listOf(own), FileFolder(dir).vaultFiles())
        assertEquals(setOf("first", "meanwhile", "from the folder"), titles(open(FileFolder(tmp.newFolder()), FileFolder(sync))))
    }

    /** The computer helper's second look: what an older eusafe carried to the folder under its long name goes once it says nothing new; and a line brought home for another is put back like one's own. */
    @Test fun whatWasCarriedUnderALongNameGoesAndALineBroughtHomeIsRemembered() {
        val dir = tmp.newFolder(); val sync = tmp.newFolder("sync", "eulock"); val f = FileFolder(dir); val there = FileFolder(sync); val s = open(f, there); s.save(null, login("first"))
        val aside = OneWriter.asideOf(own, Layout.EXT); val line = Seal.seal(VaultKeys.of(phrase), Edits.next(null, "a".repeat(32), id, 50, now, login("another's"), false).toString().toByteArray(), Hard.Seeded(6)) + "\n"
        val strange = OneWriter.asideOf("bbbb000000000001.eulock", Layout.EXT); there.writeVault(strange, line)
        f.writeVault(aside, line); there.writeVault(aside, line); val before = f.readVault(own)!!
        s.refresh(); assertEquals(setOf("first", "another's"), titles(s)); assertFalse(aside in f.vaultFiles()); assertFalse(aside in there.vaultFiles()); assertTrue("not another device's", strange in there.vaultFiles())
        f.writeVault(own, before); there.writeVault(own, before); there.deleteVault(strange); s.refresh()
        assertEquals(setOf("first", "another's"), titles(open(f, null)))
        // one that says something of its own is taken in first, and goes at the look after
        val more = Seal.seal(VaultKeys.of(phrase), Edits.next(null, "b".repeat(32), id, 51, now, login("only there"), false).toString().toByteArray(), Hard.Seeded(7)) + "\n"
        there.writeVault(aside, more); s.refresh(); assertTrue("only there" in titles(s)); repeat(2) { s.refresh() }
        assertTrue("only there" in titles(open(FileFolder(tmp.newFolder()), there)))
    }

    /** The lock's files are in the device's own copy alone, are empty, and are taken for nothing of the vault; where none can be made, saving goes on. */
    @Test fun theLockLeavesNothingInTheFolderAndIsNoCondition() {
        val dir = tmp.newFolder(); val sync = tmp.newFolder("sync", "eulock"); val s = open(FileFolder(dir), FileFolder(sync)); s.save(null, login("one")); s.refresh()
        assertTrue(sync.walkTopDown().none { it.name.startsWith(".") }); assertEquals(0L, File(dir, VaultFolder.WRITING).length()); assertEquals(listOf(own), FileFolder(dir).vaultFiles())
        val odd = tmp.newFolder(); File(odd, VaultFolder.WRITING).mkdirs(); File(odd, VaultFolder.SENDING).mkdirs()
        val o = open(FileFolder(odd), null); val t = System.nanoTime(); o.save(null, login("two")); assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t) < 2_000); assertEquals(setOf("two"), titles(open(FileFolder(odd), null)))
        assertEquals("as before there was a lock: in its own file", listOf(own), FileFolder(odd).vaultFiles())
        // the same turn inside itself, and two threads of one process one after the other
        val f = FileFolder(dir); assertTrue(f.alone(VaultFolder.WRITING) { f.alone(VaultFolder.WRITING) { it } })
        var inside = 0; var most = 0; val m = Any()
        (1..8).map { Thread { repeat(20) { f.alone(VaultFolder.WRITING) { synchronized(m) { inside++; most = maxOf(most, inside) }; Thread.sleep(1); synchronized(m) { inside-- } } } }.also { it.start() } }.forEach { it.join() }
        assertEquals(1, most)
    }

    /** A trip's cut is refused where another eusafe on this device saved something the folder was not asked about. */
    @Test fun aTripTakesNothingAwayThatWasSavedMeanwhile() {
        val dir = tmp.newFolder(); val sync = tmp.newFolder("sync", "eulock"); val base = FileFolder(dir)
        val line = Seal.seal(VaultKeys.of(phrase), Edits.next(null, "d".repeat(32), "bbbb", 1, now, login("theirs"), false).toString().toByteArray(), Hard.Seeded(9))
        val k = open(base, FileFolder(sync)).let { val u = it.save(null, login("one")); it.refresh(); u }; val before = open(base, null).state.live.size
        // (the last thing asked of the folder before the cut is what files it has)
        val g = open(base, object : VaultFolder by FileFolder(sync) { var asked = 0; override fun blobs(): List<VaultFolder.BlobInfo> { if (Throwable().stackTrace.any { it.methodName == "travel" } && Throwable().stackTrace.none { it.methodName == "refresh" } && asked++ == 0) base.appendVault(own, line); return FileFolder(sync).blobs() } })
        try { g.travel(setOf(k)); fail("cut") } catch (e: IllegalStateException) { assertTrue(e.message, "another eusafe on this device" in e.message!!) }
        assertEquals(before + 1, open(base, null).state.live.size)
    }

    /** Finding 6: marks nobody sees do not go into a login's name and user with a code. */
    @Test fun aCodesNameIsCleanedBeforeItIsALoginsName() {
        val k = OtpScan.read("otpauth://totp/Bank%E2%80%AE%E2%80%8B%0A:ada%E2%80%AE?secret=JBSWY3DPEHPK3PXP&issuer=Bank%E2%80%AE%E2%80%8B%0A") as OtpScan.Result.Key
        assertEquals("Bank", k.title); assertEquals("ada", k.account)
        val long = OtpScan.read("otpauth://totp/" + "A".repeat(1_500) + "?secret=JBSWY3DPEHPK3PXP") as OtpScan.Result.Key; assertTrue(long.title.length <= 512)
        assertEquals("caf\u00e9 \u6f22\u5b57", (OtpScan.read("otpauth://totp/x?secret=JBSWY3DPEHPK3PXP&issuer=caf%C3%A9%20%E6%BC%A2%E5%AD%97") as OtpScan.Result.Key).title)
    }
}

/** A process that takes the turn to write and does not let go. */
object LockHolder {
    @JvmStatic fun main(a: Array<String>) { OneWriter.held(File(a[0])) { sure -> println(if (sure) "HELD" else "NOT"); System.out.flush(); Thread.sleep(60_000) } }
}
