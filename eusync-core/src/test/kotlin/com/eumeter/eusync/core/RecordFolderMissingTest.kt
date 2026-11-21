package com.eumeter.eusync.core

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * A RECORD FOLDER THAT VANISHED is not a record whose files were all deleted
 * (2026-11-21). An unmounted drive, a revoked grant, an empty mount point:
 * with prior agreements on this device the run stops, nothing changes on
 * either side, and the status says so plainly. A first join (no agreements)
 * still starts from an absent or empty folder.
 */
class RecordFolderMissingTest {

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
                    if (seenDirs.add(name)) out += Endpoint.Entry(
                        "mem:" + (if (dir.isEmpty()) name else "$dir/$name"), name, true, null,
                    )
                } else out += Endpoint.Entry("mem:$path", name, false, Digest.md5(files.getValue(path)))
            }
            return out
        }
        override fun download(ref: String) = files.getValue(pathOf(ref))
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
        override fun delete(ref: String) { files.remove(pathOf(ref)) }
    }

    private lateinit var base: File
    private lateinit var localDir: File
    private lateinit var remote: MemEndpoint
    private lateinit var state: MutableMap<String, FileState>

    @Before fun setUp() {
        base = Files.createTempDirectory("eusync-missing-root").toFile()
        localDir = File(base, "eumeter")
        remote = MemEndpoint()
        state = mutableMapOf()
    }

    @After fun tearDown() { wipe(base) }

    private fun wipe(dir: File) { dir.walkBottomUp().forEach { it.delete() } }

    private fun mirror() = MirrorSync(FileTree(localDir), remote)

    private fun seed() {
        for ((p, t) in mapOf("data.json" to "{}", "journal/w1.jsonl" to "{}\n", "home/Work/scan.pdf" to "pdf", "quick-notes/a.md" to "a")) {
            remote.files[p] = t.toByteArray()
        }
        val r = mirror().sync(state)
        assertEquals(4, r.pulledPaths.size)
    }

    @Test fun `a first join into a folder that does not exist yet still works`() {
        remote.files["data.json"] = "{}".toByteArray()
        remote.files["home/plan.md"] = "plan".toByteArray()
        val r = mirror().sync(state)
        assertEquals(setOf("data.json", "home/plan.md"), r.pulledPaths.toSet())
        assertTrue(File(localDir, "home/plan.md").exists())
    }

    @Test fun `a first join into an empty folder still works`() {
        localDir.mkdirs()
        remote.files["data.json"] = "{}".toByteArray()
        mirror().sync(state)
        assertTrue(File(localDir, "data.json").exists())
    }

    @Test fun `a vanished folder with prior state deletes nothing anywhere`() {
        seed()
        val remoteBefore = remote.files.mapValues { it.value.toString(Charsets.UTF_8) }
        val stateBefore = state.toMap()
        wipe(localDir)
        for (run in listOf<(MirrorSync) -> Unit>(
            { it.sync(state) }, { it.pushLocalChanges(state) },
            { it.pullRecentChanges(state) }, { it.syncOnePath(state, "data.json") },
        )) {
            val failed = runCatching { run(mirror()) }
            assertTrue("the run stops", failed.exceptionOrNull() is RecordFolderMissingException)
            assertTrue(failed.exceptionOrNull()!!.message!!.contains("is the drive mounted"))
        }
        assertEquals("nothing deleted or changed on the far side", remoteBefore, remote.files.mapValues { it.value.toString(Charsets.UTF_8) })
        assertEquals("agreements kept", stateBefore, state.toMap())
        assertTrue("nothing written into the absent folder", !localDir.exists())
    }

    @Test fun `an empty mount point with prior state deletes nothing anywhere`() {
        seed()
        val remoteBefore = remote.files.keys.toSet()
        wipe(localDir)
        localDir.mkdirs()
        val failed = runCatching { mirror().sync(state) }
        assertTrue(failed.exceptionOrNull() is RecordFolderMissingException)
        assertEquals(remoteBefore, remote.files.keys.toSet())
        assertEquals(0, localDir.list()!!.size)
        // the drive comes back: everything carries on
        wipe(localDir)
        File(localDir, "journal").mkdirs()
        for (p in remoteBefore) File(localDir, p).apply { parentFile.mkdirs(); writeBytes(remote.files.getValue(p)) }
        val r = mirror().sync(state)
        assertEquals(emptyList<String>(), r.deletedPaths)
        assertEquals(remoteBefore, remote.files.keys.toSet())
    }

    @Test fun `one file deleted by hand still travels`() {
        seed()
        File(localDir, "quick-notes/a.md").delete()
        val r = mirror().sync(state)
        assertEquals(listOf("quick-notes/a.md"), r.deletedPaths)
    }
}
