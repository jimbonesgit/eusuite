package com.eumeter.keys.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.math.BigInteger
import java.util.Base64

/**
 * THE SEVENTH HOSTILE READ (2026-12-25, docs/EUSAFE.md §14.51): its probes, kept, with made-up people (Ada, Ben) and
 * made-up files. Each test fails with its fix taken out.
 */
class SeventhReaderTest {
    @get:Rule val tmp = TemporaryFolder()

    private var now = 1_800_000_000_000L
    private var seeds = 1L
    private var devs = 0
    private val room by lazy { tmp.newFolder("room") }
    private val bound = HashSet<String>()
    private val ADA = 1; private val BEN = 2

    private fun entropy(who: Int) = ByteArray(32) { (it * 29 + who * 11 + 3).toByte() }

    private inner class Dev(val who: Int, val folder: File, val wrap: (VaultFolder) -> VaultFolder = { it }) {
        val id = "%016x".format(0xe0000000L + devs++)
        val local: File = tmp.newFolder()
        val keys get() = VaultKeys.of(entropy(who))
        var s: VaultSession = open()
        fun open(): VaultSession = VaultSession(keys, id, FileFolder(local), wrap(FileFolder(folder)), { now += 7; now }, Hard.Seeded(seeds++)).also {
            it.shareFolders = listOf(ShareDirs(room, only = { bound })); it.refresh(); s = it
        }
        fun sync() = s.refresh()
    }

    private fun login(title: String, pw: String = "pw-$title") = EntryDraft(title = title, user = "me", password = pw, urls = listOf("https://$title.example.com"))

    /** Ada's collection A ("Household") with Ben in it, holding one entry Ada moved there; and Ben's own ("Ben's"), which Ada joined. */
    private inner class Scene {
        val a = Dev(ADA, tmp.newFolder()); val b = Dev(BEN, tmp.newFolder())
        val ben: Person; val ada: Person; val cidA: String; val cidB: String; val own: String; val sid: String
        init {
            a.s.setMyName("Ada"); b.s.setMyName("Ben")
            ben = PersonCode.parse(b.s.myCode())!!; ada = PersonCode.parse(a.s.myCode())!!
            a.s.addPerson(ben, "words"); b.s.addPerson(ada, "words")
            cidA = a.s.createShare("Household")
            own = a.s.save(null, login("router", "old-pw")); sid = a.s.moveToShare(own, cidA)
            a.s.changeShare(cidA, add = listOf(ben)); bound += cidA
            a.sync(); b.sync(); b.s.acceptShare(cidA)
            cidB = b.s.createShare("Ben's"); b.s.changeShare(cidB, add = listOf(ada)); bound += cidB
            sync(); a.s.acceptShare(cidB); a.sync()
        }
        fun sync() { a.sync(); b.sync(); a.sync() }
    }

    private fun tree(f: File) = f.walkTopDown().filter { it.isFile }.associate { it.path to it.readText() }

    // ---- 2: hidden entries --------------------------------------------------------------------------------------

    /** The reader's `r7_hideAtScale`: many entries hidden make ONE sentence, apart from the lines that could not be read, with the way out; leaving brings all back. */
    @Test fun entriesHiddenAtScaleAreOnePieceOfNewsAndLeavingBringsThemBack() {
        val t = Scene(); val n = 60
        val ids = (0 until n).map { i -> "%032x".format(0x1000 + i) }
        for ((i, id) in ids.withIndex()) t.b.s.shares.save(t.cidA, id, login("site$i"), false, null, null)
        t.sync()
        assertEquals(n + 1, t.a.s.state.logins.size)
        t.a.s.changeShare(t.cidA, remove = setOf(t.ben.eKey)); t.sync()
        for ((i, id) in ids.withIndex()) t.b.s.shares.save(t.cidB, id, login("site$i", "bens"), false, null, null)
        t.sync()
        val st = t.a.s.state
        assertEquals("only what Ada moved there herself is left", 1, st.logins.size)
        val h = st.hidden.single()
        assertEquals(HiddenEntries.Why.EITHER, h.why); assertEquals(n, h.count)
        assertEquals(setOf(t.cidA, t.cidB), h.from.map { it.cid }.toSet())
        assertTrue(h.said, h.said.startsWith("$n entries are hidden because") && "Household" in h.said && "Ben's" in h.said && h.said.length < 140)
        assertTrue(h.whatToDo, "cannot be changed until you leave one" in h.whatToDo)
        assertTrue("Ada made Household: she is not told to leave it", h.from.single { it.cid == t.cidA }.mine && !h.from.single { it.cid == t.cidB }.mine)
        assertEquals("nothing of it among the lines that could not be read", emptyList<String>(), st.problems)
        assertEquals(st.hidden, st.hiddenNews)
        // the password change is refused, in words that say how to get on with it; with no place said it is refused too, and nothing is written
        val before = tree(t.a.local)
        for (place in listOf(t.cidA, null, VaultSession.VAULT)) try { t.a.s.save(ids[0], login("site0", "typed"), openedIn = place); fail("saved ($place)") } catch (e: VaultSession.MovedSinceOpened) {
            assertTrue(e.message, "more than one shared collection claims it" in e.message!! && "which to leave" in e.message!!)
        }
        try { t.a.s.delete(ids[0]); fail("deleted") } catch (_: VaultSession.MovedSinceOpened) {}
        assertEquals(before, tree(t.a.local))
        t.a.s.leaveShare(t.cidB)
        // (back at once, and filled once she says they are the right ones: §14.54)
        assertEquals(n + 1, t.a.s.state.kept.size); assertEquals(1, t.a.s.state.logins.size); assertEquals(HiddenEntries.Why.UNSURE, t.a.s.state.hidden.single().why)
        t.a.s.vouch(t.cidA, listOf(t.cidB))
        assertEquals(n + 1, t.a.s.state.logins.size); assertTrue(t.a.s.state.hidden.isEmpty())
        t.a.s.save(ids[0], login("site0", "new"), openedIn = t.cidA)
        assertTrue(t.b.also { it.sync() }.s.shares.views.values.flatMap { it.entries }.flatMap { it.versions }.none { it.password == "new" })
    }

