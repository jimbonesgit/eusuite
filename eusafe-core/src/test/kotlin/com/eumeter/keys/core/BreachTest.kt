package com.eumeter.keys.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The known-breach check's arithmetic and reading (docs/EUSAFE.md §14.9). Nothing here, or anywhere in eusafe's
 * tests, asks a network: range answers are made in the test, from hashes worked out on this machine.
 */
class BreachTest {
    @get:Rule val tmp = TemporaryFolder()
    private var now = 1_800_000_000_000L
    private fun session() = VaultSession(VaultKeys.of(Phrase.generate()), "aaaa000000000001", FileFolder(tmp.newFolder()), null, { now }).also { it.refresh() }
    private val salt = ByteArray(16) { (it * 7 + 1).toByte() }

    /** A range answer as the service's documentation describes one: suffix:count rows, CR LF between, padding rows of count 0. */
    private fun range(vararg rows: Pair<String, Long>, padding: Int = 3, eol: String = "\r\n"): String {
        val r = java.util.Random(rows.size.toLong())
        val pad = List(padding) { (1..35).map { "0123456789ABCDEF"[r.nextInt(16)] }.joinToString("") to 0L }
        return (rows.toList() + pad).shuffled(r).joinToString(eol) { "${it.first}:${it.second}" }
    }
    private fun suffix(password: String) = Breach.sha1Hex(password).substring(5)
    private fun prefix(password: String) = Breach.sha1Hex(password).substring(0, 5)

    @Test fun theHashIsSha1OfTheUtf8BytesInCapitals() {
        // FIPS 180's own vectors, and three made on this machine with sha1sum
        assertEquals("DA39A3EE5E6B4B0D3255BFEF95601890AFD80709", Breach.sha1Hex(""))
        assertEquals("A9993E364706816ABA3E25717850C26C9CD0D89D", Breach.sha1Hex("abc"))
        assertEquals("5BAA61E4C9B93F3F0682250B6CF8331B7EE68FD8", Breach.sha1Hex("password"))
        assertEquals("ABF7AAD6438836DBE526AA231ABDE2D0EEF74D42", Breach.sha1Hex("correct horse battery staple"))
        assertEquals("the characters as UTF-8", "A5065DBEC31B78BF7AF7872C3458859762076CBB", Breach.sha1Hex("pässwörd✓"))
        assertFalse("a space at the end is part of the password", Breach.sha1Hex("password ") == Breach.sha1Hex("password"))
    }

    @Test fun aPrefixIsFiveCapitalHexCharactersAndNothingElse() {
        assertTrue(Breach.isPrefix("5BAA6")); assertTrue(Breach.isPrefix("00000")); assertTrue(Breach.isPrefix("FFFFF"))
        for (bad in listOf("", "5BAA", "5BAA61", "5baa6", "5BAAG", "5BAA ", " 5BAA", "5BA/6", "../..", "5BAA6\n", "5BAA6/", "٥BAA6", "5BAA６"))
            assertFalse("\"$bad\"", Breach.isPrefix(bad))
    }

