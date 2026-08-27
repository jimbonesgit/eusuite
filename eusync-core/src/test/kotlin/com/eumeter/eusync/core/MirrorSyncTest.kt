package com.eumeter.eusync.core

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * The mirror algorithm (docs/EUSYNC_SPEC.md §3) against a fake in-memory
 * endpoint and a real [FileTree]: pull, push, no-op, both-sides conflict
 * (remote preserved under the merge engine's conflict name, local pushed),
 * and deletion propagation ONLY against an unchanged other side.
 */
class MirrorSyncTest {

    /** In-memory endpoint: path → bytes; refs are "mem:<path>". */
    private class MemEndpoint : Endpoint {
        val files = mutableMapOf<String, ByteArray>()
        override val rootRef = "mem:"

        private fun pathOf(ref: String) = ref.removePrefix("mem:").trimStart('/')

        override fun list(dirRef: String): List<Endpoint.Entry> {
            val dir = pathOf(dirRef)
            val out = mutableListOf<Endpoint.Entry>()
            val seenDirs = mutableSetOf<String>()
            for (path in files.keys) {
                if (dir.isNotEmpty() && !path.startsWith("$dir/")) continue
                val rest = if (dir.isEmpty()) path else path.removePrefix("$dir/")
                val name = rest.substringBefore('/')
                if (rest.contains('/')) {
                    if (seenDirs.add(name)) {
                        out += Endpoint.Entry(
                            "mem:" + (if (dir.isEmpty()) name else "$dir/$name"),
                            name, true, null,
                        )
                    }
                } else {
                    out += Endpoint.Entry(
                        "mem:$path", name, false, Digest.md5(files.getValue(path)),
                    )
                }
            }
            return out
        }

        override fun download(ref: String): ByteArray = files.getValue(pathOf(ref))

        override fun uploadNew(dirRef: String, name: String, bytes: ByteArray): Pair<String, String?> {
            val dir = pathOf(dirRef)
            val path = if (dir.isEmpty()) name else "$dir/$name"
            files[path] = bytes
            return "mem:$path" to Digest.md5(bytes)
        }

        override fun uploadUpdate(ref: String, bytes: ByteArray): String? {
            files[pathOf(ref)] = bytes
            return Digest.md5(bytes)
        }

        override fun createDir(parentRef: String, name: String): String {
            val dir = pathOf(parentRef)
            return "mem:" + (if (dir.isEmpty()) name else "$dir/$name")
        }

        override fun delete(ref: String) {
            files.remove(pathOf(ref))
        }
    }

    private lateinit var localDir: File
    private lateinit var remote: MemEndpoint
    private lateinit var state: MutableMap<String, FileState>

    @Before
    fun setUp() {
        localDir = Files.createTempDirectory("eusync-mirror-test").toFile()
        remote = MemEndpoint()
        state = mutableMapOf()
    }

    @After
    fun tearDown() {
        localDir.deleteRecursively()
    }

    private fun sync() = MirrorSync(FileTree(localDir), remote).sync(state)

    private fun sync(prior: String?) =
        MirrorSync(FileTree(localDir), remote).sync(state, priorSignature = prior)

    // ── First sight: one device must never conflict with itself ──────────

    /**
     * THE ONE-DEVICE CONFLICT. eusync has no record for a file that exists
     * both locally and remotely — after adopting an existing folder, a
     * reinstall, or re-picking the folder, which clears the state. Both
     * sides read as "changed" because there is nothing to compare against.
     *
     * For the RECORD the local folder is the one eumeter writes into, so it
     * is authoritative: push it. Conflict copies on a single device, with
     * nobody to disagree with, are litter.
     */
    @Test
    fun `record with no prior state pushes local instead of conflicting`() {
        File(localDir, "data.json").writeText("what the app has now")
        remote.files["data.json"] = "an older upload".toByteArray()
        val r = MirrorSync(
            FileTree(localDir), remote, keepBothOnFirstSight = false,
        ).sync(state)
        assertEquals("must not invent a conflict", 0, r.conflicts)
        assertTrue(r.conflictPaths.isEmpty())
        assertEquals(1, r.pushed)
        assertEquals(
            "local content wins and reaches the remote",
            "what the app has now",
            String(remote.files["data.json"]!!),
        )
        // No stray conflict file left in the folder.
        assertTrue(localDir.listFiles()!!.none { it.name.contains("conflict") })
    }

    /** A SHARED room is different: another participant may have real history
     *  there, so neither side is presumed stale. */
    @Test
    fun `shared room with no prior state keeps both`() {
        File(localDir, "data.json").writeText("mine")
        remote.files["data.json"] = "theirs".toByteArray()
        val r = MirrorSync(
            FileTree(localDir), remote, keepBothOnFirstSight = true,
        ).sync(state)
        assertEquals(1, r.conflicts)
        assertEquals(1, r.conflictPaths.size)
    }

    /** Identical content on both sides is never a conflict, either way. */
    @Test
    fun `identical content on first sight is not a conflict`() {
        File(localDir, "data.json").writeText("same")
        remote.files["data.json"] = "same".toByteArray()
        val r = MirrorSync(
            FileTree(localDir), remote, keepBothOnFirstSight = true,
        ).sync(state)
        assertEquals(0, r.conflicts)
    }

    // ── The unchanged fast path ──────────────────────────────────────────
    // Skipping a run is only ever safe when NOTHING observable moved. These
    // pin that: a genuinely idle mirror skips, and every kind of real change
    // still runs.

    @Test
    fun `an unchanged mirror skips the whole walk`() {
        remote.files["data.json"] = "x".toByteArray()
        val first = sync()
        assertFalse(first.skipped)
        val sig = first.signature
        assertNotNull(sig)
        val second = sync(sig)
        assertTrue("nothing moved, so nothing should be walked", second.skipped)
    }

    @Test
    fun `a local edit still runs`() {
        remote.files["data.json"] = "x".toByteArray()
        val sig = sync().signature
        File(localDir, "data.json").writeText("changed locally")
        val r = sync(sig)
        assertFalse("a local change must never be skipped", r.skipped)
        assertEquals(1, r.pushed)
    }

    @Test
    fun `a new local file still runs`() {
        remote.files["data.json"] = "x".toByteArray()
        val sig = sync().signature
        File(localDir, "new.md").writeText("brand new")
        val r = sync(sig)
        assertFalse(r.skipped)
        assertEquals(1, r.pushed)
    }

    @Test
    fun `a remote change from another device still runs`() {
        remote.files["data.json"] = "x".toByteArray()
        val sig = sync().signature
        // Another participant writes: the root listing's signature moves.
        remote.files["data.json"] = "written elsewhere".toByteArray()
        val r = sync(sig)
        assertFalse("another device's write must never be skipped", r.skipped)
        assertEquals(1, r.pulled)
    }

    @Test
    fun `a new remote file still runs`() {
        remote.files["data.json"] = "x".toByteArray()
        val sig = sync().signature
        remote.files["theirs.md"] = "new from them".toByteArray()
        val r = sync(sig)
        assertFalse(r.skipped)
        assertEquals(1, r.pulled)
    }

    /** No prior signature — a first run, or an upgrade — always walks. */
    @Test
    fun `no prior signature always runs`() {
        remote.files["data.json"] = "x".toByteArray()
        sync()
        val r = sync(null)
        assertFalse(r.skipped)
    }

    /** The reserved bookkeeping key must never be mistaken for a file. */
    @Test
    fun `the root signature key is not treated as a file`() {
        remote.files["data.json"] = "x".toByteArray()
        sync()
        assertTrue(state.containsKey(MirrorSync.ROOT_SIG_KEY))
        // It must not appear locally, nor be pushed to the remote.
        assertFalse(File(localDir, MirrorSync.ROOT_SIG_KEY).exists())
        assertFalse(remote.files.keys.any { it.contains("root-sig") })
    }

    @Test
    fun `pull, push, then steady state`() {
        remote.files["data.json"] = "remote record".toByteArray()
        remote.files["journal/w1.jsonl"] = "line".toByteArray()
        File(localDir, "local.md").writeText("local note")

        val first = sync()
        assertEquals(2, first.pulled)
        assertEquals(1, first.pushed)
        assertEquals("remote record", File(localDir, "data.json").readText())
        assertEquals("local note", String(remote.files.getValue("local.md")))

        val second = sync()
        assertEquals("up to date", second.note())
    }

    @Test
    fun `both-sides change preserves the remote as a conflict copy and pushes local`() {
        remote.files["data.json"] = "v1".toByteArray()
        sync()
        // Diverge both sides.
        remote.files["data.json"] = "remote v2".toByteArray()
        File(localDir, "data.json").writeText("local v2")

        val r = sync()
        assertEquals(1, r.conflicts)
        // Local pushed; remote's version kept locally under the exact
        // conflict name the merge engine heals.
        assertEquals("local v2", String(remote.files.getValue("data.json")))
        val conflict = File(localDir, "data.conflict-1.json")
        assertTrue(conflict.exists())
        assertEquals("remote v2", conflict.readText())
    }

    @Test
    fun `deletions propagate only against an unchanged other side`() {
        remote.files["stale.md"] = "old".toByteArray()
        sync()
        // Local healing deleted it; remote unchanged → propagate.
        File(localDir, "stale.md").delete()
        val r = sync()
        assertEquals(1, r.deleted)
        assertFalse(remote.files.containsKey("stale.md"))

        // But a remote-deleted file that changed locally is RE-UPLOADED.
        remote.files["keep.md"] = "v1".toByteArray()
        sync()
        remote.files.remove("keep.md")
        File(localDir, "keep.md").writeText("v2 with new info")
        val r2 = sync()
        assertEquals(1, r2.pushed)
        assertEquals("v2 with new info", String(remote.files.getValue("keep.md")))
    }
}