    /** An entry this person signed a version of (as every released build's move does) is held by that collection, with no word "to"; and that hand cannot be carried into another collection. */
    @Test fun theCollectionThisPersonWroteTheEntryInKeepsItAndNobodyCanBorrowTheirHand() {
        val t = Scene()
        // Ben's own making in A, which Ada once edited; and one she never touched
        val touched = "a".repeat(32); val not = "b".repeat(32)
        for (id in listOf(touched, not)) t.b.s.shares.save(t.cidA, id, login("made-by-ben-$id".take(20)), false, null, null)
        t.sync()
        t.a.s.save(touched, login("nas", "adas"), openedIn = t.cidA); t.sync()
        for (id in listOf(touched, not)) t.b.s.shares.save(t.cidB, id, login("shadow", "bens"), false, null, null)
        // Ada's own signed lines, lifted out of A and put into B's files
        val lifted = FileFolder(t.a.local).readShare(t.cidA, Sharing.ownFile(t.a.id))!!.lines().filter { it.startsWith(Sharing.ENTRY_LINE) }
        assertTrue(lifted.isNotEmpty())
        val into = File(File(room, t.cidB), Sharing.ownFile(t.b.id))
        into.appendText(lifted.joinToString("") { it.replaceFirst(t.cidA, t.cidB) + "\n" } + lifted.joinToString("") { it + "\n" })
        t.sync()
        val st = t.a.s.state
        assertEquals(t.cidA, st.entry(touched)!!.share); assertEquals("adas", st.entry(touched)!!.current.password)
        assertNull(st.entry(not))
        assertEquals(listOf(HiddenEntries.Why.EITHER to 1, HiddenEntries.Why.CLAIMED to 1), st.hidden.map { it.why to it.count })
        val c = st.hidden.last()
        assertEquals(listOf(t.cidB), c.from.map { it.cid }); assertEquals(t.cidA, c.shownIn!!.cid)
        assertTrue(c.said, "1 entry of “Ben's” is hidden" in c.said && "Household" in c.said)
        t.a.s.save(touched, login("nas", "adas-2"), openedIn = t.cidA)
        assertTrue(t.a.s.shares.views[t.cidB]!!.entries.flatMap { it.versions }.none { it.password == "adas-2" })
    }

    /** What the vault itself holds under a collection's id is shown, and said where the collection is, not as news on home. */
    @Test fun aCollectionsEntryUnderAVaultIdIsNotNewsOnHome() {
        val t = Scene(); val mine = t.a.s.save(null, login("bank", "mine"))
        t.b.s.shares.save(t.cidA, mine, login("bank", "bens"), false, null, null); t.sync()
        val st = t.a.s.state
        assertEquals(HiddenEntries.Why.VAULT, st.hidden.single().why); assertTrue(st.hiddenNews.isEmpty()); assertTrue(st.problems.isEmpty())
        assertEquals("mine", st.entry(mine)!!.current.password)
    }

    /** Ending a collection takes back what is IN IT, by place: an entry of another collection standing under one of its ids stays where it is. */
    @Test fun endingACollectionNeverMovesAnotherCollectionsEntry() {
        val t = Scene()
        val c = t.a.s.createShare("Ada's other"); t.a.s.changeShare(c, add = listOf(t.ben)); bound += c
        t.sync(); t.b.s.acceptShare(c)
        t.b.s.shares.save(c, t.sid, login("router", "bens"), false, null, null); t.sync()
        assertEquals(t.cidA, t.a.s.state.entry(t.sid)!!.share); assertEquals(listOf(c), t.a.s.state.hidden.single().from.map { it.cid })
        t.a.s.stopSharing(c)
        val st = t.a.s.state
        assertFalse("not taken out of it", st.entry(t.sid)!!.deleted); assertTrue("nor back into the vault", st.own(t.own)!!.deleted)
        assertEquals("still in Household", t.cidA, st.entry(t.sid)!!.share); assertEquals("old-pw", st.entry(t.sid)!!.current.password)
        assertTrue(st.own.none { it.versions.any { v -> v.password == "bens" } })
    }

