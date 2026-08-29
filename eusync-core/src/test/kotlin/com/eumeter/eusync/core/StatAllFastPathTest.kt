package com.eumeter.eusync.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The fast path's cost and its fragility, both pinned.
 *
 * SAF resolves a path by re-listing every directory on the way down, so
 * asking for one file's metadata is a walk in itself. The signature used to
 * ask once PER FILE, making the "cheap" check cost O(files x depth) IPC
 * round trips — more than the full sync it exists to skip — and a single
 * unresolvable file discarded the whole signature, so the skip never fired
 * again. [LocalTree.statAll] exists so a tree can answer from one listing.
 */
class StatAllFastPathTest {

    /** A tree that behaves like SAF: per-path lookups are expensive, and
     *  one file cannot be resolved individually at all. */
    private class SafLikeTree(
        private val contents: MutableMap<String, ByteArray>,
        /** Resolving this path one-by-one fails, as a real provider can. */
        private val unresolvable: String? = null,
    ) : LocalTree {
        var perFileStatCalls = 0
        var walks = 0

        override fun files(): Set<String> { walks++; return contents.keys.toSet() }
        override fun read(relpath: String) = contents[relpath]
        override fun write(relpath: String, bytes: ByteArray) { contents[relpath] = bytes }
        override fun delete(relpath: String) { contents.remove(relpath) }
        override fun siblingNames(relpath: String) = contents.keys.toSet()

        override fun stat(relpath: String): String? {
            perFileStatCalls++
            if (relpath == unresolvable) return null
            return contents[relpath]?.let { "${it.size}:1000" }
        }

        override fun statAll(): Map<String, String>? {
            walks++
            return contents.mapValues { (_, v) -> "${v.size}:1000" }
        }
    }

    private fun endpoint() = PersistedFastPathTest.MemEndpointForPersist()

    @Test
    fun `signature comes from one walk, never per-file lookups`() {
        val contents = mutableMapOf(
            "a.md" to "one".toByteArray(),
            "deep/b.md" to "two".toByteArray(),
            "deep/deeper/c.md" to "three".toByteArray(),
        )
        val tree = SafLikeTree(contents)
        val state = mutableMapOf<String, FileState>()

        MirrorSync(tree, endpoint()).sync(state)

        assertEquals(
            "the unchanged-check must not resolve files one at a time",
            0, tree.perFileStatCalls,
        )
    }

    @Test
    fun `one unresolvable file does not disable the fast path`() {
        // Before statAll(), stat() returning null for a single file made
        // localSignature() return null — so no signature was ever stored and
        // every launch walked the whole mirror.
        val contents = mutableMapOf(
            "a.md" to "one".toByteArray(),
            "odd.md" to "two".toByteArray(),
        )
        val tree = SafLikeTree(contents, unresolvable = "odd.md")
        val state = mutableMapOf<String, FileState>()
        // ONE endpoint across both runs, as a real room has: the skip also
        // requires the remote root to look unchanged.
        val remote = endpoint()

        val first = MirrorSync(tree, remote).sync(state)
        assertTrue("first run walks", !first.skipped)
        assertTrue(
            "a signature must still be produced",
            first.signature != null,
        )

        val second = MirrorSync(
            SafLikeTree(contents, unresolvable = "odd.md"), remote,
        ).sync(state, priorSignature = first.signature)
        assertTrue("second run must skip — nothing changed", second.skipped)
    }

    @Test
    fun `a real local change still defeats the skip`() {
        val contents = mutableMapOf("a.md" to "one".toByteArray())
        val state = mutableMapOf<String, FileState>()
        val remote = endpoint()
        val first = MirrorSync(SafLikeTree(contents), remote).sync(state)

        // Different size => different metadata => signature moves.
        contents["a.md"] = "one plus more".toByteArray()

        val second = MirrorSync(SafLikeTree(contents), remote)
            .sync(state, priorSignature = first.signature)
        assertTrue("a changed file must NOT be skipped", !second.skipped)
    }
}
