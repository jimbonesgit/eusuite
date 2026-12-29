// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.words

import com.eumeter.common.CarryJournal
import com.eumeter.eukeyboard.words.MistakeStore.Counted
import com.eumeter.eukeyboard.words.MistakeStore.How
import com.eumeter.eukeyboard.words.MistakeStore.Mistake
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** The mistakes a person often corrects, as plain files: every word and pair here is made up. */
class MistakeStoreTest {
    private var clock = 1_800_000_000_000L
    private fun dir(): File = Files.createTempDirectory("eumistakes").toFile().also { it.deleteOnExit() }
    private fun store(d: File, device: String = "phone") = MistakeStore(d, device) { clock++ }.also { dirs[it] = d }
    private fun MistakeStore.fix(typed: String, meant: String, lang: String = "en", typedIsWord: Boolean = false, meantIsWord: Boolean = true) =
        count(typed, meant, lang, typedIsWord, meantIsWord)
    private fun line(by: String, at: Long, typed: String, meant: String, lang: String, how: How, times: Int = 1, after: Long = 0, real: Boolean = false) =
        CarryJournal.line(MistakeStore.uid(lang, typed, meant), at, by, MistakeStore.data(Mistake(typed, meant, lang, how, times, real, after, "2026/12/01", "2026/12/21", at, by)))
    private val dirs = HashMap<MistakeStore, File>()
    private fun dirOf(s: MistakeStore) = dirs.getValue(s).path
    private fun fold(vararg files: Pair<String, String>) = MistakeStore.fold(files.asSequence(), clock)

    @Test fun belowTheThresholdNothingIsOffered() {
        val s = store(dir())
        assertEquals(Counted.COUNTED, s.fix("zorbelth", "zorbleth"))
        assertEquals(Counted.COUNTED, s.fix("zorbelth", "zorbleth"))
        assertNull(s.meant("zorbelth", "en"))
        assertTrue(s.learntNow().isEmpty())
        assertEquals(2, s.all().single().times)
    }

    @Test fun atTheThresholdItIsOffered() {
        val s = store(dir())
        repeat(2) { s.fix("zorbelth", "zorbleth") }
        assertEquals(Counted.NOW_LEARNT, s.fix("zorbelth", "zorbleth"))
        assertEquals(Counted.LEARNT, s.fix("zorbelth", "zorbleth"))
        assertEquals("zorbleth", s.meant("zorbelth", "en"))
        assertEquals(mapOf("en|zorbelth" to "zorbleth"), s.learntNow())
        // what was meant is never itself corrected, and a form nobody corrected is left alone
        assertNull(s.meant("zorbleth", "en"))
        assertNull(s.meant("zorbelht", "en"))
    }

    @Test fun theThresholdIsASetting() {
        val s = store(dir())
        s.learnAfter = 1
        assertEquals(Counted.NOW_LEARNT, s.fix("zorbelth", "zorbleth"))
        s.learnAfter = 5
        assertNull(s.meant("zorbelth", "en"))
        repeat(4) { s.fix("zorbelth", "zorbleth") }
        assertEquals("zorbleth", s.meant("zorbelth", "en"))
    }

    @Test fun aCorrectionTakenBackStartsThePairAgain() {
        val s = store(dir())
        repeat(3) { s.fix("zorbelth", "zorbleth") }
        assertEquals("zorbleth", s.meant("zorbelth", "en"))
        assertTrue(s.reverted("zorbelth", "zorbleth"))
        // back to the start: not made, not offered, not listed, and nothing held
        assertNull(s.meant("zorbelth", "en"))
        assertNull(s.offer("zorbelth", "en"))
        assertTrue(s.all().isEmpty())
        assertTrue(s.refusedNow().isEmpty())
        // the same count as the first time makes it again
        repeat(2) { assertEquals(Counted.COUNTED, s.fix("zorbelth", "zorbleth")) }
        assertEquals(Counted.NOW_LEARNT, s.fix("zorbelth", "zorbleth"))
        assertEquals("zorbleth", s.meant("zorbelth", "en"))
        // taken back as the keyboard wrote it at the start of a sentence: the same pair
        assertTrue(s.reverted("Zorbelth", "Zorbleth", "en"))
        assertNull(s.meant("zorbelth", "en"))
        // a pair that is not there is not made by taking something back
        assertFalse(s.reverted("quimbel", "quimble"))
    }