    // ---- 8: a shadow and the vault's own history -----------------------------------------------------------------

    /**
     * The reader's `r7_leftCollectionShadowHidesTheBin`: A left, Ben's shadow of the moved entry is no reason to keep Ada's
     * own old entry out of Deleted, is not given her history, and is never written into it. With the word "to" and,
     * as a released build wrote it, without.
     */
    @Test fun afterLeavingACollectionAShadowTakesNeitherTheOldEntryNorItsHistory() {
        for (released in listOf(false, true)) {
            val t = Scene()
            var own = t.own; var moved = t.sid
            if (released) {
                own = t.a.s.save(null, login("nas", "n1")); moved = "c".repeat(32)
                val h = t.a.s.state.entry(own)!!
                t.a.s.shares.save(t.cidA, moved, EntryDraft.of(h.current), false, null, null)
                val json = Edits.next(h.current, own, t.a.id, (t.a.s.state.maxSeq[t.a.id] ?: 0L) + 1, now + 1, null, true).put("moved", moved)
                FileFolder(t.a.local).appendVault(Layout.ownFile(t.a.id), Seal.seal(t.a.keys, json.toString().toByteArray(), Hard.Seeded(77)))
                t.a.open(); t.sync()
                assertEquals("the old line still finds its entry", own, t.a.s.state.before(t.a.s.state.entry(moved)!!)!!.uid)
                assertTrue(t.a.s.state.binShown.none { it.uid == own })
            }
            t.b.s.shares.save(t.cidB, moved, login("router", "bens"), false, null, null); t.sync()
            assertEquals("A holds it", t.cidA, t.a.s.state.entry(moved)!!.share)
            t.a.s.leaveShare(t.cidA)
            val st = t.a.s.state
            assertEquals(t.cidB, st.entry(moved)!!.share)
            assertTrue("released=$released: the old entry is under Deleted again", st.binShown.any { it.uid == own })
            assertNull("the shadow has no history of hers", st.before(st.entry(moved)!!))
            val versions = st.entry(own)!!.versions.size
            assertTrue("in doubt until she says it is right (§14.54)", moved in st.unsure); t.a.s.vouch(t.cidB, listOf(t.cidA))
            val taken = t.a.s.moveToVault(moved)
            assertNotEquals(own, taken)
            assertEquals("nothing was written into her entry", versions, t.a.s.state.entry(own)!!.versions.size)
            assertTrue(t.a.s.state.entry(own)!!.deleted)
        }
    }

    // ---- 3: rubbish, the two ways round ---------------------------------------------------------------------------

    private fun junk(keys: VaultKeys, n: Int, seed: Long, tag: String = "EL1"): String {
        val r = Hard.rng(seed); val b = ByteArray(60)
        return buildString(n * 110) { repeat(n) { r.nextBytes(b); append(tag).append(' ').append(keys.keyId).append(' ').append(Base64.getEncoder().encodeToString(b)).append('\n') } }
    }

    /** The reader's `r7_junkAsLaterFormat`: "EL2 …" lines in a folder whose header says format 1 are not copied and not put back, and are said as what they may be. */
    @Test fun linesDressedAsALaterFormatAreNotCopiedNorPutBack() {
        val a = Dev(ADA, tmp.newFolder()); a.s.save(null, login("kept"))
        val names = (1..3).map { "aaaaaaaaaaaaaaa$it.eulock" }; val f = FileFolder(a.folder)
        names.forEachIndexed { i, n -> f.writeVault(n, junk(a.keys, 30_000, 5L + i, "EL2")) }
        a.sync()
        assertTrue(FileFolder(a.local).vaultFiles().none { it in names })
        assertTrue(a.s.state.problems.toString(), a.s.state.problems.single().let { p -> names.all { it in p } && "newer eusafe" in p })
        val t0 = System.nanoTime(); a.sync(); val ms = (System.nanoTime() - t0) / 1_000_000
        assertTrue("a later look took $ms ms", ms < 1_500)
        names.forEach { File(File(a.folder, Layout.VAULT), it).delete() }
        a.sync()
        assertTrue(f.vaultFiles().none { it in names }); assertTrue(a.s.state.problems.isEmpty()); assertEquals(1, a.s.state.kept.size)
        // what an earlier eusafe took of such a file stays on this device (it may be a newer eusafe's), and is not put back
        FileFolder(a.local).writeVault(names[0], junk(a.keys, 20, 9, "EL2")); a.sync()
        assertTrue(names[0] in FileFolder(a.local).vaultFiles()); assertFalse(names[0] in f.vaultFiles())
        // among lines that open, not even a few are carried along (§14.54): they stay in the folder
        val b = Dev(ADA, a.folder); b.s.save(null, login("from-b"))
        f.writeVault(Layout.ownFile(b.id), f.readVault(Layout.ownFile(b.id)) + junk(a.keys, 3, 10, "EL7")); a.sync()
        assertEquals(1, FileFolder(a.local).readVault(Layout.ownFile(b.id))!!.lineSequence().count { it.isNotBlank() }); assertEquals(4, f.readVault(Layout.ownFile(b.id))!!.lineSequence().count { it.isNotBlank() })
    }

