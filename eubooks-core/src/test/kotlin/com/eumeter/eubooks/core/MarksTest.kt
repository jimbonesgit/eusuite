package com.eumeter.eubooks.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** WHO SAID WHAT (docs/EUBOOKS.md): two devices, apart and together, today's eubooks and the one before it. Made-up words only. */
class MarksTest {
    private fun anchor(at: Int, words: String = "the river ran on") = Anchor(words, chapter = 0, start = at, end = at + words.length)

    /** A device: its journal, what has come of the others', its clock. [released]: the eubooks before 2026-12-26, whole rows and nothing else. */
    private inner class Device(val name: String, val released: Boolean = false, var ahead: Long = 0) {
        val own = ArrayList<String>(); val other = LinkedHashMap<String, List<String>>()
        fun lines() = own + other.values.flatten()
        fun marks() = Marks().also { m -> lines().forEach { l -> Annotation.parse(l)?.let(m::add) } }
        /** As the released version read a journal: the last whole row of each. */
        fun old(): Map<String, Annotation> { val by = LinkedHashMap<String, Annotation>(); for (l in lines()) { val a = Annotation.parse(l)!!.copy(says = null, by = "", over = emptyList(), into = "", file = ""); val h = by[a.uid]; if (h == null || a.updatedAt >= h.updatedAt) by[a.uid] = a }; return by }
        fun see(): Map<String, Annotation> = if (released) old() else marks().all()
        fun alive() = see().values.filter { !it.deleted }
        fun of(uid: String) = see().getValue(uid)
        private fun put(a: Annotation, vararg says: Fact) {
            val t = time + ahead
            val row = if (released) a.copy(updatedAt = t, writer = name) else marks().let { m -> a.copy(updatedAt = maxOf(t, m.lastAt(a.uid) + 1), writer = name, says = says.toSet(), by = "", over = m.state(a.uid)?.heads ?: a.over) }
            // (the released version wrote none of the newer fields)
            own += (if (released) row.copy(says = null, by = "", over = emptyList(), into = "", file = "") else row).toJson().toString()
        }
        fun make(uid: String, note: String = "", at: Int = 0) = put(Annotation(uid, "book", Kind.HIGHLIGHT, anchor(at), Placement.PLACED, quote = "the river ran on", note = note, colour = "yellow"), Fact.PLACE, Fact.COLOUR, *(if (note.isNotEmpty()) arrayOf(Fact.NOTE) else emptyArray()))
        fun colour(uid: String, c: String) = put(of(uid).copy(colour = c), Fact.COLOUR)
        fun note(uid: String, n: String) = put(of(uid).copy(note = n), Fact.NOTE)
        fun place(uid: String, at: Int) = put(of(uid).copy(anchor = anchor(at)), Fact.PLACE)
        fun remove(uid: String) = put(of(uid).copy(deleted = true), Fact.GONE)
        fun back(uid: String) = put(of(uid).copy(deleted = false), Fact.GONE)
        fun join(into: String, uids: List<String>) {
            val from = uids.map { of(it) }
            put(Annotation(into, "book", Kind.HIGHLIGHT, anchor(0), Placement.PLACED, quote = "x", note = from.map { it.note }.filter { it.isNotBlank() }.distinct().joinToString("\n"), colour = "blue", over = from.flatMap { it.heads }), Fact.PLACE, Fact.COLOUR, Fact.NOTE)
            from.forEach { put(it.copy(deleted = true, into = into), Fact.GONE) }
        }
        /** What a newer one writes for an older one to read. */
        fun tell() { if (released) return; for (a in marks().toTell()) own += a.copy(writer = name).toJson().toString() }
    }
    private var time = 1_000_000L
    private fun tick(by: Long = 1000) { time += by }
    private fun meet(a: Device, b: Device) { repeat(2) { a.other[b.name] = b.own.toList(); b.other[a.name] = a.own.toList(); a.tell(); b.tell() }; a.other[b.name] = b.own.toList(); b.other[a.name] = a.own.toList() }

