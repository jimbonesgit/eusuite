package com.eumeter.eusync.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A SYNC SHOULD COST WHAT CHANGED, NOT WHAT EXISTS.
 *
 * The old walk opened and hashed EVERY file on every run, so a sync of a
 * thousand-file record cost the same whether one note had changed or none
 * had — and on SAF every one of those reads is an IPC round trip. The
 * "fast path" was a separate all-or-nothing skip bolted on top: it fired
 * only when literally nothing had changed anywhere, which is why in
 * practice almost every run was a full one.
 *
 * The agreement now records each file's size+mtime, so an unchanged file is
 * recognised from the directory listing alone and never opened.
 */
class IncrementalWalkTest {

    /** Counts what the sync actually touched. */
    private class CountingTree(
        private val contents: MutableMap<String, ByteArray>,
        private val mtimes: MutableMap<String, Long> = mutableMapOf(),
    ) : LocalTree {
        val reads = mutableListOf<String>()

        init { contents.keys.forEach { mtimes.putIfAbsent(it, 1000L) } }

        override fun files() = contents.keys.toSet()
        override fun read(relpath: String): ByteArray? {
            reads += relpath
            return contents[relpath]
        }
        override fun write(relpath: String, bytes: ByteArray) {
            contents[relpath] = bytes
            mtimes[relpath] = (mtimes[relpath] ?: 1000L) + 1000L
        }
        override fun delete(relpath: String) { contents.remove(relpath); mtimes.remove(relpath) }
        override fun siblingNames(relpath: String) = contents.keys.toSet()
        override fun stat(relpath: String): String? =
            contents[relpath]?.let { "${it.size}:${mtimes[relpath]}" }
        override fun statAll(): Map<String, String> =
            contents.mapValues { (k, v) -> "${v.size}:${mtimes[k]}" }

        /** Edit a file the way a person would: new bytes, new mtime. */
        fun edit(path: String, text: String) {
            contents[path] = text.toByteArray()
            mtimes[path] = (mtimes[path] ?: 1000L) + 5000L
        }
    }

    private fun endpoint() = PersistedFastPathTest.MemEndpointForPersist()

    private fun roundTrip(state: Map<String, FileState>): MutableMap<String, FileState> {
        val o = JSONObject()
        state.forEach { (p, v) ->
            o.put(
                p,
                JSONObject().put("ref", v.ref).put("remoteSig", v.remoteSig)
                    .put("localMd5", v.localMd5).put("localStat", v.localStat).put("statAt", v.statAt),
            )
        }
        val back = JSONObject(o.toString())
        val out = mutableMapOf<String, FileState>()
        back.keys().forEach { k ->
            val e = back.optJSONObject(k) ?: return@forEach
            out[k] = FileState(
                e.optString("ref"), e.optString("remoteSig"),
                e.optString("localMd5"), e.optString("localStat"), e.optLong("statAt", 0L),
            )
        }
        return out
    }

    @Test
    fun `a second run reads nothing when nothing changed`() {
        val tree = CountingTree(
            mutableMapOf(
                "a.md" to "one".toByteArray(),
                "notes/b.md" to "two".toByteArray(),
                "notes/c.md" to "three".toByteArray(),
            ),
        )
        val remote = endpoint()
        var state = mutableMapOf<String, FileState>()

        MirrorSync(tree, remote).sync(state)
        state = roundTrip(state)

        tree.reads.clear()
        MirrorSync(tree, remote).sync(state)
        assertEquals(
            "an unchanged file must never be opened: ${tree.reads}",
            emptyList<String>(), tree.reads,
        )
    }

    @Test
    fun `only the edited file is read`() {
        // THE POINT: cost tracks changes, not folder size.
        val tree = CountingTree(
            mutableMapOf(
                "a.md" to "one".toByteArray(),
                "notes/b.md" to "two".toByteArray(),
                "notes/c.md" to "three".toByteArray(),
                "notes/d.md" to "four".toByteArray(),
            ),
        )
        val remote = endpoint()
        var state = mutableMapOf<String, FileState>()
        MirrorSync(tree, remote).sync(state)
        state = roundTrip(state)

        tree.edit("notes/c.md", "three, revised")
        tree.reads.clear()
        val r = MirrorSync(tree, remote).sync(state)

        assertEquals("only the edited file", listOf("notes/c.md"), tree.reads.distinct())
        assertEquals("and it is carried", 1, r.pushed)
        assertEquals("notes/c.md", r.pushedPaths.single())
    }

