package com.eumeter.keys.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Password health: the rules, with their figures, and what is and is not looked at. */
class HealthTest {
    @get:Rule val tmp = TemporaryFolder()
    private var now = 1_800_000_000_000L
    private fun session(sync: File? = null) =
        VaultSession(VaultKeys.of(Phrase.generate()), "aaaa000000000001", FileFolder(tmp.newFolder()), sync?.let { FileFolder(it) }, { now }).also { it.refresh() }

    @Test fun aRunCountsOnce() {
        assertEquals(1, Health.counted("aaaaaaaa"))
        assertEquals(1, Health.counted("12345678"))
        assertEquals(1, Health.counted("87654321"))
        assertEquals(1, Health.counted("qwerty"))
        assertEquals(2, Health.counted("qwerty123"))
        assertEquals(3, Health.counted("abcXYZ789"))
        assertEquals("two alike are not a run", 4, Health.counted("aabb"))
        assertEquals(2, Health.counted("ab"))
        assertEquals(0, Health.counted(""))
        assertEquals("nothing to fold", 11, Health.counted("Tr0ub4dor&3"))
        assertEquals("a run inside", 6, Health.counted("x9abcdefk2!"))      // x 9 [abcdef] k 2 !
    }

    @Test fun theVerdictIsTheArithmeticItSays() {
        val v = Health.judge("s3cret")
        assertEquals(6, v.length); assertEquals(6, v.counted); assertEquals(36, v.pool); assertEquals(listOf("lowercase", "digits"), v.sets)
        assertEquals(31, v.bits)                                  // 6 × log2(36) = 31.02
        assertTrue(v.weak); assertFalse(v.common)
        assertEquals("6 characters from lowercase + digits (a set of 36): at most 31 bits, under the 60 eusafe asks for.", v.why)

        val all = Health.judge("aB3\$xfGq1!kL")                   // 12 from all four sets: 12 × log2(95) = 78.8
        assertEquals(95, all.pool); assertEquals(78, all.bits); assertFalse(all.weak)
        // the boundary, both sides: 13 lowercase letters with no run = 61 bits, 12 = 56
        assertEquals(61, Health.judge("kzqxjvwpbmtyh").bits); assertFalse(Health.judge("kzqxjvwpbmtyh").weak)
        assertEquals(56, Health.judge("kzqxjvwpbmty").bits); assertTrue(Health.judge("kzqxjvwpbmty").weak)
        // a long passphrase of plain words is not called weak (and is not called strong either: the figure is an upper bound)
        assertFalse(Health.judge("correct horse battery staple").weak)
        // length alone does not help a run
        Health.judge("11111111111111111111").let { assertEquals(1, it.counted); assertEquals(3, it.bits); assertTrue(it.weak) }
        Health.judge("Qwertyuiop1234567890").let { assertEquals(2, it.counted); assertTrue(it.weak); assertTrue(it.why.contains("counted as 2")) }
        assertEquals(100, Health.judge("ééé").pool)
        assertEquals(0, Health.judge("").bits)
    }

    @Test fun theMostUsedPasswordsAreCalledSoWithOrWithoutATail() {
        for (p in listOf("password", "Password", "PASSWORD1", "password123!", "qwerty12", "letmein!", "123456", "p@ssw0rd", "iloveyou2")) assertTrue(p, Health.isCommon(p))
        for (p in listOf("passwordsarehard", "mypassword", "password12345", "xqwerty", "", "let me in", "correct horse")) assertFalse(p, Health.isCommon(p))
        assertTrue(Health.judge("Password1!").let { it.weak && it.common && it.why.contains("most used") })
        assertTrue(Health.COMMON.all { it == it.lowercase() })
    }