    @Test fun aNoteAndAColourSaidApartAreBothThere() {
        val a = Device("phone"); val b = Device("laptop"); a.make("h"); meet(a, b); tick()
        a.note("h", "remember this"); tick(); b.colour("h", "blue"); meet(a, b)
        for (d in listOf(a, b)) { assertEquals("remember this", d.of("h").note); assertEquals("blue", d.of("h").colour) }
    }

    @Test fun aNoteTheRemovalHadNotSeenKeepsItsHighlight() {
        val a = Device("phone"); val b = Device("laptop"); a.make("h"); meet(a, b); tick()
        a.note("h", "remember this"); tick(); b.remove("h"); meet(a, b)
        assertFalse(b.of("h").deleted); assertTrue(b.of("h").rescued); assertEquals("remember this", b.of("h").note)
        // removed again, the note seen: gone
        tick(); b.remove("h"); meet(a, b); assertTrue(a.of("h").deleted)
        tick(); a.back("h"); meet(a, b); assertEquals("remember this", b.of("h").note); assertFalse(b.of("h").deleted)
    }

    @Test fun aNoteOnOneThatWasJoinedMeanwhileGoesIntoTheOne() {
        val a = Device("phone"); val b = Device("laptop"); a.make("x", "one"); a.make("y", at = 9); meet(a, b); tick()
        a.note("y", "two, written on the phone"); tick(); b.join("j", listOf("x", "y")); meet(a, b)
        assertEquals(listOf("j"), a.alive().map { it.uid })
        assertTrue(a.of("j").note.contains("one") && a.of("j").note.contains("two, written on the phone"))
        assertEquals(a.of("j").note, b.of("j").note)
        // put in order there, it is one note again; and removed with everything seen, all is gone
        tick(); b.note("j", "one and two"); meet(a, b); assertEquals("one and two", a.of("j").note)
        tick(); a.remove("j"); meet(a, b); assertEquals(emptyList<Annotation>(), b.alive())
    }

    @Test fun twoNotesWrittenApartArePutTogetherOrBothKept() {
        val a = Device("phone"); val b = Device("laptop"); a.make("h", "first line\nsecond line"); meet(a, b); tick()
        a.note("h", "first line, longer\nsecond line"); tick(); b.note("h", "first line\nsecond line\nthird line"); meet(a, b)
        assertEquals("first line, longer\nsecond line\nthird line", a.of("h").note); assertFalse(a.of("h").apart); assertEquals(a.of("h").note, b.of("h").note)
        tick(); a.note("h", "mine"); tick(); b.note("h", "theirs"); meet(a, b)
        assertTrue(a.of("h").apart); assertEquals(setOf("mine", "theirs"), a.of("h").note.lines().toSet()); assertEquals(a.of("h").note, b.of("h").note)
        // emptied on one and gone on with on the other: the words stay
        tick(); a.note("h", "mine and theirs"); meet(a, b); assertFalse(b.of("h").apart)
        tick(); a.note("h", ""); tick(); b.note("h", "mine and theirs, and more"); meet(a, b); assertEquals("mine and theirs, and more", a.of("h").note)
        // and emptied knowing it: empty
        tick(); a.note("h", ""); meet(a, b); assertEquals("", b.of("h").note)
    }

    @Test fun aClockAheadWinsNothingAgainstWhatWasDoneKnowingIt() {
        val a = Device("phone", ahead = 240_000); val b = Device("laptop"); a.make("h", "on the phone"); meet(a, b); tick()
        b.note("h", "put right"); meet(a, b); assertEquals("put right", a.of("h").note); assertEquals("put right", b.of("h").note)
        tick(); b.remove("h"); assertTrue("removed is removed, there and then", b.of("h").deleted); meet(a, b); assertTrue(a.of("h").deleted)
    }

