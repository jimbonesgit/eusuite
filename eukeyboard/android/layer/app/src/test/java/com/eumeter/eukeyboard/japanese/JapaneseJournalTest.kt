// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.japanese

import com.eumeter.common.CarryJournal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What Japanese learns as lines that travel: what is a line, how devices' files fold, what a device then does. Made-up input only. */
class JapaneseJournalTest {
    private val now = 1_800_000_000_000L
    private fun line(device: String, k: String, v: String, at: Long) = JapaneseJournal.line(device, k, v, at)!! + "\n"
    private fun gone(device: String, k: String, at: Long) = CarryJournal.line(JapaneseJournal.uid(k), at, device, null) + "\n"
    private fun fold(vararg files: Pair<String, String>) = JapaneseJournal.fold(files.asSequence(), now)

    @Test fun `a choice is a line only when it is a reading in kana and a word of some length`() {
        assertNotNull(JapaneseJournal.line("aa", "こか", "コカ", now))
        assertNull(JapaneseJournal.line("aa", "", "コカ", now))
        assertNull(JapaneseJournal.line("aa", "koka", "コカ", now))                 // not typed in kana
        assertNull(JapaneseJournal.line("aa", "だい2かい", "第2回", now))             // a digit inside
        assertNull(JapaneseJournal.line("aa", "こか", "", now))
        assertNull(JapaneseJournal.line("aa", "こか", "コ\nカ", now))
        assertNull(JapaneseJournal.line("aa", "あ".repeat(JapaneseJournal.MAX_READING + 1), "x", now))
        assertNull(JapaneseJournal.line("aa", "こか", "漢".repeat(JapaneseJournal.MAX_VALUE + 1), now))
        // the line says the reading, the word, the device and the time, and nothing else
        val l = CarryJournal.parse(line("aa", "こか", "コカ", 5)).single()
        assertEquals("aa", l.by); assertEquals(5L, l.at); assertEquals(JapaneseJournal.uid("こか"), l.uid)
        assertEquals(setOf("k", "v"), l.data!!.keys().asSequence().toSet())
    }

    @Test fun `for one reading the newest choice stands, whichever device made it`() {
        val f = fold(
            "aa.jsonl" to line("aa", "こか", "コカ", 100) + line("aa", "さくら", "桜", 100),
            "bb.jsonl" to line("bb", "こか", "固化", 200))
        assertEquals("固化", f.live[JapaneseJournal.uid("こか")]!!.value)
        assertEquals("桜", f.live[JapaneseJournal.uid("さくら")]!!.value)
        // the order the files are read in changes nothing, and a tie goes one way on every device
        val g = fold("bb.jsonl" to line("bb", "こか", "固化", 100), "aa.jsonl" to line("aa", "こか", "コカ", 100))
        val h = fold("aa.jsonl" to line("aa", "こか", "コカ", 100), "bb.jsonl" to line("bb", "こか", "固化", 100))
        assertEquals("固化", g.live.values.single().value); assertEquals("固化", h.live.values.single().value)
    }

    @Test fun `a file speaks only for its own device, and a line from the future or about another reading is not believed`() {
        val f = fold(
            "aa.jsonl" to line("bb", "こか", "コカ", 100),                                   // another device's name inside
            "cc.jsonl" to line("cc", "さくら", "桜", now + JapaneseJournal.AHEAD_MS + 1),      // dated ahead
            "dd.jsonl" to CarryJournal.line(JapaneseJournal.uid("ねこ"), 100, "dd",          // filed under one reading, about another
                org.json.JSONObject().put("k", "いぬ").put("v", "犬")) + "\n" +
                "{not a line\n" + line("dd", "ねこ", "猫", 100))
        assertEquals(listOf("猫"), f.live.values.map { it.value })
    }