    /** The reader's `r7_junkInOwnFile`: the folder's copy of this device's own file adds nothing but lines that open, and is put right at once. */
    @Test fun theFoldersCopyOfThisDevicesOwnFileAddsOnlyWhatOpens() {
        val a = Dev(ADA, tmp.newFolder()); val uid = a.s.save(null, login("kept"))
        val own = Layout.ownFile(a.id); val f = FileFolder(a.folder); val l = FileFolder(a.local)
        val mine = l.readVault(own)!!
        // a line of its own that only the folder still has (this device lost the end of its file), among 60,000 that open with nothing
        val lost = Seal.seal(a.keys, Edits.next(null, "d".repeat(32), a.id, 9, now, login("lost-here"), false).toString().toByteArray(), Hard.Seeded(4))
        f.writeVault(own, junk(a.keys, 30_000, 1) + mine + lost + "\n" + junk(a.keys, 30_000, 2))
        a.sync()
        assertEquals("this device's copy took the one line that opens", mine + lost + "\n", l.readVault(own))
        assertEquals("and the folder's is as this device's", l.readVault(own), f.readVault(own))
        assertEquals("lost-here", a.s.state.entry("d".repeat(32))!!.current.title); assertTrue(a.s.state.problems.isEmpty())
        f.writeVault(own, f.readVault(own) + junk(a.keys, 5, 3))
        a.s.save(uid, login("kept", "2"), openedIn = VaultSession.VAULT)
        assertEquals("a save writes none of it back", l.readVault(own), f.readVault(own)); assertEquals(3, f.readVault(own)!!.lines().count { it.isNotBlank() })
        // a copy that was filled with it under an earlier eusafe is let go of it; a few damaged lines are not rubbish, and stay, said
        l.writeVault(own, l.readVault(own) + junk(a.keys, 5_000, 6)); a.open()
        assertEquals(3, l.readVault(own)!!.lines().count { it.isNotBlank() }); a.sync(); assertEquals(l.readVault(own), f.readVault(own))
        l.writeVault(own, l.readVault(own) + junk(a.keys, 4, 7)); a.open()
        assertEquals(7, l.readVault(own)!!.lines().count { it.isNotBlank() }); assertTrue(a.s.state.problems.single().contains("4 lines damaged"))
    }

    /** Of another device's file with many lines that do not open, what opens is taken and the rest left; no file of the folder's is ever read whole. */
    @Test fun whatOpensIsTakenHoweverMuchRubbishIsBesideItAndNoFileIsReadWhole() {
        val whole = ArrayList<String>()
        val a = Dev(ADA, tmp.newFolder()) { f -> object : VaultFolder by f { override fun readVault(name: String): String? { whole += name; return f.readVault(name) } } }
        val b = Dev(ADA, a.folder); val uid = b.s.save(null, login("from-b"))
        val name = Layout.ownFile(b.id); val f = FileFolder(a.folder); val real = f.readVault(name)!!
        f.writeVault(name, junk(a.keys, 20_000, 1) + real)
        a.sync()
        assertEquals("from-b", a.s.state.entry(uid)!!.current.title)
        assertEquals(real, FileFolder(a.local).readVault(name))
        assertTrue(a.s.state.problems.single(), name in a.s.state.problems.single() && "What opens was taken" in a.s.state.problems.single())
        val t0 = System.nanoTime(); a.sync(); val ms = (System.nanoTime() - t0) / 1_000_000
        assertTrue("a later look took $ms ms", ms < 1_000); assertEquals("said for as long as it is so", 1, a.s.state.problems.size)
        assertEquals("the owner's file is its owner's: not written over", real.length + junk(a.keys, 20_000, 1).length, f.readVault(name)!!.length)
        // the same file with one more real line is looked at anew
        b.s.save(null, login("second")); f.writeVault(name, junk(a.keys, 20_000, 1) + f.readVault(name)!!); a.sync()
        assertTrue(a.s.state.kept.any { it.current.title == "second" })
        assertEquals("never read whole", emptyList<String>(), whole)
    }

