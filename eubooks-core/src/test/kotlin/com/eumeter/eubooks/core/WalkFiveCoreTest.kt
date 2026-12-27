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

/** What the fifth hostile walk found, without a screen (docs/EUBOOKS.md, "The fifth walk"). The numbers are the lead's order. Made-up books only. */
class WalkFiveCoreTest {
    @get:Rule val tmp = TemporaryFolder()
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


    // 1 ---- a device that got another name
    @Test fun anotherNameBringsNoBookBack() {
        for (spoilt in listOf(false, true)) { val a = Dev("a"); val b = Dev("b"); a.put("whale.epub", "whale one"); a.put("lamp.epub", "lamp one"); a.put("tide.epub", "tide one"); sync(a, b)
            a.remove("whale one", t++); b.remove("tide one", t++); sync(a, b)
            // the same home under another name: its own journals beside the old ones
            val c = Dev("c"); a.home.copyRecursively(c.home, true); if (spoilt) File(c.carry, "books/a.jsonl").copyTo(File(c.carry, "books/c.jsonl"), true).also { it.copyTo(File(c.home, "shelf-c.jsonl"), true) }
            else File(c.home, "shelf-a.jsonl").copyTo(File(c.home, "shelf.jsonl"), true)
            sync(a, b, c); for (d in listOf(a, b, c)) { assertEquals("spoilt before: $spoilt, ${d.name}", setOf("lamp one"), d.shelf()); assertEquals("and nothing is on its way", 0, d.last!!.coming.size) }
            c.put("whale.epub", "whale one"); sync(a, b, c); assertEquals("put back it is there", setOf("lamp one", "whale one"), a.shelf()); c.remove("whale one", t++); sync(a, b, c); assertEquals(setOf("lamp one"), b.shelf()) }
    }

    // 3 ---- a book that comes while the library cannot be written
    @Test fun whatCannotBePutThereIsNotDamaged() {
        val a = Dev("a"); val b = Dev("b"); a.put("whale.epub", "whale one"); a.settle(t++); a.give(b); b.library.setWritable(false); if (b.library.canWrite()) return
        repeat(3) { b.settle(t++) }; val s = b.last!!; assertEquals(0, s.broken); assertNotNull("the disk is named", s.shut); assertEquals("it waits, whole", listOf(100), s.coming.map { it.second })
        b.library.setWritable(true); b.settle(t++); assertEquals(setOf("whale one"), b.shelf()); assertNull(b.last!!.shut)
    }

    // 7 ---- one book in a folder that is away
    @Test fun oneBookInAnAwayFolderFetchesNothing() {
        val a = Dev("a"); val b = Dev("b"); for (n in listOf("whale one", "lamp one", "tide one")) a.put(n.substringBefore(' ') + ".epub", n); sync(a, b); val away = File(b.home, "away"); assertTrue(b.library.renameTo(away)); b.library.mkdirs()
        b.put("new.epub", "rope one"); b.settle(t++); assertTrue(b.last!!.away); assertEquals(0, b.last!!.coming.size); sync(a, b); assertEquals("nothing is fetched into it", listOf("rope one"), b.files().map { it.readText() }); assertEquals(3, a.files().size)
        b.library.deleteRecursively(); away.renameTo(b.library); sync(a, b); assertFalse(b.last!!.away); assertEquals(3, b.files().size)
        // one book of one, replaced by another: that is no folder that is away
        val c = Dev("c"); c.put("whale.epub", "whale one"); c.settle(t++); c.files()[0].delete(); c.put("lamp.epub", "lamp one"); assertFalse(c.settle(t++).away)
    }