    @Test fun howeverOftenTakenBackTheSameCountMakesItAgain() {
        val s = store(dir())
        repeat(3) { s.fix("zorbelth", "zorbleth") }
        repeat(3) { s.reverted("zorbelth", "zorbleth") }
        repeat(3) { s.fix("zorbelth", "zorbleth") }
        assertEquals("zorbleth", s.meant("zorbelth", "en"))
        // and the same when the files are read again
        assertEquals("zorbleth", store(File(dirOf(s))).meant("zorbelth", "en"))
    }

    @Test fun taughtWithAlwaysItIsCorrectedAtOnceAndEveryTime() {
        val s = store(dir())
        val m = s.always("Teh", "the", "en")!!
        assertEquals("teh", m.typed); assertTrue(m.always)
        assertEquals(MistakeStore.Offer("the", true, true), s.offer("teh", "en"))
        assertEquals("the", s.meant("teh", "en"))
        // taking one correction back leaves it
        assertTrue(s.reverted("teh", "the"))
        assertEquals("the", s.meant("teh", "en"))
        // it is listed, read again from the file, and is the person's to forget
        val again = store(File(dirOf(s)))
        assertTrue(again.all().single().always)
        assertEquals("the", again.meant("teh", "en"))
        again.forget(again.all().single())
        assertNull(again.offer("teh", "en"))
        assertTrue(again.all().isEmpty())
    }

    @Test fun alwaysMayBeAnyTwoWordsAndARealWordToo() {
        val s = store(dir())
        // not near, a word finished, a real word typed: all the person's to say
        assertEquals("though", s.always("tho", "though", "en")!!.meant)
        assertEquals("tomorrow", s.always("tmrw", "tomorrow", "en")!!.meant)
        // the same word, or no word: nothing
        assertEquals("the capital was typed too", "respect", s.always("Respec", "Respect", "en")!!.meant)
        assertEquals("Paris", s.always("pariss", "Paris", "en")!!.meant)
        assertNull(s.always("the", "The", "en"))
        assertNull(s.always("teh", "t3h", "en"))
        assertNull(s.always("", "the", "en"))
        // a learnt pair for the same form gives way to the one taught
        repeat(5) { s.fix("tho", "the") }
        assertEquals("though", s.meant("tho", "en"))
        // where what was typed is a word here, a learnt pair is not made and a taught one is
        val taught = MistakeStore.Offer("though", true, true)
        assertTrue(MistakeStore.placing(taught, -1, 3, false, true, true, false) { false }.correct)
        assertFalse(MistakeStore.placing(taught, -1, 3, false, false, false, true) { true }.correct)   // not where no correction may happen
    }

    @Test fun alwaysTakenBackWithUndoIsAnOrdinaryPairAgain() {
        val s = store(dir())
        val m = s.always("teh", "the", "en")!!
        s.notAlways(m)
        assertNull(s.meant("teh", "en"))
        assertEquals(MistakeStore.Offer("the", false), s.offer("teh", "en"))
        assertFalse(s.all().single().always)
    }

    @Test fun aSwitchedOffPairTaughtWithAlwaysIsOnAgain() {
        val s = store(dir())
        s.fix("zorbelth", "zorbleth"); s.switch(s.all().single(), true)
        assertNull(s.offer("zorbelth", "en"))
        s.always("zorbelth", "zorbleth", "en")
        assertEquals("zorbleth", s.meant("zorbelth", "en"))
        assertFalse(store(File(dirOf(s))).all().single().off)
    }

