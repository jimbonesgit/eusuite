package com.eumeter.app.domain.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The ancestry side of merge-on-arrival: picking the right base, and
 * knowing when a merge has already happened so it does not repeat.
 */
class MergeOnArrivalTest {

    private fun v(uid: String, stamp: Long, vararg parents: String) =
        VersionGraph.V(uid, parents.toList(), stamp, "w")

    /** The shape after two devices edit concurrently: both children of one
     *  base. The base is what a three-way merge needs. */
    @Test
    fun `common ancestor of two forks is the version they share`() {
        val versions = listOf(
            v("base", 1),
            v("mine", 2, "base"),
            v("theirs", 3, "base"),
        )
        assertEquals("base", VersionGraph.commonAncestor(versions, "mine", "theirs"))
    }

    /** Deeper chains: the NEAREST shared version, not just any. */
    @Test
    fun `nearest common ancestor wins over an older one`() {
        val versions = listOf(
            v("root", 1),
            v("shared", 2, "root"),
            v("mine", 3, "shared"),
            v("theirs", 4, "shared"),
        )
        assertEquals("shared", VersionGraph.commonAncestor(versions, "mine", "theirs"))
    }

    /** Legacy rows predating parent tracking share no ancestry — with no
     *  base there is nothing to merge from, so both must be shown. */
    @Test
    fun `no shared ancestry yields no base`() {
        val versions = listOf(v("a", 1), v("b", 2))
        assertNull(VersionGraph.commonAncestor(versions, "a", "b"))
    }

    /** After a merge lists both tips as parents, the fork is resolved: the
     *  merge pass must not fire again on the same note. */
    @Test
    fun `a merge node resolves the fork`() {
        val forked = listOf(
            v("base", 1),
            v("mine", 2, "base"),
            v("theirs", 3, "base"),
        )
        assertTrue(VersionGraph.analyze(forked).buriedTipUids.isNotEmpty())

        val afterMerge = forked + v("merged", 4, "mine", "theirs")
        val analysis = VersionGraph.analyze(afterMerge)
        assertEquals("merged", analysis.currentUid)
        assertTrue(
            "both tips are ancestors now, so nothing is buried",
            analysis.buriedTipUids.isEmpty(),
        )
    }

    /** End to end: fork, merge cleanly, and the result descends from both. */
    @Test
    fun `merge on arrival produces a version descending from both sides`() {
        val base = "alpha\nbeta\ngamma\ndelta"
        val mine = "alpha\ngamma\ndelta\nmine-new"
        val theirs = "alpha\nbeta\ngamma\ntheirs-new"
        val result = TextMerge.merge(base, mine, theirs)
        assertTrue(result.clean)

        val versions = listOf(
            v("base", 1),
            v("mine", 2, "base"),
            v("theirs", 3, "base"),
            v("merged", 4, "mine", "theirs"),
        )
        val analysis = VersionGraph.analyze(versions)
        assertEquals("merged", analysis.currentUid)
        assertTrue(analysis.buriedTipUids.isEmpty())
        assertNotNull(VersionGraph.commonAncestor(versions, "mine", "theirs"))
    }
}
