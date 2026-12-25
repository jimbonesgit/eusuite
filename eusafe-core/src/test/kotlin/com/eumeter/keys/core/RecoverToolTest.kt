package com.eumeter.keys.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * The single-file recovery program (recovery/Recover.java), run for real with
 * `java Recover.java` exactly as the README tells a person to, against vaults
 * this core wrote. If the core's format ever drifts from what Recover.java
 * reads, this fails.
 */
class RecoverToolTest {
    @get:Rule val tmp = TemporaryFolder()

    private val tool = File("recovery/Recover.java").absoluteFile

    private data class Run(val code: Int, val out: String, val err: String)

    private fun recover(folder: File, typed: String, vararg extra: String): Run {
        val java = File(System.getProperty("java.home"), "bin/java").path
        // an empty environment, and a home and working folder that hold nothing: a JDK and the one file are all it has
        val home = tmp.newFolder()
        val p = ProcessBuilder(listOf(java, tool.path, folder.absolutePath) + extra).directory(home).also { it.environment().clear(); it.environment()["HOME"] = home.path }.start()
        p.outputStream.use { it.write((typed + "\n").toByteArray()) }
        assertTrue("Recover.java timed out", p.waitFor(120, TimeUnit.SECONDS))
        return Run(p.exitValue(), p.inputStream.bufferedReader().readText(), p.errorStream.bufferedReader().readText())
    }

    private fun vault(phrase: Phrase): File {
        val sync = File(tmp.newFolder("sync"), "eulock")
        var now = 1_731_700_000_000L
        val a = VaultSession(VaultKeys.of(phrase), "phone00000000001", FileFolder(tmp.newFolder("l1")), FileFolder(sync), { now++ })
            .also { it.refresh() }
        val mail = a.save(null, EntryDraft(title = "Mail", user = "me@example.org", password = "p\"w\\1\nx",
            urls = listOf("mail.example.org"), totp = "GEZDGNBVGY3TQOJQ"))
        a.save(mail, EntryDraft(title = "Mail", user = "me@example.org", password = "second ✓"))
        val gone = a.save(null, EntryDraft(kind = EntryVersion.KIND_NOTE, title = "Old note", notes = "line one\nline two"))
        a.delete(gone)
        val b = VaultSession(VaultKeys.of(phrase), "desk000000000002", FileFolder(tmp.newFolder("l2")), FileFolder(sync), { now++ })
            .also { it.refresh() }
        b.save(null, EntryDraft(title = "Bank", user = "acct 42", password = "from the desk"))
        return sync
    }

    @Test fun printsEveryEntryFromTheFolderAlone() {
        val p = Phrase.generate()
        val r = recover(vault(p), p.words().mapIndexed { i, w -> "${i + 1}. $w" }.joinToString(" "))
        assertEquals(r.err, 0, r.code)
        assertTrue(r.out, r.out.contains("## Mail"))
        assertTrue(r.out.contains("password: second ✓"))
        assertTrue(r.out.contains("## Bank"))
        assertTrue(r.out.contains("password: from the desk"))
        assertTrue(r.out.contains("one-time code secret") || !r.out.contains("GEZDGNBV"))
        assertTrue(r.out.contains("Deleted"))
        assertTrue(r.out.contains("line two"))
        assertFalse(r.out.contains("could not be read"))
    }

    /** A passkey is in the reach of the words and this file: its site, its id and its key, also when the entry's newest line does not carry it. */
    @Test fun printsPasskeysWithTheirKeysOnAndTakenOff() {
        val p = Phrase.generate()
        val sync = File(tmp.newFolder("pk"), "eulock")
        var now = 1_800_000_000_000L
        val a = VaultSession(VaultKeys.of(p), "phone00000000001", FileFolder(tmp.newFolder("pk1")), FileFolder(sync), { now++ }).also { it.refresh() }
        val uid = a.save(null, EntryDraft(title = "Shop", user = "anna", password = "pw", urls = listOf("https://shop.example.com")))
        val b = VaultSession(VaultKeys.of(p), "desk000000000002", FileFolder(tmp.newFolder("pk2")), FileFolder(sync), { now++ }).also { it.refresh() }
        val one = Passkeys.make("shop.example.com", "Shop", byteArrayOf(7), "anna", "", true, true, now, Hard.Seeded(1)).passkey
        val two = Passkeys.make("shop.example.com", "Shop", byteArrayOf(7), "anna", "", true, true, now, Hard.Seeded(2)).passkey
        a.addPasskey(uid, one); a.addPasskey(uid, two); a.removePasskey(uid, two.id)
        // the desk, having seen none of that, changes the password later: its line is the newest and names no passkey
        now += 10_000
        b.save(uid, EntryDraft(title = "Shop", user = "anna", password = "newer", urls = listOf("https://shop.example.com")))
        val r = recover(sync, p.words().joinToString(" "))
        assertEquals(r.err, 0, r.code)
        assertTrue(r.out, r.out.contains("password: newer"))
        assertTrue(r.out, r.out.contains("passkey: for shop.example.com, account anna"))
        assertTrue(r.out.contains("credential id (base64url): ${one.id}"))
        assertTrue("the key that signs in", r.out.contains("private key (ES256, PKCS#8, base64url): ${one.json.getString("key")}"))
        assertTrue(r.out.contains("user handle (base64url): Bw"))
        assertTrue("the one taken off is still printed, and marked", r.out.contains("passkey (removed in eusafe, still kept): for shop.example.com") && r.out.contains(two.json.getString("key")))
        assertFalse("not as a strange key of the entry", r.out.contains("(passkeys)") || r.out.contains("(nopasskeys)"))
    }

