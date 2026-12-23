// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.words

import com.eumeter.eukeyboard.words.GboardImport.Failure
import com.eumeter.eukeyboard.words.WordStore.How
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Gboard's exported personal dictionary, brought in: every word here is made up. */
class GboardImportTest {
    private var clock = 1_800_000_000_000L
    private fun dir(): File = Files.createTempDirectory("eugboard").toFile().also { it.deleteOnExit() }
    private fun store(d: File, device: String = "phone") = WordStore(d, device) { clock++ }

    private val head2 = "# Gboard Dictionary version:2\n# Gboard Dictionary format:shortcut\tword\tlanguage_tag\tpos_tag\n"
    private val head1 = "# Gboard Dictionary version:1\n# Gboard Dictionary format:shortcut\tword\tlanguage_tag\n"
    private fun txt(vararg lines: String, head: String = head2) = (head + lines.joinToString("") { it + "\n" }).toByteArray()
    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z -> for ((name, bytes) in entries) { z.putNextEntry(ZipEntry(name)); z.write(bytes); z.closeEntry() } }
        return out.toByteArray()
    }
    private fun fixture(): ByteArray =
        (javaClass.getResourceAsStream("/com/eumeter/eukeyboard/words/gboard-PersonalDictionary.zip")
            ?: error("the fixture gboard-PersonalDictionary.zip is not on the test classpath (src/test/resources)")).use { it.readBytes() }
    /** The state of every word, as the page would list it. */
    private fun state(s: WordStore) = s.all().map { Triple(it.uid, it.how, it.uses) }.toSet()
    /** A made-up word of letters only, different for every [i]. */
    private fun made(i: Int): String {
        val sb = StringBuilder("Zq"); var n = i
        do { sb.append('a' + n % 26); n /= 26 } while (n > 0)
        return sb.toString()
    }

    // ── reading the file ──

    @Test fun theZipGboardReallyMade() {
        val r = GboardImport.parse(fixture())
        assertNull(r.failure)
        assertEquals(2, r.version)
        assertEquals(listOf(GboardImport.Entry("Quimbasse", "", ""), GboardImport.Entry("Zorbleth", "", "zb")), r.words)
        assertEquals(1, r.shortcuts); assertEquals(0, r.readings); assertEquals(0, r.skipped.total)
    }

    @Test fun thePlainTextInside() {
        val r = GboardImport.parse(txt("\tQuimbasse\t\t", "zb\tZorbleth\t\t"))
        assertNull(r.failure)
        assertEquals(listOf("Quimbasse", "Zorbleth"), r.words.map { it.word })
        assertEquals("zb", r.words[1].shortcut)
    }

    @Test fun versionOneHasThreeColumns() {
        val r = GboardImport.parse(txt("\tQuimbasse\ten-US", "zb\tZorbleth\t", "\tMarloweby", head = head1))
        assertNull(r.failure)
        assertEquals(1, r.version)
        assertEquals(listOf("Quimbasse" to "en", "Zorbleth" to "", "Marloweby" to ""), r.words.map { it.word to it.lang })
    }

    @Test fun windowsLineEndsAndAByteOrderMark() {
        val body = (head2 + "\tQuimbasse\t\t\nzb\tZorbleth\tfr-FR\t\n").replace("\n", "\r\n").toByteArray()
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        for (bytes in listOf(body, bom + body, zip("dictionary.txt" to bom + body))) {
            val r = GboardImport.parse(bytes)
            assertNull(r.failure)
            assertEquals(2, r.version)
            assertEquals(listOf("Quimbasse" to "", "Zorbleth" to "fr"), r.words.map { it.word to it.lang })
        }
    }

    @Test fun aFileWithNoHeaderButGboardsLinesIsRead() {
        val r = GboardImport.parse("\tQuimbasse\t\t\n".toByteArray())
        assertNull(r.failure); assertEquals(0, r.version); assertEquals(1, r.words.size)
    }

    @Test fun dictionaryTxtInAFolderOfTheZipAndOtherEntriesIgnored() {
        val r = GboardImport.parse(zip("notes/readme.txt" to "x\ty\n".toByteArray(), "export/dictionary.txt" to txt("\tQuimbasse\t\t")))
        assertNull(r.failure)
        assertEquals(listOf("Quimbasse"), r.words.map { it.word })
    }

    @Test fun whatIsNotAGboardDictionaryIsRefused() {
        val random = ByteArray(2048).also { java.util.Random(7).nextBytes(it); it[0] = 0xFF.toByte() }
        assertEquals(Failure.NOT_A_DICTIONARY, GboardImport.parse(random).failure)
        assertEquals(Failure.NOT_A_DICTIONARY, GboardImport.parse("one\ttwo\u0000\n".toByteArray()).failure)
        assertEquals(Failure.NOT_A_DICTIONARY, GboardImport.parse("Quimbasse\nZorbleth\n".toByteArray()).failure)
        assertEquals(Failure.NOT_A_DICTIONARY, GboardImport.parse(ByteArray(0)).failure)
        assertEquals(Failure.NO_DICTIONARY_IN_ZIP, GboardImport.parse(zip("other.txt" to txt("\tQuimbasse\t\t"))).failure)
        // a zip cut short
        val cut = zip("dictionary.txt" to txt("\tQuimbasse\t\t")).copyOf(20)
        assertNotNull(GboardImport.parse(cut).failure)
        // none of them brings a word
        assertTrue(GboardImport.parse(random).words.isEmpty())
    }

    @Test fun aHeaderAndNoWordsIsAnEmptyDictionaryNotAFailure() {
        val r = GboardImport.parse(txt())
        assertNull(r.failure); assertTrue(r.words.isEmpty())
    }

    @Test fun thirtyThousandLinesAreCappedCountedAndQuick() {
        val sb = StringBuilder(head2)
        for (i in 0 until 30_000) sb.append('\t').append(made(i)).append("\t\t\n")
        val bytes = sb.toString().toByteArray()
        GboardImport.parse(txt("\tQuimbasse\t\t"))          // the classes are loaded before the clock is read
        val t = System.nanoTime()
        val r = GboardImport.parse(bytes)
        val ms = (System.nanoTime() - t) / 1_000_000
        assertNull(r.failure)
        assertEquals(GboardImport.MAX_WORDS, r.words.size)
        assertEquals(20_000, r.words.size)
        assertEquals(10_000, r.skipped.overCap)
        assertEquals(10_000, r.skipped.total)
        assertEquals(made(0), r.words.first().word)
        assertTrue("took $ms ms", ms < 1000)
    }

    @Test fun duplicatesAreCountedOnce() {
        val r = GboardImport.parse(txt("\tQuimbasse\t\t", "qb\tQuimbasse\ten-US\t", "\tQuimbasse\tfr-FR\t", "\tquimbasse\t\t"))
        assertEquals(listOf("Quimbasse", "quimbasse"), r.words.map { it.word })   // another spelling is another word
        assertEquals(2, r.skipped.duplicate)
        assertEquals(1, r.shortcuts)                                              // the repeated line's shortcut is still one left behind
    }

    @Test fun whatIsNotAWordIsCountedByReason() {
        val long = "Q" + "u".repeat(199)
        val r = GboardImport.parse(txt(
            "\tZorb7\t\t",              // a digit inside: a word by the store's rule for a word the person adds
            "\ttwo words\t\t",          // a space
            "\tname@place.example\t\t", // a sign
            "\t$long\t\t",              // 200 characters
            "zz\t\t\t",                 // no word
            "\t   \t\t",                // no word
            "no tab here",              // not Gboard's form
            "\tL'Aubépine-Zorb\t\t",
        ))
        assertNull(r.failure)
        assertEquals(listOf("Zorb7", "L'Aubépine-Zorb"), r.words.map { it.word })
        assertEquals(GboardImport.Skipped(empty = 2, notAWord = 2, duplicate = 0, tooLong = 1, unreadable = 1, overCap = 0), r.skipped)
        assertEquals(6, r.skipped.total)
        // every word read is one the store itself takes
        for (e in r.words) assertEquals(e.word, WordStore.clean(e.word))
    }

    @Test fun languageTags() {
        val r = GboardImport.parse(txt("\tAlphaquo\ten-US\t", "\tBetaquo\tfr-FR\t", "\tGammaquo\tfr_CA\t", "よみ\t架空語\tja-JP\t",
            "\tDeltaquo\t\t", "\tEpsiquo\ten\t", "\tZetaquo\tEN_us\t", "\tEtaquo\t12\t"))
        assertEquals(listOf("en", "fr", "fr", "ja", "", "en", "en", ""), r.words.map { it.lang })
        assertEquals("", GboardImport.lang(null)); assertEquals("ja", GboardImport.lang("ja-JP")); assertEquals("fr", GboardImport.lang(" fr_CA "))
        // a Japanese entry: the word comes, its reading is counted apart from shortcuts
        assertEquals("架空語", r.words[3].word)
        assertEquals(1, r.readings); assertEquals(0, r.shortcuts)
    }

    @Test fun aJapaneseEntryThatIsNotAWordByTheStoresRuleIsSkipped() {
        val r = GboardImport.parse(txt("かくう\t架空 の 語\tja-JP\t", "よみ\t架空語\tja-JP\t"))
        assertEquals(listOf("架空語"), r.words.map { it.word })
        assertEquals(1, r.skipped.notAWord)
    }

    @Test fun aZipThatUnpacksToFarMoreThanADictionaryIsRefused() {
        // 6 MB of lines pack down to a few kilobytes: what counts is what comes out, never the size the zip states
        val line = "\tQuimbasse\t\t\n".toByteArray()
        val big = ByteArray(6 * 1024 * 1024) { line[it % line.size] }
        val bomb = zip("dictionary.txt" to big)
        assertTrue(bomb.size < 200 * 1024)
        val r = GboardImport.parse(bomb)
        assertEquals(Failure.TOO_BIG, r.failure); assertTrue(r.words.isEmpty())
        // the same hidden in another entry, before the real one
        val other = zip("padding.bin" to ByteArray(20 * 1024 * 1024), "dictionary.txt" to txt("\tQuimbasse\t\t"))
        assertEquals(Failure.TOO_BIG, GboardImport.parse(other).failure)
        // and a plain file that is simply too large
        assertEquals(Failure.TOO_BIG, GboardImport.parse(big).failure)
        assertEquals(Failure.TOO_BIG, GboardImport.parse(ByteArray(GboardImport.MAX_FILE_BYTES + 1)).failure)
    }

    // ── against the person's words ──

    @Test fun thePlanSaysWhatWouldHappenAndWritesNothing() {
        val d = dir(); val s = store(d)
        s.keep("Marloweby")                                   // already kept
        s.used("Zorbleth", "en", false)                       // seen
        repeat(3) { s.used("Quillfeather", "fr", false) }     // learnt
        s.keep("Brindlewick"); s.forget("Brindlewick")        // forgotten
        val before = state(s); val bytes = File(d, "words/phone.jsonl").length()
        val p = GboardImport.plan(GboardImport.parse(txt("\tQuimbasse\t\t", "zb\tZorbleth\t\t", "\tQuillfeather\tfr-FR\t", "\tMarloweby\t\t", "\tBrindlewick\t\t")), s)
        assertEquals(listOf("Quimbasse", "Zorbleth", "Quillfeather"), p.toKeep.map { it.word })
        assertEquals(1, p.fresh); assertEquals(2, p.known); assertEquals(1, p.alreadyKept)
        assertEquals(listOf("Brindlewick"), p.forgotten); assertEquals(0, p.noRoom)
        assertEquals(before, state(s))
        assertEquals(bytes, File(d, "words/phone.jsonl").length())
    }

    @Test fun bringingInKeepsTheWordsForEveryLanguage() {
        val d = dir(); val s = store(d)
        val a = GboardImport.apply(GboardImport.plan(GboardImport.parse(fixture()), s), s)
        assertEquals(2, a.kept)
        assertEquals(setOf("Quimbasse", "Zorbleth"), s.known(listOf("fr")).map { it.first }.toSet())
        for (w in s.all()) { assertEquals(How.KEPT, w.how); assertEquals("", w.lang) }
        // and it is on disk
        assertEquals(state(s), state(store(d)))
    }

    @Test fun bringingTheSameFileInTwiceAddsNothing() {
        val d = dir(); val s = store(d)
        val parsed = GboardImport.parse(fixture())
        GboardImport.apply(GboardImport.plan(parsed, s), s)
        val after = state(s); val bytes = File(d, "words/phone.jsonl").length()
        val again = GboardImport.plan(parsed, s)
        assertTrue(again.toKeep.isEmpty()); assertEquals(2, again.alreadyKept)
        assertEquals(0, GboardImport.apply(again, s).kept)
        assertEquals(after, state(s))
        assertEquals(bytes, File(d, "words/phone.jsonl").length())
        // nor does an old plan, applied late, write a word twice
        val stale = GboardImport.plan(parsed, store(dir()))
        assertEquals(0, GboardImport.apply(stale, s).kept)
        assertEquals(bytes, File(d, "words/phone.jsonl").length())
    }

    @Test fun undoPutsBackExactlyWhatStood() {
        val d = dir(); val s = store(d)
        s.keep("Marloweby")
        s.used("Zorbleth", "en", false); s.used("Zorbleth", "en", false)      // seen twice, in English
        repeat(3) { s.used("Quillfeather", "fr", false) }                     // learnt, in French
        val before = state(s)
        val parsed = GboardImport.parse(txt("\tQuimbasse\t\t", "zb\tZorbleth\t\t", "\tQuillfeather\t\t", "\tMarloweby\t\t"))
        val a = GboardImport.apply(GboardImport.plan(parsed, s), s)
        assertEquals(3, a.kept)
        assertEquals(How.KEPT, s.find("Zorbleth", "en")!!.how)
        val u = GboardImport.undo(a, s)
        assertEquals(GboardImport.Undone(removed = 1, restored = 2, left = 0), u)
        assertEquals(before, state(s))
        assertEquals(How.CANDIDATE, s.find("Zorbleth", "en")!!.how); assertEquals(2, s.find("Zorbleth", "en")!!.uses)
        assertEquals(How.LEARNED, s.find("Quillfeather", "fr")!!.how)
        // the files say the same to a keyboard that starts again, and to a device that carries them
        assertEquals(before, state(store(d)))
        assertEquals(before, state(store(d, "tablet")))
    }

    @Test fun aWordBroughtInAndTakenBackIsGoneNotForgotten() {
        val d = dir(); val s = store(d)
        val a = GboardImport.apply(GboardImport.plan(GboardImport.parse(fixture()), s), s)
        GboardImport.undo(a, s)
        for (reader in listOf(s, store(d), store(d, "tablet"))) {
            assertTrue(reader.all().isEmpty())
            assertFalse(reader.forgotten("Quimbasse")); assertFalse(reader.forgotten("Zorbleth"))
        }
        // typed later, it is learnt as any new word is
        assertEquals(WordStore.Seen.CANDIDATE, s.used("Quimbasse", "en", false))
        // and the file can be brought in again
        assertEquals(1, GboardImport.apply(GboardImport.plan(GboardImport.parse(txt("\tZorbleth\t\t")), s), s).kept)
    }

    @Test fun aWordSeenUnderNoLanguageComesBackAsItWas() {
        val d = dir(); val s = store(d)
        s.used("Quimbasse", "", false)
        val before = state(s)
        val a = GboardImport.apply(GboardImport.plan(GboardImport.parse(fixture()), s), s)
        GboardImport.undo(a, s)
        assertEquals(before, state(s)); assertEquals(before, state(store(d)))
    }

    @Test fun undoLeavesAWordThePersonHasSinceForgotten() {
        val d = dir(); val s = store(d)
        val a = GboardImport.apply(GboardImport.plan(GboardImport.parse(fixture()), s), s)
        s.forget("Zorbleth")
        val u = GboardImport.undo(a, s)
        assertEquals(1, u.removed); assertEquals(1, u.left)
        assertTrue(s.forgotten("Zorbleth")); assertTrue(store(d).forgotten("Zorbleth"))
        assertNull(s.find("Quimbasse", ""))
    }

    @Test fun aForgottenWordStaysForgotten() {
        val d = dir(); val s = store(d)
        s.keep("Zorbleth"); s.forget("Zorbleth")
        val p = GboardImport.plan(GboardImport.parse(fixture()), s)
        assertEquals(listOf("Quimbasse"), p.toKeep.map { it.word }); assertEquals(listOf("Zorbleth"), p.forgotten)
        val a = GboardImport.apply(p, s)
        assertEquals(1, a.kept)
        assertTrue(s.forgotten("Zorbleth")); assertEquals(listOf("Quimbasse"), s.known(listOf("en")).map { it.first })
        // forgotten between the plan and the pressing of the button: still left alone
        val s2 = store(dir())
        val p2 = GboardImport.plan(GboardImport.parse(fixture()), s2)
        s2.keep("Quimbasse"); s2.forget("Quimbasse")
        assertEquals(listOf("Zorbleth"), GboardImport.apply(p2, s2).steps.map { it.kept.word })
        assertTrue(s2.forgotten("Quimbasse"))
    }

    @Test fun anotherDevicesLearntWordIsKeptHereAndStandsAgainAfterUndo() {
        val d = dir()
        val tablet = store(d, "tablet"); repeat(3) { tablet.used("Zorbleth", "en", false) }
        val s = store(d)
        val before = state(s)
        val p = GboardImport.plan(GboardImport.parse(fixture()), s)
        assertEquals(1, p.fresh); assertEquals(1, p.known)
        val a = GboardImport.apply(p, s)
        assertEquals(How.KEPT, store(d).find("Zorbleth", "en")!!.how)
        GboardImport.undo(a, s)
        assertEquals(before, state(store(d)))
        assertEquals(How.LEARNED, store(d).find("Zorbleth", "en")!!.how)
    }

    @Test fun noMoreIsBroughtThanTheFileHasRoomFor() {
        val d = dir(); val s = store(d)
        val parsed = GboardImport.parse(txt("\tQuimbasse\t\t", "\tZorbleth\t\t", "\tÉloïse-Ÿvonnette\t\t"))
        val p = GboardImport.plan(parsed, s, room = GboardImport.cost("Quimbasse") + GboardImport.cost("Zorbleth"))
        assertEquals(listOf("Quimbasse", "Zorbleth"), p.toKeep.map { it.word }); assertEquals(1, p.noRoom)
        assertEquals(0, GboardImport.plan(parsed, s, room = 10).toKeep.size)
        assertTrue(GboardImport.room(0) > 0)
        assertTrue(GboardImport.room(WordStore.MAX_FILE_BYTES) < 0)
        assertEquals(3, GboardImport.plan(parsed, s, room = GboardImport.room(WordStore.MAX_FILE_BYTES)).noRoom)
    }

    @Test fun whatIsWrittenIsNeverMoreThanWasReckoned() {
        // the room a bringing-in takes is reckoned before it is written: the reckoning must never be under
        val d = dir(); val s = store(d)
        s.used("Zorbleth", "en", false); s.used("L’Aubépine", "fr", false)
        val f = File(d, "words/phone.jsonl")
        val start = f.length()
        val parsed = GboardImport.parse(txt("\tQuimbasse\t\t", "\tZorbleth\t\t", "\tÉloïse-Ÿvonnette\t\t", "\tL’Aubépine\t\t", "\t架空語\tja-JP\t"))
        val p = GboardImport.plan(parsed, s)
        assertEquals(5, p.toKeep.size)
        val reckoned = GboardImport.cost("Quimbasse") + GboardImport.cost("Zorbleth", 1) + GboardImport.cost("Éloïse-Ÿvonnette") +
            GboardImport.cost("L’Aubépine", 1) + GboardImport.cost("架空語")
        val a = GboardImport.apply(p, s)
        GboardImport.undo(a, s)
        val grew = f.length() - start
        assertTrue("grew $grew, reckoned $reckoned", grew in 1..reckoned)
    }
}