    @Test fun aRangeAnswerIsReadStrictly() {
        val a = "0018A45C4D1DEF81644B54AB7F969B88D65"; val b = "00D4F6E8FA6EECAD2A3AA415EEC418D38EC"; val pad = "011053FD0102E94D6AE2F8B83D76FAF94F6"
        fun rows(t: String) = (Breach.parseRange(t) as Breach.Range.Rows)
        fun refused(t: String) = (Breach.parseRange(t) as? Breach.Range.Refused)?.why
        // the shapes a real answer may have
        for (eol in listOf("\r\n", "\n")) for (end in listOf("", eol)) {
            val r = rows("$a:3$eol$b:10434$eol$pad:0$end")
            assertEquals(mapOf(a to 3L, b to 10434L), r.counts); assertEquals("padding is counted as a row and left out", 3, r.rows)
        }
        assertEquals("small letters are the same hash", mapOf(a to 1L), rows(a.lowercase() + ":1").counts)
        assertEquals(9_999_999_999L, rows("$a:9999999999").counts[a])
        assertTrue("only padding: nothing found", rows("$pad:0\r\n").counts.isEmpty())
        // everything else is refused, with a reason
        val bad = mapOf(
            "empty" to "", "a line break alone" to "\r\n", "34 characters" to a.drop(1) + ":3", "36 characters" to a + "0:3", "not hex" to a.dropLast(1) + "G:3",
            "no colon" to "$a 3", "no count" to "$a:", "a minus" to "$a:-3", "a plus" to "$a:+3", "a space before the count" to "$a: 3", "a space after" to "$a:3 ",
            "eleven figures" to "$a:12345678901", "a fraction" to "$a:3.5", "an empty line between" to "$a:3\r\n\r\n$b:1", "an empty line first" to "\r\n$a:3",
            "two line breaks at the end" to "$a:3\r\n\r\n", "a CR alone" to "$a:3\r$b:1", "the same row twice" to "$a:3\r\n$a:3", "the same suffix twice in two cases" to "$a:3\r\n${a.lowercase()}:4",
            "a byte order mark" to "\uFEFF$a:3", "a page of HTML" to "<html><body>Rate limit exceeded</body></html>", "JSON" to "{\"$a\":3}", "a header line" to "suffix:count\r\n$a:3",
            "a whole hash" to "5BAA6$a:3", "a nul" to "$a:3\u0000", "a tab" to "$a:\t3", "other digits" to "$a:٣",
        )
        for ((what, text) in bad) assertNotNull("$what must be refused", refused(text))
        // the bounds
        val one = { i: Int -> "%035X:1".format(i) }
        assertEquals(Breach.MAX_ROWS, rows((0 until Breach.MAX_ROWS).joinToString("\r\n") { one(it) }).rows)
        assertNotNull(refused((0..Breach.MAX_ROWS).joinToString("\r\n") { one(it) }))
        assertNotNull("longer than any real answer", refused("$a:3\r\n".repeat(Breach.MAX_BODY / 39 + 1)))
        assertNotNull(refused("A".repeat(Breach.MAX_BODY + 1)))
    }

    @Test fun oneRequestPerDifferentPrefixAndTheVerdictIsTheCount() {
        val passwords = listOf("password", "password", "correct horse battery staple", "Tr0ub4dor&3", "")
        val run = Breach.Run("job", passwords, salt, asked = true, random = java.util.Random(1), clock = { now })
        assertEquals("the same password twice is one request; an empty one is none", 3, run.total)
        val handed = run.take(16)
        assertEquals(setOf(prefix("password"), prefix("correct horse battery staple"), prefix("Tr0ub4dor&3")), handed.toSet())
        assertTrue("only prefixes are handed out", handed.all { Breach.isPrefix(it) })
        assertTrue("nothing twice while an answer is awaited", run.take(16).isEmpty())

        assertNull(run.answer(prefix("password"), range(suffix("password") to 3_861_493L, suffix("other") to 7L)))
        now += 1000
        assertNull(run.answer(prefix("Tr0ub4dor&3"), range(suffix("not it") to 2L)))
        assertNull("a suffix there as padding (count 0) is not found", run.answer(prefix("correct horse battery staple"), range(suffix("correct horse battery staple") to 0L)))
        assertTrue(run.finished); assertEquals(3, run.answered); assertEquals(0, run.failed)
        val r = run.results()
        assertEquals(3_861_493L, r[Breach.tagOf(salt, "password")]!!.count)
        assertEquals(0L, r[Breach.tagOf(salt, "Tr0ub4dor&3")]!!.count); assertEquals(now, r[Breach.tagOf(salt, "Tr0ub4dor&3")]!!.at)
        assertEquals(0L, r[Breach.tagOf(salt, "correct horse battery staple")]!!.count)
        assertEquals(3, r.size)
    }

    @Test fun aCarrierCanOnlyAnswerWhatItWasHandedAndOnlyOnce() {
        val run = Breach.Run("job", listOf("password", "letmein", "hunter2"), salt, asked = true, random = java.util.Random(2), clock = { now })
        val p = prefix("password")
        assertEquals("before anything was handed out", Breach.Run.NOT_ASKED, run.answer(p, range(suffix("password") to 5L)))
        val first = run.take(1).single()
        val other = listOf("password", "letmein", "hunter2").map(::prefix).first { it != first }
        assertEquals("a prefix of the run that was not handed out yet", Breach.Run.NOT_ASKED, run.answer(other, range("0".repeat(35) to 1L)))
        assertEquals("a prefix of no password here", Breach.Run.NOT_ASKED, run.answer("00000", range("0".repeat(35) to 1L)))
        assertNull(run.answer(first, range("0".repeat(35) to 1L)))
        assertEquals("the same prefix again", Breach.Run.NOT_ASKED, run.answer(first, range("1".repeat(35) to 9L)))
        assertEquals(1, run.answered)
        // an answer that is no range answer ends that prefix, with the reason kept for the person
        val second = run.take(1).single()
        assertNotNull(run.answer(second, "<html>blocked</html>"))
        assertEquals(1, run.failed); assertTrue(run.errors.single().contains("not a range answer"))
        assertEquals("…and cannot be put right afterwards", Breach.Run.NOT_ASKED, run.answer(second, range("0".repeat(35) to 1L)))
    }