    @Test fun theReportNamesReusedWeakOldAndMadeAndLooksOnlyAtWhatIsKept() {
        val s = session()
        val strong = "kT7\$wq9ZpLm2#xVb"
        val a = s.save(null, EntryDraft(title = "Mail", user = "me", password = "same-Password-77!"))
        val b = s.save(null, EntryDraft(title = "Shop", user = "me", password = "same-Password-77!"))
        val w = s.save(null, EntryDraft(kind = Kinds.WIFI, title = "Home Wi-Fi", password = "same-Password-77!"))
        val weak = s.save(null, EntryDraft(title = "Forum", user = "me", password = "s3cret"))
        val common = s.save(null, EntryDraft(kind = Kinds.PASSWORD, title = "Door", password = "letmein1"))
        val fine = s.save(null, EntryDraft(kind = Kinds.SERVER, title = "Box", user = "root", password = strong))
        // not looked at: a PIN in a field, another secret's text, an archived login, a deleted one, a made password
        s.save(null, EntryDraft(kind = Kinds.CARD, title = "Card", fields = listOf(EntryVersion.Field("PIN", "1234", true))))
        s.save(null, EntryDraft(kind = EntryVersion.KIND_NOTE, title = "Note", notes = "s3cret"))
        val put = s.save(null, EntryDraft(title = "Archived", password = "s3cret")); s.mark(put) { it.copy(archived = true) }
        val gone = s.save(null, EntryDraft(title = "Gone", password = "s3cret")); s.delete(gone)
        Made.hold(s, "https://new.example.com", null, "s3cret")

        val r = Health.report(s.state, now)
        assertEquals(6, r.checked)
        assertEquals(listOf(setOf(a, b, w)), r.reused.map { g -> g.map { it.uid }.toSet() })
        assertEquals(3, r.reusedEntries)
        assertEquals("the most used first, then the fewest bits", listOf(common, weak), r.weak.map { it.entry.uid })
        assertTrue(r.old.isEmpty())
        assertEquals(1, r.made)
        assertEquals("3 reused · 2 weak", r.line)
        assertTrue(r.anything)
        assertFalse(r.weak.any { it.entry.uid == fine })

        // set right, the report is empty and home says nothing
        s.save(b, EntryDraft.of(s.state.entry(b)!!.current).copy(password = "other-$strong"))
        s.save(w, EntryDraft.of(s.state.entry(w)!!.current).copy(password = "third-$strong"))
        s.save(weak, EntryDraft.of(s.state.entry(weak)!!.current).copy(password = "fourth-$strong"))
        s.save(common, EntryDraft.of(s.state.entry(common)!!.current).copy(password = "fifth-$strong"))
        Health.report(s.state, now).let { assertFalse(it.anything); assertEquals("", it.line); assertEquals(6, it.checked) }
    }

    @Test fun oldIsCountedFromWhenThePasswordBecameWhatItIsAndIsOffUnlessAsked() {
        val s = session()
        val day = 24L * 3600 * 1000
        val start = now
        val id = s.save(null, EntryDraft(title = "Mail", user = "me", password = "first-kT7\$wq9ZpLm2"))
        now = start + 400 * day
        s.save(id, EntryDraft.of(s.state.entry(id)!!.current).copy(password = "second-kT7\$wq9ZpLm2"))      // changed here
        now = start + 900 * day
        s.save(id, EntryDraft.of(s.state.entry(id)!!.current).copy(notes = "a note, later"))                // not a change of password
        s.mark(id) { it.copy(favourite = true) }
        val other = s.save(null, EntryDraft(title = "New", user = "me", password = "third-kT7\$wq9ZpLm2"))
        assertEquals(start + 400 * day, Health.changedAt(s.state.entry(id)!!))

        now = start + 400 * day + Health.YEAR_MS + day
        assertTrue("off by default", Health.report(s.state, now).old.isEmpty())
        assertEquals(listOf(id), Health.report(s.state, now, oldYears = 1).old.map { it.entry.uid })
        assertEquals(start + 400 * day, Health.report(s.state, now, oldYears = 1).old.single().since)
        assertTrue(Health.report(s.state, now, oldYears = 2).old.isEmpty())
        assertTrue(Health.report(s.state, now, oldYears = 1).old.none { it.entry.uid == other })
        assertEquals("1 not changed for long", Health.report(s.state, now, oldYears = 1).line)
    }

    @Test fun nothingOfItIsWrittenAnywhere() {
        val sync = tmp.newFolder("sync")
        val s = session(sync)
        s.save(null, EntryDraft(title = "A", password = "s3cret")); s.save(null, EntryDraft(title = "B", password = "s3cret"))
        fun snapshot() = tmp.root.walkTopDown().filter { it.isFile }.associate { it.path to it.readText() }
        val before = snapshot()
        val versions = s.state.versionCount
        repeat(3) { Health.report(s.state, now, oldYears = 1) }
        assertEquals(before, snapshot())
        assertEquals(versions, s.state.versionCount)
    }
}
