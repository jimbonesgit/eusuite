package com.eumeter.keys.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom

/** The 24 words split among trusted people (docs/EUSAFE.md §14.28). */
class PiecesTest {
    private val secret = ByteArray(32) { (it * 7 + 3).toByte() }
    private fun ok(r: Pieces.Read) = (r as Pieces.Read.Ok).piece
    private fun no(r: Pieces.Read) = (r as Pieces.Read.No).why
    private fun text(p: Pieces.Piece) = p.words().joinToString(" ")

    private fun <T> subsets(all: List<T>, k: Int): List<List<T>> =
        if (k == 0) listOf(emptyList()) else if (all.size < k) emptyList() else subsets(all.drop(1), k - 1).map { listOf(all[0]) + it } + subsets(all.drop(1), k)

    @Test fun `any k of n rebuild the words and nothing else does`() {
        val pieces = Pieces.split(secret, 3, 5)
        assertEquals(5, pieces.size)
        assertEquals("Piece 2 of 5. Any 3 rebuild the words.", pieces[1].says)
        for (three in subsets(pieces, 3)) for (order in listOf(three, three.reversed()))
            assertArrayEquals(secret, (Pieces.join(order) as Pieces.Joined.Ok).entropy)
        assertArrayEquals("more than enough is fine", secret, (Pieces.join(pieces) as Pieces.Joined.Ok).entropy)
        for (two in subsets(pieces, 2)) assertTrue((Pieces.join(two) as Pieces.Joined.No).why.startsWith("3 different pieces are needed, and 2 are here"))
        assertTrue("the same piece three times is one piece", (Pieces.join(listOf(pieces[0], pieces[0], pieces[0])) as Pieces.Joined.No).why.contains("counts once"))
        assertTrue((Pieces.join(emptyList()) as Pieces.Joined.No).why.isNotEmpty())
        // the words they give are the words of the vault
        assertEquals(Phrase(secret).words(), Phrase((Pieces.join(pieces.take(3)) as Pieces.Joined.Ok).entropy).words())
    }

    @Test fun `the smallest and the largest sets`() {
        val two = Pieces.split(secret, 2, 2); assertArrayEquals(secret, (Pieces.join(two) as Pieces.Joined.Ok).entropy)
        val many = Pieces.split(secret, 15, 15); assertArrayEquals(secret, (Pieces.join(many.shuffled()) as Pieces.Joined.Ok).entropy)
        assertTrue((Pieces.join(many.drop(1)) as Pieces.Joined.No).why.startsWith("15 different pieces"))
        for ((k, n) in listOf(1 to 3, 4 to 3, 2 to 16, 0 to 0)) assertTrue(runCatching { Pieces.split(secret, k, n) }.isFailure)
        assertTrue(runCatching { Pieces.split(ByteArray(16), 2, 3) }.isFailure)
    }

    @Test fun `a piece is thirty words that read back as typed by a person`() {
        val p = Pieces.split(secret, 2, 3)[2]
        val words = p.words(); assertEquals(30, words.size); assertTrue(words.all { it in Bip39.words })
        val back = ok(Pieces.read(text(p)))
        assertEquals(3, back.x); assertEquals(2, back.k); assertEquals(3, back.n); assertEquals(words, back.words())
        // capitals, numbering, commas, new lines; a word cut to its first four letters where that is enough
        val messy = words.mapIndexed { i, w -> "${i + 1}. ${if (i % 2 == 0) w.uppercase() else w}" }.joinToString(",\n")
        assertEquals(words, ok(Pieces.read(messy)).words())
        assertFalse("says nothing of its words", p.toString().contains(words[0]))
    }

    @Test fun `a wrong word is caught on its own piece`() {
        // (the same piece every run: a 16-bit check lets one changed word in 65536 through, and a test must not depend on luck)
        val p = Pieces.split(secret, 2, 3, SecureRandom.getInstance("SHA1PRNG").apply { setSeed(byteArrayOf(4, 2)) })[0]; val words = p.words().toMutableList()
        assertEquals("nothing is typed yet", no(Pieces.read("  ")))
        assertEquals("a piece is 30 words, and this is 29", no(Pieces.read(words.dropLast(1).joinToString(" "))))
        assertEquals("a piece is 30 words, and this is 24", no(Pieces.read(Phrase(secret).words().joinToString(" "))))
        assertTrue(no(Pieces.read((words.take(4) + "zzzz" + words.drop(5)).joinToString(" "))).startsWith("word 5 "))
        // every single word changed to another real word: never read as a piece
        val r = java.util.Random(7)
        repeat(300) {
            val i = r.nextInt(30); val w = words.toMutableList()
            var other: String; do { other = Bip39.words[r.nextInt(2048)] } while (other == words[i])
            w[i] = other
            assertTrue(Pieces.read(w.joinToString(" ")) is Pieces.Read.No)
        }
        // two words swapped
        val sw = words.toMutableList(); if (sw[3] != sw[9]) { val t = sw[3]; sw[3] = sw[9]; sw[9] = t; assertTrue(Pieces.read(sw.joinToString(" ")) is Pieces.Read.No) }
    }

    @Test fun `pieces of two sets or a changed piece are refused in words`() {
        val a = Pieces.split(secret, 2, 3); val b = Pieces.split(secret, 2, 3)
        val other = Pieces.split(ByteArray(32) { 9 }, 2, 3)
        assertTrue((Pieces.join(listOf(a[0], other[1])) as Pieces.Joined.No).why.contains("not all from the same set"))
        // made twice for the same words: the two sets do not mix either (their numbers were drawn apart)
        val mixed = Pieces.join(listOf(a[0], b[1]))
        assertTrue(mixed is Pieces.Joined.No)
        assertTrue(Pieces.join(listOf(a[0], a[1], a[2])) is Pieces.Joined.Ok)
        // a piece whose values were changed by someone who can also redo its own check: the whole does not fit
        val bytes = a[1].bytes.copyOf(); bytes[10] = (bytes[10] + 1).toByte()
        val sum = java.security.MessageDigest.getInstance("SHA-256").run { update("eusafe-piece v1".toByteArray()); update(bytes, 0, 38); digest() }
        bytes[38] = sum[0]; bytes[39] = sum[1]
        val forged = ok(Pieces.read(Pieces.Piece(bytes).words().joinToString(" ")))
        assertTrue((Pieces.join(listOf(a[0], forged)) as Pieces.Joined.No).why.contains("do not fit together"))
    }

    @Test fun `fewer than k pieces fit every secret equally`() {
        // with one piece of a 2-of-n set, every value of a secret byte is met by exactly one line through that
        // piece: the piece alone rules nothing out. Shown for the first byte, over many splits: the piece's value
        // is spread over all 256 whatever the secret byte is.
        val seen = HashSet<Int>()
        val r = SecureRandom()
        repeat(6000) { seen += Pieces.split(secret, 2, 2, r)[0].bytes[4].toInt() and 0xff }
        assertEquals(256, seen.size)
        // and the same piece number, two splits: different values (fresh coefficients every time)
        assertFalse(Pieces.split(secret, 3, 5)[0].bytes.copyOfRange(4, 36).contentEquals(Pieces.split(secret, 3, 5)[0].bytes.copyOfRange(4, 36)))
    }
}