    /** The ceilings count what does not open: a device's honest file past both (large imports) is read to its end, and rubbish stops the reading. */
    @Test fun anHonestFileHasNoCeilingAndRubbishHas() {
        val n = Layout.MAX_FILE_LINES + 5_000
        val honest = (0 until n).asSequence().map { "good $it\n" }
        fun stream(s: Sequence<String>) = java.io.SequenceInputStream(java.util.Collections.enumeration(s.chunked(5_000).map { it.joinToString("").byteInputStream() as java.io.InputStream }.toList()))
        val judge = { l: String -> if (l.startsWith("good")) LineTake.Judged.OPENS else LineTake.Judged.DAMAGED }
        LineTake.take(stream(honest), emptySet(), judge = judge).let { assertEquals(n, it.lines.size); assertFalse(it.stopped); assertTrue(it.asWritten); assertEquals(0, it.strays) }
        LineTake.take(stream((0 until n).asSequence().map { "bad $it\n" } + honest.take(5)), emptySet(), judge = judge).let { assertTrue(it.stopped); assertTrue(it.lines.isEmpty()) }
        // one real line repeated without end is not honest either
        LineTake.take(stream((0 until n).asSequence().map { "good 1\n" }), emptySet(), judge = judge).let { assertTrue(it.stopped); assertEquals(1, it.lines.size) }
        // and by size: one line longer than any file may be is never gathered
        var asked = 0
        val endless = object : java.io.InputStream() { var left = Layout.MAX_FILE_BYTES * 3; override fun read() = if (left-- > 0) 'x'.code else -1
            override fun read(b: ByteArray, off: Int, len: Int): Int { if (left <= 0) return -1; val k = minOf(len.toLong(), left).toInt(); b.fill('x'.code.toByte(), off, off + k); left -= k; return k } }
        LineTake.take(endless, emptySet()) { asked++; LineTake.Judged.OPENS }.let { assertTrue(it.stopped); assertEquals(0, asked) }
        assertTrue("and what follows it is not read", endless.left > Layout.MAX_FILE_BYTES)
        // the line breaks there are, a byte-order mark, blank lines, a last line with none
        val got = ArrayList<String?>(); LineTake.lines("\uFEFFa\r\nb\rc\n\n  \nd".byteInputStream()) { l, _ -> got += l; true }
        assertEquals(listOf<String?>("a", "b", "c", "d"), got)
    }

    /** A folder that asks for more memory than there is: said as out of reach, and what is on this device opens. */
    @Test fun aFolderTooLargeForThisDevicesMemoryIsSaidAndTheVaultStillOpens() {
        var short = false
        val a = Dev(ADA, tmp.newFolder()) { f -> object : VaultFolder by f { override fun openVault(name: String): java.io.InputStream? { if (short) throw OutOfMemoryError("made up"); return f.openVault(name) } } }
        a.s.save(null, login("kept")); short = true
        a.open()
        assertTrue(a.s.folderStatus.toString(), (a.s.folderStatus as VaultSession.FolderStatus.Unavailable).reason.contains("memory"))
        assertEquals(1, a.s.state.kept.size)
        a.s.save(null, login("second")); assertEquals(2, a.s.state.kept.size); assertTrue(a.s.pending)
        short = false; a.sync(); assertFalse(a.s.pending)
    }

    /** The sibling in a collection: a later format's word counts only where the collection says so; of many lines only the collection's own are taken, honest ones all; the folder's copy of this device's own file is never filled from, nor written over unread. */
    @Test fun inACollectionOnlyItsOwnLinesAreTaken() {
        val t = Scene(); val dir = File(room, t.cidA); val local = FileFolder(t.a.local)
        val r = Hard.rng(3); val b = ByteArray(120)
        val kid = t.a.s.shares.views[t.cidA]!!.tip!!.kid
        fun rubbish(n: Int, tag: String = Sharing.ENTRY_LINE, k: String = kid) = buildString { repeat(n) { r.nextBytes(b); append("$tag ${t.cidA} $k ${Base64.getEncoder().encodeToString(b)}\n") } }
        val later = "eeeeeeeeeeeeeeee.eushare"
        File(dir, later).writeText(rubbish(3_000, "ESL2")); t.a.sync()
        assertFalse(later in local.shareFiles(t.cidA)); assertTrue(t.a.s.state.problems.toString(), t.a.s.state.problems.single().let { later in it && "newer eusafe" in it })
        File(dir, later).delete(); t.a.sync(); assertFalse(File(dir, later).exists())
        // Ben's own file, with 1,500 real lines at once (honest) and then 3,000 that are not the collection's
        val tip = t.b.s.shares.views[t.cidA]!!.tip!!; val bens = Sharing.ownFile(t.b.id); val me = t.b.keys.share
        val real = (0 until 1_500).joinToString("") { i -> ShareWriter.entryLine(me, t.cidA, tip.key, Edits.next(null, "%032x".format(0x2000 + i), t.b.id, 100L + i, now, login("s$i"), false).put("by", me.eKey).put("prev", ""), Hard.Seeded(i.toLong())) + "\n" }
        File(dir, bens).appendText(real); t.a.sync()
        assertEquals(1_501, t.a.s.state.logins.size); assertTrue(t.a.s.state.problems.isEmpty())
        val before = local.readShare(t.cidA, bens)
        File(dir, bens).appendText(rubbish(3_000)); t.a.sync(); t.a.sync()
        assertEquals(before, local.readShare(t.cidA, bens)); assertTrue(t.a.s.state.problems.toString(), t.a.s.state.problems.single().let { bens in it && "What is was taken" in it })
        File(dir, bens).writeText(before!!)
        // Ada's own file there
        val own = Sharing.ownFile(t.a.id); val mine = local.readShare(t.cidA, own)
        val there = File(dir, own).readText() + rubbish(3_000, k = "0".repeat(16)); File(dir, own).writeText(there); t.a.sync()
        assertEquals(mine, local.readShare(t.cidA, own)); assertEquals("not written over unread", there, File(dir, own).readText())
        assertTrue(t.a.s.state.problems.toString(), t.a.s.state.problems.single().let { "this device's own" in it && "delete that file" in it })
        File(dir, own).delete(); t.a.sync()
        assertEquals(mine, File(dir, own).readText()); assertTrue(t.a.s.state.problems.isEmpty())
    }