    @Test fun takenBackToNothing() {
        val s = store(dir())
        s.fix("zorbelth", "zorbleth")
        repeat(5) { s.reverted("zorbelth", "zorbleth") }
        // down to nothing: not listed, not offered, and never below nothing
        assertTrue(s.all().isEmpty())
        assertNull(s.offer("zorbelth", "en"))
        // what the page does not list holds nothing back
        assertTrue(s.refusedNow().isEmpty())
        assertEquals(Counted.COUNTED, s.fix("zorbelth", "zorbleth"))
        assertEquals(1, s.all().single().times)
    }

    @Test fun offeredFromTheFirstCorrectionAndMadeAtTheThird() {
        val s = store(dir())
        assertNull(s.offer("zorbelth", "en"))
        s.fix("zorbelth", "zorbleth")
        assertEquals(MistakeStore.Offer("zorbleth", false), s.offer("zorbelth", "en"))
        assertEquals(MistakeStore.Offer("Zorbleth", false), s.offer("Zorbelth", "en"))
        assertEquals(mapOf("en|zorbelth" to MistakeStore.Offer("zorbleth", false)), s.offersNow())
        s.fix("zorbelth", "zorbleth")
        assertFalse(s.offer("zorbelth", "en")!!.correct)
        s.fix("zorbelth", "zorbleth")
        assertEquals(MistakeStore.Offer("zorbleth", true), s.offer("zorbelth", "en"))
        // never in another language, never for another form
        assertNull(s.offer("zorbelth", "fr"))
        assertNull(s.offer("zorbelht", "en"))
    }

    @Test fun whereItGoesOnTheStripAndWhenTheKeyboardCorrects() {
        val learnt = MistakeStore.Offer("zorbleth", true)
        val once = MistakeStore.Offer("zorbleth", false)
        fun p(o: MistakeStore.Offer, already: Int = -1, size: Int = 3, ownAuto: Boolean = false, may: Boolean = true, typedKnown: Boolean = false, cleared: Boolean = true, meantKnown: Boolean = true) =
            MistakeStore.placing(o, already, size, ownAuto, may, typedKnown, cleared) { meantKnown }
        // learnt, and nothing in the way: first, and corrected to
        assertEquals(MistakeStore.Placing(0, true), p(learnt))
        assertEquals(MistakeStore.Placing(0, true), p(learnt, already = 2, ownAuto = true))
        // corrected once or twice: first on the strip, never corrected to
        assertEquals(MistakeStore.Placing(0, false), p(once))
        // each of these alone keeps the keyboard from correcting; the word is still offered first
        assertEquals(MistakeStore.Placing(0, false), p(learnt, may = false))           // auto-correction off, digits, capitals, a word gone back into
        assertEquals(MistakeStore.Placing(0, false), p(learnt, typedKnown = true))     // what was typed is a word here
        assertEquals(MistakeStore.Placing(0, false), p(learnt, cleared = false))       // or may be one in another language switched on
        assertEquals(MistakeStore.Placing(0, false), p(learnt, meantKnown = false))    // what is meant is no word here (it came from elsewhere)
        // HeliBoard is about to correct to another word: ours goes beside it, and HeliBoard's correction stands
        assertEquals(MistakeStore.Placing(1, true), p(once, ownAuto = true))
        assertEquals(MistakeStore.Placing(1, true), p(learnt, ownAuto = true, typedKnown = true))
        assertEquals(MistakeStore.Placing(1, true), p(once, already = 2, ownAuto = true))
        assertEquals(MistakeStore.Placing(0, true), p(once, already = -1, size = 0, ownAuto = true))
        // HeliBoard corrects to the very word: nothing moves
        assertEquals(MistakeStore.Placing(-1, true), p(once, already = 0, ownAuto = true))
    }

