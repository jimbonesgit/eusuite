package com.eumeter.keys.core

import com.eumeter.common.SafeFile
import org.json.JSONObject
import org.junit.After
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
 * SHARING (docs/EUSAFE.md §14.11; EUSAFE_FORMAT §18, §19), tried the way the vault was: several people, each
 * with devices of their own and a vault folder of their own, and one place that carries a collection between
 * them (a directory standing in for a shared room of eusync's), or a hand-over file. The hostile cases are
 * written with the format's own writer and other people's keys, as someone holding the files and a key could.
 */
class ShareTest {
    @get:Rule val tmp = TemporaryFolder()
    @After fun noFaultsLeft() { SafeFile.faults = null }

    private var now = 1_800_000_000_000L
    private var seeds = 1L
    private var devs = 0
    private val room by lazy { tmp.newFolder("room") }
    /** The collections "carried through the room": what each device's host would keep. */
    private val bound = HashSet<String>()

    private fun entropy(who: Int) = ByteArray(32) { (it * 31 + who * 7 + 1).toByte() }
    private fun identity(who: Int) = VaultKeys.of(entropy(who)).share

    private inner class Dev(val who: Int, val folder: File, val inRoom: Boolean = true) {
        val id = "%016x".format(0xd0000000L + devs++)
        val local: File = tmp.newFolder()
        var s: VaultSession = open()
        fun open(): VaultSession = VaultSession(VaultKeys.of(entropy(who)), id, FileFolder(local), FileFolder(folder), { now += 7; now }, Hard.Seeded(seeds++)).also {
            if (inRoom) it.shareFolders = listOf(ShareDirs(room, only = { bound }))
            it.refresh(); s = it
        }
        fun sync() = s.refresh()
        fun view(cid: String) = s.shares.views[cid]
    }

    private fun person(who: Int, name: String) = identity(who).person(name)
    private fun login(title: String, pw: String = "pw-$title") = EntryDraft(title = title, user = "me", password = pw, urls = listOf("https://$title.example.com"))
    private fun dump(v: ShareView?): String = if (v?.tip == null) "(unreadable)" else
        v.name + " | " + v.members.map { it.eKey }.sorted().joinToString(",") + "\n" + v.entries.sortedBy { it.uid }.joinToString("\n") { h ->
            h.uid + (if (h.deleted) " (deleted)" else "") + "\n" + h.versions.joinToString("\n") { "  " + VaultReader.canon(it.json) }
        }

    private val ADA = 1; private val BEN = 2; private val CY = 3; private val EVE = 4

    /** Ada's collection with one entry in it and Ben a member; both in step. */
    private inner class Two {
        val a = Dev(ADA, tmp.newFolder()); val b = Dev(BEN, tmp.newFolder())
        val cid: String; val sid: String
        init {
            a.s.setMyName("Ada"); b.s.setMyName("Ben")
            val ben = PersonCode.parse(b.s.myCode())!!
            a.s.addPerson(ben, "words")
            cid = a.s.createShare("Household")
            sid = a.s.moveToShare(a.s.save(null, login("router")), cid)
            a.s.changeShare(cid, add = listOf(ben))
            bound += cid
            a.sync(); b.sync()
        }
    }

    @Test fun aCollectionIsMadeHandedOverAcceptedAndWrittenByBoth() {
        val t = Two()
        // Ben has it, but nothing of it is among his entries until he says yes
        val offer = t.b.s.state.offered.single()
        assertEquals(t.cid, offer.cid); assertEquals("Household", offer.name)
        assertEquals("Ada", offer.owner!!.name)
        assertTrue("the owner is who Ada's code says", offer.owner!!.e.contentEquals(identity(ADA).ePub))
        assertNull(t.b.s.state.entry(t.sid))
        assertTrue(t.a.s.state.offered.isEmpty())
        t.b.s.acceptShare(t.cid)
        val got = t.b.s.state.entry(t.sid)!!
        assertEquals(t.cid, got.share); assertEquals("pw-router", got.current.password)
        assertTrue("a shared login is offered where logins are", t.b.s.state.logins.any { it.uid == t.sid })
        // Ben edits; Ada sees his version, signed by him, over hers
        t.b.s.save(t.sid, login("router", "changed-by-ben"))
        t.a.sync()
        val h = t.a.s.state.entry(t.sid)!!
        assertEquals("changed-by-ben", h.current.password)
        assertEquals(2, h.versions.size)
        assertEquals(identity(BEN).eKey, h.current.json.getString("by"))
        assertEquals(identity(ADA).eKey, h.versions[0].json.getString("by"))
        // Ada deletes and restores through the ordinary calls; Ben follows
        t.a.s.delete(t.sid); t.b.sync(); assertTrue(t.b.s.state.entry(t.sid)!!.deleted)
        t.a.s.restore(t.a.s.state.entry(t.sid)!!.versions[0]); t.b.sync()
        assertEquals("pw-router", t.b.s.state.entry(t.sid)!!.current.password)
        assertEquals(dump(t.a.view(t.cid)), dump(t.b.view(t.cid)))
        // the vault's own copy went to Deleted with its history, and the people and the record are no entries
        assertEquals(1, t.a.s.state.binShown.size)
        assertTrue(t.a.s.state.kept.all { it.share == t.cid })
        assertEquals(listOf("Ben"), t.a.s.people().map { it.second.name })
        assertEquals("words", t.a.s.checkedHow(t.a.s.people().single().first).first)
        assertTrue(t.a.s.state.problems.isEmpty() && t.b.s.state.problems.isEmpty())
    }

    @Test fun someoneWithTheFilesAndNoKeyReadsNothingAndAStrangersWordsAreNotAMembers() {
        val t = Two()
        t.b.s.acceptShare(t.cid)
        val eve = Dev(EVE, tmp.newFolder())
        eve.sync()
        val v = eve.view(t.cid)!!
        assertNull("not handed a key: no tip", v.tip)
        assertTrue(v.entries.isEmpty() && eve.s.state.offered.isEmpty())
        assertFalse(v.canWrite)
        // every sealed file as text: no title, name, password, member name or public key shows
        val all = room.walkTopDown().filter { it.isFile }.joinToString("\n") { it.readText() }
        for (secret in listOf("router", "pw-router", "Household", "Ada", "Ben", identity(BEN).eKey, identity(ADA).eKey, Sharing.b64u(identity(BEN).xPub)))
            assertFalse("\"$secret\" is not in the files", all.contains(secret))
        // Eve writes a line of her own with a key she made up, and one under a real key id: neither counts
        val tip = t.a.view(t.cid)!!.tip!!
        val json = Edits.next(null, "ee".repeat(16), eve.id, 1, now, login("evil"), false).put("by", identity(EVE).eKey).put("prev", "")
        val fake = ShareWriter.entryLine(identity(EVE), t.cid, ShareKey(ByteArray(32) { 9 }), json, Hard.Seeded(5))
        File(room, "${t.cid}/eve.eushare").writeText(fake + "\n" + fake.replace(fake.split(' ')[2], tip.kid) + "\n")
        t.a.sync()
        assertNull(t.a.s.state.entry("ee".repeat(16)))
        assertTrue(t.a.view(t.cid)!!.problems.any { "damaged" in it || "not handed" in it })
    }

    @Test fun aMemberCannotWriteAsAnotherNorMakeAKeyLine() {
        val t = Two()
        t.b.s.acceptShare(t.cid)
        val tip = t.b.view(t.cid)!!.tip!!
        val before = dump(t.a.view(t.cid))
        val ben = identity(BEN); val ada = identity(ADA)
        fun version(by: String, uid: String = t.sid) = Edits.next(t.b.s.state.entry(uid)?.current, uid, t.b.id, 99, now + 1000, login("router", "FORGED"), false).put("by", by).put("prev", "")
        val lines = ArrayList<String>()
        // 1. Ben signs a version that says Ada wrote it
        lines += ShareWriter.entryLine(ben, t.cid, tip.key, version(ada.eKey), Hard.Seeded(11))
        // 2. Ben takes Ada's own signed line apart and puts his content under her signature
        val adaLine = t.a.view(t.cid)!!.accepted.first { it.by == ada.eKey }.version.line
        val raw = java.util.Base64.getDecoder().decode(adaLine.split(' ')[3])
        val plain = Sharing.gcm(javax.crypto.Cipher.DECRYPT_MODE, tip.key.let { k -> t.b.view(t.cid)!!.keyLines.values.first { it.kid == adaLine.split(' ')[2] }.key.lineKey }, raw.copyOf(12),
            "ESL1 ${t.cid} ${adaLine.split(' ')[2]}".toByteArray(), raw, 12)!!
        val swapped = plain.copyOf(64) + version(ada.eKey).toString().toByteArray()
        val nonce = ByteArray(12) { 3 }
        lines += "ESL1 ${t.cid} ${tip.kid} " + java.util.Base64.getEncoder().encodeToString(nonce + Sharing.gcm(javax.crypto.Cipher.ENCRYPT_MODE, tip.key.lineKey, nonce, "ESL1 ${t.cid} ${tip.kid}".toByteArray(), swapped)!!)
        // 3. Ben makes a key line of his own for Ada's collection (he would hand the key to Eve)
        val salt = Sharing.unb64u(tip.body.getString("salt"))!!
        lines += ShareWriter.keyLine(ben, salt, tip.n + 1, listOf(tip.hash), "Household", false, listOf(ben.person("Ben"), identity(EVE).person("Eve")), emptyMap(), emptyList(), now, t.b.id, Hard.Seeded(12)).first
            .let { l -> l.split(' ').toMutableList().also { it[1] = t.cid }.joinToString(" ") }
        File(room, "${t.cid}/extra.eushare").writeText(lines.joinToString("\n", postfix = "\n"))
        t.a.sync(); t.b.sync()
        assertEquals("nothing of it counts", before, dump(t.a.view(t.cid)))
        assertEquals(before, dump(t.b.view(t.cid)))
        val said = t.a.view(t.cid)!!.problems.joinToString("; ")
        assertTrue(said, "signature does not hold" in said)
        assertEquals("one tip, still Ada's", ada.eKey, t.a.view(t.cid)!!.tip!!.owner)
        assertFalse("a line that is no key line of the owner's shuts nobody out", t.a.view(t.cid)!!.shutOut || t.b.view(t.cid)!!.shutOut)
        // 4. what Ben CAN do: write as himself under Ada's device id. It is his, and says so.
        val asHimself = ShareWriter.entryLine(ben, t.cid, tip.key, version(ben.eKey).put("dev", t.a.id), Hard.Seeded(13))
        File(room, "${t.cid}/extra2.eushare").writeText(asHimself + "\n")
        t.a.sync()
        assertEquals(ben.eKey, t.a.s.state.entry(t.sid)!!.current.json.getString("by"))
        // 5. Ben cannot change members by the ordinary call either
        assertTrue(runCatching { t.b.s.changeShare(t.cid, add = listOf(person(EVE, "Eve"))) }.exceptionOrNull() is IllegalStateException)
    }

    @Test fun aRemovedMemberKeepsWhatTheySawAndNothingTheyWriteAfterCounts() {
        val t = Two()
        t.b.s.acceptShare(t.cid)
        val c = Dev(CY, tmp.newFolder()); c.s.setMyName("Cy")
        t.a.s.changeShare(t.cid, add = listOf(PersonCode.parse(c.s.myCode())!!))
        t.a.sync(); c.sync(); c.s.acceptShare(t.cid)
        val benUid = t.b.s.moveToShare(t.b.s.save(null, login("bens")), t.cid)
        t.a.sync(); c.sync(); t.b.sync()
        val oldKey = t.b.view(t.cid)!!.tip!!.key
        // a line Ben wrote and nobody carried before the removal: the owner never saw it
        val unseen = Edits.next(null, "0b".repeat(16), t.b.id, 50, now, login("unseen"), false).put("by", identity(BEN).eKey).put("prev", t.b.view(t.cid)!!.accepted.last { it.by == identity(BEN).eKey }.hash)
        val unseenLine = ShareWriter.entryLine(identity(BEN), t.cid, oldKey, unseen, Hard.Seeded(20))

        t.a.s.changeShare(t.cid, remove = setOf(identity(BEN).eKey))
        val secret = t.a.s.save(null, login("after-ben")).let { t.a.s.moveToShare(it, t.cid) }
        t.a.sync(); c.sync(); t.b.sync()
        // what Ben saw he keeps; what came after he cannot read; his eusafe says he is out and writes no more
        val bv = t.b.view(t.cid)!!
        assertTrue(bv.shutOut); assertFalse(bv.canWrite)
        assertNotNull(t.b.s.state.entry(t.sid)); assertNull(t.b.s.state.entry(secret))
        assertTrue(runCatching { t.b.s.save(t.sid, login("router", "x")) }.exceptionOrNull() is IllegalStateException)
        assertEquals("pw-after-ben", c.s.state.entry(secret)!!.current.password)
        assertEquals(2, c.view(t.cid)!!.members.size)
        // his earlier entry still counts for those who stay
        assertEquals("pw-bens", c.s.state.entry(benUid)!!.current.password)
        // Ben goes on with the old key: a new entry, an edit dated into the past, the unseen line, one chained after it
        val past = Edits.next(null, t.sid, t.b.id, 60, 1L, login("router", "BACKDATED"), false).put("at", t.a.s.state.entry(t.sid)!!.current.at + 1).put("by", identity(BEN).eKey).put("prev", "")
        val after = Edits.next(null, "0c".repeat(16), t.b.id, 61, now, login("after"), false).put("by", identity(BEN).eKey).put("prev", Sharing.lineHash(unseenLine))
        val before = dump(c.view(t.cid))
        File(room, "${t.cid}/${t.b.id}.9.eushare").writeText(listOf(unseenLine, ShareWriter.entryLine(identity(BEN), t.cid, oldKey, past, Hard.Seeded(21)),
            ShareWriter.entryLine(identity(BEN), t.cid, oldKey, after, Hard.Seeded(22))).joinToString("\n", postfix = "\n"))
        t.a.sync(); c.sync()
        assertEquals("none of it counts", before, dump(c.view(t.cid)))
        assertEquals(dump(t.a.view(t.cid)), dump(c.view(t.cid)))
        assertTrue(c.view(t.cid)!!.problems.joinToString().contains("3 lines by a removed member"))
        // added again: a member of the new key, whose new lines count; the old ones still do not
        t.a.s.changeShare(t.cid, add = listOf(person(BEN, "Ben")))
        t.a.sync(); t.b.sync(); c.sync()
        assertFalse(t.b.view(t.cid)!!.shutOut)
        assertEquals("pw-after-ben", t.b.s.state.entry(secret)!!.current.password)
        t.b.s.save(secret, login("after-ben", "ben-again"))
        t.a.sync(); c.sync()
        assertEquals("ben-again", c.s.state.entry(secret)!!.current.password)
        assertNull(c.s.state.entry("0b".repeat(16))); assertNull(c.s.state.entry("0c".repeat(16)))
        assertEquals("pw-router", c.s.state.entry(t.sid)!!.current.password)
    }

    @Test fun linesInAnyOrderTwiceAndInAnyFileAreTheSameCollection() {
        val t = Two()
        t.b.s.acceptShare(t.cid)
        repeat(6) { i -> (if (i % 2 == 0) t.a else t.b).let { d -> d.s.save(if (i < 2) null else t.sid, login("router", "v$i")).also { if (i < 2) d.s.moveToShare(it, t.cid) }; t.a.sync(); t.b.sync() } }
        val lines = t.a.view(t.cid)!!.lines.toList()
        val want = dump(t.a.view(t.cid))
        val r = Hard.rng(7)
        repeat(20) {
            val shuffled = (lines + lines.shuffled(r).take(r.nextInt(lines.size))).shuffled(r)
            val files = shuffled.chunked(1 + r.nextInt(4)).mapIndexed { i, c -> "f$i.eushare" to c.joinToString("\r\n", postfix = if (i % 2 == 0) "\n" else "") }
            assertEquals(want, dump(ShareReader.read(identity(ADA), t.cid, files)))
            assertEquals(want, dump(ShareReader.read(identity(BEN), t.cid, files.reversed())))
        }
        // an old copy of the folder put back takes nothing from a device that had more
        val old = tmp.newFolder(); Hard.copyTree(room, old)
        t.a.s.save(t.sid, login("router", "newest")); t.a.sync()
        room.deleteRecursively(); Hard.copyTree(old, room)
        t.a.sync(); t.b.sync()
        assertEquals("newest", t.b.s.state.entry(t.sid)!!.current.password)
    }

    @Test fun twoDevicesOfEachPersonAndEditsAtTheSameMoment() {
        val adaFolder = tmp.newFolder(); val benFolder = tmp.newFolder()
        val a1 = Dev(ADA, adaFolder); val b1 = Dev(BEN, benFolder)
        a1.s.setMyName("Ada"); b1.s.setMyName("Ben")
        a1.s.addPerson(PersonCode.parse(b1.s.myCode())!!, "scan")
        val cid = a1.s.createShare("Trip")
        val sid = a1.s.moveToShare(a1.s.save(null, login("hotel")), cid)
        a1.s.changeShare(cid, add = listOf(person(BEN, "Ben")))
        bound += cid
        // the second devices never see the room: they get the collection with the vault's own folder
        val a2 = Dev(ADA, adaFolder, inRoom = false); val b2 = Dev(BEN, benFolder, inRoom = false)
        a1.sync(); b1.sync(); b1.s.acceptShare(cid); b2.sync(); a2.sync()
        assertEquals("joined on one device is joined on the other", "pw-hotel", b2.s.state.entry(sid)!!.current.password)
        assertEquals("pw-hotel", a2.s.state.entry(sid)!!.current.password)
        // all four change the same entry without having seen each other
        a1.s.save(sid, login("hotel", "a1")); a2.s.save(sid, login("hotel", "a2")); b1.s.save(sid, login("hotel", "b1")); b2.s.save(sid, login("hotel", "b2"))
        repeat(3) { a2.sync(); a1.sync(); b2.sync(); b1.sync() }
        val all = listOf(a1, a2, b1, b2)
        assertEquals(1, all.map { dump(it.view(cid)) }.toSet().size)
        assertEquals(5, a1.s.state.entry(sid)!!.versions.size)
        assertEquals("the last written is the entry, everywhere", "b2", a2.s.state.entry(sid)!!.current.password)
        assertTrue(all.all { it.s.state.problems.isEmpty() })
    }

    @Test fun theOwnersTwoDevicesChangeMembersApartAndAreJoined() {
        val adaFolder = tmp.newFolder()
        val a1 = Dev(ADA, adaFolder); val a2 = Dev(ADA, adaFolder)
        a1.s.setMyName("Ada")
        val cid = a1.s.createShare("Club")
        bound += cid
        a1.s.changeShare(cid, add = listOf(person(BEN, "Ben"), person(CY, "Cy")))
        val sid = a1.s.moveToShare(a1.s.save(null, login("door")), cid)
        a1.sync(); a2.sync(); a1.sync()
        // apart: one removes Ben, the other adds Eve and renames
        a1.s.changeShare(cid, remove = setOf(identity(BEN).eKey))
        a2.s.changeShare(cid, add = listOf(person(EVE, "Eve")), name = "The club")
        assertEquals(1, a1.view(cid)!!.heads.size)
        a1.sync()   // sees both, writes one line over both
        a2.sync(); a1.sync()
        for (d in listOf(a1, a2)) {
            val v = d.view(cid)!!
            assertEquals(1, v.heads.size)
            assertEquals("removed by either is removed, added by either is added", setOf("Ada", "Cy", "Eve"), v.members.map { it.name }.toSet())
            assertTrue(v.problems.isEmpty())
        }
        assertEquals(dump(a1.view(cid)), dump(a2.view(cid)))
        val b = Dev(BEN, tmp.newFolder()); val c = Dev(CY, tmp.newFolder()); val e = Dev(EVE, tmp.newFolder())
        b.sync(); c.sync(); e.sync()
        assertTrue(b.view(cid)!!.shutOut)
        c.s.acceptShare(cid); e.s.acceptShare(cid)
        assertEquals("pw-door", e.s.state.entry(sid)!!.current.password)
        // an entry written under either side's key before the join is read by those who stay
        c.s.save(sid, login("door", "cy")); a1.sync(); a2.sync(); e.sync()
        assertEquals("cy", e.s.state.entry(sid)!!.current.password)
        assertEquals("cy", a2.s.state.entry(sid)!!.current.password)
    }

    @Test fun aHandOverFileCarriesACollectionBothWaysAndTwiceChangesNothing() {
        val a = Dev(ADA, tmp.newFolder(), inRoom = false); val b = Dev(BEN, tmp.newFolder(), inRoom = false)
        a.s.setMyName("Ada")
        val sid = a.s.save(null, EntryDraft(kind = "wifi", title = "Home Wi-Fi", password = "wlan", fields = listOf(EntryVersion.Field("Network name", "home", false))))
        val cid = a.s.shareEntry(sid, listOf(person(BEN, "Ben")))
        assertTrue(a.view(cid)!!.single)
        val file = a.s.exportShare(cid)
        assertTrue(file.startsWith("eusafe-share 1 $cid\n"))
        val (got, n) = b.s.importShare(file)
        assertEquals(cid, got); assertTrue(n > 0)
        assertEquals(0, b.s.importShare(file).second)
        b.s.acceptShare(cid)
        val entry = b.s.state.kept.single()
        assertEquals("wlan", entry.current.password); assertEquals("home", entry.current.field("Network name"))
        b.s.save(entry.uid, EntryDraft.of(entry.current).copy(password = "wlan-2"))
        a.s.importShare(b.s.exportShare(cid))
        assertEquals("wlan-2", a.s.state.entry(entry.uid)!!.current.password)
        // it is in each one's own vault folder now, so a second device of Ben's has it
        b.sync()
        val b2 = Dev(BEN, b.folder, inRoom = false)
        assertEquals("wlan-2", b2.s.state.entry(entry.uid)!!.current.password)
        // what is no such file is refused in words and changes nothing
        for (bad in listOf("", "hello", "EL1 abc def", file.replace(cid, "0".repeat(32)).replaceFirst("0".repeat(32), cid), "ESL1 nope x y")) {
            val e = runCatching { b.s.importShare(bad) }.exceptionOrNull()
            assertTrue("\"${bad.take(20)}\": $e", e is IllegalArgumentException)
        }
        // a file with one line damaged: the rest is taken, the damage is said
        val lines = file.lines().filter { it.isNotBlank() }
        val damaged = lines.mapIndexed { i, l -> if (i == 2) l.dropLast(8) + "AAAAAAA=" else l }.joinToString("\n")
        val c = Dev(BEN, tmp.newFolder(), inRoom = false)
        c.s.importShare(damaged)
        assertNotNull(c.view(cid)!!.tip)
        assertTrue(c.view(cid)!!.problems.joinToString().contains("damaged"))
        // stop sharing: the entry is the vault's own again and Ben is out
        a.s.stopSharing(cid)
        assertNull(a.s.state.kept.single().share)
        assertEquals("wlan-2", a.s.state.kept.single().current.password)
        b.s.importShare(a.s.exportShare(cid))
        assertTrue(b.view(cid)!!.shutOut)
        assertEquals("what Ben saw he keeps", "wlan-2", b.s.state.entry(entry.uid)!!.current.password)
    }

    @Test fun whatIsNotSharedYetIsRefusedInWordsAndWhatALaterEusafeWroteIsKept() {
        val t = Two()
        t.b.s.acceptShare(t.cid)
        // files and passkeys stay in the vault
        val withFile = t.a.s.save(null, login("scan"))
        t.a.s.addFile(withFile, "a.txt", "hello".byteInputStream())
        assertTrue(runCatching { t.a.s.moveToShare(withFile, t.cid) }.exceptionOrNull()!!.message!!.contains("files are not shared yet"))
        assertTrue(runCatching { t.a.s.addFile(t.sid, "a.txt", "hello".byteInputStream()) }.exceptionOrNull()!!.message!!.contains("shared entry"))
        assertNotNull(t.a.s.state.entry(withFile))
        // a key this eusafe does not know, in a shared entry, survives an edit by the other person
        val tip = t.a.view(t.cid)!!.tip!!
        val v = Edits.next(t.a.s.state.entry(t.sid)!!.current, t.sid, t.a.id, 40, now + 5, null, false).put("later", JSONObject().put("x", 1)).put("by", identity(ADA).eKey).put("prev", "")
        File(room, "${t.cid}/${t.a.id}.7.eushare").writeText(ShareWriter.entryLine(identity(ADA), t.cid, tip.key, v, Hard.Seeded(31)) + "\n")
        t.b.sync(); t.b.s.save(t.sid, login("router", "edited")); t.a.sync()
        assertEquals(1, t.a.s.state.entry(t.sid)!!.current.json.getJSONObject("later").getInt("x"))
        // a later format's line: kept, carried, said, and the collection is then read and not written
        File(room, "${t.cid}/later.eushare").writeText("ESL2 ${t.cid} abc def\nESK7 ${t.cid} a b c\n")
        t.a.sync(); t.b.sync()
        assertTrue(t.a.view(t.cid)!!.newer)
        assertEquals("edited", t.a.s.state.entry(t.sid)!!.current.password)
        assertTrue(runCatching { t.a.s.save(t.sid, login("router", "no")) }.exceptionOrNull()!!.message!!.contains("newer eusafe"))
        assertTrue(t.b.local.walkTopDown().filter { it.isFile && it.name.endsWith(".eushare") }.any { it.readText().contains("ESL2 ${t.cid} abc def") })
        // the people and the record of a collection are nobody's entries, in any list
        val s = t.a.s.state
        assertTrue((s.kept + s.archived + s.binShown + s.logins + s.made).none { Sharing.inner(it.current.kind) })
        assertTrue(Export.csv(s.kept.map { it.current }).lines().none { "Agreement key" in it })
    }

    @Test fun aCodeIsTakenOnlyWholeAndSignedByItsOwnKey() {
        val ada = identity(ADA); val ben = identity(BEN)
        val code = PersonCode.make(ada, "Ada Lovelace")
        val p = PersonCode.parse("  $code \n")!!
        assertEquals("Ada Lovelace", p.name); assertTrue(p.x.contentEquals(ada.xPub) && p.e.contentEquals(ada.ePub))
        assertEquals(10, p.words.size); assertEquals(ada.person().words, p.words)
        assertEquals("the words are of the keys, not of the name", p.words, PersonCode.parse(PersonCode.make(ada, ""))!!.words)
        assertFalse(p.words == ben.person().words)
        val parts = code.removePrefix(PersonCode.PREFIX).split(':')
        // Ben's agreement key beside Ada's signing key, under Ada's signature or his own
        val mixed = Sharing.b64u(ben.xPub + ada.ePub)
        assertNull(PersonCode.parse(PersonCode.PREFIX + "1:$mixed:${parts[2]}:${parts[3]}"))
        assertNull(PersonCode.parse(PersonCode.PREFIX + "1:$mixed:" + PersonCode.make(ben, "Ada Lovelace").split(':')[3] + ":${parts[3]}"))
        // another name under the same signature; another version; rubbish
        assertNull(PersonCode.parse(PersonCode.PREFIX + "1:${parts[1]}:${parts[2]}:" + Sharing.b64u("Eve".toByteArray())))
        assertNull(PersonCode.parse(code.replace("eusafe-person:1:", "eusafe-person:2:")))
        for (bad in listOf("", "eusafe-person:", "eusafe-person:1:::", code.dropLast(1), code + "A", code.replace(':', ';'), "x".repeat(5000))) assertNull(bad.take(30), PersonCode.parse(bad))
        var flips = 0
        for (i in PersonCode.PREFIX.length + 2 until code.length) {
            val c = code[i]; if (c == ':') continue
            val other = code.substring(0, i) + (if (c == 'A') 'B' else 'A') + code.substring(i + 1)
            val q = PersonCode.parse(other)
            assertTrue("a changed character at $i gives no code, or the same person under a name spelled otherwise", q == null); flips++
        }
        assertTrue(flips > 150)
        // one's own code is not a person to add
        val t = Dev(ADA, tmp.newFolder(), inRoom = false)
        assertTrue(runCatching { t.s.addPerson(PersonCode.parse(t.s.myCode())!!) }.exceptionOrNull() is IllegalArgumentException)
    }

    @Test fun everyBitOfEveryLineChangedIsNoticedAndNothingElseIsLost() {
        val t = Two()
        t.b.s.acceptShare(t.cid); t.b.s.save(t.sid, login("router", "two")); t.a.sync()
        val v = t.a.view(t.cid)!!
        val lines = v.lines.toList()
        val want = dump(v)
        var n = 0
        val r = Hard.rng(3)
        for ((li, line) in lines.withIndex()) {
            val isKey = line.startsWith("ESK1")
            for (i in line.indices) {
                if (line[i] == ' ' || (line.length > 600 && r.nextInt(4) != 0)) continue
                val c = line[i]
                val flipped = line.substring(0, i) + (if (c == 'A') 'B' else if (c == '1') '2' else 'A') + line.substring(i + 1)
                if (flipped == line) continue
                val got = ShareReader.read(identity(ADA), t.cid, listOf("x" to (lines.take(li) + flipped + lines.drop(li + 1)).joinToString("\n")))
                n++
                // the changed line is gone from what counts; no version says anything new
                val versions = got.entries.flatMap { h -> h.versions.map { VaultReader.canon(it.json) } }.toSet()
                assertTrue("line $li char $i: nothing new is read", versions.all { it in want })
                assertTrue("line $li char $i: it is said", got.problems.isNotEmpty() || got.notForMe > 0 || (isKey && got.tip?.hash != v.tip?.hash))
                assertFalse("the changed line itself never counts", got.accepted.any { it.version.line == flipped } || got.keyLines.values.any { it.line == flipped })
            }
        }
        Hard.say("ShareTest.everyBit", "$n changed lines, none taken")
        assertTrue(n > 800)
    }

    @Test fun aWriteCutShortAnywhereLeavesTheCollectionWholeOldOrNew() {
        val t = Two()
        t.b.s.acceptShare(t.cid)
        val base = tmp.newFolder("crashbase")
        Hard.copyTree(t.b.local, File(base, "local")); Hard.copyTree(t.b.folder, File(base, "folder")); Hard.copyTree(room, File(base, "room"))
        var worlds = 0
        class W { val root = File(tmp.root, "cw${worlds++}").also { Hard.copyTree(base, it) }
            fun open(seed: Long, refresh: Boolean = true) = VaultSession(VaultKeys.of(entropy(BEN)), t.b.id, FileFolder(File(root, "local")), FileFolder(File(root, "folder")), { now += 7; now }, Hard.Seeded(seed)).also {
                it.shareFolders = listOf(ShareDirs(File(root, "room"), only = { bound })); if (refresh) it.refresh() } }
        val changes: List<Pair<String, (VaultSession) -> Unit>> = listOf(
            "edit" to { s -> s.save(t.sid, login("router", "NEW")) },
            "move in" to { s -> s.moveToShare(s.save(null, login("mine")), t.cid) },
            "delete" to { s -> s.delete(t.sid) },
            "take in a file" to { s -> s.importShare(t.a.s.exportShare(t.cid) + ShareWriter.entryLine(identity(ADA), t.cid, t.a.view(t.cid)!!.tip!!.key,
                Edits.next(null, "ab".repeat(16), t.a.id, 77, now, login("carried"), false).put("by", identity(ADA).eKey).put("prev", ""), Hard.Seeded(41)) + "\n") },
        )
        var kills = 0
        for ((name, change) in changes) {
            val probe = Hard.Crash()
            val w0 = W(); val s0 = w0.open(100)
            val before = dump(s0.shares.views[t.cid]); val beforeVault = Hard.fingerprint(s0.state); val versionsBefore = Hard.versions(s0.state)
            // (the clock is set, so the change killed and the change left alone write the same lines)
            SafeFile.faults = probe; now = 1_900_000_000_000L; change(s0); SafeFile.faults = null
            val after = dump(s0.shares.views[t.cid])
            val steps = probe.steps.toList()
            assertTrue("$name writes", steps.isNotEmpty())
            for ((i, step) in steps.withIndex()) {
                val cuts = if (step.name == "write" && step.bytes > 0) listOf(-1) + Hard.cuts(step.bytes, every = false, stride = 53) else listOf(-1)
                for (cut in cuts) {
                    val w = W(); val s = w.open(100)
                    SafeFile.faults = Hard.Crash(i, cut); now = 1_900_000_000_000L
                    runCatching { change(s) }
                    SafeFile.faults = null
                    kills++
                    val again = w.open(200)
                    val at = "$name killed at step $i (${step.name} ${step.file.name}) cut $cut"
                    val v = again.shares.views[t.cid]!!
                    assertTrue("$at: nothing damaged: ${v.problems} ${again.state.problems}", v.problems.isEmpty() && again.state.problems.isEmpty())
                    val d = dump(v)
                    assertTrue("$at: nothing that was there is gone", Hard.versions(again.state).containsAll(versionsBefore))
                    if (name != "move in") assertTrue("$at: old or new", d == before || d == after)
                    // and it can be written again, and a device with only the room reads what this one shows
                    again.save(t.sid, login("router", "next"))
                    val fresh = VaultSession(VaultKeys.of(entropy(ADA)), "f".repeat(16), FileFolder(tmp.newFolder()), FileFolder(tmp.newFolder()), { now += 7; now }, Hard.Seeded(300))
                    fresh.shareFolders = listOf(ShareDirs(File(w.root, "room"), only = { bound })); fresh.refresh()
                    assertEquals("$at: the room alone gives the same", dump(again.shares.views[t.cid]), dump(fresh.shares.views[t.cid]))
                }
            }
            assertTrue(beforeVault.isNotEmpty())
        }
        Hard.say("ShareTest.crash", "$kills kills over ${changes.size} changes")
    }

    @Test fun manyPeopleAndDevicesDoingEverythingEndAlike() {
        val n = Hard.seeds("ShareTest.converge", 6_000, 25) { seed ->
            val r = Hard.rng(seed)
            bound.clear()
            val roomDir = File(tmp.root, "room-$seed").also { it.mkdirs() }
            val folders = (1..4).associateWith { tmp.newFolder() }
            class D(val who: Int) { val id = "%016x".format(0xe0000000L + devs++); val local = tmp.newFolder()
                var s = VaultSession(VaultKeys.of(entropy(who)), id, FileFolder(local), FileFolder(folders.getValue(who)), { now += 1 + r.nextInt(3); now }, Hard.Seeded(seed * 100 + devs)).also {
                    it.shareFolders = listOf(ShareDirs(roomDir, only = { bound })); it.refresh() } }
            val ds = listOf(D(ADA), D(ADA), D(BEN), D(BEN), D(CY), D(EVE))
            val owner = ds[0]
            owner.s.setMyName("Ada")
            val cid = owner.s.createShare("All"); bound += cid
            owner.s.changeShare(cid, add = listOf(person(BEN, "Ben"), person(CY, "Cy")))
            val uids = ArrayList<String>()
            var removedOnce = false
            repeat(40 + r.nextInt(40)) {
                val d = ds[r.nextInt(ds.size)]
                runCatching {
                    when (r.nextInt(12)) {
                        0, 1, 2 -> d.s.refresh()
                        3 -> if (d.s.state.shareState(cid).isEmpty() && d.s.shares.views[cid]?.member == true) d.s.acceptShare(cid)
                        4, 5 -> if (d.s.state.shareState(cid) == Sharing.JOINED) uids += d.s.moveToShare(d.s.save(null, login("e${uids.size}")), cid)
                        6, 7 -> uids.randomOrNull(kotlin.random.Random(r.nextLong()))?.let { u -> if (d.s.state.entry(u) != null) d.s.save(u, login("x", "p${r.nextInt(1000)}")) }
                        8 -> uids.randomOrNull(kotlin.random.Random(r.nextLong()))?.let { u -> d.s.state.entry(u)?.let { h -> if (h.deleted) d.s.undelete(u) else d.s.delete(u) } }
                        9 -> if (d.who == ADA) { d.s.refresh(); if (!removedOnce && r.nextBoolean()) { removedOnce = true; d.s.changeShare(cid, remove = setOf(identity(CY).eKey)) } else d.s.changeShare(cid, add = listOf(person(EVE, "Eve"))) }
                        10 -> { val o = ds[r.nextInt(ds.size)]; if (d.s.shares.views[cid] != null) o.s.importShare(d.s.exportShare(cid)) }
                        else -> d.s.changeShare(cid, name = "renamed")   // refused for all but the owner
                    }
                }.exceptionOrNull()?.let { e -> if (e !is IllegalStateException && e !is IllegalArgumentException) throw e }
            }
            repeat(4) { for (d in ds) d.s.refresh() }
            val tip = owner.s.shares.views[cid]!!
            assertEquals("one head at rest", 1, tip.heads.size)
            val members = tip.members.map { it.eKey }.toSet()
            val staying = ds.filter { identity(it.who).eKey in members }
            val dumps = staying.map { dump(it.s.shares.views[cid]) }.toSet()
            assertEquals("every member's device reads the same", 1, dumps.size)
            for (d in ds) if (identity(d.who).eKey !in members) assertTrue("who is out knows it or never had it", d.s.shares.views[cid]?.let { it.shutOut || it.tip == null } ?: true)
            // nothing a person who was never removed wrote is missing anywhere
            for (d in staying.filter { it.who != CY }) for (a in d.s.shares.views[cid]!!.accepted.filter { it.dev == d.id })
                assertTrue(staying.all { o -> o.s.shares.views[cid]!!.accepted.any { it.hash == a.hash } })
            for (d in staying) assertTrue("${d.s.shares.views[cid]!!.problems}", d.s.shares.views[cid]!!.problems.none { "damaged" in it || "signature" in it })
        }
        assertTrue(n >= 25)
    }

    @Test fun linesOfAnyShapeAreRefusedOrReadAndNeverThrow() {
        val t = Two()
        val real = t.a.view(t.cid)!!.lines.toList()
        val alphabet = "ESKL12 abcdef0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ+/=\n\r\t\u0000é"
        val n = Hard.seeds("ShareTest.fuzz", 3_000, 200) { seed ->
            val r = Hard.rng(seed)
            val files = List(1 + r.nextInt(3)) { f ->
                "f$f" to List(r.nextInt(8)) {
                    when (r.nextInt(6)) {
                        0 -> real[r.nextInt(real.size)]
                        1 -> real[r.nextInt(real.size)].let { l -> l.substring(0, r.nextInt(l.length + 1)) }
                        2 -> real[r.nextInt(real.size)].split(' ').shuffled(r).joinToString(" ")
                        3 -> real[r.nextInt(real.size)].let { l -> val i = r.nextInt(l.length); l.substring(0, i) + alphabet[r.nextInt(alphabet.length)] + l.substring(i + 1) }
                        4 -> (if (r.nextBoolean()) "ESK1 " else "ESL1 ") + t.cid + " " + List(r.nextInt(5)) { String(CharArray(r.nextInt(200)) { alphabet[r.nextInt(alphabet.length)] }) }.joinToString(" ")
                        else -> String(CharArray(r.nextInt(300)) { alphabet[r.nextInt(alphabet.length)] })
                    }
                }.joinToString("\n")
            }
            val v = ShareReader.read(identity(if (r.nextBoolean()) ADA else EVE), t.cid, files)
            for (a in v.accepted) assertTrue(a.version.line in real)
            for (k in v.keyLines.values) assertTrue(k.line in real)
            runCatching { PersonCode.parse(files[0].second) }.getOrThrow()
        }
        assertTrue(n >= 200)
    }
}
