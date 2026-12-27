package com.eumeter.keys.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Base64

/** THE EIGHTH HOSTILE READ (2026-12-26, docs/EUSAFE.md §14.54), its findings 1, 3, 4 and 5, with made-up people and files. Each test fails with its fix taken out. */
class EighthReaderTest {
    @get:Rule val tmp = TemporaryFolder()
    private var now = 1_800_000_000_000L
    private var seeds = 1L
    private var devs = 0
    private val room by lazy { tmp.newFolder("room") }
    private val bound = HashSet<String>()
    private fun entropy(who: Int) = ByteArray(32) { (it * 23 + who * 17 + 9).toByte() }

    private inner class Dev(val who: Int, val folder: File, val wrap: (VaultFolder) -> VaultFolder = { it }) {
        val id = "%016x".format(0xf0000000L + devs++)
        val local: File = tmp.newFolder()
        val keys get() = VaultKeys.of(entropy(who))
        var s: VaultSession = open()
        fun open(): VaultSession = VaultSession(keys, id, FileFolder(local), wrap(FileFolder(folder)), { now += 7; now }, Hard.Seeded(seeds++)).also {
            it.shareFolders = listOf(ShareDirs(room, only = { bound })); it.refresh(); s = it
        }
        fun sync() = s.refresh()
        val mine get() = FileFolder(local); val there get() = FileFolder(folder)
    }
    private fun login(title: String, pw: String = "pw-$title") = EntryDraft(title = title, user = "me", password = pw, urls = listOf("https://$title.example.com"))
    private fun junk(keyId: String, n: Int, seed: Long, tag: String = "EL1"): String {
        val r = Hard.rng(seed); val b = ByteArray(60)
        return buildString { repeat(n) { r.nextBytes(b); append(tag).append(' ').append(keyId).append(' ').append(Base64.getEncoder().encodeToString(b)).append('\n') } }
    }
    private fun lines(t: String?) = t.orEmpty().lines().count { it.isNotBlank() }

    // ---- 1: news that can be forged ------------------------------------------------------------------------------

    /** Cy's collection "Household" holds entries only Cy wrote; Ada joined it, and Ben's, which claims them. */
    private inner class Scene {
        val a = Dev(1, tmp.newFolder()); val b = Dev(2, tmp.newFolder()); val c = Dev(3, tmp.newFolder())
        val real: String; val bens: String; val id = "a".repeat(32)
        fun code(d: Dev) = PersonCode.parse(d.s.myCode())!!
        fun sync() { repeat(2) { a.sync(); b.sync(); c.sync() }; a.sync() }
        init {
            a.s.setMyName("Ada"); b.s.setMyName("Ben"); c.s.setMyName("Cy")
            a.s.addPerson(code(b), "words"); a.s.addPerson(code(c), "words"); b.s.addPerson(code(a), "words"); c.s.addPerson(code(a), "words"); c.s.addPerson(code(b), "words")
            real = c.s.createShare("Household"); c.s.changeShare(real, add = listOf(code(a), code(b))); bound += real
            c.s.shares.save(real, id, login("bank", "the-real-one"), false, null, null)
            bens = b.s.createShare("Flat"); b.s.changeShare(bens, add = listOf(code(a))); bound += bens
            sync(); a.s.acceptShare(real); b.s.acceptShare(real); now += 86_400_000L * 40; a.s.acceptShare(bens); sync()
            // Ben is removed, writes the id into his own, and gives his the real one's name
            c.s.changeShare(real, remove = setOf(code(b).eKey)); sync()
            b.s.shares.save(bens, id, login("bank", "bens-stand-in"), false, null, null); b.s.changeShare(bens, name = "Household"); sync()
        }
    }