    @Test fun aPairSwitchedOffIsNeitherOfferedNorMadeAndStaysListed() {
        val d = dir()
        val s = store(d)
        repeat(3) { s.fix("zorbelth", "zorbleth") }
        assertTrue(s.switch(s.all().single(), true))
        assertNull(s.offer("zorbelth", "en"))
        assertTrue(s.offersNow().isEmpty())
        assertTrue(s.all().single().off)
        // and held against HeliBoard's own hand while it is off
        assertEquals(mapOf("en|zorbelth" to setOf("zorbleth")), s.refusedNow())
        // still counted while off, and still off
        s.fix("zorbelth", "zorbleth")
        assertEquals(4, s.all().single().times)
        assertNull(s.offer("zorbelth", "en"))
        // read again from the files: off
        assertNull(store(d).offer("zorbelth", "en"))
        // on again: made at once, it had its count
        assertTrue(s.switch(s.all().single(), false))
        assertEquals(MistakeStore.Offer("zorbleth", true), s.offer("zorbelth", "en"))
        assertTrue(s.refusedNow().isEmpty())
        // a pair that is not there cannot be switched
        assertFalse(s.switch(Mistake("quimbel", "quimble", "en", How.COUNTED, 1, false, 0, "", "", 1, "phone"), true))
    }

    @Test fun theSwitchStandsOverACountByADeviceThatHadNotReadIt() {
        // the phone switched the pair off at 2000; the tablet, which had not read that, counted on at 3000
        val phone = line("phone", 1000, "zorbelth", "zorbleth", "en", How.COUNTED, 3) + "\n" +
            CarryJournal.line(MistakeStore.uid("en", "zorbelth", "zorbleth"), 2000, "phone",
                MistakeStore.data(Mistake("zorbelth", "zorbleth", "en", How.COUNTED, 3, false, 0, "2026/12/01", "2026/12/21", 2000, "phone", off = true, sw = 2000))) + "\n"
        val tablet = line("tablet", 3000, "zorbelth", "zorbleth", "en", How.COUNTED, 7) + "\n"
        val m = fold("phone.jsonl" to phone, "tablet.jsonl" to tablet).stands.values.single()
        assertEquals(7, m.times)
        assertTrue(m.off)
        // switched on again later by the tablet: on
        val on = CarryJournal.line(MistakeStore.uid("en", "zorbelth", "zorbleth"), 4000, "tablet",
            MistakeStore.data(Mistake("zorbelth", "zorbleth", "en", How.COUNTED, 7, false, 0, "2026/12/01", "2026/12/21", 4000, "tablet", off = false, sw = 4000))) + "\n"
        assertFalse(fold("phone.jsonl" to phone, "tablet.jsonl" to tablet + on).stands.values.single().off)
        // a switch dated after its own line is not believed past the line's time; one without a time is no switch
        val odd = CarryJournal.line(MistakeStore.uid("en", "quimbel", "quimble"), 500, "tablet",
            org.json.JSONObject().put("typed", "quimbel").put("meant", "quimble").put("lang", "en").put("how", "counted").put("times", 3).put("off", true)) + "\n"
        assertFalse(fold("tablet.jsonl" to odd).stands.values.single().off)
    }


    @Test fun aSwitchFromBeforeAForgetDoesNotComeBack() {
        val d = dir()
        val s = store(d)
        repeat(3) { s.fix("zorbelth", "zorbleth") }
        s.switch(s.all().single(), true)
        s.forget(s.all().single())
        s.fix("zorbelth", "zorbleth")
        assertFalse(s.all().single().off)
        assertFalse(store(d).all().single().off)
        assertEquals(MistakeStore.Offer("zorbleth", false), store(d).offer("zorbelth", "en"))
    }