    /** Every kind of the table, with its marks, from the words and the folder alone: nothing the app knows is needed. */
    @Test fun printsEveryKindWithEveryFieldAndHowItIsOrganised() {
        val p = Phrase.generate()
        val sync = File(tmp.newFolder("kinds"), "eulock")
        var now = 1_800_000_000_000L
        val s = VaultSession(VaultKeys.of(p), "phone00000000001", FileFolder(tmp.newFolder("lk")), FileFolder(sync), { now++ }).also { it.refresh() }
        val ids = Kinds.ALL.associate { k -> k.id to s.save(null, KindsTest.full(k)) }
        s.mark(ids.getValue("card")) { Marks(true, listOf("travel", "work"), false) }
        s.mark(ids.getValue("server")) { it.copy(archived = true) }
        s.delete(ids.getValue("membership"))
        Made.hold(s, "https://shop.example.com", null, "made-for-the-shop-1")
        SiteMemory.remember(s, "https://shop.example.com", null, Choice(18, symbols = false))

        val r = recover(sync, p.words().joinToString(" "))
        assertEquals(r.err, 0, r.code)
        assertFalse(r.out, r.out.contains("could not be read"))
        for (k in Kinds.ALL) {
            assertTrue("${k.id}: its head", r.out.contains("## My ${k.one}   [${k.id}]"))
            val d = KindsTest.full(k)
            // every value of every field, under the field's own name
            for (f in k.fields) for (line in Kinds.value(d, f).lines()) assertTrue("${k.id}/${f.name}: $line", r.out.contains(line))
            for (f in k.fields.filter { it.slot == Kinds.Slot.FIELD }) assertTrue("${k.id}/${f.name}", r.out.contains("  ${f.name}: ${Kinds.value(d, f).lines().first()}"))
        }
        val card = r.out.substringAfter("## My Payment card").substringBefore("\n## ")
        assertTrue(card, card.contains("favourite: yes") && card.contains("tags: travel, work") && !card.contains("archived"))
        assertTrue(r.out.substringAfter("## My Server").substringBefore("\n## ").contains("archived: yes"))
        assertTrue("the deleted one, under Deleted", r.out.substringAfter("=== Deleted").contains("## My Membership"))
        assertTrue(r.out.contains("[made]") && r.out.contains("password: made-for-the-shop-1"))
        assertTrue(r.out.contains("[site]") && r.out.contains("length: 18"))
    }

