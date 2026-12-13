package com.eumeter.app.domain.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Resolving must edit the REAL text — never paste merge bookkeeping into
 * someone's writing for them to clean up afterwards.
 */
class TextPiecesTest {

    @Test fun `agreed lines are not decisions`() {
        val p = TextPieces.of("a\nb\nc", "a\nX\nc")
        assertEquals(2, p.count { it.side == TextPieces.Side.BOTH })
        assertEquals(2, TextPieces.decisionCount(p))
    }

    @Test fun `keeping everything loses nothing`() {
        val p = TextPieces.of("shared\nmine", "shared\ntheirs")
        assertEquals("shared\nmine\ntheirs", TextPieces.apply(p))
    }

    @Test fun `unticking removes exactly that run`() {
        val p = TextPieces.of("keep\nmine only", "keep\ntheirs only")
        val edited = p.map {
            if (it.side == TextPieces.Side.THEIRS) it.copy(chosen = false) else it
        }
        assertEquals("keep\nmine only", TextPieces.apply(edited))
    }

    @Test fun `each side can be reconstructed exactly`() {
        val mine = "one\ntwo\nthree"
        val theirs = "one\ntwo and a half\nthree"
        val p = TextPieces.of(mine, theirs)
        assertEquals(mine, TextPieces.apply(TextPieces.keepOnly(p, TextPieces.Side.MINE)))
        assertEquals(theirs, TextPieces.apply(TextPieces.keepOnly(p, TextPieces.Side.THEIRS)))
    }

    @Test fun `identical versions offer nothing to decide`() {
        val p = TextPieces.of("same\ntext", "same\ntext")
        assertEquals(0, TextPieces.decisionCount(p))
        assertEquals("same\ntext", TextPieces.apply(p))
    }

    @Test fun `writing from blank is an addition, not a clash`() {
        val p = TextPieces.of("", "a fresh line")
        assertEquals(1, TextPieces.decisionCount(p))
        assertEquals("a fresh line", TextPieces.apply(p))
    }

    @Test fun `no marker syntax ever reaches the document`() {
        val p = TextPieces.of("a\nmine", "a\ntheirs")
        val out = TextPieces.apply(TextPieces.keepEverything(p))
        assertFalse(out.contains("<<<"))
        assertFalse(out.contains(">>>"))
        assertFalse(out.contains("======="))
        assertFalse(out.contains("---"))
    }

    @Test fun `agrees with TextMerge about clean additions`() {
        // Both sides only added: the merge is clean, and picking
        // everything must give the same content the merge would.
        val merged = TextMerge.merge(base = "", mine = "mine line", theirs = "their line")
        assertTrue(merged.clean)
        val picked = TextPieces.apply(TextPieces.of("mine line", "their line"))
        assertTrue(picked.contains("mine line"))
        assertTrue(picked.contains("their line"))
    }
}

/**
 * With the base known, a piece says what HAPPENED — added here, removed
 * there — and starts ticked or not to match. The old two-way picker called a
 * deletion "only on this device" and kept the deleted lines by default
 * (2026-09-21).
 */
class TextPiecesThreeWayTest {

    private fun doc(vararg lines: String) = lines.joinToString("\n")
    private val base = doc("a", "b", "c", "d")

    @Test
    fun `a deletion is labelled removed and starts unticked`() {
        val p = TextPieces.threeWay(base, mine = doc("a", "d"), theirs = doc("a", "b", "c", "d", "e"))
        val removed = p.single { it.kind == TextPieces.Kind.REMOVED }
        assertEquals(listOf("b", "c"), removed.lines)
        assertFalse(removed.chosen)
        // The deleter was MINE; THEIRS still holds the lines.
        assertEquals(TextPieces.Side.MINE, removed.removedBy)
        assertEquals(TextPieces.Side.THEIRS, removed.side)
        val added = p.single { it.kind == TextPieces.Kind.ADDED }
        assertEquals(listOf("e"), added.lines)
        assertEquals(TextPieces.Side.THEIRS, added.side)
        assertTrue(added.chosen)
    }

    @Test
    fun `untouched defaults ARE the automatic merge`() {
        val mine = doc("a", "d", "mine-new")
        val theirs = doc("a", "b", "c", "d", "theirs-new")
        val p = TextPieces.threeWay(base, mine, theirs)
        assertEquals(TextMerge.merge(base, mine, theirs).merged, TextPieces.apply(p))
    }

    @Test
    fun `each side can still be reconstructed exactly`() {
        val mine = doc("a", "d", "mine-new")
        val theirs = doc("a", "b", "c", "d", "theirs-new")
        val p = TextPieces.threeWay(base, mine, theirs)
        assertEquals(mine, TextPieces.apply(TextPieces.keepOnly(p, TextPieces.Side.MINE)))
        assertEquals(theirs, TextPieces.apply(TextPieces.keepOnly(p, TextPieces.Side.THEIRS)))
    }

    @Test
    fun `everything restores the deletion, merged drops it again`() {
        val p = TextPieces.threeWay(base, mine = doc("a", "d"), theirs = base)
        assertEquals(doc("a", "d"), TextPieces.apply(p))
        assertEquals(base, TextPieces.apply(TextPieces.keepEverything(p)))
        assertEquals(doc("a", "d"), TextPieces.apply(TextPieces.keepMerged(TextPieces.keepEverything(p))))
    }

