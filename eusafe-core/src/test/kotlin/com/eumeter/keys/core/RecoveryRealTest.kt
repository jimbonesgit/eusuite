package com.eumeter.keys.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * RECOVERY FOR REAL (docs/EUSAFE.md §14.3): the 24 words and the folder, nothing else, by the two ways there
 * are: the recovery program (recovery/Recover.java, started with nothing but a JDK: [Hard.Recover]) and
 * eusafe itself on a device that has never seen the vault. Both must show the same vault, which must be the
 * one that was written.
 *
 * (The folder as every kind of crash leaves it is read by the recovery program in CrashSafetyTest; the
 * fixture vaults in FixturesTest; the README's own `java Recover.java` in RecoverToolTest.)
 */
class RecoveryRealTest {
    @get:Rule val tmp = TemporaryFolder()

    private val phrase = Phrase(ByteArray(32) { (it * 11 + 5).toByte() })
    private val words get() = phrase.words()

    private fun session(folder: File, device: String, seed: Long, t0: Long = 1_800_000_000_000L): VaultSession {
        var now = t0 + seed * 100_000
        return VaultSession(VaultKeys.of(phrase), device, FileFolder(tmp.newFolder()), FileFolder(folder), { now++ }, Hard.Seeded(seed)).also { it.refresh() }
    }

    /** Everything a vault can hold, from two devices. */
    private fun fullVault(): Pair<File, VaultState> {
        val sync = File(tmp.newFolder(), "eulock")
        val a = session(sync, "phone00000000001", 1)
        val ids = Kinds.ALL.associate { k -> k.id to a.save(null, KindsTest.full(k)) }
        a.mark(ids.getValue("card")) { Marks(true, listOf("travel", "work"), false) }
        a.mark(ids.getValue("server")) { it.copy(archived = true) }
        a.delete(ids.getValue("membership"))
        Made.hold(a, "https://shop.example.com", null, "made-for-the-shop-1")
        SiteMemory.remember(a, "https://shop.example.com", null, Choice(18, symbols = false))
        val b = session(sync, "desk000000000002", 2)
        b.save(ids.getValue("login"), KindsTest.full(Kinds.ALL.first { it.id == "login" }).copy(password = "changed on the desk"))
        b.save(null, EntryDraft(title = "Desk only", user = "d", password = "desk pw"))
        a.refresh()
        return sync to a.state
    }

    @Test fun theWordsAndTheFolderGiveBackEverythingBothWays() {
        val (sync, written) = fullVault()
        assertTrue(written.entries.size >= Kinds.ALL.size + 3)
        val before = Hard.tree(sync)
        // the recovery program
        val r = Hard.Recover.run(sync, words.joinToString(" "))
        Hard.Recover.agrees("every kind", written, r)
        assertFalse(r.out.contains("could not be read"))
        val card = Hard.Recover.blocks(r.out).entries.first { it.key.endsWith("[card]") }.value
        assertTrue(card, card.contains("favourite: yes") && card.contains("tags: travel, work"))
        assertTrue(Hard.Recover.blocks(r.out).entries.first { it.key.endsWith("[server]") }.value.contains("archived: yes"))
        assertTrue(r.out.contains("[made]") && r.out.contains("password: made-for-the-shop-1") && r.out.contains("[site]"))
        assertEquals("the recovery program changes nothing in the folder", before, Hard.tree(sync))
        // eusafe on a device that never saw the vault
        val fresh = session(sync, "new0000000000009", 9)
        assertEquals(emptyList<String>(), fresh.state.problems)
        assertEquals(Hard.fingerprint(written), Hard.fingerprint(fresh.state))
        // and with the older versions asked for, every password there ever was is printed
        val h = Hard.Recover.run(sync, words.joinToString(" "), "--history")
        for (e in written.entries) for (v in e.versions) if (v.password.isNotEmpty() && '\n' !in v.password)
            assertTrue("the password \"${v.password}\" of an older version", h.out.contains(v.password))
    }

    @Test fun oneSlipInTheWordsIsPutRightAndTwoAreNot() {
        val (sync, written) = fullVault()
        val w = words
        fun typed(change: (MutableList<String>) -> Unit) = w.toMutableList().also(change).joinToString(" ")
        val other = Bip39.words.first { it != w[6] && it != w[7] }
        val slips = mapOf(
            "another real word in place of the seventh" to typed { it[6] = other },
            "the last word wrong" to typed { it[23] = Bip39.words.first { x -> x != w[23] } },
            "a word that is no word" to typed { it[2] = "xqzv" },
            "a word left as ?" to typed { it[13] = "?" },
            "the first word missing" to typed { it.removeAt(0) },
            "a word missing in the middle" to typed { it.removeAt(11) },
            "the last word missing" to typed { it.removeAt(23) },
            "two neighbours the other way round" to typed { val i = (0 until 23).first { k -> it[k] != it[k + 1] }; val t = it[i]; it[i] = it[i + 1]; it[i + 1] = t },
            "numbered, in capitals, one per line" to w.mapIndexed { i, x -> "${i + 1}. ${x.uppercase()}" }.joinToString("\n").replace("\n", "  "),
        )
        val id = setOf(VaultKeys.of(phrase).keyId)
        for ((what, text) in slips) {
            val r = Hard.Recover.run(sync, text)
            Hard.Recover.agrees(what, written, r)
            if (what != "numbered, in capitals, one per line") assertTrue("$what: said\n${r.err}", r.err.contains("Fixed one slip"))
            // eusafe's own repair finds the same phrase
            val fix = PhraseRepair.repair(text, id)
            assertTrue("$what: eusafe puts it right too ($fix)", fix is PhraseRepair.Result.Found && VaultKeys.of(fix.phrase).keyId in id)
        }
        val two = mapOf(
            "two words wrong" to typed { it[1] = "?"; it[9] = "?" },
            "two words missing" to typed { it.removeAt(3); it.removeAt(3) },
            "words that are another vault's" to Phrase(ByteArray(32) { 9 }).words().joinToString(" "),
            "nothing typed" to "",
            "one word" to w[0],
        )
        for ((what, text) in two) {
            val r = Hard.Recover.run(sync, text)
            assertTrue("$what: refused (${r.code})", r.code != 0)
            assertFalse("$what: nothing printed", r.out.contains("## ") || r.out.contains("password"))
            assertEquals("$what: eusafe does not guess either", PhraseRepair.Result.NotFound, PhraseRepair.repair(text, id))
        }
    }

    /** Whatever else lies in the folder, what can be read is read, by both, alike, and the rest is said. */
    @Test fun aFolderInAStateIsReadAlikeByBoth() {
        val (sync, written) = fullVault()
        val vault = File(sync, "vault")
        val phone = File(vault, "phone00000000001.eulock")
        val lines = phone.readLines()
        // a file that is no text at all, an empty one, another vault's file, a conflict copy, a cut line, a header gone
        File(vault, "garbage.eulock").writeBytes(ByteArray(5000) { (it * 131 + 7).toByte() })
        File(vault, "empty.eulock").writeBytes(ByteArray(0))
        val foreign = VaultSession(VaultKeys.of(ByteArray(32) { 3 }), "else000000000003", FileFolder(tmp.newFolder()), FileFolder(File(tmp.newFolder(), "eulock")), { 5L }, Hard.Seeded(3))
            .also { it.refresh(); it.save(null, EntryDraft(title = "Someone else's", password = "theirs")) }
        File(vault, "else000000000003.eulock").writeText(foreign.let { File(tmp.root, "x") }.let { _ -> foreignLine(foreign) + "\n" })
        File(vault, "phone00000000001 (conflicted copy).eulock").writeText(lines.take(5).joinToString("\r\n", postfix = "\r\n") + lines[5].dropLast(9))
        File(sync, "eulock.json").delete()
        File(vault, ".hidden.eulock").writeText("not read at all")
        File(vault, "notes.txt").writeText("not read at all")

        val r = Hard.Recover.run(sync, words.joinToString(" "))
        val read = FileFolder(sync).let { d -> VaultReader.read(VaultKeys.of(phrase), d.vaultFiles().map { it to d.readVault(it).orEmpty() }) }
        assertEquals("nothing that was written is missing for the mess around it", Hard.fingerprint(written), Hard.fingerprint(read))
        Hard.Recover.agrees("a folder in a state", read, r)
        assertFalse(r.out.contains("theirs"))
        val said = r.out.substringAfter("=== Lines that could not be read")
        for (name in listOf("garbage.eulock", "else000000000003.eulock", "(conflicted copy).eulock"))
            assertTrue("$name is named by the program:\n$said", said.contains(name))
        for (name in listOf("garbage.eulock", "empty.eulock", "else000000000003.eulock", "(conflicted copy).eulock"))
            assertTrue("$name is named by eusafe: ${read.problems}", read.problems.any { name in it })

        // a device that lost the end of its file and wrote on (two versions numbered alike): both show both, the same one last
        val sync2 = File(tmp.newFolder(), "eulock")
        val local = tmp.newFolder()
        var now = 1_800_000_000_000L
        fun dev(seed: Long) = VaultSession(VaultKeys.of(phrase), "phone00000000001", FileFolder(local), FileFolder(sync2), { now += 10; now }, Hard.Seeded(seed)).also { it.refresh() }
        val a = dev(1)
        val uid = a.save(null, EntryDraft(title = "Twice", password = "one"))
        a.save(uid, EntryDraft(title = "Twice", password = "two"))
        val kept = File(sync2, "vault/phone00000000001.eulock").readText()
        val copy = File(sync2, "vault/phone00000000001 (older copy).eulock")
        // the device's own copies go back one line; another copy of the newer file stays in the folder
        copy.writeText(kept)
        for (f in listOf(File(local, "vault/phone00000000001.eulock"), File(sync2, "vault/phone00000000001.eulock"))) f.writeText(kept.lines().first() + "\n")
        File(local, "vault/phone00000000001 (older copy).eulock").delete()
        now -= 5
        val a2 = dev(2)
        a2.save(uid, EntryDraft(title = "Twice", password = "two, written again"))
        val clash = dev(3).state
        assertEquals("both versions numbered 2 are kept", 3, clash.entry(uid)!!.versions.size)
        val rr = Hard.Recover.run(sync2, words.joinToString(" "), "--history")
        Hard.Recover.agrees("two versions numbered alike", clash, rr)
        assertTrue("the older ones are both printed:\n${rr.out}", rr.out.contains("password=one") && (rr.out.contains("password=two\n") || rr.out.contains("password=two, written again\n")))
    }

    private fun foreignLine(s: VaultSession): String {
        val f = VaultSession::class.java.getDeclaredField("local").also { it.isAccessible = true }.get(s) as VaultFolder
        return f.readVault(f.vaultFiles().single())!!.trim()
    }
}
