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
    private fun fold(vararg files: Pair<String, String>) = WordStore.fold(files.asSequence(), clock)
    private fun line(by: String, at: Long, word: String, lang: String, how: How, uses: Int = 1) =
        CarryJournal.line(WordStore.uid(lang, word), at, by, WordStore.data(WordStore.Word(word, lang, how, uses, "2026/12/01", "2026/12/21", at, by)))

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

    @Test fun aForgetUndoneLeavesTheWordAsItWas() {
        val d = dir(); val s = store(d)
        repeat(3) { s.used("zorblat", "en", false) }
        val was = s.find("zorblat", "en")!!
        assertEquals(How.LEARNED, was.how)
        s.forget("zorblat", "en")
        s.restore(was)
        assertFalse(s.forgotten("zorblat"))
        assertEquals(listOf("zorblat"), s.known(listOf("en")).map { it.first })
        // and it is so in the file, for the next start and for the other devices
        val again = store(d).find("zorblat", "en")!!
        assertEquals(How.LEARNED, again.how); assertEquals(3, again.uses)
    }

    @Test fun aWordIsNeverBothKeptAndForgotten() {
        val d = dir(); val s = store(d)
        // seen under a language, kept, forgotten, typed again, forgotten, kept: as a thumb does it
        s.used("zorblat", "en", false); s.keep("zorblat"); s.forget("zorblat", "en")
        assertEquals(listOf(How.FORGOTTEN), s.all().filter { it.word == "zorblat" }.map { it.how })
        s.used("zorblat", "en", false)
        assertEquals(listOf(How.CANDIDATE), s.all().filter { it.word == "zorblat" }.map { it.how })
        assertFalse(s.forgotten("zorblat"))
        s.forget("zorblat"); s.keep("zorblat")
        assertEquals(listOf(How.KEPT), s.all().filter { it.word == "zorblat" }.map { it.how })
        assertEquals(listOf(How.KEPT), store(d).all().filter { it.word == "zorblat" }.map { it.how })
        assertEquals(listOf("zorblat"), store(d).known(listOf("fr")).map { it.first })
    }

    @Test fun forgettingHereOutweighsWhatAnotherDeviceLearntBefore() {
        val d = dir(); val words = File(d, WordStore.KIND).apply { mkdirs() }
        File(words, "tablet.jsonl").writeText(line("tablet", clock - 1000, "zorblat", "fr", How.LEARNED, 9) + "\n")
        val s = store(d)
        assertEquals(listOf("zorblat"), s.known(listOf("fr")).map { it.first })
        s.forget("zorblat")
        assertTrue(s.known(listOf("fr", "en")).isEmpty())
        // and a line the tablet writes after the forget, having typed it again, starts it again there
        File(words, "tablet.jsonl").writeText(line("tablet", clock + 1000, "zorblat", "fr", How.CANDIDATE, 1) + "\n")
        clock += 2000
        assertEquals(listOf(How.CANDIDATE), store(d).all().filter { it.word == "zorblat" }.map { it.how })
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
        val pa = "phone.jsonl" to a; val pb = "tablet.jsonl" to b
        val one = fold(pa, pb)
        assertEquals(one, fold(pb, pa))
        assertEquals(one, fold(pa, pb, pa, pb))
        assertEquals(3, one["en|zorblat"]!!.uses)            // as the tablet last wrote it
        assertEquals(How.CANDIDATE, one["en|teh"]!!.how)     // typed after the forget
    }

    @Test fun countsAreTheLargestNeverTheSum() {
        fun l(by: String, at: Long, uses: Int) = CarryJournal.line("en|zorblat", at, by, WordStore.data(WordStore.Word("zorblat", "en", How.LEARNED, uses, "2026/12/01", "2026/12/21", at, by)))
        val m = fold("phone.jsonl" to l("phone", 10, 5), "tablet.jsonl" to l("tablet", 20, 9), "desk.jsonl" to l("desk", 30, 4))
        assertEquals(9, m["en|zorblat"]!!.uses)
    }

    @Test fun aTornOrForeignLineIsSkipped() {
        val good = CarryJournal.line("|Marloweby", 5, "phone", WordStore.data(WordStore.Word("Marloweby", "", How.KEPT, 2, "2026/12/21", "2026/12/21", 5, "phone")))
        val liar = CarryJournal.line("|Other", 6, "phone", WordStore.data(WordStore.Word("Marloweby", "", How.FORGOTTEN, 0, "", "", 6, "phone")))
        val odd = CarryJournal.line("en|x y", 7, "phone", org.json.JSONObject().put("word", "x y").put("lang", "en").put("how", "kept"))
        val m = fold("phone.jsonl" to "$good\n{\"uid\":\"|Marl\n$liar\n$odd\nnot json at all\n{\"uid\":\"en|q\",\"at\":1,\"by\":\"phone\",\"data\":{\"how\":\"shouted\",\"word\":\"q\",\"lang\":\"en\"}}")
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
        for (w in listOf("", "  ", "12345", "two words", "a\tb", "x".repeat(49), "!!!", "someone@host", "http://x.y", "a/b", "a\u202Eb", "a\u200Bb", "a_b")) {
            assertEquals(w, Seen.NOT_A_WORD, s.used(w, "en", false)); assertNull(s.keep(w))
        }
        assertNotNull(s.keep("aujourd'hui")); assertNotNull(s.keep("C-3PO")); assertNotNull(s.keep("日本語"))
    }

    @Test fun aCodeIsNeverCountedByItself() {
        val s = store(dir())
        assertEquals(Seen.NOT_A_WORD, s.used("x7Gh9Kp2", "en", false))
        assertTrue(s.all().isEmpty())
        assertNotNull(s.keep("x7Gh9Kp2"))            // but the person may keep what they like
    }

    @Test fun aLineFromTheFutureIsNotBelieved() {
        // a forged or wrong-clock "forgotten" far ahead would beat every later Keep for ever
        val far = clock + 400L * 86_400_000L
        val m = fold("tablet.jsonl" to line("tablet", far, "Marloweby", "", How.FORGOTTEN), "phone.jsonl" to line("phone", clock - 5, "Marloweby", "", How.KEPT))
        assertEquals(How.KEPT, m["|Marloweby"]!!.how)
        // a clock a few hours ahead is still a clock
        val near = clock + 3_600_000L
        assertEquals(How.FORGOTTEN, fold("tablet.jsonl" to line("tablet", near, "Marloweby", "", How.FORGOTTEN), "phone.jsonl" to line("phone", clock - 5, "Marloweby", "", How.KEPT))["|Marloweby"]!!.how)
    }

    @Test fun aFileSpeaksOnlyForTheDeviceItIsNamedFor() {
        // sent under another name, lines that claim to be this phone's are not this phone's
        val forged = line("phone", clock - 1, "Marloweby", "", How.FORGOTTEN)
        val mine = line("phone", clock - 10, "Marloweby", "", How.KEPT)
        assertEquals(How.KEPT, fold("phone.jsonl" to mine, "other.jsonl" to forged)["|Marloweby"]!!.how)
        // a conflict copy of a device's own file is that device's
        assertEquals(How.FORGOTTEN, fold("phone.jsonl" to mine, "phone.conflict-1.jsonl" to forged)["|Marloweby"]!!.how)
    }

    @Test fun oneDevicesDeletionDoesNotEraseAnothersLearntWord() {
        val d = dir(); val tablet = store(d, "tablet")
        repeat(3) { tablet.used("zorblat", "en", false) }
        val d2 = dir(); val alone = store(d2, "phone")    // the phone, before the tablet's file arrived: types it once, deletes it
        alone.used("zorblat", "en", false); alone.undone("zorblat", "en")
        val m = fold("tablet.jsonl" to File(d, "words/tablet.jsonl").readText(), "phone.jsonl" to File(d2, "words/phone.jsonl").readText())
        assertEquals(How.LEARNED, m["en|zorblat"]!!.how)
        val phone = store(d, "phone"); phone.undone("zorblat", "en")   // nor does the phone take back what the tablet counted
        assertEquals(How.LEARNED, phone.find("zorblat", "en")!!.how)
    }

    @Test fun tooManyOrTooLargeFilesAreNotRead() {
        val d = dir(); File(d, "words").mkdirs()
        repeat(WordStore.MAX_FILES + 8) { i -> File(d, "words/dev%03d.jsonl".format(i)).writeText(line("dev%03d".format(i), clock - 100, "word$i".replace(Regex("\\d")) { ('a' + it.value.toInt()).toString() }, "en", How.LEARNED, 3) + "\n") }
        File(d, "words/zbig.jsonl").writeText("x".repeat((WordStore.MAX_FILE_BYTES + 1).toInt()))
        assertEquals(WordStore.MAX_FILES, store(d).all().size)
    }

    @Test fun whatWasOnlySeenLongAgoIsLetGo() {
        val old = line("phone", clock - 100L * 86_400_000L, "teh", "en", How.CANDIDATE)
        val recent = line("phone", clock - 5L * 86_400_000L, "zorbla", "en", How.CANDIDATE)
        val kept = line("phone", clock - 300L * 86_400_000L, "Marloweby", "", How.KEPT)
        val left = WordStore.prune("$old\n$recent\n$kept\n", clock)
        assertFalse(left.contains("\"teh\"")); assertTrue(left.contains("zorbla")); assertTrue(left.contains("Marloweby"))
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