    /** The reader's finding: a renamed claimant read exactly like the real one, in the sentence and on both buttons. Who made each and since when it is joined tell them apart, and neither can be written by the other. */
    @Test fun twoCollectionsOfOneNameAreToldApartByWhoMadeThemAndSinceWhen() {
        val t = Scene()
        val h = t.a.s.state.hidden.single()
        assertEquals(HiddenEntries.Why.EITHER, h.why)
        val r = h.from.single { it.cid == t.real }; val f = h.from.single { it.cid == t.bens }
        assertEquals("the names are the same, as Ben wished", r.quoted, f.quoted)
        assertNotEquals(r.short, f.short)
        assertTrue(r.full, "made by Cy" in r.full && Regex("joined \\d{4}/\\d{2}/\\d{2}").containsMatchIn(r.full)); assertTrue(f.full, "made by Ben" in f.full)
        assertTrue("joined later", f.since - r.since > 86_400_000L * 39)
        assertEquals("a look at what each holds", listOf(t.id), h.ids)
        assertEquals("Ben", t.a.s.state.writtenBy(t.a.s.state.share(t.bens)!!.entries.single { it.uid == t.id }))
        // a maker who is not among her people is said to be that, whatever they call themselves
        t.a.s.delete(t.a.s.personBy(t.code(t.b).eKey)!!.first.uid)
        assertTrue(t.a.s.state.hidden.single().from.single { it.cid == t.bens }.maker.startsWith("somebody not among your people"))
    }

    /** The real one left by mistake: the stand-in is shown, and neither filled, nor saved to, nor moved into the vault, until she says it is right; joining again undoes the mistake. */
    @Test fun whatComesOutOfAContestIsNotTrustedBeforeThePersonSaysSo() {
        val t = Scene()
        t.a.s.leaveShare(t.real)
        var st = t.a.s.state
        assertEquals("bens-stand-in", st.entry(t.id)!!.current.password)
        assertTrue(t.id in st.unsure); assertTrue("not offered at a login box", st.logins.none { it.uid == t.id }); assertTrue(st.kept.any { it.uid == t.id })
        assertTrue(Matching.split(st, "https://bank.example.com", null).let { (yes, no) -> (yes + no).none { it.uid == t.id } })
        val h = st.hidden.single()
        assertEquals(HiddenEntries.Why.UNSURE, h.why); assertTrue(h.said, "you left" in h.said && "not filled until" in h.said); assertTrue(st.hiddenNews.isNotEmpty())
        assertEquals(listOf(t.real), h.from.map { it.cid }); assertEquals(t.bens, h.shownIn!!.cid)
        // (a card in doubt is not offered in a form either; one's own beside it is)
        t.a.s.acceptShare(t.real); val card = "d".repeat(32); fun visa(n: String) = EntryDraft(kind = "card", title = "Visa", fields = listOf(EntryVersion.Field("Card number", n, true)))
        t.c.s.shares.save(t.real, card, visa("4111111111111111"), false, null, null); t.b.s.shares.save(t.bens, card, visa("5500000000000004"), false, null, null); t.sync(); t.a.s.leaveShare(t.real)
        val mine = t.a.s.save(null, visa("4000000000000002")); assertTrue(card in t.a.s.state.unsure); assertEquals(listOf(mine), Forms.offered(t.a.s.state, "card").map { it.uid }); t.a.s.save(mine, null, deleted = true)
        for (place in listOf(t.bens, null)) try { t.a.s.save(t.id, login("bank", "NEW"), openedIn = place); fail("saved") } catch (e: VaultSession.MovedSinceOpened) { assertTrue(e.message, "the front page shows who made each" in e.message!!) }
        try { t.a.s.moveToVault(t.id); fail("moved") } catch (_: IllegalStateException) {}
        t.sync(); assertTrue(t.b.s.shares.views[t.bens]!!.entries.flatMap { it.versions }.none { it.password == "NEW" })
        // the mistake undone, and the other left
        t.a.s.acceptShare(t.real); t.a.s.leaveShare(t.bens)
        assertEquals("the-real-one", t.a.s.state.entry(t.id)!!.current.password); assertTrue(t.id in t.a.s.state.unsure)
        t.a.s.vouch(t.real, listOf(t.bens))
        st = t.a.s.state
        assertTrue(st.unsure.isEmpty() && st.hidden.isEmpty() && st.logins.any { it.uid == t.id })
        t.a.s.save(t.id, login("bank", "NEW"), openedIn = t.real); t.sync()
        assertTrue(t.c.s.shares.views[t.real]!!.entries.single { it.uid == t.id }.current.password == "NEW")
        assertTrue(t.b.s.shares.views.values.flatMap { it.entries }.flatMap { it.versions }.none { it.password == "NEW" })
    }