    @Test fun whatWasNotBroughtBackIsHandedOutAgainAndThenGivenUp() {
        val run = Breach.Run("job", listOf("password"), salt, asked = false, random = java.util.Random(3), clock = { now }, answerMs = 1000, tries = 3)
        val p = run.take(8).single()
        assertTrue(run.take(8).isEmpty())
        now += 1000; assertEquals("not brought back in time: handed out again", listOf(p), run.take(8))
        assertTrue("said to have failed: handed out again at once", run.fail(p, "the service did not answer")); assertEquals(listOf(p), run.take(8))
        assertTrue(run.fail(p, "the service did not answer (504)"))
        assertTrue(run.finished); assertEquals(1, run.failed); assertEquals(listOf("the service did not answer (504)"), run.errors)
        assertFalse(run.fail(p, "again")); assertTrue(run.results().isEmpty())
        // one that never comes back at all is given up after its tries
        val quiet = Breach.Run("job", listOf("password"), salt, asked = false, clock = { now }, answerMs = 1000, tries = 2)
        quiet.take(8); now += 1000; quiet.take(8); now += 1000
        assertTrue(quiet.take(8).isEmpty()); assertTrue(quiet.finished); assertEquals(listOf("no answer was brought back"), quiet.errors)
    }

    @Test fun anAnswerIsKeptSealedPerPasswordAndGoesWhenThePasswordChanges() {
        val s = session()
        val mail = s.save(null, EntryDraft(title = "Mail", user = "me", password = "password"))
        val shop = s.save(null, EntryDraft(title = "Shop", user = "me", password = "password"))
        val bank = s.save(null, EntryDraft(title = "Bank", user = "me", password = "kzqxjvwpbmtyh-7Q"))
        s.save(null, EntryDraft(title = "Forum", user = "me", password = "never-asked-about"))
        assertEquals(4, Breach.judged(s.state).size)
        assertNull(Breach.Stored.read(s.state)); assertEquals(0, Breach.report(s.state).answered)
        assertFalse("nothing to keep: nothing written", Breach.keep(s, salt, emptyMap()))

        val t0 = now
        assertTrue(Breach.keep(s, salt, mapOf(
            Breach.tagOf(salt, "password") to Breach.Result(3_861_493, t0), Breach.tagOf(salt, "kzqxjvwpbmtyh-7Q") to Breach.Result(0, t0),
            Breach.tagOf(salt, "a password of no entry") to Breach.Result(12, t0))))
        var r = Breach.report(s.state)
        assertEquals("both entries with that password", setOf(mail, shop), r.found.map { it.entry.uid }.toSet())
        assertEquals(3_861_493L, r.found.first().result.count); assertEquals(t0 / 1000 * 1000, r.found.first().result.at)
        assertEquals(3, r.answered); assertEquals(4, r.judged); assertEquals(1, r.waiting)
        assertEquals("an answer for no password of the vault is not kept", 2, Breach.Stored.read(s.state)!!.results.size)
        assertEquals(0L, Breach.of(s.state, s.state.entry(bank)!!)!!.count)
        // the vault holds it as one line of its own kind, which no list of the person's entries shows
        val line = s.state.entry(Breach.UID)!!
        assertEquals(Breach.KIND, line.current.kind)
        assertTrue(listOf(s.state.kept, s.state.logins, s.state.made, s.state.sites, s.state.archived, s.state.binShown).none { l -> l.any { it.uid == Breach.UID } })
        assertFalse("no plain hash of a password is in it", line.current.json.toString().contains(Breach.sha1Hex("password"), ignoreCase = true))
        assertFalse(line.current.json.toString().contains("password\":\"password"))
        assertFalse("the same answers again: nothing written", Breach.keep(s, salt, mapOf(Breach.tagOf(salt, "password") to Breach.Result(3_861_493, t0 + 400))))

        // THE PASSWORD CHANGES: its answer no longer shows, at once, with nothing written for that
        val versions = s.state.versionCount
        now += 60_000
        s.save(mail, EntryDraft(title = "Mail", user = "me", password = "a-new-one-Zx81!"))
        assertEquals(versions + 1, s.state.versionCount)
        assertNull(Breach.of(s.state, s.state.entry(mail)!!))
        assertEquals(listOf(shop), Breach.report(s.state).found.map { it.entry.uid })
        // …and changed back, the answer of that password shows again (it is the password's, with its date)
        s.save(shop, EntryDraft(title = "Shop", user = "me", password = "another-Zx81!"))
        assertTrue(Breach.report(s.state).found.isEmpty())
        // the next write drops what no password answers to any more
        now += 60_000
        assertTrue(Breach.keep(s, salt, mapOf(Breach.tagOf(salt, "a-new-one-Zx81!") to Breach.Result(0, now))))
        assertEquals(setOf(Breach.tagOf(salt, "a-new-one-Zx81!"), Breach.tagOf(salt, "kzqxjvwpbmtyh-7Q")), Breach.Stored.read(s.state)!!.results.keys)

        // answers made under another salt (another device wrote the line first) are tags of nothing: not mixed in
        val other = ByteArray(16) { 9 }
        Breach.keep(s, other, mapOf(Breach.tagOf(other, "another-Zx81!") to Breach.Result(5, now)))
        assertTrue(Breach.Stored.read(s.state)!!.salt.contentEquals(salt)); assertTrue(Breach.report(s.state).found.isEmpty())

        // deleted and archived entries are not looked at; forgetting empties the line and keeps its salt
        r = Breach.report(s.state); assertEquals(2, r.answered)
        s.delete(bank); assertEquals(1, Breach.report(s.state).answered)
        Breach.forget(s)
        assertTrue(Breach.Stored.read(s.state)!!.results.isEmpty()); assertTrue(Breach.Stored.read(s.state)!!.salt.contentEquals(salt))
        assertEquals(0, Breach.report(s.state).answered)
    }

