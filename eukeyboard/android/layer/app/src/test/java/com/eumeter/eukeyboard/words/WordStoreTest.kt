// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.words

import com.eumeter.common.CarryJournal
import com.eumeter.eukeyboard.words.WordStore.How
import com.eumeter.eukeyboard.words.WordStore.Seen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** The person's words as plain files: every word here is made up. */
class WordStoreTest {
    private var clock = 1_800_000_000_000L
    private fun dir(): File = Files.createTempDirectory("euwords").toFile().also { it.deleteOnExit() }
    private fun store(d: File, device: String = "phone") = WordStore(d, device) { clock++ }
    private fun day() { clock += 86_400_000L }

    @Test fun aTypoTypedOnceIsNeverLearnt() {
        val s = store(dir())
        assertEquals(Seen.CANDIDATE, s.used("teh", "en", false))
        assertTrue(s.known(listOf("en")).isEmpty())
        assertEquals(How.CANDIDATE, s.find("teh", "en")!!.how)
    }

    @Test fun threeUsesLearnAWord() {
        val s = store(dir())
        assertEquals(Seen.CANDIDATE, s.used("Quillfeather", "en", false))
        assertEquals(Seen.CANDIDATE, s.used("Quillfeather", "en", false))
        assertEquals(Seen.NOW_LEARNED, s.used("Quillfeather", "en", false))
        assertEquals(Seen.KNOWN, s.used("Quillfeather", "en", false))
        assertEquals(listOf("Quillfeather"), s.known(listOf("en")).map { it.first })
        // learnt in English: not offered while typing French only
        assertTrue(s.known(listOf("fr")).isEmpty())
    }

    @Test fun aDictionaryWordLeavesNoLine() {
        val d = dir(); val s = store(d)
        assertEquals(Seen.KNOWN, s.used("house", "en", true))
        assertTrue(s.all().isEmpty())
        assertFalse(File(d, "words/phone.jsonl").exists())
    }

    @Test fun keepIsAtOnceAndForEveryLanguage() {
        val s = store(dir())
        s.used("Marloweby", "fr", false)
        val k = s.keep("Marloweby")!!
        assertEquals(How.KEPT, k.how); assertEquals("", k.lang); assertEquals(1, k.uses)
        assertEquals(listOf("Marloweby"), s.known(listOf("en")).map { it.first })
        assertEquals(listOf("Marloweby"), s.known(listOf("fr")).map { it.first })
        assertEquals(1, s.all().size)                       // the French candidate folded into the kept line
        assertEquals(Seen.KNOWN, s.used("Marloweby", "fr", false))
        assertEquals(1, s.all().size)
    }

    @Test fun whatIsOnDiskIsWhatStands() {
        val d = dir(); val s = store(d)
        s.keep("Marloweby"); repeat(3) { s.used("zorblat", "en", false) }; s.used("teh", "en", false); s.forget("zorblat", "en")
        val again = store(d)
        assertEquals(s.all().map { it.uid to it.how }.toSet(), again.all().map { it.uid to it.how }.toSet())
        assertEquals(How.FORGOTTEN, again.find("zorblat", "en")!!.how)
        // and it is plain text a person can read
        val text = File(d, "words/phone.jsonl").readText()
        assertTrue(text.contains("\"word\":\"Marloweby\"")); assertTrue(text.contains("\"how\":\"kept\""))
        assertTrue(Regex("\"first\":\"\\d{4}/\\d{2}/\\d{2}\"").containsMatchIn(text))
    }

    @Test fun forgetStopsAWordAndTypingItAgainStartsFromNothing() {
        val s = store(dir())
        repeat(3) { s.used("zorblat", "en", false) }
        assertTrue(s.forget("zorblat", "en"))
        assertTrue(s.known(listOf("en")).isEmpty()); assertTrue(s.forgotten("zorblat"))
        assertEquals(Seen.CANDIDATE, s.used("zorblat", "en", false))
        assertEquals(Seen.CANDIDATE, s.used("zorblat", "en", false))
        assertEquals(Seen.NOW_LEARNED, s.used("zorblat", "en", false))
    }

    @Test fun forgettingAKeptWordTakesItDown() {
        val d = dir(); val s = store(d)
        s.keep("Marloweby"); s.forget("Marloweby")
        assertTrue(s.known(listOf("en")).isEmpty())
        assertTrue(store(d).known(listOf("en")).isEmpty())
        // and keeping it again brings it back
        s.keep("Marloweby")
        assertEquals(listOf("Marloweby"), store(d).known(listOf("en")).map { it.first })
    }

    @Test fun takingAWordBackCountsAgainstIt() {
        val s = store(dir())
        s.used("teh", "en", false); s.used("teh", "en", false)
        s.undone("teh", "en"); s.undone("teh", "en")
        assertNull(s.find("teh", "en"))
        repeat(3) { s.used("zorblat", "en", false) }
        s.undone("zorblat", "en")
        assertEquals(How.CANDIDATE, s.find("zorblat", "en")!!.how)
        s.keep("Marloweby"); s.undone("Marloweby", "en")
        assertEquals(How.KEPT, s.find("Marloweby", "en")!!.how)   // what the person decided is not taken back by a deletion
    }

    @Test fun twoDevicesNeverWriteTheSameFileAndAgree() {
        val d = dir(); val phone = store(d, "phone"); val tablet = store(d, "tablet")
        phone.keep("Marloweby"); repeat(3) { tablet.used("zorblat", "fr", false) }
        assertEquals(setOf("phone.jsonl", "tablet.jsonl"), File(d, "words").list()!!.toSet())
        assertEquals(setOf("Marloweby", "zorblat"), phone.known(listOf("fr")).map { it.first }.toSet())
        assertEquals(setOf("Marloweby", "zorblat"), tablet.known(listOf("fr")).map { it.first }.toSet())
    }