    /**
     * SHARED COLLECTIONS are in the reach of the words and this file (docs/EUSAFE.md §14.11): one this person made
     * and one shared with them are printed with who is in them and who wrote what; one they were never added to is
     * named as closed; after a removal the removed person's words still open what they had, and no more.
     */
    @Test fun printsSharedCollectionsAndSaysWhatTheWordsDoNotOpen() {
        val ada = Phrase.generate(); val ben = Phrase.generate(); val cy = Phrase.generate()
        var now = 1_800_000_000_000L
        val room = tmp.newFolder("room")
        fun open(p: Phrase, dev: String, folder: File) = VaultSession(VaultKeys.of(p), dev, FileFolder(tmp.newFolder()), FileFolder(folder), { now += 9; now }, Hard.Seeded(dev.hashCode().toLong()))
            .also { it.shareFolders = listOf(ShareDirs(room)); it.refresh() }
        val fa = tmp.newFolder("ada"); val fb = tmp.newFolder("ben"); val fc = tmp.newFolder("cy")
        val a = open(ada, "a".repeat(16), fa); val b = open(ben, "b".repeat(16), fb); val c = open(cy, "c".repeat(16), fc)
        a.setMyName("Ada Ö"); b.setMyName("Ben"); c.save(null, EntryDraft(title = "Cy's own", password = "x"))
        val benP = PersonCode.parse(b.myCode())!!
        a.addPerson(benP, "words")
        val cid = a.createShare("Household ✓")
        val wifi = a.moveToShare(a.save(null, EntryDraft(title = "Router", user = "admin", password = "first \"pw\"")), cid)
        a.changeShare(cid, add = listOf(benP))
        ShareDirs(room).writeShare(cid, "seed.eushare", a.exportShare(cid))
        b.refresh(); b.acceptShare(cid)
        b.save(wifi, EntryDraft(title = "Router", user = "admin", password = "ben's pw ✓"))
        val gone = b.save(null, EntryDraft(title = "Old door code", password = "1234")).let { b.moveToShare(it, cid) }
        b.delete(gone)
        a.refresh(); c.refresh(); b.refresh()
        val mine = a.createShare("Only mine"); a.moveToShare(a.save(null, EntryDraft(title = "Safe", password = "9-9-9")), mine)
        a.refresh()

        val ra = recover(fa, ada.words().joinToString(" "))
        assertEquals(ra.err, 0, ra.code)
        val shared = ra.out.substringAfter("=== Shared collection: Household ✓")
        assertTrue(ra.out, shared.contains("made by Ada Ö; in it: Ada Ö, Ben"))
        assertTrue(shared.contains("in this vault: joined"))
        assertTrue(shared.contains("## Router")); assertTrue(shared.contains("password: ben's pw ✓")); assertTrue(shared.contains("(last written by Ben)"))
        assertTrue(shared.contains("Old door code")); assertTrue(shared.contains("password: 1234"))
        assertTrue(ra.out.contains("=== Shared collection: Only mine")); assertTrue(ra.out.contains("password: 9-9-9"))
        assertFalse(ra.out.contains("NOT CHECKED")); assertFalse(ra.out.contains("do not open")); assertFalse(shared.substringBefore("=== Shared collection: Only mine").contains("not taken"))
        // with --history the first version, which Ada wrote, is there too
        assertTrue(recover(fa, ada.words().joinToString(" "), "--history").out.contains("first \"pw\""))

        // Ben's words open the one shared with him from his own folder, and name the other as closed (he holds no line of it: it is not there)
        val rb = recover(fb, ben.words().joinToString(" "))
        assertEquals(rb.err, 0, rb.code)
        assertTrue(rb.out, rb.out.contains("=== Shared collection: Household ✓")); assertTrue(rb.out.contains("password: ben's pw ✓"))
        assertFalse(rb.out.contains("9-9-9"))
        // Cy has the files (the room) and was never added. Since 2026-12-25 her eusafe copies none of them (§14.48),
        // so her own folder says nothing of the collection at all;
        val none = recover(fc, cy.words().joinToString(" "))
        assertFalse(none.out, none.out.contains(cid) || none.out.contains("Router") || none.out.contains("do not open"))
        // a folder that does hold them (one an earlier eusafe filled, or the files put there by hand): nothing of it opens, and that is said
        File(room, cid).copyRecursively(File(fc, "shared/$cid"))
        val rc = recover(fc, cy.words().joinToString(" "))
        assertTrue(rc.out + rc.err, rc.out.contains("=== Shared collections these words do not open ===")); assertTrue(rc.out.contains("$cid: "))
        assertFalse(rc.out.contains("Router") || rc.out.contains("ben's pw") || rc.out.contains("Household"))

        // Ben removed; Ada writes on. His words still open what he had, say he was removed, and show nothing later;
        // a line he writes afterwards under the old key is not taken by Ada's
        a.changeShare(cid, remove = setOf(benP.eKey))
        a.save(wifi, EntryDraft(title = "Router", user = "admin", password = "after-removal"))
        val before = b.shares.views[cid]!!
        val late = ShareWriter.entryLine(VaultKeys.of(ben).share, cid, before.tip!!.key,
            Edits.next(before.entries.first { it.uid == wifi }.current, wifi, "b".repeat(16), 99, now + 50, EntryDraft(title = "Router", password = "written-after-removal"), false)
                .put("by", benP.eKey).put("prev", ""), Hard.Seeded(5))
        ShareDirs(room).appendShare(cid, "b".repeat(16) + ".eushare", listOf(late))
        a.refresh(); b.refresh()
        val ra2 = recover(fa, ada.words().joinToString(" "))
        assertTrue(ra2.out, ra2.out.contains("password: after-removal")); assertFalse(ra2.out.contains("written-after-removal"))
        assertTrue(ra2.out.contains("not taken")); assertTrue(ra2.out.contains("made by Ada Ö; in it: Ada Ö\n"))
        val rb2 = recover(fb, ben.words().joinToString(" "))
        assertTrue(rb2.out, rb2.out.contains("were not handed to these words")); assertFalse(rb2.out.contains("password: after-removal"))
        // (his own late line is his own folder's newest: his words show it to him, as his eusafe does; nobody else's take it)
        assertTrue(rb2.out.contains("password: written-after-removal"))
        // the same as eusafe itself shows each of them
        assertEquals("after-removal", a.state.entry(wifi)!!.current.password)
        assertTrue(b.shares.views[cid]!!.shutOut)
    }

