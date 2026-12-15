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