    @Test fun forgetAndStartAgain() {
        val d = dir(); val s = store(d)
        repeat(4) { s.fix("zorbelth", "zorbleth") }
        assertTrue(s.forget(s.all().single()))
        assertTrue(s.all().isEmpty())
        assertNull(s.meant("zorbelth", "en"))
        // and it is still forgotten when the files are read again
        assertTrue(store(d).all().isEmpty())
        // corrected again: it starts again from one
        assertEquals(Counted.COUNTED, s.fix("zorbelth", "zorbleth"))
        assertEquals(1, s.all().single().times)
        assertEquals(1, store(d).all().single().times)
    }

    @Test fun forgottenWinsWhenTwoJournalsMerge() {
        val t = clock - 10_000
        val phone = line("phone", t, "zorbelth", "zorbleth", "en", How.COUNTED, 5)
        val forgot = line("tablet", t + 100, "zorbelth", "zorbleth", "en", How.FORGOTTEN, 0)
        val uid = MistakeStore.uid("en", "zorbelth", "zorbleth")
        assertEquals(How.FORGOTTEN, fold("phone.jsonl" to phone, "tablet.jsonl" to forgot).stands[uid]!!.how)
        // the phone goes on counting without having read the forget: however new its line, it is not believed
        val later = line("phone", t + 500, "zorbelth", "zorbleth", "en", How.COUNTED, 6)
        assertEquals(How.FORGOTTEN, fold("phone.jsonl" to phone + "\n" + later, "tablet.jsonl" to forgot).stands[uid]!!.how)
        // once it has read it and the person corrects again, it starts from one
        val again = line("phone", t + 900, "zorbelth", "zorbleth", "en", How.COUNTED, 1, after = t + 100)
        val stands = fold("phone.jsonl" to phone + "\n" + later + "\n" + again, "tablet.jsonl" to forgot).stands[uid]!!
        assertEquals(How.COUNTED, stands.how); assertEquals(1, stands.times)
        // and the same whatever the order the files are read in, or read twice
        assertEquals(How.FORGOTTEN, fold("tablet.jsonl" to forgot, "phone.jsonl" to phone + "\n" + later, "phone.conflict-1.jsonl" to phone).stands[uid]!!.how)
    }

    @Test fun twoDevicesThroughTheirStores() {
        val d = dir()
        val phone = store(d, "phone"); val tablet = store(d, "tablet")
        repeat(2) { phone.fix("zorbelth", "zorbleth") }
        day()
        // the tablet reads the phone's file and counts on from it
        assertEquals(Counted.NOW_LEARNT, tablet.fix("zorbelth", "zorbleth"))
        day()
        assertEquals("zorbleth", phone.meant("zorbelth", "en"))
        // forgotten on the phone: forgotten on the tablet
        assertTrue(phone.forget(phone.all().single()))
        day()
        assertNull(tablet.meant("zorbelth", "en"))
        assertTrue(tablet.all().isEmpty())
        // each device wrote only its own file
        assertEquals(setOf("phone.jsonl", "tablet.jsonl"), File(d, "mistakes").list()!!.toSet())
        assertTrue(CarryJournal.parse(File(d, "mistakes/phone.jsonl").readText()).all { it.by == "phone" })
    }
    // two stores on one folder see each other's writes by the folder's stamp (size and time): a day apart, as devices are
    private fun day() { clock += 86_400_000L; Thread.sleep(15) }

