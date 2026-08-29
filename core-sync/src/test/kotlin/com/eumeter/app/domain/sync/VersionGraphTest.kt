package com.eumeter.app.domain.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionGraphTest {

    private fun v(uid: String, stamp: Long, vararg parents: String) =
        VersionGraph.V(uid, parents.toList(), stamp, "w")

    @Test
    fun `linear chain has no forks`() {
        val a = VersionGraph.analyze(listOf(v("a", 1), v("b", 2, "a"), v("c", 3, "b")))
        assertEquals("c", a.currentUid)
        assertTrue(a.buriedTipUids.isEmpty())
    }

    @Test
    fun `two children of one parent - the older tip is buried`() {
        val a = VersionGraph.analyze(listOf(v("a", 1), v("mine", 3, "a"), v("theirs", 2, "a")))
        assertEquals("mine", a.currentUid)
        assertEquals(listOf("theirs"), a.buriedTipUids)
    }

    @Test
    fun `only the tip of a buried branch is reported, not its inner nodes`() {
        val a = VersionGraph.analyze(
            listOf(v("a", 1), v("mine", 5, "a"), v("b1", 2, "a"), v("b2", 3, "b1")),
        )
        assertEquals(listOf("b2"), a.buriedTipUids)
    }

    @Test
    fun `a merge node resolves the fork`() {
        val a = VersionGraph.analyze(
            listOf(
                v("a", 1), v("mine", 3, "a"), v("theirs", 2, "a"),
                v("merged", 4, "mine", "theirs"),
            ),
        )
        assertEquals("merged", a.currentUid)
        assertTrue(a.buriedTipUids.isEmpty())
    }

    @Test
    fun `legacy parentless versions never flag`() {
        // History from before the feature: no parents anywhere.
        val a = VersionGraph.analyze(listOf(v("old1", 1), v("old2", 2), v("old3", 3)))
        assertEquals("old3", a.currentUid)
        assertTrue(a.buriedTipUids.isEmpty())
    }

    @Test
    fun `several buried branches all surface, newest first`() {
        val a = VersionGraph.analyze(
            listOf(v("a", 1), v("cur", 9, "a"), v("f1", 2, "a"), v("f2", 5, "a")),
        )
        assertEquals(listOf("f2", "f1"), a.buriedTipUids)
    }

    @Test
    fun `empty history`() {
        val a = VersionGraph.analyze(emptyList())
        assertNull(a.currentUid)
        assertTrue(a.buriedTipUids.isEmpty())
    }

    @Test
    fun `parents csv round-trip`() {
        assertEquals(listOf("a", "b"), VersionGraph.parentsOf(VersionGraph.parentsCsv(listOf("a", "b", "a"))?.let { "$it" }))
        assertNull(VersionGraph.parentsCsv(emptyList()))
        assertTrue(VersionGraph.parentsOf(null).isEmpty())
        assertTrue(VersionGraph.parentsOf(" , ").isEmpty())
    }

    @Test
    fun `two versions saved in the same millisecond resolve the same way everywhere`() {
        // The stamp is a wall-clock millisecond, so two devices saving at
        // once TIE. Without a tie-break the winner was whichever came first
        // in the list — i.e. list order, which differs per device. Both
        // sides then showed a different version as current, which is exactly
        // what this analysis exists to prevent.
        val a = VersionGraph.V(uid = "aaaa", parents = listOf("root"), stamp = 100L, writerId = "w1")
        val b = VersionGraph.V(uid = "bbbb", parents = listOf("root"), stamp = 100L, writerId = "w2")
        val root = VersionGraph.V(uid = "root", parents = emptyList(), stamp = 50L, writerId = "w1")

        val oneOrder = VersionGraph.analyze(listOf(root, a, b))
        val otherOrder = VersionGraph.analyze(listOf(root, b, a))

        assertEquals(oneOrder.currentUid, otherOrder.currentUid)
        assertEquals(oneOrder.buriedTipUids, otherOrder.buriedTipUids)
    }

}
