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

/**
 * 2026-09-21: one device deleted the end of a note, the other typed new
 * lines below it. Nothing contradicted, yet the person was shown a
 * "conflict" over a blank line nobody wrote — and a picker that called the
 * deletion "only on this device". These pin the merge and its hunks.
 */
class TextMergeDeletionVsAppendTest {

    private fun doc(vararg lines: String) = lines.joinToString("\n")

    @Test
    fun `deleting the tail (newline included) while the other appends is clean`() {
        // Base ends with a newline: its last line is blank.
        val base = "a\nb\nc\n"
        val deleter = "a"                  // removed b, c and the trailing newline
        val adder = "a\nb\nc\nd\ne"        // typed after the last line
        val r = TextMerge.merge(base, deleter, adder)
        assertTrue("should be clean, got ${r.conflicts} conflict(s): ${r.merged}", r.clean)
        assertEquals(doc("a", "d", "e"), r.merged)
    }

    @Test
    fun `the same, seen from the other device`() {
        val base = "a\nb\nc\n"
        val r = TextMerge.merge(base, mine = "a\nb\nc\nd\ne", theirs = "a")
        assertTrue(r.clean)
        assertEquals(doc("a", "d", "e"), r.merged)
    }

    @Test
    fun `two people typing into the same empty line both survive`() {
        val base = doc("title", "", "end")
        val r = TextMerge.merge(base, doc("title", "anna", "end"), doc("title", "ben", "end"))
        assertTrue(r.clean)
        assertEquals(doc("title", "anna", "ben", "end"), r.merged)
    }

    @Test
    fun `a blank line rewritten on one side alone still just becomes the new text`() {
        val base = doc("x", "", "y")
        val r = TextMerge.merge(base, doc("x", "filled", "y"), base)
        assertTrue(r.clean)
        assertEquals(doc("x", "filled", "y"), r.merged)
    }

    @Test
    fun `hunks label a deletion as removed and an addition as added`() {
        val base = doc("a", "b", "c")
        val hunks = TextMerge.hunks(base, mine = doc("a"), theirs = doc("a", "b", "c", "d"))
        assertEquals(
            listOf(
                TextMerge.Hunk.Same(listOf("a")),
                TextMerge.Hunk.Removed(TextMerge.Who.MINE, listOf("b", "c")),
                TextMerge.Hunk.Added(TextMerge.Who.THEIRS, listOf("d")),
            ),
            hunks,
        )
    }

    @Test
    fun `a rewritten paragraph is two blocks, not a zip`() {
        val base = doc("k", "p1", "p2", "p3", "k2")
        val hunks = TextMerge.hunks(base, mine = doc("k", "q1", "q2", "q3", "k2"), theirs = base)
        assertEquals(
            listOf(
                TextMerge.Hunk.Same(listOf("k")),
                TextMerge.Hunk.Removed(TextMerge.Who.MINE, listOf("p1", "p2", "p3")),
                TextMerge.Hunk.Added(TextMerge.Who.MINE, listOf("q1", "q2", "q3")),
                TextMerge.Hunk.Same(listOf("k2")),
            ),
            hunks,
        )
    }

    @Test
    fun `adjacent conflicting lines are one conflict`() {
        val base = doc("a", "b", "c")
        val r = TextMerge.merge(base, doc("a1", "b1", "c"), doc("a2", "b2", "c"))
        assertEquals(1, r.conflicts)
        val h = TextMerge.hunks(base, doc("a1", "b1", "c"), doc("a2", "b2", "c"))
        assertEquals(
            TextMerge.Hunk.Conflict(listOf("a", "b"), listOf("a1", "b1"), listOf("a2", "b2")),
            h.first(),
        )
    }

    // ── a long note: the comparison is only as big as what differs (2026-12-13) ──

    @Test fun `a very long note edited in two places merges without a table of the whole note`() {
        val base = (0 until 12_000).map { "line $it" }
        // mine: a line changed near the top and one added; theirs: a line changed near the end
        val mine = base.toMutableList().also { it[3] = "line 3, mine"; it.add(10, "added by me") }
        val theirs = base.toMutableList().also { it[11_990] = "line 11990, theirs" }
        val r = TextMerge.merge(base.joinToString("\n"), mine.joinToString("\n"), theirs.joinToString("\n"))
        assertTrue(r.clean)
        val want = base.toMutableList().also { it[3] = "line 3, mine"; it[11_990] = "line 11990, theirs"; it.add(10, "added by me") }
        assertEquals(want.joinToString("\n"), r.merged)
    }

    @Test fun `a long note whose two versions share nothing in the middle asks the person instead of dying`() {
        val base = (0 until 3_200).map { "b$it" }
        val mine = listOf("top") + (0 until 3_200).map { "m$it" } + listOf("end")
        val theirs = listOf("top") + (0 until 3_200).map { "t$it" } + listOf("end")
        val r = TextMerge.merge((listOf("top") + base + listOf("end")).joinToString("\n"), mine.joinToString("\n"), theirs.joinToString("\n"))
        assertTrue(!r.clean)                                   // nothing decided for the person
        assertTrue(r.merged.contains("m17") && r.merged.contains("t17"))   // and nothing of either version lost
        assertTrue(r.merged.startsWith("top") && r.merged.endsWith("end"))
    }
}