    @Test fun whatIsNotAWordPairIsRefused() {
        val s = store(dir())
        for ((a, b) in listOf(
            "zorb3lth" to "zorbleth", "zorbelth" to "zorbl3th",       // digits
            "z" to "zo", "a" to "I",                                   // one letter
            "zorbelth" to "zorbelth",                                  // the same
            "zorbelth" to "Zorbelth", "ZORBELTH" to "zorbelth",        // the same but for capitals
            "zorb" to "zorbleth", "zorblet" to "zorbleth",             // a word finished from the strip
            "zorbelth" to "quimble", "the" to "there", "zxrbxlxh" to "zorbleth",   // too far apart
            "zorb elth" to "zorbleth", "zorbelth" to "zor/bleth", "" to "zorbleth", "zorbelth" to "",
            "z".repeat(33) to "z".repeat(32) + "y", "z".repeat(31) + "yx" to "z".repeat(31) + "xy",   // too long
        )) assertEquals("$a → $b", Counted.NOT_A_PAIR, s.fix(a, b))
        assertEquals(Counted.NOT_A_PAIR, s.count(null, "zorbleth", "en", false, true))
        // what was meant is not a word anyone knows: a slip put right into another slip
        assertEquals(Counted.NOT_A_PAIR, s.fix("zorbelth", "zorbleht", meantIsWord = false))
        // a language that is no language
        for (lang in listOf("", "EN", "e", "en-GB", "../x")) assertEquals(lang, Counted.NOT_A_PAIR, s.fix("zorbelth", "zorbleth", lang))
        assertTrue(s.all().isEmpty())
        // and these are pairs: neighbours swapped, a letter missing, an accent, an apostrophe, the longest allowed
        for ((a, b) in listOf("teh" to "the", "zorbeth" to "zorbleth", "zorbe" to "zorbé", "zorbnt" to "zorbn't", "fo" to "of",
            "z".repeat(30) + "yx" to "z".repeat(30) + "xy"))
            assertEquals("$a → $b", Counted.COUNTED, s.fix(a, b))
    }

    @Test fun slipsAreCounted() {
        assertEquals(0, MistakeStore.slips("zorbleth", "zorbleth"))
        assertEquals(1, MistakeStore.slips("zorbelth", "zorbleth"))     // two neighbours swapped
        assertEquals(1, MistakeStore.slips("zorbeth", "zorbleth"))
        assertEquals(1, MistakeStore.slips("zorblleth", "zorbleth"))
        assertEquals(2, MistakeStore.slips("zorbelt", "zorbleth"))
        assertEquals(3, MistakeStore.slips("quimble", "zorbleth"))
        assertEquals(1, MistakeStore.slips("zor\uD83D\uDE00", "zor\uD83D\uDE01"))   // one sign outside the plain range is one letter
    }

    @Test fun capitals() {
        val s = store(dir())
        // typed at the start of a sentence: the capital says nothing, the pair is kept small
        assertEquals(Counted.COUNTED, s.fix("Zorbelth", "Zorbleth"))
        assertEquals(Counted.COUNTED, s.count("zorbelth", "Zorbleth", "en", false, true, autoCapitalized = true))
        assertEquals(Counted.NOW_LEARNT, s.fix("ZORBELTH", "ZORBLETH"))
        val one = s.all().single()
        assertEquals("zorbelth", one.typed); assertEquals("zorbleth", one.meant); assertEquals(3, one.times)
        // offered with the capitals of what was typed
        assertEquals("zorbleth", s.meant("zorbelth", "en"))
        assertEquals("Zorbleth", s.meant("Zorbelth", "en"))
        assertEquals("ZORBLETH", s.meant("ZORBELTH", "en"))
        // a name the person gave its capital, typed small: the capital is kept
        repeat(3) { s.fix("quimbel", "Quimble") }
        assertEquals("Quimble", s.meant("quimbel", "en"))
        assertEquals("QUIMBLE", s.meant("QUIMBEL", "en"))
    }

    @Test fun anotherLanguageIsNotOffered() {
        val s = store(dir())
        repeat(3) { s.fix("zorbelth", "zorbleth", "en") }
        assertEquals("zorbleth", s.meant("zorbelth", "en"))
        assertNull(s.meant("zorbelth", "fr"))
        // nor counted together: two in French are two
        repeat(2) { s.fix("zorbelth", "zorbleth", "fr") }
        assertNull(s.meant("zorbelth", "fr"))
        assertEquals(2, s.all().size)
    }

