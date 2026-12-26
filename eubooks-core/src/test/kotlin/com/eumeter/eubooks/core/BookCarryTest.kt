package com.eumeter.eubooks.core

import com.eumeter.common.CarryLent
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

/** Two devices and what stands between them, without eusync: [pass] does what its pass does (the real one: eusync-core BooksPassTest). */
class BookCarryTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun hash(f: File) = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).take(16).joinToString("") { "%02x".format(it) }

    private inner class Device(val name: String) {
        val home = tmp.newFolder(name); val library = File(home, "books").apply { mkdirs() }; val carry = File(home, "carry"); val lends = CarryLent.From.Folder(library)
        val it = BookCarry(carry, home, name, library, ::hash, { f -> f.delete() })
        fun settle(now: Long) = it.settle(library.listFiles { f -> !f.name.startsWith(".") }!!.sortedBy { f -> f.name }, now)
        fun books() = library.list()!!.toList().sorted()
    }

    /** Every carry file of [from] that [to] does not have as it is, lent pieces too. */
    private fun pass(from: Device, to: Device, only: (String) -> Boolean = { true }) {
        val there = CarryLent.list(to.carry, to.lends) + files(to.carry).mapValues { "${it.value.length()}" }
        for ((p, _) in CarryLent.list(from.carry, from.lends)) if (only(p)) { val b = CarryLent.bytes(from.carry, p, from.lends)!!; if (there[p]?.substringBefore(':') != "${b.size}") File(to.carry, p).apply { parentFile.mkdirs(); writeBytes(b) } }
        for ((p, f) in files(from.carry)) if (only(p) && (CarryLent.piece(p) == null)) File(to.carry, p).apply { parentFile.mkdirs(); writeBytes(f.readBytes()) }
    }
    private fun files(d: File) = d.walkTopDown().filter { it.isFile && it.name != CarryLent.FILE }.associateBy { it.relativeTo(d).path }

    private val large = ByteArray(1_300_000) { (it * 31 + it / 977).toByte() }

    @Test fun aBookGoesAcrossWhole() {
        val a = Device("phone"); val b = Device("computer")
        File(a.library, "The Whale.pdf").writeBytes(large)
        assertEquals(1, a.settle(1000).here)
        assertEquals("three pieces, and no second copy of the book", 3, CarryLent.list(a.carry, a.lends).size)
        assertTrue(File(a.carry, "files").list()!!.isEmpty())
        // its line first, then a part of it: on its way, and never half a book in the library
        pass(a, b) { !it.startsWith("files/") }
        b.settle(1100).let { s -> assertEquals(0, s.here); assertEquals("The Whale", s.coming.single().first.title) }
        pass(a, b) { !it.endsWith(".00002") }
        assertEquals(66, b.settle(1200).coming.single().second)
        assertEquals(emptyList<String>(), b.books())
        pass(a, b)
        val s = b.settle(1300)
        assertTrue(s.changed); assertEquals(1, s.here); assertTrue(s.coming.isEmpty())
        assertArrayEquals(large, File(b.library, "The Whale.pdf").readBytes())
        assertTrue("the pieces go once the book stands", File(b.carry, "files").list()!!.isEmpty())
        assertEquals("and stand as they stood: nothing to send back", CarryLent.list(a.carry, a.lends), CarryLent.list(b.carry, b.lends))
        assertFalse(b.settle(1400).changed)
        assertEquals("one line of it, made where it was added", 0, File(b.carry, "books/computer.jsonl").let { if (it.isFile) it.readLines().size else 0 })
    }

    @Test fun takenAwayGoesEverywhereAndCanComeBack() {
        val a = Device("phone"); val b = Device("computer")
        val f = File(a.library, "One.epub").apply { writeBytes(large) }; a.settle(1000); pass(a, b); b.settle(1100)
        File(b.library, "One.epub").setLastModified(1100)
        val id = hash(f); f.delete(); a.it.gone(id, 2000); a.settle(2000)
        assertEquals("its pieces go on as empty ones", setOf("0:0"), CarryLent.list(a.carry, a.lends).values.toSet())
        pass(a, b); b.settle(2100)
        assertEquals(emptyList<String>(), b.books())
        assertTrue(b.settle(2200).coming.isEmpty())
        // added again: back on both
        File(b.library, "One again.epub").writeBytes(large); b.settle(3000)
        pass(b, a); a.settle(3100)
        assertEquals(listOf("One again.epub"), a.books())
        assertEquals(1, a.settle(3200).here)
    }

    @Test fun aFileLostInAFolderIsNoRemoval() {
        val a = Device("phone"); val b = Device("computer")
        File(a.library, "One.epub").writeBytes(large); File(a.library, "Two.epub").writeText("two"); a.settle(1000); pass(a, b); b.settle(1100)
        File(b.library, "One.epub").delete()
        assertEquals("One", b.settle(1200).coming.single().first.title)
        pass(a, b); b.settle(1300)
        assertEquals(listOf("One.epub", "Two.epub"), b.books()); assertEquals(listOf("One.epub", "Two.epub"), a.books())
    }

    @Test fun whatCameDamagedIsNotPutOnTheShelf() {
        val a = Device("phone"); val b = Device("computer")
        File(a.library, "One.epub").writeBytes(large); a.settle(1000); pass(a, b)
        File(b.carry, "files").listFiles()!!.first { it.name.endsWith(".00001") }.writeBytes(ByteArray(CarryLent.PIECE))
        assertEquals(1, b.settle(1100).broken); assertEquals(emptyList<String>(), b.books())
        pass(a, b); b.settle(1200); assertEquals(listOf("One.epub"), b.books())
    }

    @Test fun highlightsAndPlacesOfEachDevice() {
        val a = Device("phone"); val b = Device("computer")
        File(a.home, "notes").mkdirs(); File(a.home, "notes/phone.jsonl").writeText((1..9000).joinToString("\n", postfix = "\n") { """{"uid":"$it","note":"a line of some length, so that they go past one part of it"}""" })
        File(b.home, "places").mkdirs(); File(b.home, "places/computer.jsonl").writeText("{\"book\":\"x\"}\n")
        a.settle(1000); b.settle(1000)
        assertTrue(files(a.carry).values.all { it.length() <= 512 * 1024 }); assertTrue(files(a.carry).keys.count { it.startsWith("notes/") } > 1)
        pass(a, b); pass(b, a)
        assertTrue(b.settle(1100).changed); assertTrue(a.settle(1100).changed)
        assertEquals(9000, File(b.home, "notes").listFiles()!!.sumOf { it.readLines().size })
        assertEquals("{\"book\":\"x\"}\n", File(a.home, "places/computer.000.jsonl").readText())
        // the journal made shorter: the parts past its end are empty, on both
        File(a.home, "notes/phone.jsonl").writeText("{\"uid\":\"1\"}\n"); a.settle(1200); pass(a, b); b.settle(1300)
        assertEquals(1, File(b.home, "notes").listFiles()!!.sumOf { it.readLines().size })
        assertFalse(b.settle(1400).changed)
    }

    @Test fun aNameNeverLeavesTheLibrary() {
        val d = tmp.newFolder("lib")
        for (n in listOf("../../evil.epub", "/etc/x.epub", ".hidden.epub", "a\u0000b.epub")) assertEquals(d, BookCarry.free(d, n).parentFile)
        File(d, "A.fb2.zip").writeText("x"); assertEquals("A (2).fb2.zip", BookCarry.free(d, "A.fb2.zip").name)
    }

    @Test fun aHighlightIsFoundByItsWords() {
        val c = listOf(Chapter("a", listOf(Para("One day the sea was calm. The sea was calm again.")), emptyMap()), Chapter("b", listOf(Para("Nothing here.")), emptyMap()))
        val a = Anchor.of(0, "the sea was calm. The sea was calm again.", 22, 34)   // "sea was calm" the second time, eight letters earlier
        val got = Refind.at(a, c)
        assertEquals("sea was calm", c[0].text.substring(got.start, got.end)); assertEquals(30, got.start)
        assertEquals("not there: as it was", a.copy(exact = "whale"), Refind.at(a.copy(exact = "whale"), c))
    }
}