    /** The person's word stands where both are joined again, on every device, for what is claimed later too; and a collection merely offered puts nothing in doubt. */
    @Test fun thePersonsWordStandsAndAnOfferIsNoClaim() {
        val t = Scene()
        t.a.s.vouch(t.real, listOf(t.bens))
        assertEquals("the-real-one", t.a.s.state.entry(t.id)!!.current.password); assertEquals(HiddenEntries.Why.CLAIMED, t.a.s.state.hidden.single().why)
        val later = "b".repeat(32)
        t.c.s.shares.save(t.real, later, login("mail"), false, null, null); t.b.s.shares.save(t.bens, later, login("mail", "bens"), false, null, null); t.sync()
        assertEquals("pw-mail", t.a.s.state.entry(later)!!.current.password)
        val two = Dev(1, t.a.folder); two.sync()
        assertEquals("the-real-one", two.s.state.entry(t.id)!!.current.password)
        // left and joined again, the word stands; said the other way, it is taken back
        t.a.s.leaveShare(t.bens); assertTrue(t.a.s.state.unsure.isEmpty()); t.a.s.acceptShare(t.bens)
        assertEquals("the-real-one", t.a.s.state.entry(t.id)!!.current.password)
        t.a.s.vouch(t.bens, listOf(t.real)); assertEquals("bens-stand-in", t.a.s.state.entry(t.id)!!.current.password)
        t.a.s.vouch(t.real, listOf(t.bens)); assertEquals("the-real-one", t.a.s.state.entry(t.id)!!.current.password)
        // an offer she never took, with the ids of an entry of Cy's
        val third = "c".repeat(32); t.c.s.shares.save(t.real, third, login("shop"), false, null, null)
        val offer = t.b.s.createShare("Join me"); t.b.s.changeShare(offer, add = listOf(t.code(t.a))); bound += offer
        t.b.s.shares.save(offer, third, login("shop", "bens"), false, null, null); t.sync()
        assertTrue(t.a.s.state.offered.any { it.cid == offer }); assertTrue(t.a.s.state.unsure.isEmpty()); assertTrue(t.a.s.state.logins.any { it.uid == third })
    }

    // ---- 3: rubbish a little at a time ------------------------------------------------------------------------------

    /** A few lines a file, over many files and many looks: none reaches this device's copy, none is carried on, none is put back; what opens is, once. */
    @Test fun notOneLineThatDoesNotOpenIsTakenHoweverFewAndHoweverOften() {
        val a = Dev(1, tmp.newFolder()); val b = Dev(1, a.folder); val uid = b.s.save(null, login("from-b"))
        val name = Layout.ownFile(b.id); val real = a.there.readVault(name)!!
        val other = VaultKeys.of(entropy(7))
        repeat(6) { i ->
            a.there.writeVault(name, a.there.readVault(name)!! + junk(a.keys.keyId, 40, 100L + i) + junk(a.keys.keyId, 5, 200L + i, "EL3") + junk(other.keyId, 5, 300L + i)); a.sync()
            assertEquals("look $i", real, a.mine.readVault(name))
        }
        assertEquals("from-b", a.s.state.entry(uid)!!.current.title)
        assertTrue(a.s.state.problems.toString(), a.s.state.problems.single().let { p -> p.startsWith("$name: 240 lines damaged") && "30 lines from a newer eusafe" in p && other.keyId in p })
        // one real line in any number of files, each with rubbish of its own
        repeat(30) { i -> a.there.writeVault("%016x.eulock".format(i + 1), real + junk(a.keys.keyId, 30, 400L + i)) }
        a.sync(); a.sync()
        assertEquals("none of them is copied: each says nothing new", setOf(name), a.mine.vaultFiles().filter { it != Layout.ownFile(a.id) }.toSet())
        // the carrier takes everything away: only what opens comes back, once
        a.there.vaultFiles().forEach { File(File(a.folder, Layout.VAULT), it).delete() }; a.sync()
        assertEquals(listOf(name), a.there.vaultFiles().filter { it != Layout.ownFile(a.id) }); assertEquals(real, a.there.readVault(name)); assertTrue(a.s.state.problems.isEmpty())
    }

    /** One letter of a line's key changed: said, whatever the letter became (it passed for another phrase's, of no name, and nothing was said). */
    @Test fun aLineWhoseKeyNameIsSpoiltIsSaidToBeDamaged() {
        val a = Dev(1, tmp.newFolder()); val b = Dev(1, a.folder); b.s.save(null, login("one")); b.s.save(null, login("two")); val name = Layout.ownFile(b.id); val real = a.there.readVault(name)!!
        val first = real.lines().first()
        for (bad in listOf("EL1 " + first.substring(4, 12).uppercase() + "Z" + first.drop(13), "EL1 " + "`" + first.drop(5))) {
            a.there.writeVault(name, real.replace(first, bad)); a.sync()
            assertTrue(bad.take(24) + a.s.state.problems, a.s.state.problems.single().let { name in it && "1 line damaged" in it })
        }
    }