    @Test fun `a device is given what stands and it has not been given, oldest first, once`() {
        val f = fold("aa.jsonl" to line("aa", "こか", "コカ", 300) + line("aa", "さくら", "桜", 100), "bb.jsonl" to line("bb", "ねこ", "猫", 200))
        val first = JapaneseJournal.plan(f, emptyMap())
        assertFalse(first.forget)
        assertEquals(listOf("桜", "猫", "コカ"), first.give.map { it.value })
        val given = first.give.associate { it.uid to it.at }
        val again = JapaneseJournal.plan(f, given)
        assertFalse(again.forget); assertTrue(again.give.isEmpty())
        // a newer choice for a reading already given is given
        val f2 = fold("aa.jsonl" to line("aa", "こか", "コカ", 300), "bb.jsonl" to line("bb", "こか", "固化", 400))
        assertEquals(listOf("固化"), JapaneseJournal.plan(f2, given).give.map { it.value })
    }

    @Test fun `forgetting on one device is forgetting on all, and what was chosen after it stands`() {
        val before = fold("aa.jsonl" to line("aa", "こか", "コカ", 100) + line("aa", "さくら", "桜", 100), "bb.jsonl" to line("bb", "ねこ", "猫", 150))
        val given = JapaneseJournal.plan(before, emptyMap()).give.associate { it.uid to it.at }
        // device bb forgets everything at 200, then chooses 桜 again at 300
        val forgetting = JapaneseJournal.forgetLines(before, "bb", 200)
        assertEquals(3, forgetting.size)
        val after = fold(
            "aa.jsonl" to line("aa", "こか", "コカ", 100) + line("aa", "さくら", "桜", 100),
            "bb.jsonl" to line("bb", "ねこ", "猫", 150) + forgetting.joinToString("") { it + "\n" } + line("bb", "さくら", "桜", 300))
        assertEquals(listOf("桜"), after.live.values.map { it.value })
        val plan = JapaneseJournal.plan(after, given)
        assertTrue(plan.forget)                                   // Mozc here forgets all it learnt
        assertEquals(listOf("桜"), plan.give.map { it.value })    // and is given again what stands
        // once done, nothing more
        val done = JapaneseJournal.plan(after, plan.give.associate { it.uid to it.at })
        assertFalse(done.forget); assertTrue(done.give.isEmpty())
        // a device that had been given nothing has nothing to forget
        assertFalse(JapaneseJournal.plan(after, emptyMap()).forget)
    }

    @Test fun `a forgetting older than a choice does not forget it`() {
        val f = fold("aa.jsonl" to gone("aa", "こか", 100), "bb.jsonl" to line("bb", "こか", "コカ", 200))
        assertEquals("コカ", f.live.values.single().value)
        assertFalse(JapaneseJournal.plan(f, mapOf(JapaneseJournal.uid("こか") to 200L)).forget)
    }

    @Test fun `a device's own file is written down to its last line a reading, and stays under its size`() {
        val text = line("aa", "こか", "固化", 1) + line("aa", "こか", "コカ", 2) + gone("aa", "ねこ", 3)
        val tidy = JapaneseJournal.tidy(text)
        assertEquals(2, tidy.lines().count { it.isNotBlank() })
        assertEquals("コカ", fold("aa.jsonl" to tidy).live.values.single().value)
        val kana = KanaLetters.ALL.filter { it != 'ー' }
        val many = buildString { for (i in 0 until 6000) append(line("aa", "" + kana[i % 70] + kana[(i / 70) % 70] + kana[(i / 4900) % 70], "漢字漢字漢字漢字", i + 1L)) }
        val small = JapaneseJournal.tidy(many)
        assertTrue(small.toByteArray().size <= JapaneseJournal.MAX_OWN_BYTES)
        // what is kept is the newer part
        assertEquals(6000L, CarryJournal.parse(small).maxOf { it.at })
    }

    @Test fun `no more than so many choices are held, the newest`() {
        val kana = KanaLetters.ALL.filter { it != 'ー' }
        val n = JapaneseJournal.MAX_CHOICES + 50
        val text = buildString { for (i in 0 until n) append(line("aa", "" + kana[i % 70] + kana[(i / 70) % 70] + "ー", "漢", i + 1L)) }
        val f = fold("aa.jsonl" to text)
        assertEquals(JapaneseJournal.MAX_CHOICES, f.live.size)
        assertEquals(51L, f.live.values.minOf { it.at })
    }
}