    // 5 ---- one highlight, two devices, longer on both
    /** One highlight on several devices, each with what it has been given. */
    private class Two { val all = ArrayList<Annotation>(); var t = 100L
        inner class On(val name: String) { val m = Marks()
            fun put(a: Annotation) { val r = a.copy(updatedAt = maxOf(++t, m.lastAt(a.uid) + 1), writer = name); m.add(r); all += r }
            fun say(vararg f: Fact, change: (Annotation) -> Annotation) { val now = m.state("h")!!; put(change(now).copy(says = f.toSet(), by = "", over = now.heads)) }
            fun has() = m.state("h")!! }
        fun sync(vararg d: On) = d.forEach { x -> all.forEach { x.m.add(it) } } }
    private fun first() = Annotation("h", "b", Kind.HIGHLIGHT, Anchor("words", chapter = 0, start = 3, end = 8), Placement.PLACED, quote = "words", colour = "yellow", says = setOf(Fact.PLACE, Fact.COLOUR))

    private val words = "In the long year the keeper wrote of salt and of the weather, as he did each night of that year, and nobody read it."
    private fun on(uid: String, s: Int, e: Int, note: String = "") = Annotation(uid, "b", Kind.HIGHLIGHT, Anchor.of(0, words, s, e), Placement.PLACED, quote = words.substring(s, e), colour = "yellow", note = note, says = buildSet { add(Fact.PLACE); add(Fact.COLOUR); if (note.isNotEmpty()) add(Fact.NOTE) })
    private fun Two.On.longer(uid: String, s: Int, e: Int, note: String) { val h = m.state("h")!!; put(on(uid, s, e, note).copy(over = h.heads)); put(h.copy(deleted = true, into = uid, says = setOf(Fact.GONE), by = "", over = h.heads)) }
    private fun Two.settle(vararg d: Two.On) = repeat(3) { sync(*d); d.forEach { x -> x.m.toJoin().forEach(x::put) } }.also { sync(*d) }
    @Test fun longerOnBothIsOneHighlight() {
        for ((x, y) in listOf((0 to 30) to (0 to 60), (3 to 40) to (10 to 70), (10 to 70) to (3 to 40), (5 to 30) to (5 to 30))) {
            val w = Two(); val a = w.On("a"); val b = w.On("b"); a.put(on("h", 12, 26, "a thought")); w.sync(a, b); a.longer("a1", x.first, x.second, "a thought"); b.longer("b1", y.first, y.second, "a thought\nand one more"); w.settle(a, b)
            for (d in listOf(a, b)) { val l = d.m.ofBook("b").filter { !it.deleted }; assertEquals("one: ${l.map { it.uid }}", 1, l.size); val n = l[0]; assertEquals("the note once, with what was added", "a thought\nand one more", n.note)
                val s = minOf(x.first, y.first); val e = maxOf(x.second, y.second); assertEquals("over all the words either had", listOf(s, e, words.substring(s, e)), listOf(n.anchor!!.start, n.anchor!!.end, n.anchor!!.exact)); assertEquals(words.drop(e).take(32), n.anchor!!.suffix) }
            // removed, it is removed: the other does not stand up again
            val u = a.m.ofBook("b").single { !it.deleted }.uid; val now = a.m.state(u)!!; a.put(now.copy(deleted = true, says = setOf(Fact.GONE), by = "", over = now.heads)); w.settle(a, b); assertEquals(0, b.m.ofBook("b").count { !it.deleted })
        }
        // put back on one, a part of a longer one on the other: it is that one
        val w = Two(); val a = w.On("a"); val b = w.On("b"); a.put(on("h", 12, 26, "a thought")); w.sync(a, b); a.say(Fact.GONE) { it.copy(deleted = true) }; b.longer("b1", 5, 60, "a thought"); a.say(Fact.GONE) { it.copy(deleted = false, into = "") }; a.say(Fact.GONE) { it.copy(deleted = false, into = "") }; w.settle(a, b)
        assertEquals(listOf("b1" to "a thought"), a.m.ofBook("b").filter { !it.deleted }.map { it.uid to it.note })
        // a joining taken back leaves the first as it was, and nothing joins it again
        val v = Two(); val c = v.On("a"); val d = v.On("b"); c.put(on("h", 12, 26, "a thought")); v.sync(c, d); c.longer("c1", 5, 60, "a thought"); v.settle(c, d)
        val one = c.m.state("c1")!!; c.put(one.copy(deleted = true, says = setOf(Fact.GONE), by = "", over = one.heads)); c.say(Fact.GONE) { it.copy(deleted = false, into = "") }; v.settle(c, d); assertEquals(listOf("h"), d.m.ofBook("b").filter { !it.deleted }.map { it.uid })
    }
    /** Any days on two devices: every word typed and not knowingly taken away is there once settled, on both the same, and no two highlights lie over the same words that came from one. */
    @Test fun anyDaysOfJoining() { for (seed in 0 until 1_500) { val r = kotlin.random.Random(seed); val w = Two(); val a = w.On("a"); val b = w.On("b"); a.put(on("h", 12, 26, "w0")); w.sync(a, b); val must = hashSetOf("w0"); var n = 0
        for (k in 0 until 9) { val d = if (r.nextBoolean()) a else b; val h = d.m.ofBook("b").filter { !it.deleted }.randomOrNull(r); if (h == null) continue
            when (r.nextInt(5)) { 0 -> w.settle(a, b); 1, 2 -> { val t = "s${seed}k$k"; must += t; d.put(h.copy(note = (h.note + "\n" + t).trim(), says = setOf(Fact.NOTE), by = "", over = h.heads)) }
                3 -> { val u = "j${n++}"; val s = r.nextInt(0, h.anchor!!.start + 1); val e = r.nextInt(h.anchor!!.end, words.length); d.put(on(u, s, e, h.note).copy(over = h.heads)); d.put(h.copy(deleted = true, into = u, says = setOf(Fact.GONE), by = "", over = h.heads)) }
                4 -> { must -= h.note.split(Regex("\\s+")).toSet(); d.put(h.copy(deleted = true, says = setOf(Fact.GONE), by = "", over = h.heads)) } } }
        w.settle(a, b); w.settle(a, b); val x = a.m.ofBook("b").filter { !it.deleted }; val y = b.m.ofBook("b").filter { !it.deleted }
        assertEquals("seed $seed", x.map { Triple(it.uid, it.note, it.anchor) }.toSet(), y.map { Triple(it.uid, it.note, it.anchor) }.toSet())
        val has = x.flatMap { it.note.split(Regex("\\s+")) }.filter { it.isNotEmpty() }; assertTrue("seed $seed: lost ${must - has.toSet()}", has.containsAll(must)); assertTrue("seed $seed: twice, ${x.map { it.uid to it.note }}", has.size == has.toSet().size) } }

