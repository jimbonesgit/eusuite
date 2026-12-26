package com.eumeter.eubooks.core

import com.eumeter.common.SafeFile
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import kotlin.random.Random

/** What the third hostile walk found, without a screen (docs/EUBOOKS.md, "Nothing written, marked or placed is lost"). Made-up books only. */
class WalkThreeCoreTest {
    @get:Rule val tmp = TemporaryFolder()
    @After fun noFaults() { SafeFile.faults = null }

    // ── writing ─────────────────────────────────────────────────────────────

    /** A disk with no room while [full]. */
    private class Disk(var full: Boolean = false) : SafeFile.Faults { override fun before(step: String, file: File) { if (full && step == "write") throw IOException("No space left on device") } }

    @Test fun whatADiskRefusesIsHeldAndWrittenInItsOrder() {
        val disk = Disk(); SafeFile.faults = disk
        val told = ArrayList<String?>(); val k = Keeper { told += it }
        val f = File(tmp.root, "notes/a.jsonl"); val p = File(tmp.root, "settings.properties")
        assertTrue(k.append(f, listOf("1")))
        disk.full = true
        assertFalse(k.append(f, listOf("2"))); assertFalse(k.append(f, listOf("3")))
        var size = 1; k.text(p) { "size=$size" }; size = 2; k.text(p) { "size=$size" }
        assertEquals("told once, and why", listOf<String?>(Keeper.FULL), told)
        assertEquals("nothing is out of sight meanwhile", listOf("1", "2", "3"), k.lines(f)); assertEquals(listOf("1"), f.readLines())
        disk.full = false
        assertTrue(k.append(f, listOf("4")))
        assertEquals("in the order they were said", listOf("1", "2", "3", "4"), f.readLines()); assertEquals("size=2", p.readText())
        assertEquals("and once that it is over", listOf(Keeper.FULL, null), told); assertEquals(0, k.waiting)
    }

    @Test fun halfALineIsTakenOffAgain() {
        val f = File(tmp.root, "a.jsonl"); val k = Keeper(); k.append(f, listOf("""{"uid":"1"}"""))
        // the disk takes some of the bytes and then no more
        SafeFile.faults = object : SafeFile.Faults { override fun before(step: String, file: File) { if (step == "sync") throw IOException("No space left on device") } }
        repeat(3) { k.append(f, listOf("""{"uid":"2"}""")) }
        assertEquals(listOf("""{"uid":"1"}"""), f.readLines())
        SafeFile.faults = null; assertTrue(k.retry()); assertEquals(4, f.readLines().size)
    }

    // ── which book ──────────────────────────────────────────────────────────

    private fun text(seed: Int, n: Int = 400): List<String> { val r = Random(seed); val w = listOf("harbour", "lantern", "winter", "ledger", "orchard", "engine", "island", "signal", "meadow", "bridge", "garden", "tide", "letter", "glass", "river", "stone")
        return (0 until 5).map { c -> (0 until n / 5).joinToString("\n") { "Part $c, line $it: " + (0 until 14).joinToString(" ") { w.random(r) } + "." } } }

    @Test fun aBookIsKnownByItsText() {
        val a = text(1); val p = TextPrint.of(a)
        assertEquals(TextPrint.KEEP, p.size); assertEquals(1.0, TextPrint.like(p, TextPrint.of(a)), 0.0)
        assertTrue("other quotes, breaks and spaces are the same text", TextPrint.like(p, TextPrint.of(a.map { it.replace(" ", "  ").replace("\n", "\n\n").uppercase() })) == 1.0)
        val edition = listOf("A foreword to the second edition. " + text(9, 30).joinToString(" ")) + a.map { it.replace("line 3:", "line three:") }
        assertTrue("a newer edition is the same book: ${TextPrint.like(p, TextPrint.of(edition))}", TextPrint.like(p, TextPrint.of(edition)) >= TextPrint.SAME)
        assertTrue("another book is not", TextPrint.like(p, TextPrint.of(text(2))) < TextPrint.ASK)
        assertEquals(p.toList(), TextPrint.read(TextPrint.write(p)).toList()); assertEquals(0.0, TextPrint.like(p, LongArray(0)), 0.0)
        assertEquals("日本語 has no spaces between words: known all the same", 1.0, TextPrint.of(listOf("吾輩は猫である。名前はまだ無い。どこで生れたかとんと見当がつかぬ。何でも薄暗いじめじめした所で泣いていた事だけは記憶している。")).let { TextPrint.like(it, it) }, 0.0)
    }