    @Test
    fun `a conflict keeps both readings, marked as such`() {
        val p = TextPieces.threeWay(base, doc("a", "B!", "c", "d"), doc("a", "B?", "c", "d"))
        val clash = p.filter { it.kind == TextPieces.Kind.CONFLICT }
        assertEquals(2, clash.size)
        assertTrue(clash.all { it.chosen })
        assertEquals(1, TextPieces.summarize(p).conflicts)
    }

    @Test
    fun `the summary says what the other version does in words`() {
        val p = TextPieces.threeWay(base, mine = base, theirs = doc("a", "d", "e", "f"))
        val s = TextPieces.summarize(p)
        assertEquals(2, s.theirsAdded)
        assertEquals(2, s.theirsRemoved)
        assertEquals(0, s.conflicts)
        assertEquals("adds 2 lines and removes 2 lines", TextPieces.describeTheirs(s))
    }

    @Test
    fun `no base falls back to the two-way split`() {
        val p = TextPieces.best(null, "a\nb", "a\nc")
        assertTrue(p.all { it.kind != TextPieces.Kind.REMOVED })
        assertTrue(p.filter { it.side != TextPieces.Side.BOTH }.all { it.chosen })
    }
}

/** The per-hunk rulings: tick applies a change, cross rejects it, editing
 *  in place is allowed first, and a review is done when nothing waits. */
class TextPiecesRulingTest {
    private fun doc(vararg lines: String) = lines.joinToString("\n")
    private val base = doc("a", "b", "c")
    private val pieces = TextPieces.threeWay(base, mine = doc("a", "c", "d"), theirs = base)

    @Test fun `agreed text never waits, changes do`() {
        assertEquals(2, TextPieces.unresolvedCount(pieces))
        assertTrue(pieces.filter { it.side == TextPieces.Side.BOTH }.all { it.resolved })
    }

    @Test fun `accepting a removal drops the lines, rejecting it restores them`() {
        val i = pieces.indexOfFirst { it.kind == TextPieces.Kind.REMOVED }
        assertEquals(doc("a", "c", "d"), TextPieces.apply(TextPieces.accept(pieces, i)))
        assertEquals(doc("a", "b", "c", "d"), TextPieces.apply(TextPieces.reject(pieces, i)))
        assertTrue(TextPieces.accept(pieces, i)[i].resolved)
    }

    @Test fun `accepting an addition keeps it, rejecting drops it`() {
        val i = pieces.indexOfFirst { it.kind == TextPieces.Kind.ADDED }
        assertEquals(doc("a", "c", "d"), TextPieces.apply(TextPieces.accept(pieces, i)))
        assertEquals(doc("a", "c"), TextPieces.apply(TextPieces.reject(pieces, i)))
    }

    @Test fun `both readings of a conflict can be accepted`() {
        val p = TextPieces.threeWay(base, doc("a", "B!", "c"), doc("a", "B?", "c"))
        var r = p
        p.forEachIndexed { i, x -> if (x.kind == TextPieces.Kind.CONFLICT) r = TextPieces.accept(r, i) }
        assertEquals(doc("a", "B!", "B?", "c"), TextPieces.apply(r))
        assertEquals(0, TextPieces.unresolvedCount(r))
    }

    @Test fun `a line can be edited in place then accepted`() {
        val p = TextPieces.threeWay(base, doc("a", "B!", "c"), doc("a", "B?", "c"))
        val i = p.indexOfFirst { it.kind == TextPieces.Kind.CONFLICT }
        var r = TextPieces.edit(p, i, "B, settled")
        r = TextPieces.accept(r, i)
        r = TextPieces.reject(r, i + 1)
        assertEquals(doc("a", "B, settled", "c"), TextPieces.apply(r))
    }

    @Test fun `whole-note answers rule on everything`() {
        assertEquals(0, TextPieces.unresolvedCount(TextPieces.keepMerged(pieces)))
        assertEquals(0, TextPieces.unresolvedCount(TextPieces.keepOnly(pieces, TextPieces.Side.THEIRS)))
    }

    @Test fun `two versions of a very long note are split without a table of the whole note`() {
        // 30 000 lines each: lines x lines would be 900 million cells (3.6 GB)
        val mine = (1..30_000).map { "line $it" }.toMutableList().also { it[15_000] = "mine here" }
        val theirs = (1..30_000).map { "line $it" }.toMutableList().also { it[15_000] = "theirs here"; it += "one more" }
        val pieces = TextPieces.of(mine.joinToString("\n"), theirs.joinToString("\n"))
        assertEquals(mine.joinToString("\n"), TextPieces.apply(TextPieces.keepOnly(pieces, TextPieces.Side.MINE)))
        assertEquals(theirs.joinToString("\n"), TextPieces.apply(TextPieces.keepOnly(pieces, TextPieces.Side.THEIRS)))
        // what differs is itself too long to compare line by line here: shown as each side's whole, nothing lost
        assertEquals(2, TextPieces.decisionCount(pieces))
    }
}