    @Test fun twoDevicesAnswersAreOneEntryAndASecondDeviceReadsWhatTheFirstFound() {
        val keys = Phrase.generate()
        val sync = tmp.newFolder()
        val a = VaultSession(VaultKeys.of(keys), "aaaa000000000001", FileFolder(tmp.newFolder()), FileFolder(sync), { now }).also { it.refresh() }
        a.save(null, EntryDraft(title = "Mail", user = "me", password = "password"))
        Breach.keep(a, salt, mapOf(Breach.tagOf(salt, "password") to Breach.Result(42, now)))
        val b = VaultSession(VaultKeys.of(keys), "bbbb000000000002", FileFolder(tmp.newFolder()), FileFolder(sync), { now }).also { it.refresh() }
        assertEquals("a phone that cannot ask shows what the computer found", 42L, Breach.report(b.state).found.single().result.count)
    }

    @Test fun whatTheKeptLineHoldsIsReadWithBounds() {
        val s = session()
        s.save(null, EntryDraft(title = "Mail", password = "password"))
        fun stored(results: String, saltHex: String = salt.joinToString("") { "%02x".format(it) }): Breach.Stored? {
            s.save(Breach.UID, EntryDraft(kind = Breach.KIND, title = "x", fields = listOf(EntryVersion.Field("salt", saltHex, true), EntryVersion.Field("results", results, true))))
            return Breach.Stored.read(s.state)
        }
        val t = Breach.tagOf(salt, "password")
        assertEquals(7L, stored("$t:7:1800000000")!!.of("password")!!.count)
        assertEquals("what is not a result is passed over", 7L, stored("junk  $t:7:1800000000 $t:x:1 :: ${"f".repeat(16)}:-1:5 ${"F".repeat(16)}:1:5 $t:1:2:3")!!.of("password")!!.count)
        assertEquals(1, stored("junk  $t:7:1800000000 $t:x:1 ::")!!.results.size)
        assertNull("a count beyond its figures is no result", stored("$t:12345678901:1800000000")!!.of("password"))
        assertNull("no salt, no answers", stored("$t:7:1800000000", "zz"))
        assertNull(stored("$t:7:1800000000", "00"))
        assertTrue(stored("x".repeat(500_000))!!.results.isEmpty())
    }

    @Test fun theTagIsWhatTheFormatSays() {
        // docs/EUSAFE_FORMAT.md §16's vector, made with another implementation (Python's hmac)
        assertEquals("01080f161d242b323940474e555c636a", salt.joinToString("") { "%02x".format(it) })
        assertEquals("fda46cdfdf5ce529", Breach.tagOf(salt, "password"))
    }

    @Test fun figuresAreSaidAsTheyCame() {
        assertEquals("1 time", Breach.times(1)); assertEquals("12 times", Breach.times(12))
        assertEquals("3\u202F861\u202F493 times", Breach.times(3_861_493)); assertEquals("1\u202F000 times", Breach.times(1000))
    }
}