    // 2, 6, 8 ---- Kindle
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

    @Test fun aNoteAtTheEndOfALongHighlightIsOnIt() {
        val long = fill(6, "blue").trim(); val a = Kin(lib("B")); a.give("n.html", export(hi("yellow", 30) to long, "Note - Page 5 · Location 32" to "on the long one", hi("blue", 60) to "The green lamp number 9 stood on the quay", "Note - Page 7 · Location 60" to "on the short one", "Note - Page 9 · Location 90" to "on none"))
        assertEquals(listOf("on the long one", "on the short one"), a.rows.alive("B").filter { it.kind == Kind.HIGHLIGHT }.map { it.note }); assertEquals(listOf("on none"), a.rows.alive("B").filter { it.kind == Kind.NOTE }.map { it.note })
        val jp = "吾輩は猫である。名前はまだ無い。どこで生れたかとんと見当がつかぬ。何でも薄暗いじめじめした所でニャーニャー泣いていた事だけは記憶している。".repeat(2)
        assertEquals("私のメモ", KindleImport.tidy(KindleNotebook.parse(export("ハイライト (<span class=\"highlight_yellow\">黄色</span>) - 12ページ·位置No. 30" to jp, "メモ - 12ページ·位置No. 34" to "私のメモ"))!!).clips.single().note)
    }
    @Test fun aChaptersNameIsNoKind() {
        val b = KindleNotebook.parse(export("Note - Highlights of the Year > Page 5 · Location 62" to "a", "Note - The Bookmark > Page 6 · Location 70" to "b", hi("yellow", 3).replace("Page 3", "The Position of Women on Page One > Page 8") to "c", "Notiz - Markierungen > Seite 9 · Position 81" to "d", "メモ - ハイライトの年 > 12ページ·位置No. 90" to "e"))!!.clips
        assertEquals(listOf(Kind.NOTE, Kind.NOTE, Kind.HIGHLIGHT, Kind.NOTE, Kind.NOTE), b.map { it.kind }); assertEquals(listOf(62, 70, 3, 81, 90), b.map { it.locStart }); assertEquals(listOf("5", "6", "8", "9", "12"), b.map { it.page })
        for ((s, p) in listOf("Your Highlight on page 12" to "12", "Ihre Markierung auf Seite 7" to "7", "sur la page xii" to "xii", "en la página 12" to "12", "第 12 页" to "12", "page 12-13" to "12-13")) assertEquals(s, p, KindleWords.page(s))
        for ((s, l) in listOf("Location 180-81" to 180, "Highlight Loc. 180-81" to 180, "emplacement 30" to 30, "posición 7" to 7, "位置 #180-181" to 180, "位置No. 30" to 30, "bei Position 1180-89" to 1180, "Location: 62" to 62)) assertEquals(s, l, KindleWords.location(s)?.first)
    }
    @Test fun theSameWordsOnTwoPagesAreTwo() {
        fun p(c: String, n: Int) = "Highlight (<span class=\"highlight_$c\">$c</span>) - Page $n"
        val a = Kin(lib("B")); a.give("n.html", export(p("yellow", 3) to "So it goes.")); a.rows.say(a.rows.alive("B")[0].copy(note = "mine"), Fact.NOTE)
        a.give("n2.html", export(p("yellow", 3) to "So it goes.", p("blue", 9) to "So it goes.", "Note - Page 9" to "on the second")); assertEquals(2, a.rows.alive("B").count { it.kind == Kind.HIGHLIGHT }); assertEquals(setOf("yellow" to "mine", "blue" to "on the second"), a.rows.alive("B").filter { it.kind == Kind.HIGHLIGHT }.map { it.colour to it.note }.toSet())
        assertTrue("the note without a location is kept, on the highlight named before it (the sixth walk)", a.rows.alive("B").any { it.note == "on the second" })
    }
    @Test fun aWordInsideAMarkedSentenceIsASecondHighlight() {
        val s = "The blue lamp number 7 stood on the quay"; val a = Kin(lib("B")); a.give("c.txt", clips(at("Highlight", "61-61") to s, at("Highlight", "61-61") to "number")); assertEquals(setOf(s, "number"), a.rows.alive("B").map { it.quote }.toSet())
        val b = Kin(lib("B")); b.give("c.txt", clips(at("Highlight", "61-61") to "The blue lamp", at("Highlight", "61-61") to s)); assertEquals("made longer it is one", listOf(s), b.rows.alive("B").map { it.quote })
    }
    @Test fun aNoteWrittenAgainIsTheNewest() {
        val s = "The blue lamp number 7 stood on the quay"; val old = arrayOf(at("Highlight", "30-30") to s, at("Note", "30") to "Why?"); val a = Kin(lib("B")); a.give("a.txt", clips(*old)); a.give("b.txt", clips(*old, at("Note", "30") to "Because of the storm")); assertEquals(listOf("Because of the storm"), a.rows.alive("B").map { it.note })
        // two highlights there: which note is whose the log does not say, and both are kept
        val b = Kin(lib("B")); b.give("a.txt", clips(at("Highlight", "30-30") to "The blue lamp number 7", at("Highlight", "30-30") to "stood on the quay and", at("Note", "30") to "one", at("Note", "30") to "two")); assertEquals(setOf("one", "two"), b.rows.alive("B").flatMap { it.note.lines() }.filter { it.isNotEmpty() }.toSet())
    }
    @Test fun theLimitsOwnLineIsNoHighlight() {
        val s = "The blue lamp number 7 stood on the quay"; val limit = " <You have reached the clipping limit for this item>"; val c = MyClippings.parse(clips(at("Highlight", "30-30") to s, at("Highlight", "50-50") to limit, at("Highlight", "60-60") to "<b>words</b> of the person's")).single(); assertEquals(2, c.clips.size); assertEquals(1, c.withheld)
        val d = Kin(lib("B")); d.rows.write(Annotation("0".repeat(24), "B", Kind.HIGHLIGHT, null, Placement.UNPLACED, quote = limit.trim(), source = "kindle-clippings", kindleLocation = "50", says = setOf(Fact.PLACE), by = "kindle")); d.give("a.txt", clips(at("Highlight", "30-30") to s)); assertEquals("one taken for a highlight before goes", listOf(s), d.rows.alive("B").map { it.quote })
    }