    @Test fun aRealWordIsOfferedAndNeverMade() {
        val s = store(dir())
        repeat(40) { s.fix("brolm", "broml", typedIsWord = true) }
        assertNull(s.meant("brolm", "en"))
        assertEquals(MistakeStore.Offer("broml", false), s.offer("brolm", "en"))
        // once said to be a real word it stays one, whoever counts next
        s.fix("brolm", "broml", typedIsWord = false)
        assertTrue(s.all().single().real)
        assertNull(s.meant("brolm", "en"))
    }

    @Test fun twoMeaningsForOneSlip() {
        val s = store(dir())
        repeat(3) { s.fix("zorbelth", "zorbleth") }
        repeat(2) { s.fix("zorbelth", "zorbelta") }
        // the one corrected more often is the one made
        assertEquals("zorbleth", s.meant("zorbelth", "en"))
        // the list has both, the most corrected first
        assertEquals(listOf("zorbleth", "zorbelta"), s.all().map { it.meant })
    }

    @Test fun whatIsOnDiskIsWhatStandsAndIsPlainText() {
        val d = dir(); val s = store(d)
        repeat(3) { s.fix("zorbelth", "zorbleth") }; s.fix("quimbel", "quimble"); s.fix("teh", "the", "fr")
        val again = store(d)
        assertEquals(s.all().map { it.uid to it.times }, again.all().map { it.uid to it.times })
        assertEquals("zorbleth", again.meant("zorbelth", "en"))
        val text = File(d, "mistakes/phone.jsonl").readText()
        assertTrue(text, text.contains("\"typed\":\"zorbelth\"") && text.contains("\"meant\":\"zorbleth\"") && text.contains("\"how\":\"counted\""))
        // ordered by times, most first
        assertEquals("zorbelth", again.all().first().typed)
    }

    @Test fun aDamagedOrForeignLineIsSkipped() {
        val d = dir()
        File(d, "mistakes").mkdirs()
        val t = clock - 5_000
        val good = line("tablet", t, "zorbelth", "zorbleth", "en", How.COUNTED, 4)
        File(d, "mistakes/tablet.jsonl").writeText(listOf(
            "{\"uid\":\"en|quimbel|quim",                                          // torn
            "not json at all",
            good,
            line("phone", t, "quimbel", "quimble", "en", How.COUNTED, 9),           // speaks as another device than its file
            line("tablet", clock + 3 * 86_400_000L, "teh", "the", "en", How.COUNTED, 9),   // dated days ahead
            line("tablet", -5, "teh", "the", "en", How.COUNTED, 9),
            line("tablet", t, "zorb", "zorbleth", "en", How.COUNTED, 9),            // a pair the rules refuse
            line("tablet", t, "zorbelth", "quimble", "en", How.COUNTED, 9),
            line("tablet", t, "Zorbelth", "zorbleth", "en", How.COUNTED, 9),        // typed is kept small, or not at all
            line("tablet", t, "frindel", "frindle", "EN", How.COUNTED, 9),
            CarryJournal.line("en|frindel|frindle", t, "tablet", MistakeStore.data(Mistake("zorbelth", "zorbleth", "en", How.COUNTED, 9, false, 0, "", "", t, "tablet"))),   // a uid that names another pair
            "{\"uid\":\"en|frindel|frindle\",\"at\":$t,\"by\":\"tablet\",\"data\":{\"typed\":\"frindel\",\"meant\":\"frindle\",\"lang\":\"en\",\"how\":\"shouted\",\"times\":9}}",
        ).joinToString("\n") + "\n")
        File(d, "mistakes/notes.txt").writeText(good)                              // not a journal
        val s = store(d)
        assertEquals(listOf("zorbelth"), s.all().map { it.typed })
        assertEquals("zorbleth", s.meant("zorbelth", "en"))
        // and the store still writes
        assertEquals(Counted.COUNTED, s.fix("quimbel", "quimble"))
    }