    @Test fun anImportNeverStandsOverThePerson() {
        val m = Marks()
        fun row(at: Long, says: Set<Fact>?, by: String, f: (Annotation) -> Annotation) = f(Annotation("k", "book", Kind.HIGHLIGHT, anchor(3), Placement.PLACED, quote = "the river", note = "from Kindle", colour = "pink", source = "kindle-notebook", updatedAt = at, writer = "d", says = says, by = by))
        m.add(row(1, setOf(Fact.PLACE, Fact.NOTE, Fact.COLOUR), "kindle") { it })
        m.add(row(2, setOf(Fact.NOTE), "") { it.copy(note = "") }); m.add(row(3, setOf(Fact.PLACE), "") { it.copy(anchor = anchor(70)) })
        m.add(row(9, setOf(Fact.PLACE, Fact.NOTE, Fact.COLOUR), "kindle") { it.copy(quote = "the river ran on past", made = "Monday", madeAt = 5) })
        val s = m.state("k")!!
        assertEquals("", s.note); assertEquals(70, s.anchor!!.start); assertEquals("pink", s.colour)
        assertEquals("what the source tells of it comes", "the river ran on past", s.quote); assertEquals("Monday", s.made)
    }

    // ── beside an older eubooks ─────────────────────────────────────────────

    @Test fun anOlderOneBesideLosesNothingAndIsTold() {
        val new = Device("new"); val old = Device("old", released = true)
        new.make("h"); meet(new, old); tick()
        new.note("h", "written on the new one"); tick(); old.colour("h", "blue"); meet(new, old)
        for (d in listOf(new, old)) { assertEquals("${d.name} has the note", "written on the new one", d.of("h").note); assertEquals("blue", d.of("h").colour) }
        tick(); new.note("h", "written on the new one, twice"); tick(); old.remove("h"); meet(new, old)
        assertFalse("the note it had not seen keeps the highlight, on the older one too", old.of("h").deleted); assertEquals("written on the new one, twice", old.of("h").note)
        tick(); old.note("h", "written on the new one, twice, and by the old"); meet(new, old); assertEquals("written on the new one, twice, and by the old", new.of("h").note); assertFalse(new.of("h").apart)
        assertTrue("told once, there is nothing left to tell", new.marks().toTell().isEmpty())
    }

    @Test fun whatTheReleasedVersionsWroteReadsAsItDid() {
        // one device, whole rows: every state as the newest row had it
        val r = Random(7)
        repeat(300) {
            val d = Device("d", released = true); d.make("h")
            // (nothing is said of one that is removed but that it is back: no screen offered more)
            repeat(12) { tick(); if (d.of("h").deleted) d.back("h") else when (r.nextInt(5)) { 0 -> d.note("h", "note ${r.nextInt(9)}"); 1 -> d.note("h", ""); 2 -> d.colour("h", listOf("blue", "pink").random(r)); else -> d.remove("h") } }
            val then = d.old().getValue("h"); val now = d.marks().state("h")!!
            assertEquals(listOf(then.note, then.colour, then.deleted, then.anchor), listOf(now.note, now.colour, now.deleted, now.anchor))
        }
    }

    // ── anything, in any order ──────────────────────────────────────────────