    @Test
    fun `the edit actually reaches the server`() {
        val tree = CountingTree(mutableMapOf("a.md" to "before".toByteArray()))
        val remote = endpoint()
        var state = mutableMapOf<String, FileState>()
        MirrorSync(tree, remote).sync(state)
        state = roundTrip(state)

        tree.edit("a.md", "after")
        MirrorSync(tree, remote).sync(state)
        assertEquals("after", String(remote.files["a.md"]!!))
    }

    @Test
    fun `a file written by the sync is read once more, then never`() {
        // Pulling writes the file, so its stat moves and the agreement
        // cannot claim the PRE-write value — it re-stats after writing and
        // records that.
        //
        // It used to record no stat at all, and nothing ever filled the
        // blank in: a whole imported cabinet pulled in one go was re-read
        // and re-hashed by every later full walk. Then it recorded the stat
        // and believed it at once, which is not safe either (StatTrust):
        // another program may write the file again between our write and
        // our stat, or within the same tick, and that change was never
        // seen. So: the next walk reads it ONCE, finds it the agreed one,
        // and from then on its size and time are believed.
        val tree = CountingTree(mutableMapOf())
        val remote = endpoint()
        remote.files["pulled.md"] = "from the server".toByteArray()

        var state = mutableMapOf<String, FileState>()
        MirrorSync(tree, remote).sync(state)
        state = roundTrip(state)

        tree.reads.clear()
        val second = MirrorSync(tree, remote).sync(state)
        assertEquals("read once more: ${tree.reads}", listOf("pulled.md"), tree.reads)
        assertEquals("and nothing moves for it", 0, second.pushed + second.pulled + second.conflicts)
        state = roundTrip(state)

        tree.reads.clear()
        MirrorSync(tree, remote).sync(state)
        assertEquals(
            "then a pulled file is not re-read at all: ${tree.reads}",
            emptyList<String>(), tree.reads,
        )
    }

    @Test
    fun `state written before this feature still syncs correctly`() {
        // Upgrade path: agreements with no recorded stat simply fall back
        // to reading, which is exactly the old behaviour.
        val tree = CountingTree(mutableMapOf("a.md" to "one".toByteArray()))
        val remote = endpoint()
        var state = mutableMapOf<String, FileState>()
        MirrorSync(tree, remote).sync(state)

        // Strip the stat, as an older build would have stored it.
        state = state.mapValues { (_, v) -> v.copy(localStat = "") }.toMutableMap()

        tree.reads.clear()
        val r = MirrorSync(tree, remote).sync(state)
        assertTrue("must read when it cannot tell", tree.reads.isNotEmpty())
        assertEquals("and must not invent work", 0, r.pushed + r.pulled + r.conflicts)
    }

    @Test
    fun `a same-size edit is still caught, because mtime moved`() {
        val tree = CountingTree(mutableMapOf("a.md" to "aaaa".toByteArray()))
        val remote = endpoint()
        var state = mutableMapOf<String, FileState>()
        MirrorSync(tree, remote).sync(state)
        state = roundTrip(state)

        tree.edit("a.md", "bbbb") // same length, new mtime
        val r = MirrorSync(tree, remote).sync(state)
        assertEquals(1, r.pushed)
        assertEquals("bbbb", String(remote.files["a.md"]!!))
    }

    @Test
    fun `a deleted local file is still noticed without reading anything`() {
        val tree = CountingTree(
            mutableMapOf("a.md" to "one".toByteArray(), "b.md" to "two".toByteArray()),
        )
        val remote = endpoint()
        var state = mutableMapOf<String, FileState>()
        MirrorSync(tree, remote).sync(state)
        state = roundTrip(state)

        tree.delete("b.md")
        val r = MirrorSync(tree, remote).sync(state)
        assertEquals("the deletion propagates", 1, r.deleted)
        assertTrue("b.md is gone from the server", "b.md" !in remote.files)
    }
}
