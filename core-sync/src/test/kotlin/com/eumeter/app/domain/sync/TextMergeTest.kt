package com.eumeter.app.domain.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The cases Jim named: added lines merge, deleted lines merge, and only
 * genuinely contradictory edits reach the user.
 */
class TextMergeTest {

    private fun doc(vararg lines: String) = lines.joinToString("\n")

    /** THE headline case: each device adds a line and deletes a different
     *  one. Nothing contradicts, so nothing should be asked. */
    @Test
    fun `each side adds one line and deletes a different one`() {
        val base = doc("alpha", "beta", "gamma", "delta")
        val mine = doc("alpha", "gamma", "delta", "mine-new")   // deleted beta
        val theirs = doc("alpha", "beta", "gamma", "theirs-new") // deleted delta
        val r = TextMerge.merge(base, mine, theirs)
        assertTrue("should merge cleanly, got ${r.conflicts} conflict(s)", r.clean)
        val lines = r.merged.lines()
        assertFalse("beta was deleted by one side", lines.contains("beta"))
        assertFalse("delta was deleted by the other", lines.contains("delta"))
        assertTrue(lines.contains("mine-new"))
        assertTrue(lines.contains("theirs-new"))
        assertTrue(lines.contains("alpha"))
        assertTrue(lines.contains("gamma"))
    }

    @Test
    fun `additions from both sides are kept`() {
        val base = doc("one", "two")
        val mine = doc("one", "mine", "two")
        val theirs = doc("one", "two", "theirs")
        val r = TextMerge.merge(base, mine, theirs)
        assertTrue(r.clean)
        assertTrue(r.merged.lines().containsAll(listOf("one", "mine", "two", "theirs")))
    }

    @Test
    fun `a deletion on one side is applied`() {
        val base = doc("keep", "drop", "keep2")
        val mine = doc("keep", "keep2")
        val r = TextMerge.merge(base, mine, base)
        assertTrue(r.clean)
        assertEquals(doc("keep", "keep2"), r.merged)
    }

    @Test
    fun `an edit on one side wins when the other left it alone`() {
        val base = doc("title", "body")
        val mine = doc("title", "body edited")
        val r = TextMerge.merge(base, mine, base)
        assertTrue(r.clean)
        assertEquals(doc("title", "body edited"), r.merged)
    }

    /** The same edit made on both devices is agreement, not a conflict. */
    @Test
    fun `identical edits on both sides do not conflict`() {
        val base = doc("a", "b")
        val same = doc("a", "b changed")
        val r = TextMerge.merge(base, same, same)
        assertTrue(r.clean)
        assertEquals(same, r.merged)
    }

    /** ...and an identical ADDITION is not duplicated. */
    @Test
    fun `identical additions are not doubled`() {
        val base = doc("a")
        val same = doc("a", "added")
        val r = TextMerge.merge(base, same, same)
        assertTrue(r.clean)
        assertEquals(same, r.merged)
    }

    /** The case that genuinely needs a person: same line, different rewrites. */
    @Test
    fun `the same line changed differently is a conflict`() {
        val base = doc("intro", "the claim", "outro")
        val mine = doc("intro", "the claim, my way", "outro")
        val theirs = doc("intro", "the claim, their way", "outro")
        val r = TextMerge.merge(base, mine, theirs)
        assertEquals(1, r.conflicts)
        assertTrue(r.merged.contains(TextMerge.MINE_START))
        assertTrue(r.merged.contains(TextMerge.SEPARATOR))
        assertTrue(r.merged.contains(TextMerge.THEIRS_END))
        // BOTH texts survive inside the markers — nothing is lost.
        assertTrue(r.merged.contains("the claim, my way"))
        assertTrue(r.merged.contains("the claim, their way"))
        // Untouched lines stay outside the conflict.
        assertTrue(r.merged.lines().contains("intro"))
        assertTrue(r.merged.lines().contains("outro"))
    }

    /** Edited on one side, deleted on the other — also a real conflict, and
     *  the edit must not be silently discarded by the deletion. */
    @Test
    fun `edit versus delete is a conflict that preserves the edit`() {
        val base = doc("a", "contested", "b")
        val mine = doc("a", "contested but improved", "b")
        val theirs = doc("a", "b")
        val r = TextMerge.merge(base, mine, theirs)
        assertEquals(1, r.conflicts)
        assertTrue(r.merged.contains("contested but improved"))
    }

    @Test
    fun `unrelated edits far apart both apply`() {
        val base = doc("1", "2", "3", "4", "5", "6")
        val mine = doc("1 edited", "2", "3", "4", "5", "6")
        val theirs = doc("1", "2", "3", "4", "5", "6 edited")
        val r = TextMerge.merge(base, mine, theirs)
        assertTrue(r.clean)
        assertEquals(doc("1 edited", "2", "3", "4", "5", "6 edited"), r.merged)
    }

    @Test
    fun `no changes at all returns the base`() {
        val base = doc("x", "y")
        val r = TextMerge.merge(base, base, base)
        assertTrue(r.clean)
        assertEquals(base, r.merged)
    }

    @Test
    fun `one side empty keeps the other side's work`() {
        val base = doc("a", "b")
        val r = TextMerge.merge(base, "", base)
        assertTrue(r.clean)
        assertEquals("", r.merged.trim())
    }

    // ── The append cases Jim pinned down explicitly ────────────────────

    @Test
    fun `both appending below the same last line keeps both sets, mine first`() {
        val base = "one\ntwo"
        val r = TextMerge.merge(
            base = base,
            mine = "one\ntwo\nmine A\nmine B",
            theirs = "one\ntwo\ntheirs A",
        )
        assertTrue(r.clean)
        assertEquals("one\ntwo\nmine A\nmine B\ntheirs A", r.merged)
    }

    @Test
    fun `two people writing the first lines of an empty note both survive`() {
        val r = TextMerge.merge(
            base = "",
            mine = "anna's opening\nanna's second",
            theirs = "ben's opening",
        )
        assertTrue(r.clean)
        assertEquals("anna's opening\nanna's second\nben's opening", r.merged)
    }

    /** Both devices call merge with the SAME mine/theirs assignment (the
     *  graph's deterministic current/fork), so the concatenation order —
     *  and therefore the merged text — is identical everywhere. This pins
     *  that the order is stable, not incidental. */
    @Test
    fun `concatenation order is stable across repeated merges`() {
        val a = TextMerge.merge("x", "x\np", "x\nq").merged
        val b = TextMerge.merge("x", "x\np", "x\nq").merged
        assertEquals(a, b)
        assertEquals("x\np\nq", a)
    }

    @Test
    fun `appending never deletes anything on either side`() {
        val base = "keep me\nand me"
        val r = TextMerge.merge(
            base = base,
            mine = "keep me\nand me\nnew from mine",
            theirs = "keep me\nand me\nnew from theirs",
        )
        assertTrue(r.clean)
        assertTrue(r.merged.contains("keep me"))
        assertTrue(r.merged.contains("and me"))
        assertTrue(r.merged.contains("new from mine"))
        assertTrue(r.merged.contains("new from theirs"))
    }
}
