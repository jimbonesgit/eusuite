package com.eumeter.eubooks.core

import com.eumeter.common.CarryLent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest
import kotlin.random.Random

/** What the fourth hostile walk found, without a screen (docs/EUBOOKS.md, "The fourth walk"). The numbers are the walk's. Made-up books only. */
class WalkFourCoreTest {
    @get:Rule val tmp = TemporaryFolder()

    // ── 4, 5, 6: a book taken off, put back, replaced ───────────────────────

    private fun hash(f: File) = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).take(16).joinToString("") { "%02x".format(it) }

    /** A device with its own clock. A file's first line names the book, so "the same book in another file" is known as Store knows it. */
    private inner class Dev(val name: String, val ahead: Long = 0) {
        val home = File(tmp.root, "$name-${System.nanoTime()}").apply { mkdirs() }; val library = File(home, "books").apply { mkdirs() }; val carry = File(home, "carry")
        private val lends = CarryLent.From.Folder(library); private val once = HashMap<String, String>()
        val bin = ArrayList<String>(); var last: BookCarry.Standing? = null
        val it = BookCarry(carry, home, name, library, ::hash, { f -> bin += f.name; f.delete() },
            sameAs = { id, among -> once[id]?.let { b -> among.firstOrNull { x -> once[x] == b } } })
        fun files() = library.listFiles { f -> !f.name.startsWith(".") }.orEmpty().sortedBy { it.name }
        fun settle(now: Long): BookCarry.Standing { files().forEach { once[hash(it)] = it.readText().substringBefore(' ') }; return it.settle(files(), now + ahead).also { last = it; files().forEach { once[hash(it)] = it.readText().substringBefore(' ') } } }
        /** What the shelf shows: a file replaced by another that is here is not a second book. */
        fun shelf() = files().map { it.readText() }.toSet() - files().filter { f -> last?.replaced?.containsKey(hash(f)) == true && files().any { g -> hash(g) == last!!.replaced[hash(f)] } }.map { it.readText() }.toSet()
        fun put(name: String, text: String) = File(library, name).apply { writeText(text) }
        fun remove(text: String, now: Long) { val f = files().first { it.readText() == text }; val id = hash(f); f.delete(); val ids = it.gone(id, now + ahead); files().filter { hash(it) in ids }.forEach { it.delete() } }
        fun give(to: Dev) { for ((p, _) in CarryLent.list(carry, lends)) { val b = CarryLent.bytes(carry, p, lends) ?: continue; val t = File(to.carry, p); if (!t.exists() || t.length() != b.size.toLong()) { t.parentFile.mkdirs(); t.writeBytes(b) } }
            File(carry, "books/$name.jsonl").takeIf { it.isFile }?.let { f -> File(to.carry, "books/$name.jsonl").apply { parentFile.mkdirs() }.writeBytes(f.readBytes()) } }
    }
    private var t = 1_000_000L
    private fun sync(vararg d: Dev, n: Int = 3) { repeat(n) { d.forEach { it.settle(t++) }; for (a in d) for (b in d) if (a !== b) a.give(b); d.forEach { it.settle(t++) } } }

    @Test fun aNewerEditionReachesTheOtherDeviceAndARemovedBookIsGone() {
        for (who in 0..1) {
            val a = Dev("a"); val b = Dev("b"); a.put("whale.epub", "whale one"); sync(a, b); assertEquals(setOf("whale one"), b.shelf())
            // A puts a newer edition in the place of the old while B is off
            File(a.library, "whale.epub").delete(); a.put("whale 2nd.epub", "whale two"); sync(a, b)
            for (d in listOf(a, b)) assertEquals("${d.name}: one book, the newer", setOf("whale two"), d.shelf())
            assertTrue("B's own old file was not thrown away behind their back", b.files().any { it.readText() == "whale one" } && b.bin.isEmpty())
            val (x, y) = if (who == 0) a to b else b to a
            x.remove("whale two", t++); sync(a, b)
            assertEquals("removed is removed, on ${y.name} too, and no older edition comes instead", listOf(emptySet<String>(), emptySet()), listOf(a.shelf(), b.shelf())); assertTrue(a.files().isEmpty() && b.files().isEmpty())
        }
    }

    @Test fun anOlderFilePutBackIsABookAgain() {
        val a = Dev("a"); val b = Dev("b"); a.put("whale.epub", "whale one"); sync(a, b)
        File(a.library, "whale.epub").delete(); a.put("w2.epub", "whale two"); sync(a, b)
        a.put("the old one.epub", "whale one"); sync(a, b)
        assertEquals("both, where the person put both", setOf("whale one", "whale two"), a.shelf()); assertEquals(setOf("whale one", "whale two"), b.shelf())
        // renamed, and the same bytes twice: still that one book
        File(a.library, "w2.epub").renameTo(File(a.library, "renamed.epub")); a.put("a copy.epub", "whale two"); sync(a, b)
        assertEquals(setOf("whale one", "whale two"), b.shelf()); assertEquals("nothing went to the wastebasket", 0, a.bin.size + b.bin.size)
    }

    @Test fun noClockBringsARemovedBookBack() {
        for (ahead in listOf(-86_400_000L, 0L, 600_000L, 86_400_000L)) {
            val a = Dev("a"); val b = Dev("b", ahead); a.put("whale.epub", "whale one"); sync(a, b)
            b.files().forEach { it.setLastModified(System.currentTimeMillis() + ahead + 3_600_000) }; b.settle(t++)
            a.remove("whale one", t++); sync(a, b)
            assertEquals("the other's clock $ahead", listOf(0, 0), listOf(a.files().size, b.files().size)); assertEquals(listOf("whale"), b.last!!.let { b.bin.map { n -> n.removeSuffix(".epub") } })
            // and put back on either, it is back on both
            b.put("again.epub", "whale one"); sync(a, b); assertEquals(setOf("whale one"), a.shelf())
        }
    }

    @Test fun aLibraryThatIsAwayRemovesAndAsksNothing() {
        val a = Dev("a"); val b = Dev("b"); a.put("whale.epub", "whale one"); a.put("lamp.epub", "lamp one"); sync(a, b)
        val away = File(b.home, "away"); assertTrue(b.library.renameTo(away))
        repeat(2) { assertTrue("said to be away", b.settle(t++).away) }; assertEquals("nothing is asked for", 0, b.last!!.coming.size); assertFalse("no folder is made in its place", b.library.exists())
        b.library.mkdirs(); assertTrue(b.settle(t++).away)
        a.remove("whale one", t++); sync(a, b); assertEquals("nothing is taken for removed on the other", setOf("lamp one"), a.shelf())
        b.library.deleteRecursively(); assertTrue(away.renameTo(b.library)); sync(a, b)
        assertEquals("it is back, without the book removed meanwhile", setOf("lamp one"), b.shelf()); assertEquals(setOf("lamp one"), a.shelf())
        // emptied on purpose, and said so: everything comes again
        b.files().forEach { it.delete() }; assertTrue(b.settle(t++).away)
        b.it.settle(emptyList(), t++, anyway = true); a.settle(t++); a.give(b); b.it.settle(b.files(), t++, anyway = true); assertEquals(listOf("lamp one"), b.files().map { it.readText() })
    }

    /** Taken off here, and put back here a moment later, before anything was settled: it is there, whatever its date (37869a54 threw it away again). */
    @Test fun takenOffAndPutBackAtOnce() {
        val a = Dev("a"); val b = Dev("b"); a.put("whale.epub", "whale one"); sync(a, b); b.remove("whale one", t++); b.put("whale.epub", "whale one").setLastModified(1_000); b.settle(t++)
        assertEquals(1, b.files().size); sync(a, b); assertEquals(setOf("whale one"), a.shelf()); assertEquals(setOf("whale one"), b.shelf()); assertEquals(0, a.bin.size + b.bin.size)
    }

    @Test fun carryingStoppedAndBegunAgainForgetsNothing() {
        val a = Dev("a"); val b = Dev("b"); val c = Dev("c"); a.put("whale.epub", "whale one"); a.put("lamp.epub", "lamp one"); sync(a, b, c)
        a.remove("whale one", t++); a.settle(t++); a.carry.deleteRecursively(); a.settle(t++); sync(a, b); sync(a, b, c)
        assertEquals(listOf(setOf("lamp one"), setOf("lamp one"), setOf("lamp one")), listOf(a, b, c).map { it.shelf() })
    }

    /** A part of the library is away (one file, a folder synced late) while its book is taken off elsewhere: when it returns it goes too, and does not come back to all. */
    @Test fun oneFileThatWasAwayDoesNotBringItsBookBack() {
        val a = Dev("a"); val b = Dev("b"); a.put("whale.epub", "whale one"); a.put("lamp.epub", "lamp one"); sync(a, b)
        val f = b.files().first { it.readText() == "whale one" }; val away = File(b.home, "away.epub"); assertTrue(f.renameTo(away)); b.settle(t++); b.settle(t++)
        a.remove("whale one", t++); sync(a, b); assertTrue(away.renameTo(f)); sync(a, b); assertEquals(setOf("lamp one"), a.shelf()); assertEquals(setOf("lamp one"), b.shelf())
    }

    @Test fun aRemovalThatNeverKnewOfABookLeavesIt() {
        // B had the same file itself and never told: it stays, and is A's again
        val a = Dev("a"); val b = Dev("b"); a.put("whale.epub", "whale one"); a.settle(t++); b.put("mine.epub", "whale one"); b.settle(t++)
        a.remove("whale one", t++); sync(a, b); assertEquals(setOf("whale one"), b.shelf()); assertEquals(setOf("whale one"), a.shelf())
        b.remove("whale one", t++); sync(a, b); assertTrue(a.files().isEmpty() && b.files().isEmpty())
    }

    /** Rows of the eubooks before (no "over", newest time wins) are read as they were meant; what today's writes, that one reads the same. */
    @Test fun rowsOfTheEubooksBefore() {
        val a = Dev("a"); a.put("whale.epub", "whale one"); a.settle(5); val id = hash(a.files()[0])
        fun old(at: Long, gone: Boolean) = File(a.carry, "books/old.jsonl").appendText(org.json.JSONObject().put("id", id).put("name", "whale.epub").put("size", 9).put("title", "whale").put("at", at).put("gone", gone).toString() + "\n")
        old(100, true); a.settle(200); assertEquals("taken off on an older one", 0, a.files().size)
        old(300, false); assertTrue(a.it.all().getValue(id).stands)
        // of one moment: gone, as it was read before
        old(300, true); assertFalse(a.it.all().getValue(id).stands)
        a.put("back.epub", "whale one"); a.settle(150); assertTrue(a.it.all().getValue(id).stands); assertFalse("and the newest row says so, for the one before", a.it.rows().getValue(id).gone)
    }

    /** What an older eubooks does not say is not concluded: its removal takes what it must have meant, and nothing it may never have seen. */
    @Test fun theSilenceOfAnOlderEubooksTakesNothingAway() {
        fun old(d: Dev, id: String, at: Long, gone: Boolean) = File(d.carry, "books/old.jsonl").apply { parentFile.mkdirs() }.appendText(org.json.JSONObject().put("id", id).put("name", "whale.epub").put("size", 9).put("title", "whale").put("at", at).put("gone", gone).toString() + "\n")
        // it knew the one adding there was: gone
        val a = Dev("a"); a.put("whale.epub", "whale one"); a.settle(10); val id = hash(a.files()[0]); old(a, id, 1_000_000, true); a.settle(20); assertTrue(a.files().isEmpty())
        // put back here since; a removal from an hour ahead that may never have seen that: it stays
        a.put("whale.epub", "whale one"); a.settle(30); old(a, id, 9_000_000, true); repeat(3) { a.settle(40) }; assertEquals(1, a.files().size); assertFalse("and the older one is told", a.it.rows().getValue(id).gone)
        // it had the book itself and removes that; this device's own copy, of which it may not have known, stays
        val b = Dev("b"); b.put("whale.epub", "whale one"); b.settle(10); old(b, id, 5, false); old(b, id, 7_000_000, true); repeat(3) { b.settle(20) }; assertEquals(1, b.files().size)
        // it says nothing of a newer edition, and nothing follows from that
        val c = Dev("c"); c.put("whale.epub", "whale one"); c.settle(10); c.put("w2.epub", "whale two"); File(c.library, "whale.epub").delete(); c.settle(20); assertEquals(setOf("whale two"), c.shelf())
        old(c, id, 8_000_000, false); c.settle(30); assertEquals("an older one that has the old file still: replaced here, and not taken off", setOf("whale two"), c.files().map { it.readText() }.toSet()); assertFalse(c.it.all().getValue(id).gone)
    }

    /** Any days on three devices with clocks a day apart: in the end all have the same books; one removed by someone who knew of it, and put back by nobody since, is nowhere; one that nobody removed is everywhere. */
    @Test fun anyDaysOnThreeDevices() {
        for (seed in 0 until 60) { val r = Random(seed); val d = listOf(Dev("a"), Dev("b", r.nextLong(-86_400_000, 86_400_000)), Dev("c", r.nextLong(-3_600_000, 3_600_000)))
            val gone = HashSet<String>(); var away: Pair<Dev, File>? = null
            val names = listOf("whale one", "whale two", "lamp one", "tide one")
            for (n in names.take(3)) d[r.nextInt(3)].let { it.put(n.replace(' ', '-') + ".epub", n) }; sync(*d.toTypedArray())
            for (step in 0 until 14) { val x = d[r.nextInt(3)]; if (away?.first === x) { if (r.nextInt(3) == 0) { x.library.deleteRecursively(); away!!.second.renameTo(x.library); away = null }; continue }
                when (r.nextInt(6)) {
                    0 -> x.shelf().randomOrNull(r)?.let { n -> val all = x.files().map { it.readText() }.toSet(); x.remove(n, t++); (all - x.files().map { it.readText() }.toSet()).forEach { gone += it } }
                    1 -> names[r.nextInt(4)].let { n -> if (x.files().none { it.readText() == n }) { x.settle(t++); x.put("p$step.epub", n); x.settle(t++); gone -= n } }
                    2 -> x.settle(t++)
                    3 -> { val y = d[r.nextInt(3)]; if (y !== x) { x.settle(t++); x.give(y); if (away?.first !== y) y.settle(t++) } }
                    4 -> x.files().forEach { it.setLastModified(1 + r.nextLong(4_000_000_000_000)) }
                    5 -> if (away == null && x.files().isNotEmpty()) { val to = File(x.home, "away$step"); x.library.renameTo(to); away = x to to; x.settle(t++) }
                } }
            away?.let { (x, to) -> x.library.deleteRecursively(); to.renameTo(x.library) }
            sync(*d.toTypedArray(), n = 5)
            assertEquals("seed $seed: a and b agree", d[0].shelf(), d[1].shelf()); assertEquals("seed $seed: b and c agree", d[1].shelf(), d[2].shelf())
            // (whale one may be behind whale two on a shelf; what stands at all is what is asked)
            val stands = d[0].it.all().filter { it.value.stands }.size; for (x in d) assertTrue("seed $seed: ${x.name} has every book that stands", x.files().size >= stands)
        }
    }

    // ── 10, 11, 12, 16: notes ───────────────────────────────────────────────

    /** One highlight on several devices, each with what it has been given. */
    private class Two { val all = ArrayList<Annotation>(); var t = 100L
        inner class On(val name: String) { val m = Marks()
            fun put(a: Annotation) { val r = a.copy(updatedAt = maxOf(++t, m.lastAt(a.uid) + 1), writer = name); m.add(r); all += r }
            fun say(vararg f: Fact, change: (Annotation) -> Annotation) { val now = m.state("h")!!; put(change(now).copy(says = f.toSet(), by = "", over = now.heads)) }
            fun has() = m.state("h")!! }
        fun sync(vararg d: On) = d.forEach { x -> all.forEach { x.m.add(it) } } }
    private fun first() = Annotation("h", "b", Kind.HIGHLIGHT, Anchor("words", chapter = 0, start = 3, end = 8), Placement.PLACED, quote = "words", colour = "yellow", says = setOf(Fact.PLACE, Fact.COLOUR))

    @Test fun removedOnBothStaysRemoved() {
        val w = Two(); val a = w.On("a"); val b = w.On("b"); a.put(first()); w.sync(a, b)
        a.say(Fact.NOTE) { it.copy(note = "a thought") }; a.say(Fact.GONE) { it.copy(deleted = true) }
        b.say(Fact.GONE) { it.copy(deleted = true) }; w.sync(a, b)
        assertTrue("whoever wrote the note removed it", a.has().deleted && b.has().deleted)
        // but a note NO removal had seen still keeps it, also after both removed it
        val c = Two(); val d = c.On("a"); val e = c.On("b"); val f = c.On("c"); d.put(first()); c.sync(d, e, f)
        d.say(Fact.GONE) { it.copy(deleted = true) }; e.say(Fact.GONE) { it.copy(deleted = true) }; f.say(Fact.NOTE) { it.copy(note = "nobody has seen this") }; c.sync(d, e, f)
        assertTrue(d.has().rescued && !d.has().deleted); assertEquals("nobody has seen this", d.has().note)
        // put back by the person who removed it: what that removal had seen counts no more
        val g = Two(); val h = g.On("a"); val i = g.On("b"); h.put(first()); g.sync(h, i)
        h.say(Fact.NOTE) { it.copy(note = "kept after all") }; h.say(Fact.GONE) { it.copy(deleted = true) }; h.say(Fact.GONE) { it.copy(deleted = false) }; i.say(Fact.GONE) { it.copy(deleted = true) }; g.sync(h, i)
        assertFalse(h.has().deleted); assertEquals("kept after all", i.has().note)
    }

    @Test fun aNoteIsNeverSwallowedByItsLetters() {
        for ((x, y) in listOf("true" to "I doubt this is untrue", "no" to "nothing here", "see p. 4" to "see p. 41", "a" to "banana")) for (swap in listOf(false, true)) {
            val w = Two(); val a = w.On("a"); val b = w.On("b"); a.put(first()); w.sync(a, b)
            a.say(Fact.NOTE) { it.copy(note = if (swap) y else x) }; b.say(Fact.NOTE) { it.copy(note = if (swap) x else y) }; w.sync(a, b)
            assertEquals(setOf(x, y), a.has().note.lines().toSet()); assertTrue("and it is said that two were written", a.has().apart); assertEquals(a.has(), b.has().copy(writer = a.has().writer))
            // a removal that saw the long one only leaves the short one standing
            val c = w.On("c"); w.all.filter { it.note != x }.forEach { c.m.add(it) }; c.say(Fact.GONE) { it.copy(deleted = true) }; w.sync(a, c)
            assertEquals("“$x” was not shown when it was removed", x, a.has().note); assertTrue(a.has().rescued)
        }
        // the very same words on both are one note
        val w = Two(); val a = w.On("a"); val b = w.On("b"); a.put(first()); w.sync(a, b); a.say(Fact.NOTE) { it.copy(note = "same") }; b.say(Fact.NOTE) { it.copy(note = "same") }; w.sync(a, b); assertEquals("same", a.has().note); assertFalse(a.has().apart)
    }

    @Test fun whatWasWrittenOnAJoinedNoteGoesBackToItsOwn() {
        val parts = listOf("first note", "", "second note\nin two lines"); val whole = "first note\nsecond note\nin two lines"
        assertEquals("nothing written", parts, Merge3.share(parts, whole, whole))
        assertEquals(listOf("first note", "", "second note\nin two lines\nfrom the phone"), Merge3.share(parts, whole, "$whole\nfrom the phone"))
        assertEquals("a line changed is its own part's", listOf("first note, changed", "", "second note\nin two lines"), Merge3.share(parts, whole, "first note, changed\nsecond note\nin two lines"))
        assertEquals("a part taken out is as it was", parts, Merge3.share(parts, whole, "first note"))
        val r = Random(4); repeat(400) { val p = List(1 + r.nextInt(4)) { i -> List(r.nextInt(3)) { "l$i.$it" }.joinToString("\n") }; val w = p.filter { it.isNotBlank() }.joinToString("\n")
            val now = (w.lines() + "new").shuffled(r).joinToString("\n"); val got = Merge3.share(p, w, now); assertEquals(p.size, got.size)
            for (l in now.lines().filter { it.isNotBlank() }) assertTrue("$l of $now in $got", got.any { l in it.lines() } || p.none { it.isNotBlank() }) }
    }

    // ── 1, 2, 7, 8, 9: Kindle, and another edition ──────────────────────────

    private class Rows { val m = Marks(); var t = 0L
        fun write(a: Annotation) { t++; m.add(a.copy(updatedAt = t, writer = "d")) }
        fun say(a: Annotation, vararg f: Fact) = write(a.copy(says = f.toSet(), by = "", over = a.heads))
        fun of(b: String) = m.ofBook(b).associateBy { it.uid }
        fun alive(b: String) = m.ofBook(b).filter { !it.deleted }.sortedBy { it.anchor?.start ?: Int.MAX_VALUE } }
    private fun fill(n: Int, tag: String) = (0 until n).joinToString("") { "The $tag lamp number $it stood on the quay and nobody lit it that evening. " }
    private val lamps = fill(40, "red") + "So it goes. " + fill(40, "blue") + "So it goes. " + fill(40, "green") + "So it goes. " + fill(20, "grey")
    private fun lib(id: String, title: String = "The Lamps") = BookMatch.LibraryBook(id, title, listOf("Ann Author"))
    private inner class Kin(vararg val books: BookMatch.LibraryBook) { val t = KindleTransfer(File(tmp.root, "k${System.nanoTime()}"), "d"); val rows = Rows(); var n = 0L
        fun give(name: String, s: String) { t.receive(name, s.toByteArray(), ++n); go() }
        fun go() = t.settle(t.status(books.toList()), { BookText(listOf(lamps)) }, rows::of, rows::write, now = ++n)
        fun said() = rows.alive("B").map { listOf(it.colour, it.note, it.placement.name, it.anchor?.start?.let { s -> lamps.take(s).split("So it goes.").size - 1 }) } }
    private fun export(vararg e: Pair<String, String>) = "<html><body><div class=\"bookTitle\">The Lamps</div><div class=\"authors\">Ann Author</div>" + e.joinToString("") { (h, x) -> "<div class=\"noteHeading\">$h</div><div class=\"noteText\">$x</div>" } + "</body></html>"
    private fun hi(c: String, loc: Int) = "Highlight (<span class=\"highlight_$c\">$c</span>) - Page 3 · Location $loc"
    private fun clips(vararg e: Pair<String, String>) = e.joinToString("") { (h, x) -> "The Lamps (Ann Author)\r\n- $h\r\n\r\n$x\r\n==========\r\n" }
    private fun at(what: String, loc: String) = "Your $what on page 3 | Location $loc | Added on Monday, 4 March 2024 22:21:12"

    @Test fun theSameWordsInThreePlacesAreThreeHighlights() {
        val a = Kin(lib("B")); a.give("My Clippings.txt", clips(at("Highlight", "22-22") to "So it goes.", at("Highlight", "44-44") to "So it goes.", at("Highlight", "66-66") to "So it goes.", at("Note", "44") to "the second time"))
        assertEquals("each in its place, the note on the second, and short words in several places to check", listOf(listOf("", "", "CHECK", 0), listOf("", "the second time", "CHECK", 1), listOf("", "", "CHECK", 2)), a.said())
        val b = Kin(lib("B")); b.give("n.html", export(hi("yellow", 22) to "So it goes.", hi("blue", 44) to "So it goes.", hi("pink", 66) to "So it goes."))
        assertEquals(listOf("yellow", "blue", "pink"), b.said().map { it[0] })
        b.give("My Clippings.txt", clips(at("Highlight", "22-22") to "So it goes.", at("Highlight", "44-44") to "So it goes.", at("Highlight", "66-66") to "So it goes."))
        assertEquals("the e-reader's file beside it makes them no more", 3, b.said().size)
        // twice in one location of an export: two, each with its own note
        val c = Kin(lib("B")); c.give("n.html", export(hi("yellow", 22) to "So it goes.", "Note - Page 3 · Location 22" to "one", hi("blue", 22) to "So it goes.", "Note - Page 3 · Location 22" to "two"))
        assertEquals(listOf("yellow" to "one", "blue" to "two"), c.said().map { it[0] to it[1] })
    }

    /** What an import wrote before this rule stands, and its place is taken by the right rows: one highlight for three, a note left loose. */
    @Test fun whatAnEarlierImportJoinedComesApart() {
        val k = Kin(lib("B")); val file = clips(at("Highlight", "22-22") to "So it goes.", at("Highlight", "44-44") to "So it goes.", at("Note", "44") to "the second time")
        fun row(kind: Kind, loc: String, words: String, note: String) = Annotation(Annotation.importUid("B", kind, loc.toInt(), words), "B", kind, null, Placement.UNPLACED, quote = words, note = note, source = "kindle-clippings", kindleLocation = loc, says = setOf(Fact.PLACE), by = "kindle")
        k.rows.write(row(Kind.HIGHLIGHT, "44", "So it goes.", "")); k.rows.write(row(Kind.NOTE, "44", "the second time", "the second time"))
        k.give("My Clippings.txt", file); assertEquals(listOf("", "the second time"), k.said().map { it[1] })
        // but one the person wrote on is theirs
        val l = Kin(lib("B")); l.rows.write(row(Kind.NOTE, "44", "the second time", "the second time")); l.rows.say(l.rows.alive("B")[0].copy(note = "the second time, and mine"), Fact.NOTE)
        l.give("My Clippings.txt", file); assertTrue(l.rows.alive("B").any { it.note == "the second time, and mine" })
    }

    @Test fun whatChangedOnTheKindleArrivesWhereThePersonDidNotTouchIt() {
        val q = "The blue lamp number 7 stood on the quay"; val q2 = "The green lamp number 9 stood on the quay"; val q3 = "The red lamp number 11 stood on the quay"
        val one = export(hi("yellow", 30) to q, "Note - Page 5 · Location 30" to "Check this", hi("yellow", 55) to q2, hi("yellow", 12) to q3, "Note - Page 5 · Location 12" to "old")
        val two = export(hi("blue", 30) to q, "Note - Page 5 · Location 30" to "Because of the storm", hi("yellow", 55) to q2, "Note - Page 7 · Location 55" to "a new one", hi("pink", 12) to q3, "Note - Page 5 · Location 12" to "newer")
        val k = Kin(lib("B")); k.give("n1.html", one); fun of(x: String) = k.rows.alive("B").first { it.quote == x }
        k.rows.say(of(q3).copy(note = "mine"), Fact.NOTE); k.rows.say(of(q3).copy(colour = "orange"), Fact.COLOUR)
        k.give("n2.html", two)
        assertEquals("blue" to "Because of the storm", of(q).let { it.colour to it.note }); assertEquals("a new one", of(q2).note); assertEquals("what the person said here stays", "orange" to "mine", of(q3).let { it.colour to it.note })
        assertEquals(3, k.rows.alive("B").size); assertTrue("and is not said again", k.go().isEmpty())
        // the older export given again is nothing new; a device that never saw the newer file leaves what came from it
        val b = Kin(lib("B")); k.rows.alive("B").forEach { b.rows.write(it.copy(says = setOf(Fact.PLACE, Fact.COLOUR, Fact.NOTE), by = "kindle")) }; b.give("n1.html", one)
        assertEquals("blue" to "Because of the storm", b.rows.alive("B").first { it.quote == q }.let { it.colour to it.note })
        // the e-reader's log: the note written again there
        val c = Kin(lib("B")); val log = arrayOf(at("Highlight", "30-30") to q, at("Note", "30") to "Why?"); c.give("a.txt", clips(*log)); c.give("b.txt", clips(*log, at("Note", "30") to "Because of the storm, see chapter 9"))
        assertTrue(c.rows.alive("B").single().note, c.rows.alive("B").single().note.contains("Because of the storm, see chapter 9"))
    }

    @Test fun japaneseClippingsWithPages() {
        val q = "The blue lamp number 7 stood on the quay"; val on = "作成日: 2024年3月4日月曜日 22:21:12"
        for ((h, n, b) in listOf(Triple("12ページ|位置No. 30-30のハイライト |$on", "12ページ|位置No. 30のメモ |$on", "14ページ|位置No. 40のブックマーク |$on"),
            Triple("位置No. 30-30のハイライト |$on", "位置No. 30のメモ |$on", "位置No. 40のブックマーク |$on"), Triple("12ページ|位置No. 30-30の$on", "12ページ|位置No. 30のメモ |$on", "14ページ|位置No. 40のブックマーク |$on"),
            Triple("您在第 12 页（位置 #30-30）的标注 | 添加于 2024年3月4日星期一 下午10:21:12", "您在第 12 页（位置 #30）的笔记 | 添加于 2024年3月4日星期一 下午10:21:12", "您在第 14 页（位置 #40）的书签 | 添加于 2024年3月4日星期一 下午10:21:12"))) {
            val c = MyClippings.parse(clips(h to q, n to "私のメモ", b to "")).single().clips
            assertEquals(h, listOf(Kind.HIGHLIGHT, Kind.NOTE, Kind.BOOKMARK), c.map { it.kind }); assertEquals(h, listOf(30, 30, 40), c.map { it.locStart }); if ("12ページ" in h || "第 12" in h) assertEquals(h, listOf("12", "12", "14"), c.map { it.page })
            assertTrue(KindleDates.parse(c[0].added) > 0); assertEquals("私のメモ", KindleImport.tidy(KindleBook("T", "", c)).clips.first { it.kind == Kind.HIGHLIGHT }.note)
        }
        assertEquals("12", KindleWords.page("ハイライト (黄色) - 12ページ·位置No. 30")); assertEquals("5", KindleWords.page("Page 5 · Location 62")); assertEquals("xii", KindleWords.page("on page xii")); assertNull(KindleWords.page("Location 62"))
    }

    @Test fun takingBackAWrongCopyPutsTheHighlightsBackWhereTheyStood() {
        val k = Kin(lib("B", "The Lamps of the Harbour"), lib("C", "The Lamps of the Hill"))
        k.t.receive("My Clippings.txt", clips(at("Highlight", "22-23") to "words that stand in neither of them at all").replace("The Lamps (", "The Lamps of the Hillside (").toByteArray(), 1); k.go()
        fun s() = k.t.status(k.books.toList()).single()
        assertEquals(KindleTransfer.State.TO_CONFIRM, s().state)
        val was = k.t.decided(s().incoming); k.t.decide(s().incoming, "B", 5); k.go(); assertEquals(1, k.rows.alive("B").size)
        k.rows.say(k.rows.alive("B")[0].copy(note = "written meanwhile"), Fact.NOTE)
        k.t.putBack(s().incoming, was, 5); k.go(); assertEquals("out of the wrong book again", 0, k.rows.alive("B").size); assertEquals(KindleTransfer.State.TO_CONFIRM, s().state)
        assertEquals("what was written on it is not out of sight", listOf("written meanwhile"), k.t.own(s().incoming, k.rows::of).values.map { it.note })
        k.t.decide(s().incoming, "C", 5); k.go(); assertEquals("and goes along", "written meanwhile", k.rows.alive("C").single().note)
        // from one book to another and back
        val w = k.t.decided(s().incoming); k.t.decide(s().incoming, "B", 5); k.go(); k.t.putBack(s().incoming, w, 5); k.go(); assertEquals(0, k.rows.alive("B").size); assertEquals("written meanwhile", k.rows.alive("C").single().note)
        // no book here just now is no word of the person's
        assertEquals(0, k.t.settle(k.t.status(emptyList()), { null }, k.rows::of, k.rows::write, now = 99).size); assertEquals(1, k.rows.alive("C").size)
    }

    @Test fun aFewWordsInANewerEditionAreInTheirPlaceOrToCheck() {
        fun body(c: Int) = "Part $c\n" + (1..25).joinToString("\n") { i -> "In part $c, line $i, the keeper wrote of ${listOf("salt", "rope", "oil", "bread", "fog")[(c + i) % 5]} and of the weather, as he did each night of that long year number ${c * 100 + i}." }
        fun ch(l: List<String>) = l.map { Chapter("", it.lines().map { p -> Para(p) }, emptyMap()) }
        val old = ch((1..5).map(::body)); val now = ch(listOf("A new foreword\nThirty years on, this book is printed again.") + (1..5).map(::body)); val folded = { BookText(now.map { it.text }) }
        val t = old[2].text; val line = t.indexOf("line 12,")
        for (words in listOf("the weather", "salt", "that long year", "the keeper wrote of")) { val s = t.indexOf(words, line).takeIf { it >= 0 } ?: continue; val a = Anchor.of(2, t, s, s + words.length)
            val f = Refind.inOther(a, now, folded)!!; assertTrue("“$words” is in its place or to check", !f.sure || f.anchor.chapter == 3 && f.anchor.start == s) }
        // the numbers of its line are beside it: sure
        val s = t.indexOf("of that long year number 312"); val a = Anchor.of(2, t, s, s + 28); assertTrue(Refind.inOther(a, now, folded)!!.let { it.sure && it.anchor.chapter == 3 && it.anchor.start == s })
        // found once, and nothing round it is as it was: to check
        assertFalse(Refind.inOther(Anchor("Thirty", "nothing like", "it at all"), now, folded)!!.sure); assertNull(Refind.inOther(Anchor("zzzz"), now, folded))
        // whatever is said to be sure is the very place, for every short stretch of a page
        val r = Random(9); repeat(500) { val c = r.nextInt(5); val x = old[c].text; val i = r.nextInt(x.length - 40); val b = Anchor.of(c, x, i, i + 3 + r.nextInt(30)); if (b.exact.isBlank()) return@repeat; val g = Refind.inOther(b, now, folded) ?: return@repeat; if (g.sure) assertEquals("“${b.exact}”", (c + 1) to i, g.anchor.chapter to g.anchor.start) }
    }

    // ── 13, 21 ──────────────────────────────────────────────────────────────

    @Test fun aDiskThatRefusesIsNoFaultOfTheBook() {
        val f = File(tmp.root, "pier.txt").apply { writeText("The pier at night.\n\n" + "The lamps were lit and nobody came. ".repeat(80)) }; val shut = tmp.newFolder("shut").apply { setWritable(false) }
        if (shut.canWrite()) return       // (run by someone who may write anywhere)
        val e = runCatching { BookFiles.convert(f, f.name, File(shut, "out.epub"), null) }.exceptionOrNull(); assertTrue("$e", e is CantWrite); shut.setWritable(true)
        val full = Outward(object : java.io.OutputStream() { override fun write(b: Int) = throw java.io.IOException("No space left on device") })
        assertEquals(Keeper.FULL, Keeper.why(runCatching { full.write(1) }.exceptionOrNull() as CantWrite))
    }

    @Test fun fromWordToWord() {
        val t = "“Oh,” she said, it's late.\n夜は長い。"; val out = ArrayList<String>(); var w = WordSteps.next(t, 0); while (w != null) { out += t.substring(w.first, w.last + 1); w = WordSteps.next(t, w.last + 1) }
        assertEquals(listOf("Oh", "she", "said", "it's", "late"), out.take(5)); assertTrue(out.size > 5)
        val back = ArrayList<String>(); w = WordSteps.previous(t, t.length); while (w != null) { back += t.substring(w.first, w.last + 1); w = WordSteps.previous(t, w.first) }; assertEquals(out, back.reversed())
        val long = "word ".repeat(400) + "x".repeat(900) + " end"; var n = 0; w = WordSteps.next(long, 0); while (w != null) { n++; assertTrue(n < 1000); w = WordSteps.next(long, w.last + 1) }; assertTrue(n in 402..405)
        assertNotNull(WordSteps.next("a b", 1)); assertNull(WordSteps.next("a b", 1, 2))
    }
}