    @Test fun aHighlightIsFoundInAnotherFileOrSaidNotToBe() {
        fun ch(vararg t: String) = t.map { Chapter("c", listOf(Para(it)), emptyMap()) }
        val was = "The harbour was quiet. “Nobody lights the lantern now,” she said, and the tide went out."
        val a = Anchor.of(0, was, was.indexOf("“Nobody"), was.indexOf(" and the tide"))
        val now = ch("A new foreword, of no matter to anyone.", "The harbour was quiet. \"Nobody lights the lanterns now,\" she said, and the tide went out.")
        val got = Refind.inOther(a, now) { BookText(now.map { it.text }) }
        assertNotNull(got); assertEquals(1, got!!.anchor.chapter); assertTrue(got.anchor.exact, got.anchor.exact.contains("Nobody lights the lanterns now"))
        assertNull("words that stand nowhere are never shown in a place that is not theirs", Refind.inOther(a, ch("Something else altogether, from the first line to the last of it.")) { BookText(listOf("Something else altogether, from the first line to the last of it.")) })
    }

    // ── what Kindle brings, and the person ──────────────────────────────────

    private val chapters = listOf("Chapter 1\nThe harbour was quiet that winter, and nobody lit the lantern after four. She kept the ledger in a drawer that had not been locked since her father's time.",
        "Chapter 2\nA garden is an argument with the weather that the gardener agrees to lose slowly. The letter said less than its envelope, which had been opened and closed again with care.")
    private val h = listOf("The harbour was quiet that winter, and nobody lit the lantern after four.", "A garden is an argument with the weather that the gardener agrees to lose slowly.", "which had been opened and closed again")
    private fun clippings(vararg e: Triple<String, String, String>) = e.joinToString("") { (loc, text, note) -> "Harbour Notes (Mara Venn)\n- Your Highlight on Location $loc | Added on Monday, 3 March 2025 21:0${loc.length}:11\n\n$text\n==========\n" +
        if (note.isEmpty()) "" else "Harbour Notes (Mara Venn)\n- Your Note on Location ${loc.substringAfter('-')} | Added on Monday, 3 March 2025 21:09:11\n\n$note\n==========\n" }

    /** The rows of every book, as Store keeps them: each said after all that was said. */
    private class Rows { val m = Marks(); var t = 0L
        fun write(a: Annotation) { t++; m.add(a.copy(updatedAt = t, writer = "d")) }
        fun say(a: Annotation, vararg f: Fact) = write(a.copy(says = f.toSet(), by = "", over = a.heads))
        fun of(b: String) = m.ofBook(b).associateBy { it.uid }
        fun alive(b: String) = m.ofBook(b).filter { !it.deleted } }
    private fun lib(id: String) = BookMatch.LibraryBook(id, "Harbour Notes", listOf("Mara Venn"))
    private fun KindleTransfer.go(rows: Rows, vararg l: BookMatch.LibraryBook) = settle(status(l.toList()), { BookText(chapters) }, rows::of, rows::write, now = 1)

    @Test fun aLaterImportLeavesThePersonsWordsAlone() {
        val t = KindleTransfer(tmp.newFolder("k"), "d"); val rows = Rows()
        t.receive("My Clippings.txt", clippings(Triple("10-12", h[0], "a note from Kindle"), Triple("90-92", "words that stand nowhere in this copy of it at all", "")).toByteArray(), 1); t.go(rows, lib("a"))
        val noted = rows.alive("a").first { it.note.isNotEmpty() }; val lost = rows.alive("a").first { it.placement == Placement.UNPLACED }
        rows.say(noted.copy(note = ""), Fact.NOTE)
        rows.say(lost.copy(anchor = Anchor.of(1, chapters[1], 12, 40), placement = Placement.PLACED), Fact.PLACE)
        // the same highlights again in a later file, with one more; the note is in it as ever
        t.receive("My Clippings 2.txt", clippings(Triple("10-12", h[0], "a note from Kindle"), Triple("90-92", "words that stand nowhere in this copy of it at all, and some more", ""), Triple("40-42", h[1], "")).toByteArray(), 2); t.go(rows, lib("a"))
        assertEquals("the note they emptied stays empty", "", rows.of("a").getValue(noted.uid).note)
        assertEquals("the place they gave by hand stays", 12, rows.of("a").getValue(lost.uid).anchor!!.start); assertEquals(Placement.PLACED, rows.of("a").getValue(lost.uid).placement)
        assertEquals("and the new one came", 3, rows.alive("a").size)
    }