    @Test fun aForgetOnOneDeviceHoldsOnTheOther() {
        val d = dir(); val phone = store(d, "phone"); val tablet = store(d, "tablet")
        repeat(3) { tablet.used("zorblat", "en", false) }
        phone.forget("zorblat", "en")
        assertTrue(tablet.known(listOf("en")).isEmpty())
        // the tablet's older line is still in its file; the fold, not a rewrite, is what holds it down
        assertTrue(File(d, "words/tablet.jsonl").readText().contains("learned"))
        // typed there again it starts from one, not from the three it had
        assertEquals(Seen.CANDIDATE, tablet.used("zorblat", "en", false))
        assertEquals(1, phone.find("zorblat", "en")!!.uses)
    }

    @Test fun readingTheSameFilesTwiceOrInAnyOrderChangesNothing() {
        val d = dir(); val phone = store(d, "phone"); val tablet = store(d, "tablet")
        phone.keep("Marloweby"); repeat(4) { tablet.used("zorblat", "en", false) }; repeat(2) { phone.used("zorblat", "en", false) }
        tablet.forget("teh", "en"); phone.used("teh", "en", false)
        val a = File(d, "words/phone.jsonl").readText(); val b = File(d, "words/tablet.jsonl").readText()
        val one = WordStore.fold(listOf(a, b))
        assertEquals(one, WordStore.fold(listOf(b, a)))
        assertEquals(one, WordStore.fold(listOf(a, b, a, b)))
        assertEquals(3, one["en|zorblat"]!!.uses)            // as the tablet last wrote it
        assertEquals(How.CANDIDATE, one["en|teh"]!!.how)     // typed after the forget
    }

    @Test fun countsAreTheLargestNeverTheSum() {
        fun l(by: String, at: Long, uses: Int) = CarryJournal.line("en|zorblat", at, by, WordStore.data(WordStore.Word("zorblat", "en", How.LEARNED, uses, "2026/12/01", "2026/12/21", at, by)))
        val m = WordStore.fold(listOf(l("phone", 10, 5), l("tablet", 20, 9), l("desk", 30, 4)))
        assertEquals(9, m["en|zorblat"]!!.uses)
    }

    @Test fun aTornOrForeignLineIsSkipped() {
        val good = CarryJournal.line("|Marloweby", 5, "phone", WordStore.data(WordStore.Word("Marloweby", "", How.KEPT, 2, "2026/12/21", "2026/12/21", 5, "phone")))
        val liar = CarryJournal.line("|Other", 6, "phone", WordStore.data(WordStore.Word("Marloweby", "", How.FORGOTTEN, 0, "", "", 6, "phone")))
        val odd = CarryJournal.line("en|x y", 7, "phone", org.json.JSONObject().put("word", "x y").put("lang", "en").put("how", "kept"))
        val m = WordStore.fold(listOf("$good\n{\"uid\":\"|Marl\n$liar\n$odd\nnot json at all\n{\"uid\":\"en|q\",\"at\":1,\"by\":\"p\",\"data\":{\"how\":\"shouted\",\"word\":\"q\",\"lang\":\"en\"}}"))
        assertEquals(setOf("|Marloweby"), m.keys)
        assertEquals(How.KEPT, m["|Marloweby"]!!.how)
    }

    @Test fun aKnownWordsCountIsNotWrittenAtEveryUse() {
        val d = dir(); val s = store(d)
        s.keep("Marloweby")
        val before = File(d, "words/phone.jsonl").readLines().size
        repeat(50) { s.used("Marloweby", "en", false) }
        val lines = File(d, "words/phone.jsonl").readLines().size - before
        assertTrue("wrote $lines lines for 50 uses", lines <= 7)
        assertEquals(50, s.find("Marloweby", "en")!!.uses)
        day(); s.used("Marloweby", "en", false)
        assertEquals(51, store(d).find("Marloweby", "en")!!.uses)   // a new day writes it
    }

    @Test fun whatIsNotAWord() {
        val s = store(dir())
        for (w in listOf("", "  ", "12345", "two words", "a\tb", "x".repeat(49), "!!!")) {
            assertEquals(w, Seen.NOT_A_WORD, s.used(w, "en", false)); assertNull(s.keep(w))
        }
        assertNotNull(s.keep("aujourd'hui")); assertNotNull(s.keep("C-3PO")); assertNotNull(s.keep("日本語"))
    }

    @Test fun learnAfterIsTheSetting() {
        val s = store(dir()); s.learnAfter = 1
        assertEquals(Seen.NOW_LEARNED, s.used("zorblat", "en", false))
        val t = store(dir()); t.learnAfter = 5
        repeat(4) { assertEquals(Seen.CANDIDATE, t.used("zorblat", "en", false)) }
        assertEquals(Seen.NOW_LEARNED, t.used("zorblat", "en", false))
    }

    @Test fun aLongFileIsWrittenDownToItsLastLines() {
        val d = dir(); val s = store(d)
        s.learnAfter = 1_000_000
        repeat(1500) { i -> s.used("w" + ('a' + i % 20), "en", false) }
        val f = File(d, "words/phone.jsonl")
        assertTrue(f.length() > WordStore.COMPACT_BYTES)
        val fresh = store(d); fresh.all()
        assertEquals(20, f.readLines().size)
        assertEquals(75, fresh.find("wa", "en")!!.uses)
    }
}