    /** A vault kept with eusync (lines in several files, kept files in pieces) is read from the carry folder as it is. */
    @Test fun readsAVaultFromTheFolderEusyncCarries() {
        val p = Phrase.generate()
        val carry = tmp.newFolder("carry")
        var now = 1_800_000_000_000L
        val s = VaultSession(VaultKeys.of(p), "c".repeat(16), FileFolder(tmp.newFolder()), CarryFolder(carry), { now += 3; now }, Hard.Seeded(8)).also { it.refresh() }
        val uid = s.save(null, EntryDraft(title = "Deeds", password = "pw-0"))
        repeat(9) { s.save(uid, EntryDraft(title = "Deeds", password = "pw-${it + 1}", notes = "n".repeat(40_000))) }
        val bytes = ByteArray(600_000) { (it * 7).toByte() }
        s.addFile(uid, "scan.bin", bytes.inputStream())
        val cid = s.createShare("Ours"); s.moveToShare(s.save(null, EntryDraft(title = "Gate", password = "2468")), cid)
        assertTrue(File(carry, "vault").list()!!.size >= 2); assertTrue(File(carry, "files").list()!!.size >= 3)
        val out = tmp.newFolder("out")
        val r = recover(carry, p.words().joinToString(" "), "--files", out.path)
        assertEquals(r.err, 0, r.code)
        assertTrue(r.out, r.out.contains("## Deeds")); assertTrue(r.out.contains("password: pw-9"))
        assertTrue(r.out.contains("=== Shared collection: Ours")); assertTrue(r.out.contains("password: 2468"))
        assertTrue(File(out, "Deeds/scan.bin").readBytes().contentEquals(bytes))
        // a piece that never arrived: said, and nothing half-written is left
        File(carry, "files").listFiles()!!.first { it.name.endsWith(".0002") }.delete()
        val out2 = tmp.newFolder("out2")
        val r2 = recover(carry, p.words().joinToString(" "), "--files", out2.path)
        assertTrue(r2.out, r2.out.contains("NOT WRITTEN")); assertFalse(File(out2, "Deeds/scan.bin").exists())
    }

    @Test fun showsOlderVersionsOnRequest() {
        val p = Phrase.generate()
        val r = recover(vault(p), p.words().joinToString(" "), "--history")
        assertTrue(r.out, r.out.contains("older versions"))
        assertTrue(r.out.contains("p\"w\\1"))
    }

    @Test fun fixesOneSlipAgainstTheVault() {
        val p = Phrase.generate()
        val w = p.words().toMutableList(); w[13] = "?"
        val r = recover(vault(p), w.joinToString(" "))
        assertEquals(r.err, 0, r.code)
        assertTrue(r.err, r.err.contains("Fixed one slip"))
        assertTrue(r.out.contains("## Bank"))
    }

    @Test fun refusesTheWrongPhrase() {
        val r = recover(vault(Phrase.generate()), Phrase.generate().words().joinToString(" "))
        assertTrue(r.code != 0)
        assertFalse(r.out.contains("## "))
    }

    @Test fun readsALineSealedByAnIndependentImplementation() {
        val dir = File(tmp.newFolder("golden"), "vault").also { it.mkdirs() }
        File(dir, "py00000000000001.eulock").writeText(KeysSealTest.GOLDEN_LINE + "\n")
        val r = recover(dir.parentFile,
            "hamster diagram private dutch cause delay private meat slide toddler razor book happy fancy gospel tennis maple dilemma loan word shrug inflict delay length")
        assertEquals(r.err, 0, r.code)
        assertTrue(r.out, r.out.contains("password: correct horse"))
    }
}