    /** What is not this vault's in the folder's copy of this device's own file: another phrase's lines stay where somebody put them, are not taken, and are not written back once gone. */
    @Test fun anotherPhrasesLinesAreNeverTakenIntoThisDevicesFile() {
        val a = Dev(1, tmp.newFolder()); a.s.save(null, login("kept")); val own = Layout.ownFile(a.id); val mine = a.mine.readVault(own)!!
        val other = VaultKeys.of(entropy(7)); val foreign = (1..3).joinToString("") { Seal.seal(other, "{\"uid\":\"x\"}".toByteArray(), Hard.Seeded(it.toLong())) + "\n" }
        a.there.writeVault(own, mine + foreign + junk(a.keys.keyId, 7, 5)); a.sync()
        assertEquals(mine, a.mine.readVault(own)); assertEquals("theirs stay, the rubbish does not", mine + foreign, a.there.readVault(own))
        a.s.save(null, login("second")); assertTrue(foreign.lines().filter { it.isNotBlank() }.all { it in a.there.readVault(own)!! }); assertEquals(2, lines(a.mine.readVault(own)))
        assertTrue(a.s.state.problems.toString(), a.s.state.problems.none { "damaged" in it }); a.sync(); assertTrue(a.s.state.problems.single().contains("another phrase"))
        a.there.writeVault(own, a.mine.readVault(own)!!); a.sync(); a.s.save(null, login("third"))
        assertEquals("once gone, not written back", a.mine.readVault(own), a.there.readVault(own))
    }

    /** One file that cannot be read, or rubbish without end before it, keeps no good file from being taken and this device's own from being written. */
    @Test fun aBadFileStopsNoOther() {
        val bad = "0000000000000000.eulock"
        val a = Dev(1, tmp.newFolder()) { f -> object : VaultFolder by f {
            override fun openVault(name: String): java.io.InputStream? = if (name == bad) throw java.io.IOException("made up: no permission") else f.openVault(name)
            override fun vaultFiles() = f.vaultFiles() + bad } }
        val b = Dev(1, a.folder); val uid = b.s.save(null, login("from-b")); val mine = a.s.save(null, login("mine")); a.sync()
        assertTrue(a.s.folderStatus is VaultSession.FolderStatus.Ok); assertEquals("from-b", a.s.state.entry(uid)!!.current.title); assertFalse(a.s.pending)
        assertTrue(a.there.readVault(Layout.ownFile(a.id))!!.isNotEmpty()); assertTrue(a.s.state.problems.toString(), a.s.state.problems.single().let { bad in it && "could not be read" in it })
        b.sync(); assertEquals("mine", b.s.state.entry(mine)!!.current.title)
        // the whole folder's rubbish is counted together, and each file still has its own thousand lines
        val u = LineTake.Budget(); val judge = { l: String -> if (l.startsWith("good")) LineTake.Judged.OPENS else LineTake.Judged.DAMAGED }
        fun file(n: Int, k: Int) = ((0 until n).joinToString("") { "bad $k $it\n" } + "good $k\n").byteInputStream()
        assertTrue(LineTake.take(file(Layout.MAX_FILE_LINES - 10, 1), emptySet(), u, judge = judge).let { !it.stopped && it.lines == listOf("good 1") })
        assertTrue("a second as large is not read through", LineTake.take(file(Layout.MAX_FILE_LINES - 10, 2), emptySet(), u, judge = judge).let { it.stopped && it.read < 40_000 })
        assertEquals(listOf("good 3"), LineTake.take(file(900, 3), emptySet(), u, judge = judge).lines)
    }