    // ---- 9: what an import shows, and where it says a login belongs -----------------------------------------------

    @Test fun whatAnUnknownColumnBringsIsHiddenAndNeverFoundBySearching() {
        val b = Import.csv("name,username,password,cc_number,code,Company\nVisa,ada,pw,4111111111111111,737,Example Ltd\n")
        val d = b.items.single().draft
        assertEquals(listOf("cc_number" to true, "code" to true, "Company" to true), d.fields.map { it.name to it.hidden })
        val v = EntryVersion(Edits.next(null, "e".repeat(32), "d", 1, now, d, false), "")
        for (typed in listOf("4111", "737", "Example Ltd")) assertNull(typed, Search.rank(v, Search.words(typed)))
        assertTrue(b.left.toString(), b.left.any { "cc_number" in it && "hidden" in it })
        // a kind's own column of eusafe's file is as the kind has it
        val own = Import.csv(Export.csv(listOf(EntryVersion(JSONObject().put("uid", "x").put("kind", Kinds.CARD).put("title", "Visa")
            .put("fields", org.json.JSONArray().put(JSONObject().put("name", "Cardholder").put("value", "ADA")).put(JSONObject().put("name", Kinds.CARD_NUMBER).put("value", "4111").put("hidden", true)).put(JSONObject().put("name", "Mine").put("value", "z"))), "")))).items.single().draft
        assertEquals(mapOf("Cardholder" to false, Kinds.CARD_NUMBER to true, "Mine" to true), own.fields.associate { it.name to it.hidden })
    }

    /** A value its source kept hidden stays hidden in a field the kind shows openly: when it is shaped, saved, edited, listed and searched. */
    @Test fun aHiddenValueIsNeverLoosened() {
        val d = Import.shaped(Kinds.CARD, "", own = listOf(Import.V("Cardholder", "SECRET NAME", hidden = true)))
        assertTrue(d.fields.single().hidden)
        val again = Kinds.finished(d); assertTrue(again.fields.single().hidden)
        val k = Kinds.of(Kinds.CARD)!!; val f = k.field("Cardholder")!!
        assertTrue(Kinds.with(again, k, f, "OTHER").fields.single().hidden)
        val v = EntryVersion(Edits.next(null, "e".repeat(32), "d", 1, now, again, false), "")
        assertTrue(Kinds.isHidden(v, f)); assertFalse("SECRET" in Kinds.rowLine(v)); assertFalse("SECRET" in v.title)
        assertNull(Search.rank(v, Search.words("secret")))
    }

    @Test fun anAddressIsSplitOnSpacesOnlyAndBitwardensNeverIsKept() {
        val trap = "https://evil.example.com/?back=1,https://bank.example.org"
        for (head in listOf("name,url,username,password", "name,url,username,password,totp,notes,type", "folder,favorite,type,name,notes,fields,reprompt,login_uri,login_username,login_password,login_totp")) {
            val row = if ("login_uri" in head) ",,login,x,,,0,\"$trap\",ada,pw," else if ("totp" in head) "x,\"$trap\",ada,pw,,,login" else "x,\"$trap\",ada,pw"
            val d = Import.csv("$head\n$row\n").items.single().draft
            assertEquals(head, setOf("evil.example.com"), d.urls.mapNotNull(Import::hostOf).toSet())
            assertTrue("$head: nothing is lost", "bank.example.org" in d.urls.joinToString() + d.fields.joinToString { it.value })
        }
        assertEquals(listOf("https://a.example.com", "https://b.example.com"), Import.csv("name,url,username,password\nx,https://a.example.com https://b.example.com,u,p\n").items.single().draft.urls)
        val b = ImportFormats.bitwarden(JSONObject("""{"encrypted":false,"folders":[],"items":[{"id":"1","type":1,"name":"x","login":{"username":"u","password":"p","uris":[
            {"match":5,"uri":"https://never.example.com"},{"match":0,"uri":"https://yes.example.com"},{"match":null,"uri":"https://plain.example.com"}]}}]}"""))
        val d = b.items.single().draft
        assertEquals(listOf("https://yes.example.com", "https://plain.example.com"), d.urls)
        assertEquals("https://never.example.com", d.fields.single { it.name == Import.NEVER_MATCHED }.value); assertTrue(b.left.any { "never to be matched" in it })
    }