    // ── the sixth walk (docs/EUBOOKS.md, "The sixth walk"), on the same devices and the same Kindle ──

    /** Away is the disk gone, not the books changed. */
    @Test fun aLibraryTidiedByHandIsNotAway() {
        fun three(): Pair<Dev, Dev> { val a = Dev("a"); val b = Dev("b"); for (n in listOf("whale one", "lamp one", "tide one")) a.put(n.substringBefore(' ') + ".epub", n); sync(a, b); return a to b }
        three().let { (a, b) -> b.files().forEach { it.delete() }; b.put("new.epub", "rope one"); sync(a, b); assertFalse("its folder is there, with a book in it", b.last!!.away)
            for (d in listOf(a, b)) assertEquals("${d.name}: the new one is carried; those deleted by hand come back, taken off nowhere", setOf("whale one", "lamp one", "tide one", "rope one"), d.shelf()) }
        three().let { (a, b) -> b.files().forEach { it.delete() }; for (n in listOf("whale two", "lamp two", "tide two")) b.put(n.substringBefore(' ') + ".epub", n); sync(a, b); assertFalse(b.last!!.away)
            for (d in listOf(a, b)) assertEquals("${d.name}: every one was replaced by its newer edition", setOf("whale two", "lamp two", "tide two"), d.shelf()) }
        three().let { (a, b) -> b.files().forEach { it.delete() }; sync(a, b); assertTrue("empty, nothing is concluded", b.last!!.away); assertTrue("but it is there", b.last!!.emptied); assertEquals(0, b.files().size); assertEquals(3, a.files().size)
            // the disk away: another folder of its name, or none, is not told from it by being empty
            b.library.delete(); assertFalse(b.settle(t++).emptied); assertTrue(b.last!!.away) }
        // a tool that made the folder anew, with every book in a newer edition
        three().let { (a, b) -> assertTrue(b.library.renameTo(File(b.home, "before"))); b.library.mkdirs(); for (n in listOf("whale two", "lamp two", "tide two")) b.put(n.substringBefore(' ') + ".epub", n); sync(a, b); assertEquals(setOf("whale two", "lamp two", "tide two"), a.shelf()) }
    }
    private fun page(n: Int) = "Highlight (<span class=\"highlight_yellow\">yellow</span>) - Page $n"
    @Test fun anExportWithPagesOnlyKeepsItsNotesOnTheirHighlights() {
        val a = Kin(lib("B")); a.give("n.html", export(page(5) to "The blue lamp number 7 stood on the quay", "Note - Page 5" to "first", page(5) to "The blue lamp number 9 stood on the quay", "Note - Page 5" to "second", page(9) to "The green lamp number 3 stood on the quay", page(10) to "The green lamp number 5 stood on the quay", "Note - Page 11" to "third", "Note - Page 40" to "on none"))
        assertEquals(listOf("first", "second", "", "third"), a.rows.alive("B").filter { it.kind == Kind.HIGHLIGHT }.map { it.note }); assertEquals(listOf("on none"), a.rows.alive("B").filter { it.kind == Kind.NOTE }.map { it.note })
    }
    /** An update: the notes an eubooks before took in loose go into their highlights, and are not there twice; one the person wrote on stays as it is. */
    @Test fun notesThatStoodLooseAreOneWithTheirHighlights() {
        fun loose(note: String, p: String, l: String) = Annotation(Annotation.importUid("B", Kind.NOTE, l.toIntOrNull(), note), "B", Kind.NOTE, null, Placement.UNPLACED, quote = note, note = note, source = "kindle-notebook", kindlePage = p, kindleLocation = l, says = setOf(Fact.PLACE, Fact.NOTE), by = "kindle")
        val s = "The blue lamp number 7 stood on the quay"; val s2 = "The blue lamp number 9 stood on the quay"
        val a = Kin(lib("B")); for (n in listOf("first", "second")) a.rows.write(loose(n, "5", "")); a.rows.say(a.rows.alive("B").first { it.note == "second" }.copy(note = "second, and mine"), Fact.NOTE)
        a.give("n.html", export(page(5) to s, "Note - Page 5" to "first", page(5) to s2, "Note - Page 5" to "second")); assertEquals(mapOf(s to "first", s2 to "second", "second" to "second, and mine"), a.rows.alive("B").associate { it.quote to it.note })
        // with locations too, where the note stood at a long one's end
        val long = fill(6, "blue").trim(); val b = Kin(lib("B")); b.rows.write(loose("on the long one", "3", "32")); b.give("n.html", export(hi("yellow", 30) to long, "Note - Page 3 · Location 32" to "on the long one")); assertEquals(mapOf(long to "on the long one"), b.rows.alive("B").associate { it.quote to it.note })
    }
    @Test fun aShortHighlightDoesNotTakeTheLongOnesNote() {
        val long = fill(6, "blue").trim(); val short = "The blue lamp number 5"
        for (own in listOf(true, false)) { val a = Kin(lib("B")); val e = listOfNotNull(hi("yellow", 30) to long, hi("pink", 31) to short, if (own) "Note - Page 3 · Location 31" to "on the short one" else null, "Note - Page 3 · Location 32" to "on the long one")
            a.give("n.html", export(*e.toTypedArray())); assertEquals(mapOf(long to "on the long one", short to if (own) "on the short one" else ""), a.rows.alive("B").associate { it.quote to it.note }) }
    }
    /** Two at one location, then a note for each: one that has its note gives way to the one that has none. */
    @Test fun twoHighlightsNamedTogetherHaveANoteEach() {
        val a = Kin(lib("B")); a.give("n.html", export(hi("yellow", 30) to "The blue lamp number 7", hi("pink", 30) to "The green lamp number 9", "Note - Page 3 · Location 30" to "one", "Note - Page 3 · Location 30" to "two"))
        assertEquals("each has one: ${a.rows.alive("B").map { it.quote to it.note }}", listOf("one", "two"), a.rows.alive("B").map { it.note }.sorted())
    }
    @Test fun aNoteWrittenAgainOnALongerHighlightIsOne() {
        val a = Kin(lib("B")); val s = "The blue lamp number 7 stood"; a.give("c.txt", clips(at("Highlight", "30-30") to s, at("Note", "30") to "Why", at("Highlight", "30-31") to "$s on the quay and nobody lit it that evening.", at("Note", "31") to "Why indeed"))
        assertEquals(listOf("Why indeed"), a.rows.alive("B").map { it.note })
    }
}