    /** What an earlier eusafe took into its copy of another device's file goes no further, and is let go; a sync tool's copy is read and not copied, and put back by nobody. */
    @Test fun whatAnEarlierEusafeTookIsLetGo() {
        val a = Dev(1, tmp.newFolder()); val b = Dev(1, a.folder); b.s.save(null, login("one")); b.s.save(null, login("two")); a.sync()
        val name = Layout.ownFile(b.id); val real = a.mine.readVault(name)!!
        a.mine.writeVault(name, real + junk(a.keys.keyId, 12, 3)); File(File(a.folder, Layout.VAULT), name).delete()
        a.open(); assertEquals(real, a.there.readVault(name)); assertEquals(real, a.mine.readVault(name)); assertTrue(a.s.state.problems.isEmpty())
        val copy = "${b.id} (conflicted copy).eulock"; a.there.writeVault(copy, real.lines().first() + "\n"); a.sync()
        assertFalse(copy in a.mine.vaultFiles()); assertTrue(a.s.state.problems.isEmpty())
        // but one that holds a line nobody else has is taken whole
        val lost = Seal.seal(a.keys, Edits.next(null, "d".repeat(32), b.id, 9, now, login("only-there"), false).toString().toByteArray(), Hard.Seeded(4))
        a.there.writeVault(copy, real.lines().first() + "\n" + lost + "\n"); a.sync()
        assertTrue(copy in a.mine.vaultFiles()); assertEquals("only-there", a.s.state.entry("d".repeat(32))!!.current.title)
    }

    /** The same in a collection: lines that are not its own stay where they are, and what cannot be told yet is taken the day its key comes. */
    @Test fun inACollectionToo() {
        val a = Dev(1, tmp.newFolder()); val b = Dev(2, tmp.newFolder()); a.s.setMyName("Ada"); b.s.setMyName("Ben")
        val ben = PersonCode.parse(b.s.myCode())!!; val ada = PersonCode.parse(a.s.myCode())!!; a.s.addPerson(ben, "words"); b.s.addPerson(ada, "words")
        val cid = b.s.createShare("Household"); b.s.changeShare(cid, add = listOf(ada)); bound += cid
        b.s.shares.save(cid, "a".repeat(32), login("router"), false, null, null); b.sync(); a.sync(); a.s.acceptShare(cid); a.sync()
        val dir = File(room, cid); val bens = Sharing.ownFile(b.id); val kid = a.s.shares.views[cid]!!.tip!!.kid; val r = Hard.rng(4); val x = ByteArray(120)
        fun rubbish(n: Int, k: String) = buildString { repeat(n) { r.nextBytes(x); append("${Sharing.ENTRY_LINE} $cid $k ${Base64.getEncoder().encodeToString(x)}\n") } }
        val before = a.mine.readShare(cid, bens)!!
        repeat(4) { File(dir, bens).appendText(rubbish(30, kid) + rubbish(10, "0".repeat(16)) + "nonsense $it\n"); a.sync(); assertEquals(before, a.mine.readShare(cid, bens)) }
        assertTrue(a.s.state.problems.toString(), a.s.state.problems.single().let { bens in it && "124 lines" in it })
        File(dir, bens).delete(); a.sync(); assertEquals("only the collection's lines are put back", before, File(dir, bens).readText()); assertTrue(a.s.state.problems.isEmpty())
        // Ada's own file there, with lines under a key that is not here: they stay there and are not taken
        a.s.save("a".repeat(32), login("router", "adas"), openedIn = cid); val own = Sharing.ownFile(a.id); val mine = a.mine.readShare(cid, own)!!; val strange = rubbish(3, "1".repeat(16))
        File(dir, own).writeText(mine + strange + rubbish(4, kid)); a.sync(); assertEquals(mine, a.mine.readShare(cid, own)); assertEquals(mine + strange, File(dir, own).readText())
        // Ben's lines arrive before his key line does
        val whole = b.mine.readShare(cid, bens)!!; b.s.changeShare(cid, name = "Home"); b.s.shares.save(cid, "b".repeat(32), login("after"), false, null, null)
        val full = b.mine.readShare(cid, bens)!!; val keyLine = full.lines().filter { it.startsWith(Sharing.KEY_LINE) }.last()
        assertTrue(lines(whole) < lines(full))
        File(dir, bens).writeText(full.replace(keyLine + "\n", "")); a.sync(); assertNull(a.s.state.entry("b".repeat(32)))
        File(dir, bens).writeText(full); a.sync(); assertEquals("after", a.s.state.entry("b".repeat(32))!!.current.title); assertTrue(a.s.state.problems.isEmpty())
    }

    // ---- 4: beside the released eusafe -------------------------------------------------------------------------------

