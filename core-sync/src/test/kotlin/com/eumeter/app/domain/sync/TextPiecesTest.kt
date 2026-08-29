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