    @Test fun thousandsOfPairsStayUnderTheCap() {
        val d = dir(); val s = store(d)
        fun letters(i: Int) = buildString { var n = i; repeat(4) { append('a' + n % 26); n /= 26 } }
        // one pair corrected often, then thousands corrected once
        repeat(3) { s.fix("zorbelth", "zorbleth") }
        for (i in 0 until 2_300) {
            val w = "zq" + letters(i)
            assertEquals(Counted.COUNTED, s.fix(w + "elth", w + "leth"))
            if (i % 500 == 0) assertTrue(File(d, "mistakes/phone.jsonl").length() <= MistakeStore.MAX_FILE_BYTES)
        }
        assertEquals(MistakeStore.MAX_PAIRS, s.all().size)
        assertTrue(File(d, "mistakes/phone.jsonl").length() <= MistakeStore.MAX_FILE_BYTES)
        // the one that mattered was not pushed out, and the newest is there
        assertEquals("zorbleth", s.meant("zorbelth", "en"))
        assertNotNull(s.all().firstOrNull { it.typed == "zq" + letters(2_299) + "elth" })
        // read again from disk: the same, and no more
        val again = store(d)
        assertEquals(MistakeStore.MAX_PAIRS, again.all().size)
        assertEquals("zorbleth", again.meant("zorbelth", "en"))
    }

    @Test fun aFoldNeverHoldsMoreThanTheCap() {
        val t = clock - 5_000
        val text = (0 until MistakeStore.MAX_PAIRS + 300).joinToString("\n") { i ->
            val w = "zq" + i.toString().map { 'a' + (it - '0') }.joinToString("")
            line("tablet", t + i, w + "elth", w + "leth", "en", How.COUNTED, 3)
        }
        assertEquals(MistakeStore.MAX_PAIRS, fold("tablet.jsonl" to text).stands.size)
    }

    @Test fun writingDownKeepsWhatMatters() {
        val old = clock - 200L * 86_400_000L
        val text = listOf(
            line("phone", old, "quimbel", "quimble", "en", How.COUNTED, 1),            // once, long ago: let go
            line("phone", old, "zorbelth", "zorbleth", "en", How.COUNTED, 4),          // often, long ago: kept
            line("phone", old, "frindel", "frindle", "en", How.FORGOTTEN, 0),          // a forget is never let go
            CarryJournal.line("en|teh|the", old, "phone", null),                       // only "gone", long ago: let go
            line("phone", clock - 1000, "brolm", "broml", "en", How.COUNTED, 1),       // once, lately: kept
            line("phone", clock - 900, "brolm", "broml", "en", How.COUNTED, 2),
        ).joinToString("\n")
        val kept = CarryJournal.parse(MistakeStore.tidy(text, clock))
        assertEquals(setOf("en|zorbelth|zorbleth", "en|frindel|frindle", "en|brolm|broml"), kept.map { it.uid }.toSet())
        assertEquals(3, kept.size)
        assertEquals(2, kept.first { it.uid == "en|brolm|broml" }.data!!.getInt("times"))
    }

    @Test fun aForgetUndoneLeavesThePairAsItWas() {
        val d = dir(); val s = store(d); val tablet = store(d, "tablet")
        repeat(3) { s.count("zorbelth", "zorbleth", "en", typedIsWord = false, meantIsWord = true) }
        s.switch(s.all().single(), true)
        val was = s.all().single()
        s.forget(was)
        assertTrue(tablet.all().isEmpty())                 // carried before it was taken back
        s.back(was)
        for (r in listOf(s, store(d), tablet)) r.all().single().let {
            assertEquals(was.times, it.times); assertTrue(it.off)
            assertEquals(was.first, it.first); assertEquals(was.last, it.last)
        }
        // only a forget is taken back: a pair counted on since is left alone
        s.count("zorbelth", "zorbleth", "en", typedIsWord = false, meantIsWord = true)
        s.back(was); assertEquals(was.times + 1, s.all().single().times)
    }
}