    @Test fun aRowWithMoreCellsThanTheHeaderSaysSoAndLosesNothing() {
        val b = Import.csv("name,url,username,password\nshop,https://shop.example.com,ada,pass,word\nok,https://ok.example.com,ada,pw,,\n")
        val shop = b.items.first().draft
        assertEquals("pass", shop.password); assertEquals(listOf(Triple("Cell 5", "word", true)), shop.fields.map { Triple(it.name, it.value, it.hidden) })
        assertTrue(b.warnings.toString(), b.warnings.single().let { "1 row holds more cells" in it && "shop" in it })
        assertTrue("empty cells at the end are nothing", b.items.last().draft.fields.isEmpty())
    }

    /** A file brought in under an earlier eusafe, openly and with its addresses split, is still the same file: nothing is written, and least of all over the person's own change. */
    @Test fun aFileBroughtInBeforeIsStillTheSameFile() {
        val a = Dev(ADA, tmp.newFolder())
        val text = "folder,favorite,type,name,notes,fields,reprompt,login_uri,login_username,login_password,login_totp\n,,login,x,,Q: first pet,0,\"https://a.example.com/l,https://b.example.com\",ada,pw,\n"
        val now = Import.csv(text).items.single()
        val then = Import.Item(now.sourceKey, now.draft.copy(urls = listOf("https://a.example.com/l", "https://b.example.com"), fields = listOf(EntryVersion.Field("Q", "first pet", false))), marks = now.marks, category = now.category)
        a.s.importItems(listOf(then), from = "Bitwarden (CSV)", strangers = true)
        val uid = a.s.state.kept.single().uid
        a.s.save(uid, EntryDraft.of(a.s.state.entry(uid)!!.current).copy(password = "changed-by-ada"), openedIn = VaultSession.VAULT)
        assertEquals(VaultSession.Doing.SAME, a.s.planImport(listOf(now)).single().doing)
        a.s.importItems(listOf(now), from = "Bitwarden (CSV)", strangers = true)
        assertEquals("changed-by-ada", a.s.state.entry(uid)!!.current.password)
        // and beside a login of the person's own that says the same it is a twin, not a second one
        val b = Dev(ADA, tmp.newFolder()); b.s.save(null, then.draft)
        assertEquals(VaultSession.Doing.TWIN, b.s.planImport(listOf(now)).single().doing)
    }

    /**
     * EVERY MANAGER'S FIXTURE: what comes over shown openly is in this list, field by field. A new one fails here until
     * somebody has looked at it. And no password, code key or hidden value of any of them is found by searching for it.
     */
    @Test fun inEveryManagersFixtureNothingSecretLandsInTheOpen() {
        val shown = java.util.TreeMap<String, java.util.TreeSet<String>>(); var hidden = 0
        val dir = File("src/test/resources/fixtures/imports")
        for (f in dir.listFiles()!!.sortedBy { it.name }) {
            if (f.name.contains("encrypted") || f.name.contains("protected") || f.name.endsWith("expected.json")) continue
            val batch = (Import.readAny(f.name) { f.inputStream() } as Import.Read.Plain).batch
            for (it in batch.items) {
                val v = EntryVersion(Edits.next(null, "e".repeat(32), "d", 1, now, it.draft, false), "")
                val all = (v.fields.filter { x -> !x.hidden }.map { x -> x.value } + v.title + v.user + v.urls + v.notes + it.marks?.tags.orEmpty()).joinToString("\n").lowercase()
                for (x in v.fields) if (!x.hidden) shown.getOrPut(f.name) { java.util.TreeSet() } += x.name
                for (secret in v.fields.filter { x -> x.hidden }.map { x -> x.value } + v.password + v.totp) {
                    if (secret.length < 3 || secret.lowercase() in all) continue
                    hidden++
                    assertNull("${f.name}, ${v.title}: found by its secret", Search.rank(v, listOf(Search.fold(secret))))
                }
            }
        }
        assertTrue("$hidden secrets looked for", hidden > 40)
        assertEquals(OPENLY, shown.entries.joinToString("\n") { (n, s) -> "$n: ${s.joinToString(", ")}" })
    }
    private val OPENLY = """
        1password-files.1pux: Kind
        1password.1pux: Address line 1, Birthday, Cardholder, City, Country, Document, Email, Expires, First names, Issued, Issuer, Issuing authority, Issuing country, Kind, Last name, Name on it, Network name, Number, Phone, Postcode, Security, State, base station name, member since, occupation, type, username, valid from, wireless security
        bitwarden.csv: Further addresses
        bitwarden.json: Address line 1, Cardholder, City, Country, Email, Expires, First names, Issuer, Key fingerprint, Last name, Newsletter, Phone, Postcode, Public key, Same as user, Security question, State, Title, Username
        dashlane-credentials.csv: Username 2
        dashlane.zip: Username 2
        keepass.xml: Expires, Plan
        lastpass.csv: Cardholder, Connection Type, Expires, Kind, Network name, Security
        nordpass.csv: Address line 1, Cardholder, City, Country, Email, Expires, Phone, Postcode
        protonpass.json: Address line 1, Birthday, Cardholder, City, Country, Email, Expires, First names, Kind, Last name, Phone, Plan, Postcode
        protonpass.zip: Address line 1, Birthday, Cardholder, City, Country, Email, Expires, First names, Kind, Last name, Phone, Plan, Postcode
    """.trimIndent()