    /**
     * Random acts on two or three devices, clocks up to an hour apart, syncs now and then. Kept count of by the test: which
     * words each act had in sight. In the end every note's words are there that nobody replaced or removed having seen them, and all
     * of today's devices show the same.
     */
    private fun anything(seed: Int, withOlder: Boolean, olderAhead: Long = 0) {
        val r = Random(seed); time = 100_000_000L
        val ds = listOf(Device("a", ahead = r.nextLong(-3_600_000, 3_600_000)), Device("b", ahead = r.nextLong(-3_600_000, 3_600_000)), Device("c", released = withOlder, ahead = if (withOlder) olderAhead else r.nextLong(-3_600_000, 3_600_000)))
        if (withOlder) ds.filter { !it.released }.forEach { it.ahead = it.ahead / 1000 }     // (an older one takes the bare time: its clock is the person's own to set)
        val must = LinkedHashMap<String, String>()                    // the words written → where
        var n = 0
        fun seen(d: Device) = d.alive().flatMap { a -> must.keys.filter { a.note.contains(it) } }.toSet()
        repeat(60) {
            tick(r.nextLong(1, 60_000)); val d = ds.random(r); val here = d.alive()
            when (val x = r.nextInt(12)) {
                0, 1 -> d.make("u${n++}", at = n)
                2, 3, 4 -> here.randomOrNull(r)?.let { h ->
                    val word = "w${n++}w"; val had = must.keys.filter { h.note.contains(it) }
                    // gone on with, or written anew over what stood there in sight
                    if (r.nextBoolean()) d.note(h.uid, (h.note + "\n" + word).trim()) else { d.note(h.uid, word); had.forEach { w -> must.remove(w) } }
                    must[word] = h.uid }
                5 -> here.randomOrNull(r)?.let { h -> if (!d.released) { must.keys.filter { h.note.contains(it) }.toList().forEach(must::remove); d.note(h.uid, "") } }
                6 -> here.randomOrNull(r)?.let { d.colour(it.uid, listOf("blue", "pink", "orange").random(r)) }
                7 -> here.randomOrNull(r)?.let { d.place(it.uid, r.nextInt(500)) }
                8 -> here.randomOrNull(r)?.let { h -> must.keys.filter { h.note.contains(it) }.toList().forEach(must::remove); d.remove(h.uid) }
                9 -> if (!d.released) here.shuffled(r).take(2).takeIf { it.size == 2 }?.let { d.join("j${n++}", it.map { h -> h.uid }) }
                else -> { val o = ds.filter { it !== d }.random(r); if (x == 10) meet(d, o) else o.other[d.name] = d.own.toList() }
            }
        }
        repeat(3) { for (x in ds) for (y in ds) if (x !== y) meet(x, y) }
        // (a word that was taken out on one device and stood in a longer note gone on with on another may be there still: more is no loss)
        for (d in ds) { val there = seen(d); val lost = must.keys - there
            assertTrue("seed $seed, ${d.name}${if (d.released) " (released)" else ""}: vanished $lost\n" + ds.flatMap { x -> x.own }.map { l -> Annotation.parse(l)!! }.let { l -> val of = lost.map { w -> must[w] }.toSet(); val on = l.filter { it.uid in of }.map { it.into }.toSet(); l.filter { it.uid in of || it.uid in on } }.sortedBy { it.updatedAt }.joinToString("\n") { "${it.updatedAt} ${it.writer} ${it.uid} says=${it.says} note=${it.note.replace('\n', '/')} colour=${it.colour} at=${it.anchor?.start} gone=${it.deleted} over=${it.over} into=${it.into}" }, lost.isEmpty()) }
        val shown = ds.map { d -> d.alive().associate { it.uid to listOf(it.note, it.colour, it.anchor!!.start) } }
        assertEquals("seed $seed: the devices show the same", shown[0], shown[1]); assertEquals("seed $seed", shown[0], shown[2])
    }
    @Test fun nothingVanishesOnTodaysDevices() { for (s in 1..400) anything(s, withOlder = false) }
    @Test fun nothingVanishesBesideAnOlderOne() { for (s in 1..400) anything(s, withOlder = true) }

    /** (what an older one with its clock behind writes it does not show itself: that is in the released build, and nothing of it is lost here) */
    @Test fun nothingVanishesBesideAnOlderOneWithItsClockWrong() { for (s in 1..300) { anything(s, true, -3_400_000); anything(s, true, 3_400_000) } }

    @Test fun aLineTwiceSaysItOnce() {
        val d = Device("d"); d.make("h", "a"); d.note("h", "b")
        val m = Marks(); (d.own + d.own + "{\"torn\":").forEach { l -> Annotation.parse(l)?.let(m::add) }
        assertEquals("b", m.state("h")!!.note); assertNull(m.state("x"))
    }
}
