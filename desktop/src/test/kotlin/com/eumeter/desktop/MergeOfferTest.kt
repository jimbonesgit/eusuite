package com.eumeter.desktop

import com.eumeter.app.domain.sync.TextMerge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The mid-edit merge offer rests on one promise (Jim): folding in a
 * version that arrived while you were typing must NEVER lose what you typed.
 * These pin the three-way engine's answers for the cases the banner shows —
 * "fits alongside" when the other side's lines land elsewhere, "touches
 * your lines" when the same lines moved on both sides — using the exact
 * base/mine/theirs the editor passes.
 */
class MergeOfferTest {

    private val base = "one\ntwo\nthree"

    @Test
    fun `their new line elsewhere fits alongside my edit — nothing of mine lost`() {
        val mine = "one\ntwo edited by me\nthree"
        val theirs = "one\ntwo\nthree\nfour from phone"
        val r = TextMerge.merge(base = base, mine = mine, theirs = theirs)
        assertTrue("non-overlapping changes merge cleanly", r.clean)
        assertTrue(r.merged.contains("two edited by me"))
        assertTrue(r.merged.contains("four from phone"))
    }

    @Test
    fun `their new line at the top fits alongside my addition at the bottom`() {
        val mine = "one\ntwo\nthree\nmy new closing line"
        val theirs = "phone's new opening line\none\ntwo\nthree"
        val r = TextMerge.merge(base = base, mine = mine, theirs = theirs)
        assertTrue(r.clean)
        assertEquals(
            "phone's new opening line\none\ntwo\nthree\nmy new closing line",
            r.merged,
        )
    }

    @Test
    fun `the same line changed on both sides is flagged, not silently chosen`() {
        val mine = "one\ntwo (mine)\nthree"
        val theirs = "one\ntwo (phone)\nthree"
        val r = TextMerge.merge(base = base, mine = mine, theirs = theirs)
        assertFalse("overlapping edits need a person", r.clean)
    }

    @Test
    fun `their deletion of a shared line never removes my new text`() {
        // They removed "two" (a line both had); I added a line. Their
        // deletion applies only to the SHARED line — my addition survives.
        val mine = "one\ntwo\nthree\nmy addition"
        val theirs = "one\nthree"
        val r = TextMerge.merge(base = base, mine = mine, theirs = theirs)
        assertTrue(r.clean)
        assertTrue(r.merged.contains("my addition"))
        assertFalse(r.merged.contains("two"))
    }

    @Test
    fun `an unchanged incoming version is a no-op merge`() {
        val mine = "one\ntwo\nthree\nmine"
        val r = TextMerge.merge(base = base, mine = mine, theirs = base)
        assertTrue(r.clean)
        assertEquals(mine, r.merged)
    }
}
