package com.eumeter.eusync.core

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * CONFLICT COPIES NEVER TRAVEL. `x.conflict-N.ext` is one device's local
 * record of a version it could not merge — a question for its own Conflicts
 * screen. Carried like a file it reached every device and outlived its
 * resolution (resolve here, still listed there; wipe a state, pulled back).
 * The walk neither pushes nor pulls them, and tidies a copy already sitting
 * on the endpoint from before the rule.
 */
class ConflictCopiesStayLocalTest {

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

    private lateinit var localDir: File
    private lateinit var remote: MemEndpoint
    private lateinit var state: MutableMap<String, FileState>

    @Before fun setUp() {
        localDir = Files.createTempDirectory("eusync-conflict-copies").toFile()
        remote = MemEndpoint()
        state = mutableMapOf()
    }

    @After fun tearDown() { localDir.deleteRecursively() }

    private fun sync() = MirrorSync(FileTree(localDir), remote).sync(state)

    private fun writeLocal(path: String, text: String) {
        val f = File(localDir, path)
        f.parentFile?.mkdirs()
        f.writeText(text)
    }

    @Test fun `a local conflict copy is never pushed`() {
        writeLocal("notes/a.md", "mine")
        writeLocal("notes/a.conflict-1.md", "theirs, kept for me to decide")
        val r = sync()
        assertEquals(listOf("notes/a.md"), r.pushedPaths)
        assertFalse(remote.files.containsKey("notes/a.conflict-1.md"))
        assertTrue("the copy is still here for the Conflicts screen", File(localDir, "notes/a.conflict-1.md").exists())
    }

    @Test fun `a conflict copy on the endpoint is never pulled and is tidied away`() {
        remote.files["notes/b.md"] = "real".toByteArray()
        remote.files["notes/b.conflict-2.md"] = "litter from before the rule".toByteArray()
        remote.files["data.conflict-1.json"] = "{}".toByteArray()
        val r = sync()
        assertEquals(listOf("notes/b.md"), r.pulledPaths)
        assertFalse(File(localDir, "notes/b.conflict-2.md").exists())
        assertFalse(File(localDir, "data.conflict-1.json").exists())
        assertFalse("tidied off the endpoint", remote.files.containsKey("notes/b.conflict-2.md"))
        assertFalse(remote.files.containsKey("data.conflict-1.json"))
        assertEquals(2, r.deleted)
    }

    @Test fun `the quick push skips conflict copies too`() {
        writeLocal("journal/w.jsonl", "{}\n")
        writeLocal("journal/w.conflict-1.jsonl", "{}\n")
        val r = MirrorSync(FileTree(localDir), remote).pushLocalChanges(state)!!
        assertEquals(listOf("journal/w.jsonl"), r.pushedPaths)
        assertFalse(remote.files.containsKey("journal/w.conflict-1.jsonl"))
    }

    @Test fun `resolving a conflict locally sticks across walks`() {
        writeLocal("notes/c.md", "mine")
        writeLocal("notes/c.conflict-1.md", "theirs")
        sync()
        // The person chose: the copy goes.
        File(localDir, "notes/c.conflict-1.md").delete()
        val second = sync()
        assertFalse(File(localDir, "notes/c.conflict-1.md").exists())
        assertEquals(emptyList<String>(), second.pulledPaths)
        assertFalse(state.keys.any { it.contains(".conflict-") })
    }
}