    /** docs/RECORD_SEAL.md §2: a conflict copy of a sealed record file, or one whose name was written another way, opens under the name it was sealed with, whole. */
    @Test fun aSealedRecordFilesCopyOpensUnderTheNameItWasSealedWith() {
        val key = com.eumeter.keys.core.seal.RecordKey.record(entropy(ADA)); val f = com.eumeter.keys.core.seal.SealedFile
        for ((sealedAs, copy) in listOf("data.json" to "data (conflicted copy).json", "notes/caf\u00e9.md" to "notes/cafe\u0301.md")) {
            val sealed = f.seal("the record".toByteArray(), key, sealedAs, Hard.Seeded(2))
            assertTrue(runCatching { f.open(sealed, key, copy) }.isFailure)
            assertEquals("the record", String(f.open(sealed, key, sealedAs)))
        }
    }

    // ---- 10: a wiped SSH key ---------------------------------------------------------------------------------------

    /** After [SshKeys.Key.wipe] nothing the key holds is, or holds, any part of its private half, and it signs no more; before it, it signs. For each kind. */
    @Test fun aWipedSshKeyHoldsNothingOfItsPrivateHalf() {
        fun pem(kind: String, der: ByteArray) = "-----BEGIN $kind-----\n" + Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(der) + "\n-----END $kind-----\n"
        val rsa = java.security.KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair().private as java.security.interfaces.RSAPrivateCrtKey
        val ec = java.security.KeyPairGenerator.getInstance("EC").apply { initialize(java.security.spec.ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val w = (ec.public as java.security.interfaces.ECPublicKey).w; val s = (ec.private as java.security.interfaces.ECPrivateKey).s
        fun fixed(n: BigInteger) = n.toByteArray().let { b -> ByteArray(32).also { o -> b.takeLast(32).toByteArray().let { t -> t.copyInto(o, 32 - t.size) } } }
        val priv = SshWire.Writer().u32(7).u32(7).string("ecdsa-sha2-nistp256").string("nistp256").bytes(byteArrayOf(4) + fixed(w.affineX) + fixed(w.affineY)).mpint(s).string("c").done()
        val ecText = pem("OPENSSH PRIVATE KEY", SshWire.Writer().raw("openssh-key-v1\u0000".toByteArray()).string("none").string("none").bytes(ByteArray(0)).u32(1).bytes(ByteArray(0)).bytes(priv).done())
        val edText = SshKeys.generate("c", Hard.Seeded(5)); val seed = ByteArray(32).also { Hard.Seeded(5).nextBytes(it) }
        val kinds = listOf(Triple("rsa", pem("PRIVATE KEY", rsa.encoded), listOf(rsa.privateExponent, rsa.primeP, rsa.primeQ, rsa.crtCoefficient)), Triple("ecdsa", ecText, listOf(s)), Triple("ed25519", edText, listOf(BigInteger(1, seed))))
        for ((name, text, secrets) in kinds) {
            val key = (SshKeys.read(text) as SshKeys.Read.Ok).key
            assertNotNull("$name signs", key.sign("data".toByteArray(), 2))
            assertTrue("$name: the look finds the private half while it is held", held(key).any { it in secrets })
            key.wipe()
            assertTrue("$name: nothing of it is held", held(key).none { it in secrets })
            assertNull("$name signs no more", key.sign("data".toByteArray(), 2))
            assertTrue("its public half is as it was", key.publicLine().startsWith(key.type))
        }
    }

    /** Every byte array, big number and key object reachable from [root], as numbers. */
    private fun held(root: Any): Set<BigInteger> {
        val out = HashSet<BigInteger>(); val seen = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Any, Boolean>()); val todo = ArrayDeque(listOf(root))
        while (todo.isNotEmpty()) {
            val o = todo.removeFirst(); if (!seen.add(o)) continue
            when (o) {
                is ByteArray -> out += BigInteger(1, o)
                is BigInteger -> out += o
                is java.security.interfaces.RSAPrivateCrtKey -> { out += o.privateExponent; out += o.primeP }
                is java.security.interfaces.ECPrivateKey -> out += o.s
                is Array<*> -> o.filterNotNull().forEach(todo::addLast)
                else -> {
                    var c: Class<*>? = o.javaClass
                    while (c != null && (c.name.startsWith("com.eumeter") || c.name.startsWith("org.bouncycastle"))) {
                        for (f in c.declaredFields) if (!java.lang.reflect.Modifier.isStatic(f.modifiers) && !f.type.isPrimitive) { f.isAccessible = true; f.get(o)?.let(todo::addLast) }
                        c = c.superclass
                    }
                }
            }
        }
        return out
    }
}