    @Test fun thePersonsWordsGoAlongIntoAnotherCopyAndBack() {
        val t = KindleTransfer(tmp.newFolder("k"), "d"); val rows = Rows()
        t.receive("My Clippings.txt", clippings(Triple("10-12", h[0], ""), Triple("40-42", h[1], ""), Triple("50-51", h[2], "")).toByteArray(), 1); t.go(rows, lib("a"))
        fun of(b: String, q: String) = rows.of(b).values.first { it.quote == q }
        rows.say(of("a", h[0]).copy(note = "my own words"), Fact.NOTE); rows.say(of("a", h[1]).copy(colour = "pink"), Fact.COLOUR); rows.say(of("a", h[2]).copy(deleted = true), Fact.GONE)
        // the old copy is gone, a new one is there
        t.go(rows, lib("b"))
        assertEquals("my own words", of("b", h[0]).note); assertEquals("pink", of("b", h[1]).colour); assertTrue("what they removed is not brought back", of("b", h[2]).deleted)
        assertEquals(0, rows.alive("a").size)
        // "Not my copy", then the first one after all: with every word
        val s = t.status(listOf(lib("b"))).single(); t.decide(s.incoming, null, 5); t.go(rows, lib("b")); assertEquals(0, rows.alive("b").size)
        assertEquals("kept with their words while they are in no copy", listOf("my own words"), t.own(s.incoming, rows::of).values.map { it.note })
        t.putBack(s.incoming, "", 1); t.go(rows, lib("b"))
        assertEquals("my own words", of("b", h[0]).note); assertEquals("pink", of("b", h[1]).colour); assertFalse(of("b", h[0]).deleted); assertTrue(of("b", h[2]).deleted)
        assertTrue("nothing changed, nothing placed again", t.go(rows, lib("b")).isEmpty())
    }

    @Test fun theSameBookInAChangedFileKeepsItsRows() {
        val rows = Rows(); val dir = tmp.newFolder("k")
        KindleTransfer(dir, "d").let { t -> t.receive("My Clippings.txt", clippings(Triple("10-12", h[0], "")).toByteArray(), 1); t.go(rows, lib("a")) }
        val t = KindleTransfer(dir, "d", now0 = { if (it == "a") "b" else it })
        assertTrue("nothing is taken out or put in anew", t.go(rows, lib("b")).isEmpty()); assertEquals(1, rows.alive("a").size); assertEquals(0, rows.alive("b").size)
        t.receive("My Clippings 2.txt", clippings(Triple("10-12", h[0], ""), Triple("40-42", h[1], "")).toByteArray(), 2); t.go(rows, lib("b"))
        assertEquals("a later file goes in beside them", 2, rows.alive("a").size)
        assertEquals("placed in the file there is now", "b", rows.alive("a").first { it.quote == h[1] }.file)
    }

    @Test fun aClockPutBackDoesNotUndoAPairing() {
        val t = KindleTransfer(tmp.newFolder("k"), "d"); t.receive("My Clippings.txt", clippings(Triple("10-12", h[0], "")).toByteArray(), 1)
        val inc = t.status(emptyList()).single().incoming
        t.decide(inc, "a", now = 9_000); t.decide(inc, "b", now = 1_000); assertEquals("b", t.decided(inc))
    }

    // ── find ────────────────────────────────────────────────────────────────

    @Test fun wordsNotSideBySideAreFoundWhereTheyStandTogether() {
        val t = listOf("The river ran on past the stone, and the letter was read aloud in the garden.\nThe garden had no water.", "A river, a river and a river.")
        val f = BookFind(t.map { s -> { s } })
        val got = f.find("river garden").single()
        assertTrue(got.apart); assertEquals(0, got.chapter); assertEquals("river ran on past the stone, and the letter was read aloud in the garden", t[0].substring(got.start, got.end))
        assertFalse("side by side comes first", f.find("the garden")[0].apart); assertEquals(emptyList<BookFind.Hit>(), f.find("river lantern")); assertEquals(emptyList<BookFind.Hit>(), f.find("whale"))
    }
}