    /** What a device counts of its sealed files is of a kind the released eusafe hides, is still read as first written, and never comes from a file. */
    @Test fun aCountOfSealedFilesIsNothingTheReleasedEusafeShows() {
        val a = Dev(1, tmp.newFolder()); assertTrue(LocalSeals.raise(a.s, "bridge.json", 3))
        val e = a.s.state.entries.single { LocalSeals.isOne(it.uid) }
        // (the kinds the build of 2026-12-25 hides: Sharing.inner as it stood there)
        assertTrue(e.current.kind in setOf("site", "breach", "person", "share")); assertEquals(3, LocalSeals.last(a.s.state, a.id, "bridge.json"))
        assertTrue(a.s.state.live.isEmpty() && a.s.state.kept.isEmpty() && a.s.state.binShown.isEmpty()); assertNull("nor taken for the breach check's answers", Breach.report(a.s.state).takeIf { it.found.isNotEmpty() })
        val b = Dev(1, tmp.newFolder()); b.s.save(LocalSeals.uid(b.id), EntryDraft(kind = LocalSeals.KIND, title = "x", fields = listOf(EntryVersion.Field("bridge.json", "5", false))))
        assertEquals("as first written", 5, LocalSeals.last(b.s.state, b.id, "bridge.json")); assertTrue(LocalSeals.raise(b.s, "bridge.json", 6)); assertEquals(6, LocalSeals.last(b.s.state, b.id, "bridge.json"))
        for (kind in listOf(Breach.KIND, LocalSeals.KIND)) {
            val p = a.s.planImport(listOf(Import.Item(Export.KEY_PREFIX + LocalSeals.uid(a.id), EntryDraft(kind = kind, title = "x", fields = listOf(EntryVersion.Field("bridge.json", "1", false))), category = "x"))).single()
            assertEquals(VaultSession.Doing.NOT_TAKEN, p.doing)
        }
    }

    /** The word "to" speaks of one move: the released eusafe carries it unread into its own next move of the same entry, where it named the collection of the move before. */
    @Test fun aWordTheReleasedEusafeCarriedOnNamesNothing() {
        val a = Dev(1, tmp.newFolder()); a.s.setMyName("Ada"); val x = a.s.createShare("X"); val y = a.s.createShare("Y")
        val own = a.s.save(null, login("nas")); val first = a.s.moveToShare(own, x)
        assertEquals("$x:$first", a.s.state.own(own)!!.current.json.getString("to")); a.s.moveToVault(first)
        // the released build: takes "moved" away with every version and knows no "to"; then moves the entry into Y
        val moved = "e".repeat(32); a.s.shares.save(y, moved, login("nas"), false, null, null)
        val json = JSONObject(a.s.state.own(own)!!.current.json.toString()).put("dev", a.id).put("seq", (a.s.state.maxSeq[a.id] ?: 0) + 1).put("at", now + 50).put("deleted", true).put("moved", moved).put("to", "$x:$first")
        a.mine.appendVault(Layout.ownFile(a.id), Seal.seal(a.keys, json.toString().toByteArray(), Hard.Seeded(8))); now += 100; a.open()
        val st = a.s.state
        assertEquals(y, st.entry(moved)!!.share); assertEquals("its history is found where it is", own, st.before(st.entry(moved)!!)!!.uid); assertTrue(st.binShown.none { it.uid == own })
    }

    // ---- 5: a page at no name of the web ----------------------------------------------------------------------------

    @Test fun aPageWhoseHostIsNoWebNameIsShownAsThatHostAndMatchedByNothing() {
        for ((address, host) in listOf("http://localhost:8099/x" to "localhost", "http://localhost" to "localhost", "https://router/" to "router", "http://[::1]:80/a" to "[::1]", "http://me@nas/" to "nas", "https://shop.example.com/a" to "shop.example.com")) assertEquals(address, host, Shown.page(address))
        for (none in listOf("", "about:blank", "data:text/html,x", "javascript://localhost/", "http://", "http://[oops]/", "http://a b/", "http://\u202Elocalhost/", null)) assertNull("$none", Shown.page(none))
        val v = EntryVersion(Edits.next(null, "e".repeat(32), "d", 1, now, login("x").copy(urls = listOf("http://localhost")), false), "")
        assertFalse(Matching.matches(v, "http://localhost", "com.android.chrome")); assertNull(Matching.here("http://localhost", null))
    }
}
